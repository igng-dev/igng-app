package net.igng.core.data

import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import net.igng.core.network.ApiException
import net.igng.core.network.ApiResult
import net.igng.core.network.ConditionalJsonResponse
import net.igng.core.network.IgngJson

/**
 * Cancellation-safe suspend wrapper around [runCatching] that always rethrows [CancellationException].
 */
suspend inline fun <T> runSuspendCatching(crossinline block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }

/**
 * Bridges typed [ApiResult] into Kotlin [Result] for [IgngSwrCache].
 */
fun <T> ApiResult<T>.toKotlinResult(): Result<T> = when (this) {
    is ApiResult.Success -> Result.success(data)
    is ApiResult.Failure -> Result.failure(error)
}

/**
 * Outcome of a conditional HTTP GET (`If-None-Match` -> `200 Modified` or `304 Not Modified`).
 */
sealed interface IgngConditionalFetchResult<out T> {
    data class Modified<T>(val data: T, val etag: String? = null) : IgngConditionalFetchResult<T>
    data class NotModified(val etag: String? = null) : IgngConditionalFetchResult<Nothing>
}

fun <T> ApiResult<ConditionalJsonResponse<T>>.toConditionalFetchResult(): Result<IgngConditionalFetchResult<T>> =
    when (this) {
        is ApiResult.Success -> when (val resp = data) {
            is ConditionalJsonResponse.Modified ->
                Result.success(IgngConditionalFetchResult.Modified(resp.data, resp.etag))
            is ConditionalJsonResponse.NotModified ->
                Result.success(IgngConditionalFetchResult.NotModified(resp.etag))
        }
        is ApiResult.Failure -> Result.failure(error)
    }

/**
 * Session isolation tier for entries stored in [IgngSwrCache].
 */
enum class IgngCacheScope {
    /** Identical for signed-out and signed-in viewers (e.g., public docs, server catalog, rules). */
    PUBLIC,

    /** Available anonymously, but includes viewer-specific fields when authenticated. */
    SESSION_AWARE,

    /** Strictly private to the currently signed-in account; cleared on switch or logout. */
    USER_ONLY,
}

/**
 * Freshness & Stale-While-Revalidate policy for a cached resource.
 *
 * - Within [freshTtlMs] (and not marked dirty): return memory/disk data with ZERO network traffic.
 * - Beyond [freshTtlMs] (or marked dirty): render existing data immediately on Frame 0 while
 *   silently revalidating in the background.
 */
data class IgngFreshnessPolicy(
    val freshTtlMs: Long,
) {
    companion object {
        /** T1: live metrics, server status, chat streams, inbox, comments. */
        val Realtime = IgngFreshnessPolicy(freshTtlMs = 15_000L)

        /** T2: community feeds, columns, creator dashboard, tickets, player resources. */
        val Standard = IgngFreshnessPolicy(freshTtlMs = 60_000L)

        /** T3: article details, user profiles, passports, stats, medals, permissions. */
        val Detail = IgngFreshnessPolicy(freshTtlMs = 180_000L)

        /** T4: wiki catalog & articles, server directory, rules, hot tags. */
        val Static = IgngFreshnessPolicy(freshTtlMs = 900_000L)
    }
}

/**
 * Immutable snapshot stored in [IgngSwrCache].
 */
data class IgngCacheEntry<T>(
    val data: T,
    val fetchedAtMs: Long,
    val scope: IgngCacheScope,
    val sessionStamp: String,
    val tags: Set<String> = emptySet(),
    val isFromDisk: Boolean = false,
    val dirty: Boolean = false,
    val etag: String? = null,
) {
    fun isFresh(nowMs: Long, policy: IgngFreshnessPolicy): Boolean {
        if (dirty) return false
        if (fetchedAtMs <= 0L || fetchedAtMs > nowMs) return false
        return (nowMs - fetchedAtMs) < policy.freshTtlMs
    }
}

/**
 * Optional JSON serializer bridge for persisting SWR entries via [IgngLocalJsonCache].
 *
 * - [allowUserOnlyDisk]: opt-in flag permitting [IgngCacheScope.USER_ONLY] snapshots to persist
 *   inside strict per-user buckets (`s_u<id>_...`) and never under `guest`.
 * - [useContentDisk]: routes larger content snapshots (details, chapters, etc.) into the bounded
 *   LRU [IgngSwrCache.contentDiskCache] instead of the persistent core [IgngSwrCache.diskCache].
 */
interface IgngSwrDiskCodec<T> {
    val diskKey: String
    val allowUserOnlyDisk: Boolean get() = false
    val useContentDisk: Boolean get() = false
    fun encode(value: T): String
    fun decode(raw: String): T?
}

