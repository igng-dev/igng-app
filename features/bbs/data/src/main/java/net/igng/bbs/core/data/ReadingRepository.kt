package net.igng.bbs.core.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import net.igng.bbs.core.model.*
import net.igng.core.model.SavedAccount
import net.igng.core.network.ApiResult
import net.igng.core.network.IgngHttpClient
import net.igng.core.network.IgngJson
import java.time.Instant
import kotlin.math.roundToInt

private val Context.readingStore by preferencesDataStore("bbs_reading_sync_v1")

@Serializable
data class PendingRead(val epoch: Int, val op: ReadingOp, val sent: Boolean = false)

@Serializable
data class ReadingConflict(val local: LocalReadingHistoryEntry, val remote: ReadingProgress)

@Serializable
data class ReadingCache(
    val epoch: Int = -1,
    val paused: Boolean = false,
    val entries: List<LocalReadingHistoryEntry> = emptyList(),
    val queue: List<PendingRead> = emptyList(),
    val conflicts: List<ReadingConflict> = emptyList(),
    val message: String? = null,
    val syncedAt: Long = 0,
    val offline: Boolean = false,
    val acknowledged: Map<String, Int> = emptyMap(),
) {
    fun enqueue(item: PendingRead): ReadingCache {
        val op = item.op
        // Never mutate a payload after its first transmission, even if the response was lost.
        val prior = queue.lastOrNull { it.op.postId == op.postId }
        if (op.action == "read" && prior?.op?.action == "read" && !prior.sent &&
            prior.epoch == item.epoch && prior.op.seconds + op.seconds <= 180 &&
            prior.op.readAt?.take(10) == op.readAt?.take(10)) {
            val merged = op.copy(seconds = prior.op.seconds + op.seconds, visit = prior.op.visit || op.visit,
                maxPercent = maxOf(op.maxPercent, prior.op.maxPercent), completed = op.completed || prior.op.completed)
            return copy(queue = queue - prior + item.copy(op = merged))
        }
        return copy(queue = queue + item)
    }

    fun nextBatch(): List<PendingRead> {
        val first = queue.firstOrNull() ?: return emptyList()
        if (first.op.postId == null) return listOf(first)
        // Do not mix removals with writes. A temporary rollout pause on writes
        // must never block privacy operations for other articles.
        val ready = queue.takeWhile { it.epoch == first.epoch && it.op.postId != null }
            .distinctBy { it.op.postId }
        return ready.filter { it.op.action == "remove" }.ifEmpty { ready }.take(20)
    }

    fun acknowledge(batch: List<PendingRead>, result: ReadingReceipt): ReadingCache {
        var next = copy(paused = result.paused, epoch = result.epoch, offline = false)
        for (request in batch) {
            val op = request.op
            val reply = result.items.first { it.opId == op.opId }
            val id = op.postId
            next = next.copy(queue = next.queue.filterNot { it.op.opId == op.opId })
            if (request.epoch != result.epoch) {
                next = next.copy(entries = emptyList(), acknowledged = emptyMap(), conflicts = emptyList(), queue = next.queue.filter { it.epoch == result.epoch })
                continue
            }
            if (reply.status in listOf("saved", "duplicate")) {
                if (id == null) continue
                val local = next.entries.find { it.postId == id }
                val pending = next.queue.any { it.op.postId == id }
                next = next.copy(
                    acknowledged = if (op.action == "read") next.acknowledged + (id to reply.revision)
                        else next.acknowledged - id,
                    entries = next.entries.map { if (it != local) it else it.copy(
                        revision = reply.revision,
                        completed = if (pending) it.completed else reply.progress?.completed ?: it.completed,
                    ) },
                    queue = next.queue.map { if (it.op.postId == id && !it.sent)
                        it.copy(op = it.op.copy(revision = reply.revision)) else it },
                )
            } else {
                val local = next.entries.find { it.postId == id }
                val removing = op.action == "remove" || next.queue.any { it.op.postId == id && it.op.action == "remove" }
                val conflict = if (reply.status == "conflict" && op.action == "read" && local != null &&
                    reply.progress != null && reply.progress!!.postVersion == op.postVersion)
                    ReadingConflict(local, reply.progress!!) else null
                next = next.copy(
                    entries = next.entries.filterNot { it.postId == id },
                    queue = next.queue.filterNot { it.op.postId == id },
                    conflicts = next.conflicts.filterNot { it.local.postId == id } + listOfNotNull(conflict),
                    message = when {
                        removing -> "部分记录已变化，未移除，请刷新后重试"
                        reply.status == "invalid" -> "有记录未能同步，请刷新后重试"
                        else -> next.message
                    },
                )
            }
        }
        return next
    }
}

