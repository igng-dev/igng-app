package net.igng.ink.core.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import net.igng.core.network.ApiException
import net.igng.core.network.ApiResult
import net.igng.ink.core.model.InkDownloadStatus
import net.igng.ink.core.model.InkDownloadTaskState
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkMediaDeliveryDto
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNodesBatchDto
import net.igng.ink.core.model.InkSiteEndpoints
import net.igng.ink.core.model.InkWorkDetailDto
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class InkOfflineMediaTarget(
    val mediaId: String,
    val primaryUrl: String,
    val protectedDownload: Boolean = false,
) {
    // The index matches the original, versioned reading URL. Only the download request opts in.
    val downloadUrl: String get() = if (!protectedDownload) primaryUrl else
        requireNotNull(primaryUrl.toHttpUrlOrNull()).newBuilder().setQueryParameter("offline", "1").build().toString()
}

class InkOfflineRateLimitException(
    val retryAfterMs: Long,
    message: String = "请求过于频繁",
) : IOException(message)

class InkOfflineHttpStatusException(
    val code: Int,
    message: String = "HTTP $code",
) : IOException(message)

/**
 * Pure media extraction and image validation helpers shared by [InkOfflineDownloadManager] and unit tests.
 */
object InkOfflineMediaCollector {
    private fun approvedTarget(
        workId: Int,
        rawMediaId: String?,
        deliveries: Map<String, InkMediaDeliveryDto>,
        endpoints: InkSiteEndpoints,
        protectedDownload: Boolean,
    ): InkOfflineMediaTarget? {
        val id = InkOfflineMediaKeys.normalizeMediaId(rawMediaId) ?: return null
        val delivery = deliveries[id] ?: deliveries["med_$id"] ?: return null
        if (delivery.display != "IMAGE" || delivery.warningChallenge != null ||
            (!protectedDownload && !delivery.permitsOffline)) return null
        val url = endpoints.resolveMediaUrl(delivery.url, workId) ?: return null
        if (url.substringBefore('?') != endpoints.workMediaUrl(workId, id)) return null
        val parsed = url.toHttpUrlOrNull() ?: return null
        if ("offline" in parsed.queryParameterNames || parsed.fragment != null) return null
        return InkOfflineMediaTarget(InkOfflineMediaKeys.variantKey(url), url, protectedDownload)
    }

    fun collectChapterMediaTargets(
        workId: Int,
        payload: InkNodeDetailDto,
        endpoints: InkSiteEndpoints,
        protectedDownload: Boolean = false,
    ): List<InkOfflineMediaTarget> {
        val seen = LinkedHashSet<String>()
        val out = ArrayList<InkOfflineMediaTarget>()

        if (!payload.permitsDownload(protectedDownload)) return emptyList()
        fun addTarget(rawMediaId: String?) {
            val target = approvedTarget(workId, rawMediaId, payload.mediaDelivery, endpoints, protectedDownload) ?: return
            if (seen.add(target.mediaId)) out.add(target)
        }
        payload.pages.forEach { addTarget(it.mediaId) }

        // Novel inline image blocks
        payload.node.blocks.forEach { block ->
            if (block.type == "image") {
                addTarget(block.mediaId)
            }
        }

        return out
    }

    /**
     * Collects unlocked character portraits, character illustrations, and lore illustrations
     * so `SupplementalDrawer` also renders completely offline.
     */
    fun collectSupplementalMediaTargets(
        work: InkWorkDetailDto,
        endpoints: InkSiteEndpoints,
    ): List<InkOfflineMediaTarget> {
        val seen = LinkedHashSet<String>()
        val out = ArrayList<InkOfflineMediaTarget>()

        if (!work.permitsOffline) return emptyList()
        fun addMediaId(raw: String?) {
            val target = approvedTarget(work.id, raw, work.mediaDelivery, endpoints, work.permitsProtectedOffline) ?: return
            if (seen.add(target.mediaId)) out.add(target)
        }

        work.metadata.characters.forEach { character ->
            addMediaId(character.mediaId)
            character.illustrations.forEach { ill ->
                if (!ill.locked) addMediaId(ill.mediaId)
            }
        }
        work.metadata.lore.forEach { lore ->
            if (!lore.locked) {
                lore.contents.forEach { content ->
                    if (!content.locked) {
                        content.illustrations.forEach { ill ->
                            if (!ill.locked) addMediaId(ill.mediaId)
                        }
                    }
                }
            }
        }
        return out
    }

    fun collectCoverTarget(
        work: InkWorkDetailDto,
        endpoints: InkSiteEndpoints,
    ): InkOfflineMediaTarget? {
        if (!work.permitsOffline) return null
        val id = work.metadata.coverId ?: return null
        val delivery = work.coverDelivery?.let { mapOf(id.removePrefix("med_") to it) } ?: work.mediaDelivery
        return approvedTarget(work.id, id, delivery, endpoints, work.permitsProtectedOffline)
    }

    /**
     * Rejects non-image payloads (such as HTML/JSON error pages) before persisting to disk.
     */
    fun isValidImagePayload(contentType: String?, headBytes: ByteArray, headLen: Int): Boolean {
        if (headLen <= 0) return false
        val ct = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (ct.startsWith("text/") || ct.contains("json") || ct.contains("html") || ct.contains("xml")) {
            return false
        }
        if (ct.startsWith("image/")) return true
        return looksLikeImageMagic(headBytes, headLen)
    }

