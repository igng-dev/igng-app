package net.igng.ink.core.data

import android.content.Context
import coil3.disk.DiskCache
import coil3.intercept.Interceptor
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageResult
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.igng.ink.core.model.InkMediaDeliveryDto
import net.igng.ink.core.model.InkSiteEndpoints
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val COVER_SCHEME = "ink-cover:"

/** Only the server's explicit IMAGE projection, never an old cover_url or a challenge URL. */
internal fun approvedCoverUrl(
    endpoints: InkSiteEndpoints,
    workId: Int,
    delivery: InkMediaDeliveryDto?,
): String? {
    if (workId <= 0 || delivery?.display != "IMAGE" || delivery.warningChallenge != null) return null
    val url = endpoints.resolveMediaUrl(delivery.url, workId) ?: return null
    if (InkOfflineMediaKeys.workId(url) != workId || !url.startsWith("${endpoints.apiV1Base}/ink/works/$workId/media/")) return null
    val parsed = url.toHttpUrlOrNull() ?: return null
    val version = setOf("v", "g", "a")
    if (parsed.fragment != null || parsed.queryParameterNames != version || parsed.querySize != version.size) return null
    if (version.any { (parsed.queryParameter(it)?.toLongOrNull() ?: -1) < 0 }) return null
    return url
}

internal fun coverKey(owner: Long?, url: String): String =
    COVER_SCHEME + InkOfflineMediaKeys.variantKey("${owner ?: "guest"}:$url")

/**
 * Thumbnail, prefetch and lightbox share the private, size-limited cover cache. Online
 * access always starts from a delivery decision. A cached image cannot grant access.
 */
class InkCoverImages internal constructor(
    private val container: InkAppContainer,
    private val fetcher: InkMediaFileFetcher,
) : Interceptor {
    private val namespace = UUID.randomUUID()
    private val locks = Array(32) { Mutex() }
    private val prefs = container.appContext.getSharedPreferences("ink_cover_revocations", Context.MODE_PRIVATE)
    private val revoked = MutableStateFlow(prefs.getStringSet("works", emptySet()).orEmpty().toSet())
    val revocations = revoked.asStateFlow()

    private fun scope(workId: Int) = "${container.activeUserIdOrNull()}:$workId"

    fun requiresRecheck(workId: Int, keys: Set<String> = revoked.value): Boolean = scope(workId) in keys

    /** An old persisted shelf/search result may still say IMAGE after removal. */
    @Synchronized
    internal fun setRevoked(workId: Int, removed: Boolean) {
        val key = scope(workId)
        val previous = revoked.value
        if ((key in previous) == removed) return
        val updated = if (removed) previous + key else previous - key
        revoked.value = updated
        prefs.edit().putStringSet("works", updated).apply()
    }

    private fun currentPrefix() = "$COVER_SCHEME$namespace:${container.activeUserIdOrNull()}:${container.sessionEpoch.value}:"

    fun model(workId: Int, delivery: InkMediaDeliveryDto?, rechecked: Boolean = false): String? {
        val url = approvedCoverUrl(container.endpoints, workId, delivery) ?: return null
        if (!rechecked && requiresRecheck(workId)) return null
        return currentPrefix() + (if (rechecked) "checked:" else "card:") + url
    }

    internal fun prefetchModel(
        workId: Int,
        delivery: InkMediaDeliveryDto?,
        coverUrl: String?,
        limited: Boolean,
    ): String? {
        if (requiresRecheck(workId)) return null
        model(workId, delivery)?.let { return it }
        if (limited || (delivery != null && (delivery.display != "IMAGE" || delivery.warningChallenge != null))) return null
        // Retain the legacy public CDN path without prefetching unversioned gateway URLs.
        return container.endpoints.resolveMediaUrl(delivery?.url ?: coverUrl)?.takeIf {
            it.startsWith("https://") && "/api/v1/" !in it
        }
    }

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val model = chain.request.data as? String ?: return chain.proceed()
        if (!model.startsWith(COVER_SCHEME)) return chain.proceed()
        val prefix = currentPrefix()
        val value = model.removePrefix(prefix)
        val url = value.substringAfter(':')
        val workId = InkOfflineMediaKeys.workId(url) ?: throw IOException("封面地址无效")
        fun checkVisit() {
            if (!model.startsWith(prefix) || prefix != currentPrefix() ||
                (!value.startsWith("checked:") && requiresRecheck(workId))) {
                throw IOException("封面查看状态已变更")
            }
        }
        checkVisit()
        val owner = container.activeUserIdOrNull()
        val storage = container.offlineStorage
        return withContext(Dispatchers.IO) {
            val cache = container.coverImageLoader.diskCache
            val key = coverKey(owner, url)
            val downloaded = storage.downloadedImage(url)
            val snapshot = if (downloaded != null || cache == null) null else {
                locks[key.hashCode() and locks.lastIndex].withLock {
                    checkVisit()
                    cache.openSnapshot(key) ?: write(cache, key, url, ::checkVisit)
                }
            }
            val result = snapshot.use {
                checkVisit()
                val file = downloaded ?: it?.data?.toFile()
                val request = chain.request.newBuilder()
                    .data(file ?: url)
                    .memoryCacheKey(key)
                    .memoryCachePolicy(if (file == null) CachePolicy.DISABLED else CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .build()
                chain.withRequest(request).proceed()
            }
            if (result is ErrorResult && snapshot != null) cache?.remove(key)
            checkVisit()
            result
        }
    }

    private suspend fun write(
        cache: DiskCache,
        key: String,
        url: String,
        checkVisit: () -> Unit,
    ): DiskCache.Snapshot? {
        val editor = cache.openEditor(key) ?: return null
        try {
            fetcher.fetch(url, editor.data.toFile(), cover = true)
            // This cache entry is image bytes only. Never persist HTTP headers or grants.
            editor.metadata.toFile().writeBytes(byteArrayOf())
            checkVisit()
            return editor.commitAndOpenSnapshot()
        } catch (failure: Throwable) {
            runCatching { editor.abort() }
            throw failure
        }
    }
}
