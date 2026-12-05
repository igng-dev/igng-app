package net.igng.ink.feature.reader

import kotlinx.coroutines.CancellationException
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
 * Immutable reading position snapshot normalized to the server Client API v1 contract:
 * - Novel (`MANUSCRIPT`): `episodeNodeId == serverNodeId` (chapter ID), `blockId` is a valid unit
 *   block ID (or `null` for dividers/announcements), `offset` is intra-block fraction `[0.0, 1.0)`.
 * - Comic (`GALLERY`): `episodeNodeId` is the episode `FOLDER` ID (for Shelf/TOC display),
 *   `serverNodeId` is the `IMAGE` page ID (`pg_...`), `blockId` is ALWAYS `null`.
 */
data class ReaderTrackedPosition(
    val episodeNodeId: String,
    val serverNodeId: String,
    val blockId: String? = null,
    val offset: Double = 0.0,
    val canSendToServer: Boolean = true,
) {
    fun toServerDto(): InkReadingPositionDto = InkReadingPositionDto(
        nodeId = serverNodeId,
        blockId = blockId?.takeIf { it.isNotBlank() },
        offset = offset.coerceIn(0.0, 1.0),
    )
}

data class OpenSessionOutcome(
    val sessionId: String,
    val serverPosition: InkReadingPositionDto?,
    val qualification: InkReadingQualificationDto?,
)

data class RemotePositionSyncEvent(
    val position: InkReadingPositionDto,
    val eventSeq: Long,
    val navigationRevision: Long,
)

/**
 * Pure protocol helpers shared by [ReadingHeartbeatTracker] and unit tests.
 */
internal object ReadingHeartbeatProtocol {
    const val MAX_VISIBLE_UNITS = 20
    const val MAX_PENDING_VISIBLE_QUEUE = 80

    /**
     * Dequeues at most [maxCount] valid visible ranges (`0 <= start < end <= 1`), retaining any
     * overflow in [queue] so fast flipping never trips the server's `visible.length <= 20` limit.
     */
    fun dequeueBoundedVisibleRanges(
        queue: LinkedHashMap<String, Pair<Double, Double>>,
        maxCount: Int = MAX_VISIBLE_UNITS,
    ): List<InkVisibleRangeRequest> {
        if (queue.isEmpty()) return emptyList()
        val keys = queue.keys.toList()
        val selectedKeys = if (keys.size <= maxCount) keys else keys.takeLast(maxCount)
        val out = ArrayList<InkVisibleRangeRequest>(selectedKeys.size)
        for (key in selectedKeys) {
            val pair = queue.remove(key) ?: continue
            val start = pair.first.coerceIn(0.0, 0.99)
            val end = pair.second.coerceIn(start + 0.01, 1.0)
            out.add(InkVisibleRangeRequest(id = key, start = start, end = end))
        }
        // Bound remaining queue size so long offline sessions never grow unboundedly.
        while (queue.size > MAX_PENDING_VISIBLE_QUEUE) {
            val oldest = queue.keys.firstOrNull() ?: break
            queue.remove(oldest)
        }
        return out
    }

    /**
     * Normalizes a comic reading position to the server contract (`nodeId = page IMAGE ID`, `blockId = null`).
     */
    fun normalizeComicPosition(
        episodeNodeId: String,
        pageId: String?,
        episodeKind: String,
        offset: Double = 0.0,
    ): ReaderTrackedPosition {
        val cleanPage = pageId?.trim()?.takeIf { it.isNotEmpty() }
        val serverId = when {
            cleanPage != null -> cleanPage
            episodeKind != "FOLDER" -> episodeNodeId
            else -> episodeNodeId
        }
        val sendable = cleanPage != null || episodeKind != "FOLDER"
        return ReaderTrackedPosition(
            episodeNodeId = episodeNodeId,
            serverNodeId = serverId,
            blockId = null,
            offset = offset.coerceIn(0.0, 1.0),
            canSendToServer = sendable,
        )
    }

