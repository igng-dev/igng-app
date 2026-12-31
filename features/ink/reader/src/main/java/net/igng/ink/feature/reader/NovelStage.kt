package net.igng.ink.feature.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngContentImage
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngHapticKind
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngLocalBackHandler
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.copyTextToClipboard
import net.igng.core.designsystem.rememberIgngHaptics
import net.igng.core.designsystem.rememberSystemReducedMotion
import net.igng.core.model.MotionIntensity
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkEssaySummaryDto
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNovelFlipMode
import net.igng.ink.core.model.InkReaderThemeId
import net.igng.ink.core.model.InkSiteEndpoints
import net.igng.ink.core.model.InkTextQuoteDto
import net.igng.ink.core.model.InkWorkDetailDto
import kotlin.math.abs
import kotlin.math.hypot

internal data class NovelVisibleProgressReport(
    val chapterNodeId: String,
    val blockId: String?,
    val offset: Double,
    val charOffset: Int = 0,
    val textQuote: InkTextQuoteDto? = null,
    val chapterProgress: Double = 0.0,
    val bookProgress: Double = 0.0,
    val visibleUnitRanges: List<Triple<String, Double, Double>> = emptyList(),
)

private data class PageCanvasSpec(
    val nodeDetail: InkNodeDetailDto,
    val slice: NovelPageSlice,
    val pageIndex: Int,
    val pageCount: Int?,
    val prosePageCount: Int?,
    val chapterIndex: Int,
    val chapterTitle: String,
    val hasNextChapter: Boolean,
    val hasTrailingEssayPages: Boolean,
)

private data class NovelScrollVisibleItem(
    val key: String,
    val offsetPx: Int,
    val sizePx: Int,
)

private data class NovelScrollViewportSnapshot(
    val visibleItems: List<NovelScrollVisibleItem>,
    val viewportStartPx: Int,
    val viewportEndPx: Int,
    val firstVisibleIndex: Int,
    val firstVisibleOffsetPx: Int,
    val canScrollForward: Boolean,
)

private sealed interface NovelScrollRow {
    val key: String
    val chapter: InkNodeDetailDto

    data class HeaderRow(
        override val key: String,
        override val chapter: InkNodeDetailDto,
        val chapterTitle: String,
        val chapterIndex: Int,
    ) : NovelScrollRow

    data class BlockRow(
        override val key: String,
        override val chapter: InkNodeDetailDto,
        val block: InkBodyBlockDto,
        val orderIndex: Int,
    ) : NovelScrollRow

    data class ChapterEndRow(
        override val key: String,
        override val chapter: InkNodeDetailDto,
        val chapterTitle: String,
        val hasNextChapter: Boolean,
        val chapterEssays: List<InkEssaySummaryDto> = emptyList(),
        val hasTrailingEssaySections: Boolean = false,
    ) : NovelScrollRow

    data class VolumeEssaysRow(
        override val key: String,
        override val chapter: InkNodeDetailDto,
        val volumeTitle: String?,
        val essays: List<InkEssaySummaryDto>,
        val showBookEndWorkDetail: Boolean,
    ) : NovelScrollRow

    data class BookEssaysRow(
        override val key: String,
        override val chapter: InkNodeDetailDto,
        val essays: List<InkEssaySummaryDto>,
    ) : NovelScrollRow
}

/**
 * Native Ink Novel Stage supporting:
 * - Layout-invariant safe insets (0px body shift when toggling reader chrome or system bars)
 * - Site-aligned layout freeze (exact frozen image boxes, `ContentScale.Fit`, Scheme B floating
 *   image discussion entry, inline paragraph comment badges, isolated running footer clock)
 * - Direct cross-chapter page turning (paged modes) & continuous multi-chapter streaming (scroll mode)
 *   without intrusive "上一章 / 下一章" button cards
 * - Exact intra-chapter anchor & cloud/local restore across child navigation and cross-device sync
 * - Clean 3-zone tap (left 30% prev, center 40% chrome, right 30% next) + full-stage horizontal
 *   drag page turn + native free-range text selection with floating actions
 */
