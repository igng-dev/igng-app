import Foundation
import IGNGCore
import Observation

// MARK: - Canonical Tracked Reading Position & Protocol Helpers

public struct InkReaderTrackedPosition: Equatable, Sendable {
    public let episodeNodeID: String
    public let serverNodeID: String
    public let blockID: String?
    public let offset: Double
    public let canSendToServer: Bool
    public let charOffset: Int
    public let pageIndex: Int?
    public let textQuote: InkTextQuoteDTO?
    public let chapterProgress: Double
    public let bookProgress: Double

    public init(
        episodeNodeID: String,
        serverNodeID: String,
        blockID: String? = nil,
        offset: Double = 0.0,
        canSendToServer: Bool = true,
        charOffset: Int = 0,
        pageIndex: Int? = nil,
        textQuote: InkTextQuoteDTO? = nil,
        chapterProgress: Double = 0.0,
        bookProgress: Double = 0.0
    ) {
        self.episodeNodeID = episodeNodeID
        self.serverNodeID = serverNodeID
        self.blockID = blockID
        self.offset = min(1.0, max(0.0, offset))
        self.canSendToServer = canSendToServer
        self.charOffset = max(0, charOffset)
        self.pageIndex = pageIndex
        self.textQuote = textQuote
        self.chapterProgress = min(1.0, max(0.0, chapterProgress))
        self.bookProgress = min(1.0, max(0.0, bookProgress))
    }

    public func toServerPositionDTO() -> InkReadingPositionDTO {
        InkReadingPositionDTO(
            nodeID: serverNodeID,
            blockID: blockID?.nilIfBlank,
            offset: min(1.0, max(0.0, offset))
        )
    }

    public func toCanonicalLocator(isGallery: Bool) -> InkCanonicalLocatorDTO {
        if isGallery {
            return InkCanonicalLocatorDTO(
                schema: 2,
                kind: "comic",
                nodeID: serverNodeID,
                episodeID: episodeNodeID,
                pageID: serverNodeID,
                pageIndex: pageIndex,
                pageFraction: min(1.0, max(0.0, offset)),
                chapterProgress: chapterProgress,
                bookProgress: bookProgress
            )
        } else {
            return InkCanonicalLocatorDTO(
                schema: 2,
                kind: "novel",
                nodeID: serverNodeID,
                blockID: blockID?.nilIfBlank,
                charOffset: max(0, charOffset),
                blockFraction: min(1.0, max(0.0, offset)),
                textQuote: textQuote,
                chapterProgress: chapterProgress,
                bookProgress: bookProgress
            )
        }
    }
}

public enum InkReadingHeartbeatProtocol {
    public static let maxVisibleUnits = 20
    public static let maxPendingVisibleQueue = 80
    public static let defaultIdleLimitMs: Int64 = 120_000

    public static func isUserActiveWithinWindow(
        lastInteractionAtMs: Int64,
        nowMs: Int64,
        idleLimitMs: Int64 = defaultIdleLimitMs
    ) -> Bool {
        if lastInteractionAtMs <= 0 { return true }
        let elapsed = nowMs - lastInteractionAtMs
        return elapsed >= 0 && elapsed <= idleLimitMs
    }

    public static func normalizeComicPosition(
        episodeNodeID: String,
        pageID: String?,
        episodeKind: String,
        offset: Double = 0.0,
        pageIndex: Int? = nil,
        chapterProgress: Double = 0.0,
        bookProgress: Double = 0.0
    ) -> InkReaderTrackedPosition {
        let cleanPage = pageID?.nilIfBlank
        let serverID = cleanPage ?? episodeNodeID
        let sendable = (cleanPage != nil) || (episodeKind != "FOLDER")
        return InkReaderTrackedPosition(
            episodeNodeID: episodeNodeID,
            serverNodeID: serverID,
            blockID: nil,
            offset: offset,
            canSendToServer: sendable,
            pageIndex: pageIndex,
            chapterProgress: chapterProgress,
            bookProgress: bookProgress
        )
    }

    public static func normalizeNovelPosition(
        chapterNodeID: String,
        blockID: String?,
        validUnitBlockIDs: Set<String>,
        intraBlockOffset: Double = 0.0,
        charOffset: Int = 0,
        pageIndex: Int? = nil,
        textQuote: InkTextQuoteDTO? = nil,
        chapterProgress: Double = 0.0,
        bookProgress: Double = 0.0
    ) -> InkReaderTrackedPosition {
        let cleanBlock = blockID?.nilIfBlank
        let safeBlock: String?
        if let cleanBlock, (validUnitBlockIDs.isEmpty || validUnitBlockIDs.contains(cleanBlock)) {
            safeBlock = cleanBlock
        } else {
            safeBlock = nil
        }
        let safeOffset = (safeBlock != nil) ? min(0.999, max(0.0, intraBlockOffset)) : 0.0
        return InkReaderTrackedPosition(
            episodeNodeID: chapterNodeID,
            serverNodeID: chapterNodeID,
            blockID: safeBlock,
            offset: safeOffset,
            canSendToServer: !chapterNodeID.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
            charOffset: (safeBlock != nil) ? max(0, charOffset) : 0,
            pageIndex: pageIndex,
            textQuote: (safeBlock != nil) ? textQuote : nil,
            chapterProgress: chapterProgress,
            bookProgress: bookProgress
        )
    }

