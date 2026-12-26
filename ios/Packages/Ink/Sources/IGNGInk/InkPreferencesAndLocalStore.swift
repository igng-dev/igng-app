import Foundation
import IGNGCore
import Observation

// MARK: - Clock Calibrator

public final class InkClockCalibrator: @unchecked Sendable {
    public enum Confidence: String, Sendable {
        case high = "HIGH"
        case medium = "MEDIUM"
        case untrusted = "UNTRUSTED"
    }

    private let lock = NSLock()
    private var offsetMs: Int64 = 0
    private var calibrated = false

    public init() {}

    public func observe(serverTimeMs: Int64?, localNowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)) {
        guard let serverTimeMs, serverTimeMs > 0 else { return }
        lock.withLock {
            offsetMs = serverTimeMs - localNowMs
            calibrated = true
        }
    }

    public func observe(serverISO: String?, localNowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)) {
        guard let date = IgngFormatters.parseDate(serverISO) else { return }
        observe(serverTimeMs: Int64(date.timeIntervalSince1970 * 1000), localNowMs: localNowMs)
    }

    public func timing(localNowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)) -> InkReadingSyncTimingRequest {
        let (delta, hasSample) = lock.withLock { (offsetMs, calibrated) }
        let confidence: Confidence
        if !hasSample {
            confidence = .medium
        } else if abs(delta) > 86_400_000 {
            confidence = .untrusted
        } else {
            confidence = .high
        }
        return InkReadingSyncTimingRequest(
            calibratedAtMs: localNowMs + (hasSample ? delta : 0),
            clockConfidence: confidence.rawValue
        )
    }
}

// MARK: - Reader & View Preferences

public enum InkReaderThemeID: String, Codable, CaseIterable, Identifiable, Sendable {
    case sepia
    case paper
    case warm
    case green
    case mist
    case night

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .sepia: return "羊皮纸"
        case .paper: return "素白"
        case .warm: return "暖棕"
        case .green: return "护眼绿"
        case .mist: return "青灰"
        case .night: return "深色"
        }
    }

    public var isDark: Bool { self == .night }

    public var bgHex: UInt32 {
        switch self {
        case .sepia: return 0xFFF4ECD8
        case .paper: return 0xFFFAFAF8
        case .warm: return 0xFFEADBC0
        case .green: return 0xFFC7EDCC
        case .mist: return 0xFFE6E9ED
        case .night: return 0xFF121417
        }
    }

    public var surfaceHex: UInt32 {
        switch self {
        case .sepia: return 0xFFEAE0C8
        case .paper: return 0xFFEFEFED
        case .warm: return 0xFFDFCEAF
        case .green: return 0xFFB5DFBB
        case .mist: return 0xFFD8DDE3
        case .night: return 0xFF1C2026
        }
    }

    public var inkHex: UInt32 {
        switch self {
        case .sepia: return 0xFF33291E
        case .paper: return 0xFF222429
        case .warm: return 0xFF3D2C1E
        case .green: return 0xFF213826
        case .mist: return 0xFF262B32
        case .night: return 0xFFC5CBD3
        }
    }

    public var mutedHex: UInt32 {
        switch self {
        case .sepia: return 0xFF786652
        case .paper: return 0xFF6D727A
        case .warm: return 0xFF785F47
        case .green: return 0xFF4B6B51
        case .mist: return 0xFF616973
        case .night: return 0xFF7B838E
        }
    }

    public var accentHex: UInt32 {
        switch self {
        case .sepia: return 0xFFA85D2C
        case .paper: return 0xFF2D5D9F
        case .warm: return 0xFF9A4B20
        case .green: return 0xFF236B3B
        case .mist: return 0xFF355D8C
        case .night: return 0xFFD9935B
        }
    }
}

public enum InkReaderThemeMode: String, Codable, CaseIterable, Identifiable, Sendable {
    case auto
    case day
    case night

    public var id: String { rawValue }
    public var label: String {
        switch self {
        case .auto: return "自动"
        case .day: return "日间"
        case .night: return "夜间"
        }
    }
}

public enum InkReaderFontID: String, Codable, CaseIterable, Identifiable, Sendable {
    case serif
    case sans
    case kai
    case mono

    public var id: String { rawValue }
    public var label: String {
        switch self {
        case .serif: return "宋体"
        case .sans: return "黑体"
        case .kai: return "楷体"
        case .mono: return "等宽"
        }
    }
}

public enum InkNovelFlipMode: String, Codable, CaseIterable, Identifiable, Sendable {
    case curl
    case slide
    case instant
    case scroll

    public var id: String { rawValue }
    public var label: String {
        switch self {
        case .curl: return "仿真"
        case .slide: return "平移"
        case .instant: return "无动画"
        case .scroll: return "上下滚"
        }
    }
}

public enum InkComicReadMode: String, Codable, CaseIterable, Identifiable, Sendable {
    case scroll = "scroll"
    case pageLTR = "page_ltr"
    case pageRTL = "page_rtl"

    public var id: String { rawValue }
    public var label: String {
        switch self {
        case .scroll: return "条漫下拉"
        case .pageLTR: return "单页 · 左→右"
        case .pageRTL: return "日漫 · 右→左"
        }
    }
}

public enum InkViewMode: String, Codable, CaseIterable, Identifiable, Sendable {
    case grid
    case list

    public var id: String { rawValue }
    public var label: String {
        switch self {
        case .grid: return "网格"
        case .list: return "列表"
        }
    }
}