@Composable
internal fun NovelStage(
    workId: Int,
    work: InkWorkDetailDto?,
    nodeDetail: InkNodeDetailDto,
    hasPrevChapter: Boolean,
    hasNextChapter: Boolean,
    preparedPages: PreparedNovelPages?,
    pageLayouts: NovelPageLayouts,
    mediaPrefetch: ReaderMediaPrefetch,
    streamEpoch: Long,
    scrollAnchor: ReaderScrollAnchor?,
    scrollChapters: List<InkNodeDetailDto>,
    loadingNextScrollChapter: Boolean,
    chapterIndex: Int,
    totalChapters: Int,
    bookProgressIndex: BookProgressIndex,
    statusClockState: ReaderStatusClockState,
    initialStartFromEnd: Boolean,
    pendingRestore: PendingChapterRestore?,
    savedAnchor: InChapterMemoryAnchor?,
    jumpAnchor: ReaderJumpAnchor? = null,
    chapterBookmarks: List<InkBookmarkDto> = emptyList(),
    chromeVisible: Boolean,
    safeInsets: ReaderSafeInsets,
    frozenImageRegistry: ReaderFrozenImageRegistry,
    prefs: InkAppPreferences,
    readerTheme: InkReaderThemeId,
    endpoints: InkSiteEndpoints,
    pageTurnEvents: Flow<Int>,
    peekPrev: NovelChapterPeek? = null,
    peekNext: NovelChapterPeek? = null,
    firstNextPage: NovelChapterFirstPage? = null,
    acceptsInput: Boolean = true,
    layoutSessionStamp: String,
    onPageViewport: (Int, Int) -> Unit,
    pendingChapterTurn: ReaderChapterRequest? = null,
    preparedChapterTurn: PreparedNovelChapterTurn? = null,
    onRequestChapterTurn: (Int, Boolean, NovelTurnGesture, Long?) -> Unit,
    onChapterTurnMenu: (Long) -> Unit,
    onPreparedPages: (PreparedNovelPages) -> Unit,
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onAppendNextScrollChapter: () -> Unit,
    onOpenScrollWarning: (() -> Unit)?,
    onActiveScrollChapterChanged: (InkNodeDetailDto) -> Unit,
    onConsumeRestore: (episodeNodeId: String, token: Long) -> Unit,
    onConsumeJumpAnchor: (nonce: Int) -> Unit = {},
    onSaveScrollAnchor: (rowKey: String, offset: Int) -> Unit,
    onSaveMemoryAnchor: (episodeNodeId: String, anchor: InChapterMemoryAnchor) -> Unit,
    onOpenWorkDetail: () -> Unit,
    onOpenEssay: (essayId: Int) -> Unit = {},
    essaysIndex: NovelWorkEssaysIndex = NovelWorkEssaysIndex.Empty,
    onOpenChapterComments: (chapterNodeId: String, chapterTitle: String) -> Unit,
    onOpenBlockComments: (chapterNodeId: String, chapterTitle: String, block: InkBodyBlockDto) -> Unit,
    onOpenSupplementalMatch: (MatchedSupplementalTarget) -> Unit,
    onReportBlock: (chapterNodeId: String, block: InkBodyBlockDto) -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onVisibleProgress: (NovelVisibleProgressReport) -> Unit,
    onCurrentBookmarkState: (CurrentBookmarkSnapshot, List<InkBookmarkDto>) -> Unit = { _, _ -> },
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor = Color(readerTheme.bgHex)
    val surfaceColor = Color(readerTheme.surfaceHex)
    val inkColor = Color(readerTheme.inkHex)
    val mutedColor = Color(readerTheme.mutedHex)
    val accentColor = Color(readerTheme.accentHex)

    val chapterTitle = remember(nodeDetail.node) { InkFormatters.displayNodeTitle(nodeDetail.node) }
    val unitByBlockId = remember(nodeDetail.units) {
        nodeDetail.units.mapNotNull { u -> u.blockId?.let { it to u.id } }.toMap()
    }

    if (prefs.novelFlipMode == InkNovelFlipMode.SCROLL) {
        NovelScrollStage(
            workId = workId,
            work = work,
            nodeDetail = nodeDetail,
            scrollChapters = scrollChapters,
            streamEpoch = streamEpoch,
            scrollAnchor = scrollAnchor,
            onSaveScrollAnchor = onSaveScrollAnchor,
            loadingNextScrollChapter = loadingNextScrollChapter,
            chapterIndex = chapterIndex,
            totalChapters = totalChapters,
            bookProgressIndex = bookProgressIndex,
            statusClockState = statusClockState,
            pendingRestore = pendingRestore,
            savedAnchor = savedAnchor,
            jumpAnchor = jumpAnchor,
            chapterBookmarks = chapterBookmarks,
            chromeVisible = chromeVisible,
            acceptsInput = acceptsInput,
            safeInsets = safeInsets,
            frozenImageRegistry = frozenImageRegistry,
            prefs = prefs,
            readerTheme = readerTheme,
            bgColor = bgColor,
            surfaceColor = surfaceColor,
            inkColor = inkColor,
            mutedColor = mutedColor,
            accentColor = accentColor,
            endpoints = endpoints,
            pageTurnEvents = pageTurnEvents,
            onToggleChrome = onToggleChrome,
            onCloseChrome = onCloseChrome,
            onAppendNextScrollChapter = onAppendNextScrollChapter,
            onOpenScrollWarning = onOpenScrollWarning,
            onActiveScrollChapterChanged = onActiveScrollChapterChanged,
            onConsumeRestore = onConsumeRestore,
            onConsumeJumpAnchor = onConsumeJumpAnchor,
            onSaveMemoryAnchor = onSaveMemoryAnchor,
            onOpenWorkDetail = onOpenWorkDetail,
            onOpenEssay = onOpenEssay,
            essaysIndex = essaysIndex,
            onOpenChapterComments = onOpenChapterComments,
            onOpenBlockComments = onOpenBlockComments,
            onOpenSupplementalMatch = onOpenSupplementalMatch,
            onReportBlock = onReportBlock,
            onOpenImageLightbox = onOpenImageLightbox,
            onVisibleProgress = onVisibleProgress,
            onCurrentBookmarkState = onCurrentBookmarkState,
            onShowMessage = onShowMessage,
            modifier = modifier,
        )
    } else {
        // A chapter commit replaces the pointer handlers and animation state as one unit.
        key(nodeDetail.node.id, streamEpoch) {
            NovelPagedStage(
                workId = workId,
                work = work,
                nodeDetail = nodeDetail,
                hasPrevChapter = hasPrevChapter,
                hasNextChapter = hasNextChapter,
                committedPages = preparedPages,
                pageLayouts = pageLayouts,
                mediaPrefetch = mediaPrefetch,
                bookProgressIndex = bookProgressIndex,
                statusClockState = statusClockState,
                chapterTitle = chapterTitle,
                chapterIndex = chapterIndex,
                totalChapters = totalChapters,
                initialStartFromEnd = initialStartFromEnd,
                pendingRestore = pendingRestore,
                savedAnchor = savedAnchor,
                jumpAnchor = jumpAnchor,
                chapterBookmarks = chapterBookmarks,
                chromeVisible = chromeVisible,
                safeInsets = safeInsets,
                frozenImageRegistry = frozenImageRegistry,
                prefs = prefs,
                readerTheme = readerTheme,
                bgColor = bgColor,
                surfaceColor = surfaceColor,
                inkColor = inkColor,
                mutedColor = mutedColor,
                accentColor = accentColor,
                endpoints = endpoints,
                unitByBlockId = unitByBlockId,
                pageTurnEvents = pageTurnEvents,
                peekPrev = peekPrev,
                peekNext = peekNext,
                firstNextPage = firstNextPage,
                acceptsInput = acceptsInput,
                layoutSessionStamp = layoutSessionStamp,
                onPageViewport = onPageViewport,
                pendingChapterTurn = pendingChapterTurn,
                preparedChapterTurn = preparedChapterTurn,
                onRequestChapterTurn = onRequestChapterTurn,
                onChapterTurnMenu = onChapterTurnMenu,
                onPreparedPages = onPreparedPages,
                onToggleChrome = onToggleChrome,
                onCloseChrome = onCloseChrome,
                onConsumeRestore = onConsumeRestore,
                onConsumeJumpAnchor = onConsumeJumpAnchor,
                onSaveMemoryAnchor = onSaveMemoryAnchor,
                onOpenWorkDetail = onOpenWorkDetail,
                onOpenEssay = onOpenEssay,
                essaysIndex = essaysIndex,
                onOpenChapterComments = onOpenChapterComments,
                onOpenBlockComments = onOpenBlockComments,
                onOpenSupplementalMatch = onOpenSupplementalMatch,
                onReportBlock = onReportBlock,
                onOpenImageLightbox = onOpenImageLightbox,
                onVisibleProgress = onVisibleProgress,
                onCurrentBookmarkState = onCurrentBookmarkState,
                onShowMessage = onShowMessage,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun NovelScrollStage(
    workId: Int,
    work: InkWorkDetailDto?,
    nodeDetail: InkNodeDetailDto,
    scrollChapters: List<InkNodeDetailDto>,
    streamEpoch: Long,
    scrollAnchor: ReaderScrollAnchor?,
    onSaveScrollAnchor: (String, Int) -> Unit,
    loadingNextScrollChapter: Boolean,
    chapterIndex: Int,
    totalChapters: Int,
    bookProgressIndex: BookProgressIndex,
    statusClockState: ReaderStatusClockState,
    pendingRestore: PendingChapterRestore?,
    savedAnchor: InChapterMemoryAnchor?,
    jumpAnchor: ReaderJumpAnchor?,
    chapterBookmarks: List<InkBookmarkDto>,
    chromeVisible: Boolean,
    acceptsInput: Boolean,
    safeInsets: ReaderSafeInsets,
    frozenImageRegistry: ReaderFrozenImageRegistry,
    prefs: InkAppPreferences,
    readerTheme: InkReaderThemeId,
    bgColor: Color,
    surfaceColor: Color,
    inkColor: Color,
    mutedColor: Color,
    accentColor: Color,
    endpoints: InkSiteEndpoints,
    pageTurnEvents: Flow<Int>,
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onAppendNextScrollChapter: () -> Unit,
    onOpenScrollWarning: (() -> Unit)?,
    onActiveScrollChapterChanged: (InkNodeDetailDto) -> Unit,
    onConsumeRestore: (episodeNodeId: String, token: Long) -> Unit,
    onConsumeJumpAnchor: (nonce: Int) -> Unit = {},
    onSaveMemoryAnchor: (episodeNodeId: String, anchor: InChapterMemoryAnchor) -> Unit,
    onOpenWorkDetail: () -> Unit,
    onOpenEssay: (essayId: Int) -> Unit,
    essaysIndex: NovelWorkEssaysIndex,
    onOpenChapterComments: (chapterNodeId: String, chapterTitle: String) -> Unit,
    onOpenBlockComments: (chapterNodeId: String, chapterTitle: String, block: InkBodyBlockDto) -> Unit,
    onOpenSupplementalMatch: (MatchedSupplementalTarget) -> Unit,
    onReportBlock: (chapterNodeId: String, block: InkBodyBlockDto) -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onVisibleProgress: (NovelVisibleProgressReport) -> Unit,
    onCurrentBookmarkState: (CurrentBookmarkSnapshot, List<InkBookmarkDto>) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = rememberIgngHaptics()

    val effectiveChapters = remember(scrollChapters, nodeDetail) {
        if (scrollChapters.isNotEmpty()) scrollChapters else listOf(nodeDetail)
    }
    val streamRootId = effectiveChapters.first().node.id
    val readableIds = remember(work?.nodes, work?.readingSequence) {
        work?.readableDirectoryNodes()?.map { it.id }.orEmpty()
    }
    val rows = remember(effectiveChapters, readableIds, chapterIndex, essaysIndex) {
        var globalOrder = 0
        buildList<NovelScrollRow> {
            effectiveChapters.forEach { ch ->
                val chId = ch.node.id
                val chTitle = InkFormatters.displayNodeTitle(ch.node)
                val resolvedIdx = readableIds.indexOf(chId).takeIf { it >= 0 } ?: chapterIndex
                val hasNext = ch.next != null || (resolvedIdx in readableIds.indices && resolvedIdx + 1 < readableIds.size)
                val essaysBundle = essaysIndex.resolveForChapter(
                    chapterNodeId = chId,
                    chapterParentId = ch.node.parentId,
                    hasNextChapter = hasNext,
                )
                add(
                    NovelScrollRow.HeaderRow(
                        key = "hdr_$chId",
                        chapter = ch,
                        chapterTitle = chTitle,
                        chapterIndex = resolvedIdx,
                    ),
                )
                ch.node.blocks.forEachIndexed { bIdx, block ->
                    add(
                        NovelScrollRow.BlockRow(
                            key = "blk_${chId}_${block.id.ifBlank { bIdx.toString() }}",
                            chapter = ch,
                            block = block,
                            orderIndex = globalOrder++,
                        ),
                    )
                }
                add(
                    NovelScrollRow.ChapterEndRow(
                        key = "end_$chId",
                        chapter = ch,
                        chapterTitle = chTitle,
                        hasNextChapter = hasNext,
                        chapterEssays = essaysBundle.chapterEssays,
                        hasTrailingEssaySections = essaysBundle.hasTrailingEssayPages,
                    ),
                )
                if (essaysBundle.hasVolumeEssays) {
                    add(
                        NovelScrollRow.VolumeEssaysRow(
                            key = "vol_essays_${chId}_${essaysBundle.volumeId.orEmpty()}",
                            chapter = ch,
                            volumeTitle = essaysBundle.volumeTitle,
                            essays = essaysBundle.volumeEssays,
                            showBookEndWorkDetail = !hasNext && !essaysBundle.hasBookEssays,
                        ),
                    )
                }
                if (essaysBundle.hasBookEssays) {
                    add(
                        NovelScrollRow.BookEssaysRow(
                            key = "book_essays_$chId",
                            chapter = ch,
                            essays = essaysBundle.bookEssays,
                        ),
                    )
                }
            }
        }
    }
    val unitsByChapterId = remember(effectiveChapters) {
        effectiveChapters.associate { ch ->
            ch.node.id to ch.units.mapNotNull { u -> u.blockId?.let { it to u.id } }.toMap()
        }
    }
    val chapterByBlockId = remember(effectiveChapters) {
        buildMap<String, InkNodeDetailDto> {
            effectiveChapters.forEach { ch ->
                ch.node.blocks.forEach { blk ->
                    if (blk.id.isNotBlank()) put(blk.id, ch)
                }
            }
        }
    }

    val latestAppendNext by rememberUpdatedState(onAppendNextScrollChapter)
    val latestActiveChapterChanged by rememberUpdatedState(onActiveScrollChapterChanged)
    val latestOnVisibleProgress by rememberUpdatedState(onVisibleProgress)
    val latestOnSaveScrollAnchor by rememberUpdatedState(onSaveScrollAnchor)
    val rowsByKey = remember(rows) { rows.withIndex().associateBy { it.value.key } }
    val latestOnSaveAnchor by rememberUpdatedState(onSaveMemoryAnchor)
    val latestOnCurrentBookmarkState by rememberUpdatedState(onCurrentBookmarkState)

    key(streamEpoch) {
        val rowIndex = scrollAnchor?.let { rowsByKey[it.rowKey]?.index }
        val semanticIndex = savedAnchor?.blockId?.let { anchorId ->
            rows.indexOfFirst { it is NovelScrollRow.BlockRow && it.chapter.node.id == nodeDetail.node.id && it.block.id == anchorId }
                .takeIf { it >= 0 }
        }
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = rowIndex ?: semanticIndex ?: 0,
            initialFirstVisibleItemScrollOffset = if (rowIndex != null) scrollAnchor?.offsetPx ?: 0 else 0,
        )
        val registry = remember { NovelSelectableRegistry() }

        var selectionRange by remember { mutableStateOf<TextSelectionRange?>(null) }
        LaunchedEffect(acceptsInput) {
            if (!acceptsInput) selectionRange = null
        }
        IgngLocalBackHandler(enabled = selectionRange != null) { selectionRange = null }
        var stageSize by remember { mutableStateOf(IntSize.Zero) }
        var lastReportedChapterId by remember { mutableStateOf(nodeDetail.node.id) }
        var appliedJumpNonce by remember { mutableIntStateOf(0) }
        var activeBookmarkChapterId by remember { mutableStateOf(nodeDetail.node.id) }
        var activeBookmarkBlock by remember { mutableStateOf<InkBodyBlockDto?>(nodeDetail.node.blocks.firstOrNull()) }
        var activeBookmarkProgress by remember { mutableStateOf(0.0) }
        var activeFooterChapterId by remember { mutableStateOf(nodeDetail.node.id) }
        var activeFooterChapterIndex by remember { mutableIntStateOf(chapterIndex) }
        var activeFooterHasNext by remember {
            mutableStateOf(
                nodeDetail.next != null || (totalChapters > 0 && chapterIndex < totalChapters - 1),
            )
        }
        var activeFooterRatio by remember { mutableStateOf(0.0) }
        var activeFooterAtEnd by remember { mutableStateOf(false) }

        val latestSelection by rememberUpdatedState(selectionRange)
        val latestChromeVisible by rememberUpdatedState(chromeVisible)
        val latestOnToggleChrome by rememberUpdatedState(onToggleChrome)
        val latestOnCloseChrome by rememberUpdatedState(onCloseChrome)

        // Restore saved/cloud block position inside the active continuous scroll stream (L1 -> L2 -> L3)
        LaunchedEffect(pendingRestore?.token, rows) {
            val req = pendingRestore ?: return@LaunchedEffect
            val chapterBlockRows = rows.withIndex().filter { (_, r) ->
                r is NovelScrollRow.BlockRow && r.chapter.node.id == req.episodeNodeId
            }
            if (rows.none { it.chapter.node.id == req.episodeNodeId }) return@LaunchedEffect

            // L1: exact blockId
            var targetIdx = if (!req.blockId.isNullOrBlank()) {
                chapterBlockRows.firstOrNull { (_, r) ->
                    (r as NovelScrollRow.BlockRow).block.id == req.blockId
                }?.index ?: -1
            } else {
                -1
            }
            var subFraction = req.offset.coerceIn(0.0, 0.999)

            // L2: textQuote self-healing after author edit
            if (targetIdx < 0 && !req.textQuoteExact.isNullOrBlank() && chapterBlockRows.isNotEmpty()) {
                val chapterBlocks = chapterBlockRows.map { (it.value as NovelScrollRow.BlockRow).block }
                val hit = findBlockCharOffsetByQuote(chapterBlocks, req.textQuotePrefix, req.textQuoteExact)
                if (hit != null) {
                    val (matchedBid, matchedChar) = hit
                    val matchedRow = chapterBlockRows.firstOrNull { (_, r) ->
                        (r as NovelScrollRow.BlockRow).block.id == matchedBid
                    }
                    if (matchedRow != null) {
                        targetIdx = matchedRow.index
                        val len = (matchedRow.value as NovelScrollRow.BlockRow).block.plainText().length.coerceAtLeast(1)
                        subFraction = (matchedChar.toDouble() / len.toDouble()).coerceIn(0.0, 0.999)
                    }
                }
            }

            // L3: chapterProgress ratio fallback
            if (targetIdx < 0 && req.chapterProgress > 0.0 && chapterBlockRows.isNotEmpty()) {
                val pick = ((chapterBlockRows.size - 1) * req.chapterProgress.coerceIn(0.0, 1.0))
                    .toInt()
                    .coerceIn(0, chapterBlockRows.lastIndex)
                targetIdx = chapterBlockRows[pick].index
                subFraction = 0.0
            }

            if (targetIdx < 0) {
                targetIdx = rows.indexOfFirst { it.chapter.node.id == req.episodeNodeId }
            }
            if (targetIdx >= 0) {
                listState.scrollToItem(targetIdx, 0)
                if (subFraction > 0.02) {
                    withFrameNanos { }
                    val itemInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIdx }
                    val px = ((itemInfo?.size ?: 0) * subFraction).toInt().coerceAtLeast(0)
                    if (px > 0) {
                        listState.scrollToItem(targetIdx, px)
                    }
                }
            }
            onConsumeRestore(req.episodeNodeId, req.token)
        }

        // Apply exact bookmark jump inside the continuous novel scroll stream
        LaunchedEffect(jumpAnchor?.nonce, rows) {
            val anchor = jumpAnchor ?: return@LaunchedEffect
            if (anchor.nonce == appliedJumpNonce) return@LaunchedEffect
            if (rows.none { it.chapter.node.id == anchor.nodeId }) return@LaunchedEffect
            appliedJumpNonce = anchor.nonce
            val byBlock = anchor.blockId?.takeIf { it.isNotBlank() }?.let { bid ->
                rows.indexOfFirst {
                    it is NovelScrollRow.BlockRow &&
                        it.chapter.node.id == anchor.nodeId &&
                        it.block.id == bid
                }
            } ?: -1
            val targetIdx = if (byBlock >= 0) byBlock else rows.indexOfFirst { it.chapter.node.id == anchor.nodeId }
            if (targetIdx >= 0) {
                listState.scrollToItem(targetIdx)
                val targetRow = rows.getOrNull(targetIdx)
                activeBookmarkChapterId = anchor.nodeId
                activeBookmarkBlock = (targetRow as? NovelScrollRow.BlockRow)?.block
                    ?: targetRow?.chapter?.node?.blocks?.firstOrNull()
            }
            onConsumeJumpAnchor(anchor.nonce)
        }

        LaunchedEffect(activeBookmarkChapterId, activeBookmarkBlock?.id, activeBookmarkProgress, chapterBookmarks) {
            val bid = activeBookmarkBlock?.id?.takeIf { it.isNotBlank() }
            val matched = chapterBookmarks.filter { bm ->
                if (bm.nodeId != activeBookmarkChapterId) {
                    false
                } else {
                    val bmBid = bm.blockId?.takeIf { it.isNotBlank() }
                    if (bid != null) bmBid == bid else bmBid == null
                }
            }
            latestOnCurrentBookmarkState(
                CurrentBookmarkSnapshot(
                    nodeId = activeBookmarkChapterId,
                    blockId = bid,
                    charOffset = 0,
                    progressRatio = activeBookmarkProgress,
                    excerpt = extractBlockExcerpt(activeBookmarkBlock, 0),
                ),
                matched,
            )
        }

        // Dismiss active text selection cleanly when user begins scrolling
        LaunchedEffect(listState.isScrollInProgress) {
            if (listState.isScrollInProgress && selectionRange != null) {
                selectionRange = null
            }
        }

        // Volume key scroll support
        LaunchedEffect(pageTurnEvents, rows.size) {
            pageTurnEvents.collectLatest { dir ->
                selectionRange = null
                val targetIdx = (listState.firstVisibleItemIndex + if (dir > 0) 3 else -3)
                    .coerceIn(0, (rows.size - 1).coerceAtLeast(0))
                listState.animateScrollToItem(targetIdx)
            }
        }

        // Track active chapter, focus-line intra-block anchor, per-unit visible ranges & auto-append next chapter
        LaunchedEffect(listState, rows, effectiveChapters) {
            snapshotFlow {
                val layoutInfo = listState.layoutInfo
                NovelScrollViewportSnapshot(
                    visibleItems = layoutInfo.visibleItemsInfo.mapNotNull { info ->
                        val k = info.key as? String ?: return@mapNotNull null
                        NovelScrollVisibleItem(key = k, offsetPx = info.offset, sizePx = info.size)
                    },
                    viewportStartPx = layoutInfo.viewportStartOffset,
                    viewportEndPx = layoutInfo.viewportEndOffset,
                    firstVisibleIndex = listState.firstVisibleItemIndex,
                    firstVisibleOffsetPx = listState.firstVisibleItemScrollOffset,
                    canScrollForward = listState.canScrollForward,
                )
            }.collect { snap ->
                val resolvedVisible = snap.visibleItems.mapNotNull { item ->
                    val row = rowsByKey[item.key]?.value ?: return@mapNotNull null
                    item to row
                }
                if (resolvedVisible.isEmpty()) return@collect
                val visibleRows = resolvedVisible.map { it.second }
                val firstIdx = snap.firstVisibleIndex
                val firstOffsetPx = snap.firstVisibleOffsetPx
                val vpStart = snap.viewportStartPx
                val vpEnd = snap.viewportEndPx.coerceAtLeast(vpStart + 1)
                val focusY = vpStart + ((vpEnd - vpStart) * 0.15f).toInt()

                val focusRowPair = resolvedVisible.firstOrNull { (item, _) ->
                    item.offsetPx <= focusY && (item.offsetPx + item.sizePx) > focusY
                } ?: resolvedVisible.first()

                val topChapter = focusRowPair.second.chapter
                val topChapterId = topChapter.node.id
                if (topChapterId != lastReportedChapterId) {
                    lastReportedChapterId = topChapterId
                    latestActiveChapterChanged(topChapter)
                }

                val topChapterIdx = readableIds.indexOf(topChapterId).takeIf { it >= 0 } ?: chapterIndex
                val topChapterHasNext = topChapter.next != null ||
                    (topChapterIdx in readableIds.indices && topChapterIdx + 1 < readableIds.size)
                val topChapterEndVisible = visibleRows.any {
                    (it is NovelScrollRow.ChapterEndRow ||
                        it is NovelScrollRow.VolumeEssaysRow ||
                        it is NovelScrollRow.BookEssaysRow) &&
                        it.chapter.node.id == topChapterId
                }

                val validMap = unitsByChapterId[topChapterId].orEmpty()
                val visibleBlockPairsInChapter = resolvedVisible.mapNotNull { (item, row) ->
                    val br = row as? NovelScrollRow.BlockRow ?: return@mapNotNull null
                    if (br.chapter.node.id != topChapterId) null else item to br.block
                }
                val visibleBlocksInChapter = visibleBlockPairsInChapter.map { it.second }
                val focusBlockPair = visibleBlockPairsInChapter.firstOrNull { (item, blk) ->
                    blk.id in validMap && item.offsetPx <= focusY && (item.offsetPx + item.sizePx) > focusY
                } ?: visibleBlockPairsInChapter.firstOrNull { (_, blk) -> blk.id in validMap }

                val firstVisibleBlock = focusBlockPair?.second
                    ?: visibleBlocksInChapter.firstOrNull()
                    ?: topChapter.node.blocks.firstOrNull()
                val lastVisibleBlockId = visibleBlocksInChapter.lastOrNull()?.id
                val chBlocks = topChapter.node.blocks
                val chProgress = when {
                    topChapterEndVisible || chBlocks.isEmpty() -> 1.0
                    lastVisibleBlockId == null -> 0.0
                    else -> {
                        val lastPos = chBlocks.indexOfFirst { it.id == lastVisibleBlockId }
                        if (lastPos < 0) 0.0
                        else ((lastPos + 1).toDouble() / chBlocks.size.toDouble()).coerceIn(0.0, 1.0)
                    }
                }
                val atChapterEnd = topChapterEndVisible || (!snap.canScrollForward && !topChapterHasNext)
                val effectiveChProgress = if (atChapterEnd) 1.0 else chProgress
                activeBookmarkChapterId = topChapterId
                activeBookmarkBlock = firstVisibleBlock
                activeBookmarkProgress = effectiveChProgress
                activeFooterChapterId = topChapterId
                activeFooterChapterIndex = topChapterIdx
                activeFooterHasNext = topChapterHasNext
                activeFooterRatio = effectiveChProgress
                activeFooterAtEnd = atChapterEnd

                val unitRanges = visibleBlockPairsInChapter.mapNotNull { (item, blk) ->
                    val uid = validMap[blk.id] ?: return@mapNotNull null
                    val h = item.sizePx.coerceAtLeast(1).toDouble()
                    val s = ((vpStart - item.offsetPx).toDouble() / h).coerceIn(0.0, 0.99)
                    val e = ((vpEnd - item.offsetPx).toDouble() / h).coerceIn(s + 0.01, 1.0)
                    Triple(uid, s, e)
                }

                val progressBlockId: String?
                val progressOffset: Double
                val progressCharOffset: Int
                val progressQuote: InkTextQuoteDto?
                if (focusBlockPair != null) {
                    val (item, blk) = focusBlockPair
                    progressBlockId = blk.id
                    val frac = if (item.sizePx > 0) {
                        ((focusY - item.offsetPx).toDouble() / item.sizePx.toDouble()).coerceIn(0.0, 0.999)
                    } else 0.0
                    progressOffset = frac
                    val plain = blk.plainText()
                    progressCharOffset = (frac * plain.length.toDouble()).toInt().coerceIn(0, plain.length)
                    progressQuote = extractTextQuote(plain, progressCharOffset)
                } else if (atChapterEnd) {
                    val (bid, off) = extractLastValidChapterProgress(topChapter, validMap.keys)
                    progressBlockId = bid
                    progressOffset = off
                    val blk = bid?.let { id -> chBlocks.firstOrNull { it.id == id } }
                    val plain = blk?.plainText().orEmpty()
                    progressCharOffset = plain.length
                    progressQuote = extractTextQuote(plain, (plain.length - 1).coerceAtLeast(0))
                } else {
                    progressBlockId = null
                    progressOffset = 0.0
                    progressCharOffset = 0
                    progressQuote = null
                }

                val bookSnap = bookProgressIndex.compute(
                    nodeId = topChapterId,
                    chapterIndex = topChapterIdx,
                    chapterRatio = effectiveChProgress,
                    atEndOfChapter = atChapterEnd,
                    hasNextChapter = topChapterHasNext,
                )
                latestOnVisibleProgress(
                    NovelVisibleProgressReport(
                        chapterNodeId = topChapterId,
                        blockId = progressBlockId,
                        offset = progressOffset,
                        charOffset = progressCharOffset,
                        textQuote = progressQuote,
                        chapterProgress = effectiveChProgress,
                        bookProgress = (bookSnap.percent / 100.0).coerceIn(0.0, 1.0),
                        visibleUnitRanges = unitRanges,
                    ),
                )
                latestOnSaveScrollAnchor(visibleRows.first().key, firstOffsetPx)
                latestOnSaveAnchor(
                    streamRootId,
                    InChapterMemoryAnchor(
                        blockId = progressBlockId,
                        charOffset = progressCharOffset,
                        offset = progressOffset,
                        scrollItemIndex = firstIdx,
                        scrollItemOffsetPx = firstOffsetPx,
                    ),
                )
                if (topChapterId != streamRootId && progressBlockId != null) {
                    latestOnSaveAnchor(
                        topChapterId,
                        InChapterMemoryAnchor(
                            blockId = progressBlockId,
                            charOffset = progressCharOffset,
                            offset = progressOffset,
                        ),
                    )
                }

                val lastVisibleIdx = rowsByKey[visibleRows.last().key]?.index ?: -1
                val lastChapter = effectiveChapters.lastOrNull()
                val lastIdxInWork = lastChapter?.let { readableIds.indexOf(it.node.id) } ?: -1
                val hasMoreAfterLast = lastChapter != null && (
                    lastChapter.next != null ||
                        (lastIdxInWork >= 0 && lastIdxInWork + 1 < readableIds.size)
                    )
                if (hasMoreAfterLast && lastVisibleIdx >= (rows.lastIndex - 3).coerceAtLeast(0)) {
                    latestAppendNext()
                }
            }
        }

        registry.trackRevision = selectionRange != null
        val resolvedSelection = if (selectionRange == null) {
            null
        } else {
            val rev = registry.revision
            remember(selectionRange, rev) {
                registry.resolveSelection(selectionRange)
            }
        }

        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .background(bgColor)
                .onGloballyPositioned { registry.stageCoordinates = it }
                .onSizeChanged { stageSize = it },
        ) {
            val contentWidthPx = with(density) {
                (maxWidth - safeInsets.start - safeInsets.end - (prefs.horizontalMarginDp * 2).dp)
                    .toPx()
                    .toInt()
                    .coerceAtLeast(120)
            }
            val contentHeightPx = with(density) {
                (maxHeight - safeInsets.top - safeInsets.bottom)
                    .toPx()
                    .toInt()
                    .coerceAtLeast(240)
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(registry, acceptsInput) {
                        if (!acceptsInput) return@pointerInput
                        awaitEachGesture {
                            // Same rationale as the paged stage: child clickables consume DOWN, so
                            // scrolling/tap gestures started over them must still reach this parent.
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val pointerId = down.id
                            val startPos = down.position
                            val touchSlop = viewConfiguration.touchSlop
                            val longPressMs = viewConfiguration.longPressTimeoutMillis
                            var pointerUp: PointerInputChange? = null

                            val endedBeforeTimeout = this.withTimeoutOrNull(longPressMs) {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                    if (change.isConsumed) return@withTimeoutOrNull false
                                    if (!change.pressed) {
                                        pointerUp = change
                                        return@withTimeoutOrNull false
                                    }
                                    if (hypot(change.position.x - startPos.x, change.position.y - startPos.y) > touchSlop) {
                                        return@withTimeoutOrNull false
                                    }
                                }
                                false
                            }

                            if (endedBeforeTimeout == null) {
                                if (!latestChromeVisible) {
                                    val hit = registry.findInitialSelectionAt(
                                        stageOffset = startPos,
                                        verticalTolerancePx = with(density) { 20.dp.toPx() },
                                    )
                                    if (hit != null) {
                                        haptic(IgngHapticKind.Confirm)
                                        selectionRange = hit
                                        val anchor = hit.anchor
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                            if (!change.pressed) {
                                                change.consume()
                                                break
                                            }
                                            change.consume()
                                            val focus = registry.resolveClosestPoint(change.position, isEndHandle = true)
                                            if (focus != null) {
                                                val candidate = TextSelectionRange(
                                                    anchor = anchor,
                                                    focus = focus,
                                                    originChunkKey = anchor.chunkKey,
                                                )
                                                if (!candidate.isEmpty && candidate != selectionRange) {
                                                    haptic(IgngHapticKind.Tick)
                                                    selectionRange = candidate
                                                }
                                            }
                                        }
                                    }
                                }
                                return@awaitEachGesture
                            }

                            val up = pointerUp ?: return@awaitEachGesture
                            if (up.isConsumed) return@awaitEachGesture
                            when {
                                latestSelection != null -> selectionRange = null
                                latestChromeVisible -> latestOnCloseChrome()
                                else -> latestOnToggleChrome()
                            }
                        }
                    },
                contentPadding = PaddingValues(
                    start = safeInsets.start + prefs.horizontalMarginDp.dp,
                    end = safeInsets.end + prefs.horizontalMarginDp.dp,
                    top = safeInsets.top + 18.dp,
                    bottom = 48.dp + safeInsets.bottom,
                ),
                verticalArrangement = Arrangement.spacedBy(prefs.paragraphGapDp.dp),
            ) {
                items(
                    items = rows,
                    key = { it.key },
                ) { row ->
                    when (row) {
                        is NovelScrollRow.HeaderRow -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp, bottom = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = row.chapterTitle,
                                    style = chapterHeadingStyle(prefs, inkColor),
                                )
                                Text(
                                    text = "第 ${row.chapterIndex + 1} / ${totalChapters.coerceAtLeast(1)} 章",
                                    style = IgngTheme.type.meta,
                                    color = mutedColor,
                                )
                            }
                        }

                        is NovelScrollRow.BlockRow -> {
                            val ch = row.chapter
                            val chTitle = InkFormatters.displayNodeTitle(ch.node)
                            val count = if (prefs.showParagraphComments) {
                                ch.commentCounts.blocks[row.block.id] ?: 0
                            } else {
                                0
                            }
                            NovelScrollBlockView(
                                chunkKey = "scroll_${row.key}",
                                orderIndex = row.orderIndex,
                                workId = workId,
                                block = row.block,
                                nodeDetail = ch,
                                contentWidthPx = contentWidthPx,
                                contentHeightPx = contentHeightPx,
                                frozenImageRegistry = frozenImageRegistry,
                                prefs = prefs,
                                readerTheme = readerTheme,
                                inkColor = inkColor,
                                mutedColor = mutedColor,
                                accentColor = accentColor,
                                surfaceColor = surfaceColor,
                                endpoints = endpoints,
                                commentCount = count,
                                registry = registry,
                                onOpenBlockComments = {
                                    onOpenBlockComments(ch.node.id, chTitle, row.block)
                                },
                                onOpenImageLightbox = onOpenImageLightbox,
                            )
                        }

                        is NovelScrollRow.ChapterEndRow -> {
                            if (row.hasNextChapter || row.hasTrailingEssaySections) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ChapterEndMark(
                                        chapterCommentCount = row.chapter.commentCounts.chapter,
                                        mutedColor = mutedColor,
                                        interactive = true,
                                        onOpenChapterComments = {
                                            onOpenChapterComments(row.chapter.node.id, row.chapterTitle)
                                        },
                                    )
                                    if (row.chapterEssays.isNotEmpty()) {
                                        ChapterEssaysInlineSection(
                                            essays = row.chapterEssays,
                                            prefs = prefs,
                                            isDark = readerTheme.isDark,
                                            inkColor = inkColor,
                                            mutedColor = mutedColor,
                                            surfaceColor = surfaceColor,
                                            accentColor = accentColor,
                                            interactive = true,
                                            onOpenEssay = onOpenEssay,
                                        )
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (row.chapterEssays.isNotEmpty()) {
                                        ChapterEssaysInlineSection(
                                            essays = row.chapterEssays,
                                            prefs = prefs,
                                            isDark = readerTheme.isDark,
                                            inkColor = inkColor,
                                            mutedColor = mutedColor,
                                            surfaceColor = surfaceColor,
                                            accentColor = accentColor,
                                            interactive = true,
                                            onOpenEssay = onOpenEssay,
                                        )
                                    }
                                    BookEndFooter(
                                        isCompleted = work?.metadata?.completion == "COMPLETED",
                                        chapterCommentCount = row.chapter.commentCounts.chapter,
                                        inkColor = inkColor,
                                        mutedColor = mutedColor,
                                        surfaceColor = surfaceColor,
                                        accentColor = accentColor,
                                        interactive = true,
                                        onOpenChapterComments = {
                                            onOpenChapterComments(row.chapter.node.id, row.chapterTitle)
                                        },
                                        onOpenWorkDetail = onOpenWorkDetail,
                                    )
                                }
                            }
                        }

                        is NovelScrollRow.VolumeEssaysRow -> {
                            val isCompleted = work?.metadata?.completion == "COMPLETED"
                            NovelScrollEssayInterlude(
                                eyebrow = "卷末随笔",
                                heading = row.volumeTitle?.takeIf { it.isNotBlank() } ?: "本卷随笔",
                                subtitle = "本卷正文已结束 · 共 ${row.essays.size} 篇随笔，点击阅读全文",
                                essays = row.essays,
                                prefs = prefs,
                                isDark = readerTheme.isDark,
                                inkColor = inkColor,
                                mutedColor = mutedColor,
                                surfaceColor = surfaceColor,
                                accentColor = accentColor,
                                showBookEndWorkDetail = row.showBookEndWorkDetail,
                                isCompleted = isCompleted,
                                onOpenEssay = onOpenEssay,
                                onOpenWorkDetail = onOpenWorkDetail,
                            )
                        }

                        is NovelScrollRow.BookEssaysRow -> {
                            val isCompleted = work?.metadata?.completion == "COMPLETED"
                            NovelScrollEssayInterlude(
                                eyebrow = if (isCompleted) "全书完 · 全书随笔" else "已读到最新一章 · 全书随笔",
                                heading = "全书随笔",
                                subtitle = "共 ${row.essays.size} 篇创作随笔，点击阅读全文",
                                essays = row.essays,
                                prefs = prefs,
                                isDark = readerTheme.isDark,
                                inkColor = inkColor,
                                mutedColor = mutedColor,
                                surfaceColor = surfaceColor,
                                accentColor = accentColor,
                                showBookEndWorkDetail = true,
                                isCompleted = isCompleted,
                                onOpenEssay = onOpenEssay,
                                onOpenWorkDetail = onOpenWorkDetail,
                            )
                        }
                    }
                }

                if (onOpenScrollWarning != null && !loadingNextScrollChapter) {
                    item(key = "next_reading_warning") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                            IgngButton(
                                text = "查看下一章的阅读提示",
                                style = IgngButtonStyle.Secondary,
                                compact = true,
                                onClick = onOpenScrollWarning,
                            )
                        }
                    }
                }
                if (loadingNextScrollChapter) {
                    item(key = "scroll_next_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "正在加载下一章…",
                                style = IgngTheme.type.meta,
                                color = mutedColor,
                            )
                        }
                    }
                }
            }

            // Docked running footer matching paged mode geometry (Plan A: left book progress, right clock + battery icon)
            val scrollFooterLabel = remember(
                bookProgressIndex,
                activeFooterChapterId,
                activeFooterChapterIndex,
                activeFooterRatio,
                activeFooterAtEnd,
                activeFooterHasNext,
                totalChapters,
            ) {
                val snapshot = bookProgressIndex.compute(
                    nodeId = activeFooterChapterId,
                    chapterIndex = activeFooterChapterIndex,
                    chapterRatio = activeFooterRatio,
                    atEndOfChapter = activeFooterAtEnd,
                    hasNextChapter = activeFooterHasNext,
                )
                formatNovelScrollFooterProgress(
                    snapshot = snapshot,
                    chapterIndex = activeFooterChapterIndex,
                    totalChapters = totalChapters,
                    chapterRatio = activeFooterRatio,
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, bgColor),
                            ),
                        ),
                )
                NovelRunningFooter(
                    progressLabel = scrollFooterLabel,
                    statusClockState = statusClockState,
                    mutedColor = mutedColor,
                    bgColor = bgColor,
                    isDark = readerTheme.isDark,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(bgColor)
                        .padding(
                            start = safeInsets.start + prefs.horizontalMarginDp.dp,
                            end = safeInsets.end + prefs.horizontalMarginDp.dp,
                            bottom = safeInsets.bottom + 8.dp,
                        )
                        .height(22.dp),
                )
            }

            if (resolvedSelection != null) {
                val selChapter = chapterByBlockId[resolvedSelection.targetBlock.id] ?: nodeDetail
                val selChapterTitle = InkFormatters.displayNodeTitle(selChapter.node)
                val targetCount = selChapter.commentCounts.blocks[resolvedSelection.targetBlock.id] ?: 0
                NovelSelectionOverlay(
                    selection = resolvedSelection,
                    registry = registry,
                    stageSize = stageSize,
                    safeInsets = safeInsets,
                    readerTheme = readerTheme,
                    work = work,
                    chapterTitle = selChapterTitle,
                    targetBlockCommentCount = targetCount,
                    onUpdateRange = { selectionRange = it },
                    onDismiss = { selectionRange = null },
                    onCopy = { text ->
                        copyTextToClipboard(context, "Ink 摘录", text)
                        onShowMessage("已复制 ${text.length} 字")
                    },
                    onCopyExcerptWithSource = { formatted ->
                        copyTextToClipboard(context, "Ink 摘录", formatted)
                        onShowMessage("已复制带出处摘录")
                    },
                    onShare = { formatted -> launchTextShare(context, formatted) },
                    onOpenBlockComments = { block ->
                        onOpenBlockComments(selChapter.node.id, selChapterTitle, block)
                    },
                    onSelectWholeParagraph = {
                        selectionRange?.let { selectionRange = registry.selectWholeParagraphRange(it) }
                    },
                    onOpenSupplementalMatch = onOpenSupplementalMatch,
                    onLookupText = { q -> launchTextLookup(context, q, readerTheme.isDark) },
                    onWebSearch = { q -> launchWebSearch(context, q, readerTheme.isDark) },
                    onReportBlock = { block -> onReportBlock(selChapter.node.id, block) },
                )
            }
        }
    }
}