    public static func isRemotePositionDivergent(
        serverPosition: InkReadingPositionDTO?,
        lastConfirmedServerPos: InkReadingPositionDTO?,
        attemptedPos: InkReadingPositionDTO?
    ) -> Bool {
        guard let remoteNode = serverPosition?.nodeID?.nilIfBlank else { return false }
        let lastNode = lastConfirmedServerPos?.nodeID?.nilIfBlank
        let attemptedNode = attemptedPos?.nodeID?.nilIfBlank
        if remoteNode != lastNode && remoteNode != attemptedNode {
            return true
        }
        if remoteNode == lastNode &&
            serverPosition?.blockID != lastConfirmedServerPos?.blockID &&
            serverPosition?.blockID != attemptedPos?.blockID {
            return true
        }
        return false
    }
}

// MARK: - Resume & Jump Target Resolution

public struct InkResolvedReaderTarget: Equatable, Sendable {
    public let episodeNodeID: String?
    public let blockID: String?
    public let charOffset: Int
    public let comicPageID: String?
    public let pageIndex: Int?
    public let chapterProgress: Double

    public init(
        episodeNodeID: String?,
        blockID: String? = nil,
        charOffset: Int = 0,
        comicPageID: String? = nil,
        pageIndex: Int? = nil,
        chapterProgress: Double = 0.0
    ) {
        self.episodeNodeID = episodeNodeID
        self.blockID = blockID
        self.charOffset = max(0, charOffset)
        self.comicPageID = comicPageID
        self.pageIndex = pageIndex
        self.chapterProgress = min(1.0, max(0.0, chapterProgress))
    }
}

public enum InkReaderResumeResolver {
    public static func resolveInitialTarget(
        explicitNode: Bool,
        routeNodeID: String?,
        targetBlockID: String? = nil,
        targetCharOffset: Int = 0,
        targetPageID: String? = nil,
        targetPageIndex: Int? = nil,
        work: InkWorkDetailDTO?,
        localRecord: InkLocalReadRecord?,
        authenticated: Bool
    ) -> InkResolvedReaderTarget {
        let readable = work?.readableDirectoryNodes() ?? []

        // 1. Explicit bookmark or TOC chapter jump
        if let routeClean = routeNodeID?.nilIfBlank,
           (explicitNode || targetBlockID?.nilIfBlank != nil || targetPageID?.nilIfBlank != nil || targetPageIndex != nil) {
            let ep = work?.resolveEpisodeNodeID(routeClean) ?? routeClean
            let comicPage = targetPageID?.nilIfBlank ?? work?.resolveComicPageID(routeClean)
            return InkResolvedReaderTarget(
                episodeNodeID: ep,
                blockID: targetBlockID?.nilIfBlank,
                charOffset: targetCharOffset,
                comicPageID: comicPage,
                pageIndex: targetPageIndex,
                chapterProgress: 0.0
            )
        }

        // 2. Pending unsynced local record (or guest local record) wins over stale server position
        if let local = localRecord,
           let localNode = local.nodeID?.nilIfBlank,
           (!authenticated || local.pendingSync) {
            let ep = work?.resolveEpisodeNodeID(local.effectiveEpisodeNodeID ?? localNode)
                ?? local.effectiveEpisodeNodeID
                ?? localNode
            let comicPage = (work?.isGallery == true || local.type == "GALLERY")
                ? (work?.resolveComicPageID(localNode) ?? (localNode != ep ? localNode : nil))
                : nil
            return InkResolvedReaderTarget(
                episodeNodeID: ep,
                blockID: local.blockID?.nilIfBlank,
                charOffset: local.charOffset,
                comicPageID: comicPage,
                pageIndex: local.pageIndex,
                chapterProgress: local.chapterProgress
            )
        }

        // 3. Authoritative v2 activeLocator on WorkDetail
        if authenticated, let loc = work?.activeLocator, let locNode = loc.nodeID.nilIfBlank {
            let ep = work?.resolveEpisodeNodeID(loc.effectiveEpisodeID.nilIfBlank ?? locNode)
                ?? loc.effectiveEpisodeID.nilIfBlank
                ?? locNode
            let comicPage = loc.kind == "comic" ? (loc.pageID?.nilIfBlank ?? (locNode != ep ? locNode : nil)) : nil
            return InkResolvedReaderTarget(
                episodeNodeID: ep,
                blockID: loc.blockID?.nilIfBlank,
                charOffset: loc.charOffset ?? 0,
                comicPageID: comicPage,
                pageIndex: loc.pageIndex,
                chapterProgress: loc.chapterProgress
            )
        }

        // 4. Legacy v1 position on WorkDetail
        if authenticated, let pos = work?.position, let posNode = pos.nodeID?.nilIfBlank {
            let ep = work?.resolveEpisodeNodeID(posNode) ?? posNode
            let comicPage = work?.resolveComicPageID(posNode)
            return InkResolvedReaderTarget(
                episodeNodeID: ep,
                blockID: pos.blockID?.nilIfBlank,
                charOffset: 0,
                comicPageID: comicPage,
                pageIndex: nil,
                chapterProgress: pos.offset
            )
        }

        // 5. Fallback to non-pending local record, route hint, or first readable node
        if let local = localRecord, let localNode = local.nodeID?.nilIfBlank {
            let ep = work?.resolveEpisodeNodeID(local.effectiveEpisodeNodeID ?? localNode)
                ?? local.effectiveEpisodeNodeID
                ?? localNode
            let comicPage = (work?.isGallery == true || local.type == "GALLERY")
                ? (work?.resolveComicPageID(localNode) ?? (localNode != ep ? localNode : nil))
                : nil
            return InkResolvedReaderTarget(
                episodeNodeID: ep,
                blockID: local.blockID?.nilIfBlank,
                charOffset: local.charOffset,
                comicPageID: comicPage,
                pageIndex: local.pageIndex,
                chapterProgress: local.chapterProgress
            )
        }

        if let routeClean = routeNodeID?.nilIfBlank {
            let ep = work?.resolveEpisodeNodeID(routeClean) ?? routeClean
            return InkResolvedReaderTarget(
                episodeNodeID: ep,
                comicPageID: work?.resolveComicPageID(routeClean)
            )
        }

        return InkResolvedReaderTarget(episodeNodeID: readable.first?.id)
    }