    /**
     * Normalizes a novel reading position: only attaches `blockId` when it is present in
     * `validUnitBlockIds` so dividers/whitespace/announcement blocks never trigger HTTP 400.
     */
    fun normalizeNovelPosition(
        chapterNodeId: String,
        blockId: String?,
        validUnitBlockIds: Set<String>,
        intraBlockOffset: Double = 0.0,
    ): ReaderTrackedPosition {
        val safeBlockId = blockId?.trim()?.takeIf { it.isNotEmpty() && it in validUnitBlockIds }
        val safeOffset = if (safeBlockId != null) intraBlockOffset.coerceIn(0.0, 0.999) else 0.0
        return ReaderTrackedPosition(
            episodeNodeId = chapterNodeId,
            serverNodeId = chapterNodeId,
            blockId = safeBlockId,
            offset = safeOffset,
            canSendToServer = chapterNodeId.isNotBlank(),
        )
    }

    /**
     * Returns true when a server position received after `409 ink.session_replaced` indicates
     * another device genuinely moved reading progress away from our last confirmed position.
     */
    fun isRemotePositionDivergent(
        serverPosition: InkReadingPositionDto?,
        lastConfirmedServerPos: InkReadingPositionDto?,
        attemptedPos: InkReadingPositionDto?,
    ): Boolean {
        val remoteNode = serverPosition?.nodeId?.takeIf { it.isNotBlank() } ?: return false
        val lastNode = lastConfirmedServerPos?.nodeId?.takeIf { it.isNotBlank() }
        val attemptedNode = attemptedPos?.nodeId?.takeIf { it.isNotBlank() }
        if (remoteNode != lastNode && remoteNode != attemptedNode) return true
        if (remoteNode == lastNode && serverPosition.blockId != lastConfirmedServerPos?.blockId &&
            serverPosition.blockId != attemptedPos?.blockId
        ) {
            return true
        }
        return false
    }
}

/**
 * Coordinates Ink reading session lifecycle (`POST/PATCH /works/{id}/reading`),
 * active-reading coverage tracking, scoped local offline/guest progress persistence,
 * cross-device reconciliation, and batched reader telemetry (`POST /works/{id}/telemetry`).
 *
 * All async flushes execute on [InkAppContainer.appScope] using immutable snapshots captured
 * synchronously on the caller thread, guaranteeing zero loss on navigation, `ON_PAUSE`, or `onDispose`.
 */