@Composable
private fun NovelPagedStage(
    workId: Int,
    work: InkWorkDetailDto?,
    nodeDetail: InkNodeDetailDto,
    hasPrevChapter: Boolean,
    hasNextChapter: Boolean,
    committedPages: PreparedNovelPages?,
    pageLayouts: NovelPageLayouts,
    mediaPrefetch: ReaderMediaPrefetch,
    bookProgressIndex: BookProgressIndex,
    statusClockState: ReaderStatusClockState,
    chapterTitle: String,
    chapterIndex: Int,
    totalChapters: Int,
    initialStartFromEnd: Boolean,
    pendingRestore: PendingChapterRestore?,
    savedAnchor: InChapterMemoryAnchor?,
    jumpAnchor: ReaderJumpAnchor?,
    chapterBookmarks: List<InkBookmarkDto>,
    chromeVisible: Boolean,
    safeInsets: ReaderSafeInsets,
    frozenImageRegistry: ReaderFrozenImageRegistry,
    prefs: InkAppPreferences,
    readerTheme: InkReaderThemeId,
    bgColor: Color,
    surfaceColor: Color,
    inkColor: Color,
    mutedColor: Color,
    accentColor: Color,
    endpoints: InkSiteEndpoints,
    unitByBlockId: Map<String, String>,
    pageTurnEvents: Flow<Int>,
    peekPrev: NovelChapterPeek?,
    peekNext: NovelChapterPeek?,
    firstNextPage: NovelChapterFirstPage?,
    acceptsInput: Boolean,
    layoutSessionStamp: String,
    onPageViewport: (Int, Int) -> Unit,
    pendingChapterTurn: ReaderChapterRequest?,
    preparedChapterTurn: PreparedNovelChapterTurn?,
    onRequestChapterTurn: (Int, Boolean, NovelTurnGesture, Long?) -> Unit,
    onChapterTurnMenu: (Long) -> Unit,
    onPreparedPages: (PreparedNovelPages) -> Unit,
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onConsumeRestore: (episodeNodeId: String, token: Long) -> Unit,
    onConsumeJumpAnchor: (nonce: Int) -> Unit = {},
    onSaveMemoryAnchor: (episodeNodeId: String, anchor: InChapterMemoryAnchor) -> Unit,
    onOpenWorkDetail: () -> Unit,
    onOpenEssay: (essayId: Int) -> Unit,
    essaysIndex: NovelWorkEssaysIndex,
    onOpenChapterComments: (chapterNodeId: String, chapterTitle: String) -> Unit,
    onOpenBlockComments: (chapterNodeId: String, chapterTitle: String, block: InkBodyBlockDto) -> Unit,
    onOpenSupplementalMatch: (MatchedSupplementalTarget) -> Unit,
    onReportBlock: (chapterNodeId: String, block: InkBodyBlockDto) -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onVisibleProgress: (NovelVisibleProgressReport) -> Unit,
    onCurrentBookmarkState: (CurrentBookmarkSnapshot, List<InkBookmarkDto>) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val fontResolver = LocalFontFamilyResolver.current
    val layoutDirection = LocalLayoutDirection.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptic = rememberIgngHaptics()
    val captionTextStyle = IgngTheme.type.meta
    val essayTitleStyle = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
    val essayExcerptStyle = IgngTheme.type.caption

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor),
    ) {
        val metrics = remember(
            maxWidth,
            maxHeight,
            safeInsets,
            prefs.horizontalMarginDp,
            prefs.paragraphGapDp,
            density,
        ) {
            computeReaderPageMetrics(
                stageWidthDp = maxWidth,
                stageHeightDp = maxHeight,
                safeInsets = safeInsets,
                prefs = prefs,
                density = density,
            )
        }

        val frozenDims = remember(nodeDetail.node.id, nodeDetail.editionVersion, nodeDetail.revisionId) {
            frozenImageRegistry.freezeChapter(nodeDetail)
        }
        val chapterEssaysBundle = remember(essaysIndex, nodeDetail.node.id, nodeDetail.node.parentId, hasNextChapter) {
            essaysIndex.resolveForChapter(
                chapterNodeId = nodeDetail.node.id,
                chapterParentId = nodeDetail.node.parentId,
                hasNextChapter = hasNextChapter,
            )
        }

        val layout = NovelLayoutSpec(
            metrics = metrics,
            density = density,
            layoutDirection = layoutDirection,
            fontResolver = fontResolver,
            preferences = prefs.novelLayoutPreferences(),
            theme = readerTheme,
            captionStyle = captionTextStyle,
            sessionStamp = layoutSessionStamp,
            essayTitleStyle = essayTitleStyle,
            essayExcerptStyle = essayExcerptStyle,
        )
        val layoutKey = NovelPageLayouts.key(
            payload = nodeDetail,
            title = chapterTitle,
            layout = layout,
            dimensions = frozenDims,
            hasNext = hasNextChapter,
            essays = chapterEssaysBundle,
        )
        val ready = committedPages?.takeIf { it.key == layoutKey }
        var paginationAttempt by remember(nodeDetail.node.id) { mutableIntStateOf(0) }
        var shown by remember(nodeDetail.node.id) { mutableStateOf(ready) }
        var layoutFailed by remember(layoutKey, paginationAttempt) { mutableStateOf(false) }
        val publishPages by rememberUpdatedState(onPreparedPages)
        LaunchedEffect(layoutKey, ready, paginationAttempt) {
            val result = try {
                ready ?: pageLayouts.get(nodeDetail, layoutKey)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                layoutFailed = true
                return@LaunchedEffect
            }
            shown = result
            if (ready == null) publishPages(result)
        }
        val display = ready ?: shown
        if (display == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (layoutFailed) {
                    IgngErrorTile(message = "本章排版失败", onRetry = {
                        paginationAttempt++
                    })
                } else {
                    IgngLoadingCenter(loading = true)
                }
            }
        } else {
            val fullWidthPx = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
            val fullHeightPx = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
            NovelPagedStageContent(
                workId = workId,
                work = work,
                nodeDetail = nodeDetail,
                pages = display.slices,
                layoutKey = layoutKey,
                layoutReady = display.key == layoutKey && !layoutFailed,
                retryLayout = if (layoutFailed) ({ paginationAttempt++ }) else null,
                metrics = display.layout.metrics,
                fullWidthPx = fullWidthPx,
                fullHeightPx = fullHeightPx,
                hasPrevChapter = hasPrevChapter,
                hasNextChapter = hasNextChapter,
                mediaPrefetch = mediaPrefetch,
                bookProgressIndex = bookProgressIndex,
                statusClockState = statusClockState,
                chapterTitle = chapterTitle,
                chapterIndex = chapterIndex,
                totalChapters = totalChapters,
                initialStartFromEnd = initialStartFromEnd,
                pendingRestore = pendingRestore,
                savedAnchor = savedAnchor,
                jumpAnchor = jumpAnchor,
                chapterBookmarks = chapterBookmarks,
                chromeVisible = chromeVisible,
                safeInsets = safeInsets,
                prefs = prefs,
                displayedPreferences = display.layout.preferences,
                readerTheme = readerTheme,
                bgColor = bgColor,
                surfaceColor = surfaceColor,
                inkColor = inkColor,
                mutedColor = mutedColor,
                accentColor = accentColor,
                endpoints = endpoints,
                unitByBlockId = unitByBlockId,
                pageTurnEvents = pageTurnEvents,
                peekPrev = peekPrev,
                peekNext = peekNext,
                firstNextPage = firstNextPage,
                acceptsInput = acceptsInput,
                onPageViewport = onPageViewport,
                pendingChapterTurn = pendingChapterTurn,
                preparedChapterTurn = preparedChapterTurn,
                onRequestChapterTurn = onRequestChapterTurn,
                onChapterTurnMenu = onChapterTurnMenu,
                onToggleChrome = onToggleChrome,
                onCloseChrome = onCloseChrome,
                onConsumeRestore = onConsumeRestore,
                onConsumeJumpAnchor = onConsumeJumpAnchor,
                onSaveMemoryAnchor = onSaveMemoryAnchor,
                onOpenWorkDetail = onOpenWorkDetail,
                onOpenEssay = onOpenEssay,
                onOpenChapterComments = onOpenChapterComments,
                onOpenBlockComments = onOpenBlockComments,
                onOpenSupplementalMatch = onOpenSupplementalMatch,
                onReportBlock = onReportBlock,
                onOpenImageLightbox = onOpenImageLightbox,
                onVisibleProgress = onVisibleProgress,
                onCurrentBookmarkState = onCurrentBookmarkState,
                onShowMessage = onShowMessage,
            )
        }
    }
}