    public static func targetFromLocator(_ locator: InkCanonicalLocatorDTO, work: InkWorkDetailDTO?) -> InkResolvedReaderTarget? {
        guard let rawNode = (locator.pageID?.nilIfBlank ?? locator.nodeID.nilIfBlank ?? locator.episodeID?.nilIfBlank) else {
            return nil
        }
        let ep = work?.resolveEpisodeNodeID(locator.effectiveEpisodeID.nilIfBlank ?? rawNode)
            ?? locator.effectiveEpisodeID.nilIfBlank
            ?? rawNode
        let comicPage = (locator.kind == "comic" || work?.isGallery == true)
            ? (locator.pageID?.nilIfBlank ?? work?.resolveComicPageID(rawNode) ?? (rawNode != ep ? rawNode : nil))
            : nil
        return InkResolvedReaderTarget(
            episodeNodeID: ep,
            blockID: locator.blockID?.nilIfBlank,
            charOffset: locator.charOffset ?? 0,
            comicPageID: comicPage,
            pageIndex: locator.pageIndex,
            chapterProgress: locator.chapterProgress
        )
    }
}

// MARK: - Sync Floating UI Events

public enum InkReaderSyncUIEvent: Equatable, Sendable {
    case fastForwardWithUndo(
        eventSeq: Int64,
        targetLocator: InkCanonicalLocatorDTO,
        undoLocator: InkCanonicalLocatorDTO?,
        remoteDeviceName: String?,
        message: String
    )
    case conflictChoice(
        eventSeq: Int64,
        conflict: InkReadingConflictDTO,
        localLocator: InkCanonicalLocatorDTO?,
        remoteLocator: InkCanonicalLocatorDTO?,
        remoteDeviceName: String,
        ackCursorSeq: Int64,
        message: String
    )
    case editionChanged(
        eventSeq: Int64,
        message: String
    )

    public var eventSeq: Int64 {
        switch self {
        case .fastForwardWithUndo(let seq, _, _, _, _): return seq
        case .conflictChoice(let seq, _, _, _, _, _, _): return seq
        case .editionChanged(let seq, _): return seq
        }
    }

    public var message: String {
        switch self {
        case .fastForwardWithUndo(_, _, _, _, let msg): return msg
        case .conflictChoice(_, _, _, _, _, _, let msg): return msg
        case .editionChanged(_, let msg): return msg
        }
    }
}

// MARK: - Live Reader Session, Heartbeat, Progress v2 Sync & Telemetry Tracker

@MainActor
@Observable
public final class InkReaderSessionTracker {
    public let workID: Int
    private let context: InkAppContext

    public private(set) var qualification: InkReadingQualificationDTO?
    public private(set) var syncUIEvent: InkReaderSyncUIEvent?
    public private(set) var syncStatusLabel: String = "已同步"
    public private(set) var readingEpoch: Int = 1

    private var sessionID: String?
    private var sequence: Int = 0
    private var cursorSeq: Int64 = 0
    private(set) var knownServerCursorSeq: Int64 = 0
    private var editionVersion: Int = 1
    private var baseLocator: InkCanonicalLocatorDTO?
    private var furthestLocator: InkCanonicalLocatorDTO?
    private var lastConfirmedServerPos: InkReadingPositionDTO?
    private var currentPosition: InkReaderTrackedPosition?

    private(set) var mutationSeq: Int64 = 0
    private var localChanged = false
    private var localIntent = "LINEAR_READ"
    private var localActiveMsAccum: Int64 = 0
    private var localPageTurnsAccum: Int = 0
    private var pendingActiveSeconds: Double = 0
    private var pendingOpID: String?
    private var lastInteractionAtMs: Int64
    private var lastTickAtMs: Int64
    private var syncEventSeq: Int64 = 0
    private var syncingNow = false

    private var chapterDeltas: [String: InkLocalChapterDelta] = [:]
    private var visibleRanges: [String: (Double, Double)] = [:]
    private var visibleOrder: [String] = []
    private var pendingTelemetry: [InkTelemetryEventRequest] = []

