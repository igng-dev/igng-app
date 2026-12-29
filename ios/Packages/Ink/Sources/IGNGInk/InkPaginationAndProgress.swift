import CoreGraphics
import CoreText
import Foundation
import IGNGCore

// MARK: - Linear Book-Wide Reading Progress Index

public struct BookProgressSnapshot: Equatable, Sendable {
    public let percent: Double
    public let percentText: String
    public let inSequence: Bool

    public init(percent: Double, percentText: String, inSequence: Bool) {
        self.percent = percent
        self.percentText = percentText
        self.inSequence = inSequence
    }
}

public struct BookProgressIndex: Equatable, Sendable {
    public let nodeCount: Int
    private let indexByNodeID: [String: Int]
    private let weights: [Int64]
    private let prefixWeights: [Int64]

    public var totalWeight: Int64 { prefixWeights.last ?? 0 }

    public static let empty = BookProgressIndex(
        nodeCount: 0,
        indexByNodeID: [:],
        weights: [],
        prefixWeights: [0]
    )

    public static func fromWork(_ work: InkWorkDetailDTO?) -> BookProgressIndex {
        guard let work else { return .empty }
        return fromNodes(
            allNodes: work.nodes,
            readableNodes: work.readableDirectoryNodes(),
            isGallery: work.isGallery
        )
    }

    public static func fromNodes(
        allNodes: [InkDirectoryNodeDTO],
        readableNodes: [InkDirectoryNodeDTO],
        isGallery: Bool
    ) -> BookProgressIndex {
        guard !readableNodes.isEmpty else { return .empty }
        let count = readableNodes.count
        var raw = Array(repeating: 0, count: count)
        var hasPositiveWeight = false

        if !isGallery {
            for i in 0..<count {
                let chars = max(0, readableNodes[i].chars ?? 0)
                raw[i] = chars
                if chars > 0 { hasPositiveWeight = true }
            }
        } else {
            var childCounts: [String: Int] = [:]
            for node in allNodes where node.space == "BODY" && node.kind == "IMAGE" {
                if let parent = node.parentID?.nilIfBlank {
                    childCounts[parent, default: 0] += 1
                }
            }
            for i in 0..<count {
                let node = readableNodes[i]
                let explicit = max(0, node.imageCount ?? 0)
                let resolved = explicit > 0 ? explicit : (childCounts[node.id] ?? 0)
                raw[i] = resolved
                if resolved > 0 { hasPositiveWeight = true }
            }
        }

        var weights = Array(repeating: Int64(0), count: count)
        var prefix = Array(repeating: Int64(0), count: count + 1)
        var indexByID: [String: Int] = [:]

        for i in 0..<count {
            let w = hasPositiveWeight ? Int64(max(1, raw[i])) : Int64(1)
            weights[i] = w
            prefix[i + 1] = prefix[i] + w
            let id = readableNodes[i].id
            if !id.isEmpty && indexByID[id] == nil {
                indexByID[id] = i
            }
        }

        return BookProgressIndex(
            nodeCount: count,
            indexByNodeID: indexByID,
            weights: weights,
            prefixWeights: prefix
        )
    }

    public func resolveNodeIndex(nodeID: String?, fallbackIndex: Int = -1) -> Int {
        if let nid = nodeID?.nilIfBlank, let idx = indexByNodeID[nid] {
            return idx
        }
        return (0..<nodeCount).contains(fallbackIndex) ? fallbackIndex : -1
    }

    public func compute(
        nodeID: String?,
        chapterIndex: Int,
        chapterRatio: Double,
        atEndOfChapter: Bool,
        hasNextChapter: Bool
    ) -> BookProgressSnapshot {
        let safeRatio = chapterRatio.isFinite ? min(1.0, max(0.0, chapterRatio)) : 0.0
        let resolvedIdx = resolveNodeIndex(nodeID: nodeID, fallbackIndex: chapterIndex)
        if (0..<nodeCount).contains(resolvedIdx) && totalWeight > 0 {
            let prevW = Double(prefixWeights[resolvedIdx])
            let curW = Double(weights[resolvedIdx])
            let rawPct = ((prevW + curW * safeRatio) / Double(totalWeight)) * 100.0
            let clamped = min(100.0, max(0.0, rawPct))
            let atEndOfBook = !hasNextChapter && resolvedIdx == nodeCount - 1 && atEndOfChapter
            return BookProgressSnapshot(
                percent: atEndOfBook ? 100.0 : clamped,
                percentText: Self.formatBookPercent(clamped, atEndOfBook: atEndOfBook),
                inSequence: true
            )
        }
        let clamped = min(100.0, max(0.0, safeRatio * 100.0))
        let atEndFallback = !hasNextChapter && atEndOfChapter && clamped >= 99.5
        return BookProgressSnapshot(
            percent: atEndFallback ? 100.0 : clamped,
            percentText: Self.formatBookPercent(clamped, atEndOfBook: atEndFallback),
            inSequence: false
        )
    }

