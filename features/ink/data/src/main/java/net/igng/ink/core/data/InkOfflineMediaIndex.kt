package net.igng.ink.core.data

import android.net.Uri
import coil3.intercept.Interceptor
import coil3.request.CachePolicy
import coil3.request.ImageResult
import coil3.request.ErrorResult
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import java.io.File
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure URL -> canonical media key extraction helpers shared by [InkOfflineMediaIndex] and tests.
 */
object InkOfflineMediaKeys {
    private val V1_WORK_MEDIA_RE = Regex("/api/v1/ink/works/(\\d+)/media/([a-zA-Z0-9_-]+)(?:[/?#].*)?$")
    // Include the entire signed variant, edition, access generation and node in the cache key.
    fun variantKey(url: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    fun workId(url: String): Int? = V1_WORK_MEDIA_RE.find(url)?.groupValues?.get(1)?.toIntOrNull()

    internal fun hasReadingContext(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return !parsed.queryParameter("nodeId").isNullOrBlank() || !parsed.queryParameter("atNode").isNullOrBlank()
    }

    fun normalizeMediaId(raw: String?): String? {
        val clean = raw?.trim()?.removePrefix("med_")?.trim().orEmpty()
        return clean.takeIf { it.isNotEmpty() }
    }

}

/** Only an exact, server-approved URL within the active account's library may resolve a local file. */
class InkOfflineMediaIndex {
    private val workEntries = ConcurrentHashMap<Int, ConcurrentHashMap<String, File>>()

    fun registerMedia(workId: Int, mediaId: String, file: File) {
        if (file.isFile && file.length() > 0L) {
            workEntries.computeIfAbsent(workId) { ConcurrentHashMap() }[mediaId] = file
        }
    }

    fun replaceWorkEntries(workId: Int, mediaFiles: Map<String, File>) {
        workEntries[workId] = ConcurrentHashMap(mediaFiles)
    }

    internal fun hasEntries(workId: Int): Boolean = workEntries.containsKey(workId)

    fun removeWork(workId: Int) { workEntries.remove(workId) }

    fun clearAll() { workEntries.clear() }

    fun resolve(rawUrl: String?): File? {
        val url = rawUrl?.trim() ?: return null
        val id = InkOfflineMediaKeys.workId(url) ?: return null
        val entries = workEntries[id] ?: return null
        return entries[InkOfflineMediaKeys.variantKey(url)]
            ?.takeIf { it.isFile && it.length() > 0L }
    }
}

/** Shared by visible images only. Never block a network thread, or hold up unrelated JSON reads. */
internal class InkMediaCooldown(
    private val now: () -> Long = { System.nanoTime() / 1_000_000L },
) : Interceptor {
    private val deadline = AtomicLong()

    fun record(seconds: Long?) {
        val until = now() + (seconds ?: 2L).coerceIn(1L, Int.MAX_VALUE.toLong()) * 1000L
        deadline.updateAndGet { maxOf(it, until) }
    }

    suspend fun awaitReady() {
        while (true) {
            val wait = deadline.get() - now()
            if (wait <= 0L) return
            delay(wait)
        }
    }

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        if (InkOfflineMediaKeys.workId(request.data.toString()) == null) return chain.proceed()
        awaitReady()
        val result = chain.proceed()
        if (result !is ErrorResult || deadline.get() <= now()) return result
        // A single retry after Retry-After, automatically cancelled when the page leaves composition.
        awaitReady()
        return chain.proceed()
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
    private val offline: suspend (String) -> File?,
) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val data = chain.request.data
        val rawUrl = when (data) {
            is String -> data
            is coil3.Uri -> data.toString()
            is Uri -> data.toString()
            else -> null
        }
        if (rawUrl != null && InkOfflineMediaKeys.workId(rawUrl) != null) {
            val localFile = offline(rawUrl)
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
