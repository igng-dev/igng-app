package net.igng.ink.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import net.igng.core.network.IgngJson
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkLocalReadRecord
import net.igng.ink.core.model.InkPendingBookmarkDelete
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

private val Context.inkPrefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "igng_ink_preferences")

/**
 * Pure local reading history merge & sync-flag helpers shared by [InkSettingsRepository] and unit tests.
 */
object InkLocalReadHistoryLogic {
    fun storageKeyName(userId: Long?): String =
        if (userId != null && userId > 0L) "local_read_history_u${userId}_v1" else "local_read_history_v1"

    fun mergeRecord(
        existing: List<InkLocalReadRecord>,
        record: InkLocalReadRecord,
        secondsDelta: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
        maxEntries: Int = 60,
    ): List<InkLocalReadRecord> {
        val prev = existing.find { it.workId == record.workId }
        if (prev != null && nowMs <= prev.updatedAtMs) {
            val seconds = secondsDelta.coerceAtLeast(0)
            return if (seconds == 0) existing else existing.map {
                if (it.workId == record.workId) it.copy(seconds = it.seconds + seconds) else it
            }
        }
        val nextNodeId = record.nodeId?.takeIf { it.isNotBlank() } ?: prev?.nodeId
        val sameNode = prev != null && !nextNodeId.isNullOrBlank() && prev.nodeId == nextNodeId
        val nextEpisodeNodeId = record.episodeNodeId?.takeIf { it.isNotBlank() }
            ?: (if (sameNode) prev?.episodeNodeId else null)
            ?: nextNodeId
        val nextBlockId = when {
            !record.blockId.isNullOrBlank() -> record.blockId
            sameNode -> prev?.blockId
            else -> null
        }
        val merged = InkLocalReadRecord(
            workId = record.workId,
            title = record.title.ifBlank { prev?.title ?: "作品 #${record.workId}" },
            type = record.type.ifBlank { prev?.type ?: "MANUSCRIPT" },
            coverUrl = record.coverUrl ?: prev?.coverUrl,
            authorName = record.authorName ?: prev?.authorName,
            nodeId = nextNodeId,
            episodeNodeId = nextEpisodeNodeId,
            nodeTitle = record.nodeTitle?.takeIf { it.isNotBlank() } ?: (if (sameNode) prev?.nodeTitle else null),
            nodeIndex = record.nodeIndex ?: (if (sameNode) prev?.nodeIndex else null),
            nodeTotal = record.nodeTotal ?: prev?.nodeTotal,
            blockId = nextBlockId,
            offset = record.offset.coerceIn(0.0, 1.0),
            seconds = (prev?.seconds ?: 0) + secondsDelta.coerceAtLeast(0),
            updatedAtMs = nowMs,
            pendingSync = record.pendingSync,
        )
        return (listOf(merged) + existing.filterNot { it.workId == record.workId }).take(maxEntries)
    }

    fun markSynced(
        existing: List<InkLocalReadRecord>,
        syncedWorkTimestamps: Map<Int, Long>,
    ): List<InkLocalReadRecord> {
        if (syncedWorkTimestamps.isEmpty()) return existing
        return existing.map { item ->
            val syncedAt = syncedWorkTimestamps[item.workId]
            if (item.pendingSync && syncedAt != null && item.updatedAtMs <= syncedAt) {
                item.copy(pendingSync = false)
            } else {
                item
            }
        }
    }
}

/**
 * Pure offline bookmark merging helpers shared by [InkSettingsRepository], UI, and unit tests.
 */
object InkOfflineBookmarkLogic {
    fun scopeKeyForUser(userId: Long?): String =
        if (userId != null && userId > 0L) "u$userId" else "guest"

    fun samePosition(a: InkBookmarkDto, b: InkBookmarkDto): Boolean =
        a.nodeId == b.nodeId &&
            a.blockId == b.blockId &&
            a.charOffset == b.charOffset &&
            a.pageId == b.pageId