    public init(workID: Int, context: InkAppContext) {
        self.workID = workID
        self.context = context
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        self.lastInteractionAtMs = now
        self.lastTickAtMs = now
    }

    public func dismissSyncEvent(_ seq: Int64) {
        if syncUIEvent?.eventSeq == seq {
            syncUIEvent = nil
        }
    }

    public func recordUserInteraction() {
        lastInteractionAtMs = Int64(Date().timeIntervalSince1970 * 1000)
    }

    public func markNavigationIntent(_ intent: String) {
        switch intent {
        case "EXPLICIT_JUMP", "REREAD_RESET", "EXPLICIT_KEEP_LOCAL":
            localIntent = intent
        default:
            localIntent = "LINEAR_READ"
        }
        recordUserInteraction()
    }

    public func seed(work: InkWorkDetailDTO?, localRecord: InkLocalReadRecord?) {
        if let work {
            if work.editionVersion > 0 { editionVersion = work.editionVersion }
            cursorSeq = max(cursorSeq, work.cursorSeq)
            knownServerCursorSeq = max(knownServerCursorSeq, work.cursorSeq)
            if work.readingEpoch > readingEpoch { readingEpoch = work.readingEpoch }
            if baseLocator == nil { baseLocator = work.activeLocator }
            if furthestLocator == nil { furthestLocator = work.furthestLocator }
            if lastConfirmedServerPos == nil, let pos = work.position, pos.nodeID?.nilIfBlank != nil {
                lastConfirmedServerPos = pos
            }
            if qualification == nil { qualification = work.reading }
        }
        if let localRecord {
            if localRecord.editionVersion > 0 && editionVersion <= 1 {
                editionVersion = localRecord.editionVersion
            }
            cursorSeq = max(cursorSeq, localRecord.baseCursorSeq)
            knownServerCursorSeq = max(knownServerCursorSeq, localRecord.knownServerCursorSeq)
            if localRecord.readingEpoch > readingEpoch { readingEpoch = localRecord.readingEpoch }
            mutationSeq = max(mutationSeq, localRecord.mutationSeq)
            if let base = localRecord.baseLocator { baseLocator = base }
            if let furthest = localRecord.furthestLocator { furthestLocator = furthest }
            if localRecord.pendingSync {
                localChanged = localChanged || localRecord.localChanged
                localActiveMsAccum += localRecord.localActiveMs
                localPageTurnsAccum += localRecord.localPageTurns
                if pendingOpID == nil { pendingOpID = localRecord.pendingOpID }
                for delta in localRecord.chapterDeltas {
                    let prev = chapterDeltas[delta.nodeID]
                    chapterDeltas[delta.nodeID] = InkLocalChapterDelta(
                        nodeID: delta.nodeID,
                        maxCoverage: max(prev?.maxCoverage ?? 0, delta.maxCoverage),
                        activeSeconds: (prev?.activeSeconds ?? 0) + delta.activeSeconds,
                        completed: (prev?.completed ?? false) || delta.completed
                    )
                }
                syncStatusLabel = "离线暂存"
            }
            if localRecord.conflictPending, let conflict = localRecord.pendingConflict {
                syncEventSeq += 1
                let dev = conflict.remoteDeviceName.nilIfBlank ?? "另一设备"
                syncUIEvent = .conflictChoice(
                    eventSeq: syncEventSeq,
                    conflict: conflict,
                    localLocator: conflict.local ?? localRecord.toCanonicalLocator(),
                    remoteLocator: conflict.remote,
                    remoteDeviceName: dev,
                    ackCursorSeq: max(conflict.remoteCursorSeq, knownServerCursorSeq),
                    message: "与「\(dev)」进度存在分歧，请选择保留位置"
                )
                syncStatusLabel = "进度待确认"
            }
        }
        if context.activeUserID == nil {
            syncStatusLabel = "本机记录"
        } else if !context.downloadManager.isNetworkConnected() {
            syncStatusLabel = "离线暂存"
        }
    }

    public func openOnlineSessionIfAuthenticated() async -> InkCanonicalLocatorDTO? {
        guard context.isCurrentAccount, context.activeUserID != nil, context.downloadManager.isNetworkConnected() else {
            syncStatusLabel = context.activeUserID == nil ? "本机记录" : "离线暂存"
            return nil
        }

        var remoteLocator: InkCanonicalLocatorDTO?
        if let state = try? await context.workRepository.getReadingState(
            workID: workID,
            minSeq: knownServerCursorSeq,
            deviceID: context.session.sessionStore.getOrCreateDeviceID()
        ) {
            if state.editionVersion > 0 { editionVersion = state.editionVersion }
            cursorSeq = max(cursorSeq, state.cursorSeq)
            knownServerCursorSeq = max(knownServerCursorSeq, state.cursorSeq)
            readingEpoch = max(readingEpoch, state.readingEpoch)
            if let q = state.reading { qualification = q }
            if let active = state.activeLocator {
                baseLocator = active
                remoteLocator = active
            }
            if let furthest = state.furthestLocator {
                furthestLocator = furthest
            }
        }

        do {
            let opened = try await context.workRepository.openReadingSession(workID: workID)
            sessionID = opened.resolvedSessionID.nilIfBlank
            sequence = max(sequence, opened.sequence)
            if let ed = opened.editionVersion, ed > 0 { editionVersion = ed }
            cursorSeq = max(cursorSeq, opened.cursorSeq)
            knownServerCursorSeq = max(knownServerCursorSeq, opened.cursorSeq)
            readingEpoch = max(readingEpoch, opened.readingEpoch)
            if let q = opened.reading { qualification = q }
            if remoteLocator == nil, let active = opened.activeLocator {
                baseLocator = active
                remoteLocator = active
            }
            if !localChanged && syncUIEvent == nil {
                syncStatusLabel = "已同步"
            }
        } catch {
            if InkErrorMapper.isEditionChanged(error) {
                raiseEditionChanged()
            }
        }
        return remoteLocator
    }