@Composable
private fun NovelPagedStageContent(
    workId: Int,
    work: InkWorkDetailDto?,
    nodeDetail: InkNodeDetailDto,
    pages: List<NovelPageSlice>,
    layoutKey: NovelPageLayouts.Key,
    layoutReady: Boolean,
    retryLayout: (() -> Unit)?,
    metrics: ReaderPageMetrics,
    fullWidthPx: Float,
    fullHeightPx: Float,
    hasPrevChapter: Boolean,
    hasNextChapter: Boolean,
    mediaPrefetch: ReaderMediaPrefetch,
    bookProgressIndex: BookProgressIndex,
    statusClockState: ReaderStatusClockState,
    chapterTitle: String,
    chapterIndex: Int,
    totalChapters: Int,
    initialStartFromEnd: Boolean,
    pendingRestore: PendingChapterRestore?,
    savedAnchor: InChapterMemoryAnchor?,
    jumpAnchor: ReaderJumpAnchor?,
    chapterBookmarks: List<InkBookmarkDto>,
    chromeVisible: Boolean,
    safeInsets: ReaderSafeInsets,
    prefs: InkAppPreferences,
    displayedPreferences: InkAppPreferences,
    readerTheme: InkReaderThemeId,
    bgColor: Color,
    surfaceColor: Color,
    inkColor: Color,
    mutedColor: Color,
    accentColor: Color,
    endpoints: InkSiteEndpoints,
    unitByBlockId: Map<String, String>,
    pageTurnEvents: Flow<Int>,
    peekPrev: NovelChapterPeek?,
    peekNext: NovelChapterPeek?,
    firstNextPage: NovelChapterFirstPage?,
    acceptsInput: Boolean,
    onPageViewport: (Int, Int) -> Unit,
    pendingChapterTurn: ReaderChapterRequest?,
    preparedChapterTurn: PreparedNovelChapterTurn?,
    onRequestChapterTurn: (Int, Boolean, NovelTurnGesture, Long?) -> Unit,
    onChapterTurnMenu: (Long) -> Unit,
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onConsumeRestore: (episodeNodeId: String, token: Long) -> Unit,
    onConsumeJumpAnchor: (nonce: Int) -> Unit,
    onSaveMemoryAnchor: (episodeNodeId: String, anchor: InChapterMemoryAnchor) -> Unit,
    onOpenWorkDetail: () -> Unit,
    onOpenEssay: (essayId: Int) -> Unit,
    onOpenChapterComments: (chapterNodeId: String, chapterTitle: String) -> Unit,
    onOpenBlockComments: (chapterNodeId: String, chapterTitle: String, block: InkBodyBlockDto) -> Unit,
    onOpenSupplementalMatch: (MatchedSupplementalTarget) -> Unit,
    onReportBlock: (chapterNodeId: String, block: InkBodyBlockDto) -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onVisibleProgress: (NovelVisibleProgressReport) -> Unit,
    onCurrentBookmarkState: (CurrentBookmarkSnapshot, List<InkBookmarkDto>) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val layout = layoutKey.presentation
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptic = rememberIgngHaptics()
    val motionIntensity = IgngTheme.motionIntensity
    val latestMotionIntensity by rememberUpdatedState(motionIntensity)
    val systemAnimationDisabled = rememberSystemReducedMotion()

        val prosePageCount = remember(pages) {
            pages.count { !it.isSpecialEssayPage }.coerceAtLeast(1)
        }
        val hasTrailingEssayPages = layoutKey.essays.hasTrailingEssayPages

        // Preserve exact reading sentence anchor across child navigation, layout prefs & comment updates
        val initialRestorePage = remember(nodeDetail.node.id, initialStartFromEnd) {
            when {
                jumpAnchor != null && jumpAnchor.nodeId == nodeDetail.node.id && !jumpAnchor.blockId.isNullOrBlank() ->
                    resolvePageIndexForAnchor(
                        pages = pages,
                        anchor = ReadingPageAnchor(jumpAnchor.blockId, jumpAnchor.charOffset.coerceAtLeast(0)),
                        fallbackPage = 0,
                    )
                pendingRestore != null && pendingRestore.episodeNodeId == nodeDetail.node.id ->
                    resolvePageIndexForRestore(
                        pages = pages,
                        blockId = pendingRestore.blockId,
                        offset = pendingRestore.offset,
                        fallbackPage = 0,
                        charOffset = pendingRestore.charOffset,
                        textQuotePrefix = pendingRestore.textQuotePrefix,
                        textQuoteExact = pendingRestore.textQuoteExact,
                        chapterProgress = pendingRestore.chapterProgress,
                    )
                savedAnchor != null ->
                    if (!savedAnchor.specialPageKey.isNullOrBlank() || !savedAnchor.blockId.isNullOrBlank()) {
                        resolvePageIndexForAnchor(
                            pages = pages,
                            anchor = ReadingPageAnchor(
                                blockId = savedAnchor.blockId.orEmpty(),
                                charOffset = savedAnchor.charOffset,
                                specialPageKey = savedAnchor.specialPageKey,
                            ),
                            fallbackPage = savedAnchor.pageIndex,
                        )
                    } else {
                        savedAnchor.pageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                    }
                initialStartFromEnd -> (pages.size - 1).coerceAtLeast(0)
                else -> 0
            }
        }
        var pageAnchor by remember(nodeDetail.node.id) {
            val seed = when {
                jumpAnchor != null && jumpAnchor.nodeId == nodeDetail.node.id ->
                    resolveJumpAnchor(pages, jumpAnchor.blockId, jumpAnchor.charOffset)
                pendingRestore != null && pendingRestore.episodeNodeId == nodeDetail.node.id ->
                    resolveRestoreAnchor(
                        pages = pages,
                        blockId = pendingRestore.blockId,
                        offset = pendingRestore.offset,
                        charOffset = pendingRestore.charOffset,
                        textQuotePrefix = pendingRestore.textQuotePrefix,
                        textQuoteExact = pendingRestore.textQuoteExact,
                    )
                else -> savedAnchor
                    ?.takeIf { !it.specialPageKey.isNullOrBlank() || !it.blockId.isNullOrBlank() }
                    ?.let {
                        ReadingPageAnchor(
                            blockId = it.blockId.orEmpty(),
                            charOffset = it.charOffset,
                            specialPageKey = it.specialPageKey,
                        )
                    }
            }
            mutableStateOf(seed ?: extractPageAnchor(pages.getOrNull(initialRestorePage)))
        }
        var appliedJumpNonce by remember { mutableIntStateOf(0) }
        // Deliberately not keyed on initialStartFromEnd: that flag can flip within the same chapter
        // and used to re-initialize (visibly jump) currentPage. Chapter restores are applied through
        // the pendingRestore / jumpAnchor effects below instead.
        var currentPage by remember(nodeDetail.node.id) {
            mutableIntStateOf(initialRestorePage)
        }
        LaunchedEffect(pendingRestore?.token, pages, nodeDetail.node.id, jumpAnchor?.nonce) {
            val jump = jumpAnchor?.takeIf { it.nodeId == nodeDetail.node.id && it.nonce != appliedJumpNonce }
            val restore = pendingRestore?.takeIf { it.episodeNodeId == nodeDetail.node.id }
            when {
                jump != null -> {
                    appliedJumpNonce = jump.nonce
                    val target = resolveJumpAnchor(pages, jump.blockId, jump.charOffset)
                    currentPage = resolvePageIndexForAnchor(pages, target, 0)
                    pageAnchor = target ?: extractPageAnchor(pages.getOrNull(currentPage))
                    onConsumeJumpAnchor(jump.nonce)
                    restore?.let { onConsumeRestore(nodeDetail.node.id, it.token) }
                }
                restore != null -> {
                    val restoreAnchor = resolveRestoreAnchor(
                        pages = pages,
                        blockId = restore.blockId,
                        offset = restore.offset,
                        charOffset = restore.charOffset,
                        textQuotePrefix = restore.textQuotePrefix,
                        textQuoteExact = restore.textQuoteExact,
                    )
                    currentPage = resolvePageIndexForRestore(
                        pages = pages,
                        blockId = restore.blockId,
                        offset = restore.offset,
                        fallbackPage = currentPage,
                        charOffset = restore.charOffset,
                        textQuotePrefix = restore.textQuotePrefix,
                        textQuoteExact = restore.textQuoteExact,
                        chapterProgress = restore.chapterProgress,
                    )
                    pageAnchor = restoreAnchor ?: extractPageAnchor(pages.getOrNull(currentPage))
                    onConsumeRestore(nodeDetail.node.id, restore.token)
                }
                else -> currentPage = resolvePageIndexForAnchor(pages, pageAnchor, currentPage)
            }
        }
        fun turnToPage(index: Int) {
            currentPage = index
            pageAnchor = extractPageAnchor(pages.getOrNull(index))
        }
        val safePage = resolvePageIndexForAnchor(pages, pageAnchor, currentPage)
        LaunchedEffect(nodeDetail.node.id, safePage, pages) {
            val slice = pages.getOrNull(safePage)
            val (_, intraOffset) = if (slice?.isSpecialEssayPage == true) {
                extractLastValidChapterProgress(nodeDetail, unitByBlockId.keys)
            } else {
                extractValidProgressFromSlice(slice, unitByBlockId.keys)
            }
            onSaveMemoryAnchor(
                nodeDetail.node.id,
                InChapterMemoryAnchor(
                    pageIndex = safePage,
                    blockId = pageAnchor?.blockId?.takeIf { it.isNotBlank() },
                    charOffset = pageAnchor?.charOffset ?: 0,
                    offset = intraOffset,
                    specialPageKey = pageAnchor?.specialPageKey,
                ),
            )
        }
        LaunchedEffect(nodeDetail.node.id, safePage, pages, chapterBookmarks) {
            val slice = pages.getOrNull(safePage)
            if (slice?.isSpecialEssayPage == true) {
                onCurrentBookmarkState(
                    CurrentBookmarkSnapshot(
                        nodeId = nodeDetail.node.id,
                        progressRatio = 1.0,
                        isSpecialPage = true,
                    ),
                    emptyList(),
                )
                return@LaunchedEffect
            }
            val anchor = extractPageAnchor(slice)
            val ratio = (safePage + 1).toDouble() / prosePageCount.coerceAtLeast(1).toDouble()
            val matched = findBookmarksOnNovelPage(
                slice,
                chapterBookmarks.filter { it.nodeId == nodeDetail.node.id },
            )
            onCurrentBookmarkState(
                CurrentBookmarkSnapshot(
                    nodeId = nodeDetail.node.id,
                    blockId = anchor?.blockId?.takeIf { it.isNotBlank() },
                    charOffset = anchor?.charOffset ?: 0,
                    progressRatio = ratio.coerceIn(0.0, 1.0),
                    excerpt = extractPageExcerpt(slice),
                ),
                matched,
            )
        }

        // Background Coil prefetch for upcoming pages
        LaunchedEffect(nodeDetail.node.id, safePage) {
            val urlsToWarm = buildList {
                for (pIdx in safePage..(safePage + 2).coerceAtMost(pages.lastIndex)) {
                    pages[pIdx].items.forEach { item ->
                        if (item is NovelPageItem.ImageBlock) {
                            val mid = item.block.mediaId?.takeIf { it.isNotBlank() } ?: return@forEach
                            nodeDetail.resolveMediaUrl(workId, mid, endpoints)?.let { add(it) }
                        }
                    }
                }
            }.distinct()
            mediaPrefetch.warm(urlsToWarm, metrics.contentWidthPx)
        }

        // Selection state for the current active chapter (reused across pages; each TextChunk's
        // DisposableEffect removes departing page entries so turning pages doesn't rebuild the registry).
        val registry = remember(nodeDetail.node.id) { NovelSelectableRegistry() }
        var stageCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
        registry.stageCoordinates = stageCoordinates
        var selectionRange by remember(nodeDetail.node.id) { mutableStateOf<TextSelectionRange?>(null) }
        IgngLocalBackHandler(enabled = selectionRange != null) { selectionRange = null }
        LaunchedEffect(nodeDetail.node.id, safePage) {
            selectionRange = null
        }
        var stageSize by remember { mutableStateOf(IntSize.Zero) }

        // Drag / flip transition state (offset & curl geometry are read strictly in
        // graphicsLayer/drawWithContent so dragging never recomposes NovelPageCanvas per frame)
        val dragOffsetPx = remember(nodeDetail.node.id) { mutableFloatStateOf(0f) }
        val reducedMotion = motionIntensity == MotionIntensity.REDUCED
        val simulationRenderState = remember(nodeDetail.node.id) {
            mutableStateOf(SimulationCurlRenderState.idle(fullWidthPx, fullHeightPx))
        }
        var simulationAnchorZone by remember(nodeDetail.node.id) { mutableStateOf(CurlAnchorZone.BOTTOM_CORNER) }
        var simulationLastDriftY by remember(nodeDetail.node.id) { mutableFloatStateOf(0f) }
        var simulationDragStartX by remember(nodeDetail.node.id) { mutableFloatStateOf(0f) }
        var simulationDragStartY by remember(nodeDetail.node.id) { mutableFloatStateOf(0f) }
        var activeFlipJob by remember(nodeDetail.node.id) { mutableStateOf<Job?>(null) }
        var pendingCommitAction by remember(nodeDetail.node.id) { mutableStateOf<(() -> Unit)?>(null) }
        var flipTargetSpec by remember(nodeDetail.node.id) { mutableStateOf<PageCanvasSpec?>(null) }
        var dragDirection by remember(nodeDetail.node.id) { mutableIntStateOf(0) } // +1 next (offset < 0), -1 prev (offset > 0), 0 idle
        var isBoundaryDrag by remember(nodeDetail.node.id) { mutableStateOf(false) }
        val isCrossChapterTurn = pendingChapterTurn != null
        val latestChapterTurnMenu by rememberUpdatedState(onChapterTurnMenu)
        var pageTurnAfterLayout by remember { mutableStateOf<Pair<Int, Float?>?>(null) }
        DisposableEffect(nodeDetail.node.id) {
            onDispose {
                activeFlipJob?.cancel()
                activeFlipJob = null
                pendingCommitAction = null
                flipTargetSpec = null
                dragDirection = 0
                isBoundaryDrag = false
                dragOffsetPx.floatValue = 0f
                simulationLastDriftY = 0f
                simulationRenderState.value = SimulationCurlRenderState.idle(fullWidthPx, fullHeightPx)
            }
        }

        fun resolveCurrentPageIndex(): Int = resolvePageIndexForAnchor(pages, pageAnchor, currentPage)

        fun hasTargetInDirection(delta: Int, fromPage: Int = resolveCurrentPageIndex()): Boolean = when {
            delta > 0 -> fromPage + 1 < pages.size || hasNextChapter
            delta < 0 -> fromPage - 1 >= 0 || hasPrevChapter
            else -> false
        }

        fun usablePeek(peek: NovelChapterPeek?): NovelChapterPeek? =
            peek?.takeIf { it.pages.layout == layout && it.pages.slices.isNotEmpty() }

        /**
         * Resolves the page rendered off the active page edge. Cross-chapter branches reuse the
         * neighbor chapter's prepared slices so the boundary drag tracks the finger 1:1 (the old
         * rubber-band-only behavior made a chapter turn feel like it needed a much bigger swipe).
         */
        fun resolveAdjacentSpec(delta: Int, fromPage: Int = resolveCurrentPageIndex()): PageCanvasSpec? = when {
            delta > 0 && fromPage + 1 < pages.size -> PageCanvasSpec(
                nodeDetail = nodeDetail,
                slice = pages[fromPage + 1],
                pageIndex = fromPage + 1,
                pageCount = pages.size,
                prosePageCount = prosePageCount,
                chapterIndex = chapterIndex,
                chapterTitle = chapterTitle,
                hasNextChapter = hasNextChapter,
                hasTrailingEssayPages = hasTrailingEssayPages,
            )
            delta > 0 -> usablePeek(peekNext)?.let { peek ->
                PageCanvasSpec(
                    nodeDetail = peek.chapter,
                    slice = peek.pages.slices.first(),
                    pageIndex = 0,
                    pageCount = peek.pages.slices.size,
                    prosePageCount = peek.pages.prosePageCount,
                    chapterIndex = (chapterIndex + 1).coerceAtMost((totalChapters - 1).coerceAtLeast(0)),
                    chapterTitle = InkFormatters.displayNodeTitle(peek.chapter.node),
                    hasNextChapter = peek.pages.hasNext,
                    hasTrailingEssayPages = peek.pages.hasTrailingEssayPages,
                )
            } ?: firstNextPage?.takeIf { it.key.presentation == layout }?.let { first ->
                PageCanvasSpec(
                    nodeDetail = first.chapter,
                    slice = first.slice,
                    pageIndex = 0,
                    pageCount = null,
                    prosePageCount = null,
                    chapterIndex = (chapterIndex + 1).coerceAtMost((totalChapters - 1).coerceAtLeast(0)),
                    chapterTitle = first.key.title,
                    hasNextChapter = first.key.hasNext,
                    hasTrailingEssayPages = first.key.essays.hasTrailingEssayPages,
                )
            }
            delta < 0 && fromPage - 1 >= 0 -> PageCanvasSpec(
                nodeDetail = nodeDetail,
                slice = pages[fromPage - 1],
                pageIndex = fromPage - 1,
                pageCount = pages.size,
                prosePageCount = prosePageCount,
                chapterIndex = chapterIndex,
                chapterTitle = chapterTitle,
                hasNextChapter = hasNextChapter,
                hasTrailingEssayPages = hasTrailingEssayPages,
            )
            delta < 0 -> usablePeek(peekPrev)?.let { peek ->
                PageCanvasSpec(
                    nodeDetail = peek.chapter,
                    slice = peek.pages.slices.last(),
                    pageIndex = peek.pages.slices.lastIndex,
                    pageCount = peek.pages.slices.size,
                    prosePageCount = peek.pages.prosePageCount,
                    chapterIndex = (chapterIndex - 1).coerceAtLeast(0),
                    chapterTitle = InkFormatters.displayNodeTitle(peek.chapter.node),
                    hasNextChapter = peek.pages.hasNext,
                    hasTrailingEssayPages = peek.pages.hasTrailingEssayPages,
                )
            }
            else -> null
        }

        fun resetFlipVisualState() {
            val job = activeFlipJob
            activeFlipJob = null
            job?.cancel()
            pendingCommitAction = null
            flipTargetSpec = null
            dragDirection = 0
            isBoundaryDrag = false
            dragOffsetPx.floatValue = 0f
            simulationLastDriftY = 0f
            simulationRenderState.value = SimulationCurlRenderState.idle(fullWidthPx, fullHeightPx)
        }

        LaunchedEffect(prefs.novelFlipMode, acceptsInput, layoutKey, systemAnimationDisabled) {
            resetFlipVisualState()
            if (!acceptsInput) {
                pageTurnAfterLayout = null
                selectionRange = null
            }
        }

        fun settlePendingFlipIfAny() {
            val pending = pendingCommitAction
            resetFlipVisualState()
            pending?.invoke()
        }

        fun launchFlipAnimation(
            startOffsetX: Float,
            targetOffsetX: Float,
            targetSpec: PageCanvasSpec?,
            direction: Int,
            initialVelocityPxPerSec: Float = 0f,
            isCancelOrSnapBack: Boolean = false,
            boundary: Boolean = false,
            holdAfterSettle: Boolean = false,
            onCommit: (() -> Unit)? = null,
        ) {
            val previousJob = activeFlipJob
            activeFlipJob = null
            previousJob?.cancel()
            val clampedStart = clampFlipOffsetToBounds(startOffsetX, startOffsetX, targetOffsetX)
            dragOffsetPx.floatValue = clampedStart
            flipTargetSpec = targetSpec
            dragDirection = direction
            isBoundaryDrag = boundary
            pendingCommitAction = onCommit

            val stiffness = computeFlipSpringStiffness(
                isCancelOrSnapBack = isCancelOrSnapBack,
                intensity = latestMotionIntensity,
            )
            val safeVelocity = clampFlipInitialVelocity(
                rawVelocityPxPerSec = initialVelocityPxPerSec,
                startOffsetX = clampedStart,
                targetOffsetX = targetOffsetX,
                stageWidthPx = fullWidthPx,
            )
            val visibilityThreshold = computeFlipVisibilityThresholdPx(fullWidthPx)

            val job = scope.launch(start = CoroutineStart.LAZY) {
                val selfJob = coroutineContext[Job]
                var settled = false
                try {
                    if (stiffness != null && abs(targetOffsetX - clampedStart) > 0.5f) {
                        val anim = Animatable(clampedStart)
                        anim.updateBounds(
                            lowerBound = minOf(clampedStart, targetOffsetX),
                            upperBound = maxOf(clampedStart, targetOffsetX),
                        )
                        anim.animateTo(
                            targetValue = targetOffsetX,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = stiffness,
                                visibilityThreshold = visibilityThreshold,
                            ),
                            initialVelocity = safeVelocity,
                        ) {
                            dragOffsetPx.floatValue = clampFlipOffsetToBounds(value, clampedStart, targetOffsetX)
                        }
                    }
                    dragOffsetPx.floatValue = targetOffsetX
                    val action = pendingCommitAction
                    pendingCommitAction = null
                    action?.invoke()
                    settled = holdAfterSettle
                } finally {
                    if (activeFlipJob === selfJob) {
                        activeFlipJob = null
                        pendingCommitAction = null
                        if (!settled) {
                            flipTargetSpec = null
                            dragDirection = 0
                            isBoundaryDrag = false
                            dragOffsetPx.floatValue = 0f
                            simulationLastDriftY = 0f
                            simulationRenderState.value = SimulationCurlRenderState.idle(fullWidthPx, fullHeightPx)
                        }
                    }
                }
            }
            activeFlipJob = job
            job.start()
        }

        fun launchSimulationAnimation(
            trajectory: SimulationArcTrajectory,
            targetSpec: PageCanvasSpec?,
            direction: Int,
            boundary: Boolean = false,
            holdAfterSettle: Boolean = false,
            onCommit: (() -> Unit)? = null,
        ) {
            val previousJob = activeFlipJob
            activeFlipJob = null
            previousJob?.cancel()
            dragOffsetPx.floatValue = 0f
            flipTargetSpec = targetSpec
            dragDirection = direction
            isBoundaryDrag = boundary
            pendingCommitAction = onCommit
            simulationAnchorZone = trajectory.anchorZone
            simulationRenderState.value = SimulationCurlRenderState(
                activeDirection = direction,
                geometry = trajectory.evaluate(0f),
            )

            val job = scope.launch(start = CoroutineStart.LAZY) {
                val selfJob = coroutineContext[Job]
                var settled = false
                try {
                    if (trajectory.durationMs > 0) {
                        animate(
                            initialValue = 0f,
                            targetValue = 1f,
                            animationSpec = tween(
                                durationMillis = trajectory.durationMs,
                                easing = LinearEasing,
                            ),
                        ) { t, _ ->
                            simulationRenderState.value = SimulationCurlRenderState(
                                activeDirection = direction,
                                geometry = trajectory.evaluate(t),
                            )
                        }
                    } else {
                        simulationRenderState.value = SimulationCurlRenderState(
                            activeDirection = direction,
                            geometry = trajectory.evaluate(1f),
                        )
                    }
                    val action = pendingCommitAction
                    pendingCommitAction = null
                    action?.invoke()
                    settled = holdAfterSettle
                } finally {
                    if (activeFlipJob === selfJob) {
                        activeFlipJob = null
                        pendingCommitAction = null
                        if (!settled) {
                            flipTargetSpec = null
                            dragDirection = 0
                            isBoundaryDrag = false
                            dragOffsetPx.floatValue = 0f
                            simulationLastDriftY = 0f
                            simulationRenderState.value = SimulationCurlRenderState.idle(fullWidthPx, fullHeightPx)
                        }
                    }
                }
            }
            activeFlipJob = job
            job.start()
        }

        fun animateTurn(delta: Int, tapYFraction: Float? = null) {
            if (delta == 0 || !acceptsInput) return
            val gesture = tapYFraction?.let { NovelTurnGesture.Tap(it) } ?: NovelTurnGesture.VolumeKey
            if (isCrossChapterTurn) {
                onRequestChapterTurn(delta, delta < 0, gesture, pendingChapterTurn?.token)
                return
            }
            if (!layoutReady) {
                pageTurnAfterLayout = delta to tapYFraction
                retryLayout?.invoke()
                return
            }
            settlePendingFlipIfAny()
            selectionRange = null
            val curPage = resolveCurrentPageIndex()
            val target = curPage + delta
            if (target !in pages.indices) {
                onRequestChapterTurn(delta, delta < 0, gesture, null)
                return
            }
            val adjacent = resolveAdjacentSpec(delta, fromPage = curPage)
            val direction = if (delta > 0) 1 else -1
            if (prefs.novelFlipMode == InkNovelFlipMode.INSTANT || systemAnimationDisabled) {
                turnToPage(target)
                return
            }
            if (prefs.novelFlipMode == InkNovelFlipMode.SIMULATION) {
                val arc = planAutoTurnArc(
                    direction = direction,
                    tapYFraction = tapYFraction,
                    width = fullWidthPx,
                    height = fullHeightPx,
                    reducedMotion = reducedMotion,
                )
                launchSimulationAnimation(
                    trajectory = arc,
                    targetSpec = adjacent,
                    direction = direction,
                    onCommit = { turnToPage(target) },
                )
            } else {
                launchFlipAnimation(
                    startOffsetX = 0f,
                    targetOffsetX = if (delta > 0) -fullWidthPx else fullWidthPx,
                    targetSpec = adjacent,
                    direction = direction,
                    onCommit = { turnToPage(target) },
                )
            }
        }

        fun tryInstantDragTurn(rawDragX: Float, velocityXPxPerSec: Float): Boolean {
            if (prefs.novelFlipMode != InkNovelFlipMode.INSTANT || isCrossChapterTurn) return false
            val curPage = resolveCurrentPageIndex()
            val hasPrevTarget = hasTargetInDirection(-1, fromPage = curPage)
            val hasNextTarget = hasTargetInDirection(+1, fromPage = curPage)
            val decision = resolveInstantDragTrigger(
                rawDragXPx = rawDragX,
                velocityXPxPerSec = velocityXPxPerSec,
                fullWidthPx = fullWidthPx,
                density = density.density,
                hasPrevTarget = hasPrevTarget,
                hasNextTarget = hasNextTarget,
            )
            return when (decision) {
                NovelDragCommitResult.NEXT -> {
                    dragOffsetPx.floatValue = 0f
                    dragDirection = 0
                    isBoundaryDrag = false
                    animateTurn(+1)
                    true
                }
                NovelDragCommitResult.PREV -> {
                    dragOffsetPx.floatValue = 0f
                    dragDirection = 0
                    isBoundaryDrag = false
                    animateTurn(-1)
                    true
                }
                NovelDragCommitResult.NONE -> false
            }
        }

        fun updateManualDrag(touchX: Float, touchY: Float) {
            if (prefs.novelFlipMode == InkNovelFlipMode.INSTANT || systemAnimationDisabled) return
            val rawDragX = touchX - simulationDragStartX
            val rawDragY = touchY - simulationDragStartY
            simulationLastDriftY = rawDragY
            val curPage = resolveCurrentPageIndex()
            val dir = when {
                rawDragX < -0.5f -> +1
                rawDragX > 0.5f -> -1
                else -> 0
            }
            val adjacent = if (dir != 0) resolveAdjacentSpec(dir, fromPage = curPage) else null
            val hasVisualAdjacent = adjacent != null
            val visualOffset = computeVisualDragOffsetPx(
                rawDragXPx = rawDragX,
                fullWidthPx = fullWidthPx,
                density = density.density,
                hasTargetInDirection = hasVisualAdjacent,
            )
            val boundary = dir != 0 && !hasVisualAdjacent
            dragDirection = dir
            isBoundaryDrag = boundary
            dragOffsetPx.floatValue = visualOffset

            if (prefs.novelFlipMode == InkNovelFlipMode.SIMULATION) {
                val geo = computeDragCurlGeometry(
                    startX = simulationDragStartX,
                    startY = simulationDragStartY,
                    touchX = touchX,
                    touchY = touchY,
                    width = fullWidthPx,
                    height = fullHeightPx,
                    density = density.density,
                    direction = dir,
                    anchorZone = simulationAnchorZone,
                    isBoundaryDrag = boundary,
                )
                simulationRenderState.value = SimulationCurlRenderState(
                    activeDirection = if (geo.isActive) dir else 0,
                    geometry = geo,
                )
            }
        }

        fun onDragStart(startX: Float, startY: Float, touchX: Float, touchY: Float) {
            if (isCrossChapterTurn) return
            settlePendingFlipIfAny()
            selectionRange = null
            simulationDragStartX = startX
            simulationDragStartY = startY
            simulationAnchorZone = resolveAnchorZone(startY, fullHeightPx)
            simulationLastDriftY = touchY - startY
            updateManualDrag(touchX = touchX, touchY = touchY)
        }

        fun onDragDelta(touchX: Float, touchY: Float) {
            if (isCrossChapterTurn) return
            updateManualDrag(touchX = touchX, touchY = touchY)
        }

        fun onDragCancel(velocityXPxPerSec: Float = 0f) {
            if (isCrossChapterTurn) return
            if (prefs.novelFlipMode == InkNovelFlipMode.SIMULATION) {
                val currentRender = simulationRenderState.value
                val dir = dragDirection
                if (isBoundaryDrag && dir < 0) {
                    val currentOx = dragOffsetPx.floatValue
                    if (abs(currentOx) <= 0.5f) {
                        resetFlipVisualState()
                    } else {
                        launchFlipAnimation(
                            startOffsetX = currentOx,
                            targetOffsetX = 0f,
                            targetSpec = null,
                            direction = dir,
                            initialVelocityPxPerSec = velocityXPxPerSec,
                            isCancelOrSnapBack = true,
                            boundary = true,
                            onCommit = null,
                        )
                    }
                    return
                }
                if (!currentRender.geometry.isActive || dir == 0) {
                    resetFlipVisualState()
                    return
                }
                val cancelArc = planReleaseArc(
                    currentGeometry = currentRender.geometry,
                    direction = dir,
                    commit = false,
                    velocityXPxPerSec = 0f,
                    velocityYPxPerSec = 0f,
                    density = density.density,
                    lastVerticalDriftPx = simulationLastDriftY,
                    reducedMotion = reducedMotion,
                )
                launchSimulationAnimation(
                    trajectory = cancelArc,
                    targetSpec = if (!isBoundaryDrag) resolveAdjacentSpec(dir) else null,
                    direction = dir,
                    boundary = isBoundaryDrag,
                    onCommit = null,
                )
                return
            }
            val currentOx = dragOffsetPx.floatValue
            if (abs(currentOx) <= 0.5f) {
                dragDirection = 0
                isBoundaryDrag = false
                flipTargetSpec = null
                dragOffsetPx.floatValue = 0f
                return
            }
            val dir = dragDirection
            launchFlipAnimation(
                startOffsetX = currentOx,
                targetOffsetX = 0f,
                targetSpec = if (dir != 0 && !isBoundaryDrag) resolveAdjacentSpec(dir) else null,
                direction = dir,
                initialVelocityPxPerSec = velocityXPxPerSec,
                isCancelOrSnapBack = true,
                boundary = isBoundaryDrag,
                onCommit = null,
            )
        }

        fun classifyDrag(rawDragX: Float, velocityX: Float): NovelDragCommitResult {
            val page = resolveCurrentPageIndex()
            return resolveNovelDragCommit(
                rawDragXPx = rawDragX,
                velocityXPxPerSec = velocityX,
                fullWidthPx = fullWidthPx,
                density = density.density,
                hasPrevTarget = hasTargetInDirection(-1, fromPage = page),
                hasNextTarget = hasTargetInDirection(+1, fromPage = page),
            )
        }

        fun finishHorizontalDrag(rawDragX: Float, velocityX: Float, velocityY: Float) {
            if (isCrossChapterTurn) return
            val direction = when (classifyDrag(rawDragX, velocityX)) {
                NovelDragCommitResult.NEXT -> 1
                NovelDragCommitResult.PREV -> -1
                NovelDragCommitResult.NONE -> {
                    onDragCancel(velocityX)
                    return
                }
            }
            if (!layoutReady || prefs.novelFlipMode == InkNovelFlipMode.INSTANT || systemAnimationDisabled) {
                resetFlipVisualState()
                animateTurn(direction)
                return
            }
            val current = resolveCurrentPageIndex()
            val target = current + direction
            if (target !in pages.indices) {
                onRequestChapterTurn(direction, direction < 0, NovelTurnGesture.Drag(velocityX, velocityY), null)
                if (!hasTargetInDirection(direction, current)) onDragCancel(velocityX)
                return
            }
            val adjacent = resolveAdjacentSpec(direction, current)
            if (prefs.novelFlipMode == InkNovelFlipMode.SIMULATION) {
                val arc = planReleaseArc(
                    currentGeometry = simulationRenderState.value.geometry.takeIf {
                        it.isActive && dragDirection == direction
                    } ?: computeDragCurlGeometry(
                        startX = simulationDragStartX,
                        startY = simulationDragStartY,
                        touchX = simulationDragStartX + rawDragX,
                        touchY = simulationDragStartY + simulationLastDriftY,
                        width = fullWidthPx,
                        height = fullHeightPx,
                        density = density.density,
                        direction = direction,
                        anchorZone = simulationAnchorZone,
                        isBoundaryDrag = false,
                    ),
                    direction = direction,
                    commit = true,
                    velocityXPxPerSec = velocityX,
                    velocityYPxPerSec = velocityY,
                    density = density.density,
                    lastVerticalDriftPx = simulationLastDriftY,
                    reducedMotion = reducedMotion,
                )
                launchSimulationAnimation(arc, adjacent, direction, onCommit = { turnToPage(target) })
            } else {
                launchFlipAnimation(
                    startOffsetX = dragOffsetPx.floatValue,
                    targetOffsetX = -direction * fullWidthPx,
                    targetSpec = adjacent,
                    direction = direction,
                    initialVelocityPxPerSec = velocityX,
                    onCommit = { turnToPage(target) },
                )
            }
        }

        fun specForTarget(peek: NovelChapterPeek, direction: Int, fromEnd: Boolean): PageCanvasSpec {
            val index = if (fromEnd) peek.pages.slices.lastIndex else 0
            return PageCanvasSpec(
                nodeDetail = peek.chapter,
                slice = peek.pages.slices[index],
                pageIndex = index,
                pageCount = peek.pages.slices.size,
                prosePageCount = peek.pages.prosePageCount,
                chapterIndex = (chapterIndex + direction).coerceIn(0, (totalChapters - 1).coerceAtLeast(0)),
                chapterTitle = InkFormatters.displayNodeTitle(peek.chapter.node),
                hasNextChapter = peek.pages.hasNext,
                hasTrailingEssayPages = peek.pages.hasTrailingEssayPages,
            )
        }

        var drawnTurnToken by remember { mutableStateOf<Long?>(null) }
        LaunchedEffect(pendingChapterTurn?.token, preparedChapterTurn, layoutReady, acceptsInput, systemAnimationDisabled) {
            val ready = preparedChapterTurn
            if (ready == null) {
                if (drawnTurnToken != null || pendingChapterTurn == null) {
                    resetFlipVisualState()
                    drawnTurnToken = null
                }
                return@LaunchedEffect
            }
            val request = ready.request
            val turn = request.turn
            if (turn == null || !acceptsInput || !layoutReady || turn.layout != layout ||
                turn.mode != prefs.novelFlipMode || request.token != pendingChapterTurn?.token
            ) {
                ready.finished.complete(false)
                return@LaunchedEffect
            }
            if (systemAnimationDisabled) {
                ready.finished.complete(true)
                return@LaunchedEffect
            }
            drawnTurnToken = request.token
            val target = specForTarget(ready.target, request.direction, request.fromEnd)
            val gesture = turn.gesture
            val drag = (gesture as? NovelTurnGesture.Drag)?.takeIf { dragDirection == request.direction }
            var reachedTerminal = false
            val commit = { reachedTerminal = true }
            try {
                if (turn.mode == InkNovelFlipMode.SIMULATION) {
                    val geometry = simulationRenderState.value.geometry
                    val arc = if (drag != null && geometry.isActive) {
                        planReleaseArc(
                            currentGeometry = geometry,
                            direction = request.direction,
                            commit = true,
                            velocityXPxPerSec = drag.velocityX,
                            velocityYPxPerSec = drag.velocityY,
                            density = density.density,
                            lastVerticalDriftPx = simulationLastDriftY,
                            reducedMotion = reducedMotion,
                        )
                    } else {
                        planAutoTurnArc(
                            direction = request.direction,
                            tapYFraction = (gesture as? NovelTurnGesture.Tap)?.yFraction,
                            width = fullWidthPx,
                            height = fullHeightPx,
                            reducedMotion = reducedMotion,
                        )
                    }
                    launchSimulationAnimation(arc, target, request.direction, holdAfterSettle = true, onCommit = commit)
                } else {
                    launchFlipAnimation(
                        startOffsetX = if (drag == null) 0f else dragOffsetPx.floatValue,
                        targetOffsetX = -request.direction * fullWidthPx,
                        targetSpec = target,
                        direction = request.direction,
                        initialVelocityPxPerSec = drag?.velocityX ?: 0f,
                        holdAfterSettle = true,
                        onCommit = commit,
                    )
                }
                activeFlipJob?.join()
                if (reachedTerminal) {
                    withFrameNanos { }
                    ready.finished.complete(true)
                }
            } finally {
                ready.finished.complete(false)
            }
        }

        val latestAnimateTurn by rememberUpdatedState<(Int, Float?) -> Unit> { direction, tapY ->
            animateTurn(direction, tapY)
        }
        val latestCrossChapterTurn by rememberUpdatedState(pendingChapterTurn)
        val latestRequestChapterTurn by rememberUpdatedState(onRequestChapterTurn)
        LaunchedEffect(layoutReady, acceptsInput) {
            if (layoutReady && acceptsInput) pageTurnAfterLayout?.let { (direction, tapY) ->
                pageTurnAfterLayout = null
                latestAnimateTurn(direction, tapY)
            }
        }
        LaunchedEffect(pageTurnEvents, nodeDetail.node.id) {
            pageTurnEvents.collect { dir -> latestAnimateTurn(if (dir >= 0) 1 else -1, null) }
        }

        // Report visible units on current page for server-valid reading coverage & intra-block anchor
        LaunchedEffect(nodeDetail.node.id, safePage, pages, unitByBlockId) {
            onPageViewport(safePage, pages.size)
            val slice = pages.getOrNull(safePage) ?: return@LaunchedEffect
            val isAtEnd = safePage >= prosePageCount - 1
            val chProg = ((safePage + 1).toDouble() / prosePageCount.coerceAtLeast(1).toDouble()).coerceIn(0.0, 1.0)
            val bookSnap = bookProgressIndex.computePagedNovel(
                nodeId = nodeDetail.node.id,
                chapterIndex = chapterIndex,
                pageIndex = if (slice.isSpecialEssayPage) prosePageCount - 1 else safePage.coerceAtMost(prosePageCount - 1),
                pageCount = prosePageCount,
                hasNextChapter = hasNextChapter,
            )
            val bookRatio = (bookSnap.percent / 100.0).coerceIn(0.0, 1.0)
            if (slice.isSpecialEssayPage) {
                val (lastValidBlockId, endOffset) = extractLastValidChapterProgress(nodeDetail, unitByBlockId.keys)
                onVisibleProgress(
                    NovelVisibleProgressReport(
                        chapterNodeId = nodeDetail.node.id,
                        blockId = lastValidBlockId,
                        offset = endOffset,
                        chapterProgress = 1.0,
                        bookProgress = bookRatio,
                        visibleUnitRanges = emptyList(),
                    ),
                )
                return@LaunchedEffect
            }
            val unitRanges = buildList {
                slice.items.forEach { item ->
                    when (item) {
                        is NovelPageItem.TextChunk -> {
                            val uid = unitByBlockId[item.block.id] ?: return@forEach
                            val totalChars = item.block.plainText().length.coerceAtLeast(1).toDouble()
                            val s = (item.blockPlainStart.toDouble() / totalChars).coerceIn(0.0, 0.99)
                            val e = (item.blockPlainEnd.toDouble() / totalChars).coerceIn(s + 0.01, 1.0)
                            add(Triple(uid, s, e))
                        }
                        is NovelPageItem.ImageBlock -> {
                            val uid = unitByBlockId[item.block.id] ?: return@forEach
                            add(Triple(uid, 0.0, 1.0))
                        }
                        NovelPageItem.DividerBlock -> Unit
                    }
                }
            }
            val detail = extractDetailedProgressFromSlice(slice, unitByBlockId.keys)
            onVisibleProgress(
                NovelVisibleProgressReport(
                    chapterNodeId = nodeDetail.node.id,
                    blockId = detail.blockId,
                    offset = detail.intraBlockOffset,
                    charOffset = detail.charOffset,
                    textQuote = detail.textQuote,
                    chapterProgress = if (isAtEnd) 1.0 else chProg,
                    bookProgress = bookRatio,
                    visibleUnitRanges = unitRanges,
                ),
            )
        }

        val invalidatedTurn = drawnTurnToken != null &&
            drawnTurnToken != preparedChapterTurn?.request?.token
        val animationTarget = flipTargetSpec?.takeIf { target ->
            val targetId = target.nodeDetail.node.id
            if (targetId == nodeDetail.node.id) {
                true
            } else {
                val turn = preparedChapterTurn
                turn != null && targetId == turn.target.chapter.node.id
            }
        }
        val activeSecondarySpec = if (invalidatedTurn) null else {
            animationTarget ?: dragDirection.takeIf { it != 0 }?.let { resolveAdjacentSpec(it) }
        }

        val latestRegistry by rememberUpdatedState(registry)
        val latestSelection by rememberUpdatedState(selectionRange)
        val latestChromeVisible by rememberUpdatedState(chromeVisible)
        val latestLeftHandTapMode by rememberUpdatedState(prefs.leftHandTapMode)
        val latestFlipMode by rememberUpdatedState(prefs.novelFlipMode)
        val latestHaptic by rememberUpdatedState(haptic)
        val latestOnToggleChrome by rememberUpdatedState(onToggleChrome)
        val latestOnCloseChrome by rememberUpdatedState(onCloseChrome)
        val latestOnDragStart by rememberUpdatedState<(Float, Float, Float, Float) -> Unit> { x, y, touchX, touchY ->
            onDragStart(x, y, touchX, touchY)
        }
        val latestOnDragDelta by rememberUpdatedState<(Float, Float) -> Unit> { x, y ->
            onDragDelta(x, y)
        }
        val latestOnDragCancel by rememberUpdatedState<(Float) -> Unit> { velocity ->
            onDragCancel(velocity)
        }
        val latestFinishDrag by rememberUpdatedState<(Float, Float, Float) -> Unit> { dx, vx, vy ->
            finishHorizontalDrag(dx, vx, vy)
        }
        val latestInputVersion by rememberUpdatedState(layoutKey to prefs.novelFlipMode)
        val latestClassifyDrag by rememberUpdatedState<(Float, Float) -> NovelDragCommitResult> { dx, vx ->
            classifyDrag(dx, vx)
        }
        val latestResetFlip by rememberUpdatedState<() -> Unit> { resetFlipVisualState() }
        val latestTryInstantDragTurn by rememberUpdatedState<(Float, Float) -> Boolean> { dx, velocity ->
            tryInstantDragTurn(dx, velocity)
        }

        registry.trackRevision = selectionRange != null
        val resolvedSelection = if (selectionRange == null) {
            null
        } else {
            val rev = registry.revision
            remember(selectionRange, rev) {
                registry.resolveSelection(selectionRange)
            }
        }

        val forwardSimulationCurlMod = if (prefs.novelFlipMode == InkNovelFlipMode.SIMULATION) {
            rememberSimulationCurlModifier(
                renderState = simulationRenderState,
                targetDirection = +1,
                readerTheme = readerTheme,
            )
        } else {
            Modifier
        }
        val backwardSimulationCurlMod = if (prefs.novelFlipMode == InkNovelFlipMode.SIMULATION) {
            rememberSimulationCurlModifier(
                renderState = simulationRenderState,
                targetDirection = -1,
                readerTheme = readerTheme,
            )
        } else {
            Modifier
        }

        val currentSpec = PageCanvasSpec(
            nodeDetail = nodeDetail,
            slice = pages[safePage],
            pageIndex = safePage,
            pageCount = pages.size,
            prosePageCount = prosePageCount,
            chapterIndex = chapterIndex,
            chapterTitle = chapterTitle,
            hasNextChapter = hasNextChapter,
            hasTrailingEssayPages = hasTrailingEssayPages,
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned {
                    stageCoordinates = it
                    registry.stageCoordinates = it
                }
                .onSizeChanged { stageSize = it },
        ) {
            // Layer 1: Unified Gesture Stage (taps, horizontal page-turn drag, long-press text selection)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(nodeDetail.node.id, acceptsInput) {
                        if (!acceptsInput) return@pointerInput
                        val velocityTracker = VelocityTracker()
                        awaitEachGesture {
                            // requireUnconsumed = false: illustrations, comment badges and the
                            // chapter-end card own a clickable that consumes DOWN in the Main pass
                            // before this parent sees it. Skipping those gestures made swipes that
                            // start on top of such content silently do nothing.
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val pointerId = down.id
                            val inputVersion = latestInputVersion
                            val pendingAtDown = latestCrossChapterTurn
                            val beganOnChild = down.isConsumed
                            val startPos = down.position
                            val touchSlop = viewConfiguration.touchSlop
                            val longPressMs = viewConfiguration.longPressTimeoutMillis

                            velocityTracker.resetTracking()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)

                            var dragLocked = false
                            var instantTurnFired = false
                            var totalDragX = 0f
                            var pointerUp: PointerInputChange? = null
                            var gestureCancelled = false
                            var longPressFired = false
                            var maxDisplacement = 0f

                            fun primaryChange(event: PointerEvent): PointerInputChange? {
                                if (inputVersion != latestInputVersion || pendingAtDown?.token != latestCrossChapterTurn?.token ||
                                    event.changes.any { it.id != pointerId && it.pressed }
                                ) return null
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: return null
                                if (change.isConsumed) return null
                                val movement = change.position - startPos
                                maxDisplacement = maxOf(maxDisplacement, hypot(movement.x, movement.y))
                                return change
                            }

                            fun dispatchTap() {
                                if (latestSelection != null) {
                                    selectionRange = null
                                } else if (latestChromeVisible) {
                                    latestOnCloseChrome()
                                } else {
                                    val x = startPos.x / size.width.coerceAtLeast(1)
                                    val y = startPos.y / size.height.coerceAtLeast(1)
                                    when (novelTapRegion(x, y, latestLeftHandTapMode)) {
                                        NovelTapRegion.PREVIOUS -> latestAnimateTurn(-1, y)
                                        NovelTapRegion.NEXT -> latestAnimateTurn(+1, y)
                                        NovelTapRegion.MENU -> {
                                            val pending = latestCrossChapterTurn
                                            if (pending == null) latestOnToggleChrome()
                                            else latestChapterTurnMenu(pending.token)
                                        }
                                    }
                                }
                            }

                            fun tryLockHorizontalDrag(change: PointerInputChange): Boolean {
                                if (latestSelection != null || latestChromeVisible) {
                                    return false
                                }
                                val dx = change.position.x - startPos.x
                                val dy = change.position.y - startPos.y
                                val shouldLock = if (latestFlipMode == InkNovelFlipMode.SIMULATION) {
                                    shouldLockSimulationCurlDrag(dx, dy, touchSlop)
                                } else {
                                    shouldLockHorizontalDrag(dx, dy, touchSlop)
                                }
                                if (!shouldLock) return false
                                dragLocked = true
                                totalDragX = dx
                                change.consume()
                                if (pendingAtDown != null) return true
                                if (latestFlipMode == InkNovelFlipMode.INSTANT) {
                                    val velocityX = velocityTracker.calculateVelocity().x
                                    if (latestTryInstantDragTurn(totalDragX, velocityX)) {
                                        instantTurnFired = true
                                    }
                                } else {
                                    latestOnDragStart(startPos.x, startPos.y, change.position.x, change.position.y)
                                }
                                return true
                            }

                            // Phase 1: Distinguish quick tap, immediate horizontal drag, or steady long-press
                            val phase1Ended = this.withTimeoutOrNull(longPressMs) {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = primaryChange(event)
                                    if (change == null) {
                                        gestureCancelled = true
                                        return@withTimeoutOrNull true
                                    }
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    if (!change.pressed) {
                                        pointerUp = change
                                        return@withTimeoutOrNull true
                                    }
                                    val dx = change.position.x - startPos.x
                                    val dy = change.position.y - startPos.y
                                    if (hypot(dx, dy) > touchSlop) {
                                        tryLockHorizontalDrag(change)
                                        return@withTimeoutOrNull true
                                    }
                                }
                                true
                            }

                            if (gestureCancelled) return@awaitEachGesture

                            // Phase 2A: Long-press fired while finger stayed steady -> start free-range selection
                            if (phase1Ended == null) {
                                longPressFired = true
                                if (!beganOnChild && !latestChromeVisible && latestCrossChapterTurn == null) {
                                    val hitRange = latestRegistry.findInitialSelectionAt(
                                        stageOffset = startPos,
                                        verticalTolerancePx = with(density) { 20.dp.toPx() },
                                    )
                                    if (hitRange != null) {
                                        latestHaptic(IgngHapticKind.Confirm)
                                        selectionRange = hitRange
                                        val anchor = hitRange.anchor
                                        var convertedSwipe = false
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = primaryChange(event) ?: break
                                            if (!change.pressed) {
                                                change.consume()
                                                break
                                            }
                                            val dx = change.position.x - startPos.x
                                            val dy = change.position.y - startPos.y
                                            if (abs(dx) > touchSlop * 2.5f && abs(dx) > abs(dy) * 1.6f) {
                                                // Long-press followed by an unmistakable horizontal swipe:
                                                // the user is turning a page, not extending the selection.
                                                // Hand the gesture over to the page-turn path instead of
                                                // silently dragging a selection they never wanted.
                                                selectionRange = null
                                                convertedSwipe = true
                                                dragLocked = true
                                                totalDragX = dx
                                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                                change.consume()
                                                if (latestFlipMode == InkNovelFlipMode.INSTANT) {
                                                    val velocityX = velocityTracker.calculateVelocity().x
                                                    if (latestTryInstantDragTurn(totalDragX, velocityX)) {
                                                        instantTurnFired = true
                                                    }
                                                } else {
                                                    latestOnDragStart(startPos.x, startPos.y, change.position.x, change.position.y)
                                                }
                                                break
                                            }
                                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                                            change.consume()
                                            val sweepFocus = latestRegistry.resolveClosestPoint(change.position, isEndHandle = true)
                                            if (sweepFocus != null) {
                                                val candidate = TextSelectionRange(
                                                    anchor = anchor,
                                                    focus = sweepFocus,
                                                    originChunkKey = anchor.chunkKey,
                                                )
                                                if (!candidate.isEmpty && candidate != selectionRange) {
                                                    latestHaptic(IgngHapticKind.Tick)
                                                    selectionRange = candidate
                                                }
                                            }
                                        }
                                        if (!convertedSwipe) return@awaitEachGesture
                                    }
                                }
                                // Blank margin / footer rest without prose hit: stay alive into Phase 2B
                                // so resting a thumb before swiping still turns pages naturally.
                            }

                            // Phase 2B: Finger moved beyond slop (e.g. curved thumb arc) or rested on margin;
                            // keep observing until horizontal lock or lift instead of discarding the gesture.
                            if (!dragLocked && pointerUp == null) {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = primaryChange(event)
                                    if (change == null) {
                                        gestureCancelled = true
                                        break
                                    }
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    if (!change.pressed) {
                                        pointerUp = change
                                        break
                                    }
                                    if (tryLockHorizontalDrag(change)) {
                                        break
                                    }
                                }
                            }

                            if (gestureCancelled) return@awaitEachGesture

                            // Phase 3: Active horizontal drag tracking (records lift frame & smooth VelocityTracker)
                            if (dragLocked) {
                                var dragCancelled = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = primaryChange(event)
                                    if (change == null) {
                                        dragCancelled = true
                                        break
                                    }
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    totalDragX = change.position.x - startPos.x
                                    if (!change.pressed) {
                                        pointerUp = change
                                        break
                                    }
                                    change.consume()
                                    if (pendingAtDown != null) continue
                                    if (latestFlipMode == InkNovelFlipMode.INSTANT) {
                                        if (!instantTurnFired) {
                                            val velocityX = velocityTracker.calculateVelocity().x
                                            if (latestTryInstantDragTurn(totalDragX, velocityX)) {
                                                instantTurnFired = true
                                            }
                                        }
                                    } else {
                                        latestOnDragDelta(change.position.x, change.position.y)
                                    }
                                }
                                if (!instantTurnFired) {
                                    if (dragCancelled) {
                                        if (pendingAtDown == null && inputVersion == latestInputVersion) latestOnDragCancel(0f)
                                    } else {
                                        val up = pointerUp ?: return@awaitEachGesture
                                        val velocity = velocityTracker.calculateVelocity()
                                        val decision = latestClassifyDrag(totalDragX, velocity.x)
                                        up.consume()
                                        if (!beganOnChild && isNovelTap(
                                                maxDisplacement, touchSlop,
                                                up.uptimeMillis - down.uptimeMillis, longPressFired, decision,
                                            )
                                        ) {
                                            if (pendingAtDown == null) latestResetFlip()
                                            dispatchTap()
                                        } else if (pendingAtDown != null) {
                                            val reverse = if (pendingAtDown.direction > 0) NovelDragCommitResult.PREV
                                                else NovelDragCommitResult.NEXT
                                            if (decision == reverse) {
                                                val direction = -pendingAtDown.direction
                                                latestRequestChapterTurn(
                                                    direction,
                                                    direction < 0,
                                                    NovelTurnGesture.Drag(velocity.x, velocity.y),
                                                    pendingAtDown.token,
                                                )
                                            }
                                        } else {
                                            latestFinishDrag(totalDragX, velocity.x, velocity.y)
                                        }
                                    }
                                } else {
                                    pointerUp?.consume()
                                }
                                return@awaitEachGesture
                            }

                            val up = pointerUp ?: return@awaitEachGesture
                            if (!up.isConsumed && isNovelTap(
                                    maxDisplacement, touchSlop, up.uptimeMillis - down.uptimeMillis, longPressFired,
                                )
                            ) {
                                up.consume()
                                dispatchTap()
                            }
                        }
                    },
            ) {
                // Dead-boundary forward micro-peel backdrop (book endpaper) in SIMULATION mode
                if (prefs.novelFlipMode == InkNovelFlipMode.SIMULATION && isBoundaryDrag && dragDirection > 0) {
                    SimulationEndpaperBackdrop(readerTheme = readerTheme)
                }

                // Underlying page during SLIDE or forward COVER/SIMULATION turn
                if (activeSecondarySpec != null &&
                    (dragDirection > 0 || prefs.novelFlipMode == InkNovelFlipMode.SLIDE)
                ) {
                    val underModifier = when (prefs.novelFlipMode) {
                        InkNovelFlipMode.SLIDE -> Modifier.graphicsLayer {
                            val ox = dragOffsetPx.floatValue
                            translationX = if (ox < 0f) fullWidthPx + ox else -fullWidthPx + ox
                        }
                        InkNovelFlipMode.COVER -> Modifier.drawWithContent {
                            drawContent()
                            val ox = dragOffsetPx.floatValue
                            if (ox < -1f && !isBoundaryDrag) {
                                val shadow = computeCoverDropShadow(
                                    seamXPx = size.width + ox,
                                    stageWidthPx = size.width,
                                    density = density.density,
                                    isDark = readerTheme.isDark,
                                )
                                if (shadow != null) {
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(
                                                Color.Black.copy(alpha = shadow.startAlpha),
                                                Color.Black.copy(alpha = shadow.endAlpha),
                                            ),
                                            startX = shadow.leftPx,
                                            endX = shadow.leftPx + shadow.widthPx,
                                        ),
                                        topLeft = Offset(shadow.leftPx, 0f),
                                        size = Size(shadow.widthPx, size.height),
                                    )
                                }
                            }
                        }
                        else -> Modifier
                    }
                    NovelPageCanvas(
                        spec = activeSecondarySpec,
                        work = work,
                        bookProgressIndex = bookProgressIndex,
                        workId = workId,
                        metrics = metrics,
                        prefs = displayedPreferences,
                        readerTheme = readerTheme,
                        bgColor = bgColor,
                        surfaceColor = surfaceColor,
                        inkColor = inkColor,
                        mutedColor = mutedColor,
                        accentColor = accentColor,
                        endpoints = endpoints,
                        registry = null,
                        statusClockState = statusClockState,
                        isPeek = true,
                        onOpenChapterComments = onOpenChapterComments,
                        onOpenBlockComments = onOpenBlockComments,
                        onOpenImageLightbox = onOpenImageLightbox,
                        onOpenWorkDetail = onOpenWorkDetail,
                        onOpenEssay = onOpenEssay,
                        modifier = underModifier,
                    )
                }

                val hasIncomingCoverPrevOverlay = activeSecondarySpec != null &&
                    dragDirection < 0 &&
                    prefs.novelFlipMode == InkNovelFlipMode.COVER

                // Current active reading page (all offset & curl reads deferred to layer/draw phase)
                val topModifier = if (invalidatedTurn) Modifier else when (prefs.novelFlipMode) {
                    InkNovelFlipMode.SLIDE -> Modifier.graphicsLayer {
                        translationX = dragOffsetPx.floatValue
                    }
                    InkNovelFlipMode.COVER -> Modifier
                        .graphicsLayer {
                            val ox = dragOffsetPx.floatValue
                            translationX = if (ox < 0f || isBoundaryDrag) ox else 0f
                        }
                        .drawWithContent {
                            drawContent()
                            val ox = dragOffsetPx.floatValue
                            // During backward COVER turns, currentSpec is the stationary underlying page
                            // receiving a bounded cast shadow to the right of the incoming page's edge.
                            if (hasIncomingCoverPrevOverlay && ox > 1f && !isBoundaryDrag) {
                                val shadow = computeCoverDropShadow(
                                    seamXPx = ox,
                                    stageWidthPx = size.width,
                                    density = density.density,
                                    isDark = readerTheme.isDark,
                                )
                                if (shadow != null) {
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(
                                                Color.Black.copy(alpha = shadow.startAlpha),
                                                Color.Black.copy(alpha = shadow.endAlpha),
                                            ),
                                            startX = shadow.leftPx,
                                            endX = shadow.leftPx + shadow.widthPx,
                                        ),
                                        topLeft = Offset(shadow.leftPx, 0f),
                                        size = Size(shadow.widthPx, size.height),
                                    )
                                }
                            }
                        }
                    InkNovelFlipMode.SIMULATION -> if (isBoundaryDrag && dragDirection < 0) {
                        // Chapter 1 Page 1 dead-boundary pull right: soft rubber-band nudge with subtle spine edge
                        Modifier
                            .graphicsLayer {
                                translationX = dragOffsetPx.floatValue.coerceAtLeast(0f)
                            }
                            .drawWithContent {
                                drawContent()
                                if (dragOffsetPx.floatValue > 1f) {
                                    val spineWidth = minOf(24f, size.width)
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            listOf(Color.Black.copy(alpha = 0.14f), Color.Transparent),
                                            startX = 0f,
                                            endX = spineWidth,
                                        ),
                                        topLeft = Offset.Zero,
                                        size = Size(spineWidth, size.height),
                                    )
                                }
                            }
                    } else {
                        forwardSimulationCurlMod
                    }
                    else -> Modifier
                }

                NovelPageCanvas(
                    spec = currentSpec,
                    work = work,
                    bookProgressIndex = bookProgressIndex,
                    workId = workId,
                    metrics = metrics,
                    prefs = displayedPreferences,
                    readerTheme = readerTheme,
                    bgColor = bgColor,
                    surfaceColor = surfaceColor,
                    inkColor = inkColor,
                    mutedColor = mutedColor,
                    accentColor = accentColor,
                    endpoints = endpoints,
                    registry = registry,
                    statusClockState = statusClockState,
                    isPeek = false,
                    onOpenChapterComments = onOpenChapterComments,
                    onOpenBlockComments = onOpenBlockComments,
                    onOpenImageLightbox = onOpenImageLightbox,
                    onOpenWorkDetail = onOpenWorkDetail,
                    onOpenEssay = onOpenEssay,
                    modifier = topModifier,
                )

                // Incoming previous page unfolding/sliding over current page when turning backward
                if (activeSecondarySpec != null && dragDirection < 0 &&
                    (prefs.novelFlipMode == InkNovelFlipMode.COVER || prefs.novelFlipMode == InkNovelFlipMode.SIMULATION)
                ) {
                    val prevOverlayMod = if (prefs.novelFlipMode == InkNovelFlipMode.SIMULATION) {
                        backwardSimulationCurlMod
                    } else {
                        Modifier.graphicsLayer {
                            val ox = dragOffsetPx.floatValue
                            translationX = if (ox > 0f) -fullWidthPx + ox else -fullWidthPx
                        }
                    }
                    NovelPageCanvas(
                        spec = activeSecondarySpec,
                        work = work,
                        bookProgressIndex = bookProgressIndex,
                        workId = workId,
                        metrics = metrics,
                        prefs = displayedPreferences,
                        readerTheme = readerTheme,
                        bgColor = bgColor,
                        surfaceColor = surfaceColor,
                        inkColor = inkColor,
                        mutedColor = mutedColor,
                        accentColor = accentColor,
                        endpoints = endpoints,
                        registry = null,
                        statusClockState = statusClockState,
                        isPeek = true,
                        onOpenChapterComments = onOpenChapterComments,
                        onOpenBlockComments = onOpenBlockComments,
                        onOpenImageLightbox = onOpenImageLightbox,
                        onOpenWorkDetail = onOpenWorkDetail,
                        onOpenEssay = onOpenEssay,
                        modifier = prevOverlayMod,
                    )
                }
            }

            // Layer 2: Selection highlights, teardrop drag handles & floating action bar
            if (resolvedSelection != null) {
                val targetCount = nodeDetail.commentCounts.blocks[resolvedSelection.targetBlock.id] ?: 0
                NovelSelectionOverlay(
                    selection = resolvedSelection,
                    registry = registry,
                    stageSize = stageSize,
                    safeInsets = safeInsets,
                    readerTheme = readerTheme,
                    work = work,
                    chapterTitle = chapterTitle,
                    targetBlockCommentCount = targetCount,
                    onUpdateRange = { selectionRange = it },
                    onDismiss = { selectionRange = null },
                    onCopy = { text ->
                        copyTextToClipboard(context, "Ink 摘录", text)
                        onShowMessage("已复制 ${text.length} 字")
                    },
                    onCopyExcerptWithSource = { formatted ->
                        copyTextToClipboard(context, "Ink 摘录", formatted)
                        onShowMessage("已复制带出处摘录")
                    },
                    onShare = { formatted -> launchTextShare(context, formatted) },
                    onOpenBlockComments = { block ->
                        onOpenBlockComments(nodeDetail.node.id, chapterTitle, block)
                    },
                    onSelectWholeParagraph = {
                        selectionRange?.let { selectionRange = registry.selectWholeParagraphRange(it) }
                    },
                    onOpenSupplementalMatch = onOpenSupplementalMatch,
                    onLookupText = { q -> launchTextLookup(context, q, readerTheme.isDark) },
                    onWebSearch = { q -> launchWebSearch(context, q, readerTheme.isDark) },
                    onReportBlock = { block -> onReportBlock(nodeDetail.node.id, block) },
                )
            }
        }
}