public struct InkReaderPreferences: Codable, Equatable, Sendable {
    public var shelfViewMode: InkViewMode
    public var exploreViewMode: InkViewMode
    public var defaultExploreSort: String
    public var readerThemeMode: InkReaderThemeMode
    public var readerThemeID: InkReaderThemeID
    public var lastDayThemeID: InkReaderThemeID
    public var fontSizePt: Double
    public var fontID: InkReaderFontID
    public var lineHeightMultiplier: Double
    public var paragraphGapPt: Double
    public var horizontalMarginPt: Double
    public var firstLineIndent: Bool
    public var uniformTextColor: Bool
    public var showParagraphComments: Bool
    public var novelFlipMode: InkNovelFlipMode
    public var comicReadMode: InkComicReadMode
    public var leftHandTapMode: Bool
    public var keepScreenAwake: Bool
    public var hideStatusBarInReader: Bool
    public var followSystemBrightness: Bool
    public var customBrightness: Double
    public var downloadWifiOnly: Bool

    public init(
        shelfViewMode: InkViewMode = .grid,
        exploreViewMode: InkViewMode = .grid,
        defaultExploreSort: String = "updated",
        readerThemeMode: InkReaderThemeMode = .auto,
        readerThemeID: InkReaderThemeID = .sepia,
        lastDayThemeID: InkReaderThemeID = .sepia,
        fontSizePt: Double = 19.0,
        fontID: InkReaderFontID = .serif,
        lineHeightMultiplier: Double = 1.85,
        paragraphGapPt: Double = 14.0,
        horizontalMarginPt: Double = 22.0,
        firstLineIndent: Bool = true,
        uniformTextColor: Bool = false,
        showParagraphComments: Bool = true,
        novelFlipMode: InkNovelFlipMode = .curl,
        comicReadMode: InkComicReadMode = .scroll,
        leftHandTapMode: Bool = false,
        keepScreenAwake: Bool = false,
        hideStatusBarInReader: Bool = false,
        followSystemBrightness: Bool = true,
        customBrightness: Double = 0.75,
        downloadWifiOnly: Bool = true
    ) {
        self.shelfViewMode = shelfViewMode
        self.exploreViewMode = exploreViewMode
        self.defaultExploreSort = defaultExploreSort
        self.readerThemeMode = readerThemeMode
        self.readerThemeID = readerThemeID
        self.lastDayThemeID = lastDayThemeID
        self.fontSizePt = fontSizePt
        self.fontID = fontID
        self.lineHeightMultiplier = lineHeightMultiplier
        self.paragraphGapPt = paragraphGapPt
        self.horizontalMarginPt = horizontalMarginPt
        self.firstLineIndent = firstLineIndent
        self.uniformTextColor = uniformTextColor
        self.showParagraphComments = showParagraphComments
        self.novelFlipMode = novelFlipMode
        self.comicReadMode = comicReadMode
        self.leftHandTapMode = leftHandTapMode
        self.keepScreenAwake = keepScreenAwake
        self.hideStatusBarInReader = hideStatusBarInReader
        self.followSystemBrightness = followSystemBrightness
        self.customBrightness = min(1.0, max(0.05, customBrightness))
        self.downloadWifiOnly = downloadWifiOnly
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.shelfViewMode = try c.decodeIfPresent(InkViewMode.self, forKey: .shelfViewMode) ?? .grid
        self.exploreViewMode = try c.decodeIfPresent(InkViewMode.self, forKey: .exploreViewMode) ?? .grid
        self.defaultExploreSort = try c.decodeIfPresent(String.self, forKey: .defaultExploreSort) ?? "updated"
        self.readerThemeMode = try c.decodeIfPresent(InkReaderThemeMode.self, forKey: .readerThemeMode) ?? .auto
        self.readerThemeID = try c.decodeIfPresent(InkReaderThemeID.self, forKey: .readerThemeID) ?? .sepia
        self.lastDayThemeID = try c.decodeIfPresent(InkReaderThemeID.self, forKey: .lastDayThemeID) ?? .sepia
        self.fontSizePt = try c.decodeIfPresent(Double.self, forKey: .fontSizePt) ?? 19.0
        self.fontID = try c.decodeIfPresent(InkReaderFontID.self, forKey: .fontID) ?? .serif
        self.lineHeightMultiplier = try c.decodeIfPresent(Double.self, forKey: .lineHeightMultiplier) ?? 1.85
        self.paragraphGapPt = try c.decodeIfPresent(Double.self, forKey: .paragraphGapPt) ?? 14.0
        self.horizontalMarginPt = try c.decodeIfPresent(Double.self, forKey: .horizontalMarginPt) ?? 22.0
        self.firstLineIndent = try c.decodeIfPresent(Bool.self, forKey: .firstLineIndent) ?? true
        self.uniformTextColor = try c.decodeIfPresent(Bool.self, forKey: .uniformTextColor) ?? false
        self.showParagraphComments = try c.decodeIfPresent(Bool.self, forKey: .showParagraphComments) ?? true
        self.novelFlipMode = try c.decodeIfPresent(InkNovelFlipMode.self, forKey: .novelFlipMode) ?? .curl
        self.comicReadMode = try c.decodeIfPresent(InkComicReadMode.self, forKey: .comicReadMode) ?? .scroll
        self.leftHandTapMode = try c.decodeIfPresent(Bool.self, forKey: .leftHandTapMode) ?? false
        self.keepScreenAwake = try c.decodeIfPresent(Bool.self, forKey: .keepScreenAwake) ?? false
        self.hideStatusBarInReader = try c.decodeIfPresent(Bool.self, forKey: .hideStatusBarInReader) ?? false
        self.followSystemBrightness = try c.decodeIfPresent(Bool.self, forKey: .followSystemBrightness) ?? true
        self.customBrightness = min(1.0, max(0.05, try c.decodeIfPresent(Double.self, forKey: .customBrightness) ?? 0.75))
        self.downloadWifiOnly = try c.decodeIfPresent(Bool.self, forKey: .downloadWifiOnly) ?? true
    }