    public func recordPositionChange(
        work: InkWorkDetailDTO?,
        position: InkReaderTrackedPosition,
        chapterTitle: String?,
        chapterIndex: Int?,
        totalChapters: Int?,
        visibleUnitIDs: [String] = [],
        countedPageTurn: Bool = true
    ) {
        recordUserInteraction()
        let isGallery = work?.isGallery == true
        let nowMs = context.localStore.nextTimestampMs()
        let elapsedSec = max(0, min(30, Int((nowMs - lastTickAtMs) / 1000)))
        lastTickAtMs = nowMs

        guard context.isCurrentAccount else { return }
        if currentPosition?.episodeNodeID != position.episodeNodeID {
            recordTelemetry(type: "CHAPTER_OPEN", targetID: position.episodeNodeID, label: chapterTitle)
        }
        currentPosition = position
        mutationSeq += 1
        localChanged = true
        if countedPageTurn { localPageTurnsAccum += 1 }
        if elapsedSec > 0 {
            localActiveMsAccum += Int64(elapsedSec) * 1000
            pendingActiveSeconds += Double(elapsedSec)
        }
        pendingOpID = UUID().uuidString

        let coveragePct = min(100, max(1, Int((position.chapterProgress * 100.0).rounded())))
        let prevDelta = chapterDeltas[position.episodeNodeID]
        chapterDeltas[position.episodeNodeID] = InkLocalChapterDelta(
            nodeID: position.episodeNodeID,
            maxCoverage: max(prevDelta?.maxCoverage ?? 0, coveragePct),
            activeSeconds: (prevDelta?.activeSeconds ?? 0) + elapsedSec,
            completed: (prevDelta?.completed ?? false) || coveragePct >= 98
        )

        for unitID in visibleUnitIDs where !unitID.isEmpty {
            if visibleRanges[unitID] == nil {
                visibleOrder.append(unitID)
            }
            visibleRanges[unitID] = (0.0, 1.0)
            while visibleOrder.count > InkReadingHeartbeatProtocol.maxPendingVisibleQueue {
                let evicted = visibleOrder.removeFirst()
                visibleRanges.removeValue(forKey: evicted)
            }
        }

        let locator = position.toCanonicalLocator(isGallery: isGallery)
        if let prevFurthest = furthestLocator {
            if locator.bookProgress >= prevFurthest.bookProgress {
                furthestLocator = locator
            }
        } else {
            furthestLocator = locator
        }

        let record = InkLocalReadRecord(
            workID: workID,
            title: work?.title ?? "作品 #\(workID)",
            type: work?.type ?? "MANUSCRIPT",
            coverURL: work?.coverURL,
            authorName: work?.author.displayName,
            nodeID: position.serverNodeID,
            episodeNodeID: position.episodeNodeID,
            nodeTitle: chapterTitle,
            nodeIndex: chapterIndex.map { $0 + 1 },
            nodeTotal: totalChapters,
            blockID: position.blockID,
            offset: position.offset,
            seconds: 0,
            updatedAtMs: nowMs,
            pendingSync: context.activeUserID != nil,
            editionVersion: max(editionVersion, work?.editionVersion ?? 1),
            readingEpoch: readingEpoch,
            baseCursorSeq: cursorSeq,
            knownServerCursorSeq: knownServerCursorSeq,
            mutationSeq: mutationSeq,
            charOffset: position.charOffset,
            pageIndex: position.pageIndex,
            textQuotePrefix: position.textQuote?.prefix,
            textQuoteExact: position.textQuote?.exact,
            chapterProgress: position.chapterProgress,
            bookProgress: position.bookProgress,
            baseLocator: baseLocator,
            furthestLocator: furthestLocator,
            localChanged: true,
            localIntent: localIntent,
            localActiveMs: Int64(elapsedSec) * 1000,
            localPageTurns: countedPageTurn ? 1 : 0,
            chapterDeltas: [InkLocalChapterDelta(
                nodeID: position.episodeNodeID, maxCoverage: coveragePct,
                activeSeconds: elapsedSec, completed: coveragePct >= 98
            )],
            pendingOpID: pendingOpID
        )
        context.localStore.saveLocalReadProgress(
            record,
            secondsDelta: elapsedSec,
            userID: context.activeUserID,
            nowMs: nowMs
        )

        if context.activeUserID != nil {
            if !context.downloadManager.isNetworkConnected() {
                syncStatusLabel = "离线暂存"
            }
            Task {
                await context.libraryRepository.optimisticUpdateReadingProgress(
                    workID: workID,
                    workTitle: work?.title ?? "",
                    workType: work?.type ?? "MANUSCRIPT",
                    coverURL: work?.coverURL,
                    authorName: work?.author.displayName,
                    nodeID: position.episodeNodeID,
                    nodeTitle: chapterTitle,
                    nodeIndex: chapterIndex.map { $0 + 1 },
                    nodeTotal: totalChapters,
                    secondsDelta: elapsedSec,
                    positionNodeID: position.serverNodeID,
                    blockID: position.blockID,
                    offset: position.offset,
                    cursorSeq: cursorSeq,
                    readingEpoch: readingEpoch,
                    activeLocator: locator,
                    furthestLocator: furthestLocator
                )
            }
        }
    }