    private fun looksLikeImageMagic(buf: ByteArray, len: Int): Boolean {
        if (len < 4) return false
        val b0 = buf[0].toInt() and 0xFF
        val b1 = buf[1].toInt() and 0xFF
        val b2 = buf[2].toInt() and 0xFF
        val b3 = buf[3].toInt() and 0xFF
        // JPEG
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return true
        // PNG
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return true
        // GIF
        if (b0 == 0x47 && b1 == 0x49 && b2 == 0x46 && b3 == 0x38) return true
        // BMP
        if (b0 == 0x42 && b1 == 0x4D) return true
        // WebP: RIFF....WEBP
        if (len >= 12 && b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
            buf[8].toInt() == 'W'.code && buf[9].toInt() == 'E'.code &&
            buf[10].toInt() == 'B'.code && buf[11].toInt() == 'P'.code
        ) return true
        // AVIF / HEIF / ISO BMFF: ....ftyp
        if (len >= 8 && buf[4].toInt() == 'f'.code && buf[5].toInt() == 't'.code &&
            buf[6].toInt() == 'y'.code && buf[7].toInt() == 'p'.code
        ) return true
        return false
    }
}

interface InkOfflineRemoteGateway {
    suspend fun fetchWorkDetail(workId: Int): ApiResult<InkWorkDetailDto>
    suspend fun fetchNodesBatch(workId: Int, nodeIds: List<String>): ApiResult<InkNodesBatchDto>
    suspend fun fetchSingleNode(workId: Int, nodeId: String): ApiResult<InkNodeDetailDto>
    suspend fun downloadImageToFile(url: String, destFile: File): Long
}

class DefaultInkOfflineRemoteGateway(
    private val workRepository: InkWorkRepository,
    private val mediaOkHttpClient: OkHttpClient,
) : InkOfflineRemoteGateway {

    override suspend fun fetchWorkDetail(workId: Int): ApiResult<InkWorkDetailDto> =
        workRepository.getWorkDetail(workId)

    override suspend fun fetchNodesBatch(workId: Int, nodeIds: List<String>): ApiResult<InkNodesBatchDto> =
        workRepository.fetchNodesBatch(workId, nodeIds)

    override suspend fun fetchSingleNode(workId: Int, nodeId: String): ApiResult<InkNodeDetailDto> =
        workRepository.getNode(workId, nodeId, forceRefresh = true)

    override suspend fun downloadImageToFile(url: String, destFile: File): Long =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url).get().build()
            mediaOkHttpClient.newCall(request).execute().use { response ->
                val code = response.code
                if (code == 429 || code == 503 || code == 502 || code == 504) {
                    val retryAfterSec = response.header("Retry-After")?.trim()?.toLongOrNull()
                    val delayMs = (retryAfterSec ?: 2L).coerceIn(1L, Long.MAX_VALUE / 1000L) * 1000L
                    throw InkOfflineRateLimitException(delayMs, "服务器繁忙 ($code)")
                }
                if (!response.isSuccessful) {
                    throw InkOfflineHttpStatusException(code, "图片下载失败 ($code)")
                }
                val permission = if (request.url.queryParameter("offline") == "1") "X-IGNG-Offline-Allowed" else "X-IGNG-Cacheable"
                if (response.request.url != request.url || response.header(permission) != "1" ||
                    response.header("X-IGNG-Image-State") != "IMAGE") {
                    throw InkOfflineHttpStatusException(403, "此图片仅限在线查看")
                }
                val body = response.body ?: throw IOException("响应内容为空")
                val expectedLength = body.contentLength()
                val contentType = response.header("Content-Type")
                val head = ByteArray(16)
                var headLen = 0
                var totalWritten = 0L

                body.byteStream().use { input ->
                    FileOutputStream(destFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            if (headLen < head.size) {
                                val copyCount = minOf(read, head.size - headLen)
                                System.arraycopy(buffer, 0, head, headLen, copyCount)
                                headLen += copyCount
                            }
                            output.write(buffer, 0, read)
                            totalWritten += read
                        }
                        output.fd.sync()
                    }
                }

                if (totalWritten <= 0L) {
                    throw IOException("下载的图片为空")
                }
                if (expectedLength > 0L && totalWritten != expectedLength) {
                    throw IOException("图片下载不完整 ($totalWritten/$expectedLength)")
                }
                if (!InkOfflineMediaCollector.isValidImagePayload(contentType, head, headLen)) {
                    throw IOException("返回内容不是有效图片")
                }
                totalWritten
            }
        }
}

interface InkNetworkInspector {
    fun isConnected(): Boolean
    fun isMetered(): Boolean
}