    public func computePagedNovel(
        nodeID: String?,
        chapterIndex: Int,
        pageIndex: Int,
        pageCount: Int?,
        hasNextChapter: Bool
    ) -> BookProgressSnapshot {
        if let validCount = pageCount, validCount > 0 {
            let clampedPage = min(validCount - 1, max(0, pageIndex))
            let ratio = Double(clampedPage + 1) / Double(validCount)
            return compute(
                nodeID: nodeID,
                chapterIndex: chapterIndex,
                chapterRatio: ratio,
                atEndOfChapter: pageIndex >= validCount - 1,
                hasNextChapter: hasNextChapter
            )
        }
        return compute(
            nodeID: nodeID,
            chapterIndex: chapterIndex,
            chapterRatio: 0.0,
            atEndOfChapter: false,
            hasNextChapter: hasNextChapter
        )
    }

    public func computeComicPage(
        episodeNodeID: String?,
        episodeIndex: Int,
        pageIndex: Int,
        pageCount: Int,
        hasNextEpisode: Bool
    ) -> BookProgressSnapshot {
        let validCount = max(1, pageCount)
        let clampedPage = min(validCount - 1, max(0, pageIndex))
        let ratio = Double(clampedPage + 1) / Double(validCount)
        return compute(
            nodeID: episodeNodeID,
            chapterIndex: episodeIndex,
            chapterRatio: ratio,
            atEndOfChapter: clampedPage >= validCount - 1,
            hasNextChapter: hasNextEpisode
        )
    }

    public func chapterStartPercentText(index: Int) -> String? {
        guard (0..<nodeCount).contains(index), totalWeight > 0 else { return nil }
        let pct = (Double(prefixWeights[index]) / Double(totalWeight)) * 100.0
        return Self.formatBookPercent(min(100.0, max(0.0, pct)), atEndOfBook: false)
    }

    public static func formatBookPercent(_ percent: Double, atEndOfBook: Bool) -> String {
        let safe = percent.isFinite ? min(100.0, max(0.0, percent)) : 0.0
        if atEndOfBook || safe >= 99.95 { return "100%" }
        if safe <= 0.0 { return "0.0%" }
        if safe < 0.1 { return "0.1%" }
        return String(format: "%.1f%%", safe)
    }

    public static func formatNovelPagedFooter(
        snapshot: BookProgressSnapshot,
        pageIndex: Int,
        pageCount: Int?
    ) -> String {
        guard let validCount = pageCount, validCount > 0 else {
            return snapshot.inSequence ? "全书 \(snapshot.percentText)" : ""
        }
        let displayPage = min(validCount - 1, max(0, pageIndex)) + 1
        if snapshot.inSequence {
            return "全书 \(snapshot.percentText) · \(displayPage)/\(validCount)页"
        }
        return "\(displayPage)/\(validCount)页"
    }

    public static func formatNovelScrollFooter(
        snapshot: BookProgressSnapshot,
        chapterIndex: Int,
        totalChapters: Int,
        chapterRatio: Double
    ) -> String {
        if snapshot.inSequence && totalChapters > 0 {
            let displayChapter = min(totalChapters - 1, max(0, chapterIndex)) + 1
            return "全书 \(snapshot.percentText) · 第 \(displayChapter)/\(totalChapters) 章"
        }
        let pct = Int((min(1.0, max(0.0, chapterRatio.isFinite ? chapterRatio : 0.0)) * 100.0).rounded())
        return "本章 \(pct)%"
    }

    public static func formatComicFooter(
        snapshot: BookProgressSnapshot,
        pageIndex: Int,
        pageCount: Int,
        rtl: Bool = false
    ) -> String {
        let validCount = max(1, pageCount)
        let displayPage = min(validCount - 1, max(0, pageIndex)) + 1
        let rtlSuffix = rtl ? " · 日漫" : ""
        if snapshot.inSequence {
            return "全书 \(snapshot.percentText) · \(displayPage)/\(validCount)\(rtlSuffix)"
        }
        return "\(displayPage) / \(validCount)\(rtlSuffix)"
    }
}

// MARK: - Exact Viewport Novel Pagination Engine (CoreText)

public struct NovelPaginationSpec: Hashable, Sendable {
    public let viewportWidthPt: Int
    public let viewportHeightPt: Int
    public let fontSizeTenths: Int
    public let fontID: InkReaderFontID
    public let lineHeightHundredths: Int
    public let paragraphGapPt: Int
    public let horizontalMarginPt: Int
    public let firstLineIndent: Bool
    public let showParagraphComments: Bool