fun <T> jsonDiskCodec(
    diskKey: String,
    serializer: KSerializer<T>,
    json: Json = IgngJson.instance,
    allowUserOnlyDisk: Boolean = false,
    useContentDisk: Boolean = false,
): IgngSwrDiskCodec<T> = object : IgngSwrDiskCodec<T> {
    override val diskKey: String = diskKey
    override val allowUserOnlyDisk: Boolean = allowUserOnlyDisk
    override val useContentDisk: Boolean = useContentDisk
    override fun encode(value: T): String = json.encodeToString(serializer, value)
    override fun decode(raw: String): T? = runCatching { json.decodeFromString(serializer, raw) }.getOrNull()
}

/**
 * Shared domain-agnostic two-level Stale-While-Revalidate (SWR) cache engine for IGNG Android apps.
 *
 * Key guarantees:
 * - **Frame-0 synchronous [peek]**: zero-flash rendering during tab switching and predictive back.
 * - **Reactive per-key [StateFlow]**: mutations or refreshes in one screen propagate immediately to others.
 * - **Conditional GET (`If-None-Match` / `304`)**: persists strong ETags alongside disk snapshots so
 *   expired entries revalidate with empty-body 304 responses without churning Compose references.
 * - **Single-flight deduplication**: concurrent callers for the same `(key, session)` share one in-flight call.
 * - **Application-scoped completion**: network fetches finish in [cacheScope] even if a route leaves composition.
 * - **Soft invalidation ([markStale])**: forces silent background refresh on next visit (including cold disk
 *   entries loaded later) without blanking UI.
 * - **Session isolation**: switching or logging out evicts all [IgngCacheScope.SESSION_AWARE] and
 *   [IgngCacheScope.USER_ONLY] entries and guards against stale-session responses writing back.
 */