class AndroidInkNetworkInspector(
    private val context: Context,
) : InkNetworkInspector {
    private val cm: ConnectivityManager?
        get() = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    override fun isConnected(): Boolean {
        val manager = cm ?: return false
        val active = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun isMetered(): Boolean {
        val manager = cm ?: return false
        val active = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(active) ?: return manager.isActiveNetworkMetered
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}

/**
 * Coordinates the persistent offline download queue, chunked batch chapter fetching,
 * bounded-concurrency media downloads, pause/resume/cancel/retry, low-storage protection,
 * Wi-Fi policy enforcement, and WorkManager foreground execution.
 */
class InkOfflineDownloadManager(
    val storage: InkOfflineStorage,
    private val endpoints: InkSiteEndpoints,
    private val remote: InkOfflineRemoteGateway,
    private val network: InkNetworkInspector,
    private val wifiOnlyProvider: suspend () -> Boolean,
    private val activeUserIdProvider: () -> Long?,
    private val activeOwner: () -> Boolean = { true },
    private val onRateLimited: () -> Unit = {},
    private val scheduleBackgroundWorker: (requireUnmetered: Boolean) -> Unit = {},
    private val appScope: CoroutineScope = CoroutineScope(Dispatchers.IO),
    private val minFreeDiskBytes: Long = MIN_FREE_DISK_BYTES,
    private val chapterChunkSize: Int = DEFAULT_CHAPTER_CHUNK_SIZE,
    private val mediaConcurrency: Int = DEFAULT_MEDIA_CONCURRENCY,
) {
    private val stateLock = Any()
    private val queueRunMutex = Mutex()
    private val downloadCooldown = InkMediaCooldown()
    @Volatile
    private var queueRunning = false
    private val pausedWorkIds = ConcurrentHashMap.newKeySet<Int>()
    private val canceledWorkIds = ConcurrentHashMap.newKeySet<Int>()
    private val activeWorkJobs = ConcurrentHashMap<Int, Job>()

    private val _tasks = MutableStateFlow<Map<Int, InkDownloadTaskState>>(emptyMap())
    val tasks: StateFlow<Map<Int, InkDownloadTaskState>> = _tasks.asStateFlow()

    val catalog: StateFlow<Map<Int, net.igng.ink.core.model.InkOfflineWorkSummary>>
        get() = storage.catalog

    val completedNodesByWork: StateFlow<Map<Int, Set<String>>>
        get() = storage.completedNodesByWork

    init {
        restorePersistedQueue()
    }

    fun isNetworkConnected(): Boolean = network.isConnected()
    fun isMeteredNetwork(): Boolean = network.isMetered()

    fun activeTaskCount(): Int = _tasks.value.values.count { it.isActive }

    /**
     * Enqueues a download for [nodeIds] of [workId]. Merges cleanly with an existing task for
     * the same work so adding more chapters or retrying preserves progress.
     */
    fun enqueueDownload(
        workId: Int,
        workTitle: String,
        workType: String,
        nodeIds: List<String>,
        allowMeteredOnce: Boolean = false,
        forceUpdateExisting: Boolean = false,
    ) {
        val cleanIds = nodeIds.filter { it.isNotBlank() }.distinct()
        if (workId <= 0 || cleanIds.isEmpty()) return

        pausedWorkIds.remove(workId)
        canceledWorkIds.remove(workId)

        val now = System.currentTimeMillis()
        val updated = synchronized(stateLock) {
            val map = _tasks.value.toMutableMap()
            val prev = map[workId]
            val mergedTargets = if (prev != null && !prev.isTerminal) {
                (prev.targetNodeIds + cleanIds).distinct()
            } else {
                cleanIds
            }
            val next = InkDownloadTaskState(
                workId = workId,
                workTitle = workTitle.ifBlank { prev?.workTitle ?: "作品 #$workId" },
                workType = workType.ifBlank { prev?.workType ?: "MANUSCRIPT" },
                status = InkDownloadStatus.QUEUED,
                targetNodeIds = mergedTargets,
                completedNodeIds = if (prev != null && !prev.isTerminal && !forceUpdateExisting) prev.completedNodeIds else emptyList(),
                failedNodeIds = emptyList(),
                skippedNodeIds = if (prev != null && !prev.isTerminal && !forceUpdateExisting) prev.skippedNodeIds else emptyList(),
                completedMediaCount = if (prev != null && !prev.isTerminal && !forceUpdateExisting) prev.completedMediaCount else 0,
                totalMediaCount = if (prev != null && !prev.isTerminal && !forceUpdateExisting) prev.totalMediaCount else 0,
                downloadedBytes = if (prev != null && !prev.isTerminal && !forceUpdateExisting) prev.downloadedBytes else 0L,
                allowMeteredOnce = allowMeteredOnce || (prev?.allowMeteredOnce == true && !prev.isTerminal),
                forceUpdateExisting = forceUpdateExisting,
                errorMessage = null,
                updatedAtMs = now,
            )
            map[workId] = next
            _tasks.value = map
            next
        }
        persistQueueAsync()
        triggerWorkerForCurrentQueue(preferUnmetered = !updated.allowMeteredOnce)
    }

    /**
     * Convenience helper: fetches latest work detail and enqueues all chapters not yet downloaded
     * (or all chapters if [includeRevisions] is true).
     */
    suspend fun enqueueUpdateForWork(
        workId: Int,
        allowMeteredOnce: Boolean = false,
        includeRevisions: Boolean = false,
    ): ApiResult<Int> {
        val detailRes = remote.fetchWorkDetail(workId)
        val detail = when (detailRes) {
            is ApiResult.Success -> detailRes.data
            is ApiResult.Failure -> return detailRes
        }
        if (!activeOwner() || !detail.permitsOffline || (detail.permitsProtectedOffline && activeUserIdProvider() == null)) {
            return ApiResult.Failure(ApiException(403, "ink.online_only", "当前作品仅支持在线阅读"))
        }
        val readable = detail.readableDirectoryNodes().filter { detail.canDownloadNode(it.id) }
        val existingManifest = storage.readManifest(workId)
        val existingNodes = existingManifest?.nodes.orEmpty()
        val targets = readable.filter { node ->
            val rec = existingNodes[node.id]
            if (rec == null || !rec.complete) {
                true
            } else {
                includeRevisions && detail.editionVersion > rec.editionVersion
            }
        }.map { it.id }

        if (targets.isEmpty()) {
            // Still refresh WorkDetail snapshot so `hasUpdate` clears cleanly
            storage.saveWorkDetailSnapshot(
                work = detail,
                downloadedByUserId = activeUserIdProvider(),
                coverMediaId = InkOfflineMediaCollector.collectCoverTarget(detail, endpoints)?.mediaId,
                supplementalMediaIds = InkOfflineMediaCollector.collectSupplementalMediaTargets(detail, endpoints).map { it.mediaId },
            )
            return ApiResult.Success(0)
        }
        enqueueDownload(
            workId = detail.id,
            workTitle = detail.title,
            workType = detail.type,
            nodeIds = targets,
            allowMeteredOnce = allowMeteredOnce,
            forceUpdateExisting = includeRevisions,
        )
        return ApiResult.Success(targets.size)
    }

    fun pauseDownload(workId: Int) {
        pausedWorkIds.add(workId)
        activeWorkJobs[workId]?.cancel()
        updateTask(workId) { cur ->
            if (cur.isTerminal) cur else cur.copy(
                status = InkDownloadStatus.PAUSED,
                errorMessage = null,
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun resumeDownload(workId: Int, allowMeteredOnce: Boolean = false) {
        val existing = _tasks.value[workId] ?: return
        pausedWorkIds.remove(workId)
        canceledWorkIds.remove(workId)
        val nextTargets = if (existing.status == InkDownloadStatus.PARTIAL_FAILED && existing.failedNodeIds.isNotEmpty()) {
            (existing.targetNodeIds).distinct()
        } else {
            existing.targetNodeIds
        }
        updateTask(workId) { cur ->
            cur.copy(
                status = InkDownloadStatus.QUEUED,
                targetNodeIds = nextTargets,
                failedNodeIds = emptyList(),
                allowMeteredOnce = allowMeteredOnce || cur.allowMeteredOnce,
                errorMessage = null,
                updatedAtMs = System.currentTimeMillis(),
            )
        }
        triggerWorkerForCurrentQueue(preferUnmetered = !(allowMeteredOnce || existing.allowMeteredOnce))
    }

    fun cancelDownload(workId: Int) {
        canceledWorkIds.add(workId)
        pausedWorkIds.remove(workId)
        activeWorkJobs[workId]?.cancel()
        synchronized(stateLock) {
            val map = _tasks.value.toMutableMap()
            map.remove(workId)
            _tasks.value = map
        }
        persistQueueAsync()
    }

    fun dismissTask(workId: Int) {
        synchronized(stateLock) {
            val current = _tasks.value[workId] ?: return
            if (!current.isActive) {
                val map = _tasks.value.toMutableMap()
                map.remove(workId)
                _tasks.value = map
            }
        }
        persistQueueAsync()
    }

    suspend fun deleteOfflineWork(workId: Int) {
        cancelDownload(workId)
        storage.deleteWork(workId)
    }

    suspend fun deleteOfflineNodes(workId: Int, nodeIds: Collection<String>) {
        if (nodeIds.isEmpty()) return
        storage.deleteNodes(workId, nodeIds)
    }

    /**
     * Drains all runnable tasks in the queue serially (called by [InkOfflineDownloadWorker] or tests).
     * Returns `true` if any task remains deferred for Wi-Fi (`WAITING_WIFI`).
     */
    suspend fun runPendingQueue(
        onProgress: suspend (InkDownloadTaskState) -> Unit = {},
    ): Boolean = queueRunMutex.withLock {
        queueRunning = true
        try {
        var anyWaitingWifi = false
        val wifiOnly = wifiOnlyProvider()

        while (true) {
            val nextTask = synchronized(stateLock) {
                _tasks.value.values
                    .filter {
                        it.status == InkDownloadStatus.QUEUED ||
                            it.status == InkDownloadStatus.PREPARING ||
                            it.status == InkDownloadStatus.DOWNLOADING ||
                            it.status == InkDownloadStatus.WAITING_WIFI
                    }
                    .sortedBy { it.updatedAtMs }
                    .firstOrNull { task ->
                        !(wifiOnly && !task.allowMeteredOnce && network.isConnected() && network.isMetered())
                    }
            }

            if (nextTask == null) {
                // Mark remaining Wi-Fi-blocked tasks as WAITING_WIFI
                val waiting = synchronized(stateLock) {
                    _tasks.value.values.filter {
                        (it.status == InkDownloadStatus.QUEUED || it.status == InkDownloadStatus.WAITING_WIFI) &&
                            wifiOnly && !it.allowMeteredOnce
                    }
                }
                waiting.forEach { task ->
                    anyWaitingWifi = true
                    if (task.status != InkDownloadStatus.WAITING_WIFI) {
                        updateTask(task.workId) {
                            it.copy(
                                status = InkDownloadStatus.WAITING_WIFI,
                                errorMessage = "等待连接 Wi-Fi 后自动下载",
                                updatedAtMs = System.currentTimeMillis(),
                            )
                        }
                    }
                }
                break
            }

            val deferredForWifi = executeSingleWorkTask(nextTask.workId, onProgress)
            if (deferredForWifi) {
                anyWaitingWifi = true
            }
        }

        if (anyWaitingWifi) {
            scheduleBackgroundWorker(true)
        }
        anyWaitingWifi
        } finally {
            queueRunning = false
        }
    }

    private suspend fun executeSingleWorkTask(
        workId: Int,
        onProgress: suspend (InkDownloadTaskState) -> Unit,
    ): Boolean {
        if (canceledWorkIds.contains(workId) || pausedWorkIds.contains(workId)) return false
        if (!network.isConnected()) {
            updateTask(workId) {
                it.copy(
                    status = InkDownloadStatus.PAUSED,
                    errorMessage = "当前无网络连接，联网后可继续下载",
                    updatedAtMs = System.currentTimeMillis(),
                )
            }
            return false
        }

        val initialTask = _tasks.value[workId] ?: return false
        val wifiOnly = wifiOnlyProvider()
        if (wifiOnly && !initialTask.allowMeteredOnce && network.isMetered()) {
            updateTask(workId) {
                it.copy(
                    status = InkDownloadStatus.WAITING_WIFI,
                    errorMessage = "当前为移动网络，等待 Wi-Fi 后继续",
                    updatedAtMs = System.currentTimeMillis(),
                )
            }
            return true
        }

        if (storage.availableDeviceBytes() in 1L until minFreeDiskBytes) {
            updateTask(workId) {
                it.copy(
                    status = InkDownloadStatus.PAUSED,
                    errorMessage = "设备剩余存储空间不足（需预留 ${InkFormatters.formatStorageSize(minFreeDiskBytes)}）",
                    updatedAtMs = System.currentTimeMillis(),
                )
            }
            return false
        }

        var deferredForWifi = false
        val job = coroutineScope {
            val runner = launch(Dispatchers.IO) {
                runWorkDownloadBody(
                    workId = workId,
                    onProgress = onProgress,
                    onDeferredForWifi = { deferredForWifi = true },
                )
            }
            activeWorkJobs[workId] = runner
            try {
                runner.join()
            } finally {
                activeWorkJobs.remove(workId, runner)
            }
        }
        return deferredForWifi
    }

    private suspend fun runWorkDownloadBody(
        workId: Int,
        onProgress: suspend (InkDownloadTaskState) -> Unit,
        onDeferredForWifi: () -> Unit,
    ) {
        val taskAtStart = _tasks.value[workId] ?: return
        updateTask(workId) {
            it.copy(
                status = InkDownloadStatus.PREPARING,
                errorMessage = null,
                updatedAtMs = System.currentTimeMillis(),
            )
        }?.let { onProgress(it) }

        val workDetail = when (val detailRes = remote.fetchWorkDetail(workId)) {
            is ApiResult.Success -> detailRes.data
            is ApiResult.Failure -> {
                updateTask(workId) {
                    it.copy(
                        status = InkDownloadStatus.PARTIAL_FAILED,
                        failedNodeIds = it.targetNodeIds,
                        errorMessage = detailRes.error.message,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                }
                return
            }
        }
        if (isStopped(workId)) return
        if (!workDetail.permitsOffline || workDetail.id != workId ||
            (workDetail.permitsProtectedOffline && activeUserIdProvider() == null)) {
            updateTask(workId) {
                it.copy(
                    status = InkDownloadStatus.PARTIAL_FAILED,
                    failedNodeIds = it.targetNodeIds,
                    errorMessage = "该作品仅支持在线阅读",
                    updatedAtMs = System.currentTimeMillis(),
                )
            }
            return
        }

        val coverTarget = InkOfflineMediaCollector.collectCoverTarget(workDetail, endpoints)
        val supplementalTargets = InkOfflineMediaCollector.collectSupplementalMediaTargets(workDetail, endpoints)
        val metadataTargets = buildList {
            if (coverTarget != null) add(coverTarget)
            addAll(supplementalTargets)
        }
        val downloadedBytesAcc = AtomicLong(taskAtStart.downloadedBytes)
        if (metadataTargets.isNotEmpty()) {
            downloadMediaBatch(
                workId = workId,
                targets = metadataTargets,
                downloadedBytesAcc = downloadedBytesAcc,
                onOneDone = {},
                bestEffort = true,
            )
        }

        storage.saveWorkDetailSnapshot(
            work = workDetail,
            downloadedByUserId = activeUserIdProvider(),
            coverMediaId = coverTarget?.mediaId,
            supplementalMediaIds = supplementalTargets.map { it.mediaId },
        )

        val existingManifest = storage.readManifest(workId)
        val existingCompleted = existingManifest?.nodes.orEmpty()
        val nodeDirMap = workDetail.nodes.associateBy { it.id }

        val completedSet = LinkedHashSet<String>(taskAtStart.completedNodeIds)
        val skippedSet = LinkedHashSet<String>(taskAtStart.skippedNodeIds)
        val failedSet = LinkedHashSet<String>()
        val pendingIds = ArrayList<String>()

        for (nid in taskAtStart.targetNodeIds) {
            if (!workDetail.canDownloadNode(nid)) {
                skippedSet.add(nid)
                continue
            }
            val existing = existingCompleted[nid]
            val alreadyFresh = existing != null &&
                existing.complete &&
                (!taskAtStart.forceUpdateExisting || existing.editionVersion >= workDetail.editionVersion)
            if (alreadyFresh) {
                skippedSet.add(nid)
                continue
            }
            pendingIds.add(nid)
        }

        if (pendingIds.isEmpty()) {
            updateTask(workId) {
                it.copy(
                    workTitle = workDetail.title,
                    workType = workDetail.type,
                    status = InkDownloadStatus.COMPLETED,
                    completedNodeIds = completedSet.toList(),
                    skippedNodeIds = skippedSet.toList(),
                    failedNodeIds = emptyList(),
                    downloadedBytes = downloadedBytesAcc.get(),
                    errorMessage = null,
                    updatedAtMs = System.currentTimeMillis(),
                )
            }?.let { onProgress(it) }
            return
        }

        // Estimate initial total media count from directory metadata (updated dynamically as real batches arrive)
        val initialEstimatedMedia = pendingIds.sumOf { nid ->
            (nodeDirMap[nid]?.imageCount ?: 0).coerceAtLeast(0)
        }
        val completedMediaAcc = AtomicInteger(0)
        val totalMediaAcc = AtomicInteger(initialEstimatedMedia)

        updateTask(workId) {
            it.copy(
                workTitle = workDetail.title,
                workType = workDetail.type,
                status = InkDownloadStatus.DOWNLOADING,
                completedNodeIds = completedSet.toList(),
                skippedNodeIds = skippedSet.toList(),
                failedNodeIds = emptyList(),
                completedMediaCount = 0,
                totalMediaCount = totalMediaAcc.get(),
                downloadedBytes = downloadedBytesAcc.get(),
                updatedAtMs = System.currentTimeMillis(),
            )
        }?.let { onProgress(it) }

        val chunks = pendingIds.chunked(chapterChunkSize.coerceIn(1, 35))
        var lastErrorMsg: String? = null

        for (chunk in chunks) {
            if (isStopped(workId)) return
            if (!network.isConnected()) {
                updateTask(workId) {
                    it.copy(
                        status = InkDownloadStatus.PAUSED,
                        completedNodeIds = completedSet.toList(),
                        skippedNodeIds = skippedSet.toList(),
                        errorMessage = "网络已断开，联网后可继续下载",
                        updatedAtMs = System.currentTimeMillis(),
                    )
                }
                return
            }
            if (wifiOnlyProvider() && !(_tasks.value[workId]?.allowMeteredOnce ?: false) && network.isMetered()) {
                onDeferredForWifi()
                updateTask(workId) {
                    it.copy(
                        status = InkDownloadStatus.WAITING_WIFI,
                        completedNodeIds = completedSet.toList(),
                        skippedNodeIds = skippedSet.toList(),
                        errorMessage = "已切换至移动网络，等待 Wi-Fi 后继续",
                        updatedAtMs = System.currentTimeMillis(),
                    )
                }
                return
            }
            val avail = storage.availableDeviceBytes()
            if (avail in 1L until minFreeDiskBytes) {
                updateTask(workId) {
                    it.copy(
                        status = InkDownloadStatus.PAUSED,
                        completedNodeIds = completedSet.toList(),
                        skippedNodeIds = skippedSet.toList(),
                        errorMessage = "设备剩余存储空间不足（需预留 ${InkFormatters.formatStorageSize(minFreeDiskBytes)}）",
                        updatedAtMs = System.currentTimeMillis(),
                    )
                }
                return
            }

            val batchPayloads = fetchChunkWithRetry(workId, chunk) { err ->
                lastErrorMsg = err.message
            }

            for (nid in chunk) {
                if (isStopped(workId)) return
                val payload = batchPayloads[nid]
                if (payload == null) {
                    failedSet.add(nid)
                    continue
                }
                val protectedDownload = workDetail.permitsProtectedOffline
                if (!workDetail.canDownloadNode(nid) || !payload.permitsDownload(protectedDownload) ||
                    payload.node.id != nid || payload.redirectNodeId != null ||
                    payload.editionVersion != workDetail.editionVersion) {
                    skippedSet.add(nid)
                    continue
                }

                val mediaTargets = InkOfflineMediaCollector.collectChapterMediaTargets(workId, payload, endpoints, protectedDownload)
                if ((workDetail.isGallery && payload.pages.isEmpty()) ||
                    payload.pages.map { it.mediaId }.distinct().size > mediaTargets.size) {
                    failedSet.add(nid)
                    lastErrorMsg = "该话缺少可下载的页面，请刷新作品后重试"
                    continue
                }
                val expectedForNode = (nodeDirMap[nid]?.imageCount ?: 0).coerceAtLeast(0)
                if (mediaTargets.size > expectedForNode) {
                    totalMediaAcc.addAndGet(mediaTargets.size - expectedForNode)
                } else if (expectedForNode > mediaTargets.size && totalMediaAcc.get() >= (expectedForNode - mediaTargets.size)) {
                    totalMediaAcc.addAndGet(-(expectedForNode - mediaTargets.size))
                }

                var lastMediaNotifyMs = 0L
                val allMediaOk = if (mediaTargets.isEmpty()) {
                    true
                } else {
                    downloadMediaBatch(
                        workId = workId,
                        targets = mediaTargets,
                        downloadedBytesAcc = downloadedBytesAcc,
                        onOneDone = {
                            val doneMedia = completedMediaAcc.incrementAndGet()
                            val now = System.currentTimeMillis()
                            if (now - lastMediaNotifyMs >= 350L || doneMedia >= totalMediaAcc.get()) {
                                lastMediaNotifyMs = now
                                updateTask(workId) { cur ->
                                    cur.copy(
                                        completedMediaCount = doneMedia,
                                        totalMediaCount = maxOf(totalMediaAcc.get(), doneMedia),
                                        downloadedBytes = downloadedBytesAcc.get(),
                                        updatedAtMs = now,
                                    )
                                }?.let { onProgress(it) }
                            }
                        },
                        bestEffort = false,
                    )
                }

                if (isStopped(workId)) return

                if (allMediaOk) {
                    val title = InkFormatters.displayNodeTitle(payload.node)
                    runCatching {
                        storage.saveCompleteNode(
                            workId = workId,
                            node = payload,
                            nodeTitle = title,
                            mediaIds = mediaTargets.map { it.mediaId },
                        )
                    }.onSuccess {
                        completedSet.add(nid)
                    }.onFailure { err ->
                        lastErrorMsg = err.message ?: "章节保存失败"
                        failedSet.add(nid)
                    }
                } else {
                    lastErrorMsg = lastErrorMsg ?: "部分图片下载失败"
                    failedSet.add(nid)
                }

                updateTask(workId) { cur ->
                    cur.copy(
                        completedNodeIds = completedSet.toList(),
                        skippedNodeIds = skippedSet.toList(),
                        failedNodeIds = failedSet.toList(),
                        completedMediaCount = completedMediaAcc.get(),
                        totalMediaCount = maxOf(totalMediaAcc.get(), completedMediaAcc.get()),
                        downloadedBytes = downloadedBytesAcc.get(),
                        updatedAtMs = System.currentTimeMillis(),
                    )
                }?.let { onProgress(it) }
            }
        }

        if (isStopped(workId)) return

        val finalStatus = if (failedSet.isEmpty()) {
            InkDownloadStatus.COMPLETED
        } else {
            InkDownloadStatus.PARTIAL_FAILED
        }
        val finalError = if (failedSet.isEmpty()) {
            null
        } else {
            lastErrorMsg ?: "${failedSet.size} 个章节下载失败，可点击重试"
        }
        updateTask(workId) { cur ->
            cur.copy(
                status = finalStatus,
                completedNodeIds = completedSet.toList(),
                skippedNodeIds = skippedSet.toList(),
                failedNodeIds = failedSet.toList(),
                completedMediaCount = completedMediaAcc.get(),
                totalMediaCount = maxOf(totalMediaAcc.get(), completedMediaAcc.get()),
                downloadedBytes = downloadedBytesAcc.get(),
                errorMessage = finalError,
                updatedAtMs = System.currentTimeMillis(),
            )
        }?.let { onProgress(it) }
    }

    private suspend fun fetchChunkWithRetry(
        workId: Int,
        chunk: List<String>,
        onError: (ApiException) -> Unit,
    ): Map<String, InkNodeDetailDto> {
        var attempt = 0
        while (attempt < 3) {
            if (isStopped(workId)) return emptyMap()
            when (val res = remote.fetchNodesBatch(workId, chunk)) {
                is ApiResult.Success -> {
                    val data = res.data
                    val enriched = data.nodes.toMutableMap()
                    // If server returned all requested nodes (or a subset), fill any missing via single fetch once
                    val missing = chunk.filterNot { it in enriched }
                    if (missing.isNotEmpty() && missing.size <= 3) {
                        for (nid in missing) {
                            if (isStopped(workId)) break
                            val single = remote.fetchSingleNode(workId, nid)
                            if (single is ApiResult.Success) {
                                enriched[nid] = single.data
                            }
                        }
                    }
                    return enriched
                }
                is ApiResult.Failure -> {
                    onError(res.error)
                    if (res.error.isRateLimited) {
                        onRateLimited()
                        delay(res.error.retryAfterSeconds?.coerceIn(1L, Long.MAX_VALUE / 1000L)?.times(1000L)
                            ?: RETRY_BACKOFF_MS.getOrElse(attempt) { 5_000L })
                        attempt++
                    } else if (res.error.isNetworkOrServer) {
                        delay(RETRY_BACKOFF_MS.getOrElse(attempt) { 4_000L })
                        attempt++
                    } else {
                        break
                    }
                }
            }
        }
        return emptyMap()
    }

    private suspend fun downloadMediaBatch(
        workId: Int,
        targets: List<InkOfflineMediaTarget>,
        downloadedBytesAcc: AtomicLong,
        onOneDone: suspend () -> Unit,
        bestEffort: Boolean,
    ): Boolean = coroutineScope {
        val semaphore = Semaphore(mediaConcurrency.coerceIn(1, 6))
        val results = targets.map { target ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    if (isStopped(workId)) return@withPermit false
                    if (storage.hasValidMedia(workId, target.mediaId)) {
                        onOneDone()
                        return@withPermit true
                    }
                    val ok = downloadSingleMediaWithRetry(workId, target, downloadedBytesAcc)
                    if (ok || bestEffort) {
                        onOneDone()
                    }
                    ok || bestEffort
                }
            }
        }.awaitAll()
        results.all { it }
    }

    private suspend fun downloadSingleMediaWithRetry(
        workId: Int,
        target: InkOfflineMediaTarget,
        downloadedBytesAcc: AtomicLong,
    ): Boolean {
        val url = target.downloadUrl
        var attempt = 0
        while (attempt < 3) {
            if (isStopped(workId)) return false
            try {
                downloadCooldown.awaitReady()
                if (isStopped(workId)) return false
                val savedFile = storage.writeMediaFileAtomic(workId, target.mediaId) { tmp ->
                    remote.downloadImageToFile(url, tmp).also { check(activeOwner()) }
                }
                downloadedBytesAcc.addAndGet(savedFile.length())
                return true
            } catch (ce: CancellationException) {
                throw ce
            } catch (rl: InkOfflineRateLimitException) {
                onRateLimited()
                downloadCooldown.record(rl.retryAfterMs / 1000L)
                attempt++
            } catch (httpErr: InkOfflineHttpStatusException) {
                if (httpErr.code == 403 || httpErr.code == 404 || httpErr.code == 410) {
                    break
                }
                delay(RETRY_BACKOFF_MS.getOrElse(attempt) { 4_000L })
                attempt++
            } catch (_: Throwable) {
                delay(RETRY_BACKOFF_MS.getOrElse(attempt) { 3_000L })
                attempt++
            }
        }
        return false
    }

    private fun isStopped(workId: Int): Boolean =
        !activeOwner() || pausedWorkIds.contains(workId) || canceledWorkIds.contains(workId)

    private fun updateTask(
        workId: Int,
        transform: (InkDownloadTaskState) -> InkDownloadTaskState,
    ): InkDownloadTaskState? {
        val next = synchronized(stateLock) {
            val cur = _tasks.value[workId] ?: return null
            val updated = transform(cur)
            val map = _tasks.value.toMutableMap()
            map[workId] = updated
            _tasks.value = map
            updated
        }
        persistQueueAsync()
        return next
    }

    private fun restorePersistedQueue() {
        val saved = storage.readQueueSnapshotBlocking()
        if (saved.isEmpty()) return
        val restored = LinkedHashMap<Int, InkDownloadTaskState>()
        saved.forEach { task ->
            // Any in-flight task interrupted by process kill transitions to QUEUED or PAUSED safely
            val normalized = when (task.status) {
                InkDownloadStatus.PREPARING,
                InkDownloadStatus.DOWNLOADING,
                -> task.copy(status = InkDownloadStatus.PAUSED, errorMessage = "下载已中断，点击继续")
                else -> task
            }
            restored[task.workId] = normalized
        }
        _tasks.value = restored
    }

    private fun persistQueueAsync() {
        val snapshot = synchronized(stateLock) {
            _tasks.value.values
                .filterNot { it.status == InkDownloadStatus.CANCELED }
                .sortedByDescending { it.updatedAtMs }
                .take(40)
        }
        appScope.launch(Dispatchers.IO) {
            runCatching { storage.saveQueueSnapshotBlocking(snapshot) }
        }
    }

    fun isQueueRunningNow(): Boolean = queueRunning

    private fun triggerWorkerForCurrentQueue(preferUnmetered: Boolean) {
        val hasMeteredAllowed = synchronized(stateLock) {
            _tasks.value.values.any { it.isActive && it.allowMeteredOnce }
        }
        scheduleBackgroundWorker(preferUnmetered && !hasMeteredAllowed)
    }

    companion object {
        const val MIN_FREE_DISK_BYTES = 200L * 1024L * 1024L
        const val DEFAULT_CHAPTER_CHUNK_SIZE = 25
        const val DEFAULT_MEDIA_CONCURRENCY = 3
        private val RETRY_BACKOFF_MS = longArrayOf(1_000L, 2_500L, 5_000L)

        @Volatile
        private var activeInstance: InkOfflineDownloadManager? = null

        fun attachActiveInstance(instance: InkOfflineDownloadManager) {
            activeInstance = instance
        }

        fun currentActiveInstance(): InkOfflineDownloadManager? = activeInstance
    }
}