    public init(viewportSize: CGSize, preferences: InkReaderPreferences) {
        self.viewportWidthPt = max(180, Int(viewportSize.width.rounded(.down)))
        self.viewportHeightPt = max(140, Int(viewportSize.height.rounded(.down)))
        self.fontSizeTenths = max(120, min(360, Int((preferences.fontSizePt * 10).rounded())))
        self.fontID = preferences.fontID
        self.lineHeightHundredths = max(125, min(260, Int((preferences.lineHeightMultiplier * 100).rounded())))
        self.paragraphGapPt = max(4, min(36, Int(preferences.paragraphGapPt.rounded())))
        self.horizontalMarginPt = max(12, min(56, (viewportWidthPt - 140) / 2, Int(preferences.horizontalMarginPt.rounded())))
        self.firstLineIndent = preferences.firstLineIndent
        self.showParagraphComments = preferences.showParagraphComments
    }

    public var fontSize: CGFloat { CGFloat(fontSizeTenths) / 10.0 }
    public var lineHeightMultiplier: CGFloat { CGFloat(lineHeightHundredths) / 100.0 }
    public var lineSpacing: CGFloat { max(2.0, fontSize * (lineHeightMultiplier - 1.15)) }
    public var paragraphGap: CGFloat { CGFloat(paragraphGapPt) }
    public var horizontalMargin: CGFloat { CGFloat(horizontalMarginPt) }
    public var contentWidth: CGFloat { max(140, CGFloat(viewportWidthPt) - horizontalMargin * 2) }
    public var contentHeight: CGFloat { CGFloat(viewportHeightPt) }
}

public struct NovelStyledSegment: Equatable, Sendable {
    public let text: String
    public let marks: InkTextMarksDTO?

    public init(text: String, marks: InkTextMarksDTO? = nil) {
        self.text = text
        self.marks = marks
    }
}

public enum NovelPageItem: Equatable, Identifiable, Sendable {
    case chapterTitle(String)
    case textFragment(
        id: String,
        blockID: String,
        style: String?,
        level: Int?,
        segments: [NovelStyledSegment],
        plainText: String,
        startCharOffset: Int,
        endCharOffset: Int,
        blockTotalChars: Int,
        isBlockStart: Bool,
        isBlockEnd: Bool,
        commentCount: Int,
        measuredHeight: CGFloat
    )
    case divider(id: String, blockID: String)
    case image(
        id: String,
        blockID: String,
        mediaID: String,
        resolvedURL: String?,
        caption: String?,
        alt: String?,
        aspectRatio: CGFloat,
        displayHeight: CGFloat
    )
    case essayCard(essay: InkEssaySummaryDTO)

    public var id: String {
        switch self {
        case .chapterTitle(let t): return "title_\(t)"
        case .textFragment(let id, _, _, _, _, _, _, _, _, _, _, _, _): return id
        case .divider(let id, _): return id
        case .image(let id, _, _, _, _, _, _, _): return id
        case .essayCard(let essay): return "essay_\(essay.id)"
        }
    }
}

public struct NovelPageSlice: Equatable, Identifiable, Sendable {
    public let pageIndex: Int
    public let totalPages: Int
    public let nodeID: String
    public let chapterTitle: String
    public let items: [NovelPageItem]
    public let anchorBlockID: String?
    public let anchorCharOffset: Int
    public let blockFraction: Double
    public let chapterProgress: Double
    public let excerpt: String
    public let textQuote: InkTextQuoteDTO?

    public var id: String { "\(nodeID)_p\(pageIndex)_of_\(totalPages)" }
}

public struct NovelPreparedChapter: Equatable, Sendable {
    public let nodeID: String
    public let editionVersion: Int
    public let revisionID: Int
    public let chapterTitle: String
    public let spec: NovelPaginationSpec
    public let pages: [NovelPageSlice]

    public var pageCount: Int { max(1, pages.count) }

    /// Resolves the page index matching a canonical `(blockID, charOffset)` locator, preserving
    /// reading position across font size, theme, margin, flip mode, and rotation changes.
    public func resolvePageIndex(
        blockID: String?,
        charOffset: Int,
        fallbackProgress: Double = 0.0
    ) -> Int {
        guard !pages.isEmpty else { return 0 }
        if let bid = blockID?.nilIfBlank {
            let safeOffset = max(0, charOffset)
            var lastMatchingBlockPage: Int?
            for (idx, page) in pages.enumerated() {
                for item in page.items {
                    switch item {
                    case .textFragment(_, let itemBlockID, _, _, _, _, let start, let end, _, _, _, _, _):
                        guard itemBlockID == bid else { continue }
                        lastMatchingBlockPage = idx
                        // End offsets are exclusive. The next fragment owns the boundary.
                        if safeOffset < end || (start == end && safeOffset == start) {
                            return idx
                        }
                    case .image(_, let itemBlockID, _, _, _, _, _, _),
                         .divider(_, let itemBlockID):
                        if itemBlockID == bid { return idx }
                    default:
                        break
                    }
                }
            }
            if let lastMatchingBlockPage {
                return lastMatchingBlockPage
            }
        }
        if fallbackProgress > 0 {
            let clamped = min(1.0, max(0.0, fallbackProgress))
            let idx = Int((Double(pages.count - 1) * clamped).rounded())
            return min(pages.count - 1, max(0, idx))
        }
        return 0
    }
}