    public func recordTelemetry(type: String, targetID: String? = nil, label: String? = nil, seconds: Int? = nil) {
        pendingTelemetry.append(
            InkTelemetryEventRequest(type: type, targetID: targetID, label: label, seconds: seconds)
        )
        if pendingTelemetry.count > 40 {
            pendingTelemetry.removeFirst(pendingTelemetry.count - 40)
        }
    }

    public func periodicTick(isGallery: Bool, readingMode: String) async {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let active = InkReadingHeartbeatProtocol.isUserActiveWithinWindow(
            lastInteractionAtMs: lastInteractionAtMs,
            nowMs: nowMs
        )
        if active {
            let deltaSec = max(0, min(20, Int((nowMs - lastTickAtMs) / 1000)))
            if deltaSec > 0 {
                lastTickAtMs = nowMs
                pendingActiveSeconds += Double(deltaSec)
                localActiveMsAccum += Int64(deltaSec) * 1000
            }
        } else {
            lastTickAtMs = nowMs
        }

        await sendHeartbeatIfReady(isGallery: isGallery, active: active)
        if localChanged {
            await flushSync(isGallery: isGallery, readingMode: readingMode)
        }
    }

    public func flushAllOnExit(isGallery: Bool, readingMode: String) async {
        await sendHeartbeatIfReady(isGallery: isGallery, active: false)
        await flushSync(isGallery: isGallery, readingMode: readingMode)
        await flushTelemetry(readingMode: readingMode)
    }

    public func flushSync(isGallery: Bool, readingMode: String = "paged") async {
        guard context.isCurrentAccount, let uid = context.activeUserID,
              context.downloadManager.isNetworkConnected(),
              !syncingNow, localChanged, syncUIEvent == nil,
              let pos = currentPosition,
              pos.canSendToServer else {
            return
        }
        syncingNow = true
        defer { syncingNow = false }

        let sentMutation = mutationSeq
        let opID = pendingOpID ?? UUID().uuidString
        let deviceID = context.session.sessionStore.getOrCreateDeviceID()
        let locator = pos.toCanonicalLocator(isGallery: isGallery)
        let deltas = chapterDeltas.values.map {
            InkChapterDeltaRequest(
                nodeID: $0.nodeID,
                maxCoverage: $0.maxCoverage,
                activeSeconds: $0.activeSeconds,
                completed: $0.completed
            )
        }
        let req = InkReadingSyncRequest(
            opID: opID,
            deviceID: deviceID,
            deviceName: "iOS",
            platform: "ios",
            mutationSeq: max(1, mutationSeq),
            editionVersion: editionVersion,
            readingEpoch: readingEpoch,
            baseCursorSeq: cursorSeq,
            baseLocator: baseLocator,
            localChanged: localChanged,
            intent: localIntent,
            locator: locator,
            furthestLocator: furthestLocator ?? locator,
            metrics: InkReadingSyncMetricsRequest(
                activeMs: localActiveMsAccum,
                pageTurns: localPageTurnsAccum,
                offline: false
            ),
            timing: context.clockCalibrator.timing(),
            chapterDeltas: deltas
        )

        let startedMs = context.localStore.nextTimestampMs()
        do {
            let res = try await context.workRepository.syncReadingProgress(workID: workID, request: req)
            context.localStore.applyServerSyncOutcome(
                workID: workID,
                syncedAtMs: startedMs,
                response: res,
                userID: uid
            )
            guard context.isCurrentAccount else { return }
            if mutationSeq != sentMutation && res.status != "CONFLICT" {
                // A new turn arrived during the request. Rebase it without clearing its outbox.
                cursorSeq = max(cursorSeq, res.cursorSeq)
                knownServerCursorSeq = max(knownServerCursorSeq, res.cursorSeq)
                readingEpoch = max(readingEpoch, res.readingEpoch)
                baseLocator = res.activeLocator ?? locator
                localActiveMsAccum = max(0, localActiveMsAccum - req.metrics.activeMs)
                localPageTurnsAccum = max(0, localPageTurnsAccum - req.metrics.pageTurns)
                for delta in deltas {
                    guard var pending = chapterDeltas[delta.nodeID] else { continue }
                    pending.activeSeconds = max(0, pending.activeSeconds - delta.activeSeconds)
                    chapterDeltas[delta.nodeID] = pending
                }
            } else {
                applySyncResponse(res, fallbackLocalLocator: locator)
            }
        } catch {
            if InkErrorMapper.isEditionChanged(error) {
                raiseEditionChanged()
            } else if InkErrorMapper.isSessionReplaced(error) {
                await reconcileSessionReplaced(isGallery: isGallery)
            } else {
                syncStatusLabel = "离线暂存"
            }
        }

        if !pendingTelemetry.isEmpty {
            await flushTelemetry(readingMode: readingMode)
        }
    }