    public func resolveReaderTheme(systemDark: Bool) -> InkReaderThemeID {
        switch readerThemeMode {
        case .night:
            return .night
        case .day:
            return readerThemeID.isDark ? lastDayThemeID : readerThemeID
        case .auto:
            return systemDark ? .night : lastDayThemeID
        }
    }
}

// MARK: - Local Reading Progress & Outbox Models

public struct InkLocalChapterDelta: Codable, Equatable, Sendable {
    public var nodeID: String
    public var maxCoverage: Int
    public var activeSeconds: Int
    public var completed: Bool

    public init(nodeID: String, maxCoverage: Int = 0, activeSeconds: Int = 0, completed: Bool = false) {
        self.nodeID = nodeID
        self.maxCoverage = maxCoverage
        self.activeSeconds = activeSeconds
        self.completed = completed
    }
}

struct InkSentProgress: Codable, Equatable, Sendable {
    let timestamp: Int64
    let opID: String?
    let mutation: Int64
    let locator: InkCanonicalLocatorDTO?
    let activeMs: Int64
    let turns: Int
    let chapters: [InkLocalChapterDelta]

    init(_ record: InkLocalReadRecord, locator: InkCanonicalLocatorDTO? = nil) {
        timestamp = record.updatedAtMs
        opID = record.pendingOpID
        mutation = record.mutationSeq
        self.locator = locator ?? record.toCanonicalLocator()
        activeMs = record.localActiveMs
        turns = record.localPageTurns
        chapters = record.chapterDeltas
    }
}

public struct InkLocalReadRecord: Codable, Equatable, Identifiable, Sendable {
    public var workID: Int
    public var title: String
    public var type: String
    public var coverURL: String?
    public var authorName: String?
    public var nodeID: String?
    public var episodeNodeID: String?
    public var nodeTitle: String?
    public var nodeIndex: Int?
    public var nodeTotal: Int?
    public var blockID: String?
    public var offset: Double
    public var seconds: Int
    public var updatedAtMs: Int64
    public var pendingSync: Bool
    public var editionVersion: Int
    public var readingEpoch: Int
    public var baseCursorSeq: Int64
    public var knownServerCursorSeq: Int64
    public var mutationSeq: Int64
    public var charOffset: Int
    public var pageIndex: Int?
    public var textQuotePrefix: String?
    public var textQuoteExact: String?
    public var chapterProgress: Double
    public var bookProgress: Double
    public var baseLocator: InkCanonicalLocatorDTO?
    public var furthestLocator: InkCanonicalLocatorDTO?
    public var localChanged: Bool
    public var localIntent: String
    public var localActiveMs: Int64
    public var localPageTurns: Int
    public var chapterDeltas: [InkLocalChapterDelta]
    public var pendingOpID: String?
    var sentProgress: InkSentProgress?
    var acknowledgedAtMs: Int64?
    public var conflictPending: Bool
    public var pendingConflict: InkReadingConflictDTO?

    public var id: Int { workID }

    public var effectiveEpisodeNodeID: String? {
        episodeNodeID?.nilIfBlank ?? nodeID?.nilIfBlank
    }

    public func toCanonicalLocator() -> InkCanonicalLocatorDTO? {
        guard let nid = nodeID?.nilIfBlank else { return nil }
        let isComic = type == "GALLERY"
        let ep = effectiveEpisodeNodeID ?? nid
        if isComic {
            return InkCanonicalLocatorDTO(
                schema: 2,
                kind: "comic",
                nodeID: nid,
                episodeID: ep,
                pageID: nid,
                pageIndex: pageIndex,
                pageFraction: min(1.0, max(0.0, offset)),
                chapterProgress: min(1.0, max(0.0, chapterProgress)),
                bookProgress: min(1.0, max(0.0, bookProgress))
            )
        } else {
            let quote: InkTextQuoteDTO?
            if !(textQuotePrefix?.nilIfBlank == nil && textQuoteExact?.nilIfBlank == nil) {
                quote = InkTextQuoteDTO(prefix: textQuotePrefix ?? "", exact: textQuoteExact ?? "")
            } else {
                quote = nil
            }
            return InkCanonicalLocatorDTO(
                schema: 2,
                kind: "novel",
                nodeID: nid,
                blockID: blockID?.nilIfBlank,
                charOffset: max(0, charOffset),
                blockFraction: min(1.0, max(0.0, offset)),
                textQuote: quote,
                chapterProgress: min(1.0, max(0.0, chapterProgress)),
                bookProgress: min(1.0, max(0.0, bookProgress))
            )
        }
    }