@Composable
private fun NovelPageCanvas(
    spec: PageCanvasSpec,
    work: InkWorkDetailDto?,
    bookProgressIndex: BookProgressIndex,
    workId: Int,
    metrics: ReaderPageMetrics,
    prefs: InkAppPreferences,
    readerTheme: InkReaderThemeId,
    bgColor: Color,
    surfaceColor: Color,
    inkColor: Color,
    mutedColor: Color,
    accentColor: Color,
    endpoints: InkSiteEndpoints,
    registry: NovelSelectableRegistry?,
    statusClockState: ReaderStatusClockState,
    isPeek: Boolean,
    onOpenChapterComments: (chapterNodeId: String, chapterTitle: String) -> Unit,
    onOpenBlockComments: (chapterNodeId: String, chapterTitle: String, block: InkBodyBlockDto) -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onOpenWorkDetail: () -> Unit,
    onOpenEssay: (essayId: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val slice = spec.slice
    val nodeDetail = spec.nodeDetail

    Column(
        modifier = modifier
            // Preview pages are painted under the user's finger during a turn; they must not leak
            // chapter text into the semantics tree (screen readers, accessibility, UI tests) before
            // the real chapter is committed.
            .then(if (isPeek) Modifier.clearAndSetSemantics {} else Modifier)
            .fillMaxSize()
            .background(bgColor)
            .padding(
                start = metrics.startPaddingDp,
                end = metrics.endPaddingDp,
                top = metrics.topOuterPaddingDp,
                bottom = metrics.bottomOuterPaddingDp,
            ),
    ) {
        // Fixed-height minimal top running header (blank on page 0 and standalone essay pages so
        // headings aren't duplicated while keeping identical geometry on every page)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(metrics.runningHeaderHeightDp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (!slice.showChapterHeader && !slice.isSpecialEssayPage) {
                Text(
                    text = spec.chapterTitle,
                    style = IgngTheme.type.meta,
                    color = mutedColor.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(metrics.runningHeaderGapDp))

        if (slice.isSpecialEssayPage) {
            NovelStandaloneEssayPage(
                kind = slice.kind,
                chapterTitle = spec.chapterTitle,
                chapterCommentCount = nodeDetail.commentCounts.chapter,
                isCompleted = work?.metadata?.completion == "COMPLETED",
                hasNextChapter = spec.hasNextChapter,
                prefs = prefs,
                isDark = readerTheme.isDark,
                inkColor = inkColor,
                mutedColor = mutedColor,
                surfaceColor = surfaceColor,
                accentColor = accentColor,
                interactive = !isPeek,
                onOpenEssay = onOpenEssay,
                onOpenChapterComments = {
                    onOpenChapterComments(nodeDetail.node.id, spec.chapterTitle)
                },
                onOpenWorkDetail = onOpenWorkDetail,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        } else {
            // Page content driven by the exact same ReaderPageMetrics as paginateNovelBlocks
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(prefs.paragraphGapDp.dp),
            ) {
                if (slice.showChapterHeader) {
                    Text(
                        text = spec.chapterTitle,
                        style = chapterHeadingStyle(prefs, inkColor),
                        modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
                    )
                }

            slice.items.forEachIndexed { itemIdx, item ->
                when (item) {
                    is NovelPageItem.TextChunk -> {
                        val block = item.block
                        val style = textStyleForBlock(block, prefs, inkColor, mutedColor)
                        val isQuote = block.style == "quote"
                        val chunkKey = "p_${nodeDetail.node.id}_${spec.pageIndex}_$itemIdx"
                        val inlineContent = remember(item.inlineBadgeCount, block.id, isPeek, accentColor, surfaceColor) {
                            if (item.inlineBadgeCount > 0) {
                                mapOf(
                                    INLINE_COMMENT_BADGE_ID to InlineTextContent(
                                        placeholder = inlineCommentBadgePlaceholder(item.inlineBadgeCount),
                                    ) {
                                        InlineParagraphCommentBadge(
                                            count = item.inlineBadgeCount,
                                            accentColor = accentColor,
                                            surfaceColor = surfaceColor,
                                            interactive = !isPeek,
                                            onClick = {
                                                onOpenBlockComments(nodeDetail.node.id, spec.chapterTitle, block)
                                            },
                                        )
                                    },
                                )
                            } else {
                                emptyMap()
                            }
                        }

                        if (registry != null && !isPeek) {
                            DisposableEffect(registry, chunkKey) {
                                onDispose { registry.remove(chunkKey) }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isQuote) {
                                        Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(surfaceColor.copy(alpha = 0.6f))
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            Text(
                                text = item.text,
                                style = style,
                                inlineContent = inlineContent,
                                onTextLayout = { result ->
                                    if (registry != null && !isPeek) {
                                        registry.registerLayout(
                                            key = chunkKey,
                                            orderIndex = itemIdx,
                                            block = block,
                                            text = item.text.text,
                                            indentPrefixLen = item.indentPrefixLen,
                                            selectableEnd = item.selectableEndInChunk,
                                            layoutResult = result,
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (registry != null && !isPeek) {
                                            Modifier.onGloballyPositioned { coords ->
                                                registry.registerCoordinates(
                                                    key = chunkKey,
                                                    orderIndex = itemIdx,
                                                    block = block,
                                                    text = item.text.text,
                                                    indentPrefixLen = item.indentPrefixLen,
                                                    selectableEnd = item.selectableEndInChunk,
                                                    coordinates = coords,
                                                )
                                            }
                                        } else {
                                            Modifier
                                        },
                                    ),
                            )
                        }
                    }

                    is NovelPageItem.ImageBlock -> {
                        NovelImageBlockView(
                            workId = workId,
                            block = item.block,
                            nodeDetail = nodeDetail,
                            boxPx = item.boxPx,
                            commentCount = item.commentCount,
                            showCommentControls = prefs.showParagraphComments,
                            mutedColor = mutedColor,
                            accentColor = accentColor,
                            surfaceColor = surfaceColor,
                            endpoints = endpoints,
                            isPeek = isPeek,
                            onOpenImageLightbox = onOpenImageLightbox,
                            onOpenImageComments = {
                                onOpenBlockComments(nodeDetail.node.id, spec.chapterTitle, item.block)
                            },
                        )
                    }

                    NovelPageItem.DividerBlock -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(72.dp)
                                    .height(1.dp)
                                    .background(mutedColor.copy(alpha = 0.35f)),
                            )
                        }
                    }
                }
            }

            if (slice.showChapterFooter) {
                if (spec.hasNextChapter || spec.hasTrailingEssayPages) {
                    ChapterEndMark(
                        chapterCommentCount = nodeDetail.commentCounts.chapter,
                        mutedColor = mutedColor,
                        interactive = !isPeek,
                        onOpenChapterComments = {
                            onOpenChapterComments(nodeDetail.node.id, spec.chapterTitle)
                        },
                    )
                    if (slice.inlineChapterEssays.isNotEmpty()) {
                        ChapterEssaysInlineSection(
                            essays = slice.inlineChapterEssays,
                            prefs = prefs,
                            isDark = readerTheme.isDark,
                            inkColor = inkColor,
                            mutedColor = mutedColor,
                            surfaceColor = surfaceColor,
                            accentColor = accentColor,
                            interactive = !isPeek,
                            onOpenEssay = onOpenEssay,
                        )
                    }
                } else {
                    if (slice.inlineChapterEssays.isNotEmpty()) {
                        ChapterEssaysInlineSection(
                            essays = slice.inlineChapterEssays,
                            prefs = prefs,
                            isDark = readerTheme.isDark,
                            inkColor = inkColor,
                            mutedColor = mutedColor,
                            surfaceColor = surfaceColor,
                            accentColor = accentColor,
                            interactive = !isPeek,
                            onOpenEssay = onOpenEssay,
                        )
                    }
                    BookEndFooter(
                        isCompleted = work?.metadata?.completion == "COMPLETED",
                        chapterCommentCount = nodeDetail.commentCounts.chapter,
                        inkColor = inkColor,
                        mutedColor = mutedColor,
                        surfaceColor = surfaceColor,
                        accentColor = accentColor,
                        interactive = !isPeek,
                        onOpenChapterComments = {
                            onOpenChapterComments(nodeDetail.node.id, spec.chapterTitle)
                        },
                        onOpenWorkDetail = onOpenWorkDetail,
                    )
                }
            }
            }
        }

        Spacer(Modifier.height(metrics.runningFooterGapDp))

        val footerProgressLabel = remember(
            bookProgressIndex,
            nodeDetail.node.id,
            spec.chapterIndex,
            spec.pageIndex,
            spec.prosePageCount,
            spec.hasNextChapter,
            slice.kind,
        ) {
            when (slice.kind) {
                NovelPageKind.Prose -> {
                    val snapshot = bookProgressIndex.computePagedNovel(
                        nodeId = nodeDetail.node.id,
                        chapterIndex = spec.chapterIndex,
                        pageIndex = spec.pageIndex,
                        pageCount = spec.prosePageCount,
                        hasNextChapter = spec.hasNextChapter,
                    )
                    formatNovelPagedFooterProgress(
                        snapshot = snapshot,
                        pageIndex = spec.pageIndex,
                        pageCount = spec.prosePageCount,
                    )
                }
                is NovelPageKind.ChapterEssays -> {
                    val snapshot = bookProgressIndex.compute(
                        nodeId = nodeDetail.node.id,
                        chapterIndex = spec.chapterIndex,
                        chapterRatio = 1.0,
                        atEndOfChapter = true,
                        hasNextChapter = spec.hasNextChapter,
                    )
                    formatNovelEssayFooterProgress(snapshot, "本章随笔")
                }
                is NovelPageKind.VolumeEssays -> {
                    val snapshot = bookProgressIndex.compute(
                        nodeId = nodeDetail.node.id,
                        chapterIndex = spec.chapterIndex,
                        chapterRatio = 1.0,
                        atEndOfChapter = true,
                        hasNextChapter = spec.hasNextChapter,
                    )
                    formatNovelEssayFooterProgress(snapshot, "本卷随笔")
                }
                is NovelPageKind.BookEssays -> {
                    val snapshot = bookProgressIndex.compute(
                        nodeId = nodeDetail.node.id,
                        chapterIndex = spec.chapterIndex,
                        chapterRatio = 1.0,
                        atEndOfChapter = true,
                        hasNextChapter = false,
                    )
                    formatNovelEssayFooterProgress(snapshot, "全书随笔")
                }
            }
        }

        // Isolated running footer so periodic clock/battery ticks never recompose the prose layer
        NovelRunningFooter(
            progressLabel = footerProgressLabel,
            statusClockState = statusClockState,
            mutedColor = mutedColor,
            bgColor = bgColor,
            isDark = readerTheme.isDark,
            modifier = Modifier
                .fillMaxWidth()
                .height(metrics.runningFooterHeightDp),
        )
    }
}

@Composable
private fun NovelRunningFooter(
    progressLabel: String,
    statusClockState: ReaderStatusClockState,
    mutedColor: Color,
    bgColor: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val textColor = mutedColor.copy(alpha = 0.78f)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = progressLabel,
            style = IgngTheme.type.meta,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        ReaderClockBatteryRow(
            statusClockState = statusClockState,
            textColor = textColor,
            mutedColor = mutedColor,
            bgColor = bgColor,
            isDark = isDark,
        )
    }
}

