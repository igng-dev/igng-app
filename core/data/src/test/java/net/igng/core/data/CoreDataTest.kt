package net.igng.core.data

import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.serializer
import net.igng.core.model.CoreDailyLoginDto
import net.igng.core.model.CoreDeviceSessionDto
import net.igng.core.model.FamilySharedAccountHint
import net.igng.core.network.ApiException
import net.igng.core.network.IgngJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreDataTest {
    @Test
    fun localJsonCacheWritesReadsMeasuresAndClearsAtomically() = runTest {
        val dir = Files.createTempDirectory("igng-cache-test").toFile()
        try {
            val cache = IgngLocalJsonCache(dir)
            assertEquals(0L, cache.sizeBytes())
            cache.write("bootstrap/v1", """{"ok":true}""")
            assertEquals("""{"ok":true}""", cache.read("bootstrap/v1"))
            val withTs = cache.readWithTimestamp("bootstrap/v1")
            assertNotNull(withTs)
            assertEquals("""{"ok":true}""", withTs!!.first)
            assertTrue(withTs.second > 0L)
            assertTrue(cache.sizeBytes() > 0L)
            cache.delete("bootstrap/v1")
            assertNull(cache.read("bootstrap/v1"))
            cache.write("s_user1_a", "12345")
            cache.write("p_pub_b", "67890")
            cache.deleteByPrefix("s_")
            assertNull(cache.read("s_user1_a"))
            assertEquals("67890", cache.read("p_pub_b"))
            cache.clearAll()
            assertEquals(0L, cache.sizeBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun cancellingOneCacheWaiterLeavesTheSharedProducerAvailable() = runTest {
        val cache = IgngSwrCache(cacheScope = backgroundScope)
        val requested = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val fetchCount = AtomicInteger()

        suspend fun load(): Result<String> = cache.fetch("shared") {
            fetchCount.incrementAndGet()
            requested.complete(Unit)
            finish.await()
            Result.success("published")
        }

        val first = async { load() }
        requested.await()
        val second = async { load() }
        first.cancel()
        finish.complete(Unit)

        assertEquals("published", second.await().getOrThrow())
        assertEquals(1, fetchCount.get())
    }

    @Test
    fun swrCacheHonorsFreshTtlSoftInvalidationPatchAndSingleFlight() = runTest {
        val now = AtomicLong(10_000L)
        val cache = IgngSwrCache(clockMs = { now.get() }, cacheScope = backgroundScope)
        val fetchCount = AtomicInteger(0)

        // Concurrent calls coalesce onto a single in-flight fetch
        val results = (1..5).map {
            async {
                cache.fetch(
                    key = "feed:latest",
                    scope = IgngCacheScope.SESSION_AWARE,
                    policy = IgngFreshnessPolicy(freshTtlMs = 60_000L),
                    tags = setOf("feed"),
                ) {
                    delay(40L)
                    Result.success("v${fetchCount.incrementAndGet()}")
                }
            }
        }.awaitAll()

        assertEquals(1, fetchCount.get())
        assertTrue(results.all { it.getOrNull() == "v1" })
        assertEquals("v1", cache.peek<String>("feed:latest")?.data)

        // Within TTL -> zero network fetch
        now.addAndGet(30_000L)
        val cached = cache.fetch(
            key = "feed:latest",
            policy = IgngFreshnessPolicy(freshTtlMs = 60_000L),
        ) {
            Result.success("v${fetchCount.incrementAndGet()}")
        }
        assertEquals("v1", cached.getOrNull())
        assertEquals(1, fetchCount.get())

        // Optimistic patch updates memory & StateFlow synchronously
        cache.patch<String>("feed:latest") { "$it-patched" }
        assertEquals("v1-patched", cache.peek<String>("feed:latest")?.data)

        // Soft invalidation preserves data (zero flicker) while forcing next fetch
        cache.markStale("feed")
        val staleEntry = cache.peek<String>("feed:latest")
        assertNotNull(staleEntry)
        assertEquals("v1-patched", staleEntry!!.data)
        assertTrue(staleEntry.dirty)

        // Next fetch runs even within TTL and replaces stale data
        val refreshed = cache.fetch(
            key = "feed:latest",
            policy = IgngFreshnessPolicy(freshTtlMs = 60_000L),
            tags = setOf("feed"),
        ) {
            Result.success("v${fetchCount.incrementAndGet()}")
        }
        assertEquals("v2", refreshed.getOrNull())
        assertEquals(2, fetchCount.get())
        assertFalse(cache.peek<String>("feed:latest")!!.dirty)

        // Failure never wipes existing good cached data
        now.addAndGet(90_000L)
        val failed = cache.fetch<String>(
            key = "feed:latest",
            policy = IgngFreshnessPolicy(freshTtlMs = 60_000L),
        ) {
            Result.failure(RuntimeException("offline"))
        }
        assertTrue(failed.isFailure)
        assertEquals("v2", cache.peek<String>("feed:latest")?.data)
    }

    @Test
    fun swrCacheIsolatesSessionsAndProtectsAgainstStaleSessionWriteback() = runTest {
        val now = AtomicLong(1_000L)
        val cache = IgngSwrCache(clockMs = { now.get() }, cacheScope = backgroundScope)

        cache.updateSessionStamp(IgngSwrCache.buildSessionStamp(101L, 1, "ACTIVE"))
        cache.put("public:rules", "rules-v1", scope = IgngCacheScope.PUBLIC)
        cache.put("user:inbox", "inbox-u101", scope = IgngCacheScope.USER_ONLY)
        cache.put("session:feed", "feed-u101", scope = IgngCacheScope.SESSION_AWARE)

        // Start a slow fetch under user 101, then switch to user 202 before it completes
        val staleCall = async {
            cache.fetch(
                key = "user:profile",
                scope = IgngCacheScope.USER_ONLY,
            ) {
                delay(60L)
                Result.success("profile-u101")
            }
        }
        delay(15L)
        cache.updateSessionStamp(IgngSwrCache.buildSessionStamp(202L, 2, "ACTIVE"))
        assertEquals("session_changed", (staleCall.await().exceptionOrNull() as? ApiException)?.errorCode)

        // Public cache survives account switch; private/session caches are evicted and stale writeback ignored
        assertEquals("rules-v1", cache.peek<String>("public:rules", IgngCacheScope.PUBLIC)?.data)
        assertNull(cache.peek<String>("user:inbox", IgngCacheScope.USER_ONLY))
        assertNull(cache.peek<String>("session:feed", IgngCacheScope.SESSION_AWARE))
        assertNull(cache.peek<String>("user:profile", IgngCacheScope.USER_ONLY))
    }

    @Test
    fun swrCacheHydratesDiskWithTimestampAndTracksRateLimitBackoff() = runTest {
        val dir = Files.createTempDirectory("igng-swr-disk-test").toFile()
        try {
            val now = AtomicLong(System.currentTimeMillis())
            val disk = IgngLocalJsonCache(dir)
            val codec = jsonDiskCodec("catalog", String.serializer())
            val writer = IgngSwrCache(diskCache = disk, clockMs = { now.get() }, cacheScope = backgroundScope)
            val writeRes = writer.fetch(
                key = "wiki:catalog",
                scope = IgngCacheScope.PUBLIC,
                policy = IgngFreshnessPolicy.Static,
                diskCodec = codec,
            ) {
                Result.success("catalog-body")
            }
            assertEquals("catalog-body", writeRes.getOrNull())

            // New cold-start cache instance hydrates from disk synchronously via warm-up
            val reader = IgngSwrCache(diskCache = disk, clockMs = { System.currentTimeMillis() }, cacheScope = backgroundScope)
            val hydrated = reader.hydrateFromDisk(
                key = "wiki:catalog",
                scope = IgngCacheScope.PUBLIC,
                diskCodec = codec,
            )
            assertNotNull(hydrated)
            assertEquals("catalog-body", hydrated!!.data)
            assertTrue(hydrated.isFresh(System.currentTimeMillis(), IgngFreshnessPolicy.Static))

            // HTTP 429 triggers prefetch backoff
            assertTrue(reader.isPrefetchAllowed())
            reader.fetch<String>(key = "rate:limited", scope = IgngCacheScope.PUBLIC) {
                Result.failure(ApiException(429, "rate_limit.exceeded", "too many requests"))
            }
            assertFalse(reader.isPrefetchAllowed())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun coreV1ModelsRoundTripWithFractionalMultiplierAndFamilyHints() {
        val daily = IgngJson.instance.decodeFromString(
            CoreDailyLoginDto.serializer(),
            """{"awarded":true,"exp":250,"base_exp":200,"multiplier":1.25,"level":8,"period":"2026-11-24"}""",
        )
        assertTrue(daily.awarded)
        assertEquals(1.25, daily.multiplier, 0.0001)

        val dev = IgngJson.instance.decodeFromString(
            CoreDeviceSessionDto.serializer(),
            """{"id":"dev_1","device_name":"Pixel","is_current":true}""",
        )
        assertEquals("Pixel", dev.deviceName)
        assertTrue(dev.isCurrent)

        val hint = FamilySharedAccountHint(
            userId = 1024L,
            username = "linmo",
            nickname = "林墨",
            sourcePackage = "org.example.sibling",
            sourceAppName = "IGNG Sibling",
            isActiveInSource = true,
        )
        assertEquals("林墨", hint.displayName)
    }

    @Test
    fun localJsonCacheEnforcesLruFileAndByteLimits() = runTest {
        val dir = Files.createTempDirectory("igng-lru-cache-test").toFile()
        try {
            val cache = IgngLocalJsonCache(dir = dir, maxBytes = 60L, maxFiles = 2)
            cache.write("a", "12345678901234567890")
            cache.touch("a", 1_000L)
            cache.write("b", "12345678901234567890")
            cache.touch("b", 2_000L)
            cache.write("c", "12345678901234567890")
            assertNull(cache.read("a"))
            assertNotNull(cache.read("b"))
            assertNotNull(cache.read("c"))
            assertTrue(cache.sizeBytes() <= 60L)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun swrCacheSupportsOptInUserOnlyDiskConditional304AndContentDiskBucket() = runTest {
        val coreDir = Files.createTempDirectory("igng-swr-core-test").toFile()
        val contentDir = Files.createTempDirectory("igng-swr-content-test").toFile()
        try {
            val now = AtomicLong(1_000_000L)
            val coreDisk = IgngLocalJsonCache(coreDir)
            val contentDisk = IgngLocalJsonCache(contentDir, maxBytes = 1024L * 1024L, maxFiles = 32)
            val userCodec = jsonDiskCodec("shelf", String.serializer(), allowUserOnlyDisk = true)
            val forbiddenUserCodec = jsonDiskCodec("devices", String.serializer(), allowUserOnlyDisk = false)
            val contentCodec = jsonDiskCodec("chapter_1", String.serializer(), useContentDisk = true)

            val cache = IgngSwrCache(
                diskCache = coreDisk,
                contentDiskCache = contentDisk,
                clockMs = { now.get() },
                cacheScope = backgroundScope,
            )

            // Guest session must NEVER persist USER_ONLY even when allowUserOnlyDisk = true
            cache.updateSessionStamp(IgngSwrCache.buildSessionStamp(null, 1, "SIGNED_OUT"))
            cache.fetchConditional(
                key = "user:shelf",
                scope = IgngCacheScope.USER_ONLY,
                policy = IgngFreshnessPolicy(300_000L),
                diskCodec = userCodec,
            ) {
                Result.success(IgngConditionalFetchResult.Modified("guest-nope", "\"e0\""))
            }
            assertEquals(0L, coreDisk.sizeBytes())

            // Authenticated user 101 persists opt-in USER_ONLY with ETag, while non-opt-in stays memory-only
            cache.updateSessionStamp(IgngSwrCache.buildSessionStamp(101L, 2, "ACTIVE"))
            val receivedEtags = mutableListOf<String?>()
            val firstRes = cache.fetchConditional(
                key = "user:shelf",
                scope = IgngCacheScope.USER_ONLY,
                policy = IgngFreshnessPolicy(300_000L),
                tags = setOf("shelf"),
                diskCodec = userCodec,
            ) { etag ->
                receivedEtags += etag
                Result.success(IgngConditionalFetchResult.Modified("shelf-u101-v1", "\"etag-1\""))
            }
            assertEquals("shelf-u101-v1", firstRes.getOrNull())
            assertEquals(listOf<String?>(null), receivedEtags)
            assertTrue(coreDisk.sizeBytes() > 0L)

            cache.fetch(
                key = "user:devices",
                scope = IgngCacheScope.USER_ONLY,
                policy = IgngFreshnessPolicy(30_000L),
                diskCodec = forbiddenUserCodec,
            ) {
                Result.success("secret-device-list")
            }

            // Content codec routes into bounded contentDiskCache
            cache.fetchConditional(
                key = "chapter:1",
                scope = IgngCacheScope.SESSION_AWARE,
                policy = IgngFreshnessPolicy(86_400_000L),
                tags = setOf("work_1"),
                diskCodec = contentCodec,
            ) {
                Result.success(IgngConditionalFetchResult.Modified("chapter-body-1", "\"chap-etag-1\""))
            }
            assertTrue(contentDisk.sizeBytes() > 0L)

            // Cold restart under user 101 hydrates USER_ONLY shelf synchronously with ETag intact
            val coldCache = IgngSwrCache(
                diskCache = coreDisk,
                contentDiskCache = contentDisk,
                clockMs = { now.get() },
                cacheScope = backgroundScope,
            )
            coldCache.updateSessionStamp(IgngSwrCache.buildSessionStamp(101L, 3, "ACTIVE"))
            val hydratedShelf = coldCache.hydrateFromDiskSync(
                key = "user:shelf",
                scope = IgngCacheScope.USER_ONLY,
                tags = setOf("shelf"),
                diskCodec = userCodec,
            )
            assertNotNull(hydratedShelf)
            assertEquals("shelf-u101-v1", hydratedShelf!!.data)
            assertEquals("\"etag-1\"", hydratedShelf.etag)
            assertNull(
                coldCache.hydrateFromDiskSync(
                    key = "user:devices",
                    scope = IgngCacheScope.USER_ONLY,
                    diskCodec = forbiddenUserCodec,
                ),
            )

            // Advance past 5m TTL -> conditional fetch sends stored ETag and renews on 304 without replacing data
            now.addAndGet(360_000L)
            var sentEtagOnRevalidate: String? = null
            val revalidated = coldCache.fetchConditional(
                key = "user:shelf",
                scope = IgngCacheScope.USER_ONLY,
                policy = IgngFreshnessPolicy(300_000L),
                tags = setOf("shelf"),
                diskCodec = userCodec,
            ) { etag ->
                sentEtagOnRevalidate = etag
                Result.success(IgngConditionalFetchResult.NotModified("\"etag-1\""))
            }
            assertEquals("\"etag-1\"", sentEtagOnRevalidate)
            assertEquals("shelf-u101-v1", revalidated.getOrNull())
            assertTrue(coldCache.peek<String>("user:shelf", IgngCacheScope.USER_ONLY)!!.isFresh(now.get(), IgngFreshnessPolicy(300_000L)))

            // Tag invalidation marks cold disk entries dirty upon subsequent hydration
            coldCache.markStale("work_1")
            val hydratedChap = coldCache.hydrateFromDisk(
                key = "chapter:1",
                scope = IgngCacheScope.SESSION_AWARE,
                tags = setOf("work_1"),
                diskCodec = contentCodec,
            )
            assertNotNull(hydratedChap)
            assertEquals("chapter-body-1", hydratedChap!!.data)
            assertTrue(hydratedChap.dirty)

            // User 202 cannot read user 101's disk bucket, and clearUserDiskCache wipes user 101 cleanly
            coldCache.updateSessionStamp(IgngSwrCache.buildSessionStamp(202L, 4, "ACTIVE"))
            assertNull(
                coldCache.hydrateFromDiskSync(
                    key = "user:shelf",
                    scope = IgngCacheScope.USER_ONLY,
                    diskCodec = userCodec,
                ),
            )
            coldCache.clearUserDiskCache(101L)
            assertEquals(0L, coreDisk.sizeBytes())
            assertEquals(0L, contentDisk.sizeBytes())
        } finally {
            coreDir.deleteRecursively()
            contentDir.deleteRecursively()
        }
    }

    @Test
    fun swrCachePersistsBackToBackMutationsInOrder() = runTest {
        val dir = Files.createTempDirectory("igng-swr-order-test").toFile()
        try {
            val now = AtomicLong(10_000L)
            val disk = IgngLocalJsonCache(dir)
            val codec = jsonDiskCodec("shelf", String.serializer(), allowUserOnlyDisk = true)
            val cache = IgngSwrCache(diskCache = disk, clockMs = { now.get() }, cacheScope = backgroundScope)
            cache.updateSessionStamp(IgngSwrCache.buildSessionStamp(7L, 1, "ACTIVE"))

            cache.put("user:shelf", "v0", scope = IgngCacheScope.USER_ONLY, diskCodec = codec)
            repeat(20) { idx ->
                cache.patchAndPersist<String>(
                    key = "user:shelf",
                    scope = IgngCacheScope.USER_ONLY,
                    diskCodec = codec,
                ) { "v${idx + 1}" }
            }
            backgroundScope.coroutineContext.job.children.toList().joinAll()

            val cold = IgngSwrCache(diskCache = disk, clockMs = { now.get() }, cacheScope = backgroundScope)
            cold.updateSessionStamp(IgngSwrCache.buildSessionStamp(7L, 2, "ACTIVE"))
            val hydrated = cold.hydrateFromDiskSync(
                key = "user:shelf",
                scope = IgngCacheScope.USER_ONLY,
                diskCodec = codec,
            )
            assertNotNull(hydrated)
            assertEquals("v20", hydrated!!.data)
        } finally {
            dir.deleteRecursively()
        }
    }
}