    public func resolveConflict(
        adoptRemote: Bool,
        ackCursorSeq: Int64,
        localLocator: InkCanonicalLocatorDTO?,
        remoteLocator: InkCanonicalLocatorDTO?
    ) async -> InkCanonicalLocatorDTO? {
        guard context.isCurrentAccount, let uid = context.activeUserID else { return nil }
        let action = adoptRemote ? "ADOPT_REMOTE" : "KEEP_LOCAL"
        let chosen = adoptRemote ? remoteLocator : localLocator
        let req = InkReadingResolveRequest(
            action: action,
            deviceID: context.session.sessionStore.getOrCreateDeviceID(),
            deviceName: "iOS",
            platform: "ios",
            ackCursorSeq: ackCursorSeq,
            locator: chosen
        )
        do {
            let res = try await context.workRepository.resolveReadingConflict(workID: workID, request: req)
            cursorSeq = max(cursorSeq, res.cursorSeq)
            knownServerCursorSeq = max(knownServerCursorSeq, res.cursorSeq)
            readingEpoch = max(readingEpoch, res.readingEpoch)
            baseLocator = res.activeLocator ?? chosen
            furthestLocator = res.furthestLocator ?? furthestLocator
            localChanged = false
            pendingOpID = nil
            syncUIEvent = nil
            syncStatusLabel = "已同步"
            context.localStore.updateLocalSyncBaseline(
                workID: workID,
                userID: uid,
                cursorSeq: res.cursorSeq,
                readingEpoch: res.readingEpoch,
                activeLocator: res.activeLocator ?? chosen,
                furthestLocator: res.furthestLocator,
                clearConflict: true
            )
            return adoptRemote ? (res.activeLocator ?? remoteLocator) : nil
        } catch {
            syncStatusLabel = "离线暂存"
            return adoptRemote ? remoteLocator : nil
        }
    }

    public func startNewReadingEpoch() {
        readingEpoch += 1
        markNavigationIntent("REREAD_RESET")
        localChanged = true
    }

    private func sendHeartbeatIfReady(isGallery: Bool, active: Bool) async {
        guard context.isCurrentAccount, context.activeUserID != nil,
              context.downloadManager.isNetworkConnected(),
              let sid = sessionID?.nilIfBlank else {
            return
        }
        guard pendingActiveSeconds >= 1.0 || !visibleOrder.isEmpty else { return }

        sequence += 1
        let batchKeys = Array(visibleOrder.suffix(InkReadingHeartbeatProtocol.maxVisibleUnits))
        var batchRanges: [InkVisibleRangeRequest] = []
        for k in batchKeys {
            if let pair = visibleRanges.removeValue(forKey: k) {
                visibleOrder.removeAll { $0 == k }
                let s = min(0.99, max(0.0, pair.0))
                let e = min(1.0, max(s + 0.01, pair.1))
                batchRanges.append(InkVisibleRangeRequest(id: k, start: s, end: e))
            }
        }
        let activeSec = pendingActiveSeconds
        pendingActiveSeconds = 0

        let posDTO = currentPosition?.canSendToServer == true ? currentPosition?.toServerPositionDTO() : nil
        let locDTO = currentPosition?.canSendToServer == true ? currentPosition?.toCanonicalLocator(isGallery: isGallery) : nil

        let req = InkReadingHeartbeatRequest(
            sessionID: sid,
            editionVersion: editionVersion,
            sequence: sequence,
            active: active,
            activeSeconds: activeSec,
            leaseOnly: true,
            deviceID: context.session.sessionStore.getOrCreateDeviceID(),
            deviceName: "iOS",
            platform: "ios",
            visible: batchRanges,
            position: posDTO,
            locator: locDTO
        )

        do {
            let res = try await context.workRepository.sendHeartbeat(workID: workID, request: req)
            if let q = res.reading { qualification = q }
            if res.cursorSeq > knownServerCursorSeq {
                knownServerCursorSeq = res.cursorSeq
            }
            if let posDTO { lastConfirmedServerPos = posDTO }
        } catch {
            pendingActiveSeconds += activeSec
            if InkErrorMapper.isSessionReplaced(error) {
                await reconcileSessionReplaced(isGallery: isGallery)
            } else if InkErrorMapper.isEditionChanged(error) {
                raiseEditionChanged()
            }
        }
    }