public enum NovelPaginator {
    // STKaiti is optional. Avoid asking the OS to activate an absent font
    // for every page fragment, including when reading offline.
    static let kaiFontName: String = {
        let local = CTFontManagerCopyAvailablePostScriptNames() as? [String] ?? []
        return local.contains("STKaiti") ? "STKaiti" : "PingFangSC-Regular"
    }()

    public static func paginate(
        workID: Int,
        nodeDetail: InkNodeDetailDTO,
        chapterTitle: String,
        spec: NovelPaginationSpec,
        endpoints: InkSiteEndpoints = .production,
        trailingEssays: [InkEssaySummaryDTO] = []
    ) -> NovelPreparedChapter {
        let nodeID = nodeDetail.node.id
        let maxHeight = spec.contentHeight
        let width = spec.contentWidth
        let gap = spec.paragraphGap

        var rawPages: [[NovelPageItem]] = []
        var currentItems: [NovelPageItem] = []
        var usedHeight: CGFloat = 0

        func flushPage() {
            if !currentItems.isEmpty {
                rawPages.append(currentItems)
                currentItems = []
                usedHeight = 0
            }
        }

        func appendItem(_ item: NovelPageItem, height: CGFloat) {
            let spacing = currentItems.isEmpty ? 0 : gap
            if !currentItems.isEmpty && (usedHeight + spacing + height > maxHeight) {
                flushPage()
            }
            let effectiveSpacing = currentItems.isEmpty ? 0 : gap
            currentItems.append(item)
            usedHeight += effectiveSpacing + height
        }

        // Page 0 Chapter Header
        let cleanTitle = chapterTitle.nilIfBlank ?? InkFormatters.displayNodeTitle(nodeDetail.node)
        appendItem(.chapterTitle(cleanTitle), height: titleHeight(cleanTitle, spec: spec))

        // Paginate Body Format v2 blocks
        for (blockIdx, block) in nodeDetail.node.blocks.enumerated() {
            let bid = block.id.nilIfBlank ?? "blk_\(blockIdx)"
            switch block.type {
            case "divider":
                appendItem(.divider(id: "\(bid)_div", blockID: bid), height: 24)

            case "image":
                let mediaID = block.mediaID?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let meta = nodeDetail.mediaMeta[mediaID]
                let ratio = CGFloat(meta?.aspectRatio ?? 1.35)
                let naturalHeight = width / max(0.3, ratio)
                let captionExtra: CGFloat = (block.caption?.nilIfBlank != nil) ? 26 : 0
                let maxImageBox = max(120, maxHeight - captionExtra - 12)
                let imgHeight = min(maxImageBox, min(maxHeight * 0.68, naturalHeight))
                let totalBoxHeight = imgHeight + captionExtra
                let resolvedURL = mediaID.isEmpty ? nil : nodeDetail.resolveMediaURLString(workID: workID, mediaID: mediaID, endpoints: endpoints)
                appendItem(
                    .image(
                        id: "\(bid)_img",
                        blockID: bid,
                        mediaID: mediaID,
                        resolvedURL: resolvedURL,
                        caption: block.caption?.nilIfBlank,
                        alt: block.alt?.nilIfBlank,
                        aspectRatio: ratio,
                        displayHeight: imgHeight
                    ),
                    height: totalBoxHeight
                )

            default:
                let commentCount = spec.showParagraphComments ? (nodeDetail.commentCounts.blocks[bid] ?? 0) : 0
                paginateTextBlock(
                    block: block,
                    blockID: bid,
                    commentCount: commentCount,
                    spec: spec,
                    currentItems: &currentItems,
                    usedHeight: &usedHeight,
                    rawPages: &rawPages
                )
            }
        }

        // Optional trailing chapter/volume essays
        for essay in trailingEssays {
            appendItem(.essayCard(essay: essay), height: min(140, maxHeight * 0.45))
        }

        flushPage()

        if rawPages.isEmpty {
            rawPages.append([.chapterTitle(cleanTitle)])
        }

        let totalPages = rawPages.count
        var slices: [NovelPageSlice] = []
        slices.reserveCapacity(totalPages)

        for (idx, items) in rawPages.enumerated() {
            var anchorBlockID: String?
            var anchorOffset = 0
            var blockFrac = 0.0
            var excerpt = ""
            var quote: InkTextQuoteDTO?

            for item in items {
                switch item {
                case .textFragment(_, let bid, _, _, _, let plain, let start, _, let totalChars, _, _, _, _):
                    if anchorBlockID == nil {
                        anchorBlockID = bid
                        anchorOffset = start
                        blockFrac = totalChars > 0 ? min(1.0, max(0.0, Double(start) / Double(totalChars))) : 0.0
                        let cleanExcerpt = plain.trimmingCharacters(in: .whitespacesAndNewlines)
                        excerpt = String(cleanExcerpt.prefix(42))
                        if !cleanExcerpt.isEmpty {
                            quote = InkTextQuoteDTO(prefix: "", exact: String(cleanExcerpt.prefix(28)))
                        }
                    }
                case .image(_, let bid, _, _, let caption, let alt, _, _):
                    if anchorBlockID == nil {
                        anchorBlockID = bid
                        anchorOffset = 0
                        excerpt = caption ?? alt ?? "插图"
                    }
                case .divider(_, let bid):
                    if anchorBlockID == nil {
                        anchorBlockID = bid
                    }
                default:
                    break
                }
            }

            let progress = Double(idx + 1) / Double(max(1, totalPages))
            slices.append(
                NovelPageSlice(
                    pageIndex: idx,
                    totalPages: totalPages,
                    nodeID: nodeID,
                    chapterTitle: cleanTitle,
                    items: items,
                    anchorBlockID: anchorBlockID,
                    anchorCharOffset: anchorOffset,
                    blockFraction: blockFrac,
                    chapterProgress: progress,
                    excerpt: excerpt.isEmpty ? cleanTitle : excerpt,
                    textQuote: quote
                )
            )
        }

        return NovelPreparedChapter(
            nodeID: nodeID,
            editionVersion: nodeDetail.editionVersion,
            revisionID: nodeDetail.revisionID,
            chapterTitle: cleanTitle,
            spec: spec,
            pages: slices
        )
    }