class IgngSwrCache(
    private val diskCache: IgngLocalJsonCache? = null,
    private val contentDiskCache: IgngLocalJsonCache? = null,
    private val maxEntries: Int = 200,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val cacheScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private class CacheSlot(
        var scope: IgngCacheScope,
        val flow: MutableStateFlow<IgngCacheEntry<Any>?> = MutableStateFlow(null),
    )

    private data class DecodedDiskSnapshot(
        val payload: String,
        val fetchedAtMs: Long,
        val etag: String?,
    )

    private val lock = Any()
    private val slots = LinkedHashMap<String, CacheSlot>(64, 0.75f, true)
    private val latestDiskWriteJobs = HashMap<String, Job>()
    private val inFlight = ConcurrentHashMap<String, Deferred<Result<Any>>>()
    private val tagInvalidatedAtMs = ConcurrentHashMap<String, Long>()

    private val _sessionStamp = MutableStateFlow(DEFAULT_SESSION_STAMP)
    val sessionStamp: StateFlow<String> = _sessionStamp.asStateFlow()

    @Volatile
    private var rateLimitBackoffUntilMs: Long = 0L

    /**
     * Updates the active session stamp (e.g., `"u1024:e:2:ACTIVE"` or `"guest:e:0"`).
     * When the stamp changes, all non-[IgngCacheScope.PUBLIC] memory entries are evicted immediately.
     */
    fun updateSessionStamp(newStamp: String) {
        val normalized = newStamp.ifBlank { DEFAULT_SESSION_STAMP }
        synchronized(lock) {
            if (_sessionStamp.value == normalized) return
            _sessionStamp.value = normalized
            val iter = slots.entries.iterator()
            while (iter.hasNext()) {
                val (_, slot) = iter.next()
                val current = slot.flow.value
                val effectiveScope = current?.scope ?: slot.scope
                if (effectiveScope != IgngCacheScope.PUBLIC) {
                    slot.flow.value = null
                    if (slot.flow.subscriptionCount.value == 0) {
                        iter.remove()
                    }
                }
            }
        }
    }

    /**
     * Synchronous O(1) memory lookup safe to call directly on Frame 0 during Compose composition.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> peek(
        key: String,
        scope: IgngCacheScope = IgngCacheScope.SESSION_AWARE,
    ): IgngCacheEntry<T>? {
        synchronized(lock) {
            val stamp = _sessionStamp.value
            val entry = slots[key]?.flow?.value ?: return null
            if (!isEntryValidForSession(entry, scope, stamp)) return null
            return entry as IgngCacheEntry<T>
        }
    }

    /**
     * Returns a reactive [StateFlow] of the cached entry for [key].
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> observe(
        key: String,
        scope: IgngCacheScope = IgngCacheScope.SESSION_AWARE,
    ): StateFlow<IgngCacheEntry<T>?> {
        val slot = synchronized(lock) {
            val existing = slots[key]
            if (existing != null) {
                existing.scope = scope
                existing
            } else {
                CacheSlot(scope = scope).also {
                    slots[key] = it
                    evictOverflowLocked()
                }
            }
        }
        return slot.flow.asStateFlow() as StateFlow<IgngCacheEntry<T>?>
    }

    /**
     * Writes [data] directly into memory (notifying all observers) and optionally persists to disk.
     */
    fun <T : Any> put(
        key: String,
        data: T,
        scope: IgngCacheScope = IgngCacheScope.SESSION_AWARE,
        tags: Set<String> = emptySet(),
        fetchedAtMs: Long = clockMs(),
        isFromDisk: Boolean = false,
        diskCodec: IgngSwrDiskCodec<T>? = null,
        etag: String? = null,
    ) {
        val stamp = _sessionStamp.value
        val entry = IgngCacheEntry<Any>(
            data = data,
            fetchedAtMs = fetchedAtMs,
            scope = scope,
            sessionStamp = if (scope == IgngCacheScope.PUBLIC) PUBLIC_SESSION_STAMP else stamp,
            tags = tags,
            isFromDisk = isFromDisk,
            dirty = false,
            etag = etag,
        )
        var pendingWrite: Job? = null
        synchronized(lock) {
            val slot = slots.getOrPut(key) { CacheSlot(scope = scope) }
            slot.scope = scope
            slot.flow.value = entry
            evictOverflowLocked()
            val targetDisk = diskCodec?.let { resolveDiskCache(it) }
            if (diskCodec != null && targetDisk != null && !isFromDisk && canUseDisk(scope, diskCodec, stamp)) {
                val diskKey = scopedDiskKey(diskCodec.diskKey, scope, stamp)
                pendingWrite = enqueueDiskWriteLocked(targetDisk, diskKey) {
                    encodeDiskEnvelope(diskCodec.encode(data), fetchedAtMs, etag)
                }
            }
        }
        pendingWrite?.start()
    }

    private fun enqueueDiskWriteLocked(
        targetDisk: IgngLocalJsonCache,
        diskKey: String,
        encode: () -> String,
    ): Job {
        val lockKey = "${System.identityHashCode(targetDisk)}:$diskKey"
        val previous = latestDiskWriteJobs[lockKey]
        val job = cacheScope.launch(start = CoroutineStart.LAZY) {
            previous?.join()
            runSuspendCatching {
                targetDisk.write(diskKey, encode())
            }
        }
        latestDiskWriteJobs[lockKey] = job
        job.invokeOnCompletion {
            synchronized(lock) {
                if (latestDiskWriteJobs[lockKey] === job) {
                    latestDiskWriteJobs.remove(lockKey)
                }
            }
        }
        return job
    }

    /**
     * Fast synchronous disk hydration intended for small core startup snapshots (e.g. bookshelf +
     * bootstrap) so Frame 0 renders real data with zero blank/loading flash.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> hydrateFromDiskSync(
        key: String,
        scope: IgngCacheScope = IgngCacheScope.SESSION_AWARE,
        tags: Set<String> = emptySet(),
        diskCodec: IgngSwrDiskCodec<T>,
    ): IgngCacheEntry<T>? {
        peek<T>(key, scope)?.let { return it }
        val stampAtStart = _sessionStamp.value
        if (!canUseDisk(scope, diskCodec, stampAtStart)) return null
        val targetDisk = resolveDiskCache(diskCodec) ?: return null
        val diskKey = scopedDiskKey(diskCodec.diskKey, scope, stampAtStart)
        val rawPair = targetDisk.readWithTimestampBlocking(diskKey) ?: return null
        return finishHydration(key, scope, tags, diskCodec, stampAtStart, rawPair.first, rawPair.second)
    }

    /**
     * Hydrates [key] from disk into memory if no valid in-memory entry exists yet.
     * Preserves real fetch timestamp and ETag so [IgngFreshnessPolicy] and conditional GET stay
     * accurate across process restarts.
     */
    suspend fun <T : Any> hydrateFromDisk(
        key: String,
        scope: IgngCacheScope = IgngCacheScope.SESSION_AWARE,
        tags: Set<String> = emptySet(),
        diskCodec: IgngSwrDiskCodec<T>,
        legacyRawProvider: (suspend () -> String?)? = null,
    ): IgngCacheEntry<T>? {
        peek<T>(key, scope)?.let { return it }
        val stampAtStart = _sessionStamp.value
        if (!canUseDisk(scope, diskCodec, stampAtStart)) return null

        val targetDisk = resolveDiskCache(diskCodec)
        val diskKey = scopedDiskKey(diskCodec.diskKey, scope, stampAtStart)
        val rawPair = targetDisk?.readWithTimestamp(diskKey)
            ?: legacyRawProvider?.invoke()?.let { it to 0L }
            ?: return null

        return finishHydration(key, scope, tags, diskCodec, stampAtStart, rawPair.first, rawPair.second)
    }

    /**
     * Returns `true` if [key] already has a fresh snapshot in memory or (when [diskCodec] is
     * provided) on disk. Useful for deduplicating background prefetches.
     */
    suspend fun <T : Any> isCachedAndFresh(
        key: String,
        scope: IgngCacheScope = IgngCacheScope.SESSION_AWARE,
        policy: IgngFreshnessPolicy,
        tags: Set<String> = emptySet(),
        diskCodec: IgngSwrDiskCodec<T>? = null,
    ): Boolean {
        val now = clockMs()
        val mem = peek<T>(key, scope)
        if (mem != null) return mem.isFresh(now, policy)
        if (diskCodec == null) return false
        val hydrated = hydrateFromDisk(key, scope, tags, diskCodec) ?: return false
        return hydrated.isFresh(clockMs(), policy)
    }

    /**
     * Core SWR fetch with TTL gating, optional disk hydration/persistence, and single-flight deduplication.
     *
     * Never wipes existing cached data on failure.
     */
    suspend fun <T : Any> fetch(
        key: String,
        scope: IgngCacheScope = IgngCacheScope.SESSION_AWARE,
        policy: IgngFreshnessPolicy = IgngFreshnessPolicy.Standard,
        tags: Set<String> = emptySet(),
        force: Boolean = false,
        diskCodec: IgngSwrDiskCodec<T>? = null,
        legacyRawProvider: (suspend () -> String?)? = null,
        fetcher: suspend () -> Result<T>,
    ): Result<T> = fetchConditional(
        key = key,
        scope = scope,
        policy = policy,
        tags = tags,
        force = force,
        diskCodec = diskCodec,
        legacyRawProvider = legacyRawProvider,
        fetcher = { _ -> fetcher().map { IgngConditionalFetchResult.Modified(it, etag = null) } },
    )

    /**
     * Conditional SWR fetch supporting HTTP `If-None-Match` -> `304 Not Modified`.
     *
     * - Within [policy.freshTtlMs] (and not dirty): returns cached data with zero network calls.
     * - Beyond TTL (or dirty / forced): sends the stored ETag (when existing cached data is present).
     *   - On `304 Not Modified`: renews timestamp & ETag in memory and disk without replacing the
     *     in-memory `data` instance (zero UI churn).
     *   - On `200 Modified`: preserves the previous `data` reference when structurally equal (`==`),
     *     or publishes and persists the updated payload & ETag.
     * With [awaitDiskWrite] disabled, callers can use a published snapshot while the same
     * producer still owns and persists the cache entry.
     */
    @Suppress("UNCHECKED_CAST")
    suspend fun <T : Any> fetchConditional(
        key: String,
        scope: IgngCacheScope = IgngCacheScope.SESSION_AWARE,
        policy: IgngFreshnessPolicy = IgngFreshnessPolicy.Standard,
        tags: Set<String> = emptySet(),
        force: Boolean = false,
        diskCodec: IgngSwrDiskCodec<T>? = null,
        legacyRawProvider: (suspend () -> String?)? = null,
        awaitDiskWrite: Boolean = true,
        fetcher: suspend (ifNoneMatch: String?) -> Result<IgngConditionalFetchResult<T>>,
    ): Result<T> {
        val stampAtStart = _sessionStamp.value
        val existingBefore = peek<T>(key, scope)
            ?: if (diskCodec != null) {
                hydrateFromDisk(key, scope, tags, diskCodec, legacyRawProvider)
            } else {
                null
            }

        if (!force && existingBefore != null && existingBefore.isFresh(clockMs(), policy)) {
            if (scope != IgngCacheScope.PUBLIC && _sessionStamp.value != stampAtStart) {
                return Result.failure(sessionChanged())
            }
            return Result.success(existingBefore.data)
        }

        val flightKey = if (scope == IgngCacheScope.PUBLIC) {
            "$key|public"
        } else {
            "$key|$stampAtStart"
        }

        suspend fun awaitResult(result: Deferred<Result<Any>>): Result<T> {
            val value = result.await()
            return if (scope != IgngCacheScope.PUBLIC && _sessionStamp.value != stampAtStart) {
                Result.failure(sessionChanged())
            } else value as Result<T>
        }

        inFlight[flightKey]?.let { return awaitResult(it) }
        val published = CompletableDeferred<Result<Any>>()
        val producer = cacheScope.async(start = CoroutineStart.LAZY) {
            if (scope != IgngCacheScope.PUBLIC && _sessionStamp.value != stampAtStart) {
                published.complete(Result.failure(sessionChanged()))
                return@async
            }
            val baseEntry = peek<T>(key, scope) ?: existingBefore
            val etagToSend = baseEntry?.etag?.takeIf { it.isNotBlank() }

            var condRes = try {
                fetcher(etagToSend)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }

            // Defensive recovery: if 304 arrived when local base data disappeared, retry unconditionally once
            if (condRes.getOrNull() is IgngConditionalFetchResult.NotModified && baseEntry == null) {
                condRes = try {
                    fetcher(null)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Result.failure(t)
                }
            }

            val finalRes: Result<Any> = condRes.fold(
                onSuccess = { outcome ->
                    when (outcome) {
                        is IgngConditionalFetchResult.NotModified -> {
                            val preserved = baseEntry
                                ?: return@fold Result.failure(
                                    ApiException(304, "client.cache_miss_on_304", "缓存已失效，请重试"),
                                )
                            val now = clockMs()
                            val effectiveEtag = outcome.etag?.takeIf { it.isNotBlank() } ?: preserved.etag
                            val renewed = preserved.copy(
                                fetchedAtMs = now,
                                etag = effectiveEtag,
                                isFromDisk = false,
                                dirty = false,
                                tags = if (tags.isNotEmpty()) tags else preserved.tags,
                            ) as IgngCacheEntry<Any>
                            synchronized(lock) {
                                if (scope != IgngCacheScope.PUBLIC && _sessionStamp.value != stampAtStart) {
                                    return@fold Result.failure(sessionChanged())
                                }
                                val slot = slots.getOrPut(key) { CacheSlot(scope = scope) }
                                slot.scope = scope
                                slot.flow.value = renewed
                                evictOverflowLocked()
                            }
                            if (!awaitDiskWrite) published.complete(Result.success(preserved.data as Any))
                            if (diskCodec != null && canUseDisk(scope, diskCodec, stampAtStart)) {
                                val targetDisk = resolveDiskCache(diskCodec)
                                val diskKey = scopedDiskKey(diskCodec.diskKey, scope, stampAtStart)
                                if (targetDisk != null) {
                                    val sameEtag = effectiveEtag == preserved.etag
                                    val touched = if (sameEtag) targetDisk.touch(diskKey, now) else false
                                    if (!touched) {
                                        runCatching {
                                            val encoded = encodeDiskEnvelope(
                                                diskCodec.encode(preserved.data),
                                                now,
                                                effectiveEtag,
                                            )
                                            targetDisk.write(diskKey, encoded)
                                        }
                                    }
                                }
                            }
                            Result.success(preserved.data as Any)
                        }
                        is IgngConditionalFetchResult.Modified -> {
                            val now = clockMs()
                            val incomingValue = outcome.data
                            val newEtag = outcome.etag?.takeIf { it.isNotBlank() }
                            var publishedValue: T = incomingValue
                            synchronized(lock) {
                                if (scope != IgngCacheScope.PUBLIC && _sessionStamp.value != stampAtStart) {
                                    return@fold Result.failure(sessionChanged())
                                }
                                val slot = slots.getOrPut(key) { CacheSlot(scope = scope) }
                                val current = slot.flow.value
                                if (current != null &&
                                    isEntryValidForSession(current, scope, stampAtStart) &&
                                    current.data == incomingValue
                                ) {
                                    publishedValue = current.data as T
                                }
                                slot.scope = scope
                                slot.flow.value = IgngCacheEntry<Any>(
                                    data = publishedValue,
                                    fetchedAtMs = now,
                                    scope = scope,
                                    sessionStamp = if (scope == IgngCacheScope.PUBLIC) PUBLIC_SESSION_STAMP else stampAtStart,
                                    tags = tags,
                                    isFromDisk = false,
                                    dirty = false,
                                    etag = newEtag,
                                )
                                evictOverflowLocked()
                            }
                            if (!awaitDiskWrite) published.complete(Result.success(publishedValue as Any))
                            if (diskCodec != null && canUseDisk(scope, diskCodec, stampAtStart)) {
                                val targetDisk = resolveDiskCache(diskCodec)
                                val diskKey = scopedDiskKey(diskCodec.diskKey, scope, stampAtStart)
                                if (targetDisk != null) {
                                    runCatching {
                                        val encoded = encodeDiskEnvelope(
                                            diskCodec.encode(publishedValue),
                                            now,
                                            newEtag,
                                        )
                                        targetDisk.write(diskKey, encoded)
                                    }
                                }
                            }
                            Result.success(publishedValue as Any)
                        }
                    }
                },
                onFailure = { err ->
                    if ((err as? ApiException)?.isRateLimited == true) {
                        recordRateLimited()
                    }
                    Result.failure(err)
                },
            )
            if (!published.isCompleted) {
                inFlight.remove(flightKey, published)
                published.complete(finalRes)
            }
        }

        val raced = inFlight.putIfAbsent(flightKey, published)
        if (raced != null) {
            producer.cancel()
            published.cancel()
            return awaitResult(raced)
        }
        producer.invokeOnCompletion { error ->
            inFlight.remove(flightKey, published)
            if (error != null) published.completeExceptionally(error)
        }
        producer.start()
        return awaitResult(published)
    }

    private fun sessionChanged() = ApiException(-1, "session_changed", "账号已切换")

    /**
     * Softly marks all cached entries carrying any of [tags] as dirty WITHOUT deleting their data.
     * Also records invalidation timestamps so cold entries hydrated later from disk automatically
     * render on Frame 0 while scheduling background revalidation.
     */
    fun markStale(vararg tags: String) {
        if (tags.isEmpty()) return
        val now = clockMs()
        val tagSet = tags.toSet()
        tagSet.forEach { tag -> tagInvalidatedAtMs[tag] = now }
        synchronized(lock) {
            slots.values.forEach { slot ->
                val cur = slot.flow.value ?: return@forEach
                if (!cur.dirty && cur.tags.any { it in tagSet }) {
                    slot.flow.value = cur.copy(dirty = true)
                }
            }
        }
    }

    /**
     * Softly marks a single [key] as dirty without removing its cached value.
     */
    fun markKeyStale(key: String) {
        synchronized(lock) {
            val slot = slots[key] ?: return
            val cur = slot.flow.value ?: return
            if (!cur.dirty) {
                slot.flow.value = cur.copy(dirty = true)
            }
        }
    }

    /**
     * Optimistically transforms a cached value in place for instant cross-screen UI propagation.
     * Clears the entry's ETag so subsequent server revalidation never mismatches local mutations.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> patch(key: String, transform: (T) -> T) {
        synchronized(lock) {
            val slot = slots[key] ?: return
            val cur = slot.flow.value ?: return
            val updated = runCatching { transform(cur.data as T) }.getOrNull() ?: return
            if (updated !== cur.data && updated != cur.data) {
                slot.flow.value = cur.copy(data = updated, etag = null)
            }
        }
    }

    /**
     * Optimistically transforms a cached value in memory and persists the patched snapshot to disk
     * so cold restarts immediately reflect local mutations (reading progress, favorite, mark-seen).
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> patchAndPersist(
        key: String,
        scope: IgngCacheScope = IgngCacheScope.SESSION_AWARE,
        diskCodec: IgngSwrDiskCodec<T>? = null,
        transform: (T) -> T,
    ) {
        var pendingWrite: Job? = null
        synchronized(lock) {
            val slot = slots[key] ?: return
            val cur = slot.flow.value ?: return
            if (!isEntryValidForSession(cur, scope, _sessionStamp.value)) return
            val updated = runCatching { transform(cur.data as T) }.getOrNull() ?: return
            if (updated !== cur.data && updated != cur.data) {
                slot.flow.value = cur.copy(data = updated, etag = null)
                val persistedAtMs = cur.fetchedAtMs.takeIf { it > 0L } ?: clockMs()
                val stampAtPatch = _sessionStamp.value
                if (diskCodec != null && canUseDisk(scope, diskCodec, stampAtPatch)) {
                    val targetDisk = resolveDiskCache(diskCodec)
                    if (targetDisk != null) {
                        val diskKey = scopedDiskKey(diskCodec.diskKey, scope, stampAtPatch)
                        pendingWrite = enqueueDiskWriteLocked(targetDisk, diskKey) {
                            encodeDiskEnvelope(diskCodec.encode(updated), persistedAtMs, etag = null)
                        }
                    }
                }
            }
        }
        pendingWrite?.start()
    }

    /**
     * Optimistically transforms every cached entry carrying [tag] whose payload matches [clazz].
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> patchByTag(tag: String, clazz: Class<T>, transform: (T) -> T) {
        synchronized(lock) {
            slots.values.forEach { slot ->
                val cur = slot.flow.value ?: return@forEach
                if (tag in cur.tags && clazz.isInstance(cur.data)) {
                    val updated = runCatching { transform(cur.data as T) }.getOrNull() ?: return@forEach
                    if (updated !== cur.data && updated != cur.data) {
                        slot.flow.value = cur.copy(data = updated, etag = null)
                    }
                }
            }
        }
    }

    /**
     * Removes a single key from memory immediately (use sparingly; prefer [markKeyStale] for smooth UX).
     */
    fun evict(key: String) {
        synchronized(lock) {
            val slot = slots[key] ?: return
            slot.flow.value = null
            if (slot.flow.subscriptionCount.value == 0) {
                slots.remove(key)
            }
        }
    }

    /** Remove the values themselves on access revocation. Dirty values can still be rendered. */
    fun evictByTag(tag: String, vararg matching: String, retain: ((Any) -> Boolean)? = null) {
        synchronized(lock) {
            val iter = slots.values.iterator()
            while (iter.hasNext()) {
                val slot = iter.next()
                val entry = slot.flow.value ?: continue
                val tags = entry.tags
                if (tag !in tags || (matching.isNotEmpty() && matching.none { it in tags })) continue
                if (retain?.invoke(entry.data) == true) continue
                slot.flow.value = null
                if (slot.flow.subscriptionCount.value == 0) iter.remove()
            }
        }
    }

    /**
     * Releases unsubscribed cold entries under OS memory pressure (`Application.onTrimMemory`).
     */
    fun trimMemory(aggressive: Boolean = false) {
        synchronized(lock) {
            val targetSize = if (aggressive) 0 else (maxEntries / 2).coerceAtLeast(16)
            val iter = slots.entries.iterator()
            while (iter.hasNext() && slots.size > targetSize) {
                val (_, slot) = iter.next()
                if (slot.flow.subscriptionCount.value == 0) {
                    slot.flow.value = null
                    iter.remove()
                }
            }
        }
    }

    fun recordRateLimited(backoffMs: Long = 60_000L) {
        rateLimitBackoffUntilMs = maxOf(rateLimitBackoffUntilMs, clockMs() + backoffMs)
    }

    fun isPrefetchAllowed(): Boolean = clockMs() >= rateLimitBackoffUntilMs

    suspend fun clearAll() {
        synchronized(lock) {
            slots.values.forEach { it.flow.value = null }
            val iter = slots.entries.iterator()
            while (iter.hasNext()) {
                if (iter.next().value.flow.subscriptionCount.value == 0) {
                    iter.remove()
                }
            }
        }
        tagInvalidatedAtMs.clear()
        diskCache?.clearAll()
        contentDiskCache?.clearAll()
    }

    suspend fun clearSessionDiskCache() {
        diskCache?.deleteByPrefix("s_")
        contentDiskCache?.deleteByPrefix("s_")
    }

    suspend fun clearUserDiskCache(userId: Long) {
        val prefix = "s_u${userId}_"
        diskCache?.deleteByPrefix(prefix)
        contentDiskCache?.deleteByPrefix(prefix)
    }

    /** Allow only current, validated content to enter the observable slot on a cold start. */
    suspend fun <T : Any> hydrateVerifiedContent(
        key: String, tags: Set<String>, codec: IgngSwrDiskCodec<T>, stamp: String,
        policy: IgngFreshnessPolicy, accepts: (T) -> Boolean,
    ): IgngCacheEntry<T>? {
        val scope = IgngCacheScope.SESSION_AWARE
        if (!codec.useContentDisk || !canUseDisk(scope, codec, stamp) || stamp != _sessionStamp.value) return null
        val diskKey = scopedDiskKey(codec.diskKey, scope, stamp)
        val raw = resolveDiskCache(codec)?.read(diskKey) ?: return null
        // A copy, disk write or LRU touch is not a new server verdict. Require the envelope timestamp.
        return finishHydration(key, scope, tags, codec, stamp, raw, 0L) { entry ->
            entry.isFresh(clockMs(), policy) && accepts(entry.data)
        }
    }

    /** Drain writes issued before the denial so they cannot recreate a revoked file. */
    suspend fun removeSessionContent(prefix: String, stamp: String, byPrefix: Boolean = false) {
        require(prefix.isNotBlank())
        val target = contentDiskCache ?: diskCache ?: return
        val diskPrefix = scopedDiskKey(prefix, IgngCacheScope.SESSION_AWARE, stamp)
        val lockPrefix = "${System.identityHashCode(target)}:$diskPrefix"
        val pending = synchronized(lock) { latestDiskWriteJobs.filterKeys { it.startsWith(lockPrefix) }.values.toList() }
        pending.forEach { it.join() }
        if (byPrefix) target.deleteByPrefix(diskPrefix) else target.delete(diskPrefix)
    }

    suspend fun clearContentDiskCache() {
        contentDiskCache?.clearAll()
    }

    suspend fun diskSizeBytes(): Long =
        (diskCache?.sizeBytes() ?: 0L) + (contentDiskCache?.sizeBytes() ?: 0L)

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> finishHydration(
        key: String,
        scope: IgngCacheScope,
        tags: Set<String>,
        diskCodec: IgngSwrDiskCodec<T>,
        stampAtStart: String,
        rawText: String,
        fileMtimeMs: Long,
        accept: ((IgngCacheEntry<T>) -> Boolean)? = null,
    ): IgngCacheEntry<T>? {
        val now = clockMs()
        val snapshot = decodeDiskEnvelope(rawText, fileMtimeMs, now)
        val decoded = diskCodec.decode(snapshot.payload) ?: return null
        val invalidatedByTag = tags.any { tag ->
            val invalidatedAt = tagInvalidatedAtMs[tag] ?: 0L
            invalidatedAt > 0L && (snapshot.fetchedAtMs <= 0L || invalidatedAt >= snapshot.fetchedAtMs)
        }
        val entry = IgngCacheEntry<Any>(
            data = decoded,
            fetchedAtMs = snapshot.fetchedAtMs,
            scope = scope,
            sessionStamp = if (scope == IgngCacheScope.PUBLIC) PUBLIC_SESSION_STAMP else stampAtStart,
            tags = tags,
            isFromDisk = true,
            dirty = invalidatedByTag,
            etag = snapshot.etag,
        )
        if (accept != null && !accept(entry as IgngCacheEntry<T>)) return null
        synchronized(lock) {
            if (scope != IgngCacheScope.PUBLIC && _sessionStamp.value != stampAtStart) return null
            val slot = slots.getOrPut(key) { CacheSlot(scope = scope) }
            val existing = slot.flow.value
            if (existing == null || !isEntryValidForSession(existing, scope, stampAtStart)) {
                slot.scope = scope
                slot.flow.value = entry
                evictOverflowLocked()
            } else {
                return existing as IgngCacheEntry<T>
            }
        }
        return entry as IgngCacheEntry<T>
    }

    private fun resolveDiskCache(codec: IgngSwrDiskCodec<*>): IgngLocalJsonCache? =
        if (codec.useContentDisk) (contentDiskCache ?: diskCache) else diskCache

    private fun canUseDisk(scope: IgngCacheScope, codec: IgngSwrDiskCodec<*>, stamp: String): Boolean {
        if (resolveDiskCache(codec) == null) return false
        if (scope != IgngCacheScope.USER_ONLY) return true
        if (!codec.allowUserOnlyDisk) return false
        val bucket = stamp.substringBefore(":e:")
        return bucket.startsWith("u") && bucket.length > 1
    }

    private fun encodeDiskEnvelope(payload: String, fetchedAtMs: Long, etag: String?): String {
        val header = buildJsonObject {
            put("fetched_at_ms", fetchedAtMs)
            if (!etag.isNullOrBlank()) put("etag", etag)
        }.toString()
        return "$DISK_ENVELOPE_PREFIX$header\n$payload"
    }

    private fun decodeDiskEnvelope(raw: String, fileMtimeMs: Long, nowMs: Long): DecodedDiskSnapshot {
        if (raw.startsWith(DISK_ENVELOPE_PREFIX)) {
            val nl = raw.indexOf('\n')
            if (nl > DISK_ENVELOPE_PREFIX.length) {
                val headerText = raw.substring(DISK_ENVELOPE_PREFIX.length, nl)
                val payload = raw.substring(nl + 1)
                val parsed = runCatching { IgngJson.instance.parseToJsonElement(headerText).jsonObject }.getOrNull()
                if (parsed != null) {
                    val headerTs = parsed["fetched_at_ms"]?.jsonPrimitive?.longOrNull ?: 0L
                    val etag = parsed["etag"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    val bestTs = maxOf(headerTs, fileMtimeMs).takeIf { it in 1L..nowMs }
                        ?: headerTs.takeIf { it in 1L..nowMs }
                        ?: fileMtimeMs.takeIf { it in 1L..nowMs }
                        ?: 0L
                    return DecodedDiskSnapshot(payload = payload, fetchedAtMs = bestTs, etag = etag)
                }
            }
        }
        val mtime = fileMtimeMs.takeIf { it in 1L..nowMs } ?: 0L
        return DecodedDiskSnapshot(payload = raw, fetchedAtMs = mtime, etag = null)
    }

    private fun isEntryValidForSession(
        entry: IgngCacheEntry<*>,
        requestedScope: IgngCacheScope,
        currentStamp: String,
    ): Boolean {
        if (requestedScope == IgngCacheScope.PUBLIC && entry.scope == IgngCacheScope.PUBLIC) {
            return true
        }
        return entry.sessionStamp == currentStamp
    }

    private fun scopedDiskKey(baseKey: String, scope: IgngCacheScope, stamp: String): String =
        if (scope == IgngCacheScope.PUBLIC) {
            "p_$baseKey"
        } else {
            val userBucket = stamp.substringBefore(":e:").ifBlank { "guest" }
            "s_${userBucket}_$baseKey"
        }

    private fun evictOverflowLocked() {
        if (slots.size <= maxEntries) return
        val iter = slots.entries.iterator()
        while (iter.hasNext() && slots.size > maxEntries) {
            val (_, slot) = iter.next()
            if (slot.flow.subscriptionCount.value == 0) {
                slot.flow.value = null
                iter.remove()
            }
        }
    }

    companion object {
        private const val DEFAULT_SESSION_STAMP = "guest:e:0"
        private const val PUBLIC_SESSION_STAMP = "public"
        private const val DISK_ENVELOPE_PREFIX = "__IGNG_SWR_V2__ "

        fun buildSessionStamp(
            userId: Long?,
            sessionEpoch: Int,
            authStatusName: String,
        ): String = if (userId == null) {
            "guest:e:$sessionEpoch:$authStatusName"
        } else {
            "u$userId:e:$sessionEpoch:$authStatusName"
        }
    }
}