class ReadingHeartbeatTracker(
    private val container: InkAppContainer,
    private val workId: Int,
) {
    private val stateLock = Any()
    private val networkMutex = Mutex()
    private var latestHeartbeatTimestamp = 0L

    private var sessionId: String? = null
    private var sequence: Int = 0
    private var lastConfirmedServerPos: InkReadingPositionDto? = null
    private var pendingActiveSeconds: Double = 0.0
    private var currentPosition: ReaderTrackedPosition? = null
    private var navigationRevision = 0L
    private var lastFlushedPosition: ReaderTrackedPosition? = null
    private var syncEventSeq: Long = 0L

    private val visibleRanges = LinkedHashMap<String, Pair<Double, Double>>()
    private val pendingTelemetry = mutableListOf<InkTelemetryEventRequest>()

    private val _qualification = MutableStateFlow<InkReadingQualificationDto?>(null)
    val qualification: StateFlow<InkReadingQualificationDto?> = _qualification.asStateFlow()

    private val _remotePositionSync = MutableStateFlow<RemotePositionSyncEvent?>(null)
    val remotePositionSync: StateFlow<RemotePositionSyncEvent?> = _remotePositionSync.asStateFlow()

    fun clearRemoteSyncEvent(seq: Long) {
        if (_remotePositionSync.value?.eventSeq == seq) {
            _remotePositionSync.value = null
        }
    }

    fun markServerPositionConfirmed(position: InkReadingPositionDto?) {
        if (position?.nodeId.isNullOrBlank()) return
        synchronized(stateLock) {
            lastConfirmedServerPos = position
        }
    }

    suspend fun openSession(
        authenticated: Boolean,
        forceReopen: Boolean = false,
    ): OpenSessionOutcome? {
        if (!authenticated) return null
        return networkMutex.withLock {
            if (!forceReopen && sessionId != null) {
                return@withLock OpenSessionOutcome(
                    sessionId = sessionId!!,
                    serverPosition = synchronized(stateLock) { lastConfirmedServerPos },
                    qualification = _qualification.value,
                )
            }
            when (val res = container.workRepository.openReadingSession(workId)) {
                is ApiResult.Success -> {
                    val resolvedSid = res.data.resolvedSessionId.takeIf { it.isNotBlank() } ?: return@withLock null
                    sessionId = resolvedSid
                    sequence = res.data.sequence
                    res.data.reading?.let { _qualification.value = it }
                    res.data.position?.takeIf { !it.nodeId.isNullOrBlank() }?.let { pos ->
                        synchronized(stateLock) {
                            lastConfirmedServerPos = pos
                        }
                    }
                    OpenSessionOutcome(
                        sessionId = resolvedSid,
                        serverPosition = res.data.position,
                        qualification = res.data.reading,
                    )
                }
                is ApiResult.Failure -> null
            }
        }
    }

    fun recordVisibleUnit(unitId: String, start: Double = 0.0, end: Double = 1.0) {
        if (unitId.isBlank()) return
        val s = start.coerceIn(0.0, 0.99)
        val e = end.coerceIn(s + 0.01, 1.0)
        synchronized(stateLock) {
            val prev = visibleRanges.remove(unitId)
            if (prev == null) {
                visibleRanges[unitId] = s to e
            } else {
                visibleRanges[unitId] = minOf(prev.first, s) to maxOf(prev.second, e)
            }
            while (visibleRanges.size > ReadingHeartbeatProtocol.MAX_PENDING_VISIBLE_QUEUE) {
                val oldest = visibleRanges.keys.firstOrNull() ?: break
                visibleRanges.remove(oldest)
            }
        }
    }

    fun updatePosition(position: ReaderTrackedPosition, revision: Long) {
        if (position.episodeNodeId.isBlank()) return
        synchronized(stateLock) {
            currentPosition = position
            navigationRevision = revision
        }
    }

    fun clearViewportPosition() {
        synchronized(stateLock) {
            currentPosition = null
        }
    }

    fun hasPositionChangedSinceLastFlush(): Boolean = synchronized(stateLock) {
        val cur = currentPosition ?: return@synchronized false
        cur != lastFlushedPosition
    }

    fun enqueueTelemetry(type: String, targetId: String? = null, label: String? = null, seconds: Int? = null) {
        synchronized(stateLock) {
            if (pendingTelemetry.size < 40) {
                pendingTelemetry.add(
                    InkTelemetryEventRequest(
                        type = type,
                        targetId = targetId,
                        label = label,
                        seconds = seconds,
                    ),
                )
            }
        }
    }

    fun tickActive(seconds: Double) {
        if (seconds <= 0.0) return
        synchronized(stateLock) {
            pendingActiveSeconds = (pendingActiveSeconds + seconds).coerceAtMost(60.0)
        }
    }

    private data class FlushSnapshot(
        val position: ReaderTrackedPosition?,
        val elapsedSec: Double,
        val ranges: List<InkVisibleRangeRequest>,
        val telemetryBatch: List<InkTelemetryEventRequest>,
        val authenticated: Boolean,
        val userId: Long?,
        val active: Boolean,
        val readingMode: String?,
        val localMeta: LocalProgressMeta?,
        val capturedAtMs: Long,
        val navigationRevision: Long,
        val allowServerWrite: Boolean,
    )

    private fun captureSnapshot(
        authenticated: Boolean,
        userId: Long?,
        active: Boolean,
        readingMode: String?,
        localMeta: LocalProgressMeta?,
        allowServerWrite: Boolean,
    ): FlushSnapshot = synchronized(stateLock) {
        val elapsedSec = pendingActiveSeconds.coerceIn(0.0, 60.0)
        pendingActiveSeconds = 0.0
        val ranges = ReadingHeartbeatProtocol.dequeueBoundedVisibleRanges(visibleRanges)
        val telemetry = if (pendingTelemetry.isEmpty()) {
            emptyList()
        } else {
            val copy = pendingTelemetry.toList()
            pendingTelemetry.clear()
            copy
        }
        val pos = currentPosition
        if (pos != null && allowServerWrite) {
            lastFlushedPosition = pos
        }
        FlushSnapshot(
            position = pos,
            elapsedSec = elapsedSec,
            ranges = ranges,
            telemetryBatch = telemetry,
            authenticated = authenticated,
            userId = userId,
            active = active,
            readingMode = readingMode,
            localMeta = localMeta,
            capturedAtMs = container.settingsRepository.nextProgressTimestamp(),
            navigationRevision = navigationRevision,
            allowServerWrite = allowServerWrite,
        )
    }

    private fun requeueFailedHeartbeat(snapshot: FlushSnapshot) {
        synchronized(stateLock) {
            pendingActiveSeconds = (pendingActiveSeconds + snapshot.elapsedSec).coerceAtMost(60.0)
            for (r in snapshot.ranges) {
                val prev = visibleRanges[r.id]
                visibleRanges[r.id] = if (prev == null) {
                    r.start to r.end
                } else {
                    minOf(prev.first, r.start) to maxOf(prev.second, r.end)
                }
            }
            if (lastFlushedPosition == snapshot.position) {
                lastFlushedPosition = null
            }
        }
    }

    suspend fun flush(
        authenticated: Boolean,
        userId: Long?,
        active: Boolean = true,
        readingMode: String? = null,
        localMeta: LocalProgressMeta? = null,
        allowServerWrite: Boolean = true,
    ) {
        val snapshot = captureSnapshot(
            authenticated = authenticated,
            userId = userId,
            active = active,
            readingMode = readingMode,
            localMeta = localMeta,
            allowServerWrite = allowServerWrite,
        )
        executeFlush(snapshot)
    }

    /**
     * Captures the current reading state SYNCHRONOUSLY on the caller thread and dispatches
     * persistence + network heartbeat on [InkAppContainer.appScope] so exiting the reader or
     * pushing another screen (Essays / WorkDetail) never cancels the save.
     */
    fun flushAsync(
        authenticated: Boolean,
        userId: Long?,
        active: Boolean = false,
        readingMode: String? = null,
        localMeta: LocalProgressMeta? = null,
        allowServerWrite: Boolean = true,
    ) {
        val snapshot = captureSnapshot(
            authenticated = authenticated,
            userId = userId,
            active = active,
            readingMode = readingMode,
            localMeta = localMeta,
            allowServerWrite = allowServerWrite,
        )
        container.appScope.launch(Dispatchers.IO) {
            executeFlush(snapshot)
        }
    }

    private suspend fun executeFlush(snapshot: FlushSnapshot) {
        val pos = snapshot.position
        val meta = snapshot.localMeta
        val scopedUserId = if (snapshot.authenticated) snapshot.userId else null

        // 1. Persist scoped local reading progress immediately (marked pendingSync until cloud confirms)
        if (meta != null && pos != null && pos.episodeNodeId.isNotBlank()) {
            val shouldMarkDirty = snapshot.authenticated && snapshot.allowServerWrite && pos.canSendToServer
            try {
                container.settingsRepository.saveLocalReadProgress(
                    record = InkLocalReadRecord(
                        workId = workId,
                        title = meta.workTitle,
                        type = meta.workType,
                        coverUrl = meta.coverUrl,
                        authorName = meta.authorName,
                        nodeId = pos.serverNodeId,
                        episodeNodeId = pos.episodeNodeId,
                        nodeTitle = meta.nodeTitle,
                        nodeIndex = meta.nodeIndex,
                        nodeTotal = meta.nodeTotal,
                        blockId = pos.blockId,
                        offset = pos.offset,
                        pendingSync = shouldMarkDirty,
                    ),
                    secondsDelta = snapshot.elapsedSec.toInt(),
                    userId = scopedUserId,
                    nowMs = snapshot.capturedAtMs,
                    onPositionSaved = {
                        if (snapshot.authenticated && snapshot.allowServerWrite &&
                            container.activeAccount.value?.userId == scopedUserId
                        ) {
                            container.libraryRepository.optimisticUpdateReadingProgress(
                                workId = workId,
                                workTitle = meta.workTitle,
                                workType = meta.workType,
                                coverUrl = meta.coverUrl,
                                authorName = meta.authorName,
                                nodeId = pos.episodeNodeId,
                                nodeTitle = meta.nodeTitle,
                                nodeIndex = meta.nodeIndex,
                                nodeTotal = meta.nodeTotal,
                                secondsDelta = snapshot.elapsedSec.toInt(),
                                positionNodeId = pos.serverNodeId,
                                blockId = pos.blockId,
                                offset = pos.offset,
                            )
                        }
                    },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: java.io.IOException) {
                // A failed device write can still be recovered by a successful server heartbeat.
            }
        }

        // A retained flush may outlive the account which produced it.
        if (scopedUserId != container.activeAccount.value?.userId) return
        if (snapshot.telemetryBatch.isNotEmpty()) {
            container.appScope.launch(Dispatchers.IO) {
                if (scopedUserId != container.activeAccount.value?.userId) return@launch
                container.workRepository.sendTelemetry(
                    workId,
                    InkTelemetryBatchRequest(
                        events = snapshot.telemetryBatch,
                        readingMode = snapshot.readingMode,
                    ),
                )
            }
        }

        if (!snapshot.authenticated || !snapshot.allowServerWrite) return
        if (pos == null || !pos.canSendToServer || pos.serverNodeId.isBlank()) return
        if (snapshot.elapsedSec <= 0.1 && snapshot.ranges.isEmpty() && pos.serverNodeId.isBlank()) return

        // 3. Send heartbeat under networkMutex with safe 409 session-timeout vs cross-device handling
        networkMutex.withLock {
            if (scopedUserId != container.activeAccount.value?.userId) return
            if (snapshot.capturedAtMs <= latestHeartbeatTimestamp) {
                requeueFailedHeartbeat(snapshot)
                return
            }
            latestHeartbeatTimestamp = snapshot.capturedAtMs
            if (sessionId == null) {
                when (val openRes = container.workRepository.openReadingSession(workId)) {
                    is ApiResult.Success -> {
                        sessionId = openRes.data.resolvedSessionId.takeIf { it.isNotBlank() }
                        sequence = openRes.data.sequence
                        openRes.data.reading?.let { _qualification.value = it }
                    }
                    is ApiResult.Failure -> {
                        requeueFailedHeartbeat(snapshot)
                        return
                    }
                }
            }
            val sid = sessionId ?: run {
                requeueFailedHeartbeat(snapshot)
                return
            }

            val attemptedDto = pos.toServerDto()
            val sendResult = sendSingleHeartbeatLocked(sid, snapshot, attemptedDto)
            when (sendResult) {
                is ApiResult.Success -> {
                    sendResult.data.reading?.let { _qualification.value = it }
                    synchronized(stateLock) {
                        lastConfirmedServerPos = attemptedDto
                    }
                    if (scopedUserId != null) {
                        runCatching {
                            container.settingsRepository.markLocalReadRecordsSynced(
                                syncedWorkTimestamps = mapOf(workId to snapshot.capturedAtMs),
                                userId = scopedUserId,
                            )
                        }
                    }
                }
                is ApiResult.Failure -> {
                    val err = sendResult.error
                    if (err.errorCode == "ink.session_replaced" || err.httpStatus == 409) {
                        sessionId = null
                        val lastConfirmedBefore = synchronized(stateLock) { lastConfirmedServerPos }
                        when (val reopen = container.workRepository.openReadingSession(workId)) {
                            is ApiResult.Success -> {
                                val newSid = reopen.data.resolvedSessionId.takeIf { it.isNotBlank() }
                                sessionId = newSid
                                sequence = reopen.data.sequence
                                reopen.data.reading?.let { _qualification.value = it }
                                val remotePos = reopen.data.position
                                val diverged = ReadingHeartbeatProtocol.isRemotePositionDivergent(
                                    serverPosition = remotePos,
                                    lastConfirmedServerPos = lastConfirmedBefore,
                                    attemptedPos = attemptedDto,
                                )
                                if (diverged && remotePos != null) {
                                    // Another device moved progress elsewhere: adopt cloud state & clear local dirty flag so merge won't clobber it
                                    synchronized(stateLock) {
                                        lastConfirmedServerPos = remotePos
                                    }
                                    if (scopedUserId != null) {
                                        runCatching {
                                            container.settingsRepository.markLocalReadRecordsSynced(
                                                syncedWorkTimestamps = mapOf(workId to snapshot.capturedAtMs),
                                                userId = scopedUserId,
                                            )
                                        }
                                    }
                                    val nextSeq = synchronized(stateLock) { ++syncEventSeq }
                                    _remotePositionSync.value = RemotePositionSyncEvent(
                                        position = remotePos,
                                        eventSeq = nextSeq,
                                        navigationRevision = snapshot.navigationRevision,
                                    )
                                } else if (newSid != null) {
                                    // Local 120s idle timeout or same-position reclaim: retry heartbeat seamlessly!
                                    val retry = sendSingleHeartbeatLocked(newSid, snapshot, attemptedDto)
                                    if (retry is ApiResult.Success) {
                                        retry.data.reading?.let { _qualification.value = it }
                                        synchronized(stateLock) {
                                            lastConfirmedServerPos = attemptedDto
                                        }
                                        if (scopedUserId != null) {
                                            runCatching {
                                                container.settingsRepository.markLocalReadRecordsSynced(
                                                    syncedWorkTimestamps = mapOf(workId to snapshot.capturedAtMs),
                                                    userId = scopedUserId,
                                                )
                                            }
                                        }
                                    } else {
                                        requeueFailedHeartbeat(snapshot)
                                    }
                                }
                            }
                            is ApiResult.Failure -> {
                                requeueFailedHeartbeat(snapshot)
                            }
                        }
                    } else if (err.httpStatus == 0 || err.httpStatus >= 500 || err.httpStatus == 429) {
                        // Transient network/server failure: preserve time & coverage for next sync
                        requeueFailedHeartbeat(snapshot)
                    }
                }
            }
        }
    }

    private suspend fun sendSingleHeartbeatLocked(
        sid: String,
        snapshot: FlushSnapshot,
        positionDto: InkReadingPositionDto,
    ): ApiResult<net.igng.ink.core.model.InkReadingHeartbeatResponseDto> {
        sequence += 1
        val req = InkReadingHeartbeatRequest(
            sessionId = sid,
            sequence = sequence,
            active = snapshot.active && snapshot.ranges.isNotEmpty(),
            activeSeconds = snapshot.elapsedSec,
            visible = snapshot.ranges,
            position = positionDto,
        )
        return container.workRepository.sendHeartbeat(workId, req)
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