    private static func paginateTextBlock(
        block: InkBodyBlockDTO,
        blockID: String,
        commentCount: Int,
        spec: NovelPaginationSpec,
        currentItems: inout [NovelPageItem],
        usedHeight: inout CGFloat,
        rawPages: inout [[NovelPageItem]]
    ) {
        let fullPlain = block.plainText()
        let trimmedCheck = fullPlain.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedCheck.isEmpty else { return }

        let isHeading = block.style == "heading"
        let isQuote = block.style == "quote"
        let shouldIndentFirst = spec.firstLineIndent && !isHeading && !isQuote && !fullPlain.hasPrefix("　") && !fullPlain.hasPrefix(" ")
        let effectiveWidth = spec.contentWidth - (isQuote ? 14 : 0)
        let fontScale: CGFloat = isHeading ? ((block.level ?? 2) <= 2 ? 1.20 : 1.10) : 1.0
        let fontSize = spec.fontSize * fontScale
        let lineHeight = ceil(fontSize * spec.lineHeightMultiplier)
        let commentBadgeExtra: CGFloat = commentCount > 0 ? 24 : 0

        let utf16Total = fullPlain.utf16.count
        var cursorUTF16 = 0
        var fragmentCounter = 0

        while cursorUTF16 < utf16Total {
            let spacing = currentItems.isEmpty ? 0 : spec.paragraphGap
            let available = spec.contentHeight - usedHeight - spacing
            if available < lineHeight * 1.15 && !currentItems.isEmpty {
                rawPages.append(currentItems)
                currentItems = []
                usedHeight = 0
                continue
            }

            let isStart = cursorUTF16 == 0
            let prefixIndent = (isStart && shouldIndentFirst) ? "　　" : ""
            let remaining = sliceSegments(runs: block.runs, fromUTF16: cursorUTF16, toUTF16: utf16Total, prependIndent: prefixIndent)
            let ctAttr = attributedText(remaining, size: fontSize, font: spec.fontID, lineSpacing: spec.lineSpacing,
                                        heading: isHeading, quote: isQuote)
            let boxHeight = max(1, available - 6 - commentBadgeExtra)
            let frame = textFrame(ctAttr, size: CGSize(width: effectiveWidth, height: boxHeight))
            let lines = CTFrameGetLines(frame) as? [CTLine] ?? []

            if lines.isEmpty {
                if !currentItems.isEmpty {
                    rawPages.append(currentItems)
                    currentItems = []
                    usedHeight = 0
                    continue
                }
                // Force at least one character progress to guarantee termination
                let step = (fullPlain as NSString).rangeOfComposedCharacterSequence(at: cursorUTF16).length
                let forcedText = substringUTF16(fullPlain, from: cursorUTF16, length: step)
                let nextCursor = cursorUTF16 + step
                let isEnd = nextCursor >= utf16Total
                let segs = sliceSegments(runs: block.runs, fromUTF16: cursorUTF16, toUTF16: nextCursor, prependIndent: prefixIndent)
                currentItems.append(
                    .textFragment(
                        id: "\(blockID)_f\(fragmentCounter)",
                        blockID: blockID,
                        style: block.style,
                        level: block.level,
                        segments: segs,
                        plainText: prefixIndent + forcedText,
                        startCharOffset: cursorUTF16,
                        endCharOffset: nextCursor,
                        blockTotalChars: utf16Total,
                        isBlockStart: isStart,
                        isBlockEnd: isEnd,
                        commentCount: isEnd ? commentCount : 0,
                        measuredHeight: lineHeight + (isEnd ? commentBadgeExtra : 0)
                    )
                )
                usedHeight += lineHeight + (isEnd ? commentBadgeExtra : 0)
                cursorUTF16 = nextCursor
                fragmentCounter += 1
                continue
            }

            let last = CTLineGetStringRange(lines[lines.count - 1])
            let actualConsumedCandidate = last.location + last.length
            // The final line's descent, not the default font's nominal line height,
            // determines how much room mixed scripts and emoji actually need.
            var origins = Array(repeating: CGPoint.zero, count: lines.count)
            CTFrameGetLineOrigins(frame, CFRange(location: 0, length: 0), &origins)
            var descent: CGFloat = 0
            _ = CTLineGetTypographicBounds(lines[lines.count - 1], nil, &descent, nil)
            let measured = min(boxHeight + 6, ceil(boxHeight - origins[lines.count - 1].y + descent) + 4)

            let indentUTF16 = prefixIndent.utf16.count
            let firstLength = (fullPlain as NSString).rangeOfComposedCharacterSequence(at: cursorUTF16).length
            let consumedOriginal = max(firstLength, min(utf16Total - cursorUTF16, actualConsumedCandidate - indentUTF16))
            let nextCursor = cursorUTF16 + consumedOriginal
            let isEnd = nextCursor >= utf16Total
            let slicePlain = prefixIndent + substringUTF16(fullPlain, from: cursorUTF16, length: consumedOriginal)
            let segments = sliceSegments(
                runs: block.runs,
                fromUTF16: cursorUTF16,
                toUTF16: nextCursor,
                prependIndent: prefixIndent
            )
            let itemHeight = measured + (isEnd ? commentBadgeExtra : 0)
            let effectiveSpacing = currentItems.isEmpty ? 0 : spec.paragraphGap

            currentItems.append(
                .textFragment(
                    id: "\(blockID)_f\(fragmentCounter)",
                    blockID: blockID,
                    style: block.style,
                    level: block.level,
                    segments: segments,
                    plainText: slicePlain,
                    startCharOffset: cursorUTF16,
                    endCharOffset: nextCursor,
                    blockTotalChars: utf16Total,
                    isBlockStart: isStart,
                    isBlockEnd: isEnd,
                    commentCount: isEnd ? commentCount : 0,
                    measuredHeight: itemHeight
                )
            )
            usedHeight += effectiveSpacing + itemHeight
            cursorUTF16 = nextCursor
            fragmentCounter += 1

            if !isEnd {
                rawPages.append(currentItems)
                currentItems = []
                usedHeight = 0
            }
        }
    }

