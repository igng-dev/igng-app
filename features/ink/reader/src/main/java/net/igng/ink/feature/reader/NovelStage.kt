package net.igng.ink.feature.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.core.content.ContextCompat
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import net.igng.core.model.MotionIntensity
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNovelFlipMode
import net.igng.ink.core.model.InkReaderThemeId
import net.igng.ink.core.model.InkSiteEndpoints
import net.igng.ink.core.model.InkWorkDetailDto
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot

private data class PageCanvasSpec(
    val nodeDetail: InkNodeDetailDto,
    val slice: NovelPageSlice,
    val pageIndex: Int,
    val pageCount: Int,
    val chapterIndex: Int,
    val chapterTitle: String,
    val hasNextChapter: Boolean,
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
    chapterTurnState: ReaderChapterTurnState = ReaderChapterTurnState.IDLE,
    onChapterTurnSettledChanged: (Boolean) -> Unit = {},
    onCancelChapterTurn: () -> Unit = {},
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onPrevChapter: (startFromEnd: Boolean) -> Unit,
    onNextChapter: () -> Unit,
    onAppendNextScrollChapter: () -> Unit,
    onActiveScrollChapterChanged: (InkNodeDetailDto) -> Unit,
    onConsumeRestore: (episodeNodeId: String, token: Long) -> Unit,
    onConsumeJumpAnchor: (nonce: Int) -> Unit = {},
    onSaveScrollAnchor: (rowKey: String, offset: Int) -> Unit,
    onSaveMemoryAnchor: (episodeNodeId: String, anchor: InChapterMemoryAnchor) -> Unit,
    onOpenWorkDetail: () -> Unit,
    onOpenChapterComments: (chapterNodeId: String, chapterTitle: String) -> Unit,
    onOpenBlockComments: (chapterNodeId: String, chapterTitle: String, block: InkBodyBlockDto) -> Unit,
    onOpenSupplementalMatch: (MatchedSupplementalTarget) -> Unit,
    onReportBlock: (chapterNodeId: String, block: InkBodyBlockDto) -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onVisibleProgress: (chapterNodeId: String, blockId: String?, offset: Double, visibleUnitIds: List<String>) -> Unit,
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
            pageTurnEvents = pageTurnEvents,
            onToggleChrome = onToggleChrome,
            onCloseChrome = onCloseChrome,
            onAppendNextScrollChapter = onAppendNextScrollChapter,
            onActiveScrollChapterChanged = onActiveScrollChapterChanged,
            onConsumeRestore = onConsumeRestore,
            onConsumeJumpAnchor = onConsumeJumpAnchor,
            onSaveMemoryAnchor = onSaveMemoryAnchor,
            onOpenWorkDetail = onOpenWorkDetail,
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
        // Hoist clock/battery status above chapter key so page/chapter turns never re-register
        // BroadcastReceivers or run main-thread Binder IPC; only NovelRunningFooter reads its state.
        val statusClockState = rememberReaderStatusClockState()
        // A chapter commit replaces the pointer handlers and animation state as one unit.
        key(nodeDetail.node.id) {
            NovelPagedStage(
                workId = workId,
                work = work,
                nodeDetail = nodeDetail,
                hasPrevChapter = hasPrevChapter,
                hasNextChapter = hasNextChapter,
                committedPages = preparedPages,
                pageLayouts = pageLayouts,
                mediaPrefetch = mediaPrefetch,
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
                chapterTurnState = chapterTurnState,
                onChapterTurnSettledChanged = onChapterTurnSettledChanged,
                onCancelChapterTurn = onCancelChapterTurn,
                onToggleChrome = onToggleChrome,
                onCloseChrome = onCloseChrome,
                onPrevChapter = onPrevChapter,
                onNextChapter = onNextChapter,
                onConsumeRestore = onConsumeRestore,
                onConsumeJumpAnchor = onConsumeJumpAnchor,
                onSaveMemoryAnchor = onSaveMemoryAnchor,
                onOpenWorkDetail = onOpenWorkDetail,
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
    pageTurnEvents: Flow<Int>,
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onAppendNextScrollChapter: () -> Unit,
    onActiveScrollChapterChanged: (InkNodeDetailDto) -> Unit,
    onConsumeRestore: (episodeNodeId: String, token: Long) -> Unit,
    onConsumeJumpAnchor: (nonce: Int) -> Unit = {},
    onSaveMemoryAnchor: (episodeNodeId: String, anchor: InChapterMemoryAnchor) -> Unit,
    onOpenWorkDetail: () -> Unit,
    onOpenChapterComments: (chapterNodeId: String, chapterTitle: String) -> Unit,
    onOpenBlockComments: (chapterNodeId: String, chapterTitle: String, block: InkBodyBlockDto) -> Unit,
    onOpenSupplementalMatch: (MatchedSupplementalTarget) -> Unit,
    onReportBlock: (chapterNodeId: String, block: InkBodyBlockDto) -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onVisibleProgress: (chapterNodeId: String, blockId: String?, offset: Double, visibleUnitIds: List<String>) -> Unit,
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
    val rows = remember(effectiveChapters, readableIds, chapterIndex) {
        var globalOrder = 0
        buildList<NovelScrollRow> {
            effectiveChapters.forEach { ch ->
                val chId = ch.node.id
                val chTitle = InkFormatters.displayNodeTitle(ch.node)
                val resolvedIdx = readableIds.indexOf(chId).takeIf { it >= 0 } ?: chapterIndex
                val hasNext = ch.next != null || (resolvedIdx in readableIds.indices && resolvedIdx + 1 < readableIds.size)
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
                    ),
                )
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
        IgngLocalBackHandler(enabled = selectionRange != null) { selectionRange = null }
        var stageSize by remember { mutableStateOf(IntSize.Zero) }
        var lastReportedChapterId by remember { mutableStateOf(nodeDetail.node.id) }
        var appliedJumpNonce by remember { mutableIntStateOf(0) }
        var activeBookmarkChapterId by remember { mutableStateOf(nodeDetail.node.id) }
        var activeBookmarkBlock by remember { mutableStateOf<InkBodyBlockDto?>(nodeDetail.node.blocks.firstOrNull()) }
        var activeBookmarkProgress by remember { mutableStateOf(0.0) }

        val latestSelection by rememberUpdatedState(selectionRange)
        val latestChromeVisible by rememberUpdatedState(chromeVisible)
        val latestOnToggleChrome by rememberUpdatedState(onToggleChrome)
        val latestOnCloseChrome by rememberUpdatedState(onCloseChrome)

        // Restore saved/cloud block position inside the active continuous scroll stream
        LaunchedEffect(pendingRestore?.token, rows) {
            val req = pendingRestore ?: return@LaunchedEffect
            if (rows.none { it.chapter.node.id == req.episodeNodeId }) return@LaunchedEffect
            val targetIdx = if (!req.blockId.isNullOrBlank()) {
                rows.indexOfFirst {
                    it is NovelScrollRow.BlockRow &&
                        it.chapter.node.id == req.episodeNodeId &&
                        it.block.id == req.blockId
                }
            } else {
                rows.indexOfFirst { it.chapter.node.id == req.episodeNodeId }
            }
            if (targetIdx >= 0) {
                listState.scrollToItem(targetIdx)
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

        // Track active chapter, report server-valid block/unit coverage, persist pixel anchor & auto-append next chapter
        LaunchedEffect(listState, rows, effectiveChapters) {
            snapshotFlow {
                Triple(
                    listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String },
                    listState.firstVisibleItemIndex,
                    listState.firstVisibleItemScrollOffset,
                )
            }.collect { (keys, firstIdx, firstOffsetPx) ->
                val visibleRows = keys.mapNotNull { rowsByKey[it]?.value }
                if (visibleRows.isEmpty()) return@collect

                val topChapter = visibleRows.first().chapter
                val topChapterId = topChapter.node.id
                if (topChapterId != lastReportedChapterId) {
                    lastReportedChapterId = topChapterId
                    latestActiveChapterChanged(topChapter)
                }

                val validMap = unitsByChapterId[topChapterId].orEmpty()
                val visibleBlocksInChapter = visibleRows
                    .filterIsInstance<NovelScrollRow.BlockRow>()
                    .filter { it.chapter.node.id == topChapterId }
                    .map { it.block }
                val firstVisibleBlock = visibleBlocksInChapter.firstOrNull() ?: topChapter.node.blocks.firstOrNull()
                val lastVisibleBlockId = visibleBlocksInChapter.lastOrNull()?.id
                val chBlocks = topChapter.node.blocks
                val chProgress = if (chBlocks.isEmpty()) {
                    1.0
                } else {
                    val lastPos = lastVisibleBlockId?.let { id -> chBlocks.indexOfFirst { it.id == id } } ?: 0
                    ((lastPos.coerceAtLeast(0) + 1).toDouble() / chBlocks.size.toDouble()).coerceIn(0.0, 1.0)
                }
                activeBookmarkChapterId = topChapterId
                activeBookmarkBlock = firstVisibleBlock
                activeBookmarkProgress = chProgress

                val firstValidBlock = visibleBlocksInChapter.firstOrNull { it.id in validMap }
                val unitIds = visibleBlocksInChapter.mapNotNull { validMap[it.id] }.distinct()
                latestOnVisibleProgress(topChapterId, firstValidBlock?.id, 0.0, unitIds)
                latestOnSaveScrollAnchor(visibleRows.first().key, firstOffsetPx)
                latestOnSaveAnchor(
                    streamRootId,
                    InChapterMemoryAnchor(
                        blockId = firstValidBlock?.id,
                        scrollItemIndex = firstIdx,
                        scrollItemOffsetPx = firstOffsetPx,
                    ),
                )
                if (topChapterId != streamRootId && firstValidBlock != null) {
                    latestOnSaveAnchor(
                        topChapterId,
                        InChapterMemoryAnchor(blockId = firstValidBlock.id),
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
                    .pointerInput(registry) {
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
                            if (row.hasNextChapter) {
                                ChapterEndMark(
                                    chapterCommentCount = row.chapter.commentCounts.chapter,
                                    mutedColor = mutedColor,
                                    interactive = true,
                                    onOpenChapterComments = {
                                        onOpenChapterComments(row.chapter.node.id, row.chapterTitle)
                                    },
                                )
                            } else {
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
    chapterTurnState: ReaderChapterTurnState,
    onChapterTurnSettledChanged: (Boolean) -> Unit,
    onCancelChapterTurn: () -> Unit,
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onPrevChapter: (startFromEnd: Boolean) -> Unit,
    onNextChapter: () -> Unit,
    onConsumeRestore: (episodeNodeId: String, token: Long) -> Unit,
    onConsumeJumpAnchor: (nonce: Int) -> Unit = {},
    onSaveMemoryAnchor: (episodeNodeId: String, anchor: InChapterMemoryAnchor) -> Unit,
    onOpenWorkDetail: () -> Unit,
    onOpenChapterComments: (chapterNodeId: String, chapterTitle: String) -> Unit,
    onOpenBlockComments: (chapterNodeId: String, chapterTitle: String, block: InkBodyBlockDto) -> Unit,
    onOpenSupplementalMatch: (MatchedSupplementalTarget) -> Unit,
    onReportBlock: (chapterNodeId: String, block: InkBodyBlockDto) -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onVisibleProgress: (chapterNodeId: String, blockId: String?, offset: Double, visibleUnitIds: List<String>) -> Unit,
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

        val layout = NovelLayoutSpec(metrics, density, layoutDirection, fontResolver, prefs.novelLayoutPreferences(), readerTheme, captionTextStyle)
        val readySlices = committedPages?.takeIf { it.layout == layout && it.hasNext == hasNextChapter }?.slices
        var paginationAttempt by remember(nodeDetail.node.id) { mutableIntStateOf(0) }
        var preparedPages by remember(nodeDetail.node.id) {
            mutableStateOf<Result<List<NovelPageSlice>>?>(readySlices?.let { Result.success(it) })
        }
        LaunchedEffect(nodeDetail, chapterTitle, layout, frozenDims, hasNextChapter, readySlices, paginationAttempt) {
            preparedPages = try {
                Result.success(readySlices ?: pageLayouts.get(nodeDetail, chapterTitle, layout, frozenDims, hasNextChapter).slices)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }
        }
        val pages = preparedPages?.getOrNull()
        if (pages == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (preparedPages?.isFailure == true) {
                    IgngErrorTile(message = "本章排版失败", onRetry = {
                        preparedPages = null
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
                pages = pages,
                layout = layout,
                metrics = metrics,
                fullWidthPx = fullWidthPx,
                fullHeightPx = fullHeightPx,
                hasPrevChapter = hasPrevChapter,
                hasNextChapter = hasNextChapter,
                mediaPrefetch = mediaPrefetch,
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
                chapterTurnState = chapterTurnState,
                onChapterTurnSettledChanged = onChapterTurnSettledChanged,
                onCancelChapterTurn = onCancelChapterTurn,
                onToggleChrome = onToggleChrome,
                onCloseChrome = onCloseChrome,
                onPrevChapter = onPrevChapter,
                onNextChapter = onNextChapter,
                onConsumeRestore = onConsumeRestore,
                onConsumeJumpAnchor = onConsumeJumpAnchor,
                onSaveMemoryAnchor = onSaveMemoryAnchor,
                onOpenWorkDetail = onOpenWorkDetail,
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
    layout: NovelLayoutSpec,
    metrics: ReaderPageMetrics,
    fullWidthPx: Float,
    fullHeightPx: Float,
    hasPrevChapter: Boolean,
    hasNextChapter: Boolean,
    mediaPrefetch: ReaderMediaPrefetch,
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
    chapterTurnState: ReaderChapterTurnState,
    onChapterTurnSettledChanged: (Boolean) -> Unit,
    onCancelChapterTurn: () -> Unit,
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onPrevChapter: (startFromEnd: Boolean) -> Unit,
    onNextChapter: () -> Unit,
    onConsumeRestore: (episodeNodeId: String, token: Long) -> Unit,
    onConsumeJumpAnchor: (nonce: Int) -> Unit,
    onSaveMemoryAnchor: (episodeNodeId: String, anchor: InChapterMemoryAnchor) -> Unit,
    onOpenWorkDetail: () -> Unit,
    onOpenChapterComments: (chapterNodeId: String, chapterTitle: String) -> Unit,
    onOpenBlockComments: (chapterNodeId: String, chapterTitle: String, block: InkBodyBlockDto) -> Unit,
    onOpenSupplementalMatch: (MatchedSupplementalTarget) -> Unit,
    onReportBlock: (chapterNodeId: String, block: InkBodyBlockDto) -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onVisibleProgress: (chapterNodeId: String, blockId: String?, offset: Double, visibleUnitIds: List<String>) -> Unit,
    onCurrentBookmarkState: (CurrentBookmarkSnapshot, List<InkBookmarkDto>) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptic = rememberIgngHaptics()
    val motionIntensity = IgngTheme.motionIntensity
    val latestMotionIntensity by rememberUpdatedState(motionIntensity)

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
                    resolvePageIndexForRestore(pages, pendingRestore.blockId, pendingRestore.offset, fallbackPage = 0)
                savedAnchor != null ->
                    if (!savedAnchor.blockId.isNullOrBlank()) {
                        resolvePageIndexForAnchor(
                            pages = pages,
                            anchor = ReadingPageAnchor(savedAnchor.blockId, savedAnchor.charOffset),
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
            val seed = if (pendingRestore != null && pendingRestore.episodeNodeId == nodeDetail.node.id) {
                extractPageAnchor(pages.getOrNull(initialRestorePage))
            } else {
                savedAnchor
                    ?.takeIf { !it.blockId.isNullOrBlank() }
                    ?.let { ReadingPageAnchor(it.blockId!!, it.charOffset) }
            }
            mutableStateOf(seed)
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
                    val target = jump.blockId?.takeIf { it.isNotBlank() }?.let {
                        ReadingPageAnchor(it, jump.charOffset.coerceAtLeast(0))
                    }
                    currentPage = resolvePageIndexForAnchor(pages, target, 0)
                    pageAnchor = extractPageAnchor(pages.getOrNull(currentPage))
                    onConsumeJumpAnchor(jump.nonce)
                    restore?.let { onConsumeRestore(nodeDetail.node.id, it.token) }
                }
                restore != null -> {
                    currentPage = resolvePageIndexForRestore(pages, restore.blockId, restore.offset, fallbackPage = currentPage)
                    pageAnchor = extractPageAnchor(pages.getOrNull(currentPage))
                    onConsumeRestore(nodeDetail.node.id, restore.token)
                }
                else -> currentPage = resolvePageIndexForAnchor(pages, pageAnchor, currentPage)
            }
        }
        val safePage = currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        LaunchedEffect(nodeDetail.node.id, safePage, pages) {
            val slice = pages.getOrNull(safePage)
            val anchor = extractPageAnchor(slice)
            if (anchor != null) {
                pageAnchor = anchor
            }
            val (_, intraOffset) = extractValidProgressFromSlice(slice, unitByBlockId.keys)
            onSaveMemoryAnchor(
                nodeDetail.node.id,
                InChapterMemoryAnchor(
                    pageIndex = safePage,
                    blockId = anchor?.blockId,
                    charOffset = anchor?.charOffset ?: 0,
                    offset = intraOffset,
                ),
            )
        }
        LaunchedEffect(nodeDetail.node.id, safePage, pages, chapterBookmarks) {
            val slice = pages.getOrNull(safePage)
            val anchor = extractPageAnchor(slice)
            val ratio = (safePage + 1).toDouble() / pages.size.coerceAtLeast(1).toDouble()
            val matched = findBookmarksOnNovelPage(
                slice,
                chapterBookmarks.filter { it.nodeId == nodeDetail.node.id },
            )
            onCurrentBookmarkState(
                CurrentBookmarkSnapshot(
                    nodeId = nodeDetail.node.id,
                    blockId = anchor?.blockId,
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
        val reducedMotion = prefs.motionIntensity == MotionIntensity.REDUCED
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
        // Cross-chapter turn: the flip keeps running across the chapter boundary and, once settled,
        // holds the neighbor's page while the screen loads and commits the real chapter. It only
        // rolls back when the request fails or is cancelled.
        var isCrossChapterTurn by remember(nodeDetail.node.id) { mutableStateOf(false) }
        var chapterTurnHolding by remember(nodeDetail.node.id) { mutableStateOf(false) }
        var chapterTurnDirection by remember(nodeDetail.node.id) { mutableIntStateOf(0) }
        val latestOnChapterTurnSettledChanged by rememberUpdatedState(onChapterTurnSettledChanged)
        val latestOnCancelChapterTurn by rememberUpdatedState(onCancelChapterTurn)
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

        fun resolveCurrentPageIndex(): Int = currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))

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
                chapterIndex = chapterIndex,
                chapterTitle = chapterTitle,
                hasNextChapter = hasNextChapter,
            )
            delta > 0 -> usablePeek(peekNext)?.let { peek ->
                PageCanvasSpec(
                    nodeDetail = peek.chapter,
                    slice = peek.pages.slices.first(),
                    pageIndex = 0,
                    pageCount = peek.pages.slices.size,
                    chapterIndex = (chapterIndex + 1).coerceAtMost((totalChapters - 1).coerceAtLeast(0)),
                    chapterTitle = InkFormatters.displayNodeTitle(peek.chapter.node),
                    hasNextChapter = peek.pages.hasNext,
                )
            }
            delta < 0 && fromPage - 1 >= 0 -> PageCanvasSpec(
                nodeDetail = nodeDetail,
                slice = pages[fromPage - 1],
                pageIndex = fromPage - 1,
                pageCount = pages.size,
                chapterIndex = chapterIndex,
                chapterTitle = chapterTitle,
                hasNextChapter = hasNextChapter,
            )
            delta < 0 -> usablePeek(peekPrev)?.let { peek ->
                PageCanvasSpec(
                    nodeDetail = peek.chapter,
                    slice = peek.pages.slices.last(),
                    pageIndex = peek.pages.slices.lastIndex,
                    pageCount = peek.pages.slices.size,
                    chapterIndex = (chapterIndex - 1).coerceAtLeast(0),
                    chapterTitle = InkFormatters.displayNodeTitle(peek.chapter.node),
                    hasNextChapter = peek.pages.hasNext,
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
            chapterTurnHolding = false
            dragOffsetPx.floatValue = 0f
            simulationLastDriftY = 0f
            simulationRenderState.value = SimulationCurlRenderState.idle(fullWidthPx, fullHeightPx)
        }

        LaunchedEffect(prefs.novelFlipMode) {
            resetFlipVisualState()
        }

        LaunchedEffect(fullWidthPx, fullHeightPx, prefs.novelFlipMode) {
            if (prefs.novelFlipMode == InkNovelFlipMode.SIMULATION && !isCrossChapterTurn) {
                resetFlipVisualState()
            }
        }

        fun endChapterTurn() {
            if (!isCrossChapterTurn) return
            isCrossChapterTurn = false
            chapterTurnHolding = false
            chapterTurnDirection = 0
            latestOnChapterTurnSettledChanged(true)
        }

        fun settlePendingFlipIfAny() {
            val pending = pendingCommitAction
            resetFlipVisualState()
            if (isCrossChapterTurn) endChapterTurn()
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
            chapterTurn: Boolean = false,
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
            if (chapterTurn) {
                isCrossChapterTurn = true
                chapterTurnHolding = false
                chapterTurnDirection = direction
                latestOnChapterTurnSettledChanged(false)
            }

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

            val job = scope.launch {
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
                    if (holdAfterSettle) {
                        chapterTurnHolding = true
                        settled = true
                        latestOnChapterTurnSettledChanged(true)
                    }
                } finally {
                    if (activeFlipJob === selfJob) {
                        activeFlipJob = null
                        pendingCommitAction = null
                        if (!settled) {
                            flipTargetSpec = null
                            dragDirection = 0
                            isBoundaryDrag = false
                            chapterTurnHolding = false
                            if (isCrossChapterTurn) endChapterTurn()
                            dragOffsetPx.floatValue = 0f
                            simulationLastDriftY = 0f
                            simulationRenderState.value = SimulationCurlRenderState.idle(fullWidthPx, fullHeightPx)
                        }
                    }
                }
            }
            activeFlipJob = job
        }

        fun launchSimulationAnimation(
            trajectory: SimulationArcTrajectory,
            targetSpec: PageCanvasSpec?,
            direction: Int,
            boundary: Boolean = false,
            chapterTurn: Boolean = false,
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
            if (chapterTurn) {
                isCrossChapterTurn = true
                chapterTurnHolding = false
                chapterTurnDirection = direction
                latestOnChapterTurnSettledChanged(false)
            }

            val job = scope.launch {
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
                    if (holdAfterSettle) {
                        chapterTurnHolding = true
                        settled = true
                        latestOnChapterTurnSettledChanged(true)
                    }
                } finally {
                    if (activeFlipJob === selfJob) {
                        activeFlipJob = null
                        pendingCommitAction = null
                        if (!settled) {
                            flipTargetSpec = null
                            dragDirection = 0
                            isBoundaryDrag = false
                            chapterTurnHolding = false
                            if (isCrossChapterTurn) endChapterTurn()
                            dragOffsetPx.floatValue = 0f
                            simulationLastDriftY = 0f
                            simulationRenderState.value = SimulationCurlRenderState.idle(fullWidthPx, fullHeightPx)
                        }
                    }
                }
            }
            activeFlipJob = job
        }

        /** Rolls a cross-chapter flip back to the page the reader was actually on. */
        fun revertChapterTurn() {
            if (!isCrossChapterTurn) return
            if (prefs.novelFlipMode == InkNovelFlipMode.SIMULATION) {
                val dir = chapterTurnDirection.takeIf { it != 0 } ?: dragDirection
                val revertSpec = flipTargetSpec ?: resolveAdjacentSpec(dir)
                if (dir == 0 || revertSpec == null) {
                    resetFlipVisualState()
                    endChapterTurn()
                    return
                }
                val revertArc = planCrossChapterRevertArc(
                    direction = dir,
                    anchorZone = simulationAnchorZone,
                    width = fullWidthPx,
                    height = fullHeightPx,
                    reducedMotion = reducedMotion,
                )
                launchSimulationAnimation(
                    trajectory = revertArc,
                    targetSpec = revertSpec,
                    direction = dir,
                    chapterTurn = true,
                    holdAfterSettle = false,
                )
                return
            }
            val startOx = dragOffsetPx.floatValue
            if (abs(startOx) <= 0.5f) {
                resetFlipVisualState()
                endChapterTurn()
                return
            }
            launchFlipAnimation(
                startOffsetX = startOx,
                targetOffsetX = 0f,
                targetSpec = null,
                direction = chapterTurnDirection,
                isCancelOrSnapBack = true,
                chapterTurn = true,
                holdAfterSettle = false,
            )
        }

        fun animateTurn(delta: Int, tapYFraction: Float? = null) {
            if (delta == 0) return
            if (isCrossChapterTurn) {
                // Reversing during a settled cross-chapter turn cancels the pending request and
                // rolls the page back instead of silently swallowing the tap.
                if (chapterTurnHolding && (delta > 0) != (chapterTurnDirection > 0)) {
                    latestOnCancelChapterTurn()
                }
                return
            }
            settlePendingFlipIfAny()
            selectionRange = null
            val curPage = resolveCurrentPageIndex()
            val target = curPage + delta
            val adjacent = resolveAdjacentSpec(delta, fromPage = curPage)
            val direction = if (delta > 0) +1 else -1
            if (target < 0) {
                if (adjacent != null && prefs.novelFlipMode != InkNovelFlipMode.INSTANT) {
                    onPrevChapter(true)
                    if (prefs.novelFlipMode == InkNovelFlipMode.SIMULATION) {
                        val arc = planAutoTurnArc(
                            direction = -1,
                            tapYFraction = tapYFraction,
                            width = fullWidthPx,
                            height = fullHeightPx,
                            reducedMotion = reducedMotion,
                        )
                        launchSimulationAnimation(
                            trajectory = arc,
                            targetSpec = adjacent,
                            direction = -1,
                            chapterTurn = true,
                            holdAfterSettle = true,
                        )
                    } else {
                        launchFlipAnimation(
                            startOffsetX = 0f,
                            targetOffsetX = fullWidthPx,
                            targetSpec = adjacent,
                            direction = -1,
                            chapterTurn = true,
                            holdAfterSettle = true,
                        )
                    }
                } else {
                    onPrevChapter(true)
                }
                return
            }
            if (target >= pages.size) {
                if (adjacent != null && prefs.novelFlipMode != InkNovelFlipMode.INSTANT) {
                    onNextChapter()
                    if (prefs.novelFlipMode == InkNovelFlipMode.SIMULATION) {
                        val arc = planAutoTurnArc(
                            direction = +1,
                            tapYFraction = tapYFraction,
                            width = fullWidthPx,
                            height = fullHeightPx,
                            reducedMotion = reducedMotion,
                        )
                        launchSimulationAnimation(
                            trajectory = arc,
                            targetSpec = adjacent,
                            direction = +1,
                            chapterTurn = true,
                            holdAfterSettle = true,
                        )
                    } else {
                        launchFlipAnimation(
                            startOffsetX = 0f,
                            targetOffsetX = -fullWidthPx,
                            targetSpec = adjacent,
                            direction = +1,
                            chapterTurn = true,
                            holdAfterSettle = true,
                        )
                    }
                } else {
                    onNextChapter()
                }
                return
            }
            if (prefs.novelFlipMode == InkNovelFlipMode.INSTANT) {
                currentPage = target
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
                    onCommit = { currentPage = target },
                )
            } else {
                launchFlipAnimation(
                    startOffsetX = 0f,
                    targetOffsetX = if (delta > 0) -fullWidthPx else fullWidthPx,
                    targetSpec = adjacent,
                    direction = direction,
                    onCommit = { currentPage = target },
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
            if (prefs.novelFlipMode == InkNovelFlipMode.INSTANT) return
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

        fun finishHorizontalDrag(
            rawDragX: Float,
            velocityXPxPerSec: Float,
            velocityYPxPerSec: Float,
        ) {
            if (isCrossChapterTurn) return
            val curPage = resolveCurrentPageIndex()
            val hasPrevTarget = hasTargetInDirection(-1, fromPage = curPage)
            val hasNextTarget = hasTargetInDirection(+1, fromPage = curPage)
            val decision = resolveNovelDragCommit(
                rawDragXPx = rawDragX,
                velocityXPxPerSec = velocityXPxPerSec,
                fullWidthPx = fullWidthPx,
                density = density.density,
                hasPrevTarget = hasPrevTarget,
                hasNextTarget = hasNextTarget,
            )

            if (prefs.novelFlipMode == InkNovelFlipMode.INSTANT) {
                dragOffsetPx.floatValue = 0f
                dragDirection = 0
                isBoundaryDrag = false
                when (decision) {
                    NovelDragCommitResult.NEXT -> animateTurn(+1)
                    NovelDragCommitResult.PREV -> animateTurn(-1)
                    NovelDragCommitResult.NONE -> Unit
                }
                return
            }

            if (prefs.novelFlipMode == InkNovelFlipMode.SIMULATION) {
                val currentGeo = simulationRenderState.value.geometry
                when (decision) {
                    NovelDragCommitResult.NEXT -> {
                        val adjacent = resolveAdjacentSpec(+1, fromPage = curPage)
                        val startGeo = if (currentGeo.isActive && dragDirection > 0) {
                            currentGeo
                        } else {
                            computeDragCurlGeometry(
                                startX = simulationDragStartX,
                                startY = simulationDragStartY,
                                touchX = simulationDragStartX + rawDragX.coerceAtMost(-2f),
                                touchY = simulationDragStartY + simulationLastDriftY,
                                width = fullWidthPx,
                                height = fullHeightPx,
                                density = density.density,
                                direction = +1,
                                anchorZone = simulationAnchorZone,
                                isBoundaryDrag = adjacent == null,
                            )
                        }
                        when {
                            curPage + 1 < pages.size -> {
                                val arc = planReleaseArc(
                                    currentGeometry = startGeo,
                                    direction = +1,
                                    commit = true,
                                    velocityXPxPerSec = velocityXPxPerSec,
                                    velocityYPxPerSec = velocityYPxPerSec,
                                    density = density.density,
                                    lastVerticalDriftPx = simulationLastDriftY,
                                    reducedMotion = reducedMotion,
                                )
                                launchSimulationAnimation(
                                    trajectory = arc,
                                    targetSpec = adjacent,
                                    direction = +1,
                                    onCommit = { currentPage = curPage + 1 },
                                )
                            }
                            adjacent != null -> {
                                onNextChapter()
                                val arc = planReleaseArc(
                                    currentGeometry = startGeo,
                                    direction = +1,
                                    commit = true,
                                    velocityXPxPerSec = velocityXPxPerSec,
                                    velocityYPxPerSec = velocityYPxPerSec,
                                    density = density.density,
                                    lastVerticalDriftPx = simulationLastDriftY,
                                    reducedMotion = reducedMotion,
                                )
                                launchSimulationAnimation(
                                    trajectory = arc,
                                    targetSpec = adjacent,
                                    direction = +1,
                                    chapterTurn = true,
                                    holdAfterSettle = true,
                                )
                            }
                            else -> {
                                onNextChapter()
                                if (startGeo.isActive) {
                                    val arc = planReleaseArc(
                                        currentGeometry = startGeo,
                                        direction = +1,
                                        commit = false,
                                        velocityXPxPerSec = 0f,
                                        velocityYPxPerSec = 0f,
                                        density = density.density,
                                        lastVerticalDriftPx = simulationLastDriftY,
                                        reducedMotion = reducedMotion,
                                    )
                                    launchSimulationAnimation(
                                        trajectory = arc,
                                        targetSpec = null,
                                        direction = +1,
                                        boundary = true,
                                        onCommit = null,
                                    )
                                } else {
                                    resetFlipVisualState()
                                }
                            }
                        }
                    }

                    NovelDragCommitResult.PREV -> {
                        val adjacent = resolveAdjacentSpec(-1, fromPage = curPage)
                        val startGeo = if (currentGeo.isActive && dragDirection < 0) {
                            currentGeo
                        } else {
                            computeDragCurlGeometry(
                                startX = simulationDragStartX,
                                startY = simulationDragStartY,
                                touchX = simulationDragStartX + rawDragX.coerceAtLeast(2f),
                                touchY = simulationDragStartY + simulationLastDriftY,
                                width = fullWidthPx,
                                height = fullHeightPx,
                                density = density.density,
                                direction = -1,
                                anchorZone = simulationAnchorZone,
                                isBoundaryDrag = adjacent == null,
                            )
                        }
                        when {
                            curPage - 1 >= 0 -> {
                                val arc = planReleaseArc(
                                    currentGeometry = startGeo,
                                    direction = -1,
                                    commit = true,
                                    velocityXPxPerSec = velocityXPxPerSec,
                                    velocityYPxPerSec = velocityYPxPerSec,
                                    density = density.density,
                                    lastVerticalDriftPx = simulationLastDriftY,
                                    reducedMotion = reducedMotion,
                                )
                                launchSimulationAnimation(
                                    trajectory = arc,
                                    targetSpec = adjacent,
                                    direction = -1,
                                    onCommit = { currentPage = curPage - 1 },
                                )
                            }
                            adjacent != null -> {
                                onPrevChapter(true)
                                val arc = planReleaseArc(
                                    currentGeometry = startGeo,
                                    direction = -1,
                                    commit = true,
                                    velocityXPxPerSec = velocityXPxPerSec,
                                    velocityYPxPerSec = velocityYPxPerSec,
                                    density = density.density,
                                    lastVerticalDriftPx = simulationLastDriftY,
                                    reducedMotion = reducedMotion,
                                )
                                launchSimulationAnimation(
                                    trajectory = arc,
                                    targetSpec = adjacent,
                                    direction = -1,
                                    chapterTurn = true,
                                    holdAfterSettle = true,
                                )
                            }
                            else -> {
                                onPrevChapter(true)
                                launchFlipAnimation(
                                    startOffsetX = dragOffsetPx.floatValue,
                                    targetOffsetX = 0f,
                                    targetSpec = null,
                                    direction = -1,
                                    isCancelOrSnapBack = true,
                                    boundary = true,
                                    onCommit = null,
                                )
                            }
                        }
                    }

                    NovelDragCommitResult.NONE -> onDragCancel()
                }
                return
            }

            val startOx = dragOffsetPx.floatValue
            when (decision) {
                NovelDragCommitResult.NEXT -> {
                    val adjacent = resolveAdjacentSpec(+1, fromPage = curPage)
                    when {
                        curPage + 1 < pages.size -> launchFlipAnimation(
                            startOffsetX = startOx,
                            targetOffsetX = -fullWidthPx,
                            targetSpec = adjacent,
                            direction = +1,
                            initialVelocityPxPerSec = velocityXPxPerSec,
                            onCommit = { currentPage = curPage + 1 },
                        )
                        adjacent != null -> {
                            // Continue the finger's page turn across the chapter boundary: start the
                            // chapter load immediately and hold the neighbor page until it commits.
                            onNextChapter()
                            launchFlipAnimation(
                                startOffsetX = startOx,
                                targetOffsetX = -fullWidthPx,
                                targetSpec = adjacent,
                                direction = +1,
                                initialVelocityPxPerSec = velocityXPxPerSec,
                                chapterTurn = true,
                                holdAfterSettle = true,
                            )
                        }
                        else -> {
                            onNextChapter()
                            launchFlipAnimation(
                                startOffsetX = startOx,
                                targetOffsetX = 0f,
                                targetSpec = null,
                                direction = +1,
                                isCancelOrSnapBack = true,
                                boundary = true,
                                onCommit = null,
                            )
                        }
                    }
                }

                NovelDragCommitResult.PREV -> {
                    val adjacent = resolveAdjacentSpec(-1, fromPage = curPage)
                    when {
                        curPage - 1 >= 0 -> launchFlipAnimation(
                            startOffsetX = startOx,
                            targetOffsetX = fullWidthPx,
                            targetSpec = adjacent,
                            direction = -1,
                            initialVelocityPxPerSec = velocityXPxPerSec,
                            onCommit = { currentPage = curPage - 1 },
                        )
                        adjacent != null -> {
                            onPrevChapter(true)
                            launchFlipAnimation(
                                startOffsetX = startOx,
                                targetOffsetX = fullWidthPx,
                                targetSpec = adjacent,
                                direction = -1,
                                initialVelocityPxPerSec = velocityXPxPerSec,
                                chapterTurn = true,
                                holdAfterSettle = true,
                            )
                        }
                        else -> {
                            onPrevChapter(true)
                            launchFlipAnimation(
                                startOffsetX = startOx,
                                targetOffsetX = 0f,
                                targetSpec = null,
                                direction = -1,
                                isCancelOrSnapBack = true,
                                boundary = true,
                                onCommit = null,
                            )
                        }
                    }
                }

                NovelDragCommitResult.NONE -> onDragCancel(velocityXPxPerSec)
            }
        }

        // Hold the settled neighbor page until the screen commits the loaded chapter; roll it back
        // when the request failed or was cancelled (system back / reversal tap).
        LaunchedEffect(chapterTurnState, chapterTurnHolding) {
            if (!chapterTurnHolding) return@LaunchedEffect
            when (chapterTurnState) {
                ReaderChapterTurnState.LOADING -> Unit
                ReaderChapterTurnState.FAILED -> revertChapterTurn()
                ReaderChapterTurnState.IDLE -> {
                    // Let the request state settle before treating the turn as abandoned.
                    delay(120L)
                    if (chapterTurnHolding) {
                        latestOnCancelChapterTurn()
                        revertChapterTurn()
                    }
                }
            }
        }

        // Never leave the stage frozen on a turned page if the chapter request never settles.
        LaunchedEffect(isCrossChapterTurn) {
            if (!isCrossChapterTurn) return@LaunchedEffect
            delay(15_000L)
            if (isCrossChapterTurn) latestOnCancelChapterTurn()
        }

        val latestAnimateTurn by rememberUpdatedState<(Int, Float?) -> Unit> { direction, tapY ->
            animateTurn(direction, tapY)
        }
        val latestCrossChapterTurn by rememberUpdatedState(isCrossChapterTurn)
        LaunchedEffect(pageTurnEvents, nodeDetail.node.id) {
            pageTurnEvents.collect { dir -> latestAnimateTurn(if (dir >= 0) 1 else -1, null) }
        }

        // Report visible units on current page for server-valid reading coverage & intra-block anchor
        LaunchedEffect(nodeDetail.node.id, safePage, pages.size, unitByBlockId) {
            val slice = pages.getOrNull(safePage) ?: return@LaunchedEffect
            val pageBlocks = slice.items.mapNotNull { item ->
                when (item) {
                    is NovelPageItem.TextChunk -> item.block
                    is NovelPageItem.ImageBlock -> item.block
                    NovelPageItem.DividerBlock -> null
                }
            }
            val unitIds = pageBlocks.mapNotNull { unitByBlockId[it.id] }.distinct()
            val (validBlockId, intraOffset) = extractValidProgressFromSlice(slice, unitByBlockId.keys)
            onVisibleProgress(nodeDetail.node.id, validBlockId, intraOffset, unitIds)
        }

        val activeSecondarySpec = when {
            flipTargetSpec != null -> flipTargetSpec
            dragDirection > 0 -> resolveAdjacentSpec(+1)
            dragDirection < 0 -> resolveAdjacentSpec(-1)
            else -> null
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
            chapterIndex = chapterIndex,
            chapterTitle = chapterTitle,
            hasNextChapter = hasNextChapter,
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
                    .pointerInput(nodeDetail.node.id) {
                        val velocityTracker = VelocityTracker()
                        awaitEachGesture {
                            // requireUnconsumed = false: illustrations, comment badges and the
                            // chapter-end card own a clickable that consumes DOWN in the Main pass
                            // before this parent sees it. Skipping those gestures made swipes that
                            // start on top of such content silently do nothing.
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val pointerId = down.id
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
                            var movedBeyondSlop = false

                            fun tryLockHorizontalDrag(change: PointerInputChange): Boolean {
                                if (latestSelection != null || latestChromeVisible || latestCrossChapterTurn) {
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
                                    val change = event.changes.firstOrNull { it.id == pointerId }
                                    if (change == null || change.isConsumed) {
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
                                        movedBeyondSlop = true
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
                                if (!latestChromeVisible && !latestCrossChapterTurn) {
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
                                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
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
                                    val change = event.changes.firstOrNull { it.id == pointerId }
                                    if (change == null || change.isConsumed) {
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
                                    val change = event.changes.firstOrNull { it.id == pointerId }
                                    if (change == null || change.isConsumed) {
                                        dragCancelled = true
                                        break
                                    }
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    totalDragX = change.position.x - startPos.x
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    change.consume()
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
                                        latestOnDragCancel(0f)
                                    } else {
                                        val velocity = velocityTracker.calculateVelocity()
                                        latestFinishDrag(totalDragX, velocity.x, velocity.y)
                                    }
                                }
                                return@awaitEachGesture
                            }

                            // Phase 4: Clean single tap
                            val up = pointerUp ?: return@awaitEachGesture
                            if (up.isConsumed || longPressFired) return@awaitEachGesture
                            // Only reject taps that drifted clearly away from the down point; tiny
                            // thumb jitter past touchSlop used to swallow the tap entirely.
                            if (movedBeyondSlop &&
                                hypot(up.position.x - startPos.x, up.position.y - startPos.y) > touchSlop * 2.5f
                            ) {
                                return@awaitEachGesture
                            }

                            if (latestSelection != null) {
                                selectionRange = null
                                return@awaitEachGesture
                            }
                            if (latestChromeVisible) {
                                latestOnCloseChrome()
                                return@awaitEachGesture
                            }
                            val rx = up.position.x / size.width.coerceAtLeast(1)
                            val ry = up.position.y / size.height.coerceAtLeast(1)
                            when {
                                latestLeftHandTapMode && rx < 0.33f && ry > 0.55f -> latestAnimateTurn(+1, ry)
                                rx < 0.30f -> latestAnimateTurn(-1, ry)
                                rx > 0.70f -> latestAnimateTurn(+1, ry)
                                // The center tap only toggles chrome when no cross-chapter flip is
                                // in flight; during one, side taps cancel it and center taps are inert.
                                else -> if (!latestCrossChapterTurn) latestOnToggleChrome()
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
                        totalChapters = totalChapters,
                        workId = workId,
                        metrics = metrics,
                        prefs = prefs,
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
                        modifier = underModifier,
                    )
                }

                val hasIncomingCoverPrevOverlay = activeSecondarySpec != null &&
                    dragDirection < 0 &&
                    prefs.novelFlipMode == InkNovelFlipMode.COVER

                // Current active reading page (all offset & curl reads deferred to layer/draw phase)
                val topModifier = when (prefs.novelFlipMode) {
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
                    totalChapters = totalChapters,
                    workId = workId,
                    metrics = metrics,
                    prefs = prefs,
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
                        totalChapters = totalChapters,
                        workId = workId,
                        metrics = metrics,
                        prefs = prefs,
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
    totalChapters: Int,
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
        // Fixed-height minimal top running header (blank on page 0 so chapter title isn't duplicated,
        // matching web `NovelStage.js` while keeping identical geometry on every page)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(metrics.runningHeaderHeightDp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (!slice.showChapterHeader) {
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
                if (spec.hasNextChapter) {
                    ChapterEndMark(
                        chapterCommentCount = nodeDetail.commentCounts.chapter,
                        mutedColor = mutedColor,
                        interactive = !isPeek,
                        onOpenChapterComments = {
                            onOpenChapterComments(nodeDetail.node.id, spec.chapterTitle)
                        },
                    )
                } else {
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

        Spacer(Modifier.height(metrics.runningFooterGapDp))

        // Isolated running footer so periodic clock/battery ticks never recompose the prose layer
        NovelRunningFooter(
            statusClockState = statusClockState,
            pageIndex = spec.pageIndex,
            pageCount = spec.pageCount,
            chapterIndex = spec.chapterIndex,
            totalChapters = totalChapters,
            mutedColor = mutedColor,
            modifier = Modifier
                .fillMaxWidth()
                .height(metrics.runningFooterHeightDp),
        )
    }
}

@Composable
private fun NovelRunningFooter(
    statusClockState: ReaderStatusClockState,
    pageIndex: Int,
    pageCount: Int,
    chapterIndex: Int,
    totalChapters: Int,
    mutedColor: Color,
    modifier: Modifier = Modifier,
) {
    val clockText = statusClockState.clockText
    val batteryLevel = statusClockState.batteryPercent

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = buildString {
                append(clockText)
                if (batteryLevel != null) append("  $batteryLevel%")
            },
            style = IgngTheme.type.meta,
            color = mutedColor.copy(alpha = 0.78f),
        )
        Text(
            text = "第 ${pageIndex + 1}/$pageCount 页 · ${chapterIndex + 1}/${totalChapters.coerceAtLeast(1)}章",
            style = IgngTheme.type.meta,
            color = mutedColor.copy(alpha = 0.78f),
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
            model = url,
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

@Stable
private class ReaderStatusClockState(
    initialClockText: String,
) {
    var clockText by mutableStateOf(initialClockText)
    var batteryPercent by mutableStateOf<Int?>(null)
}

@Composable
private fun rememberReaderStatusClockState(): ReaderStatusClockState {
    val appContext = LocalContext.current.applicationContext
    val formatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val state = remember { ReaderStatusClockState(LocalTime.now().format(formatter)) }

    LaunchedEffect(state) {
        while (true) {
            val now = LocalTime.now()
            state.clockText = now.format(formatter)
            val msIntoMinute = now.second * 1_000L + now.nano / 1_000_000L
            delay((60_000L - msIntoMinute).coerceIn(1_000L, 60_000L))
        }
    }

    LaunchedEffect(appContext, state) {
        fun parseBattery(intent: Intent?): Int? {
            val cur = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            return if (cur >= 0 && scale > 0) ((cur * 100f) / scale).toInt().coerceIn(0, 100) else null
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                parseBattery(intent)?.let { state.batteryPercent = it }
            }
        }
        val registered = AtomicBoolean(false)
        try {
            val sticky = withContext(Dispatchers.IO) {
                ContextCompat.registerReceiver(
                    appContext,
                    receiver,
                    IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                ).also { registered.set(true) }
            }
            parseBattery(sticky)?.let { state.batteryPercent = it }
            awaitCancellation()
        } finally {
            if (registered.getAndSet(false)) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { appContext.unregisterReceiver(receiver) }
                }
            }
        }
    }

    return state
}
