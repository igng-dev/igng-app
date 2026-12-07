package net.igng.ink.core.data

import android.net.Uri
import coil3.intercept.Interceptor
import coil3.request.CachePolicy
import coil3.request.ImageResult
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure URL -> canonical media key extraction helpers shared by [InkOfflineMediaIndex] and tests.
 */
object InkOfflineMediaKeys {
    private val V1_WORK_MEDIA_RE = Regex("/api/v1/ink/works/(\\d+)/media/([a-zA-Z0-9_-]+)(?:[/?#].*)?$")
    private val LEGACY_WORK_MEDIA_RE = Regex("/api/ink/works/(\\d+)/media/([a-zA-Z0-9_-]+)(?:[/?#].*)?$")
    private val DIRECT_MEDIA_RE = Regex("/i/([a-zA-Z0-9_-]+)(?:\\.[a-zA-Z0-9]+)?(?:[?#].*)?$")

    data class ParsedMediaUrl(
        val workId: Int?,
        val mediaId: String,
    )

    fun normalizeMediaId(raw: String?): String? {
        val clean = raw?.trim()?.removePrefix("med_")?.trim().orEmpty()
        return clean.takeIf { it.isNotEmpty() }
    }

    fun normalizeUrl(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }

    fun parseUrl(rawUrl: String?): ParsedMediaUrl? {
        val clean = normalizeUrl(rawUrl) ?: return null
        V1_WORK_MEDIA_RE.find(clean)?.let { m ->
            val wid = m.groupValues[1].toIntOrNull()
            val mid = normalizeMediaId(m.groupValues[2]) ?: return null
            return ParsedMediaUrl(workId = wid, mediaId = mid)
        }
        LEGACY_WORK_MEDIA_RE.find(clean)?.let { m ->
            val wid = m.groupValues[1].toIntOrNull()
            val mid = normalizeMediaId(m.groupValues[2]) ?: return null
            return ParsedMediaUrl(workId = wid, mediaId = mid)
        }
        DIRECT_MEDIA_RE.find(clean)?.let { m ->
            val mid = normalizeMediaId(m.groupValues[1]) ?: return null
            return ParsedMediaUrl(workId = null, mediaId = mid)
        }
        return null
    }
}

/**
 * Thread-safe O(1) lookup index mapping downloaded Ink media IDs and cover URLs to local
 * persistent files under `noBackupFilesDir/igngink_offline_v1/works/<workId>/media/`.
 */
class InkOfflineMediaIndex {
    private val lock = Any()
    private val byWorkAndMedia = ConcurrentHashMap<String, File>()
    private val byMediaId = ConcurrentHashMap<String, File>()
    private val byExactUrl = ConcurrentHashMap<String, File>()

    // Tracks registered keys per workId so deleting or pruning chapters removes stale entries cleanly
    private val workMediaIds = HashMap<Int, MutableSet<String>>()
    private val workExactUrls = HashMap<Int, MutableSet<String>>()

    fun registerMedia(workId: Int, mediaId: String, file: File) {
        val cleanId = InkOfflineMediaKeys.normalizeMediaId(mediaId) ?: return
        if (!file.isFile || file.length() <= 0L) return
        synchronized(lock) {
            byWorkAndMedia["$workId:$cleanId"] = file
            byMediaId[cleanId] = file
            workMediaIds.getOrPut(workId) { HashSet() }.add(cleanId)
        }
    }

    fun registerCoverUrl(workId: Int, coverUrl: String?, file: File) {
        val normalized = InkOfflineMediaKeys.normalizeUrl(coverUrl) ?: return
        if (!file.isFile || file.length() <= 0L) return
        synchronized(lock) {
            byExactUrl[normalized] = file
            workExactUrls.getOrPut(workId) { HashSet() }.add(normalized)
        }
    }

