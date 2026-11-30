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
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import net.igng.core.network.IgngJson
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkLocalReadRecord
import java.io.File

private val Context.inkPrefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "igng_ink_preferences")

class InkSettingsRepository(
    private val context: Context,
) {
    private val json = IgngJson.instance

    private val keyPrefs = stringPreferencesKey("app_preferences_v1")
    private val keySearchHistory = stringPreferencesKey("search_history_v1")
    private val keyLocalHistory = stringPreferencesKey("local_read_history_v1")
    private val keySpoilerWorks = stringPreferencesKey("spoiler_works_v1")
    private val keyLimitedConfirmed = stringPreferencesKey("limited_confirmed_v1")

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

    val localReadHistory: Flow<List<InkLocalReadRecord>> = context.inkPrefsDataStore.data.map { store ->
        store[keyLocalHistory]?.let { raw ->
            runCatching { json.decodeFromString(ListSerializer(InkLocalReadRecord.serializer()), raw) }.getOrNull()
        }.orEmpty().sortedByDescending { it.updatedAtMs }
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

    suspend fun saveLocalReadProgress(record: InkLocalReadRecord, secondsDelta: Int = 0) {
        context.inkPrefsDataStore.edit { store ->
            val existing = store[keyLocalHistory]?.let { raw ->
                runCatching { json.decodeFromString(ListSerializer(InkLocalReadRecord.serializer()), raw) }.getOrNull()
            }.orEmpty()
            val prev = existing.find { it.workId == record.workId }
            val merged = InkLocalReadRecord(
                workId = record.workId,
                title = record.title.ifBlank { prev?.title ?: "作品 #${record.workId}" },
                type = record.type.ifBlank { prev?.type ?: "MANUSCRIPT" },
                coverUrl = record.coverUrl ?: prev?.coverUrl,
                authorName = record.authorName ?: prev?.authorName,
                nodeId = record.nodeId ?: prev?.nodeId,
                nodeTitle = record.nodeTitle ?: prev?.nodeTitle,
                nodeIndex = record.nodeIndex ?: prev?.nodeIndex,
                nodeTotal = record.nodeTotal ?: prev?.nodeTotal,
                blockId = record.blockId ?: prev?.blockId,
                offset = record.offset,
                seconds = (prev?.seconds ?: 0) + secondsDelta.coerceAtLeast(0),
                updatedAtMs = System.currentTimeMillis(),
            )
            val next = (listOf(merged) + existing.filterNot { it.workId == record.workId }).take(60)
            store[keyLocalHistory] = json.encodeToString(ListSerializer(InkLocalReadRecord.serializer()), next)
        }
    }

    suspend fun removeLocalReadRecord(workId: Int) {
        context.inkPrefsDataStore.edit { store ->
            val existing = store[keyLocalHistory]?.let { raw ->
                runCatching { json.decodeFromString(ListSerializer(InkLocalReadRecord.serializer()), raw) }.getOrNull()
            }.orEmpty()
            val next = existing.filterNot { it.workId == workId }
            store[keyLocalHistory] = json.encodeToString(ListSerializer(InkLocalReadRecord.serializer()), next)
        }
    }

    suspend fun clearLocalReadHistory() {
        context.inkPrefsDataStore.edit { store ->
            store.remove(keyLocalHistory)
        }
    }

    suspend fun snapshotLocalReadHistory(): List<InkLocalReadRecord> = localReadHistory.first()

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
}
