package net.igng.ink.feature.reader

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkEssaySummaryDto
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkReaderFontId
import net.igng.ink.core.model.InkReaderThemeId
import net.igng.ink.core.model.InkTextQuoteDto

internal const val INLINE_COMMENT_BADGE_ID = "ink_inline_comment_badge"

/**
 * Layout-invariant safe area insets for the immersive reader.
 * Always reflects full system bar & display cutout bounds regardless of whether
 * status/navigation bars are transiently hidden, guaranteeing 0px body shift when
 * toggling reader chrome.
 */
@Immutable
internal data class ReaderSafeInsets(
    val top: Dp,
    val bottom: Dp,
    val start: Dp,
    val end: Dp,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun rememberStableReaderInsets(): ReaderSafeInsets {
    val layoutDirection = LocalLayoutDirection.current
    val orientation = LocalConfiguration.current.orientation

    val statusPadding = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues()
    val navPadding = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues()
    val cutoutPadding = WindowInsets.displayCutout.asPaddingValues()

    val rawTop = maxOf(statusPadding.calculateTopPadding(), cutoutPadding.calculateTopPadding())
    val rawBottom = maxOf(navPadding.calculateBottomPadding(), cutoutPadding.calculateBottomPadding())
    val rawStart = maxOf(
        navPadding.calculateStartPadding(layoutDirection),
        cutoutPadding.calculateStartPadding(layoutDirection),
    )
    val rawEnd = maxOf(
        navPadding.calculateEndPadding(layoutDirection),
        cutoutPadding.calculateEndPadding(layoutDirection),
    )

    // Latch non-zero insets per orientation so API 26-29 devices (where hiding system bars
    // may temporarily zero out fallback WindowInsetsCompat values) never collapse the canvas.
    var latchedTop by remember(orientation) { mutableStateOf(rawTop) }
    var latchedBottom by remember(orientation) { mutableStateOf(rawBottom) }
    var latchedStart by remember(orientation) { mutableStateOf(rawStart) }
    var latchedEnd by remember(orientation) { mutableStateOf(rawEnd) }

    if (rawTop > latchedTop) latchedTop = rawTop
    if (rawBottom > latchedBottom) latchedBottom = rawBottom
    if (rawStart > latchedStart) latchedStart = rawStart
    if (rawEnd > latchedEnd) latchedEnd = rawEnd

    return ReaderSafeInsets(
        top = latchedTop,
        bottom = latchedBottom,
        start = latchedStart,
        end = latchedEnd,
    )
}

/**
 * Single geometric source of truth shared between the pagination engine and rendered page canvas.
 */
@Immutable
internal data class ReaderPageMetrics(
    val stageWidthDp: Dp,
    val stageHeightDp: Dp,
    val safeInsets: ReaderSafeInsets,
    val horizontalMarginDp: Dp,
    val topOuterPaddingDp: Dp,
    val bottomOuterPaddingDp: Dp,
    val runningHeaderHeightDp: Dp,
    val runningHeaderGapDp: Dp,
    val runningFooterHeightDp: Dp,
    val runningFooterGapDp: Dp,
    val contentWidthPx: Int,
    val contentHeightPx: Int,
    val paraGapPx: Int,
    val quoteHorizontalPaddingPx: Int,
    val quoteVerticalPaddingPx: Int,
    val dividerHeightPx: Int,
    val chapterEndMarkHeightDp: Dp,
    val chapterEndMarkHeightPx: Int,
    val bookEndCardHeightDp: Dp,
    val bookEndCardHeightPx: Int,
    val imageCaptionGapPx: Int,
    val density: Float,
) {
    val startPaddingDp: Dp get() = safeInsets.start + horizontalMarginDp
    val endPaddingDp: Dp get() = safeInsets.end + horizontalMarginDp
}

internal fun computeReaderPageMetrics(
    stageWidthDp: Dp,
    stageHeightDp: Dp,
    safeInsets: ReaderSafeInsets,
    prefs: InkAppPreferences,
    density: Density,
): ReaderPageMetrics {
    val horizontalMarginDp = prefs.horizontalMarginDp.dp
    val topOuterPaddingDp = safeInsets.top + 8.dp
    val bottomOuterPaddingDp = safeInsets.bottom + 8.dp
    val runningHeaderHeightDp = 22.dp
    val runningHeaderGapDp = 8.dp
    val runningFooterHeightDp = 22.dp
    val runningFooterGapDp = 8.dp
    val chapterEndMarkHeightDp = 52.dp
    val bookEndCardHeightDp = 128.dp

    val contentWidthDp = (stageWidthDp - safeInsets.start - safeInsets.end - horizontalMarginDp * 2)
        .coerceAtLeast(120.dp)
    val contentHeightDp = (
        stageHeightDp -
            topOuterPaddingDp -
            bottomOuterPaddingDp -
            runningHeaderHeightDp -
            runningHeaderGapDp -
            runningFooterGapDp -
            runningFooterHeightDp
        ).coerceAtLeast(180.dp)

    return with(density) {
        ReaderPageMetrics(
            stageWidthDp = stageWidthDp,
            stageHeightDp = stageHeightDp,
            safeInsets = safeInsets,
            horizontalMarginDp = horizontalMarginDp,
            topOuterPaddingDp = topOuterPaddingDp,
            bottomOuterPaddingDp = bottomOuterPaddingDp,
            runningHeaderHeightDp = runningHeaderHeightDp,
            runningHeaderGapDp = runningHeaderGapDp,
            runningFooterHeightDp = runningFooterHeightDp,
            runningFooterGapDp = runningFooterGapDp,
            contentWidthPx = contentWidthDp.toPx().toInt().coerceAtLeast(120),
            contentHeightPx = contentHeightDp.toPx().toInt().coerceAtLeast(180),
            paraGapPx = prefs.paragraphGapDp.dp.toPx().toInt().coerceAtLeast(0),
            quoteHorizontalPaddingPx = 24.dp.toPx().toInt(),
            quoteVerticalPaddingPx = 16.dp.toPx().toInt(),
            dividerHeightPx = 24.dp.toPx().toInt(),
            chapterEndMarkHeightDp = chapterEndMarkHeightDp,
            chapterEndMarkHeightPx = (chapterEndMarkHeightDp + 8.dp).toPx().toInt(),
            bookEndCardHeightDp = bookEndCardHeightDp,
            bookEndCardHeightPx = (bookEndCardHeightDp + 12.dp).toPx().toInt(),
            imageCaptionGapPx = 6.dp.toPx().toInt(),
            density = this.density,
        )
    }
}

/**
 * Frozen pixel geometry for an inline novel illustration, aligned with web `.ink-img-frame--novel`.
 */
@Immutable
internal data class NovelImageBoxPx(
    val widthPx: Int,
    val heightPx: Int,
    val hasKnownDims: Boolean,
)

internal fun computeNovelImageBoxPx(
    contentWidthPx: Int,
    contentHeightPx: Int,
    density: Float,
    naturalWidth: Int?,
    naturalHeight: Int?,
): NovelImageBoxPx {
    val safeDensity = density.coerceAtLeast(1f)
    val safeW = contentWidthPx.coerceAtLeast(120)
    val safeH = contentHeightPx.coerceAtLeast(160)
    val maxImgH = minOf(
        (safeH * 0.56f).toInt(),
        (460f * safeDensity).toInt(),
    ).coerceAtLeast((140f * safeDensity).toInt().coerceAtMost(safeH))

    val validDims = naturalWidth != null && naturalWidth > 0 && naturalHeight != null && naturalHeight > 0
    if (!validDims) {
        val defaultH = (safeW * 3f / 4f).toInt().coerceIn(
            (150f * safeDensity).toInt().coerceAtMost(maxImgH),
            maxImgH,
        )
        return NovelImageBoxPx(
            widthPx = safeW,
            heightPx = defaultH,
            hasKnownDims = false,
        )
    }

    val ratio = (naturalWidth!!.toFloat() / naturalHeight!!.toFloat()).coerceIn(0.25f, 4.5f)
    val maxWidthByHeight = (maxImgH * ratio).toInt().coerceAtLeast(1)
    val minW = (80f * safeDensity).toInt().coerceAtMost(safeW)
    val targetW = minOf(safeW, maxWidthByHeight).coerceIn(minW, safeW)
    val minH = (72f * safeDensity).toInt().coerceAtMost(maxImgH)
    val targetH = (targetW / ratio).toInt().coerceIn(minH, maxImgH)
    return NovelImageBoxPx(
        widthPx = targetW,
        heightPx = targetH,
        hasKnownDims = true,
    )
}

/**
 * Freezes a chapter revision's image geometry from its metadata. Missing sizes use the
 * standard placeholder even when the image finishes loading later.
 */
internal class ReaderFrozenImageRegistry {
    private data class ChapterVersion(val id: String, val edition: Int, val revision: Int)

    private val frozen = LinkedHashMap<ChapterVersion, Map<String, Pair<Int, Int>?>>(8, 0.75f, true)

    private fun InkNodeDetailDto.imageLayoutVersion() = ChapterVersion(node.id, editionVersion, revisionId)

    fun freezeChapter(nodeDetail: InkNodeDetailDto): Map<String, Pair<Int, Int>?> {
        val version = nodeDetail.imageLayoutVersion()
        frozen[version]?.let { return it }
        val snapshot = buildMap<String, Pair<Int, Int>?> {
            nodeDetail.node.blocks.forEach { block ->
                if (block.type == "image") {
                    val mid = block.mediaId?.trim().orEmpty()
                    if (mid.isNotEmpty()) {
                        val meta = nodeDetail.mediaMeta[mid]
                        val dims = when {
                            meta != null && meta.width > 0 && meta.height > 0 -> meta.width to meta.height
                            else -> null
                        }
                        put(mid, dims)
                    }
                }
            }
        }
        frozen[version] = snapshot
        if (frozen.size > 8) frozen.remove(frozen.entries.first().key)
        return snapshot
    }

    fun resolveDimensions(
        nodeDetail: InkNodeDetailDto,
        mediaId: String,
    ): Pair<Int, Int>? {
        val clean = mediaId.trim()
        if (clean.isEmpty()) return null
        val frozenMap = frozen[nodeDetail.imageLayoutVersion()]
        if (frozenMap != null && frozenMap.containsKey(clean)) {
            return frozenMap[clean]
        }
        val meta = nodeDetail.mediaMeta[clean]
        if (meta != null && meta.width > 0 && meta.height > 0) {
            return meta.width to meta.height
        }
        return null
    }
}

internal sealed interface NovelPageKind {
    data object Prose : NovelPageKind

    data class ChapterEssays(
        val chapterId: String,
        val essays: List<InkEssaySummaryDto>,
        val showBookEndFooter: Boolean = false,
    ) : NovelPageKind

    data class VolumeEssays(
        val volumeId: String,
        val volumeTitle: String?,
        val essays: List<InkEssaySummaryDto>,
        val showBookEndActions: Boolean = false,
    ) : NovelPageKind

    data class BookEssays(
        val essays: List<InkEssaySummaryDto>,
    ) : NovelPageKind
}

internal data class NovelPageSlice(
    val showChapterHeader: Boolean,
    val showChapterFooter: Boolean,
    val items: List<NovelPageItem>,
    val inlineChapterEssays: List<InkEssaySummaryDto> = emptyList(),
    val kind: NovelPageKind = NovelPageKind.Prose,
) {
    val isSpecialEssayPage: Boolean get() = kind !is NovelPageKind.Prose

    val specialPageKey: String?
        get() = when (val k = kind) {
            NovelPageKind.Prose -> null
            is NovelPageKind.ChapterEssays -> "chapter_essays:${k.chapterId}"
            is NovelPageKind.VolumeEssays -> "volume_essays:${k.volumeId}"
            is NovelPageKind.BookEssays -> "book_essays"
        }
}

internal sealed interface NovelPageItem {
    data class TextChunk(
        val block: InkBodyBlockDto,
        val text: AnnotatedString,
        val isLastSliceOfBlock: Boolean,
        val blockPlainStart: Int,
        val blockPlainEnd: Int,
        val indentPrefixLen: Int,
        val selectableEndInChunk: Int,
        val inlineBadgeCount: Int,
    ) : NovelPageItem

    data class ImageBlock(
        val block: InkBodyBlockDto,
        val boxPx: NovelImageBoxPx,
        val commentCount: Int,
    ) : NovelPageItem

    data object DividerBlock : NovelPageItem
}

/**
 * Stable reading anchor inside a chapter so preference changes (font size, line height, margins)
 * or comment count updates keep the reader on the exact sentence instead of snapping back to page 0.
 */
@Immutable
internal data class ReadingPageAnchor(
    val blockId: String,
    val charOffset: Int = 0,
    val specialPageKey: String? = null,
)

internal fun extractPageAnchor(slice: NovelPageSlice?): ReadingPageAnchor? {
    if (slice == null) return null
    slice.specialPageKey?.let { key ->
        return ReadingPageAnchor(blockId = "", charOffset = 0, specialPageKey = key)
    }
    for (item in slice.items) {
        when (item) {
            is NovelPageItem.TextChunk -> return ReadingPageAnchor(item.block.id, item.blockPlainStart)
            is NovelPageItem.ImageBlock -> return ReadingPageAnchor(item.block.id, 0)
            NovelPageItem.DividerBlock -> Unit
        }
    }
    return null
}

internal fun resolvePageIndexForAnchor(
    pages: List<NovelPageSlice>,
    anchor: ReadingPageAnchor?,
    fallbackPage: Int,
): Int {
    if (pages.isEmpty()) return 0
    if (anchor == null) {
        return fallbackPage.coerceIn(0, pages.lastIndex)
    }
    val specialKey = anchor.specialPageKey
    if (!specialKey.isNullOrBlank()) {
        val matched = pages.indexOfFirst { it.specialPageKey == specialKey }
        return if (matched >= 0) matched else fallbackPage.coerceIn(0, pages.lastIndex)
    }
    if (anchor.blockId.isBlank()) {
        return fallbackPage.coerceIn(0, pages.lastIndex)
    }
    var firstMatchingBlockPage = -1
    for (pageIdx in pages.indices) {
        for (item in pages[pageIdx].items) {
            when (item) {
                is NovelPageItem.TextChunk -> {
                    if (item.block.id == anchor.blockId) {
                        if (firstMatchingBlockPage < 0) firstMatchingBlockPage = pageIdx
                        // Half-open per-chunk ranges: a non-final chunk's blockPlainEnd is exactly
                        // where the next page's chunk starts, so treating it as inclusive would
                        // resolve boundary anchors to the earlier page and make repagination /
                        // restore visibly jump back one page on long paragraphs. Only the block's
                        // final slice owns its inclusive end offset.
                        val endExclusive = if (item.isLastSliceOfBlock) {
                            item.blockPlainEnd + 1
                        } else {
                            item.blockPlainEnd
                        }
                        if (anchor.charOffset >= item.blockPlainStart && anchor.charOffset < endExclusive) {
                            return pageIdx
                        }
                    }
                }
                is NovelPageItem.ImageBlock -> {
                    if (item.block.id == anchor.blockId) return pageIdx
                }
                NovelPageItem.DividerBlock -> Unit
            }
        }
    }
    return if (firstMatchingBlockPage >= 0) {
        firstMatchingBlockPage
    } else {
        fallbackPage.coerceIn(0, pages.lastIndex)
    }
}

internal fun resolveJumpAnchor(
    pages: List<NovelPageSlice>,
    blockId: String?,
    charOffset: Int,
): ReadingPageAnchor? {
    val cleanBlock = blockId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val found = pages.any { slice ->
        slice.items.any { item ->
            (item is NovelPageItem.TextChunk && item.block.id == cleanBlock) ||
                (item is NovelPageItem.ImageBlock && item.block.id == cleanBlock)
        }
    }
    return if (found) ReadingPageAnchor(cleanBlock, charOffset.coerceAtLeast(0)) else null
}

/**
 * Extracts a short sliding-window [InkTextQuoteDto] around [charOffset] in [plainText] for
 * L2 self-healing restoration after author edits or paragraph splitting.
 */
internal fun extractTextQuote(plainText: String, charOffset: Int): InkTextQuoteDto? {
    if (plainText.isBlank()) return null
    val safePos = charOffset.coerceIn(0, (plainText.length - 1).coerceAtLeast(0))
    val prefixStart = (safePos - 16).coerceAtLeast(0)
    val exactEnd = (safePos + 32).coerceAtMost(plainText.length)
    val prefix = plainText.substring(prefixStart, safePos)
    val exact = plainText.substring(safePos, exactEnd)
    if (exact.isBlank() && prefix.isBlank()) return null
    return InkTextQuoteDto(prefix = prefix, exact = exact)
}

/**
 * L2 self-healing search: locates the best `(blockId, charOffset)` across [blocks] matching
 * a persisted `(prefix, exact)` text quote when the original `blockId` was modified or removed.
 */
internal fun findBlockCharOffsetByQuote(
    blocks: List<InkBodyBlockDto>,
    prefix: String?,
    exact: String?,
): Pair<String, Int>? {
    val cleanExact = exact?.trim()?.takeIf { it.length >= 4 } ?: return null
    val cleanPrefix = prefix.orEmpty()
    val combined = if (cleanPrefix.isNotEmpty()) cleanPrefix + cleanExact else ""
    var fallbackHit: Pair<String, Int>? = null
    for (block in blocks) {
        val bid = block.id
        if (bid.isBlank() || block.type == "image" || block.type == "divider") continue
        val text = block.plainText()
        if (text.isEmpty()) continue
        if (combined.isNotEmpty()) {
            val idx = text.indexOf(combined)
            if (idx >= 0) {
                return bid to (idx + cleanPrefix.length).coerceIn(0, text.length)
            }
        }
        if (fallbackHit == null) {
            val idx = text.indexOf(cleanExact)
            if (idx >= 0) {
                fallbackHit = bid to idx
            }
        }
    }
    return fallbackHit
}

internal fun resolveRestoreAnchor(
    pages: List<NovelPageSlice>,
    blockId: String?,
    offset: Double,
    charOffset: Int? = null,
    textQuotePrefix: String? = null,
    textQuoteExact: String? = null,
): ReadingPageAnchor? {
    val cleanBlock = blockId?.trim()?.takeIf { it.isNotEmpty() }
    if (cleanBlock != null) {
        var found = false
        var totalBlockChars = 0
        for (slice in pages) {
            for (item in slice.items) {
                when (item) {
                    is NovelPageItem.TextChunk -> if (item.block.id == cleanBlock) {
                        found = true
                        totalBlockChars = maxOf(totalBlockChars, item.blockPlainEnd)
                    }
                    is NovelPageItem.ImageBlock -> if (item.block.id == cleanBlock) {
                        found = true
                    }
                    NovelPageItem.DividerBlock -> Unit
                }
            }
        }
        if (found) {
            val resolvedChar = when {
                charOffset != null && charOffset >= 0 ->
                    if (totalBlockChars > 0) charOffset.coerceIn(0, totalBlockChars) else charOffset
                totalBlockChars > 0 ->
                    (offset.coerceIn(0.0, 0.999) * totalBlockChars.toDouble()).toInt()
                else -> 0
            }
            return ReadingPageAnchor(cleanBlock, resolvedChar)
        }
    }

    // L2 self-healing: original blockId missing/deleted after author edit -> match textQuote
    if (!textQuoteExact.isNullOrBlank()) {
        val seen = HashSet<String>()
        val uniqueBlocks = ArrayList<InkBodyBlockDto>()
        for (slice in pages) {
            for (item in slice.items) {
                if (item is NovelPageItem.TextChunk && seen.add(item.block.id)) {
                    uniqueBlocks.add(item.block)
                }
            }
        }
        findBlockCharOffsetByQuote(uniqueBlocks, textQuotePrefix, textQuoteExact)?.let { (bid, off) ->
            return ReadingPageAnchor(bid, off)
        }
    }

    return null
}

/**
 * Resolves a persisted cloud/local reading anchor to its exact page index via 3-tier self-healing:
 * L1 (`blockId + charOffset/offset`) -> L2 (`textQuote` sliding window) -> L3 (`chapterProgress`/ratio).
 */
internal fun resolvePageIndexForRestore(
    pages: List<NovelPageSlice>,
    blockId: String?,
    offset: Double,
    fallbackPage: Int = 0,
    charOffset: Int? = null,
    textQuotePrefix: String? = null,
    textQuoteExact: String? = null,
    chapterProgress: Double = 0.0,
): Int {
    if (pages.isEmpty()) return 0
    val anchor = resolveRestoreAnchor(
        pages = pages,
        blockId = blockId,
        offset = offset,
        charOffset = charOffset,
        textQuotePrefix = textQuotePrefix,
        textQuoteExact = textQuoteExact,
    )
    if (anchor != null) {
        return resolvePageIndexForAnchor(
            pages = pages,
            anchor = anchor,
            fallbackPage = fallbackPage,
        )
    }
    val ratio = when {
        chapterProgress > 0.0 -> chapterProgress
        offset > 0.0 -> offset
        else -> 0.0
    }
    if (ratio > 0.0 && pages.size > 1) {
        val proseLast = pages.indexOfLast { !it.isSpecialEssayPage }.coerceAtLeast(0)
        return (proseLast * ratio.coerceIn(0.0, 1.0)).toInt().coerceIn(0, pages.lastIndex)
    }
    return fallbackPage.coerceIn(0, pages.lastIndex)
}

internal data class SliceProgressDetail(
    val blockId: String?,
    val intraBlockOffset: Double,
    val charOffset: Int,
    val textQuote: InkTextQuoteDto?,
)

internal fun extractDetailedProgressFromSlice(
    slice: NovelPageSlice?,
    validUnitBlockIds: Set<String>,
): SliceProgressDetail {
    if (slice == null) return SliceProgressDetail(null, 0.0, 0, null)
    for (item in slice.items) {
        when (item) {
            is NovelPageItem.TextChunk -> {
                val bid = item.block.id
                if (bid.isNotBlank() && bid in validUnitBlockIds) {
                    val plain = item.block.plainText()
                    val totalChars = plain.length.coerceAtLeast(1)
                    val charOff = item.blockPlainStart.coerceIn(0, totalChars)
                    val fraction = (charOff.toDouble() / totalChars.toDouble()).coerceIn(0.0, 0.999)
                    return SliceProgressDetail(
                        blockId = bid,
                        intraBlockOffset = fraction,
                        charOffset = charOff,
                        textQuote = extractTextQuote(plain, charOff),
                    )
                }
            }
            is NovelPageItem.ImageBlock -> {
                val bid = item.block.id
                if (bid.isNotBlank() && bid in validUnitBlockIds) {
                    return SliceProgressDetail(bid, 0.0, 0, null)
                }
            }
            NovelPageItem.DividerBlock -> Unit
        }
    }
    return SliceProgressDetail(null, 0.0, 0, null)
}

/**
 * Extracts the server-valid `(blockId, intraBlockOffset)` for a paginated novel page slice,
 * filtering out dividers and blocks without reading units so heartbeats are never rejected.
 */
internal fun extractValidProgressFromSlice(
    slice: NovelPageSlice?,
    validUnitBlockIds: Set<String>,
): Pair<String?, Double> {
    val detail = extractDetailedProgressFromSlice(slice, validUnitBlockIds)
    return detail.blockId to detail.intraBlockOffset
}

internal fun extractLastValidChapterProgress(
    nodeDetail: InkNodeDetailDto,
    validUnitBlockIds: Set<String>,
): Pair<String?, Double> {
    if (validUnitBlockIds.isEmpty()) return null to 0.0
    for (idx in nodeDetail.node.blocks.lastIndex downTo 0) {
        val block = nodeDetail.node.blocks[idx]
        val bid = block.id
        if (bid.isNotBlank() && bid in validUnitBlockIds) {
            return bid to if (block.type == "image") 0.0 else 0.999
        }
    }
    return null to 0.0
}

@Immutable
internal data class ReaderJumpAnchor(
    val nodeId: String,
    val blockId: String? = null,
    val charOffset: Int = 0,
    val pageId: String? = null,
    val pageIndex: Int? = null,
    val nonce: Int = 0,
)

@Immutable
internal data class CurrentBookmarkSnapshot(
    val nodeId: String,
    val blockId: String? = null,
    val charOffset: Int = 0,
    val pageId: String? = null,
    val pageIndex: Int? = null,
    val progressRatio: Double = 0.0,
    val excerpt: String = "",
    val isSpecialPage: Boolean = false,
)

internal fun extractBlockExcerpt(block: InkBodyBlockDto?, charOffset: Int = 0, maxChars: Int = 54): String {
    if (block == null) return ""
    if (block.type == "image") {
        val label = (block.caption?.takeIf { it.isNotBlank() } ?: block.alt?.takeIf { it.isNotBlank() })?.trim()
        return if (label != null) "[插图] ${label.take(maxChars)}" else "[插图]"
    }
    val plain = block.plainText().trim().replace(Regex("\\s+"), " ")
    if (plain.isEmpty()) return ""
    val safeStart = charOffset.coerceIn(0, (plain.length - 1).coerceAtLeast(0))
    val sliced = plain.substring(safeStart).trim()
    return (sliced.ifEmpty { plain }).take(maxChars)
}

internal fun extractPageExcerpt(slice: NovelPageSlice?, maxChars: Int = 54): String {
    if (slice == null) return ""
    for (item in slice.items) {
        when (item) {
            is NovelPageItem.TextChunk -> {
                val snippet = extractBlockExcerpt(item.block, item.blockPlainStart, maxChars)
                if (snippet.isNotBlank()) return snippet
            }
            is NovelPageItem.ImageBlock -> {
                val snippet = extractBlockExcerpt(item.block, 0, maxChars)
                if (snippet.isNotBlank()) return snippet
            }
            NovelPageItem.DividerBlock -> Unit
        }
    }
    return ""
}

/**
 * Matches chapter bookmarks that fall inside the given paginated [NovelPageSlice].
 * For multi-page paragraphs, non-terminal slices use half-open `[start, end)` intervals
 * so a bookmark sitting on a page boundary never matches two consecutive pages at once.
 */
internal fun findBookmarksOnNovelPage(
    slice: NovelPageSlice?,
    chapterBookmarks: List<InkBookmarkDto>,
): List<InkBookmarkDto> {
    if (slice == null || slice.isSpecialEssayPage || chapterBookmarks.isEmpty()) return emptyList()
    return chapterBookmarks.filter { bm ->
        val bid = bm.blockId?.takeIf { it.isNotBlank() }
        if (bid == null) {
            slice.showChapterHeader
        } else {
            slice.items.any { item ->
                when (item) {
                    is NovelPageItem.TextChunk -> {
                        if (item.block.id != bid) {
                            false
                        } else if (item.isLastSliceOfBlock || item.blockPlainStart >= item.blockPlainEnd) {
                            bm.charOffset in item.blockPlainStart..item.blockPlainEnd
                        } else {
                            bm.charOffset in item.blockPlainStart until item.blockPlainEnd
                        }
                    }
                    is NovelPageItem.ImageBlock -> item.block.id == bid
                    NovelPageItem.DividerBlock -> false
                }
            }
        }
    }
}

internal fun resolveReaderFontFamily(fontId: InkReaderFontId): FontFamily = when (fontId) {
    InkReaderFontId.SERIF -> FontFamily.Serif
    InkReaderFontId.SANS -> FontFamily.SansSerif
    InkReaderFontId.KAI -> FontFamily.Cursive
    InkReaderFontId.MONO -> FontFamily.Monospace
}

internal fun chapterHeadingStyle(prefs: InkAppPreferences, inkColor: Color): TextStyle = TextStyle(
    fontFamily = resolveReaderFontFamily(prefs.fontId),
    fontSize = (prefs.fontSizeSp + 5f).sp,
    lineHeight = (prefs.fontSizeSp * 1.45f + 6f).sp,
    fontWeight = FontWeight.Bold,
    color = inkColor,
)

internal fun textStyleForBlock(
    block: InkBodyBlockDto,
    prefs: InkAppPreferences,
    inkColor: Color,
    mutedColor: Color,
): TextStyle {
    val family = resolveReaderFontFamily(prefs.fontId)
    return when {
        block.style == "heading" && block.level == 2 -> TextStyle(
            fontFamily = family,
            fontSize = (prefs.fontSizeSp + 4f).sp,
            lineHeight = ((prefs.fontSizeSp + 4f) * 1.45f).sp,
            fontWeight = FontWeight.Bold,
            color = inkColor,
        )
        block.style == "heading" -> TextStyle(
            fontFamily = family,
            fontSize = (prefs.fontSizeSp + 2f).sp,
            lineHeight = ((prefs.fontSizeSp + 2f) * 1.5f).sp,
            fontWeight = FontWeight.SemiBold,
            color = inkColor,
        )
        block.style == "quote" -> TextStyle(
            fontFamily = family,
            fontSize = (prefs.fontSizeSp - 1f).coerceAtLeast(13f).sp,
            lineHeight = ((prefs.fontSizeSp - 1f).coerceAtLeast(13f) * prefs.lineHeightMultiplier).sp,
            color = mutedColor,
        )
        else -> TextStyle(
            fontFamily = family,
            fontSize = prefs.fontSizeSp.sp,
            lineHeight = (prefs.fontSizeSp * prefs.lineHeightMultiplier).sp,
            color = inkColor,
        )
    }
}

internal fun inlineCommentBadgePlaceholder(count: Int): Placeholder {
    val widthSp = when {
        count >= 1000 -> 40.sp
        count >= 100 -> 34.sp
        count >= 10 -> 28.sp
        else -> 22.sp
    }
    return Placeholder(
        width = widthSp,
        height = 18.sp,
        placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
    )
}

internal data class BuiltBlockAnnotated(
    val annotated: AnnotatedString,
    val indentPrefixLen: Int,
    val selectableEnd: Int,
    val inlineBadgeCount: Int,
    val badgeStartInAnnotated: Int,
    val badgeEndInAnnotated: Int,
)

internal fun buildBlockAnnotated(
    block: InkBodyBlockDto,
    prefs: InkAppPreferences,
    readerTheme: InkReaderThemeId,
    inkColor: Color,
    mutedColor: Color,
    accentColor: Color,
    inlineCommentCount: Int = 0,
): BuiltBlockAnnotated {
    val shouldIndent = prefs.firstLineIndent && block.style == null && block.type == "text"
    val indentPrefixLen = if (shouldIndent) 2 else 0
    val showBadge = prefs.showParagraphComments && inlineCommentCount > 0
    var selectableEnd = indentPrefixLen
    var badgeStart = -1
    var badgeEnd = -1

    val annotated = buildAnnotatedString {
        if (shouldIndent) {
            append("\u3000\u3000")
        }
        block.runs.forEach { run ->
            val marks = run.marks
            if (marks == null) {
                append(run.text)
            } else {
                val decorations = buildList {
                    if (marks.underline) add(TextDecoration.Underline)
                    if (marks.strike) add(TextDecoration.LineThrough)
                }
                val color = if (prefs.uniformTextColor) {
                    Color.Unspecified
                } else {
                    mapNovelWhitelistColor(marks.color, readerTheme.isDark, accentColor, mutedColor)
                }
                val fontFamily = when (marks.font?.lowercase()) {
                    "serif" -> FontFamily.Serif
                    "sans" -> FontFamily.SansSerif
                    "mono" -> FontFamily.Monospace
                    "kai" -> FontFamily.Cursive
                    else -> null
                }
                val spanStyle = SpanStyle(
                    fontWeight = if (marks.bold) FontWeight.Bold else null,
                    fontStyle = if (marks.italic) FontStyle.Italic else null,
                    textDecoration = if (decorations.isEmpty()) null else TextDecoration.combine(decorations),
                    color = color,
                    fontFamily = fontFamily,
                )
                pushStyle(spanStyle)
                append(run.text)
                pop()
            }
        }
        selectableEnd = length
        if (showBadge && length > indentPrefixLen) {
            append(" ")
            badgeStart = length
            appendInlineContent(INLINE_COMMENT_BADGE_ID, "\uFFFC")
            badgeEnd = length
        }
    }

    return BuiltBlockAnnotated(
        annotated = annotated,
        indentPrefixLen = indentPrefixLen,
        selectableEnd = selectableEnd,
        inlineBadgeCount = if (badgeStart >= 0) inlineCommentCount else 0,
        badgeStartInAnnotated = badgeStart,
        badgeEndInAnnotated = badgeEnd,
    )
}

/**
 * Maps Ink Body Format v2's 5-color semantic whitelist (both canonical hex tokens from
 * `packages/ink/body-format.js` and legacy/semantic names) to readable theme-aware ink tones.
 */
internal fun mapNovelWhitelistColor(
    raw: String?,
    isDark: Boolean,
    accentColor: Color,
    mutedColor: Color,
): Color = when (raw?.lowercase()?.trim()) {
    "accent" -> accentColor
    "#dc2626", "red", "crimson", "danger" -> if (isDark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
    "#2563eb", "blue", "indigo" -> if (isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
    "#16a34a", "green", "emerald" -> if (isDark) Color(0xFF86EFAC) else Color(0xFF15803D)
    "#9333ea", "purple", "violet" -> if (isDark) Color(0xFFD8B4FE) else Color(0xFF7E22CE)
    "#64748b", "muted", "gray", "grey" -> if (isDark) Color(0xFFB6C2D1) else Color(0xFF526175)
    else -> Color.Unspecified
}

/**
 * Exact pagination engine driven by [ReaderPageMetrics], [TextMeasurer], and frozen image boxes.
 */
internal fun paginateNovelBlocks(
    nodeDetail: InkNodeDetailDto,
    chapterTitle: String,
    prefs: InkAppPreferences,
    readerTheme: InkReaderThemeId,
    inkColor: Color,
    mutedColor: Color,
    accentColor: Color,
    metrics: ReaderPageMetrics,
    textMeasurer: TextMeasurer,
    captionTextStyle: TextStyle,
    frozenImageDims: Map<String, Pair<Int, Int>?>,
    hasNextChapter: Boolean = nodeDetail.next != null,
    essays: NovelChapterEssaysBundle = NovelChapterEssaysBundle.Empty,
    essayTitleStyle: TextStyle = captionTextStyle,
    essayExcerptStyle: TextStyle = captionTextStyle,
    checkCancelled: () -> Unit = {},
    onFirstPage: (NovelPageSlice) -> Unit = {},
): List<NovelPageSlice> {
    val maxWidthPx = metrics.contentWidthPx
    val maxHeightPx = metrics.contentHeightPx
    val paraGapPx = metrics.paraGapPx

    val headerMeasure = textMeasurer.measure(
        text = AnnotatedString(chapterTitle.ifBlank { "未命名章节" }),
        style = chapterHeadingStyle(prefs, inkColor),
        constraints = Constraints(maxWidth = maxWidthPx),
    )
    val headerVertPadPx = (12f * metrics.density).toInt()
    val headerHeightPx = headerMeasure.size.height + headerVertPadPx

    val pages = mutableListOf<NovelPageSlice>()
    var curItems = mutableListOf<NovelPageItem>()
    var curHeight = headerHeightPx
    var isFirstPage = true

    fun nextGapBefore(): Int = if (curItems.isEmpty() && !isFirstPage) 0 else paraGapPx

    fun commitPage(
        withFooter: Boolean = false,
        inlineEssays: List<InkEssaySummaryDto> = emptyList(),
    ) {
        val slice = NovelPageSlice(
            showChapterHeader = isFirstPage,
            showChapterFooter = withFooter,
            items = curItems.toList(),
            inlineChapterEssays = inlineEssays,
        )
        pages.add(slice)
        if (isFirstPage) onFirstPage(slice)
        curItems = mutableListOf()
        curHeight = 0
        isFirstPage = false
    }

    for (block in nodeDetail.node.blocks) {
        checkCancelled()
        when (block.type) {
            "divider" -> {
                val itemH = metrics.dividerHeightPx
                if (curItems.isNotEmpty() && curHeight + nextGapBefore() + itemH > maxHeightPx) {
                    commitPage()
                }
                val gap = nextGapBefore()
                curItems.add(NovelPageItem.DividerBlock)
                curHeight += gap + itemH
            }

            "image" -> {
                val mid = block.mediaId?.trim().orEmpty()
                val dims = if (frozenImageDims.containsKey(mid)) {
                    frozenImageDims[mid]
                } else {
                    nodeDetail.mediaMeta[mid]?.takeIf { it.width > 0 && it.height > 0 }?.let { it.width to it.height }
                }
                val boxPx = computeNovelImageBoxPx(
                    contentWidthPx = maxWidthPx,
                    contentHeightPx = maxHeightPx,
                    density = metrics.density,
                    naturalWidth = dims?.first,
                    naturalHeight = dims?.second,
                )
                val imgCommentCount = if (prefs.showParagraphComments) {
                    nodeDetail.commentCounts.blocks[block.id] ?: 0
                } else {
                    0
                }
                val captionText = block.caption?.trim().orEmpty()
                val hasCaptionRow = captionText.isNotEmpty() || imgCommentCount > 0
                val captionHeightPx = if (hasCaptionRow) {
                    val captionSample = buildString {
                        if (captionText.isNotEmpty()) append(captionText)
                        if (imgCommentCount > 0) {
                            if (isNotEmpty()) append(" ")
                            append("[$imgCommentCount]")
                        }
                    }
                    val captionMeasure = textMeasurer.measure(
                        text = AnnotatedString(captionSample),
                        style = captionTextStyle,
                        constraints = Constraints(maxWidth = maxWidthPx),
                    )
                    metrics.imageCaptionGapPx + maxOf(captionMeasure.size.height, (20f * metrics.density).toInt())
                } else {
                    0
                }
                val totalItemH = boxPx.heightPx + captionHeightPx
                if (curItems.isNotEmpty() && curHeight + nextGapBefore() + totalItemH > maxHeightPx) {
                    commitPage()
                }
                val gap = nextGapBefore()
                curItems.add(
                    NovelPageItem.ImageBlock(
                        block = block,
                        boxPx = boxPx,
                        commentCount = imgCommentCount,
                    ),
                )
                curHeight += gap + totalItemH
            }

            else -> {
                val commentCount = nodeDetail.commentCounts.blocks[block.id] ?: 0
                val built = buildBlockAnnotated(
                    block = block,
                    prefs = prefs,
                    readerTheme = readerTheme,
                    inkColor = inkColor,
                    mutedColor = mutedColor,
                    accentColor = accentColor,
                    inlineCommentCount = commentCount,
                )
                if (built.selectableEnd <= built.indentPrefixLen) continue

                val isQuote = block.style == "quote"
                val style = textStyleForBlock(block, prefs, inkColor, mutedColor)
                val effectiveMaxW = if (isQuote) {
                    (maxWidthPx - metrics.quoteHorizontalPaddingPx).coerceAtLeast(100)
                } else {
                    maxWidthPx
                }
                val placeholders = if (built.inlineBadgeCount > 0 && built.badgeStartInAnnotated >= 0) {
                    listOf(
                        AnnotatedString.Range(
                            item = inlineCommentBadgePlaceholder(built.inlineBadgeCount),
                            start = built.badgeStartInAnnotated,
                            end = built.badgeEndInAnnotated,
                        ),
                    )
                } else {
                    emptyList()
                }

                val layout = textMeasurer.measure(
                    text = built.annotated,
                    style = style,
                    placeholders = placeholders,
                    constraints = Constraints(maxWidth = effectiveMaxW),
                )
                val lineCount = layout.lineCount.coerceAtLeast(1)
                val extraVerticalPad = if (isQuote) metrics.quoteVerticalPaddingPx else 0
                var lineCursor = 0

                while (lineCursor < lineCount) {
                    checkCancelled()
                    val gapBefore = if (curItems.isEmpty() && !isFirstPage) 0 else paraGapPx
                    val remaining = maxHeightPx - curHeight - gapBefore - extraVerticalPad
                    val singleLineH = (layout.getLineBottom(lineCursor) - layout.getLineTop(lineCursor))
                        .toInt()
                        .coerceAtLeast(24)
                    if (remaining < singleLineH && curItems.isNotEmpty()) {
                        commitPage()
                        continue
                    }
                    val budget = remaining.coerceAtLeast(singleLineH)
                    val startTop = layout.getLineTop(lineCursor)
                    var endLine = lineCursor
                    while (endLine + 1 < lineCount) {
                        val candidateBottom = layout.getLineBottom(endLine + 1) - startTop
                        if (candidateBottom > budget) break
                        endLine++
                    }

                    val startChar = layout.getLineStart(lineCursor)
                    val rawEndChar = layout.getLineEnd(endLine, visibleEnd = false)
                        .coerceIn(startChar, built.annotated.length)
                    val isLastSlice = endLine >= lineCount - 1
                    val endChar = if (isLastSlice) built.annotated.length else rawEndChar
                    val chunk = built.annotated.subSequence(startChar, endChar)
                    val chunkIndentLen = (built.indentPrefixLen - startChar).coerceAtLeast(0)
                    val chunkSelectableEnd = (minOf(endChar, built.selectableEnd) - startChar)
                        .coerceIn(chunkIndentLen, chunk.length)
                    val blockPlainStart = (startChar - built.indentPrefixLen).coerceAtLeast(0)
                    val blockPlainEnd = (minOf(endChar, built.selectableEnd) - built.indentPrefixLen)
                        .coerceAtLeast(blockPlainStart)

                    curItems.add(
                        NovelPageItem.TextChunk(
                            block = block,
                            text = chunk,
                            isLastSliceOfBlock = isLastSlice,
                            blockPlainStart = blockPlainStart,
                            blockPlainEnd = blockPlainEnd,
                            indentPrefixLen = chunkIndentLen,
                            selectableEndInChunk = chunkSelectableEnd,
                            inlineBadgeCount = if (isLastSlice) built.inlineBadgeCount else 0,
                        ),
                    )
                    val usedH = (layout.getLineBottom(endLine) - startTop).toInt().coerceAtLeast(singleLineH)
                    curHeight += gapBefore + usedH + extraVerticalPad
                    lineCursor = endLine + 1
                    if (!isLastSlice) {
                        commitPage()
                    }
                }
            }
        }
    }

    val chapterEssaysHeightPx = if (essays.hasChapterEssays) {
        measureInlineChapterEssaysHeightPx(
            essays = essays.chapterEssays,
            metrics = metrics,
            textMeasurer = textMeasurer,
            titleStyle = essayTitleStyle.copy(fontFamily = resolveReaderFontFamily(prefs.fontId)),
            excerptStyle = essayExcerptStyle,
            metaStyle = captionTextStyle,
        )
    } else {
        0
    }

    appendNovelChapterEndingSlices(
        pages = pages,
        curItems = curItems,
        curHeight = curHeight,
        isFirstPage = isFirstPage,
        maxHeightPx = maxHeightPx,
        paraGapPx = paraGapPx,
        chapterEndMarkHeightPx = metrics.chapterEndMarkHeightPx,
        bookEndCardHeightPx = metrics.bookEndCardHeightPx,
        chapterEssaysHeightPx = chapterEssaysHeightPx,
        chapterId = nodeDetail.node.id,
        chapterParentId = nodeDetail.node.parentId,
        hasNextChapter = hasNextChapter,
        essays = essays,
        commitProsePage = { withFooter, inlineEssays -> commitPage(withFooter, inlineEssays) },
    )

    return pages.ifEmpty {
        listOf(NovelPageSlice(showChapterHeader = true, showChapterFooter = true, items = emptyList()).also(onFirstPage))
    }
}

internal fun appendNovelChapterEndingSlices(
    pages: MutableList<NovelPageSlice>,
    curItems: List<NovelPageItem>,
    curHeight: Int,
    isFirstPage: Boolean,
    maxHeightPx: Int,
    paraGapPx: Int,
    chapterEndMarkHeightPx: Int,
    bookEndCardHeightPx: Int,
    chapterEssaysHeightPx: Int,
    chapterId: String,
    chapterParentId: String?,
    hasNextChapter: Boolean,
    essays: NovelChapterEssaysBundle,
    commitProsePage: (withFooter: Boolean, inlineEssays: List<InkEssaySummaryDto>) -> Unit,
) {
    val footerGap = if (curItems.isEmpty() && !isFirstPage) 0 else paraGapPx
    val hasTrailingEssayPages = essays.hasTrailingEssayPages
    val useBookEndOnProse = !hasNextChapter && !hasTrailingEssayPages
    val chapterEssays = essays.chapterEssays

    if (chapterEssays.isNotEmpty()) {
        val baseFooterHeightPx = if (useBookEndOnProse) bookEndCardHeightPx else chapterEndMarkHeightPx
        val neededHeightPx = baseFooterHeightPx + paraGapPx + chapterEssaysHeightPx
        if (curHeight + footerGap + neededHeightPx <= maxHeightPx) {
            commitProsePage(true, chapterEssays)
        } else {
            if (curItems.isNotEmpty() || pages.isEmpty()) {
                commitProsePage(false, emptyList())
            }
            pages.add(
                NovelPageSlice(
                    showChapterHeader = false,
                    showChapterFooter = false,
                    items = emptyList(),
                    kind = NovelPageKind.ChapterEssays(
                        chapterId = chapterId,
                        essays = chapterEssays,
                        showBookEndFooter = useBookEndOnProse,
                    ),
                ),
            )
        }
    } else if (useBookEndOnProse) {
        // Final chapter of the work without trailing essay pages shows a calm end-of-book card.
        if (curHeight + footerGap + bookEndCardHeightPx <= maxHeightPx ||
            (curItems.isEmpty() && pages.isEmpty())
        ) {
            commitProsePage(true, emptyList())
        } else {
            if (curItems.isNotEmpty()) commitProsePage(false, emptyList())
            commitProsePage(true, emptyList())
        }
    } else {
        // Intermediate chapters (or final chapter followed by dedicated volume/book essay pages)
        // never spawn an awkward trailing blank button page.
        val fitsEndMark = curHeight + footerGap + chapterEndMarkHeightPx <= maxHeightPx ||
            (curItems.isEmpty() && pages.isEmpty())
        if (curItems.isNotEmpty() || pages.isEmpty()) {
            commitProsePage(fitsEndMark, emptyList())
        }
    }

    if (essays.hasVolumeEssays) {
        pages.add(
            NovelPageSlice(
                showChapterHeader = false,
                showChapterFooter = false,
                items = emptyList(),
                kind = NovelPageKind.VolumeEssays(
                    volumeId = essays.volumeId ?: chapterParentId.orEmpty(),
                    volumeTitle = essays.volumeTitle,
                    essays = essays.volumeEssays,
                    showBookEndActions = !hasNextChapter && !essays.hasBookEssays,
                ),
            ),
        )
    }

    if (essays.hasBookEssays) {
        pages.add(
            NovelPageSlice(
                showChapterHeader = false,
                showChapterFooter = false,
                items = emptyList(),
                kind = NovelPageKind.BookEssays(
                    essays = essays.bookEssays,
                ),
            ),
        )
    }
}