@Composable
private fun NovelScrollBlockView(
    chunkKey: String,
    orderIndex: Int,
    workId: Int,
    block: InkBodyBlockDto,
    nodeDetail: InkNodeDetailDto,
    contentWidthPx: Int,
    contentHeightPx: Int,
    frozenImageRegistry: ReaderFrozenImageRegistry,
    prefs: InkAppPreferences,
    readerTheme: InkReaderThemeId,
    inkColor: Color,
    mutedColor: Color,
    accentColor: Color,
    surfaceColor: Color,
    endpoints: InkSiteEndpoints,
    commentCount: Int,
    registry: NovelSelectableRegistry,
    onOpenBlockComments: () -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
) {
    val density = LocalDensity.current
    when (block.type) {
        "divider" -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(72.dp)
                        .height(1.dp)
                        .background(mutedColor.copy(alpha = 0.35f)),
                )
            }
        }

        "image" -> {
            val mid = block.mediaId?.trim().orEmpty()
            val dims = remember(nodeDetail.node.id, mid) {
                frozenImageRegistry.freezeChapter(nodeDetail)
                frozenImageRegistry.resolveDimensions(nodeDetail, mid)
            }
            val boxPx = remember(contentWidthPx, contentHeightPx, density.density, dims) {
                computeNovelImageBoxPx(
                    contentWidthPx = contentWidthPx,
                    contentHeightPx = contentHeightPx,
                    density = density.density,
                    naturalWidth = dims?.first,
                    naturalHeight = dims?.second,
                )
            }
            NovelImageBlockView(
                workId = workId,
                block = block,
                nodeDetail = nodeDetail,
                boxPx = boxPx,
                commentCount = commentCount,
                showCommentControls = prefs.showParagraphComments,
                mutedColor = mutedColor,
                accentColor = accentColor,
                surfaceColor = surfaceColor,
                endpoints = endpoints,
                isPeek = false,
                onOpenImageLightbox = onOpenImageLightbox,
                onOpenImageComments = onOpenBlockComments,
            )
        }

        else -> {
            val built = remember(
                block,
                prefs.firstLineIndent,
                prefs.uniformTextColor,
                prefs.showParagraphComments,
                commentCount,
                readerTheme,
            ) {
                buildBlockAnnotated(
                    block = block,
                    prefs = prefs,
                    readerTheme = readerTheme,
                    inkColor = inkColor,
                    mutedColor = mutedColor,
                    accentColor = accentColor,
                    inlineCommentCount = commentCount,
                )
            }
            val style = textStyleForBlock(block, prefs, inkColor, mutedColor)
            val isQuote = block.style == "quote"
            val inlineContent = remember(built.inlineBadgeCount, block.id, accentColor, surfaceColor) {
                if (built.inlineBadgeCount > 0) {
                    mapOf(
                        INLINE_COMMENT_BADGE_ID to InlineTextContent(
                            placeholder = inlineCommentBadgePlaceholder(built.inlineBadgeCount),
                        ) {
                            InlineParagraphCommentBadge(
                                count = built.inlineBadgeCount,
                                accentColor = accentColor,
                                surfaceColor = surfaceColor,
                                interactive = true,
                                onClick = onOpenBlockComments,
                            )
                        },
                    )
                } else {
                    emptyMap()
                }
            }

            DisposableEffect(registry, chunkKey) {
                onDispose { registry.remove(chunkKey) }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isQuote) {
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(surfaceColor.copy(alpha = 0.65f))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Text(
                    text = built.annotated,
                    style = style,
                    inlineContent = inlineContent,
                    onTextLayout = { result ->
                        registry.registerLayout(
                            key = chunkKey,
                            orderIndex = orderIndex,
                            block = block,
                            text = built.annotated.text,
                            indentPrefixLen = built.indentPrefixLen,
                            selectableEnd = built.selectableEnd,
                            layoutResult = result,
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            registry.registerCoordinates(
                                key = chunkKey,
                                orderIndex = orderIndex,
                                block = block,
                                text = built.annotated.text,
                                indentPrefixLen = built.indentPrefixLen,
                                selectableEnd = built.selectableEnd,
                                coordinates = coords,
                            )
                        },
                )
            }
        }
    }
}