    static func titleHeight(_ title: String, spec: NovelPaginationSpec) -> CGFloat {
        let measured = measureSingleBlockHeight(
            text: title, fontSize: spec.fontSize * 1.28, bold: true,
            fontID: spec.fontID, lineSpacing: spec.lineSpacing, width: spec.contentWidth
        )
        return min(spec.contentHeight * 0.45, measured + 12)
    }

    private static func measureSingleBlockHeight(
        text: String,
        fontSize: CGFloat,
        bold: Bool,
        fontID: InkReaderFontID,
        lineSpacing: CGFloat,
        width: CGFloat
    ) -> CGFloat {
        let attr = makeCoreTextAttributedString(
            text: text,
            fontSize: fontSize,
            bold: bold,
            italic: false,
            fontID: fontID,
            lineSpacing: lineSpacing
        )
        let framesetter = CTFramesetterCreateWithAttributedString(attr)
        let suggested = CTFramesetterSuggestFrameSizeWithConstraints(
            framesetter,
            CFRange(location: 0, length: text.utf16.count),
            nil,
            CGSize(width: width, height: 10_000),
            nil
        )
        return ceil(suggested.height) + 4
    }

    static func attributedText(
        _ segments: [NovelStyledSegment], size: CGFloat, font: InkReaderFontID, lineSpacing: CGFloat,
        heading: Bool, quote: Bool, foreground: CGColor? = nil, uniform: Bool = false
    ) -> NSAttributedString {
        let result = NSMutableAttributedString(string: "")
        for segment in segments {
            let marks = segment.marks
            let face = marks?.font.flatMap(InkReaderFontID.init(rawValue:)) ?? font
            let text = makeCoreTextAttributedString(text: segment.text, fontSize: size,
                bold: heading || marks?.bold == true, italic: quote || marks?.italic == true,
                fontID: face, lineSpacing: lineSpacing) as NSAttributedString
            let range = NSRange(location: result.length, length: text.length)
            result.append(text)
            if marks?.underline == true {
                result.addAttribute(.init(kCTUnderlineStyleAttributeName as String), value: 1, range: range)
            }
            if marks?.strike == true {
                result.addAttribute(.init("NSStrikethrough"), value: 1, range: range)
            }
            var ink = foreground
            if !uniform, let raw = marks?.color?.trimmingCharacters(in: CharacterSet(charactersIn: "#")),
               raw.count == 6, let rgb = UInt32(raw, radix: 16) {
                ink = CGColor(red: CGFloat(rgb >> 16) / 255, green: CGFloat((rgb >> 8) & 255) / 255,
                              blue: CGFloat(rgb & 255) / 255, alpha: 1)
            }
            if let ink { result.addAttribute(.init(kCTForegroundColorAttributeName as String), value: ink, range: range) }
        }
        return result
    }