    public init(
        workID: Int,
        title: String,
        type: String = "MANUSCRIPT",
        coverURL: String? = nil,
        authorName: String? = nil,
        nodeID: String? = nil,
        episodeNodeID: String? = nil,
        nodeTitle: String? = nil,
        nodeIndex: Int? = nil,
        nodeTotal: Int? = nil,
        blockID: String? = nil,
        offset: Double = 0.0,
        seconds: Int = 0,
        updatedAtMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        pendingSync: Bool = false,
        editionVersion: Int = 0,
        readingEpoch: Int = 1,
        baseCursorSeq: Int64 = 0,
        knownServerCursorSeq: Int64 = 0,
        mutationSeq: Int64 = 0,
        charOffset: Int = 0,
        pageIndex: Int? = nil,
        textQuotePrefix: String? = nil,
        textQuoteExact: String? = nil,
        chapterProgress: Double = 0.0,
        bookProgress: Double = 0.0,
        baseLocator: InkCanonicalLocatorDTO? = nil,
        furthestLocator: InkCanonicalLocatorDTO? = nil,
        localChanged: Bool = false,
        localIntent: String = "LINEAR_READ",
        localActiveMs: Int64 = 0,
        localPageTurns: Int = 0,
        chapterDeltas: [InkLocalChapterDelta] = [],
        pendingOpID: String? = nil,
        conflictPending: Bool = false,
        pendingConflict: InkReadingConflictDTO? = nil
    ) {
        self.workID = workID
        self.title = title
        self.type = type
        self.coverURL = coverURL
        self.authorName = authorName
        self.nodeID = nodeID
        self.episodeNodeID = episodeNodeID
        self.nodeTitle = nodeTitle
        self.nodeIndex = nodeIndex
        self.nodeTotal = nodeTotal
        self.blockID = blockID
        self.offset = offset
        self.seconds = seconds
        self.updatedAtMs = updatedAtMs
        self.pendingSync = pendingSync
        self.editionVersion = editionVersion
        self.readingEpoch = readingEpoch
        self.baseCursorSeq = baseCursorSeq
        self.knownServerCursorSeq = knownServerCursorSeq
        self.mutationSeq = mutationSeq
        self.charOffset = charOffset
        self.pageIndex = pageIndex
        self.textQuotePrefix = textQuotePrefix
        self.textQuoteExact = textQuoteExact
        self.chapterProgress = chapterProgress
        self.bookProgress = bookProgress
        self.baseLocator = baseLocator
        self.furthestLocator = furthestLocator
        self.localChanged = localChanged
        self.localIntent = localIntent
        self.localActiveMs = localActiveMs
        self.localPageTurns = localPageTurns
        self.chapterDeltas = chapterDeltas
        self.pendingOpID = pendingOpID
        self.conflictPending = conflictPending
        self.pendingConflict = pendingConflict
    }
}

public struct InkPendingBookmarkDelete: Codable, Equatable, Sendable {
    public let workID: Int
    public let bookmarkID: Int64
    public let createdAtMs: Int64

    public init(workID: Int, bookmarkID: Int64, createdAtMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)) {
        self.workID = workID
        self.bookmarkID = bookmarkID
        self.createdAtMs = createdAtMs
    }
}

// MARK: - Pure Local Progress & Bookmark Merge Logic

public enum InkLocalReadHistoryLogic {
    public static func storageKeyName(userID: Int64?) -> String {
        if let userID, userID > 0 {
            return "local_read_history_u\(userID)_v1"
        }
        return "local_read_history_v1"
    }

    public static func mergeRecord(
        existing: [InkLocalReadRecord],
        record: InkLocalReadRecord,
        secondsDelta: Int = 0,
        nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        maxEntries: Int = 60
    ) -> [InkLocalReadRecord] {
        let prev = existing.first { $0.workID == record.workID }
        if let prev, nowMs <= prev.updatedAtMs {
            let extra = max(0, secondsDelta)
            guard extra > 0 else { return existing }
            return existing.map { item in
                guard item.workID == record.workID else { return item }
                var copy = item
                copy.seconds += extra
                return copy
            }
        }
        let nextNodeID = record.nodeID?.nilIfBlank ?? prev?.nodeID
        let sameNode = prev != nil && nextNodeID != nil && prev?.nodeID == nextNodeID
        let nextEpisodeNodeID = record.episodeNodeID?.nilIfBlank
            ?? (sameNode ? prev?.episodeNodeID : nil)
            ?? nextNodeID
        let nextBlockID: String?
        if let bid = record.blockID?.nilIfBlank {
            nextBlockID = bid
        } else if sameNode {
            nextBlockID = prev?.blockID
        } else {
            nextBlockID = nil
        }
        let mergedDeltas = mergeChapterDeltas(prev: prev?.chapterDeltas ?? [], incoming: record.chapterDeltas)
        let mergedFurthest = pickFurthestLocator(prev?.furthestLocator, record.furthestLocator ?? record.toCanonicalLocator())
        let resolvedTitle = record.title.nilIfBlank ?? prev?.title ?? "作品 #\(record.workID)"
        let resolvedType = record.type.nilIfBlank ?? prev?.type ?? "MANUSCRIPT"

        var merged = InkLocalReadRecord(
            workID: record.workID,
            title: resolvedTitle,
            type: resolvedType,
            coverURL: record.coverURL ?? prev?.coverURL,
            authorName: record.authorName ?? prev?.authorName,
            nodeID: nextNodeID,
            episodeNodeID: nextEpisodeNodeID,
            nodeTitle: record.nodeTitle?.nilIfBlank ?? (sameNode ? prev?.nodeTitle : nil),
            nodeIndex: record.nodeIndex ?? (sameNode ? prev?.nodeIndex : nil),
            nodeTotal: record.nodeTotal ?? prev?.nodeTotal,
            blockID: nextBlockID,
            offset: min(1.0, max(0.0, record.offset)),
            seconds: (prev?.seconds ?? 0) + max(0, secondsDelta),
            updatedAtMs: nowMs,
            pendingSync: record.pendingSync,
            editionVersion: record.editionVersion > 0 ? record.editionVersion : (prev?.editionVersion ?? 0),
            readingEpoch: max(record.readingEpoch, prev?.readingEpoch ?? 1),
            baseCursorSeq: max(record.baseCursorSeq, prev?.baseCursorSeq ?? 0),
            knownServerCursorSeq: max(record.knownServerCursorSeq, prev?.knownServerCursorSeq ?? 0),
            mutationSeq: max(record.mutationSeq, prev?.mutationSeq ?? 0),
            charOffset: (record.blockID != nil || record.charOffset > 0 || !sameNode) ? record.charOffset : (prev?.charOffset ?? 0),
            pageIndex: record.pageIndex ?? (sameNode ? prev?.pageIndex : nil),
            textQuotePrefix: record.textQuotePrefix ?? (sameNode ? prev?.textQuotePrefix : nil),
            textQuoteExact: record.textQuoteExact ?? (sameNode ? prev?.textQuoteExact : nil),
            chapterProgress: min(1.0, max(0.0, record.chapterProgress)),
            bookProgress: min(1.0, max(0.0, record.bookProgress)),
            baseLocator: record.baseLocator ?? prev?.baseLocator,
            furthestLocator: mergedFurthest,
            localChanged: record.localChanged || (prev?.localChanged == true && record.pendingSync),
            localIntent: record.localIntent.nilIfBlank ?? prev?.localIntent ?? "LINEAR_READ",
            localActiveMs: (prev?.localActiveMs ?? 0) + max(0, record.localActiveMs),
            localPageTurns: (prev?.localPageTurns ?? 0) + max(0, record.localPageTurns),
            chapterDeltas: mergedDeltas,
            pendingOpID: record.pendingOpID ?? prev?.pendingOpID,
            conflictPending: record.conflictPending,
            pendingConflict: record.conflictPending ? (record.pendingConflict ?? prev?.pendingConflict) : nil
        )
        merged.acknowledgedAtMs = prev?.acknowledgedAtMs
        if let prev, prev.pendingSync {
            merged.sentProgress = prev.sentProgress ?? InkSentProgress(prev)
        }
        let filtered = existing.filter { $0.workID != record.workID }
        return Array(([merged] + filtered).prefix(maxEntries))
    }

