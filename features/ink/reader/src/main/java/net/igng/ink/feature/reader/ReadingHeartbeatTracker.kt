package net.igng.ink.feature.reader

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.igng.core.network.ApiResult
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.model.InkLocalReadRecord
import net.igng.ink.core.model.InkReadingHeartbeatRequest
import net.igng.ink.core.model.InkReadingPositionDto
import net.igng.ink.core.model.InkReadingQualificationDto
import net.igng.ink.core.model.InkTelemetryBatchRequest
import net.igng.ink.core.model.InkTelemetryEventRequest
import net.igng.ink.core.model.InkVisibleRangeRequest

/**
 * Coordinates Ink reading session lifecycle (`POST/PATCH /works/{id}/reading`),
 * active-reading coverage tracking, local offline/guest progress persistence,
 * and batched reader telemetry (`POST /works/{id}/telemetry`).
 */
class ReadingHeartbeatTracker(
    private val container: InkAppContainer,
    private val workId: Int,
    private val scope: CoroutineScope,
) {
    private val mutex = Mutex()

    private var sessionId: String? = null
    private var sequence: Int = 0
    private var lastFlushMs: Long = System.currentTimeMillis()
    private var pendingActiveSeconds: Double = 0.0
    private var currentNodeId: String? = null
    private var currentBlockId: String? = null
    private var currentOffset: Double = 0.0
    private val visibleRanges = LinkedHashMap<String, Pair<Double, Double>>()
    private val pendingTelemetry = mutableListOf<InkTelemetryEventRequest>()

    private val _qualification = MutableStateFlow<InkReadingQualificationDto?>(null)
    val qualification: StateFlow<InkReadingQualificationDto?> = _qualification.asStateFlow()

    private val _sessionReplaced = MutableStateFlow(false)
    val sessionReplaced: StateFlow<Boolean> = _sessionReplaced.asStateFlow()

    suspend fun openSession(authenticated: Boolean) {
        if (!authenticated) return
        mutex.withLock {
            if (sessionId != null) return
            when (val res = container.workRepository.openReadingSession(workId)) {
                is ApiResult.Success -> {
                    sessionId = res.data.resolvedSessionId.takeIf { it.isNotBlank() }
                    sequence = res.data.sequence
                    lastFlushMs = System.currentTimeMillis()
                    _sessionReplaced.value = false
                    res.data.reading?.let { _qualification.value = it }
                }
                is ApiResult.Failure -> Unit
            }
        }
    }

    fun recordVisibleUnit(unitId: String, start: Double = 0.0, end: Double = 1.0) {
        if (unitId.isBlank()) return
        val s = start.coerceIn(0.0, 1.0)
        val e = end.coerceIn(s, 1.0)
        synchronized(visibleRanges) {
            val prev = visibleRanges[unitId]
            if (prev == null) {
                visibleRanges[unitId] = s to e
            } else {
                visibleRanges[unitId] = minOf(prev.first, s) to maxOf(prev.second, e)
            }
        }
    }

    fun updatePosition(nodeId: String?, blockId: String? = null, offset: Double = 0.0) {
        currentNodeId = nodeId
        currentBlockId = blockId
        currentOffset = offset.coerceIn(0.0, 1.0)
    }

    fun enqueueTelemetry(type: String, targetId: String? = null, label: String? = null, seconds: Int? = null) {
        synchronized(pendingTelemetry) {
            if (pendingTelemetry.size < 40) {
                pendingTelemetry.add(InkTelemetryEventRequest(type = type, targetId = targetId, label = label, seconds = seconds))
            }
        }
    }

    fun tickActive(seconds: Double) {
        if (seconds <= 0.0) return
        pendingActiveSeconds += seconds
    }

    suspend fun flush(
        authenticated: Boolean,
        active: Boolean = true,
        readingMode: String? = null,
        localMeta: LocalProgressMeta? = null,
    ) {
        val elapsedSec = pendingActiveSeconds.coerceIn(0.0, 60.0)
        pendingActiveSeconds = 0.0
        lastFlushMs = System.currentTimeMillis()

        val ranges: List<InkVisibleRangeRequest> = synchronized(visibleRanges) {
            val list = visibleRanges.entries.map { (id, range) ->
                InkVisibleRangeRequest(id = id, start = range.first, end = range.second)
            }
            visibleRanges.clear()
            list
        }

        // Persist local reading record (supports both guest users and instant local resume)
        val nodeIdSnapshot = currentNodeId
        if (localMeta != null && !nodeIdSnapshot.isNullOrBlank()) {
            runCatching {
                container.settingsRepository.saveLocalReadProgress(
                    record = InkLocalReadRecord(
                        workId = workId,
                        title = localMeta.workTitle,
                        type = localMeta.workType,
                        coverUrl = localMeta.coverUrl,
                        authorName = localMeta.authorName,
                        nodeId = nodeIdSnapshot,
                        nodeTitle = localMeta.nodeTitle,
                        nodeIndex = localMeta.nodeIndex,
                        nodeTotal = localMeta.nodeTotal,
                        blockId = currentBlockId,
                        offset = currentOffset,
                    ),
                    secondsDelta = elapsedSec.toInt(),
                )
            }
            if (authenticated) {
                container.libraryRepository.optimisticUpdateReadingProgress(
                    workId = workId,
                    workTitle = localMeta.workTitle,
                    workType = localMeta.workType,
                    coverUrl = localMeta.coverUrl,
                    authorName = localMeta.authorName,
                    nodeId = nodeIdSnapshot,
                    nodeTitle = localMeta.nodeTitle,
                    nodeIndex = localMeta.nodeIndex,
                    nodeTotal = localMeta.nodeTotal,
                    secondsDelta = elapsedSec.toInt(),
                )
            }
        }

        // Flush telemetry batch (works for both authed & guest)
        val telemetryBatch: List<InkTelemetryEventRequest> = synchronized(pendingTelemetry) {
            if (pendingTelemetry.isEmpty()) emptyList()
            else {
                val copy = pendingTelemetry.toList()
                pendingTelemetry.clear()
                copy
            }
        }
        if (telemetryBatch.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                container.workRepository.sendTelemetry(
                    workId,
                    InkTelemetryBatchRequest(events = telemetryBatch, readingMode = readingMode),
                )
            }
        }

        if (!authenticated) return

        mutex.withLock {
            if (sessionId == null) {
                when (val openRes = container.workRepository.openReadingSession(workId)) {
                    is ApiResult.Success -> {
                        sessionId = openRes.data.resolvedSessionId.takeIf { it.isNotBlank() }
                        sequence = openRes.data.sequence
                    }
                    is ApiResult.Failure -> return
                }
            }
            val sid = sessionId ?: return
            if (elapsedSec <= 0.1 && ranges.isEmpty() && nodeIdSnapshot.isNullOrBlank()) return

            sequence += 1
            val req = InkReadingHeartbeatRequest(
                sessionId = sid,
                sequence = sequence,
                active = active,
                activeSeconds = elapsedSec,
                visible = ranges,
                position = nodeIdSnapshot?.let {
                    InkReadingPositionDto(
                        nodeId = it,
                        blockId = currentBlockId,
                        offset = currentOffset,
                    )
                },
            )
            when (val res = container.workRepository.sendHeartbeat(workId, req)) {
                is ApiResult.Success -> {
                    res.data.reading?.let { _qualification.value = it }
                }
                is ApiResult.Failure -> {
                    if (res.error.errorCode == "ink.session_replaced" || res.error.httpStatus == 409) {
                        sessionId = null
                        _sessionReplaced.value = true
                    }
                }
            }
        }
    }

    fun flushAsync(
        authenticated: Boolean,
        active: Boolean = false,
        readingMode: String? = null,
        localMeta: LocalProgressMeta? = null,
    ) {
        scope.launch(Dispatchers.IO) {
            flush(
                authenticated = authenticated,
                active = active,
                readingMode = readingMode,
                localMeta = localMeta,
            )
        }
    }

    data class LocalProgressMeta(
        val workTitle: String,
        val workType: String,
        val coverUrl: String?,
        val authorName: String?,
        val nodeTitle: String?,
        val nodeIndex: Int?,
        val nodeTotal: Int?,
    )
}