    static func textFrame(_ text: NSAttributedString, size: CGSize) -> CTFrame {
        let path = CGPath(rect: CGRect(origin: .zero, size: size), transform: nil)
        return CTFramesetterCreateFrame(CTFramesetterCreateWithAttributedString(text), CFRange(), path, nil)
    }

    private static func makeCoreTextAttributedString(
        text: String,
        fontSize: CGFloat,
        bold: Bool,
        italic: Bool,
        fontID: InkReaderFontID,
        lineSpacing: CGFloat
    ) -> CFAttributedString {
        let fontName: CFString
        switch fontID {
        case .serif:
            fontName = "Georgia" as CFString
        case .kai:
            fontName = kaiFontName as CFString
        case .mono:
            fontName = "Menlo-Regular" as CFString
        case .sans:
            fontName = ".AppleSystemUIFont" as CFString
        }
        var ctFont = CTFontCreateWithNameAndOptions(fontName, fontSize, nil, .preventAutoActivation)
        var traits: CTFontSymbolicTraits = []
        if bold { traits.insert(.traitBold) }
        if italic { traits.insert(.traitItalic) }
        if !traits.isEmpty,
           let styled = CTFontCreateCopyWithSymbolicTraits(ctFont, fontSize, nil, traits, traits) {
            ctFont = styled
        }

        var spacing = lineSpacing
        var lineBreak = CTLineBreakMode.byWordWrapping
        let paragraphStyle = withUnsafeBytes(of: &spacing) { spacingBytes in
            withUnsafeBytes(of: &lineBreak) { breakBytes in
                let settings = [
                    CTParagraphStyleSetting(spec: .lineSpacingAdjustment, valueSize: spacingBytes.count, value: spacingBytes.baseAddress!),
                    CTParagraphStyleSetting(spec: .lineBreakMode, valueSize: breakBytes.count, value: breakBytes.baseAddress!)
                ]
                return CTParagraphStyleCreate(settings, settings.count)
            }
        }
        let attrs: [NSAttributedString.Key: Any] = [
            NSAttributedString.Key(kCTFontAttributeName as String): ctFont,
            NSAttributedString.Key(kCTParagraphStyleAttributeName as String): paragraphStyle
        ]
        return NSAttributedString(string: text, attributes: attrs) as CFAttributedString
    }

    private static func substringUTF16(_ source: String, from start: Int, length: Int) -> String {
        let ns = source as NSString
        let safeStart = min(ns.length, max(0, start))
        let safeLen = min(ns.length - safeStart, max(0, length))
        guard safeLen > 0 else { return "" }
        let range = ns.rangeOfComposedCharacterSequences(for: NSRange(location: safeStart, length: safeLen))
        return ns.substring(with: range)
    }

    private static func sliceSegments(
        runs: [InkTextRunDTO],
        fromUTF16: Int,
        toUTF16: Int,
        prependIndent: String
    ) -> [NovelStyledSegment] {
        var out: [NovelStyledSegment] = []
        if !prependIndent.isEmpty {
            out.append(NovelStyledSegment(text: prependIndent, marks: nil))
        }
        var offset = 0
        for run in runs {
            let ns = run.text as NSString
            let len = ns.length
            let runStart = offset
            let runEnd = offset + len
            offset = runEnd
            let overlapStart = max(fromUTF16, runStart)
            let overlapEnd = min(toUTF16, runEnd)
            guard overlapEnd > overlapStart else { continue }
            let localStart = overlapStart - runStart
            let localLen = overlapEnd - overlapStart
            let range = ns.rangeOfComposedCharacterSequences(for: NSRange(location: localStart, length: localLen))
            let sub = ns.substring(with: range)
            if !sub.isEmpty {
                out.append(NovelStyledSegment(text: sub, marks: run.marks))
            }
        }
        return out
    }
}

// MARK: - Bounded LRU Novel Pagination Cache