    public static func mergeChapterDeltas(
        prev: [InkLocalChapterDelta],
        incoming: [InkLocalChapterDelta]
    ) -> [InkLocalChapterDelta] {
        guard !incoming.isEmpty else { return prev }
        var order: [String] = []
        var byNode: [String: InkLocalChapterDelta] = [:]
        for item in prev where !item.nodeID.isEmpty {
            if byNode[item.nodeID] == nil { order.append(item.nodeID) }
            byNode[item.nodeID] = item
        }
        for item in incoming where !item.nodeID.isEmpty {
            if let cur = byNode[item.nodeID] {
                byNode[item.nodeID] = InkLocalChapterDelta(
                    nodeID: item.nodeID,
                    maxCoverage: max(cur.maxCoverage, item.maxCoverage),
                    activeSeconds: min(3600, cur.activeSeconds + item.activeSeconds),
                    completed: cur.completed || item.completed
                )
            } else {
                order.append(item.nodeID)
                byNode[item.nodeID] = item
            }
        }
        let combined = order.compactMap { byNode[$0] }
        return Array(combined.suffix(60))
    }

    public static func applySyncOutcome(
        existing: [InkLocalReadRecord],
        workID: Int,
        syncedAtMs: Int64,
        response: InkReadingSyncResponseDTO
    ) -> [InkLocalReadRecord] {
        existing.map { item in
            guard item.workID == workID else { return item }
            guard response.workID == 0 || response.workID == workID else { return item }
            if let acknowledged = item.acknowledgedAtMs, acknowledged >= syncedAtMs { return item }
            if let sent = item.sentProgress, sent.timestamp > syncedAtMs { return item }
            var next = item
            let nextKnown = max(item.knownServerCursorSeq, response.cursorSeq)
            switch response.status {
            case "CONFLICT":
                next.knownServerCursorSeq = nextKnown
                next.pendingSync = false
                next.conflictPending = true
                next.pendingConflict = response.conflict
                return next
            case "ACCEPTED", "FAST_FORWARD", "AUTO_MERGED", "HISTORY_CLEARED", "STALE_IGNORED":
                next.acknowledgedAtMs = syncedAtMs
                next.sentProgress = nil
                let newerLocalWrite = item.updatedAtMs > syncedAtMs
                let adopted = response.activeLocator
                if newerLocalWrite {
                    if let sent = item.sentProgress, sent.timestamp == syncedAtMs {
                        next.baseLocator = adopted ?? sent.locator
                        next.localActiveMs = max(0, item.localActiveMs - sent.activeMs)
                        next.localPageTurns = max(0, item.localPageTurns - sent.turns)
                        next.chapterDeltas = item.chapterDeltas.compactMap { delta in
                            guard let old = sent.chapters.first(where: { $0.nodeID == delta.nodeID }) else { return delta }
                            var remaining = delta
                            remaining.activeSeconds = max(0, delta.activeSeconds - old.activeSeconds)
                            if remaining.activeSeconds == 0 && delta.maxCoverage <= old.maxCoverage &&
                                (!delta.completed || old.completed) { return nil }
                            return remaining
                        }
                    }
                    next.baseCursorSeq = max(item.baseCursorSeq, response.cursorSeq)
                    next.knownServerCursorSeq = nextKnown
                    next.readingEpoch = max(item.readingEpoch, response.readingEpoch)
                    next.furthestLocator = pickFurthestLocator(item.furthestLocator, response.furthestLocator)
                    return next
                } else {
                    if let adopted {
                        next.nodeID = adopted.kind == "comic" ? (adopted.pageID ?? adopted.nodeID) : adopted.nodeID
                        next.episodeNodeID = adopted.effectiveEpisodeID
                        next.blockID = adopted.blockID
                        next.charOffset = adopted.charOffset ?? item.charOffset
                        next.pageIndex = adopted.pageIndex ?? item.pageIndex
                        next.offset = adopted.effectiveOffset
                        next.chapterProgress = adopted.chapterProgress
                        next.bookProgress = adopted.bookProgress
                        next.baseLocator = adopted
                    }
                    next.baseLocator = adopted ?? item.sentProgress?.locator ?? item.toCanonicalLocator()
                    next.baseCursorSeq = response.cursorSeq
                    next.knownServerCursorSeq = nextKnown
                    next.readingEpoch = response.readingEpoch
                    next.furthestLocator = response.furthestLocator ?? item.furthestLocator
                    next.pendingSync = false
                    next.localChanged = false
                    next.localActiveMs = 0
                    next.localPageTurns = 0
                    next.localIntent = "LINEAR_READ"
                    next.chapterDeltas = []
                    next.pendingOpID = nil
                    next.conflictPending = false
                    next.pendingConflict = nil
                    return next
                }
            default:
                return item
            }
        }
    }

