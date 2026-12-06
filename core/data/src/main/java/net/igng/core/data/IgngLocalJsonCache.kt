package net.igng.core.data

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Atomic JSON file cache shared across IGNG apps (`.tmp` -> `renameTo` prevents torn writes).
 * Supports optional bounded LRU eviction (`maxBytes` / `maxFiles`) and synchronous startup hydration.
 */
class IgngLocalJsonCache(
    private val dir: File,
    private val maxBytes: Long = 0L,
    private val maxFiles: Int = 0,
) {
    private val pruneLock = Any()
    private val writeLocks = Array(16) { Any() }

    init {
        dir.mkdirs()
    }

    constructor(
        context: Context,
        folderName: String,
        useCacheDir: Boolean = false,
        maxBytes: Long = 0L,
        maxFiles: Int = 0,
    ) : this(
        dir = File(
            if (useCacheDir) context.applicationContext.cacheDir else context.applicationContext.filesDir,
            folderName,
        ),
        maxBytes = maxBytes,
        maxFiles = maxFiles,
    )

    suspend fun write(key: String, raw: String) = withContext(Dispatchers.IO) {
        writeBlocking(key, raw)
    }

    fun writeBlocking(key: String, raw: String) {
        val safe = sanitize(key)
        val stripe = writeLocks[(safe.hashCode() and 0x7fffffff) % writeLocks.size]
        synchronized(stripe) {
            runCatching {
                if (!dir.exists()) dir.mkdirs()
                val tmp = File(dir, "$safe.tmp")
                val target = File(dir, "$safe.json")
                tmp.writeText(raw, Charsets.UTF_8)
                if (!tmp.renameTo(target)) {
                    target.writeText(raw, Charsets.UTF_8)
                    tmp.delete()
                }
                if (maxBytes > 0L || maxFiles > 0) {
                    pruneIfNeeded(protectedFileName = target.name)
                }
            }
        }
    }

    suspend fun read(key: String): String? = withContext(Dispatchers.IO) {
        readBlocking(key)
    }

    fun readBlocking(key: String): String? {
        val file = File(dir, "${sanitize(key)}.json")
        return if (file.exists()) runCatching { file.readText(Charsets.UTF_8) }.getOrNull() else null
    }

    suspend fun readWithTimestamp(key: String): Pair<String, Long>? = withContext(Dispatchers.IO) {
        readWithTimestampBlocking(key)
    }

    fun readWithTimestampBlocking(key: String): Pair<String, Long>? {
        val file = File(dir, "${sanitize(key)}.json")
        if (!file.exists()) return null
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        return text to file.lastModified()
    }

    suspend fun touch(key: String, timestampMs: Long = System.currentTimeMillis()): Boolean =
        withContext(Dispatchers.IO) {
            val file = File(dir, "${sanitize(key)}.json")
            if (!file.exists()) return@withContext false
            runCatching { file.setLastModified(timestampMs) }.getOrDefault(false)
        }

    suspend fun delete(key: String) = withContext(Dispatchers.IO) {
        File(dir, "${sanitize(key)}.json").delete()
        Unit
    }

    suspend fun deleteByPrefix(prefix: String) = withContext(Dispatchers.IO) {
        val safePrefix = sanitize(prefix)
        dir.listFiles()?.forEach { file ->
            if (file.name.startsWith(safePrefix)) file.delete()
        }
        Unit
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        dir.listFiles()?.forEach { it.delete() }
        Unit
    }

    suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) {
        dir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    private fun pruneIfNeeded(protectedFileName: String) {
        synchronized(pruneLock) {
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return
            var totalBytes = files.sumOf { it.length() }
            var totalFiles = files.size
            val overBytes = maxBytes > 0L && totalBytes > maxBytes
            val overFiles = maxFiles > 0 && totalFiles > maxFiles
            if (!overBytes && !overFiles) return

            val candidates = files
                .filter { it.name != protectedFileName }
                .sortedBy { it.lastModified() }
            for (file in candidates) {
                val stillOverBytes = maxBytes > 0L && totalBytes > maxBytes
                val stillOverFiles = maxFiles > 0 && totalFiles > maxFiles
                if (!stillOverBytes && !stillOverFiles) break
                val size = file.length()
                if (file.delete()) {
                    totalBytes = (totalBytes - size).coerceAtLeast(0L)
                    totalFiles = (totalFiles - 1).coerceAtLeast(0)
                }
            }
        }
    }

    private fun sanitize(key: String): String = key.replace(Regex("[^A-Za-z0-9._-]"), "_")
}