    private func applySyncResponse(_ res: InkReadingSyncResponseDTO, fallbackLocalLocator: InkCanonicalLocatorDTO) {
        if res.editionVersion > 0 { editionVersion = res.editionVersion }
        knownServerCursorSeq = max(knownServerCursorSeq, res.cursorSeq)
        if let q = res.reading { qualification = q }

        switch res.status {
        case "CONFLICT":
            let conflict = res.conflict ?? InkReadingConflictDTO(
                local: fallbackLocalLocator,
                remote: res.activeLocator,
                remoteDeviceName: res.lastDevice?.deviceName ?? "另一设备",
                remoteCursorSeq: res.cursorSeq,
                remoteEpoch: res.readingEpoch
            )
            syncEventSeq += 1
            let devName = conflict.remoteDeviceName.nilIfBlank ?? res.lastDevice?.deviceName.nilIfBlank ?? "另一设备"
            syncUIEvent = .conflictChoice(
                eventSeq: syncEventSeq,
                conflict: conflict,
                localLocator: conflict.local ?? fallbackLocalLocator,
                remoteLocator: conflict.remote ?? res.activeLocator,
                remoteDeviceName: devName,
                ackCursorSeq: max(conflict.remoteCursorSeq, res.cursorSeq),
                message: "与「\(devName)」进度存在分歧，请选择保留位置"
            )
            syncStatusLabel = "进度待确认"

        case "AUTO_MERGED", "FAST_FORWARD":
            cursorSeq = max(cursorSeq, res.cursorSeq)
            readingEpoch = max(readingEpoch, res.readingEpoch)
            baseLocator = res.activeLocator ?? baseLocator
            furthestLocator = res.furthestLocator ?? furthestLocator
            localChanged = false
            localActiveMsAccum = 0
            localPageTurnsAccum = 0
            localIntent = "LINEAR_READ"
            chapterDeltas.removeAll()
            pendingOpID = nil
            syncStatusLabel = "已同步"

            if res.winner == "REMOTE", !res.silent, !res.keepLocalView, let target = res.activeLocator {
                syncEventSeq += 1
                let dev = res.lastDevice?.deviceName.nilIfBlank
                let msg = dev != nil ? "已合并来自「\(dev!)」的最新阅读进度" : "已同步云端最新阅读进度"
                syncUIEvent = .fastForwardWithUndo(
                    eventSeq: syncEventSeq,
                    targetLocator: target,
                    undoLocator: res.undoLocator ?? fallbackLocalLocator,
                    remoteDeviceName: dev,
                    message: msg
                )
            }

        default:
            cursorSeq = max(cursorSeq, res.cursorSeq)
            readingEpoch = max(readingEpoch, res.readingEpoch)
            baseLocator = res.activeLocator ?? fallbackLocalLocator
            furthestLocator = res.furthestLocator ?? furthestLocator
            if let pos = res.position { lastConfirmedServerPos = pos }
            localChanged = false
            localActiveMsAccum = 0
            localPageTurnsAccum = 0
            localIntent = "LINEAR_READ"
            chapterDeltas.removeAll()
            pendingOpID = nil
            syncStatusLabel = "已同步"
        }
    }

    private func reconcileSessionReplaced(isGallery: Bool) async {
        sessionID = nil
        if let state = try? await context.workRepository.getReadingState(
            workID: workID,
            minSeq: knownServerCursorSeq,
            deviceID: context.session.sessionStore.getOrCreateDeviceID()
        ) {
            knownServerCursorSeq = max(knownServerCursorSeq, state.cursorSeq)
            let attempted = currentPosition?.toServerPositionDTO()
            if InkReadingHeartbeatProtocol.isRemotePositionDivergent(
                serverPosition: state.position,
                lastConfirmedServerPos: lastConfirmedServerPos,
                attemptedPos: attempted
            ), let remoteLoc = state.activeLocator {
                let dev = state.lastDevice?.deviceName.nilIfBlank ?? "其他设备"
                let localLoc = currentPosition?.toCanonicalLocator(isGallery: isGallery)
                syncEventSeq += 1
                syncUIEvent = .conflictChoice(
                    eventSeq: syncEventSeq,
                    conflict: InkReadingConflictDTO(
                        reason: "SESSION_REPLACED",
                        local: localLoc,
                        remote: remoteLoc,
                        remoteDeviceID: state.lastDevice?.deviceID,
                        remoteDeviceName: dev,
                        remoteCursorSeq: state.cursorSeq,
                        remoteEpoch: state.readingEpoch
                    ),
                    localLocator: localLoc,
                    remoteLocator: remoteLoc,
                    remoteDeviceName: dev,
                    ackCursorSeq: state.cursorSeq,
                    message: "当前作品已在「\(dev)」继续阅读，是否跳转至最新位置？"
                )
                syncStatusLabel = "进度待确认"
            }
        }
        if let opened = try? await context.workRepository.openReadingSession(workID: workID) {
            sessionID = opened.resolvedSessionID.nilIfBlank
            sequence = opened.sequence
            cursorSeq = max(cursorSeq, opened.cursorSeq)
            knownServerCursorSeq = max(knownServerCursorSeq, opened.cursorSeq)
            readingEpoch = max(readingEpoch, opened.readingEpoch)
        }
    }

    private func raiseEditionChanged() {
        syncEventSeq += 1
        syncUIEvent = .editionChanged(
            eventSeq: syncEventSeq,
            message: "作者刚发布了新版本章节，点击刷新载入最新内容"
        )
    }

    private func flushTelemetry(readingMode: String) async {
        guard context.isCurrentAccount, !pendingTelemetry.isEmpty, context.downloadManager.isNetworkConnected() else { return }
        let events = pendingTelemetry
        pendingTelemetry.removeAll()
        _ = try? await context.workRepository.sendTelemetry(
            workID: workID,
            request: InkTelemetryBatchRequest(events: events, readingMode: readingMode)
        )
    }
}