    public static func markSynced(
        existing: [InkLocalReadRecord],
        syncedWorkTimestamps: [Int: Int64]
    ) -> [InkLocalReadRecord] {
        guard !syncedWorkTimestamps.isEmpty else { return existing }
        return existing.map { item in
            guard item.pendingSync,
                  let syncedAt = syncedWorkTimestamps[item.workID],
                  item.updatedAtMs <= syncedAt else {
                return item
            }
            var copy = item
            copy.pendingSync = false
            return copy
        }
    }

    private static func pickFurthestLocator(
        _ a: InkCanonicalLocatorDTO?,
        _ b: InkCanonicalLocatorDTO?
    ) -> InkCanonicalLocatorDTO? {
        guard let a else { return b }
        guard let b else { return a }
        return b.bookProgress >= a.bookProgress ? b : a
    }
}

public enum InkOfflineBookmarkLogic {
    public static func scopeKey(forUserID userID: Int64?) -> String {
        if let userID, userID > 0 { return "u\(userID)" }
        return "guest"
    }

    public static func samePosition(_ a: InkBookmarkDTO, _ b: InkBookmarkDTO) -> Bool {
        a.nodeID == b.nodeID &&
            a.blockID == b.blockID &&
            a.charOffset == b.charOffset &&
            a.pageID == b.pageID
    }

    public static func mergeBookmarks(
        cloud: [InkBookmarkDTO],
        pendingLocal: [InkBookmarkDTO],
        pendingDeleteIDs: Set<Int64>
    ) -> [InkBookmarkDTO] {
        let visibleCloud = pendingDeleteIDs.isEmpty
            ? cloud
            : cloud.filter { !pendingDeleteIDs.contains($0.id) }
        let uniqueLocal = pendingLocal.filter { local in
            !visibleCloud.contains { samePosition($0, local) }
        }
        return uniqueLocal + visibleCloud
    }
}

// MARK: - Observable Persistent Local Store

@MainActor
@Observable
public final class InkLocalStore {
    private let defaults: UserDefaults
    private let prefix: String
    private var lastTimestampMs: Int64 = 0
    private var syncingWorkIDs: Set<Int> = []

    public var preferences: InkReaderPreferences {
        didSet { persist(preferences, forKey: key("preferences_v1")) }
    }

    public private(set) var searchHistory: [String]
    public private(set) var revision: Int = 0

    public init(defaults: UserDefaults = .standard, keyPrefix: String = "igng_ink_") {
        self.defaults = defaults
        self.prefix = keyPrefix
        self.preferences = Self.decode(InkReaderPreferences.self, from: defaults, key: "\(keyPrefix)preferences_v1") ?? InkReaderPreferences()
        self.searchHistory = Self.decode([String].self, from: defaults, key: "\(keyPrefix)search_history_v1") ?? []
    }

    private func key(_ suffix: String) -> String { "\(prefix)\(suffix)" }

    public func nextTimestampMs() -> Int64 {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        lastTimestampMs = max(lastTimestampMs + 1, now)
        return lastTimestampMs
    }

    public func updatePreferences(_ mutate: (inout InkReaderPreferences) -> Void) {
        var copy = preferences
        mutate(&copy)
        preferences = copy
    }

    // MARK: Search History

    public func recordSearchQuery(_ query: String) {
        let clean = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        let filtered = searchHistory.filter { $0.caseInsensitiveCompare(clean) != .orderedSame }
        searchHistory = Array(([clean] + filtered).prefix(12))
        persist(searchHistory, forKey: key("search_history_v1"))
    }

    public func clearSearchHistory() {
        searchHistory = []
        defaults.removeObject(forKey: key("search_history_v1"))
    }

    // MARK: Spoilers & Limited Confirmations

    public func showSpoilers(workID: Int) -> Bool {
        let map = Self.decode([String: Bool].self, from: defaults, key: key("spoiler_works_v1")) ?? [:]
        return map["\(workID)"] == true
    }

    public func setShowSpoilers(workID: Int, show: Bool) {
        var map = Self.decode([String: Bool].self, from: defaults, key: key("spoiler_works_v1")) ?? [:]
        map["\(workID)"] = show
        persist(map, forKey: key("spoiler_works_v1"))
        revision += 1
    }

    public func isLimitedConfirmed(workID: Int, nodeID: String) -> Bool {
        let set = Self.decode(Set<String>.self, from: defaults, key: key("limited_confirmed_v1")) ?? []
        return set.contains("\(workID):\(nodeID)")
    }