    fun mergeBookmarks(
        cloud: List<InkBookmarkDto>,
        pendingLocal: List<InkBookmarkDto>,
        pendingDeleteIds: Set<Long>,
    ): List<InkBookmarkDto> {
        val visibleCloud = if (pendingDeleteIds.isEmpty()) {
            cloud
        } else {
            cloud.filterNot { it.id in pendingDeleteIds }
        }
        val uniqueLocal = pendingLocal.filter { local ->
            visibleCloud.none { samePosition(it, local) }
        }
        return uniqueLocal + visibleCloud
    }
}

class InkSettingsRepository(
    private val context: Context,
) {
    private val json = IgngJson.instance
    private val progressWriteLock = Mutex()
    private val lastProgressTimestamp = AtomicLong()

    fun nextProgressTimestamp(): Long = lastProgressTimestamp.updateAndGet { previous ->
        maxOf(previous + 1, System.currentTimeMillis())
    }

    private val keyPrefs = stringPreferencesKey("app_preferences_v1")
    private val keySearchHistory = stringPreferencesKey("search_history_v1")
    private val keyLocalHistory = stringPreferencesKey("local_read_history_v1")
    private val keySpoilerWorks = stringPreferencesKey("spoiler_works_v1")
    private val keyLimitedConfirmed = stringPreferencesKey("limited_confirmed_v1")
    private val keyLocalBookmarks = stringPreferencesKey("local_bookmarks_v1")
    private val keyPendingBookmarkDeletes = stringPreferencesKey("pending_bookmark_deletes_v1")

    private fun historyKey(userId: Long?): Preferences.Key<String> =
        if (userId != null && userId > 0L) {
            stringPreferencesKey(InkLocalReadHistoryLogic.storageKeyName(userId))
        } else {
            keyLocalHistory
        }

    val preferences: Flow<InkAppPreferences> = context.inkPrefsDataStore.data.map { store ->
        store[keyPrefs]?.let { raw ->
            runCatching { json.decodeFromString(InkAppPreferences.serializer(), raw) }.getOrNull()
        } ?: InkAppPreferences()
    }

    val searchHistory: Flow<List<String>> = context.inkPrefsDataStore.data.map { store ->
        store[keySearchHistory]?.let { raw ->
            runCatching { json.decodeFromString(ListSerializer(String.serializer()), raw) }.getOrNull()
        }.orEmpty()
    }

    val localReadHistory: Flow<List<InkLocalReadRecord>> = localReadHistoryFlow(userId = null)

    fun localReadHistoryFlow(userId: Long?): Flow<List<InkLocalReadRecord>> {
        val key = historyKey(userId)
        return context.inkPrefsDataStore.data.map { store ->
            store[key]?.let { raw ->
                runCatching { json.decodeFromString(ListSerializer(InkLocalReadRecord.serializer()), raw) }.getOrNull()
            }.orEmpty().sortedByDescending { it.updatedAtMs }
        }
    }

    fun showSpoilersFlow(workId: Int): Flow<Boolean> = context.inkPrefsDataStore.data.map { store ->
        val map = decodeBoolMap(store[keySpoilerWorks])
        map[workId.toString()] == true
    }

    suspend fun setShowSpoilers(workId: Int, show: Boolean) {
        context.inkPrefsDataStore.edit { store ->
            val map = decodeBoolMap(store[keySpoilerWorks]).toMutableMap()
            map[workId.toString()] = show
            store[keySpoilerWorks] = json.encodeToString(MapSerializer(String.serializer(), Boolean.serializer()), map)
        }
    }

    fun isLimitedConfirmedFlow(workId: Int, nodeId: String): Flow<Boolean> = context.inkPrefsDataStore.data.map { store ->
        val set = decodeStringSet(store[keyLimitedConfirmed])
        set.contains("$workId:$nodeId")
    }

    suspend fun confirmLimitedChapter(workId: Int, nodeId: String) {
        context.inkPrefsDataStore.edit { store ->
            val set = decodeStringSet(store[keyLimitedConfirmed]).toMutableSet()
            set.add("$workId:$nodeId")
            store[keyLimitedConfirmed] = json.encodeToString(SetSerializer(String.serializer()), set)
        }
    }

    suspend fun updatePreferences(transform: (InkAppPreferences) -> InkAppPreferences) {
        context.inkPrefsDataStore.edit { store ->
            val current = store[keyPrefs]?.let { raw ->
                runCatching { json.decodeFromString(InkAppPreferences.serializer(), raw) }.getOrNull()
            } ?: InkAppPreferences()
            val updated = transform(current)
            store[keyPrefs] = json.encodeToString(InkAppPreferences.serializer(), updated)
        }
    }

    suspend fun recordSearchQuery(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        context.inkPrefsDataStore.edit { store ->
            val existing = store[keySearchHistory]?.let { raw ->
                runCatching { json.decodeFromString(ListSerializer(String.serializer()), raw) }.getOrNull()
            }.orEmpty()
            val updated = (listOf(clean) + existing.filterNot { it.equals(clean, ignoreCase = true) }).take(12)
            store[keySearchHistory] = json.encodeToString(ListSerializer(String.serializer()), updated)
        }
    }

    suspend fun clearSearchHistory() {
        context.inkPrefsDataStore.edit { store ->
            store.remove(keySearchHistory)
        }
    }

    suspend fun saveLocalReadProgress(
        record: InkLocalReadRecord,
        secondsDelta: Int = 0,
        userId: Long? = null,
        nowMs: Long = nextProgressTimestamp(),
        onPositionSaved: () -> Unit = {},
    ) = progressWriteLock.withLock {
        val key = historyKey(userId)
        var acceptedPosition = false
        context.inkPrefsDataStore.edit { store ->
            val existing = store[key]?.let { raw ->
                runCatching { json.decodeFromString(ListSerializer(InkLocalReadRecord.serializer()), raw) }.getOrNull()
            }.orEmpty()
            acceptedPosition = existing.firstOrNull { it.workId == record.workId }
                ?.let { it.updatedAtMs < nowMs } ?: true
            val next = InkLocalReadHistoryLogic.mergeRecord(
                existing = existing,
                record = record,
                secondsDelta = secondsDelta,
                nowMs = nowMs,
            )
            if (next != existing) {
                store[key] = json.encodeToString(ListSerializer(InkLocalReadRecord.serializer()), next)
            }
        }
        if (acceptedPosition) onPositionSaved()
    }

    suspend fun markLocalReadRecordsSynced(
        syncedWorkTimestamps: Map<Int, Long>,
        userId: Long?,
    ) {
        if (syncedWorkTimestamps.isEmpty()) return
        val key = historyKey(userId)
        context.inkPrefsDataStore.edit { store ->
            val existing = store[key]?.let { raw ->
                runCatching { json.decodeFromString(ListSerializer(InkLocalReadRecord.serializer()), raw) }.getOrNull()
            }.orEmpty()
            val next = InkLocalReadHistoryLogic.markSynced(existing, syncedWorkTimestamps)
            if (next != existing) {
                store[key] = json.encodeToString(ListSerializer(InkLocalReadRecord.serializer()), next)
            }
        }
    }

    suspend fun removeLocalReadRecord(workId: Int, userId: Long? = null) {
        val key = historyKey(userId)
        context.inkPrefsDataStore.edit { store ->
            val existing = store[key]?.let { raw ->
                runCatching { json.decodeFromString(ListSerializer(InkLocalReadRecord.serializer()), raw) }.getOrNull()
            }.orEmpty()
            val next = existing.filterNot { it.workId == workId }
            store[key] = json.encodeToString(ListSerializer(InkLocalReadRecord.serializer()), next)
        }
    }

    suspend fun clearLocalReadHistory(userId: Long? = null) {
        val key = historyKey(userId)
        context.inkPrefsDataStore.edit { store ->
            store.remove(key)
        }
    }

    suspend fun snapshotLocalReadHistory(userId: Long? = null): List<InkLocalReadRecord> =
        localReadHistoryFlow(userId).first()

    suspend fun isDownloadWifiOnly(): Boolean = preferences.first().downloadWifiOnly

    fun localBookmarksFlow(scopeKey: String, workId: Int): Flow<List<InkBookmarkDto>> =
        context.inkPrefsDataStore.data.map { store ->
            val map = decodeBookmarkMap(store[keyLocalBookmarks])
            map["$scopeKey:$workId"].orEmpty()
        }

    suspend fun snapshotLocalBookmarksForScope(
        scopeKey: String,
        workIdFilter: Int? = null,
    ): List<InkBookmarkDto> {
        val store = context.inkPrefsDataStore.data.first()
        val map = decodeBookmarkMap(store[keyLocalBookmarks])
        val prefix = "$scopeKey:"
        return buildList {
            map.forEach { (bucket, list) ->
                if (!bucket.startsWith(prefix)) return@forEach
                val wid = bucket.removePrefix(prefix).toIntOrNull()
                if (workIdFilter != null && wid != workIdFilter) return@forEach
                addAll(list)
            }
        }
    }

    fun pendingBookmarkDeletesFlow(scopeKey: String, workId: Int): Flow<Set<Long>> =
        context.inkPrefsDataStore.data.map { store ->
            val map = decodePendingDeleteMap(store[keyPendingBookmarkDeletes])
            map[scopeKey].orEmpty()
                .asSequence()
                .filter { it.workId == workId }
                .map { it.bookmarkId }
                .toSet()
        }

    suspend fun snapshotPendingBookmarkDeletes(
        scopeKey: String,
        workIdFilter: Int? = null,
    ): List<InkPendingBookmarkDelete> {
        val store = context.inkPrefsDataStore.data.first()
        val list = decodePendingDeleteMap(store[keyPendingBookmarkDeletes])[scopeKey].orEmpty()
        return if (workIdFilter == null) list else list.filter { it.workId == workIdFilter }
    }

    suspend fun addPendingBookmarkDelete(scopeKey: String, workId: Int, bookmarkId: Long) {
        context.inkPrefsDataStore.edit { store ->
            val map = decodePendingDeleteMap(store[keyPendingBookmarkDeletes]).toMutableMap()
            val cur = map[scopeKey].orEmpty()
            if (cur.none { it.workId == workId && it.bookmarkId == bookmarkId }) {
                map[scopeKey] = cur + InkPendingBookmarkDelete(workId = workId, bookmarkId = bookmarkId)
                store[keyPendingBookmarkDeletes] = encodePendingDeleteMap(map)
            }
        }
    }

    suspend fun removePendingBookmarkDelete(scopeKey: String, workId: Int, bookmarkId: Long) {
        context.inkPrefsDataStore.edit { store ->
            val map = decodePendingDeleteMap(store[keyPendingBookmarkDeletes]).toMutableMap()
            val cur = map[scopeKey].orEmpty()
            val next = cur.filterNot { it.workId == workId && it.bookmarkId == bookmarkId }
            if (next.isEmpty()) map.remove(scopeKey) else map[scopeKey] = next
            store[keyPendingBookmarkDeletes] = encodePendingDeleteMap(map)
        }
    }

    suspend fun saveLocalBookmark(scopeKey: String, bookmark: InkBookmarkDto): InkBookmarkDto {
        val nowIso = Instant.now().toString()
        var saved = bookmark
        context.inkPrefsDataStore.edit { store ->
            val map = decodeBookmarkMap(store[keyLocalBookmarks]).toMutableMap()
            val bucketKey = "$scopeKey:${bookmark.workId}"
            val current = map[bucketKey].orEmpty()
            val existing = current.firstOrNull {
                it.nodeId == bookmark.nodeId &&
                    it.blockId == bookmark.blockId &&
                    it.charOffset == bookmark.charOffset &&
                    it.pageId == bookmark.pageId
            }
            val nextItem = if (existing != null) {
                existing.copy(
                    pageIndex = bookmark.pageIndex,
                    progressRatio = bookmark.progressRatio,
                    chapterTitle = bookmark.chapterTitle.ifBlank { existing.chapterTitle },
                    excerpt = bookmark.excerpt.ifBlank { existing.excerpt },
                    updatedAt = nowIso,
                    localOnly = true,
                )
            } else {
                val localId = if (bookmark.id != 0L) bookmark.id else -System.currentTimeMillis()
                bookmark.copy(
                    id = localId,
                    createdAt = bookmark.createdAt ?: nowIso,
                    updatedAt = nowIso,
                    localOnly = true,
                )
            }
            saved = nextItem
            val nextList = (listOf(nextItem) + current.filterNot { it.id == nextItem.id }).take(200)
            map[bucketKey] = nextList
            store[keyLocalBookmarks] = encodeBookmarkMap(map)
        }
        return saved
    }

    suspend fun removeLocalBookmark(scopeKey: String, workId: Int, bookmarkId: Long) {
        context.inkPrefsDataStore.edit { store ->
            val map = decodeBookmarkMap(store[keyLocalBookmarks]).toMutableMap()
            val bucketKey = "$scopeKey:$workId"
            val current = map[bucketKey].orEmpty()
            val nextList = current.filterNot { it.id == bookmarkId }
            if (nextList.isEmpty()) map.remove(bucketKey) else map[bucketKey] = nextList
            store[keyLocalBookmarks] = encodeBookmarkMap(map)
        }
    }

    fun cacheSizeBytes(): Long {
        val dir = File(context.cacheDir, "igngink_chapter_cache")
        return if (dir.isDirectory) dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L
    }

    fun clearLocalCache() {
        val dir = File(context.cacheDir, "igngink_chapter_cache")
        if (dir.isDirectory) dir.deleteRecursively()
    }

    private fun decodeBoolMap(raw: String?): Map<String, Boolean> =
        raw?.let { runCatching { json.decodeFromString(MapSerializer(String.serializer(), Boolean.serializer()), it) }.getOrNull() }.orEmpty()

    private fun decodeStringSet(raw: String?): Set<String> =
        raw?.let { runCatching { json.decodeFromString(SetSerializer(String.serializer()), it) }.getOrNull() }.orEmpty()

    private fun decodeBookmarkMap(raw: String?): Map<String, List<InkBookmarkDto>> =
        raw?.let {
            runCatching {
                json.decodeFromString(
                    MapSerializer(String.serializer(), ListSerializer(InkBookmarkDto.serializer())),
                    it,
                )
            }.getOrNull()
        }.orEmpty()

    private fun encodeBookmarkMap(map: Map<String, List<InkBookmarkDto>>): String =
        json.encodeToString(
            MapSerializer(String.serializer(), ListSerializer(InkBookmarkDto.serializer())),
            map,
        )

    private fun decodePendingDeleteMap(raw: String?): Map<String, List<InkPendingBookmarkDelete>> =
        raw?.let {
            runCatching {
                json.decodeFromString(
                    MapSerializer(String.serializer(), ListSerializer(InkPendingBookmarkDelete.serializer())),
                    it,
                )
            }.getOrNull()
        }.orEmpty()

    private fun encodePendingDeleteMap(map: Map<String, List<InkPendingBookmarkDelete>>): String =
        json.encodeToString(
            MapSerializer(String.serializer(), ListSerializer(InkPendingBookmarkDelete.serializer())),
            map,
        )
}
