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
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import net.igng.core.network.ApiException
import net.igng.core.network.ApiResult
import net.igng.ink.core.data.InkReaderImages
import net.igng.ink.core.data.InkWorkRepository
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkWorkDetailDto

/** Scoped to one composed reader session. Calls and leases are managed on the UI dispatcher. */
internal class ReaderChapterLoader(
    private val workId: Int,
    private val repository: InkWorkRepository,
    private val scope: CoroutineScope,
    private val mayPrefetch: () -> Boolean,
    private val isNetworkConnected: () -> Boolean = { true },
    private val currentWork: () -> InkWorkDetailDto? = { null },
    private val localCopy: Boolean = false,
) {
    private data class LoadKey(val nodeId: String, val refresh: Boolean)

    private class Load(val result: Deferred<ApiResult<InkNodeDetailDto>>) {
        var readers = 0
    }

    private val running = mutableMapOf<LoadKey, Load>()

    private fun permitsFallback(id: String, node: InkNodeDetailDto): Boolean {
        val work = currentWork()
        return node.permitsDownload(work?.permitsProtectedOffline == true) && node.node.id == id && (work == null ||
            (work.canDownloadNode(id) && work.editionVersion == node.editionVersion))
    }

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
                    repository.peekNode(workId, nodeId)?.takeIf { permitsFallback(nodeId, it) }?.let { return ApiResult.Success(it) }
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
            if (localCopy || !isNetworkConnected()) {
                val saved = repository.readDownloadedNode(workId, nodeId)
                if (saved != null) return ApiResult.Success(saved.copy(previous = null, next = null))
                if (localCopy) return ApiResult.Failure(ApiException(0, "reader.offline_not_downloaded", "本章尚未下载到本地"))
            }
            if (!forceRefresh && currentWork()?.id == workId) {
                val saved = repository.readDownloadedNode(workId, nodeId)
                if (saved != null && saved.node.id == nodeId && currentWork()?.canReadDownloadedNode(saved) == true) {
                    return ApiResult.Success(saved.copy(fromDownload = true))
                }
            }
            val offline = if (forceRefresh) null else repository.hydrateNode(workId, nodeId, currentWork())
                ?.takeIf { permitsFallback(nodeId, it) }
            if (offline != null && repository.peekRecentPublicText(workId, nodeId, currentWork()) == offline) {
                return ApiResult.Success(offline)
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
            if (!speculative && !forceRefresh && result is ApiResult.Failure && result.error.isNetworkOrServer && offline != null) {
                return ApiResult.Success(offline)
            }
            result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ApiResult.Failure(ApiException(-1, "reader.chapter_load", "章节加载失败，请重试"))
        }
    }

}

internal fun prefetchableReaderImages(urls: List<String>): List<String> =
    urls.asSequence().filter { it.isNotBlank() && "/api/v1/" !in it }.distinct().take(4).toList()

/**
 * Bounded concurrent image prefetcher across the visible page and neighboring chapter.
 * Uses [Semaphore] (3 slots) with a 5s per-image soft timeout so one slow comic panel never
 * head-of-line blocks or prematurely aborts adjacent pages.
 */
internal class ReaderMediaPrefetch(
    private val context: Context,
    private val loader: ImageLoader,
    private val images: InkReaderImages,
) {
    private val slots = Semaphore(permits = 3)

    suspend fun warm(urls: List<String>, widthPx: Int) {
        if (widthPx <= 0) return
        val width = widthPx.coerceAtMost(1440)
        // Keep speculative gateway requests off. Visible pages retain their bytes for this visit.
        val targets = prefetchableReaderImages(urls)
        if (targets.isEmpty()) return
        coroutineScope {
            targets.map { url ->
                async {
                    slots.withPermit {
                        withTimeoutOrNull(5_000L) {
                            loader.execute(
                                ImageRequest.Builder(context)
                                    .data(images.model(url))
                                    .size(Size(Dimension.Pixels(width), Dimension.Undefined))
                                    .precision(Precision.INEXACT)
                                    .build(),
                            )
                        }
                    }
                }
            }.awaitAll()
        }
    }
}