    public func confirmLimitedChapter(workID: Int, nodeID: String) {
        var set = Self.decode(Set<String>.self, from: defaults, key: key("limited_confirmed_v1")) ?? []
        set.insert("\(workID):\(nodeID)")
        persist(set, forKey: key("limited_confirmed_v1"))
        revision += 1
    }

    // MARK: Local Reading History & Progress Outbox

    public func localReadHistory(userID: Int64?) -> [InkLocalReadRecord] {
        _ = revision
        let storageKey = key(InkLocalReadHistoryLogic.storageKeyName(userID: userID))
        let list = Self.decode([InkLocalReadRecord].self, from: defaults, key: storageKey) ?? []
        return list.sorted { $0.updatedAtMs > $1.updatedAtMs }
    }

    public func saveLocalReadProgress(
        _ record: InkLocalReadRecord,
        secondsDelta: Int = 0,
        userID: Int64? = nil,
        nowMs: Int64? = nil
    ) {
        let ts = nowMs ?? nextTimestampMs()
        let storageKey = key(InkLocalReadHistoryLogic.storageKeyName(userID: userID))
        let existing = Self.decode([InkLocalReadRecord].self, from: defaults, key: storageKey) ?? []
        let next = InkLocalReadHistoryLogic.mergeRecord(
            existing: existing,
            record: record,
            secondsDelta: secondsDelta,
            nowMs: ts
        )
        if next != existing {
            persist(next, forKey: storageKey)
            revision += 1
        }
    }

    /// Freeze the exact outbox payload before suspending for a single or batch POST.
    func beginProgressSync(
        _ record: InkLocalReadRecord, userID: Int64, opID: String? = nil, locator: InkCanonicalLocatorDTO? = nil
    ) -> Bool {
        let storageKey = key(InkLocalReadHistoryLogic.storageKeyName(userID: userID))
        var history = localReadHistory(userID: userID)
        guard let i = history.firstIndex(where: { $0.workID == record.workID }),
              history[i].pendingSync, history[i].updatedAtMs == record.updatedAtMs,
              history[i].mutationSeq == record.mutationSeq, history[i].pendingOpID == record.pendingOpID else { return false }
        guard syncingWorkIDs.insert(record.workID).inserted else { return false }
        history[i].pendingOpID = record.pendingOpID ?? opID
        history[i].localActiveMs = record.localActiveMs
        history[i].sentProgress = InkSentProgress(history[i], locator: locator)
        persist(history, forKey: storageKey)
        return true
    }

    func finishProgressSync(workID: Int) {
        syncingWorkIDs.remove(workID)
    }

    public func applyServerSyncOutcome(
        workID: Int,
        syncedAtMs: Int64,
        response: InkReadingSyncResponseDTO,
        userID: Int64?
    ) {
        let storageKey = key(InkLocalReadHistoryLogic.storageKeyName(userID: userID))
        let existing = Self.decode([InkLocalReadRecord].self, from: defaults, key: storageKey) ?? []
        let next = InkLocalReadHistoryLogic.applySyncOutcome(
            existing: existing,
            workID: workID,
            syncedAtMs: syncedAtMs,
            response: response
        )
        if next != existing {
            persist(next, forKey: storageKey)
            revision += 1
        }
    }

    public func updateLocalSyncBaseline(
        workID: Int,
        userID: Int64?,
        cursorSeq: Int64,
        readingEpoch: Int,
        activeLocator: InkCanonicalLocatorDTO?,
        furthestLocator: InkCanonicalLocatorDTO?,
        clearConflict: Bool = false
    ) {
        let storageKey = key(InkLocalReadHistoryLogic.storageKeyName(userID: userID))
        let existing = Self.decode([InkLocalReadRecord].self, from: defaults, key: storageKey) ?? []
        let next = existing.map { item -> InkLocalReadRecord in
            guard item.workID == workID else { return item }
            var copy = item
            copy.baseCursorSeq = max(item.baseCursorSeq, cursorSeq)
            copy.knownServerCursorSeq = max(item.knownServerCursorSeq, cursorSeq)
            copy.readingEpoch = readingEpoch
            if let activeLocator { copy.baseLocator = activeLocator }
            if let furthestLocator { copy.furthestLocator = furthestLocator }
            if clearConflict {
                copy.conflictPending = false
                copy.pendingConflict = nil
            }
            return copy
        }
        if next != existing {
            persist(next, forKey: storageKey)
            revision += 1
        }
    }

    public func markLocalReadRecordsSynced(_ syncedTimestamps: [Int: Int64], userID: Int64?) {
        guard !syncedTimestamps.isEmpty else { return }
        let storageKey = key(InkLocalReadHistoryLogic.storageKeyName(userID: userID))
        let existing = Self.decode([InkLocalReadRecord].self, from: defaults, key: storageKey) ?? []
        let next = InkLocalReadHistoryLogic.markSynced(existing: existing, syncedWorkTimestamps: syncedTimestamps)
        if next != existing {
            persist(next, forKey: storageKey)
            revision += 1
        }
    }

    public func removeLocalReadRecord(workID: Int, userID: Int64?) {
        let storageKey = key(InkLocalReadHistoryLogic.storageKeyName(userID: userID))
        let existing = Self.decode([InkLocalReadRecord].self, from: defaults, key: storageKey) ?? []
        let next = existing.filter { $0.workID != workID }
        persist(next, forKey: storageKey)
        revision += 1
    }

    public func clearLocalReadHistory(userID: Int64?) {
        let storageKey = key(InkLocalReadHistoryLogic.storageKeyName(userID: userID))
        defaults.removeObject(forKey: storageKey)
        revision += 1
    }

    // MARK: Local & Pending Bookmarks

