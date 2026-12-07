package net.igng.ink.feature.reader

import android.content.Context
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.size.Dimension
import coil3.size.Precision
import coil3.size.Size
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import net.igng.core.network.ApiException
import net.igng.core.network.ApiResult
import net.igng.ink.core.data.InkWorkRepository
import net.igng.ink.core.model.InkNodeDetailDto

/** Scoped to one composed reader session. Calls and leases are managed on the UI dispatcher. */
internal class ReaderChapterLoader(
    private val workId: Int,
    private val repository: InkWorkRepository,
    private val scope: CoroutineScope,
    private val mayPrefetch: () -> Boolean,
    private val isNetworkConnected: () -> Boolean = { true },
) {
    private data class LoadKey(val nodeId: String, val refresh: Boolean)

    private class Load(val result: Deferred<ApiResult<InkNodeDetailDto>>) {
        var readers = 0
    }

    private val running = mutableMapOf<LoadKey, Load>()

    suspend fun load(
        nodeId: String,
        forceRefresh: Boolean = false,
        speculative: Boolean = false,
    ): ApiResult<InkNodeDetailDto> {
        val key = LoadKey(nodeId, forceRefresh)
        val load = running.getOrPut(key) {
            Load(scope.async(start = CoroutineStart.LAZY) {
                fetchNode(nodeId, forceRefresh, speculative)
            })
        }
        load.readers++
        try {
            val result = load.result.await()
            if (!speculative && result is ApiResult.Failure) {
                if (result.error.errorCode == "reader.prefetch_busy") {
                    return fetchNode(nodeId, forceRefresh, speculative = false)
                }
                // A foreground request may have joined a speculative revalidation.
                // Give it the same offline fallback as a request that started the flight.
                if (!forceRefresh && result.error.isNetworkOrServer) {
                    repository.peekNode(workId, nodeId)?.let { return ApiResult.Success(it) }
                }
            }
            return result
        } finally {
            load.readers--
            if (load.readers == 0) {
                running.remove(key, load)
                load.result.cancel()
            }
        }
    }
    private suspend fun fetchNode(nodeId: String, forceRefresh: Boolean, speculative: Boolean): ApiResult<InkNodeDetailDto> {
        return try {
            val offline = if (forceRefresh) null else repository.hydrateNode(workId, nodeId)
            if (offline != null) {
                if (repository.isNodeOfflineAvailable(workId, nodeId)) {
                    return ApiResult.Success(offline)
                }
                repository.peekFreshNode(workId, nodeId)?.let { return ApiResult.Success(it) }
            }
            if (speculative && !mayPrefetch()) {
                return ApiResult.Failure(ApiException(-1, "reader.prefetch_busy", "正在准备相邻章节"))
            }
            if (!isNetworkConnected()) {
                if (offline != null) return ApiResult.Success(offline)
                return ApiResult.Failure(
                    ApiException(0, "reader.offline_not_downloaded", "当前无网络，本章尚未下载到本地"),
                )
            }
            val result = repository.getNode(workId, nodeId, forceRefresh = forceRefresh, speculative = speculative)
            if (!speculative && offline != null && result is ApiResult.Failure && result.error.isNetworkOrServer) {
                ApiResult.Success(offline)
            } else result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ApiResult.Failure(ApiException(-1, "reader.chapter_load", "章节加载失败，请重试"))
        }
    }

}

/** At most one speculative image decode runs across the visible page and its neighboring chapter. */
internal class ReaderMediaPrefetch(private val context: Context, private val loader: ImageLoader) {
    private val gate = Mutex()

    suspend fun warm(urls: List<String>, widthPx: Int) {
        if (widthPx <= 0) return
        val width = widthPx.coerceAtMost(1440)
        gate.withLock {
            for (url in urls.asSequence().filter { it.isNotBlank() }.distinct().take(3)) {
                withTimeoutOrNull(1_500L) {
                    loader.execute(
                        ImageRequest.Builder(context)
                            .data(url)
                            .size(Size(Dimension.Pixels(width), Dimension.Undefined))
                            .precision(Precision.INEXACT)
                            .build(),
                    )
                }
            }
        }
    }
}