    fun replaceWorkEntries(
        workId: Int,
        mediaFiles: Map<String, File>,
        coverUrls: Collection<Pair<String, File>> = emptyList(),
    ) {
        synchronized(lock) {
            removeWorkLocked(workId)
            val idSet = HashSet<String>()
            mediaFiles.forEach { (rawId, file) ->
                val cleanId = InkOfflineMediaKeys.normalizeMediaId(rawId) ?: return@forEach
                if (file.isFile && file.length() > 0L) {
                    byWorkAndMedia["$workId:$cleanId"] = file
                    byMediaId[cleanId] = file
                    idSet.add(cleanId)
                }
            }
            if (idSet.isNotEmpty()) workMediaIds[workId] = idSet

            val urlSet = HashSet<String>()
            coverUrls.forEach { (rawUrl, file) ->
                val norm = InkOfflineMediaKeys.normalizeUrl(rawUrl) ?: return@forEach
                if (file.isFile && file.length() > 0L) {
                    byExactUrl[norm] = file
                    urlSet.add(norm)
                }
            }
            if (urlSet.isNotEmpty()) workExactUrls[workId] = urlSet
        }
    }

    fun removeWork(workId: Int) {
        synchronized(lock) {
            removeWorkLocked(workId)
        }
    }

    fun clearAll() {
        synchronized(lock) {
            byWorkAndMedia.clear()
            byMediaId.clear()
            byExactUrl.clear()
            workMediaIds.clear()
            workExactUrls.clear()
        }
    }

    fun resolve(rawUrl: String?): File? {
        val normalized = InkOfflineMediaKeys.normalizeUrl(rawUrl) ?: return null
        byExactUrl[normalized]?.takeIf { it.isFile && it.length() > 0L }?.let { return it }

        val parsed = InkOfflineMediaKeys.parseUrl(normalized) ?: return null
        if (parsed.workId != null) {
            byWorkAndMedia["${parsed.workId}:${parsed.mediaId}"]
                ?.takeIf { it.isFile && it.length() > 0L }
                ?.let { return it }
        }
        return byMediaId[parsed.mediaId]?.takeIf { it.isFile && it.length() > 0L }
    }

    private fun removeWorkLocked(workId: Int) {
        val oldIds = workMediaIds.remove(workId).orEmpty()
        for (mid in oldIds) {
            val removed = byWorkAndMedia.remove("$workId:$mid")
            if (removed != null && byMediaId[mid] == removed) {
                byMediaId.remove(mid)
                // Restore fallback if another downloaded work still owns this mediaId
                val fallback = byWorkAndMedia.entries.firstOrNull { it.key.endsWith(":$mid") }?.value
                if (fallback != null && fallback.isFile && fallback.length() > 0L) {
                    byMediaId[mid] = fallback
                }
            }
        }
        val oldUrls = workExactUrls.remove(workId).orEmpty()
        for (url in oldUrls) {
            byExactUrl.remove(url)
        }
    }
}

/**
 * Transparent Coil 3 interceptor wired into both `imageLoader` and `coverImageLoader`.
 *
 * When a requested URL matches a locally downloaded Ink media file, redirects Coil to read
 * directly from persistent local storage with `diskCachePolicy = DISABLED` (preventing
 * multi-hundred-MB comics from duplicating into Coil's volatile 256 MB cacheDir LRU).
 */
class InkOfflineMediaInterceptor(
    private val index: InkOfflineMediaIndex,
) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val data = chain.request.data
        val rawUrl = when (data) {
            is String -> data
            is coil3.Uri -> data.toString()
            is Uri -> data.toString()
            else -> null
        }
        if (rawUrl != null && (rawUrl.startsWith("http://") || rawUrl.startsWith("https://"))) {
            val localFile = index.resolve(rawUrl)
            if (localFile != null) {
                val updated = chain.request.newBuilder()
                    .data(localFile)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .memoryCacheKey("ink_offline:${localFile.absolutePath}:${localFile.lastModified()}")
                    .build()
                return chain.withRequest(updated).proceed()
            }
        }
        return chain.proceed()
    }
}