class ReadingRepository(
    context: Context,
    private val http: IgngHttpClient,
    private val account: StateFlow<SavedAccount?>,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
) {
    private val store = context.applicationContext.readingStore
    private val json = IgngJson.instance
    private val network = Mutex()
    private fun key(uid: Long?) = stringPreferencesKey(uid?.let { "user_$it" } ?: "guest")
    private fun decode(raw: String?) = raw?.let { json.decodeFromString(ReadingCache.serializer(), it) } ?: ReadingCache()
    fun cache(uid: Long?) = store.data.map { decode(it[key(uid)]) }.distinctUntilChanged()
    private suspend fun update(uid: Long?, transform: (ReadingCache) -> ReadingCache) {
        store.edit { data ->
            val k = key(uid)
            data[k] = json.encodeToString(ReadingCache.serializer(), transform(decode(data[k])))
        }
    }

    suspend fun page(uid: Long, status: String = "all", q: String = "", cursor: String? = null, month: String? = null): ReadingPage? {
        if (account.value?.userId != uid) return null
        val response = http.get<ReadingPage>("/bbs/me/history",
            mapOf("q" to q, "status" to status, "cursor" to cursor, "month" to month), requireAuth = true)
        return (response as? ApiResult.Success)?.data?.takeIf { it.accountId == "usr_$uid" && account.value?.userId == uid }
    }

    private suspend fun send(uid: Long, epoch: Int, ops: List<ReadingOp>): ReadingReceipt? {
        if (account.value?.userId != uid) return null
        val result = http.post<ReadingBatch, ReadingReceipt>("/bbs/me/history/sync", ReadingBatch("usr_$uid", epoch, ops))
        return (result as? ApiResult.Success)?.data?.takeIf { receipt ->
            ops.all { op -> receipt.items.any { it.opId == op.opId } }
        }
    }

    private suspend fun drain(uid: Long): Boolean {
        while (account.value?.userId == uid) {
            var batch = emptyList<PendingRead>()
            update(uid) { state ->
                batch = state.nextBatch()
                if (batch.isEmpty()) return@update state
                state.copy(queue = state.queue.map { if (it in batch) it.copy(sent = true) else it })
            }
            if (batch.isEmpty()) return true
            val result = send(uid, batch.first().epoch, batch.map { it.op }) ?: return false
            update(uid) { it.acknowledge(batch, result) }
        }
        return false
    }

    fun refresh(uid: Long? = account.value?.userId) {
        if (uid != null) scope.launch { synchronize(uid) }
    }

    suspend fun synchronize(uid: Long) = network.withLock {
        if (account.value?.userId != uid) return@withLock
        val page = if (drain(uid)) page(uid) else null
        if (page == null) {
            update(uid) { it.copy(offline = true) }
            return@withLock
        }
        val fresh = page.items.mapNotNull { it.local() }
        val extra = if (page.cursor != null && fresh.none { !it.completed && it.progressRatio > 0 })
            page(uid, "resume")?.items?.firstOrNull()?.local() else null
        update(uid) { current ->
            val pending = current.queue.filter { it.epoch == page.epoch }
            val ids = pending.map { it.op.postId }.toSet()
            val local = current.entries.filter { it.postId in ids }
            val entries = (local + (fresh + listOfNotNull(extra)).filterNot { it.postId in ids }).distinctBy { it.postId }
            current.copy(epoch = page.epoch, paused = page.paused || pending.any { it.op.action == "pause" },
                acknowledged = current.acknowledged.filter { (id, revision) ->
                    page.epoch == current.epoch && entries.any { it.postId == id && it.revision == revision }
                },
                queue = pending, entries = entries, offline = false, syncedAt = System.currentTimeMillis(),
                conflicts = current.conflicts.filter { c -> fresh.any { it.postId == c.local.postId && it.revision == c.remote.revision } })
        }
    }

    init {
        scope.launch {
            account.map { it?.userId }.distinctUntilChanged().collectLatest { uid ->
                if (uid == null) return@collectLatest
                cache(uid).map { it.queue.isNotEmpty() }.distinctUntilChanged().collect { dirty ->
                    if (!dirty) return@collect
                    var wait = 25_000L
                    while (cache(uid).first().queue.isNotEmpty()) {
                        delay(wait)
                        if (cache(uid).first().queue.isEmpty()) break
                        synchronize(uid)
                        wait = (wait * 2).coerceAtMost(300_000L)
                    }
                }
            }
        }
    }

    suspend fun record(uid: Long?, state: ReadingState?, entry: LocalReadingHistoryEntry, seconds: Int, visit: Boolean) {
        if (uid != account.value?.userId || (uid != null && state?.accountId != "usr_$uid")) return
        update(uid) { cache ->
            if (cache.paused || state?.paused == true || (state != null && cache.epoch > state.epoch) ||
                cache.conflicts.any { it.local.postId == entry.postId } ||
                cache.queue.any { it.op.action == "remove" && it.op.postId == entry.postId }) return@update cache
            val existing = cache.entries.firstOrNull { it.postId == entry.postId }
            // Only an acknowledgement of our own stream may advance its revision.
            val revision = existing?.revision?.takeIf { existing.postVersion == entry.postVersion &&
                existing.revision == cache.acknowledged[entry.postId] } ?: 0
            val saved = entry.copy(revision = maxOf(revision, entry.revision))
            val local = cache.copy(entries = (listOf(saved) + cache.entries.filterNot { it.postId == entry.postId }).take(100))
            if (uid == null || state == null) return@update local
            local.copy(epoch = state.epoch).enqueue(PendingRead(state.epoch, ReadingOp(
                "read", postId = entry.postId, revision = saved.revision, postVersion = state.postVersion,
                readAt = Instant.ofEpochMilli(entry.visitedAtEpochMs).toString(),
                percent = (entry.progressRatio * 100).roundToInt(), maxPercent = entry.maxPercent,
                anchor = entry.anchor, completed = entry.completed, seconds = seconds, visit = visit,
            )))
        }
    }

    suspend fun control(uid: Long?, op: ReadingOp): Boolean {
        if (uid != account.value?.userId) return false
        if (uid == null) {
            update(null) { it.copy(paused = op.action == "pause" || (it.paused && op.action != "resume"),
                entries = if (op.action == "clear") emptyList() else it.entries) }
            if (op.action == "clear") settings.clearReadingHistory(null)
            return true
        }
        return network.withLock {
            val current = cache(uid).first()
            if (current.epoch < 0) return@withLock false
            val receipt = send(uid, current.epoch, listOf(op))
            if (receipt == null && op.action == "pause") {
                update(uid) { it.copy(paused = true, queue = listOf(PendingRead(current.epoch, op)), offline = true) }
                return@withLock true
            }
            if (receipt?.items?.singleOrNull()?.status != "saved") return@withLock false
            update(uid) { it.copy(epoch = receipt.epoch, paused = receipt.paused, queue = emptyList(),
                entries = emptyList(), acknowledged = emptyMap(), conflicts = emptyList(), message = null) }
            if (op.action == "clear") settings.clearReadingHistory(uid)
            true
        }
    }

    suspend fun remove(uid: Long?, rows: List<LocalReadingHistoryEntry>) {
        if (uid == null) settings.removeReadingHistory(null, rows.map { it.postId }.toSet())
        val ids = rows.map { it.postId }.toSet()
        update(uid) { current ->
            val keep = current.queue.filterNot { it.op.postId in ids && !it.sent }
            val deletes = if (uid == null) emptyList() else rows.map {
                PendingRead(current.epoch, ReadingOp("remove", postId = it.postId, revision = it.revision))
            }
            current.copy(entries = current.entries.filterNot { it.postId in ids }, queue = keep + deletes,
                conflicts = current.conflicts.filterNot { it.local.postId in ids }, message = null)
        }
    }

    suspend fun merge(uid: Long, source: Long?, rows: List<LocalReadingHistoryEntry>): Boolean = network.withLock {
        if (account.value?.userId != uid || (source != null && source != uid)) return@withLock false
        val current = cache(uid).first()
        if (current.epoch < 0 || current.paused) return@withLock false
        for (part in rows.chunked(20)) {
            val result = send(uid, current.epoch, part.map {
                ReadingOp("import", postId = it.postId, percent = (it.progressRatio * 100).roundToInt().coerceIn(0, 100),
                    readAt = Instant.ofEpochMilli(it.visitedAtEpochMs).toString())
            }) ?: return@withLock false
            if (result.items.any { it.status !in listOf("saved", "duplicate", "skipped", "unavailable") }) return@withLock false
        }
        settings.clearReadingHistory(source)
        if (source == null) update(null) { it.copy(entries = emptyList()) }
        true
    }

    suspend fun resolve(uid: Long, conflict: ReadingConflict, local: Boolean) {
        update(uid) { state ->
            val next = state.copy(conflicts = state.conflicts - conflict)
            if (!local) return@update next
            val row = conflict.local
            next.enqueue(PendingRead(state.epoch, ReadingOp("read", postId = row.postId, revision = conflict.remote.revision,
                postVersion = row.postVersion, percent = (row.progressRatio * 100).roundToInt(),
                maxPercent = row.maxPercent, anchor = row.anchor, readAt = Instant.now().toString())))
        }
    }
}
