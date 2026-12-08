package net.igng.ink.feature.reader

import java.util.UUID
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
import net.igng.ink.core.model.InkCanonicalLocatorDto
import net.igng.ink.core.model.InkChapterDeltaRequest
import net.igng.ink.core.model.InkLocalChapterDelta
import net.igng.ink.core.model.InkLocalReadRecord
import net.igng.ink.core.model.InkReadingConflictDto
import net.igng.ink.core.model.InkReadingHeartbeatRequest
import net.igng.ink.core.model.InkReadingPositionDto
import net.igng.ink.core.model.InkReadingQualificationDto
import net.igng.ink.core.model.InkReadingResolveRequest
import net.igng.ink.core.model.InkReadingResolveResponseDto
import net.igng.ink.core.model.InkReadingSseEventDto
import net.igng.ink.core.model.InkReadingStateDto
import net.igng.ink.core.model.InkReadingSyncMetricsRequest
import net.igng.ink.core.model.InkReadingSyncRequest
import net.igng.ink.core.model.InkReadingSyncResponseDto
import net.igng.ink.core.model.InkTelemetryBatchRequest
import net.igng.ink.core.model.InkTelemetryEventRequest
import net.igng.ink.core.model.InkTextQuoteDto
import net.igng.ink.core.model.InkVisibleRangeRequest
import net.igng.ink.core.model.InkWorkDetailDto

/**
 * Immutable reading position snapshot normalized to the server Client API v1 / v2 contract:
 * - Novel (`MANUSCRIPT`): `episodeNodeId == serverNodeId` (chapter ID), `blockId` is a valid unit
 *   block ID (or `null` for dividers/announcements), `offset` is intra-block fraction `[0.0, 1.0)`,
 *   `charOffset` & `textQuote` provide L1/L2 self-healing accuracy across font/device/edit changes.
 * - Comic (`GALLERY`): `episodeNodeId` is the episode `FOLDER` ID (for Shelf/TOC display),
 *   `serverNodeId` is the `IMAGE` page ID (`pg_...`), `blockId` is ALWAYS `null`, `offset` is
 *   intra-page fraction `[0.0, 1.0)` (for webtoon strips).
 */
data class ReaderTrackedPosition(
    val episodeNodeId: String,
    val serverNodeId: String,
    val blockId: String? = null,
    val offset: Double = 0.0,
    val canSendToServer: Boolean = true,
    val charOffset: Int = 0,
    val pageIndex: Int? = null,
    val textQuote: InkTextQuoteDto? = null,
    val chapterProgress: Double = 0.0,
    val bookProgress: Double = 0.0,
) {
    fun toServerDto(): InkReadingPositionDto = InkReadingPositionDto(
        nodeId = serverNodeId,
        blockId = blockId?.takeIf { it.isNotBlank() },
        offset = offset.coerceIn(0.0, 1.0),
    )

    fun toCanonicalLocator(isGallery: Boolean): InkCanonicalLocatorDto = if (isGallery) {
        InkCanonicalLocatorDto(
            schema = 2,
            kind = "comic",
            nodeId = serverNodeId,
            episodeId = episodeNodeId,
            pageId = serverNodeId.takeIf { it != episodeNodeId } ?: serverNodeId,
            pageIndex = pageIndex,
            pageFraction = offset.coerceIn(0.0, 1.0),
            chapterProgress = chapterProgress.coerceIn(0.0, 1.0),
            bookProgress = bookProgress.coerceIn(0.0, 1.0),
        )
    } else {
        InkCanonicalLocatorDto(
            schema = 2,
            kind = "novel",
            nodeId = serverNodeId,
            blockId = blockId?.takeIf { it.isNotBlank() },
            charOffset = charOffset.coerceAtLeast(0),
            blockFraction = offset.coerceIn(0.0, 1.0),
            textQuote = textQuote,
            chapterProgress = chapterProgress.coerceIn(0.0, 1.0),
            bookProgress = bookProgress.coerceIn(0.0, 1.0),
        )
    }
}

data class OpenSessionOutcome(
    val sessionId: String,
    val serverPosition: InkReadingPositionDto?,
    val qualification: InkReadingQualificationDto?,
    val cursorSeq: Long = 0L,
    val readingEpoch: Int = 1,
    val activeLocator: InkCanonicalLocatorDto? = null,
    val furthestLocator: InkCanonicalLocatorDto? = null,
    val serverTimeMs: Long = 0L,
)

data class RemotePositionSyncEvent(
    val position: InkReadingPositionDto,
    val eventSeq: Long,
    val navigationRevision: Long,
)

/**
 * Non-modal floating sync pill events surfaced to [InkReaderScreen] instead of abrupt forced jumps.
 */
sealed interface ReaderSyncUiEvent {
    val eventSeq: Long

    data class FastForwardWithUndo(
        override val eventSeq: Long,
        val targetLocator: InkCanonicalLocatorDto,
        val undoLocator: InkCanonicalLocatorDto?,
        val remoteDeviceName: String?,
        val message: String,
        val shouldNavigate: Boolean = true,
    ) : ReaderSyncUiEvent

    data class ConflictChoice(
        override val eventSeq: Long,
        val conflict: InkReadingConflictDto,
        val localLocator: InkCanonicalLocatorDto?,
        val remoteLocator: InkCanonicalLocatorDto?,
        val remoteDeviceName: String?,
        val ackCursorSeq: Long,
        val message: String,
    ) : ReaderSyncUiEvent

    data class MainlineHint(
        override val eventSeq: Long,
        val furthestLocator: InkCanonicalLocatorDto,
        val message: String,
    ) : ReaderSyncUiEvent
}

/**
 * Pure protocol helpers shared by [ReadingHeartbeatTracker] and unit tests.
 */