@Composable
private fun NovelImageBlockView(
    workId: Int,
    block: InkBodyBlockDto,
    nodeDetail: InkNodeDetailDto,
    boxPx: NovelImageBoxPx,
    commentCount: Int,
    showCommentControls: Boolean,
    mutedColor: Color,
    accentColor: Color,
    surfaceColor: Color,
    endpoints: InkSiteEndpoints,
    isPeek: Boolean,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onOpenImageComments: () -> Unit,
) {
    val density = LocalDensity.current
    val mediaId = block.mediaId?.takeIf { it.isNotBlank() } ?: return
    val url = remember(workId, mediaId, nodeDetail.mediaDelivery, nodeDetail.mediaUrls) {
        nodeDetail.resolveMediaUrl(workId, mediaId, endpoints)
    } ?: return

    val boxWidthDp = with(density) { boxPx.widthPx.toDp() }
    val boxHeightDp = with(density) { boxPx.heightPx.toDp() }
    val captionText = block.caption?.trim().orEmpty()
    val hasCaptionRow = captionText.isNotEmpty() || (showCommentControls && commentCount > 0)
    // Scheme B (aligned with site `BodyBlock.js`): 0-comment uncaptioned image shows a zero-flow
    // bottom-right floating discussion pill inside the image frame.
    val showFloatingDiscussPill = !isPeek && showCommentControls && commentCount == 0 && captionText.isEmpty()

    val discussOverlay: (@Composable BoxScope.() -> Unit)? = if (showFloatingDiscussPill) {
        {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(surfaceColor.copy(alpha = 0.88f))
                    .border(0.6.dp, mutedColor.copy(alpha = 0.30f), RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenImageComments)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    contentDescription = "插图讨论",
                    tint = mutedColor,
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = "插图讨论",
                    style = IgngTheme.type.badge,
                    color = mutedColor,
                )
            }
        }
    } else {
        null
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IgngContentImage(
            model = LocalReaderImages.current.model(url),
            contentDescription = block.alt ?: block.caption ?: "章节插图",
            fixedHeight = boxHeightDp,
            contentScale = ContentScale.Fit,
            interactive = !isPeek,
            onClick = if (isPeek) null else {
                { onOpenImageLightbox(url, block.caption) }
            },
            overlay = discussOverlay,
            modifier = Modifier
                .width(boxWidthDp)
                .clip(RoundedCornerShape(8.dp)),
        )

        if (hasCaptionRow) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (captionText.isNotEmpty()) {
                    Text(
                        text = captionText,
                        style = IgngTheme.type.meta,
                        color = mutedColor,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (showCommentControls && commentCount > 0) {
                    if (captionText.isNotEmpty()) Spacer(Modifier.width(6.dp))
                    InlineParagraphCommentBadge(
                        count = commentCount,
                        accentColor = accentColor,
                        surfaceColor = surfaceColor,
                        interactive = !isPeek,
                        fillPlaceholder = false,
                        onClick = onOpenImageComments,
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineParagraphCommentBadge(
    count: Int,
    accentColor: Color,
    surfaceColor: Color,
    interactive: Boolean,
    fillPlaceholder: Boolean = true,
    onClick: () -> Unit,
) {
    val pillShape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .then(
                if (fillPlaceholder) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                },
            )
            .clip(pillShape)
            .background(surfaceColor.copy(alpha = 0.92f))
            .border(0.7.dp, accentColor.copy(alpha = 0.42f), pillShape)
            .then(if (interactive) Modifier.clickable(onClick = onClick) else Modifier)
            .then(
                if (fillPlaceholder) {
                    Modifier
                } else {
                    Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (count > 999) "999+" else "$count",
            style = IgngTheme.type.badge.copy(fontWeight = FontWeight.Medium),
            color = accentColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun ChapterEndMark(
    chapterCommentCount: Int,
    mutedColor: Color,
    interactive: Boolean = true,
    onOpenChapterComments: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(28.dp)
                    .height(0.75.dp)
                    .background(mutedColor.copy(alpha = 0.28f)),
            )
            Text(
                text = "本章完",
                style = IgngTheme.type.meta,
                color = mutedColor.copy(alpha = 0.72f),
            )
            Box(
                modifier = Modifier
                    .width(28.dp)
                    .height(0.75.dp)
                    .background(mutedColor.copy(alpha = 0.28f)),
            )
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .then(if (interactive) Modifier.clickable(onClick = onOpenChapterComments) else Modifier)
                .padding(horizontal = 10.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.ChatBubbleOutline,
                contentDescription = null,
                tint = mutedColor.copy(alpha = 0.85f),
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = if (chapterCommentCount > 0) "本章讨论（$chapterCommentCount）" else "发表本章感想",
                style = IgngTheme.type.meta,
                color = mutedColor.copy(alpha = 0.85f),
            )
        }
    }
}

@Composable
private fun BookEndFooter(
    isCompleted: Boolean,
    chapterCommentCount: Int,
    inkColor: Color,
    mutedColor: Color,
    surfaceColor: Color,
    accentColor: Color,
    interactive: Boolean = true,
    onOpenChapterComments: () -> Unit,
    onOpenWorkDetail: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(surfaceColor.copy(alpha = 0.65f))
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = if (isCompleted) "全书完" else "已读到最新一章",
            style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = inkColor,
        )
        Text(
            text = if (isCompleted) "感谢阅读完本作品，欢迎分享你的书评与感想。" else "已读到公开内容的结尾，作者更新后会第一时间提醒。",
            style = IgngTheme.type.meta,
            color = mutedColor,
            textAlign = TextAlign.Center,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IgngButton(
                text = if (chapterCommentCount > 0) "本章讨论 ($chapterCommentCount)" else "本章讨论",
                icon = Icons.Outlined.ChatBubbleOutline,
                style = IgngButtonStyle.Secondary,
                enabled = interactive,
                compact = true,
                onClick = onOpenChapterComments,
                modifier = Modifier.weight(1f),
            )
            IgngButton(
                text = "作品详情",
                style = IgngButtonStyle.Primary,
                enabled = interactive,
                compact = true,
                onClick = onOpenWorkDetail,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
