package net.igng.core.data

import android.content.Context
import android.os.Build
import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.intercept.Interceptor
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.ImageResult
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

/**
 * Unified Coil 3 ImageLoader factory shared across all IGNG Android apps:
 * - Shares [IgngHttpClient.mediaOkHttpClient] with single-flight 401 refresh
 * - Enables GIF / animated WebP decoding on all API levels (minSdk 26+)
 * - Supports isolated disk caches (e.g. dedicated persistent cover cache in `filesDir` vs. large
 *   content cache in `cacheDir`) so Settings reports and clears every bucket accurately
 * - Accepts optional domain-agnostic [extraComponents] registered ahead of network fetching
 */
object IgngImageLoaderFactory {
    const val DEFAULT_DISK_CACHE_DIR_NAME = "igng_image_cache"
    const val DEFAULT_MAX_DISK_CACHE_BYTES = 128L * 1024L * 1024L

    fun create(
        context: Context,
        mediaOkHttpClient: OkHttpClient,
        diskCacheDirName: String = DEFAULT_DISK_CACHE_DIR_NAME,
        useFilesDir: Boolean = false,
        maxDiskCacheBytes: Long = DEFAULT_MAX_DISK_CACHE_BYTES,
        memoryCachePercent: Double = 0.22,
        extraComponents: (ComponentRegistry.Builder.() -> Unit)? = null,
    ): ImageLoader {
        val appContext = context.applicationContext
        val diskDir = resolveDiskDir(appContext, diskCacheDirName, useFilesDir)
        return ImageLoader.Builder(appContext)
            .components {
                // A URL can become private, restricted or inaccessible between two views.
                // Force v1 images through the gateway before decoding, including lightboxes.
                add(object : Interceptor {
                    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
                        val request = chain.request
                        if (!request.data.toString().contains("/api/v1/")) return chain.proceed()
                        val fresh = request.newBuilder()
                            .memoryCachePolicy(CachePolicy.DISABLED)
                            .diskCachePolicy(CachePolicy.DISABLED)
                            .build()
                        return chain.withRequest(fresh).proceed()
                    }
                })
                extraComponents?.invoke(this)
                add(OkHttpNetworkFetcherFactory(callFactory = { mediaOkHttpClient }))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(appContext, memoryCachePercent.coerceIn(0.04, 0.35))
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(diskDir.toOkioPath())
                    .maxSizeBytes(maxDiskCacheBytes)
                    .build()
            }
            .build()
    }

    suspend fun diskCacheSizeBytes(
        context: Context,
        diskCacheDirName: String = DEFAULT_DISK_CACHE_DIR_NAME,
        useFilesDir: Boolean = false,
    ): Long = withContext(Dispatchers.IO) {
        val dir = resolveDiskDir(context.applicationContext, diskCacheDirName, useFilesDir)
        directorySizeBytes(dir)
    }

    suspend fun clearCaches(
        context: Context,
        imageLoader: ImageLoader,
        diskCacheDirName: String = DEFAULT_DISK_CACHE_DIR_NAME,
        useFilesDir: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        runCatching { imageLoader.memoryCache?.clear() }
        runCatching { imageLoader.diskCache?.clear() }
        runCatching {
            val dir = resolveDiskDir(context.applicationContext, diskCacheDirName, useFilesDir)
            dir.listFiles()?.forEach { it.deleteRecursively() }
        }
        Unit
    }

    suspend fun evictUrl(
        imageLoader: ImageLoader,
        url: String?,
    ) = withContext(Dispatchers.IO) {
        val normalized = url?.trim()?.takeIf { it.isNotEmpty() } ?: return@withContext
        runCatching {
            imageLoader.memoryCache?.let { mem ->
                mem.keys.filter { it.key == normalized }.forEach { mem.remove(it) }
            }
        }
        runCatching {
            imageLoader.diskCache?.remove(normalized)
        }
        Unit
    }

    private fun resolveDiskDir(context: Context, dirName: String, useFilesDir: Boolean): File =
        File(if (useFilesDir) context.filesDir else context.cacheDir, dirName)

    private fun directorySizeBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { directorySizeBytes(it) } ?: 0L
    }
}