internal object ReadingHeartbeatProtocol {
    const val MAX_VISIBLE_UNITS = 20
    const val MAX_PENDING_VISIBLE_QUEUE = 80
    const val DEFAULT_IDLE_LIMIT_MS = 120_000L

    /**
     * Returns true when the user has interacted within [idleLimitMs], guarding against
     * inflated reading time when the screen is left awake while away.
     */
    fun isUserActiveWithinWindow(
        lastInteractionAtMs: Long,
        nowMs: Long,
        idleLimitMs: Long = DEFAULT_IDLE_LIMIT_MS,
    ): Boolean {
        if (lastInteractionAtMs <= 0L) return true
        val elapsed = nowMs - lastInteractionAtMs
        return elapsed in 0L..idleLimitMs
    }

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
        pageIndex: Int? = null,
        chapterProgress: Double = 0.0,
        bookProgress: Double = 0.0,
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
            pageIndex = pageIndex,
            chapterProgress = chapterProgress.coerceIn(0.0, 1.0),
            bookProgress = bookProgress.coerceIn(0.0, 1.0),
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
        charOffset: Int = 0,
        textQuote: InkTextQuoteDto? = null,
        chapterProgress: Double = 0.0,
        bookProgress: Double = 0.0,
    ): ReaderTrackedPosition {
        val safeBlockId = blockId?.trim()?.takeIf { it.isNotEmpty() && it in validUnitBlockIds }
        val safeOffset = if (safeBlockId != null) intraBlockOffset.coerceIn(0.0, 0.999) else 0.0
        return ReaderTrackedPosition(
            episodeNodeId = chapterNodeId,
            serverNodeId = chapterNodeId,
            blockId = safeBlockId,
            offset = safeOffset,
            canSendToServer = chapterNodeId.isNotBlank(),
            charOffset = if (safeBlockId != null) charOffset.coerceAtLeast(0) else 0,
            textQuote = if (safeBlockId != null) textQuote else null,
            chapterProgress = chapterProgress.coerceIn(0.0, 1.0),
            bookProgress = bookProgress.coerceIn(0.0, 1.0),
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
 * Coordinates Ink reading progress v2 lifecycle:
 * - Channel A: Cursor sync & conflict arbitration (`POST /works/{id}/reading/sync`, `/resolve`, `/state`)
 * - Channel B: Online qualification lease (`POST/PATCH /works/{id}/reading` with `lease_only = true`)
 * - Offline outbox persistence + WorkManager retry (`InkProgressSyncWorker`)
 * - 120s user-inactivity guard, chapter delta tracking, real-time SSE handling, and telemetry batching.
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

    // Progress v2 state
    private var cursorSeq: Long = 0L
    private var knownServerCursorSeq: Long = 0L
    private var readingEpoch: Int = 1
    private var editionVersion: Int = 0
    private var baseLocator: InkCanonicalLocatorDto? = null
    private var furthestLocator: InkCanonicalLocatorDto? = null
    private var mutationSeq: Long = 0L
    private var localChanged: Boolean = false
    private var localIntent: String = "LINEAR_READ"
    private var localActiveMsAccum: Long = 0L
    private var localPageTurnsAccum: Int = 0
    private var pendingOpId: String? = null
    private var leasePausedByOtherDevice: Boolean = false
    private var v2SyncEndpointAvailable: Boolean = true
    private var lastInteractionAtMs: Long = System.currentTimeMillis()

    private val chapterDeltas = LinkedHashMap<String, InkLocalChapterDelta>()
    private val visibleRanges = LinkedHashMap<String, Pair<Double, Double>>()
    private val pendingTelemetry = mutableListOf<InkTelemetryEventRequest>()

    private val _qualification = MutableStateFlow<InkReadingQualificationDto?>(null)
    val qualification: StateFlow<InkReadingQualificationDto?> = _qualification.asStateFlow()

    private val _remotePositionSync = MutableStateFlow<RemotePositionSyncEvent?>(null)
    val remotePositionSync: StateFlow<RemotePositionSyncEvent?> = _remotePositionSync.asStateFlow()

    private val _syncUiEvent = MutableStateFlow<ReaderSyncUiEvent?>(null)
    val syncUiEvent: StateFlow<ReaderSyncUiEvent?> = _syncUiEvent.asStateFlow()

    private val _syncStatusLabel = MutableStateFlow("已同步")
    val syncStatusLabel: StateFlow<String> = _syncStatusLabel.asStateFlow()

    private val _readingEpochState = MutableStateFlow(1)
    val readingEpochState: StateFlow<Int> = _readingEpochState.asStateFlow()

    fun clearRemoteSyncEvent(seq: Long) {
        if (_remotePositionSync.value?.eventSeq == seq) {
            _remotePositionSync.value = null
        }
    }

    fun clearSyncUiEvent(seq: Long) {
        if (_syncUiEvent.value?.eventSeq == seq) {
            _syncUiEvent.value = null
        }
    }

    fun recordUserInteraction(nowMs: Long = System.currentTimeMillis()) {
        synchronized(stateLock) {
            lastInteractionAtMs = nowMs
            leasePausedByOtherDevice = false
        }
    }

    fun isUserRecentlyActive(
        nowMs: Long = System.currentTimeMillis(),
        idleLimitMs: Long = ReadingHeartbeatProtocol.DEFAULT_IDLE_LIMIT_MS,
    ): Boolean = synchronized(stateLock) {
        ReadingHeartbeatProtocol.isUserActiveWithinWindow(lastInteractionAtMs, nowMs, idleLimitMs)
    }

    fun currentKnownServerCursorSeq(): Long = synchronized(stateLock) {
        maxOf(cursorSeq, knownServerCursorSeq)
    }

    fun currentReadingEpoch(): Int = synchronized(stateLock) { readingEpoch }

    fun markNavigationIntent(intent: String) {
        val clean = when (intent) {
            "EXPLICIT_JUMP", "REREAD_RESET", "EXPLICIT_KEEP_LOCAL" -> intent
            else -> "LINEAR_READ"
        }
        synchronized(stateLock) {
            localIntent = clean
            lastInteractionAtMs = System.currentTimeMillis()
            leasePausedByOtherDevice = false
        }
    }

    fun seedFromWorkAndLocal(work: InkWorkDetailDto?, localRecord: InkLocalReadRecord?) {
        var restoredConflict: ReaderSyncUiEvent.ConflictChoice? = null
        synchronized(stateLock) {
            if (work != null && work.editionVersion > 0) {
                editionVersion = work.editionVersion
            }
            if (work != null) {
                if (work.cursorSeq > cursorSeq) cursorSeq = work.cursorSeq
                if (work.cursorSeq > knownServerCursorSeq) knownServerCursorSeq = work.cursorSeq
                if (work.readingEpoch > readingEpoch) {
                    readingEpoch = work.readingEpoch
                    _readingEpochState.value = readingEpoch
                }
                if (baseLocator == null && work.activeLocator != null) {
                    baseLocator = work.activeLocator
                }
                if (furthestLocator == null && work.furthestLocator != null) {
                    furthestLocator = work.furthestLocator
                }
                work.position?.takeIf { !it.nodeId.isNullOrBlank() }?.let { pos ->
                    if (lastConfirmedServerPos == null) lastConfirmedServerPos = pos
                }
                work.reading?.let { q ->
                    if (_qualification.value == null) _qualification.value = q
                }
            }
            if (localRecord != null) {
                if (localRecord.editionVersion > 0 && editionVersion == 0) {
                    editionVersion = localRecord.editionVersion
                }
                if (localRecord.baseCursorSeq > cursorSeq) cursorSeq = localRecord.baseCursorSeq
                if (localRecord.knownServerCursorSeq > knownServerCursorSeq) {
                    knownServerCursorSeq = localRecord.knownServerCursorSeq
                }
                if (localRecord.readingEpoch > readingEpoch) {
                    readingEpoch = localRecord.readingEpoch
                    _readingEpochState.value = readingEpoch
                }
                if (localRecord.mutationSeq > mutationSeq) mutationSeq = localRecord.mutationSeq
                if (localRecord.baseLocator != null) baseLocator = localRecord.baseLocator
                if (localRecord.furthestLocator != null) furthestLocator = localRecord.furthestLocator
                if (localRecord.pendingSync) {
                    localChanged = localChanged || localRecord.localChanged
                    localActiveMsAccum += localRecord.localActiveMs
                    localPageTurnsAccum += localRecord.localPageTurns
                    if (pendingOpId == null && !localRecord.pendingOpId.isNullOrBlank()) {
                        pendingOpId = localRecord.pendingOpId
                    }
                    localRecord.chapterDeltas.forEach { d ->
                        val prev = chapterDeltas[d.nodeId]
                        chapterDeltas[d.nodeId] = if (prev == null) {
                            d
                        } else {
                            InkLocalChapterDelta(
                                nodeId = d.nodeId,
                                maxCoverage = maxOf(prev.maxCoverage, d.maxCoverage),
                                activeSeconds = prev.activeSeconds + d.activeSeconds,
                                completed = prev.completed || d.completed,
                            )
                        }
                    }
                    _syncStatusLabel.value = "离线暂存"
                }
                val pendingConflict = localRecord.pendingConflict
                if (localRecord.conflictPending && pendingConflict != null) {
                    val seq = ++syncEventSeq
                    val devName = pendingConflict.remoteDeviceName.ifBlank { "另一设备" }
                    restoredConflict = ReaderSyncUiEvent.ConflictChoice(
                        eventSeq = seq,
                        conflict = pendingConflict,
                        localLocator = pendingConflict.local ?: localRecord.toCanonicalLocator(),
                        remoteLocator = pendingConflict.remote,
                        remoteDeviceName = devName,
                        ackCursorSeq = maxOf(pendingConflict.remoteCursorSeq, knownServerCursorSeq),
                        message = "与「$devName」进度存在分歧，请选择保留位置",
                    )
                    _syncStatusLabel.value = "进度待确认"
                }
            }
        }
        if (restoredConflict != null) {
            _syncUiEvent.value = restoredConflict
        }
    }

    fun markServerPositionConfirmed(position: InkReadingPositionDto?) {
        if (position?.nodeId.isNullOrBlank()) return
        synchronized(stateLock) {
            lastConfirmedServerPos = position
        }
    }

    suspend fun fetchAuthoritativeReadingState(authenticated: Boolean): InkReadingStateDto? {
        if (!authenticated) return null
        val minSeq = currentKnownServerCursorSeq()
        return when (val res = container.workRepository.getReadingState(
            workId = workId,
            minSeq = minSeq,
            deviceId = container.deviceId,
        )) {
            is ApiResult.Success -> {
                val state = res.data
                container.clockCalibrator.recordServerTime(state.serverTimeMs)
                synchronized(stateLock) {
                    if (state.editionVersion > 0) editionVersion = state.editionVersion
                    if (state.cursorSeq > knownServerCursorSeq) knownServerCursorSeq = state.cursorSeq
                    if (!localChanged && state.cursorSeq > cursorSeq) cursorSeq = state.cursorSeq
                    if (state.readingEpoch > 0) {
                        readingEpoch = state.readingEpoch
                        _readingEpochState.value = readingEpoch
                    }
                    if (!localChanged && state.activeLocator != null) {
                        baseLocator = state.activeLocator
                    }
                    if (state.furthestLocator != null) {
                        furthestLocator = state.furthestLocator
                    }
                    state.position?.takeIf { !it.nodeId.isNullOrBlank() }?.let {
                        lastConfirmedServerPos = it
                    }
                }
                state.reading?.let { _qualification.value = it }
                state
            }
            is ApiResult.Failure -> null
        }
    }

    suspend fun openSession(
        authenticated: Boolean,
        forceReopen: Boolean = false,
    ): OpenSessionOutcome? {
        if (!authenticated) return null
        return networkMutex.withLock {
            if (!forceReopen && sessionId != null) {
                return@withLock synchronized(stateLock) {
                    OpenSessionOutcome(
                        sessionId = sessionId!!,
                        serverPosition = lastConfirmedServerPos,
                        qualification = _qualification.value,
                        cursorSeq = cursorSeq,
                        readingEpoch = readingEpoch,
                        activeLocator = baseLocator,
                        furthestLocator = furthestLocator,
                    )
                }
            }
            when (val res = container.workRepository.openReadingSession(workId)) {
                is ApiResult.Success -> {
                    val data = res.data
                    container.clockCalibrator.recordServerTime(data.serverTimeMs)
                    val resolvedSid = data.resolvedSessionId.takeIf { it.isNotBlank() } ?: return@withLock null
                    sessionId = resolvedSid
                    sequence = data.sequence
                    data.reading?.let { _qualification.value = it }
                    synchronized(stateLock) {
                        leasePausedByOtherDevice = false
                        data.editionVersion?.takeIf { it > 0 }?.let { editionVersion = it }
                        if (data.cursorSeq > knownServerCursorSeq) knownServerCursorSeq = data.cursorSeq
                        if (!localChanged && data.cursorSeq > cursorSeq) cursorSeq = data.cursorSeq
                        if (data.readingEpoch > 0) {
                            readingEpoch = data.readingEpoch
                            _readingEpochState.value = readingEpoch
                        }
                        if (!localChanged && data.activeLocator != null) {
                            baseLocator = data.activeLocator
                        }
                        if (data.furthestLocator != null) {
                            furthestLocator = data.furthestLocator
                        }
                        data.position?.takeIf { !it.nodeId.isNullOrBlank() }?.let { pos ->
                            lastConfirmedServerPos = pos
                        }
                    }
                    OpenSessionOutcome(
                        sessionId = resolvedSid,
                        serverPosition = data.position,
                        qualification = data.reading,
                        cursorSeq = data.cursorSeq,
                        readingEpoch = data.readingEpoch,
                        activeLocator = data.activeLocator,
                        furthestLocator = data.furthestLocator,
                        serverTimeMs = data.serverTimeMs ?: 0L,
                    )
                }
                is ApiResult.Failure -> null
            }
        }
    }

    fun handleSseEvent(event: InkReadingSseEventDto, isGallery: Boolean) {
        if (event.workId != 0 && event.workId != workId) return
        if (!event.deviceId.isNullOrBlank() && event.deviceId == container.deviceId) return
        if (event.serverTimeMs > 0L) {
            container.clockCalibrator.recordServerTime(event.serverTimeMs)
        }
        val remoteLoc = event.activeLocator ?: return
        val uiEvent: ReaderSyncUiEvent? = synchronized(stateLock) {
            if (event.cursorSeq <= knownServerCursorSeq && event.readingEpoch <= readingEpoch) {
                return@synchronized null
            }
            knownServerCursorSeq = maxOf(knownServerCursorSeq, event.cursorSeq)
            if (event.furthestLocator != null) {
                furthestLocator = event.furthestLocator
            }
            val localLoc = currentPosition?.toCanonicalLocator(isGallery)
            val remoteName = event.deviceName.ifBlank { "另一设备" }
            val idleLocally = !ReadingHeartbeatProtocol.isUserActiveWithinWindow(
                lastInteractionAtMs = lastInteractionAtMs,
                nowMs = System.currentTimeMillis(),
                idleLimitMs = 15_000L,
            )
            val seq = ++syncEventSeq
            if (event.readingEpoch > readingEpoch) {
                readingEpoch = event.readingEpoch
                _readingEpochState.value = readingEpoch
                cursorSeq = maxOf(cursorSeq, event.cursorSeq)
                baseLocator = remoteLoc
                ReaderSyncUiEvent.FastForwardWithUndo(
                    eventSeq = seq,
                    targetLocator = remoteLoc,
                    undoLocator = localLoc,
                    remoteDeviceName = remoteName,
                    message = "「$remoteName」已开启第 $readingEpoch 周目重读",
                    shouldNavigate = true,
                )
            } else if (idleLocally && !localChanged) {
                cursorSeq = maxOf(cursorSeq, event.cursorSeq)
                baseLocator = remoteLoc
                ReaderSyncUiEvent.FastForwardWithUndo(
                    eventSeq = seq,
                    targetLocator = remoteLoc,
                    undoLocator = localLoc,
                    remoteDeviceName = remoteName,
                    message = "已同步「$remoteName」最新进度",
                    shouldNavigate = true,
                )
            } else {
                // User is actively reading on this phone right now -> never yank page out from under them!
                val conflict = InkReadingConflictDto(
                    reason = "LIVE_REMOTE_UPDATE",
                    local = localLoc,
                    remote = remoteLoc,
                    remoteDeviceId = event.deviceId,
                    remoteDeviceName = remoteName,
                    remoteCursorSeq = event.cursorSeq,
                    remoteEpoch = event.readingEpoch,
                )
                ReaderSyncUiEvent.ConflictChoice(
                    eventSeq = seq,
                    conflict = conflict,
                    localLocator = localLoc,
                    remoteLocator = remoteLoc,
                    remoteDeviceName = remoteName,
                    ackCursorSeq = event.cursorSeq,
                    message = "「$remoteName」有更新进度",
                )
            }
        }
        if (uiEvent != null) {
            _syncUiEvent.value = uiEvent
        }
    }

    suspend fun resolveConflictAction(
        action: String,
        authenticated: Boolean,
        userId: Long?,
        targetLocator: InkCanonicalLocatorDto?,
        ackCursorSeq: Long? = null,
        localMeta: LocalProgressMeta? = null,
        isGallery: Boolean = false,
    ): InkReadingResolveResponseDto? {
        if (!authenticated) return null
        return networkMutex.withLock {
            val req = InkReadingResolveRequest(
                action = action,
                deviceId = container.deviceId,
                deviceName = container.deviceDisplayName,
                platform = "android",
                ackCursorSeq = ackCursorSeq ?: currentKnownServerCursorSeq(),
                locator = targetLocator,
            )
            when (val res = container.workRepository.resolveReadingConflict(workId, req)) {
                is ApiResult.Success -> {
                    val data = res.data
                    container.clockCalibrator.recordServerTime(data.serverTimeMs)
                    synchronized(stateLock) {
                        cursorSeq = maxOf(cursorSeq, data.cursorSeq)
                        knownServerCursorSeq = maxOf(knownServerCursorSeq, data.cursorSeq)
                        if (data.readingEpoch > 0) {
                            readingEpoch = data.readingEpoch
                            _readingEpochState.value = readingEpoch
                        }
                        if (data.activeLocator != null) {
                            baseLocator = data.activeLocator
                        }
                        furthestLocator = data.furthestLocator
                        data.position?.takeIf { !it.nodeId.isNullOrBlank() }?.let {
                            lastConfirmedServerPos = it
                        }
                        localChanged = false
                        localIntent = "LINEAR_READ"
                        pendingOpId = null
                    }
                    _syncUiEvent.value = null
                    _syncStatusLabel.value = "已同步"
                    if (userId != null) {
                        runCatching {
                            container.settingsRepository.updateLocalSyncBaseline(
                                workId = workId,
                                userId = userId,
                                cursorSeq = data.cursorSeq,
                                readingEpoch = data.readingEpoch,
                                activeLocator = data.activeLocator,
                                furthestLocator = data.furthestLocator,
                                clearConflict = true,
                            )
                        }
                    }
                    val activeLoc = data.activeLocator
                    if (localMeta != null && activeLoc != null) {
                        container.libraryRepository.optimisticUpdateReadingProgress(
                            workId = workId,
                            workTitle = localMeta.workTitle,
                            workType = localMeta.workType,
                            coverUrl = localMeta.coverUrl,
                            authorName = localMeta.authorName,
                            nodeId = activeLoc.effectiveEpisodeId,
                            nodeTitle = localMeta.nodeTitle,
                            nodeIndex = localMeta.nodeIndex,
                            nodeTotal = localMeta.nodeTotal,
                            secondsDelta = 0,
                            positionNodeId = if (isGallery) (activeLoc.pageId ?: activeLoc.nodeId) else activeLoc.nodeId,
                            blockId = if (isGallery) null else activeLoc.blockId,
                            offset = activeLoc.effectiveOffset,
                            cursorSeq = data.cursorSeq,
                            readingEpoch = data.readingEpoch,
                            activeLocator = activeLoc,
                            furthestLocator = data.furthestLocator,
                        )
                    }
                    data
                }
                is ApiResult.Failure -> null
            }
        }
    }

    suspend fun resetReadingEpoch(
        authenticated: Boolean,
        userId: Long?,
        firstNodeId: String,
        localMeta: LocalProgressMeta?,
        isGallery: Boolean,
    ): InkReadingResolveResponseDto? {
        val startLocator = if (isGallery) {
            InkCanonicalLocatorDto(
                schema = 2,
                kind = "comic",
                nodeId = firstNodeId,
                episodeId = firstNodeId,
                pageIndex = 0,
                pageFraction = 0.0,
                chapterProgress = 0.0,
                bookProgress = 0.0,
            )
        } else {
            InkCanonicalLocatorDto(
                schema = 2,
                kind = "novel",
                nodeId = firstNodeId,
                charOffset = 0,
                blockFraction = 0.0,
                chapterProgress = 0.0,
                bookProgress = 0.0,
            )
        }
        return resolveConflictAction(
            action = "RESET_EPOCH",
            authenticated = authenticated,
            userId = userId,
            targetLocator = startLocator,
            localMeta = localMeta,
            isGallery = isGallery,
        )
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

    fun updatePosition(position: ReaderTrackedPosition, revision: Long, isUserTurn: Boolean = true) {
        if (position.episodeNodeId.isBlank()) return
        synchronized(stateLock) {
            val prev = currentPosition
            val moved = prev != null && (
                prev.episodeNodeId != position.episodeNodeId ||
                    prev.serverNodeId != position.serverNodeId ||
                    prev.blockId != position.blockId ||
                    prev.charOffset != position.charOffset ||
                    kotlin.math.abs(prev.offset - position.offset) >= 0.02
                )
            currentPosition = position
            navigationRevision = revision
            if (isUserTurn && (moved || prev == null)) {
                lastInteractionAtMs = System.currentTimeMillis()
                leasePausedByOtherDevice = false
            }
            if (moved) {
                localChanged = true
                mutationSeq += 1L
                localPageTurnsAccum += 1
                pendingOpId = UUID.randomUUID().toString()
            }
            // Accumulate chapter progress for offline coverage/completed sync
            val covPct = (position.chapterProgress * 100.0).toInt().coerceIn(0, 100)
            val prevDelta = chapterDeltas[position.episodeNodeId]
            val mergedCov = maxOf(prevDelta?.maxCoverage ?: 0, covPct)
            chapterDeltas[position.episodeNodeId] = InkLocalChapterDelta(
                nodeId = position.episodeNodeId,
                maxCoverage = mergedCov,
                activeSeconds = prevDelta?.activeSeconds ?: 0,
                completed = (prevDelta?.completed == true) || mergedCov >= 85,
            )
            while (chapterDeltas.size > 40) {
                val oldest = chapterDeltas.keys.firstOrNull() ?: break
                chapterDeltas.remove(oldest)
            }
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
            localActiveMsAccum += (seconds * 1000.0).toLong()
            val curEp = currentPosition?.episodeNodeId
            if (!curEp.isNullOrBlank()) {
                val prev = chapterDeltas[curEp]
                chapterDeltas[curEp] = InkLocalChapterDelta(
                    nodeId = curEp,
                    maxCoverage = prev?.maxCoverage ?: 0,
                    activeSeconds = (prev?.activeSeconds ?: 0) + seconds.toInt().coerceAtLeast(1),
                    completed = prev?.completed == true,
                )
            }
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
        val isGallery: Boolean,
        val positionChanged: Boolean,
        val editionVersion: Int,
        val readingEpoch: Int,
        val baseCursorSeq: Long,
        val knownServerCursorSeq: Long,
        val mutationSeq: Long,
        val baseLocator: InkCanonicalLocatorDto?,
        val furthestLocator: InkCanonicalLocatorDto?,
        val localChanged: Boolean,
        val localIntent: String,
        val localActiveMs: Long,
        val localPageTurns: Int,
        val chapterDeltas: List<InkLocalChapterDelta>,
        val opId: String,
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
        val changed = pos != null && pos != lastFlushedPosition
        if (pos != null && allowServerWrite) {
            lastFlushedPosition = pos
        }
        val isGallery = localMeta?.workType == "GALLERY"
        val activeMsSnap = localActiveMsAccum
        val turnsSnap = localPageTurnsAccum
        val deltasSnap = chapterDeltas.values.toList()
        val op = pendingOpId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().also { pendingOpId = it }
        val mut = if (mutationSeq <= 0L && pos != null) 1L.also { mutationSeq = 1L } else mutationSeq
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
            isGallery = isGallery,
            positionChanged = changed,
            editionVersion = editionVersion,
            readingEpoch = readingEpoch,
            baseCursorSeq = cursorSeq,
            knownServerCursorSeq = knownServerCursorSeq,
            mutationSeq = mut,
            baseLocator = baseLocator,
            furthestLocator = furthestLocator,
            localChanged = localChanged || changed,
            localIntent = localIntent,
            localActiveMs = activeMsSnap,
            localPageTurns = turnsSnap,
            chapterDeltas = deltasSnap,
            opId = op,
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
     * persistence + network sync on [InkAppContainer.appScope] so exiting the reader or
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
        val canonicalLoc = pos?.toCanonicalLocator(snapshot.isGallery)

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
                        editionVersion = snapshot.editionVersion,
                        readingEpoch = snapshot.readingEpoch,
                        baseCursorSeq = snapshot.baseCursorSeq,
                        knownServerCursorSeq = snapshot.knownServerCursorSeq,
                        mutationSeq = snapshot.mutationSeq,
                        charOffset = pos.charOffset,
                        pageIndex = pos.pageIndex,
                        textQuotePrefix = pos.textQuote?.prefix,
                        textQuoteExact = pos.textQuote?.exact,
                        chapterProgress = pos.chapterProgress,
                        bookProgress = pos.bookProgress,
                        baseLocator = snapshot.baseLocator,
                        furthestLocator = snapshot.furthestLocator,
                        localChanged = snapshot.localChanged,
                        localIntent = snapshot.localIntent,
                        localActiveMs = snapshot.localActiveMs,
                        localPageTurns = snapshot.localPageTurns,
                        chapterDeltas = snapshot.chapterDeltas,
                        pendingOpId = snapshot.opId,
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
                                cursorSeq = snapshot.baseCursorSeq,
                                readingEpoch = snapshot.readingEpoch,
                                activeLocator = canonicalLoc,
                                furthestLocator = snapshot.furthestLocator,
                            )
                        }
                    },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: java.io.IOException) {
                // Local write error still recoverable by cloud sync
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
        if (!container.isNetworkConnected()) {
            _syncStatusLabel.value = "离线暂存"
            requeueFailedHeartbeat(snapshot)
            container.scheduleBackgroundProgressSync()
            return
        }

        networkMutex.withLock {
            if (scopedUserId != container.activeAccount.value?.userId) return
            if (snapshot.capturedAtMs <= latestHeartbeatTimestamp) {
                requeueFailedHeartbeat(snapshot)
                return
            }
            latestHeartbeatTimestamp = snapshot.capturedAtMs

            // Channel A: Reading Progress v2 Cursor Sync & Conflict Arbitration
            val shouldSyncCursor = v2SyncEndpointAvailable &&
                canonicalLoc != null &&
                (snapshot.localChanged || snapshot.positionChanged || snapshot.chapterDeltas.isNotEmpty())
            var cursorSyncedViaV2 = false
            if (shouldSyncCursor && canonicalLoc != null) {
                _syncStatusLabel.value = "同步中…"
                val syncReq = InkReadingSyncRequest(
                    opId = snapshot.opId,
                    deviceId = container.deviceId,
                    deviceName = container.deviceDisplayName,
                    platform = "android",
                    mutationSeq = snapshot.mutationSeq,
                    editionVersion = snapshot.editionVersion,
                    readingEpoch = snapshot.readingEpoch,
                    baseCursorSeq = snapshot.baseCursorSeq,
                    baseLocator = snapshot.baseLocator,
                    localChanged = snapshot.localChanged,
                    intent = snapshot.localIntent,
                    locator = canonicalLoc,
                    furthestLocator = snapshot.furthestLocator,
                    metrics = InkReadingSyncMetricsRequest(
                        activeMs = snapshot.localActiveMs,
                        pageTurns = snapshot.localPageTurns,
                        offline = false,
                    ),
                    timing = container.clockCalibrator.currentTiming(),
                    chapterDeltas = snapshot.chapterDeltas.map { d ->
                        InkChapterDeltaRequest(
                            nodeId = d.nodeId,
                            maxCoverage = d.maxCoverage.coerceIn(0, 100),
                            activeSeconds = d.activeSeconds.coerceAtLeast(0),
                            completed = d.completed,
                        )
                    },
                )
                when (val syncRes = container.workRepository.syncReadingProgress(workId, syncReq)) {
                    is ApiResult.Success -> {
                        cursorSyncedViaV2 = true
                        handleSyncResponseLocked(syncRes.data, snapshot, scopedUserId)
                    }
                    is ApiResult.Failure -> {
                        if (syncRes.error.httpStatus == 404) {
                            v2SyncEndpointAvailable = false
                        } else {
                            _syncStatusLabel.value = "离线暂存"
                            if (lastFlushedPosition == snapshot.position) {
                                lastFlushedPosition = null
                            }
                            container.scheduleBackgroundProgressSync()
                        }
                    }
                }
            }

            // Channel B: Online Qualification Lease (`PATCH /reading`, decoupled with `lease_only = true`)
            val needQualificationHeartbeat = snapshot.elapsedSec > 0.1 || snapshot.ranges.isNotEmpty() || !v2SyncEndpointAvailable
            if (!needQualificationHeartbeat) return
            if (v2SyncEndpointAvailable && leasePausedByOtherDevice) return

            if (sessionId == null) {
                when (val openRes = container.workRepository.openReadingSession(workId)) {
                    is ApiResult.Success -> {
                        container.clockCalibrator.recordServerTime(openRes.data.serverTimeMs)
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
            val sendResult = sendSingleHeartbeatLocked(
                sid = sid,
                snapshot = snapshot,
                positionDto = attemptedDto,
                locatorDto = canonicalLoc,
                leaseOnly = v2SyncEndpointAvailable && cursorSyncedViaV2,
            )
            when (sendResult) {
                is ApiResult.Success -> {
                    container.clockCalibrator.recordServerTime(sendResult.data.serverTimeMs)
                    sendResult.data.reading?.let { _qualification.value = it }
                    synchronized(stateLock) {
                        lastConfirmedServerPos = attemptedDto
                        if (sendResult.data.cursorSeq > knownServerCursorSeq) {
                            knownServerCursorSeq = sendResult.data.cursorSeq
                        }
                    }
                    if (!v2SyncEndpointAvailable && scopedUserId != null) {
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
                        if (v2SyncEndpointAvailable) {
                            // Decoupled v2 architecture: do NOT ping-pong steal the qualification lease
                            // or forcefully yank the user's cursor. Pause lease until next interaction.
                            synchronized(stateLock) {
                                leasePausedByOtherDevice = true
                            }
                        } else {
                            // Legacy server fallback
                            handleLegacy409Locked(snapshot, attemptedDto, scopedUserId)
                        }
                    } else if (err.httpStatus == 0 || err.httpStatus >= 500 || err.httpStatus == 429) {
                        requeueFailedHeartbeat(snapshot)
                    }
                }
            }
        }
    }

    private suspend fun handleSyncResponseLocked(
        data: InkReadingSyncResponseDto,
        snapshot: FlushSnapshot,
        scopedUserId: Long?,
    ) {
        container.clockCalibrator.recordServerTime(data.serverTimeMs)
        data.reading?.let { _qualification.value = it }

        val uiEvent: ReaderSyncUiEvent? = synchronized(stateLock) {
            if (data.editionVersion > 0) editionVersion = data.editionVersion
            if (data.cursorSeq > knownServerCursorSeq) knownServerCursorSeq = data.cursorSeq
            if (data.readingEpoch > 0) {
                readingEpoch = data.readingEpoch
                _readingEpochState.value = readingEpoch
            }
            if (data.furthestLocator != null) {
                furthestLocator = data.furthestLocator
            }
            data.position?.takeIf { !it.nodeId.isNullOrBlank() }?.let {
                lastConfirmedServerPos = it
            }

            // Deduct synced metrics/deltas only for what was included in this snapshot
            localActiveMsAccum = (localActiveMsAccum - snapshot.localActiveMs).coerceAtLeast(0L)
            localPageTurnsAccum = (localPageTurnsAccum - snapshot.localPageTurns).coerceAtLeast(0)
            if (snapshot.chapterDeltas.isNotEmpty() && data.status != "CONFLICT") {
                snapshot.chapterDeltas.forEach { sent ->
                    val cur = chapterDeltas[sent.nodeId]
                    if (cur != null && cur.maxCoverage <= sent.maxCoverage && cur.activeSeconds <= sent.activeSeconds) {
                        chapterDeltas.remove(sent.nodeId)
                    }
                }
            }

            when (data.status) {
                "CONFLICT" -> {
                    _syncStatusLabel.value = "进度待确认"
                    val conflict = data.conflict ?: InkReadingConflictDto(
                        reason = "DIVERGENT_INTENT",
                        local = snapshot.position?.toCanonicalLocator(snapshot.isGallery),
                        remote = data.activeLocator,
                        remoteDeviceName = data.lastDevice?.deviceName.orEmpty(),
                        remoteCursorSeq = data.cursorSeq,
                        remoteEpoch = data.readingEpoch,
                    )
                    val devName = conflict.remoteDeviceName.ifBlank { data.lastDevice?.deviceName.orEmpty() }.ifBlank { "另一设备" }
                    val seq = ++syncEventSeq
                    ReaderSyncUiEvent.ConflictChoice(
                        eventSeq = seq,
                        conflict = conflict,
                        localLocator = conflict.local ?: snapshot.position?.toCanonicalLocator(snapshot.isGallery),
                        remoteLocator = conflict.remote ?: data.activeLocator,
                        remoteDeviceName = devName,
                        ackCursorSeq = maxOf(conflict.remoteCursorSeq, data.cursorSeq),
                        message = "与「$devName」进度存在分歧",
                    )
                }

                "AUTO_MERGED" -> {
                    val activeLoc = data.activeLocator
                    val furthestLoc = data.furthestLocator
                    cursorSeq = maxOf(cursorSeq, data.cursorSeq)
                    baseLocator = activeLoc ?: baseLocator
                    localChanged = false
                    localIntent = "LINEAR_READ"
                    pendingOpId = null
                    _syncStatusLabel.value = "已同步"
                    val remoteName = data.lastDevice?.deviceName?.takeIf { it.isNotBlank() } ?: "另一设备"
                    if (!data.silent && data.winner == "REMOTE" && activeLoc != null) {
                        val seq = ++syncEventSeq
                        if (data.keepLocalView && furthestLoc != null) {
                            ReaderSyncUiEvent.MainlineHint(
                                eventSeq = seq,
                                furthestLocator = furthestLoc,
                                message = "主线进度在「$remoteName」更靠前，可随时返回主线",
                            )
                        } else {
                            ReaderSyncUiEvent.FastForwardWithUndo(
                                eventSeq = seq,
                                targetLocator = activeLoc,
                                undoLocator = data.undoLocator ?: snapshot.position?.toCanonicalLocator(snapshot.isGallery),
                                remoteDeviceName = remoteName,
                                message = "已同步至「$remoteName」最新进度",
                                shouldNavigate = !data.keepLocalView,
                            )
                        }
                    } else if (!data.silent && data.winner == "LOCAL" && data.undoLocator != null && activeLoc != null) {
                        val seq = ++syncEventSeq
                        ReaderSyncUiEvent.FastForwardWithUndo(
                            eventSeq = seq,
                            targetLocator = activeLoc,
                            undoLocator = data.undoLocator,
                            remoteDeviceName = remoteName,
                            message = "已合并本机更靠前的阅读进度",
                            shouldNavigate = false,
                        )
                    } else {
                        null
                    }
                }

                "FAST_FORWARD" -> {
                    val activeLoc = data.activeLocator
                    cursorSeq = maxOf(cursorSeq, data.cursorSeq)
                    baseLocator = activeLoc ?: baseLocator
                    localChanged = false
                    localIntent = "LINEAR_READ"
                    pendingOpId = null
                    _syncStatusLabel.value = "已同步"
                    if (!data.silent && activeLoc != null) {
                        val remoteName = data.lastDevice?.deviceName?.takeIf { it.isNotBlank() } ?: "云端"
                        val seq = ++syncEventSeq
                        ReaderSyncUiEvent.FastForwardWithUndo(
                            eventSeq = seq,
                            targetLocator = activeLoc,
                            undoLocator = data.undoLocator ?: snapshot.position?.toCanonicalLocator(snapshot.isGallery),
                            remoteDeviceName = remoteName,
                            message = "已同步至「$remoteName」最新进度",
                            shouldNavigate = true,
                        )
                    } else {
                        null
                    }
                }

                else -> {
                    // ACCEPTED / HISTORY_CLEARED / STALE_MUTATION
                    cursorSeq = maxOf(cursorSeq, data.cursorSeq)
                    if (data.activeLocator != null) baseLocator = data.activeLocator
                    localChanged = false
                    localIntent = "LINEAR_READ"
                    pendingOpId = null
                    _syncStatusLabel.value = "已同步"
                    null
                }
            }
        }

        if (scopedUserId != null) {
            runCatching {
                container.settingsRepository.applyServerSyncOutcome(
                    workId = workId,
                    syncedAtMs = snapshot.capturedAtMs,
                    response = data,
                    userId = scopedUserId,
                )
            }
        }
        if (uiEvent != null) {
            _syncUiEvent.value = uiEvent
        }
    }

    private suspend fun handleLegacy409Locked(
        snapshot: FlushSnapshot,
        attemptedDto: InkReadingPositionDto,
        scopedUserId: Long?,
    ) {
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
                    synchronized(stateLock) { lastConfirmedServerPos = remotePos }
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
                    val retry = sendSingleHeartbeatLocked(newSid, snapshot, attemptedDto, null, leaseOnly = false)
                    if (retry is ApiResult.Success) {
                        retry.data.reading?.let { _qualification.value = it }
                        synchronized(stateLock) { lastConfirmedServerPos = attemptedDto }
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
            is ApiResult.Failure -> requeueFailedHeartbeat(snapshot)
        }
    }

    private suspend fun sendSingleHeartbeatLocked(
        sid: String,
        snapshot: FlushSnapshot,
        positionDto: InkReadingPositionDto,
        locatorDto: InkCanonicalLocatorDto?,
        leaseOnly: Boolean,
    ): ApiResult<net.igng.ink.core.model.InkReadingHeartbeatResponseDto> {
        sequence += 1
        val req = InkReadingHeartbeatRequest(
            sessionId = sid,
            editionVersion = snapshot.editionVersion.takeIf { it > 0 },
            sequence = sequence,
            active = snapshot.active && snapshot.ranges.isNotEmpty(),
            activeSeconds = snapshot.elapsedSec,
            leaseOnly = if (leaseOnly) true else null,
            deviceId = container.deviceId,
            deviceName = container.deviceDisplayName,
            platform = "android",
            visible = snapshot.ranges,
            position = positionDto,
            locator = locatorDto,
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