public actor NovelPaginationCache {
    // A warning, a revoked image or an account preference change can replace the
    // resolved URL without changing the chapter revision or pagination settings.
    private struct Illustration: Hashable, Sendable {
        let mediaID: String
        let url: String?
        let aspectRatio: Double?
    }

    private struct CacheKey: Hashable, Sendable {
        let workID: Int
        let nodeID: String
        let editionVersion: Int
        let revisionID: Int
        let spec: NovelPaginationSpec
        let essayIDs: [Int]
        let illustrations: [Illustration]
    }

    private var entries: [CacheKey: NovelPreparedChapter] = [:]
    private var order: [CacheKey] = []
    private let capacity: Int

    public init(capacity: Int = 6) {
        self.capacity = max(2, capacity)
    }

    public func prepare(
        workID: Int,
        nodeDetail: InkNodeDetailDTO,
        chapterTitle: String,
        spec: NovelPaginationSpec,
        endpoints: InkSiteEndpoints = .production,
        trailingEssays: [InkEssaySummaryDTO] = []
    ) -> NovelPreparedChapter {
        let key = CacheKey(
            workID: workID,
            nodeID: nodeDetail.node.id,
            editionVersion: nodeDetail.editionVersion,
            revisionID: nodeDetail.revisionID,
            spec: spec,
            essayIDs: trailingEssays.map(\.id),
            illustrations: nodeDetail.node.blocks.compactMap { block in
                guard block.type == "image" else { return nil }
                let mediaID = block.mediaID?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                return Illustration(
                    mediaID: mediaID,
                    url: nodeDetail.resolveMediaURLString(workID: workID, mediaID: mediaID, endpoints: endpoints),
                    aspectRatio: nodeDetail.mediaMeta[mediaID]?.aspectRatio
                )
            }
        )
        if let cached = entries[key] {
            order.removeAll { $0 == key }
            order.append(key)
            return cached
        }
        let prepared = NovelPaginator.paginate(
            workID: workID,
            nodeDetail: nodeDetail,
            chapterTitle: chapterTitle,
            spec: spec,
            endpoints: endpoints,
            trailingEssays: trailingEssays
        )
        entries[key] = prepared
        order.append(key)
        while order.count > capacity {
            let evicted = order.removeFirst()
            entries.removeValue(forKey: evicted)
        }
        return prepared
    }

    public func clear() {
        entries.removeAll()
        order.removeAll()
    }
}

// MARK: - Novel Inline Essays Index (Chapter / Volume / Book-End Placement)

public struct NovelWorkEssaysIndex: Equatable, Sendable {
    private let byChapterID: [String: [InkEssaySummaryDTO]]
    private let byVolumeLastChapterID: [String: [InkEssaySummaryDTO]]
    private let workEssays: [InkEssaySummaryDTO]

    public static let empty = NovelWorkEssaysIndex(
        byChapterID: [:],
        byVolumeLastChapterID: [:],
        workEssays: []
    )

    public static func build(
        work: InkWorkDetailDTO?,
        readableNodes: [InkDirectoryNodeDTO],
        essays: [InkEssaySummaryDTO]
    ) -> NovelWorkEssaysIndex {
        guard !essays.isEmpty else { return .empty }
        var chapterMap: [String: [InkEssaySummaryDTO]] = [:]
        var volumeEssays: [String: [InkEssaySummaryDTO]] = [:]
        var bookEnd: [InkEssaySummaryDTO] = []

        for essay in essays {
            switch essay.normalizedScope {
            case "CHAPTER":
                if let nid = essay.nodeID?.nilIfBlank {
                    chapterMap[nid, default: []].append(essay)
                }
            case "VOLUME":
                if let vid = essay.nodeID?.nilIfBlank {
                    volumeEssays[vid, default: []].append(essay)
                }
            default:
                bookEnd.append(essay)
            }
        }

        var lastChapterByVolume: [String: String] = [:]
        for node in readableNodes {
            if let parent = node.parentID?.nilIfBlank {
                lastChapterByVolume[parent] = node.id
            }
        }
        var volumeLastMap: [String: [InkEssaySummaryDTO]] = [:]
        for (volID, list) in volumeEssays {
            if let lastChapterID = lastChapterByVolume[volID] {
                volumeLastMap[lastChapterID, default: []].append(contentsOf: list)
            } else if let lastOverall = readableNodes.last?.id {
                volumeLastMap[lastOverall, default: []].append(contentsOf: list)
            }
        }

        return NovelWorkEssaysIndex(
            byChapterID: chapterMap,
            byVolumeLastChapterID: volumeLastMap,
            workEssays: bookEnd
        )
    }

    public func resolveForChapter(chapterNodeID: String, hasNextChapter: Bool) -> [InkEssaySummaryDTO] {
        var out: [InkEssaySummaryDTO] = []
        if let ch = byChapterID[chapterNodeID] {
            out.append(contentsOf: ch)
        }
        if let vol = byVolumeLastChapterID[chapterNodeID] {
            out.append(contentsOf: vol)
        }
        if !hasNextChapter && !workEssays.isEmpty {
            out.append(contentsOf: workEssays)
        }
        return out
    }
}