    public func localBookmarks(scopeKey: String, workID: Int) -> [InkBookmarkDTO] {
        _ = revision
        let map = Self.decode([String: [InkBookmarkDTO]].self, from: defaults, key: key("local_bookmarks_v1")) ?? [:]
        return map["\(scopeKey):\(workID)"] ?? []
    }

    public func snapshotLocalBookmarks(scopeKey: String, workIDFilter: Int? = nil) -> [InkBookmarkDTO] {
        let map = Self.decode([String: [InkBookmarkDTO]].self, from: defaults, key: key("local_bookmarks_v1")) ?? [:]
        let prefix = "\(scopeKey):"
        var out: [InkBookmarkDTO] = []
        for (bucket, list) in map where bucket.hasPrefix(prefix) {
            let wid = Int(bucket.dropFirst(prefix.count))
            if let workIDFilter, wid != workIDFilter { continue }
            out.append(contentsOf: list)
        }
        return out
    }

    @discardableResult
    public func saveLocalBookmark(scopeKey: String, bookmark: InkBookmarkDTO) -> InkBookmarkDTO {
        let nowISO = ISO8601DateFormatter().string(from: Date())
        var map = Self.decode([String: [InkBookmarkDTO]].self, from: defaults, key: key("local_bookmarks_v1")) ?? [:]
        let bucket = "\(scopeKey):\(bookmark.workID)"
        let current = map[bucket] ?? []
        let nextItem: InkBookmarkDTO
        if let existing = current.first(where: { InkOfflineBookmarkLogic.samePosition($0, bookmark) }) {
            var copy = existing
            copy.pageIndex = bookmark.pageIndex
            copy.progressRatio = bookmark.progressRatio
            if !bookmark.chapterTitle.isEmpty { copy.chapterTitle = bookmark.chapterTitle }
            if !bookmark.excerpt.isEmpty { copy.excerpt = bookmark.excerpt }
            copy.updatedAt = nowISO
            copy.localOnly = true
            nextItem = copy
        } else {
            var copy = bookmark
            if copy.id == 0 {
                copy.id = -nextTimestampMs()
            }
            if copy.createdAt == nil { copy.createdAt = nowISO }
            copy.updatedAt = nowISO
            copy.localOnly = true
            nextItem = copy
        }
        map[bucket] = Array(([nextItem] + current.filter { $0.id != nextItem.id }).prefix(200))
        persist(map, forKey: key("local_bookmarks_v1"))
        revision += 1
        return nextItem
    }

    public func removeLocalBookmark(scopeKey: String, workID: Int, bookmarkID: Int64) {
        var map = Self.decode([String: [InkBookmarkDTO]].self, from: defaults, key: key("local_bookmarks_v1")) ?? [:]
        let bucket = "\(scopeKey):\(workID)"
        let next = (map[bucket] ?? []).filter { $0.id != bookmarkID }
        if next.isEmpty {
            map.removeValue(forKey: bucket)
        } else {
            map[bucket] = next
        }
        persist(map, forKey: key("local_bookmarks_v1"))
        revision += 1
    }

    public func pendingBookmarkDeleteIDs(scopeKey: String, workID: Int) -> Set<Int64> {
        _ = revision
        let map = Self.decode([String: [InkPendingBookmarkDelete]].self, from: defaults, key: key("pending_bookmark_deletes_v1")) ?? [:]
        let items = (map[scopeKey] ?? []).filter { $0.workID == workID }.map(\.bookmarkID)
        return Set(items)
    }

    public func snapshotPendingBookmarkDeletes(scopeKey: String, workIDFilter: Int? = nil) -> [InkPendingBookmarkDelete] {
        let map = Self.decode([String: [InkPendingBookmarkDelete]].self, from: defaults, key: key("pending_bookmark_deletes_v1")) ?? [:]
        let items = map[scopeKey] ?? []
        guard let workIDFilter else { return items }
        return items.filter { $0.workID == workIDFilter }
    }

    public func addPendingBookmarkDelete(scopeKey: String, workID: Int, bookmarkID: Int64) {
        var map = Self.decode([String: [InkPendingBookmarkDelete]].self, from: defaults, key: key("pending_bookmark_deletes_v1")) ?? [:]
        var list = map[scopeKey] ?? []
        if !list.contains(where: { $0.workID == workID && $0.bookmarkID == bookmarkID }) {
            list.append(InkPendingBookmarkDelete(workID: workID, bookmarkID: bookmarkID))
            map[scopeKey] = list
            persist(map, forKey: key("pending_bookmark_deletes_v1"))
            revision += 1
        }
    }

    public func removePendingBookmarkDelete(scopeKey: String, workID: Int, bookmarkID: Int64) {
        var map = Self.decode([String: [InkPendingBookmarkDelete]].self, from: defaults, key: key("pending_bookmark_deletes_v1")) ?? [:]
        let next = (map[scopeKey] ?? []).filter { !($0.workID == workID && $0.bookmarkID == bookmarkID) }
        if next.isEmpty {
            map.removeValue(forKey: scopeKey)
        } else {
            map[scopeKey] = next
        }
        persist(map, forKey: key("pending_bookmark_deletes_v1"))
        revision += 1
    }

    private func persist<T: Encodable>(_ value: T, forKey storageKey: String) {
        if let data = try? IgngJSON.makeEncoder().encode(value) {
            defaults.set(data, forKey: storageKey)
        }
    }

    private static func decode<T: Decodable>(_ type: T.Type, from defaults: UserDefaults, key: String) -> T? {
        guard let data = defaults.data(forKey: key) else { return nil }
        return try? IgngJSON.makeDecoder().decode(type, from: data)
    }
}
