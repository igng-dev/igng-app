package net.igng.ink.feature.reader

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngThumbnailImage
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkComicPageDto
import net.igng.ink.core.model.InkComicReadMode
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkWorkDetailDto
import kotlin.math.abs

/**
 * Unified zoomed-in threshold: the pager scroll switch, the pinch/pan detector and the double-tap
 * reset all share it so a page can never be "half zoomed" — which used to create a dead band where
 * swipes were consumed by the pan handler while the pager still expected to page.
 */
private const val COMIC_ZOOMED_THRESHOLD = 1.05f

/**
 * Resolves the next zoom scale for one pinch step. Scales at or below the threshold snap back to
 * exactly 1x so a page is never left "half zoomed" (pager enabled while the pan handler still owns
 * single-finger swipes); real zoom is capped at 3.2x.
 */
internal fun resolveComicPinchZoom(rawZoom: Float): Float =
    if (rawZoom <= COMIC_ZOOMED_THRESHOLD) 1f else rawZoom.coerceAtMost(3.2f)

/** Whether [zoom] counts as zoomed-in for both the pager and the pinch/pan detector. */
internal fun isComicZoomed(zoom: Float): Boolean = zoom > COMIC_ZOOMED_THRESHOLD

internal data class ComicVisibleProgressReport(
    val episodeNodeId: String,
    val episodeKind: String,
    val pageId: String?,
    val pageIndex: Int?,
    val offset: Double,
    val chapterProgress: Double = 0.0,
    val bookProgress: Double = 0.0,
    val visibleUnitRanges: List<Triple<String, Double, Double>> = emptyList(),
)

private data class ComicStripVisibleItem(
    val key: String,
    val offsetPx: Int,
    val sizePx: Int,
)

private data class ComicStripViewportSnapshot(
    val visibleItems: List<ComicStripVisibleItem>,
    val viewportStartPx: Int,
    val viewportEndPx: Int,
    val firstVisibleIndex: Int,
    val firstVisibleOffsetPx: Int,
    val canScrollForward: Boolean,
)

private sealed interface ComicStripRow {
    val key: String
    val episode: InkNodeDetailDto

    data class PageRow(
        override val key: String,
        override val episode: InkNodeDetailDto,
        val episodeTitle: String,
        val page: InkComicPageDto,
        val pageIndexInEpisode: Int,
        val pageUrl: String,
    ) : ComicStripRow

    data class EpisodeEndRow(
        override val key: String,
        override val episode: InkNodeDetailDto,
        val episodeTitle: String,
        val episodeIndex: Int,
        val hasNextEpisode: Boolean,
    ) : ComicStripRow
}

/**
 * Native Ink Comic (GALLERY) Reader Stage supporting:
 * - Continuous strip scroll mode (`SCROLL`, default) with seamless next-episode streaming,
 *   pre-sized aspect ratios, pinch/double-tap zoom, & Coil 4-page ahead prefetch
 * - Single-page LTR & RTL Japanese manga modes (`PAGE_LTR`, `PAGE_RTL`) via HorizontalPager
 *   with direct swipe/tap/volume cross-episode turning (no trailing button slide)
 * - Exact page-ID restoration across child navigation and cross-device sync
 */
@Composable
internal fun ComicStage(
    container: InkAppContainer,
    workId: Int,
    work: InkWorkDetailDto?,
    nodeDetail: InkNodeDetailDto,
    scrollEpisodes: List<InkNodeDetailDto>,
    streamEpoch: Long,
    scrollAnchor: ReaderScrollAnchor?,
    mediaPrefetch: ReaderMediaPrefetch,
    onSaveScrollAnchor: (rowKey: String, offset: Int) -> Unit,
    loadingNextEpisode: Boolean,
    episodeIndex: Int,
    totalEpisodes: Int,
    bookProgressIndex: BookProgressIndex,
    statusClockState: ReaderStatusClockState,
    initialStartFromEnd: Boolean,
    pendingRestore: PendingChapterRestore?,
    savedAnchor: InChapterMemoryAnchor?,
    chromeVisible: Boolean,
    jumpAnchor: ReaderJumpAnchor? = null,
    chapterBookmarks: List<InkBookmarkDto> = emptyList(),
    safeInsets: ReaderSafeInsets,
    prefs: InkAppPreferences,
    pageTurnEvents: Flow<Int>,
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onPrevEpisode: (startFromEnd: Boolean) -> Unit,
    onNextEpisode: () -> Unit,
    onAppendNextScrollEpisode: () -> Unit,
    onOpenScrollWarning: (() -> Unit)?,
    onActiveScrollEpisodeChanged: (InkNodeDetailDto) -> Unit,
    onConsumeRestore: (episodeNodeId: String, token: Long) -> Unit,
    onConsumeJumpAnchor: (nonce: Int) -> Unit = {},
    onSaveMemoryAnchor: (episodeNodeId: String, anchor: InChapterMemoryAnchor) -> Unit,
    onOpenWorkDetail: () -> Unit,
    onOpenEpisodeComments: (episodeNodeId: String, episodeTitle: String) -> Unit,
    onOpenImageComments: (InkComicPageDto, episodeTitle: String) -> Unit,
    onLongPressPage: (InkComicPageDto, String, InkNodeDetailDto) -> Unit,
    onVisibleProgress: (ComicVisibleProgressReport) -> Unit,
    onCurrentBookmarkState: (CurrentBookmarkSnapshot, List<InkBookmarkDto>) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    if (prefs.comicReadMode == InkComicReadMode.SCROLL) {
        ComicStripScrollStage(
            container = container,
            workId = workId,
            work = work,
            nodeDetail = nodeDetail,
            scrollEpisodes = scrollEpisodes,
            streamEpoch = streamEpoch,
            scrollAnchor = scrollAnchor,
            mediaPrefetch = mediaPrefetch,
            onSaveScrollAnchor = onSaveScrollAnchor,
            loadingNextEpisode = loadingNextEpisode,
            episodeIndex = episodeIndex,
            totalEpisodes = totalEpisodes,
            bookProgressIndex = bookProgressIndex,
            statusClockState = statusClockState,
            pendingRestore = pendingRestore,
            savedAnchor = savedAnchor,
            chromeVisible = chromeVisible,
            jumpAnchor = jumpAnchor,
            chapterBookmarks = chapterBookmarks,
            safeInsets = safeInsets,
            pageTurnEvents = pageTurnEvents,
            onToggleChrome = onToggleChrome,
            onCloseChrome = onCloseChrome,
            onAppendNextScrollEpisode = onAppendNextScrollEpisode,
            onOpenScrollWarning = onOpenScrollWarning,
            onActiveScrollEpisodeChanged = onActiveScrollEpisodeChanged,
            onConsumeRestore = onConsumeRestore,
            onConsumeJumpAnchor = onConsumeJumpAnchor,
            onSaveMemoryAnchor = onSaveMemoryAnchor,
            onOpenWorkDetail = onOpenWorkDetail,
            onOpenEpisodeComments = onOpenEpisodeComments,
            onOpenImageComments = onOpenImageComments,
            onLongPressPage = onLongPressPage,
            onVisibleProgress = onVisibleProgress,
            onCurrentBookmarkState = onCurrentBookmarkState,
            modifier = modifier,
        )
    } else {
        ComicSinglePageStage(
            container = container,
            mediaPrefetch = mediaPrefetch,
            workId = workId,
            nodeDetail = nodeDetail,
            episodeIndex = episodeIndex,
            hasNextEpisode = nodeDetail.next != null || (totalEpisodes > 0 && episodeIndex < totalEpisodes - 1),
            bookProgressIndex = bookProgressIndex,
            statusClockState = statusClockState,
            initialStartFromEnd = initialStartFromEnd,
            pendingRestore = pendingRestore,
            savedAnchor = savedAnchor,
            chromeVisible = chromeVisible,
            jumpAnchor = jumpAnchor,
            chapterBookmarks = chapterBookmarks,
            safeInsets = safeInsets,
            rtl = prefs.comicReadMode == InkComicReadMode.PAGE_RTL,
            pageTurnEvents = pageTurnEvents,
            onToggleChrome = onToggleChrome,
            onCloseChrome = onCloseChrome,
            onPrevEpisode = onPrevEpisode,
            onNextEpisode = onNextEpisode,
            onConsumeRestore = onConsumeRestore,
            onConsumeJumpAnchor = onConsumeJumpAnchor,
            onSaveMemoryAnchor = onSaveMemoryAnchor,
            onOpenImageComments = onOpenImageComments,
            onLongPressPage = onLongPressPage,
            onVisibleProgress = onVisibleProgress,
            onCurrentBookmarkState = onCurrentBookmarkState,
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ComicStripScrollStage(
    container: InkAppContainer,
    workId: Int,
    work: InkWorkDetailDto?,
    nodeDetail: InkNodeDetailDto,
    scrollEpisodes: List<InkNodeDetailDto>,
    streamEpoch: Long,
    scrollAnchor: ReaderScrollAnchor?,
    mediaPrefetch: ReaderMediaPrefetch,
    onSaveScrollAnchor: (rowKey: String, offset: Int) -> Unit,
    loadingNextEpisode: Boolean,
    episodeIndex: Int,
    totalEpisodes: Int,
    bookProgressIndex: BookProgressIndex,
    statusClockState: ReaderStatusClockState,
    pendingRestore: PendingChapterRestore?,
    savedAnchor: InChapterMemoryAnchor?,
    chromeVisible: Boolean,
    jumpAnchor: ReaderJumpAnchor?,
    chapterBookmarks: List<InkBookmarkDto>,
    safeInsets: ReaderSafeInsets,
    pageTurnEvents: Flow<Int>,
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onAppendNextScrollEpisode: () -> Unit,
    onOpenScrollWarning: (() -> Unit)?,
    onActiveScrollEpisodeChanged: (InkNodeDetailDto) -> Unit,
    onConsumeRestore: (episodeNodeId: String, token: Long) -> Unit,
    onConsumeJumpAnchor: (nonce: Int) -> Unit = {},
    onSaveMemoryAnchor: (episodeNodeId: String, anchor: InChapterMemoryAnchor) -> Unit,
    onOpenWorkDetail: () -> Unit,
    onOpenEpisodeComments: (episodeNodeId: String, episodeTitle: String) -> Unit,
    onOpenImageComments: (InkComicPageDto, episodeTitle: String) -> Unit,
    onLongPressPage: (InkComicPageDto, String, InkNodeDetailDto) -> Unit,
    onVisibleProgress: (ComicVisibleProgressReport) -> Unit,
    onCurrentBookmarkState: (CurrentBookmarkSnapshot, List<InkBookmarkDto>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val navBottom = safeInsets.bottom
    val bgColor = Color(0xFF0E1013)
    val accent = IgngTheme.colors.accent

    val effectiveEpisodes = remember(scrollEpisodes, nodeDetail) {
        if (scrollEpisodes.isNotEmpty()) scrollEpisodes else listOf(nodeDetail)
    }
    val streamRootId = effectiveEpisodes.first().node.id
    val readableIds = remember(work?.nodes, work?.readingSequence) {
        work?.readableDirectoryNodes()?.map { it.id }.orEmpty()
    }
    val rows = remember(effectiveEpisodes, readableIds, workId, episodeIndex) {
        buildList<ComicStripRow> {
            effectiveEpisodes.forEach { ep ->
                val epId = ep.node.id
                val epTitle = InkFormatters.displayNodeTitle(ep.node)
                val resolvedIdx = readableIds.indexOf(epId).takeIf { it >= 0 } ?: episodeIndex
                val hasNext = ep.next != null || (resolvedIdx in readableIds.indices && resolvedIdx + 1 < readableIds.size)
                ep.pages.forEachIndexed { pIdx, page ->
                    val url = ep.resolvePageUrl(workId, page, container.endpoints)
                        ?: ""
                    add(
                        ComicStripRow.PageRow(
                            key = "pg_${epId}_${page.id.ifBlank { pIdx.toString() }}",
                            episode = ep,
                            episodeTitle = epTitle,
                            page = page,
                            pageIndexInEpisode = pIdx,
                            pageUrl = url,
                        ),
                    )
                }
                add(
                    ComicStripRow.EpisodeEndRow(
                        key = "ep_end_$epId",
                        episode = ep,
                        episodeTitle = epTitle,
                        episodeIndex = resolvedIdx,
                        hasNextEpisode = hasNext,
                    ),
                )
            }
        }
    }
    val unitsByEpisodeId = remember(effectiveEpisodes) {
        effectiveEpisodes.associate { ep ->
            ep.node.id to ep.units.mapNotNull { u -> (u.nodeId ?: u.blockId)?.let { it to u.id } }.toMap()
        }
    }

    val latestAppendNext by rememberUpdatedState(onAppendNextScrollEpisode)
    val latestActiveEpChanged by rememberUpdatedState(onActiveScrollEpisodeChanged)
    val latestOnVisibleProgress by rememberUpdatedState(onVisibleProgress)
    val latestOnSaveScrollAnchor by rememberUpdatedState(onSaveScrollAnchor)
    val rowsByKey = remember(rows) { rows.withIndex().associateBy { it.value.key } }
    val latestOnSaveAnchor by rememberUpdatedState(onSaveMemoryAnchor)
    val latestOnCurrentBookmarkState by rememberUpdatedState(onCurrentBookmarkState)

    key(streamEpoch) {
        val rowIndex = scrollAnchor?.let { rowsByKey[it.rowKey]?.index }
        val semanticIndex = savedAnchor?.comicPageId?.let { anchorId ->
            rows.indexOfFirst { it is ComicStripRow.PageRow && it.episode.node.id == nodeDetail.node.id && it.page.id == anchorId }
                .takeIf { it >= 0 }
        }
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = rowIndex ?: semanticIndex ?: 0,
            initialFirstVisibleItemScrollOffset = if (rowIndex != null) scrollAnchor?.offsetPx ?: 0 else 0,
        )
        var lastReportedEpisodeId by remember { mutableStateOf(nodeDetail.node.id) }
        var appliedJumpNonce by remember { mutableIntStateOf(0) }
        var activeBookmarkEpId by remember { mutableStateOf(nodeDetail.node.id) }
        var activeBookmarkPageIndex by remember { mutableIntStateOf(0) }
        var activeFooterEpId by remember { mutableStateOf(nodeDetail.node.id) }
        var activeFooterEpIndex by remember { mutableIntStateOf(episodeIndex) }
        var activeFooterHasNext by remember {
            mutableStateOf(
                nodeDetail.next != null || (totalEpisodes > 0 && episodeIndex < totalEpisodes - 1),
            )
        }
        var activeFooterPageIndex by remember { mutableIntStateOf(0) }
        var activeFooterPageCount by remember { mutableIntStateOf(nodeDetail.pages.size) }
        var activeFooterAtEnd by remember { mutableStateOf(false) }

        // Restore specific comic page + intra-page webtoon fraction from cloud/local position (L1 -> L2 -> L3)
        LaunchedEffect(pendingRestore?.token, rows) {
            val req = pendingRestore ?: return@LaunchedEffect
            if (rows.none { it.episode.node.id == req.episodeNodeId }) return@LaunchedEffect
            val epPageRows = rows.withIndex().filter { (_, r) ->
                r is ComicStripRow.PageRow && r.episode.node.id == req.episodeNodeId
            }
            // L1: exact pageId
            var targetIdx = if (!req.comicPageId.isNullOrBlank()) {
                epPageRows.firstOrNull { (_, r) -> (r as ComicStripRow.PageRow).page.id == req.comicPageId }?.index ?: -1
            } else -1
            // L2: pageIndex fallback
            if (targetIdx < 0 && req.pageIndex != null) {
                targetIdx = epPageRows.firstOrNull { (_, r) ->
                    (r as ComicStripRow.PageRow).pageIndexInEpisode == req.pageIndex
                }?.index ?: -1
            }
            // L3: chapterProgress ratio fallback
            if (targetIdx < 0 && req.chapterProgress > 0.0 && epPageRows.isNotEmpty()) {
                val pick = ((epPageRows.size - 1) * req.chapterProgress.coerceIn(0.0, 1.0))
                    .toInt()
                    .coerceIn(0, epPageRows.lastIndex)
                targetIdx = epPageRows[pick].index
            }
            if (targetIdx < 0) {
                targetIdx = rows.indexOfFirst { it.episode.node.id == req.episodeNodeId }
            }
            if (targetIdx >= 0) {
                listState.scrollToItem(targetIdx, 0)
                val subFrac = req.offset.coerceIn(0.0, 0.98)
                if (subFrac > 0.02) {
                    withFrameNanos { }
                    val itemInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIdx }
                    val px = ((itemInfo?.size ?: 0) * subFrac).toInt().coerceAtLeast(0)
                    if (px > 0) {
                        listState.scrollToItem(targetIdx, px)
                    }
                }
            }
            onConsumeRestore(req.episodeNodeId, req.token)
        }

        // Apply exact bookmark jump within continuous comic stream
        LaunchedEffect(jumpAnchor?.nonce, rows) {
            val pending = jumpAnchor ?: return@LaunchedEffect
            if (pending.nonce == appliedJumpNonce) return@LaunchedEffect
            if (rows.none { it.episode.node.id == pending.nodeId }) return@LaunchedEffect
            appliedJumpNonce = pending.nonce
            val byId = pending.pageId?.takeIf { it.isNotBlank() }?.let { pid ->
                rows.indexOfFirst {
                    it is ComicStripRow.PageRow &&
                        it.episode.node.id == pending.nodeId &&
                        it.page.id == pid
                }
            } ?: -1
            val byIdx = if (byId < 0 && pending.pageIndex != null) {
                rows.indexOfFirst {
                    it is ComicStripRow.PageRow &&
                        it.episode.node.id == pending.nodeId &&
                        it.pageIndexInEpisode == pending.pageIndex
                }
            } else {
                -1
            }
            val targetIdx = when {
                byId >= 0 -> byId
                byIdx >= 0 -> byIdx
                else -> rows.indexOfFirst { it.episode.node.id == pending.nodeId }
            }
            if (targetIdx >= 0) {
                listState.scrollToItem(targetIdx)
                val row = rows.getOrNull(targetIdx)
                activeBookmarkEpId = pending.nodeId
                activeBookmarkPageIndex = (row as? ComicStripRow.PageRow)?.pageIndexInEpisode ?: (pending.pageIndex ?: 0)
            }
            onConsumeJumpAnchor(pending.nonce)
        }

        LaunchedEffect(pageTurnEvents, rows.size) {
            pageTurnEvents.collectLatest { dir ->
                val next = (listState.firstVisibleItemIndex + if (dir > 0) 1 else -1)
                    .coerceIn(0, (rows.size - 1).coerceAtLeast(0))
                listState.animateScrollToItem(next)
            }
        }

        LaunchedEffect(activeBookmarkEpId, activeBookmarkPageIndex, effectiveEpisodes, chapterBookmarks) {
            val ep = effectiveEpisodes.firstOrNull { it.node.id == activeBookmarkEpId } ?: nodeDetail
            val epPages = ep.pages
            val total = epPages.size.coerceAtLeast(1)
            val safeIdx = activeBookmarkPageIndex.coerceIn(0, (epPages.size - 1).coerceAtLeast(0))
            val page = epPages.getOrNull(safeIdx)
            val matched = chapterBookmarks.filter { bm ->
                bm.nodeId == ep.node.id && (
                    (page != null && bm.pageId == page.id) ||
                        (bm.pageId.isNullOrBlank() && bm.pageIndex == safeIdx)
                    )
            }
            latestOnCurrentBookmarkState(
                CurrentBookmarkSnapshot(
                    nodeId = ep.node.id,
                    pageId = page?.id,
                    pageIndex = if (epPages.isNotEmpty()) safeIdx else null,
                    progressRatio = ((safeIdx + 1).toDouble() / total.toDouble()).coerceIn(0.0, 1.0),
                    excerpt = if (epPages.isNotEmpty()) "第 ${safeIdx + 1} / $total 页" else InkFormatters.displayNodeTitle(ep.node),
                ),
                matched,
            )
        }

        // Track visible panels, 25% focus-line webtoon pageFraction, exact unit ranges & append next episode
        LaunchedEffect(listState, rows, effectiveEpisodes) {
            snapshotFlow {
                val layoutInfo = listState.layoutInfo
                ComicStripViewportSnapshot(
                    visibleItems = layoutInfo.visibleItemsInfo.mapNotNull { info ->
                        val k = info.key as? String ?: return@mapNotNull null
                        ComicStripVisibleItem(key = k, offsetPx = info.offset, sizePx = info.size)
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
                val focusY = vpStart + ((vpEnd - vpStart) * 0.25f).toInt()

                val focusRowPair = resolvedVisible.firstOrNull { (item, _) ->
                    item.offsetPx <= focusY && (item.offsetPx + item.sizePx) > focusY
                } ?: resolvedVisible.first()

                val topEpisode = focusRowPair.second.episode
                val topEpId = topEpisode.node.id
                if (topEpId != lastReportedEpisodeId) {
                    lastReportedEpisodeId = topEpId
                    latestActiveEpChanged(topEpisode)
                }

                val topEpIdx = readableIds.indexOf(topEpId).takeIf { it >= 0 } ?: episodeIndex
                val topEpHasNext = topEpisode.next != null ||
                    (topEpIdx in readableIds.indices && topEpIdx + 1 < readableIds.size)
                val topEpEndVisible = visibleRows.any {
                    it is ComicStripRow.EpisodeEndRow && it.episode.node.id == topEpId
                }

                val visiblePagePairsInEp = resolvedVisible.mapNotNull { (item, row) ->
                    val pr = row as? ComicStripRow.PageRow ?: return@mapNotNull null
                    if (pr.episode.node.id != topEpId) null else item to pr
                }
                val visiblePagesInEp = visiblePagePairsInEp.map { it.second }
                val focusPagePair = visiblePagePairsInEp.firstOrNull { (item, _) ->
                    item.offsetPx <= focusY && (item.offsetPx + item.sizePx) > focusY
                } ?: visiblePagePairsInEp.firstOrNull()
                val lastPageRow = visiblePagesInEp.lastOrNull()
                val focusPageRow = focusPagePair?.second
                val focusPage = focusPageRow?.page ?: topEpisode.pages.firstOrNull()
                val epPageCount = topEpisode.pages.size
                val atEpisodeEnd = topEpEndVisible || (!snap.canScrollForward && !topEpHasNext)

                val pageFraction = when {
                    atEpisodeEnd -> 1.0
                    focusPagePair != null && focusPagePair.first.sizePx > 0 -> {
                        val (item, _) = focusPagePair
                        ((focusY - item.offsetPx).toDouble() / item.sizePx.toDouble()).coerceIn(0.0, 0.999)
                    }
                    else -> 0.0
                }
                val focusPageIdx = focusPageRow?.pageIndexInEpisode
                    ?: if (atEpisodeEnd && epPageCount > 0) epPageCount - 1 else 0
                val chProgress = when {
                    atEpisodeEnd || epPageCount <= 0 -> 1.0
                    else -> ((focusPageIdx.toDouble() + pageFraction) / epPageCount.toDouble()).coerceIn(0.0, 1.0)
                }

                activeBookmarkEpId = topEpId
                activeBookmarkPageIndex = focusPageIdx
                activeFooterEpId = topEpId
                activeFooterEpIndex = topEpIdx
                activeFooterHasNext = topEpHasNext
                activeFooterPageCount = epPageCount
                activeFooterPageIndex = when {
                    epPageCount <= 0 -> 0
                    atEpisodeEnd -> epPageCount - 1
                    else -> lastPageRow?.pageIndexInEpisode ?: focusPageIdx
                }
                activeFooterAtEnd = atEpisodeEnd

                val unitMap = unitsByEpisodeId[topEpId].orEmpty()
                val unitRanges = visiblePagePairsInEp.mapNotNull { (item, pr) ->
                    val uid = unitMap[pr.page.id] ?: return@mapNotNull null
                    val h = item.sizePx.coerceAtLeast(1).toDouble()
                    val s = ((vpStart - item.offsetPx).toDouble() / h).coerceIn(0.0, 0.99)
                    val e = ((vpEnd - item.offsetPx).toDouble() / h).coerceIn(s + 0.01, 1.0)
                    Triple(uid, s, e)
                }
                val bookSnap = bookProgressIndex.compute(
                    nodeId = topEpId,
                    chapterIndex = topEpIdx,
                    chapterRatio = chProgress,
                    atEndOfChapter = atEpisodeEnd,
                    hasNextChapter = topEpHasNext,
                )
                latestOnVisibleProgress(
                    ComicVisibleProgressReport(
                        episodeNodeId = topEpId,
                        episodeKind = topEpisode.node.kind,
                        pageId = focusPage?.id,
                        pageIndex = if (epPageCount > 0) focusPageIdx else null,
                        offset = pageFraction,
                        chapterProgress = chProgress,
                        bookProgress = (bookSnap.percent / 100.0).coerceIn(0.0, 1.0),
                        visibleUnitRanges = unitRanges,
                    ),
                )
                latestOnSaveScrollAnchor(visibleRows.first().key, firstOffsetPx)
                latestOnSaveAnchor(
                    streamRootId,
                    InChapterMemoryAnchor(
                        pageIndex = focusPageIdx,
                        offset = pageFraction,
                        scrollItemIndex = firstIdx,
                        scrollItemOffsetPx = firstOffsetPx,
                        comicPageId = focusPage?.id,
                    ),
                )
                if (topEpId != streamRootId && focusPage != null) {
                    latestOnSaveAnchor(
                        topEpId,
                        InChapterMemoryAnchor(
                            pageIndex = focusPageIdx,
                            offset = pageFraction,
                            comicPageId = focusPage.id,
                        ),
                    )
                }

                val lastVisibleIdx = rowsByKey[visibleRows.last().key]?.index ?: -1
                val lastEp = effectiveEpisodes.lastOrNull()
                val lastEpIdx = lastEp?.let { readableIds.indexOf(it.node.id) } ?: -1
                val nextEpId = lastEp?.next ?: readableIds.getOrNull(lastEpIdx + 1)
                if (!nextEpId.isNullOrBlank() && lastVisibleIdx >= (rows.lastIndex - 3).coerceAtLeast(0)) {
                    latestAppendNext()
                }
            }
        }

        LaunchedEffect(listState, rows) {
            snapshotFlow {
                val info = listState.layoutInfo
                val lastKey = info.visibleItemsInfo.lastOrNull()?.key as? String
                val firstAhead = lastKey?.let { rowsByKey[it]?.index?.plus(1) }
                val nextRows = if (firstAhead != null) {
                    rows.subList(firstAhead, (firstAhead + 4).coerceAtMost(rows.size))
                } else emptyList()
                info.viewportSize.width to nextRows.filterIsInstance<ComicStripRow.PageRow>().map { it.pageUrl }
            }.collectLatest { (width, urls) -> mediaPrefetch.warm(urls, width) }
        }

        Box(
            modifier = modifier
                .fillMaxSize()
                .background(bgColor),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize(),
                contentPadding = PaddingValues(bottom = 44.dp + navBottom),
            ) {
                items(
                    items = rows,
                    key = { it.key },
                ) { row ->
                    when (row) {
                        is ComicStripRow.PageRow -> {
                            val page = row.page
                            val aspect = resolveComicPageAspectRatio(page, row.episode)
                            val imgCommentCount = row.episode.commentCounts.images[page.id] ?: 0
                            // Per-page zoom: the old implementation scaled the whole LazyColumn with a
                            // graphicsLayer, which broke hit-testing, dropped vertical panning and made
                            // double-tap behave inconsistently. Zoom now stays local to the tapped page.
                            var pageZoom by remember(page.id) { mutableFloatStateOf(1f) }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clipToBounds()
                                    .combinedClickable(
                                        onClick = { if (chromeVisible) onCloseChrome() else onToggleChrome() },
                                        onDoubleClick = {
                                            pageZoom = if (pageZoom > COMIC_ZOOMED_THRESHOLD) 1f else 2f
                                        },
                                        onLongClick = { onLongPressPage(page, row.pageUrl, row.episode) },
                                    ),
                            ) {
                                IgngThumbnailImage(
                                    model = LocalReaderImages.current.model(row.pageUrl),
                                    contentDescription = page.alt ?: page.caption ?: "${row.episodeTitle} 第 ${row.pageIndexInEpisode + 1} 页",
                                    shape = RoundedCornerShape(0.dp),
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(aspect)
                                        .graphicsLayer {
                                            scaleX = pageZoom
                                            scaleY = pageZoom
                                        },
                                )

                                if (imgCommentCount > 0) {
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(10.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(Color.Black.copy(alpha = 0.62f))
                                            .border(0.6.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(999.dp))
                                            .clickable { onOpenImageComments(page, row.episodeTitle) }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ChatBubbleOutline,
                                            contentDescription = "查看图评",
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp),
                                        )
                                        Text(
                                            text = "$imgCommentCount",
                                            style = IgngTheme.type.badge,
                                            color = Color.White,
                                        )
                                    }
                                }
                            }
                        }

                        is ComicStripRow.EpisodeEndRow -> {
                            if (row.hasNextEpisode) {
                                ComicEpisodeEndMark(
                                    episodeTitle = row.episodeTitle,
                                    episodeCommentCount = row.episode.commentCounts.chapter,
                                    onOpenEpisodeComments = {
                                        onOpenEpisodeComments(row.episode.node.id, row.episodeTitle)
                                    },
                                )
                            } else {
                                ComicSeriesEndFooter(
                                    isCompleted = work?.metadata?.completion == "COMPLETED",
                                    episodeTitle = row.episodeTitle,
                                    episodeIndex = row.episodeIndex,
                                    totalEpisodes = totalEpisodes,
                                    episodeCommentCount = row.episode.commentCounts.chapter,
                                    accent = accent,
                                    onOpenEpisodeComments = {
                                        onOpenEpisodeComments(row.episode.node.id, row.episodeTitle)
                                    },
                                    onOpenWorkDetail = onOpenWorkDetail,
                                )
                            }
                        }
                    }
                }

                if (onOpenScrollWarning != null && !loadingNextEpisode) {
                    item(key = "next_reading_warning") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                            IgngButton(
                                text = "查看下一话的阅读提示",
                                style = IgngButtonStyle.Secondary,
                                compact = true,
                                onClick = onOpenScrollWarning,
                            )
                        }
                    }
                }
                if (loadingNextEpisode) {
                    item(key = "comic_next_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "正在加载下一话…",
                                style = IgngTheme.type.meta,
                                color = Color(0xFF9AA3B2),
                            )
                        }
                    }
                }
            }

            if (activeFooterPageCount > 0) {
                val stripProgressLabel = remember(
                    bookProgressIndex,
                    activeFooterEpId,
                    activeFooterEpIndex,
                    activeFooterPageIndex,
                    activeFooterPageCount,
                    activeFooterHasNext,
                    activeFooterAtEnd,
                ) {
                    val snapshot = bookProgressIndex.computeComicPage(
                        episodeNodeId = activeFooterEpId,
                        episodeIndex = activeFooterEpIndex,
                        pageIndex = if (activeFooterAtEnd) activeFooterPageCount - 1 else activeFooterPageIndex,
                        pageCount = activeFooterPageCount,
                        hasNextEpisode = activeFooterHasNext,
                    )
                    formatComicFooterProgress(
                        snapshot = snapshot,
                        pageIndex = activeFooterPageIndex,
                        pageCount = activeFooterPageCount,
                        rtl = false,
                    )
                }
                ComicBottomStatusPills(
                    progressLabel = stripProgressLabel,
                    statusClockState = statusClockState,
                    navBottom = navBottom,
                )
            }
        }
    }
}

@Composable
private fun ComicSinglePageStage(
    container: InkAppContainer,
    mediaPrefetch: ReaderMediaPrefetch,
    workId: Int,
    nodeDetail: InkNodeDetailDto,
    episodeIndex: Int,
    hasNextEpisode: Boolean,
    bookProgressIndex: BookProgressIndex,
    statusClockState: ReaderStatusClockState,
    initialStartFromEnd: Boolean,
    pendingRestore: PendingChapterRestore?,
    savedAnchor: InChapterMemoryAnchor?,
    chromeVisible: Boolean,
    jumpAnchor: ReaderJumpAnchor?,
    chapterBookmarks: List<InkBookmarkDto>,
    safeInsets: ReaderSafeInsets,
    rtl: Boolean,
    pageTurnEvents: Flow<Int>,
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onPrevEpisode: (startFromEnd: Boolean) -> Unit,
    onNextEpisode: () -> Unit,
    onConsumeRestore: (episodeNodeId: String, token: Long) -> Unit,
    onConsumeJumpAnchor: (nonce: Int) -> Unit = {},
    onSaveMemoryAnchor: (episodeNodeId: String, anchor: InChapterMemoryAnchor) -> Unit,
    onOpenImageComments: (InkComicPageDto, episodeTitle: String) -> Unit,
    onLongPressPage: (InkComicPageDto, String, InkNodeDetailDto) -> Unit,
    onVisibleProgress: (ComicVisibleProgressReport) -> Unit,
    onCurrentBookmarkState: (CurrentBookmarkSnapshot, List<InkBookmarkDto>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val pages = nodeDetail.pages
    val episodeTitle = remember(nodeDetail.node) { InkFormatters.displayNodeTitle(nodeDetail.node) }
    val pageUrls = remember(pages, workId, nodeDetail.mediaDelivery, nodeDetail.mediaUrls) {
        pages.map { page ->
            nodeDetail.resolvePageUrl(workId, page, container.endpoints)
                ?: ""
        }
    }
    val unitByNodeId = remember(nodeDetail.units) {
        nodeDetail.units.mapNotNull { u -> (u.nodeId ?: u.blockId)?.let { it to u.id } }.toMap()
    }
    val navBottom = safeInsets.bottom
    val bgColor = Color(0xFF0E1013)
    val totalSlides = pages.size.coerceAtLeast(1)

        val initialPageIndex = remember(nodeDetail.node.id, pages.size, initialStartFromEnd) {
        val lastIdx = (pages.size - 1).coerceAtLeast(0)
        when {
            pendingRestore != null && pendingRestore.episodeNodeId == nodeDetail.node.id -> {
                val byId = pendingRestore.comicPageId?.takeIf { it.isNotBlank() }?.let { pid ->
                    pages.indexOfFirst { it.id == pid }.takeIf { it >= 0 }
                }
                val byIdx = pendingRestore.pageIndex?.takeIf { it in pages.indices }
                val byRatio = if (pendingRestore.chapterProgress > 0.0 && pages.size > 1) {
                    (lastIdx * pendingRestore.chapterProgress.coerceIn(0.0, 1.0)).toInt().coerceIn(0, lastIdx)
                } else null
                byId ?: byIdx ?: byRatio ?: 0
            }
            savedAnchor?.comicPageId != null ->
                pages.indexOfFirst { it.id == savedAnchor.comicPageId }.takeIf { it >= 0 }
                    ?: savedAnchor.pageIndex.coerceIn(0, lastIdx)
            savedAnchor != null -> savedAnchor.pageIndex.coerceIn(0, lastIdx)
            initialStartFromEnd -> lastIdx
            else -> 0
        }
    }

    val latestChromeVisible by rememberUpdatedState(chromeVisible)
    val latestOnToggleChrome by rememberUpdatedState(onToggleChrome)
    val latestOnCloseChrome by rememberUpdatedState(onCloseChrome)
    val latestOnPrevEpisode by rememberUpdatedState(onPrevEpisode)
    val latestOnNextEpisode by rememberUpdatedState(onNextEpisode)
    val latestOnCurrentBookmarkState by rememberUpdatedState(onCurrentBookmarkState)

    fun resolveComicJumpIndex(anchor: ReaderJumpAnchor): Int {
        val byId = anchor.pageId?.takeIf { it.isNotBlank() }?.let { pid -> pages.indexOfFirst { it.id == pid } } ?: -1
        if (byId >= 0) return byId
        return anchor.pageIndex?.coerceIn(0, (pages.size - 1).coerceAtLeast(0)) ?: 0
    }

    key(nodeDetail.node.id) {
        val pagerState = rememberPagerState(
            initialPage = initialPageIndex.coerceIn(0, (totalSlides - 1).coerceAtLeast(0)),
            pageCount = { totalSlides },
        )
        // Single source of truth for page zoom: pager scrolling and the pinch/pan detector must use
        // the exact same "zoomed" predicate. Previously the pager was only disabled above 1.05x while
        // the pan detector claimed the gesture above 1.02x, leaving a dead band where single-finger
        // swipes moved nothing and no page turn happened.
        var pageZoom by remember { mutableFloatStateOf(1f) }
        var pagePan by remember { mutableStateOf(Offset.Zero) }
        var currentPageZoomed by remember { mutableStateOf(false) }
        var appliedJumpNonce by remember { mutableIntStateOf(0) }

        LaunchedEffect(jumpAnchor?.nonce, nodeDetail.node.id, pages.size) {
            val pending = jumpAnchor ?: return@LaunchedEffect
            if (pending.nodeId == nodeDetail.node.id && pending.nonce != appliedJumpNonce && pages.isNotEmpty()) {
                appliedJumpNonce = pending.nonce
                pagerState.scrollToPage(resolveComicJumpIndex(pending))
                onConsumeJumpAnchor(pending.nonce)
            }
        }

        // Apply pending restore (e.g. cloud sync / comic page redirect: L1 pageId -> L2 pageIndex -> L3 ratio)
        LaunchedEffect(pendingRestore?.token, nodeDetail.node.id, pages) {
            val req = pendingRestore ?: return@LaunchedEffect
            if (req.episodeNodeId != nodeDetail.node.id) return@LaunchedEffect
            val lastIdx = (pages.size - 1).coerceAtLeast(0)
            val targetIdx = req.comicPageId?.takeIf { it.isNotBlank() }?.let { pid ->
                pages.indexOfFirst { it.id == pid }.takeIf { it >= 0 }
            } ?: req.pageIndex?.takeIf { it in pages.indices }
                ?: if (req.chapterProgress > 0.0 && pages.size > 1) {
                    (lastIdx * req.chapterProgress.coerceIn(0.0, 1.0)).toInt().coerceIn(0, lastIdx)
                } else null
            if (targetIdx != null && targetIdx in pages.indices && targetIdx != pagerState.currentPage) {
                pagerState.scrollToPage(targetIdx)
            }
            onConsumeRestore(nodeDetail.node.id, req.token)
        }

        LaunchedEffect(pageTurnEvents, nodeDetail.node.id, totalSlides) {
            pageTurnEvents.collectLatest { dir ->
                val target = pagerState.settledPage + if (dir >= 0) 1 else -1
                when {
                    target < 0 -> latestOnPrevEpisode(true)
                    target >= totalSlides -> latestOnNextEpisode()
                    else -> pagerState.animateScrollToPage(target)
                }
            }
        }

        LaunchedEffect(pagerState, pageUrls) {
            snapshotFlow {
                val from = (pagerState.settledPage + 1).coerceAtMost(pageUrls.size)
                pagerState.layoutInfo.pageSize to pageUrls.subList(from, (from + 3).coerceAtMost(pageUrls.size))
            }.collectLatest { (width, urls) -> mediaPrefetch.warm(urls, width) }
        }

        LaunchedEffect(pagerState.currentPage, nodeDetail.node.id, pages) {
            currentPageZoomed = false
            pageZoom = 1f
            pagePan = Offset.Zero
            val idx = pagerState.currentPage
            if (idx in pages.indices) {
                val page = pages[idx]
                val unitRanges = listOfNotNull(unitByNodeId[page.id]?.let { Triple(it, 0.0, 1.0) })
                val chProg = ((idx + 1).toDouble() / pages.size.coerceAtLeast(1).toDouble()).coerceIn(0.0, 1.0)
                val bookSnap = bookProgressIndex.computeComicPage(
                    episodeNodeId = nodeDetail.node.id,
                    episodeIndex = episodeIndex,
                    pageIndex = idx,
                    pageCount = pages.size,
                    hasNextEpisode = hasNextEpisode,
                )
                onVisibleProgress(
                    ComicVisibleProgressReport(
                        episodeNodeId = nodeDetail.node.id,
                        episodeKind = nodeDetail.node.kind,
                        pageId = page.id,
                        pageIndex = idx,
                        offset = 0.0,
                        chapterProgress = chProg,
                        bookProgress = (bookSnap.percent / 100.0).coerceIn(0.0, 1.0),
                        visibleUnitRanges = unitRanges,
                    ),
                )
                onSaveMemoryAnchor(
                    nodeDetail.node.id,
                    InChapterMemoryAnchor(pageIndex = idx, comicPageId = page.id),
                )
            }
        }

        LaunchedEffect(pagerState.currentPage, nodeDetail.node.id, pages, chapterBookmarks) {
            val total = pages.size.coerceAtLeast(1)
            val safeIdx = pagerState.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
            val page = pages.getOrNull(safeIdx)
            val matched = chapterBookmarks.filter { bm ->
                bm.nodeId == nodeDetail.node.id && (
                    (page != null && bm.pageId == page.id) ||
                        (bm.pageId.isNullOrBlank() && bm.pageIndex == safeIdx)
                    )
            }
            latestOnCurrentBookmarkState(
                CurrentBookmarkSnapshot(
                    nodeId = nodeDetail.node.id,
                    pageId = page?.id,
                    pageIndex = if (pages.isNotEmpty()) safeIdx else null,
                    progressRatio = ((safeIdx + 1).toDouble() / total.toDouble()).coerceIn(0.0, 1.0),
                    excerpt = if (pages.isNotEmpty()) "第 ${safeIdx + 1} / $total 页" else episodeTitle,
                ),
                matched,
            )
        }

        // Direct edge-swipe across episodes when pulling past first or last page of the current episode
        val thresholdPx = with(density) { 56.dp.toPx() }
        val boundarySwipeConnection = remember(nodeDetail.node.id, rtl, pages.size, thresholdPx) {
            object : NestedScrollConnection {
                private var unconsumedForwardPx = 0f
                private var triggeredInGesture = false

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source != NestedScrollSource.UserInput || currentPageZoomed || triggeredInGesture) {
                        return Offset.Zero
                    }
                    // LTR: dragging left (available.x < 0) goes forward; RTL: dragging right (available.x > 0) goes forward
                    val forwardDelta = if (rtl) available.x else -available.x
                    val atLast = pagerState.currentPage >= (pages.size - 1).coerceAtLeast(0)
                    val atFirst = pagerState.currentPage <= 0

                    when {
                        atLast && forwardDelta > 0f -> {
                            unconsumedForwardPx = if (unconsumedForwardPx < 0f) forwardDelta else unconsumedForwardPx + forwardDelta
                            if (unconsumedForwardPx >= thresholdPx) {
                                triggeredInGesture = true
                                unconsumedForwardPx = 0f
                                latestOnNextEpisode()
                            }
                        }
                        atFirst && forwardDelta < 0f -> {
                            unconsumedForwardPx = if (unconsumedForwardPx > 0f) forwardDelta else unconsumedForwardPx + forwardDelta
                            if (unconsumedForwardPx <= -thresholdPx) {
                                triggeredInGesture = true
                                unconsumedForwardPx = 0f
                                latestOnPrevEpisode(true)
                            }
                        }
                        else -> {
                            unconsumedForwardPx = 0f
                            triggeredInGesture = false
                        }
                    }
                    return Offset.Zero
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    unconsumedForwardPx = 0f
                    triggeredInGesture = false
                    return Velocity.Zero
                }
            }
        }

        Box(
            modifier = modifier
                .fillMaxSize()
                .background(bgColor)
                .nestedScroll(boundarySwipeConnection),
        ) {
            HorizontalPager(
                state = pagerState,
                reverseLayout = rtl,
                userScrollEnabled = !currentPageZoomed,
                modifier = Modifier.fillMaxSize(),
            ) { slideIdx ->
                if (slideIdx in pages.indices) {
                    val page = pages[slideIdx]
                    val url = pageUrls[slideIdx]
                    val aspect = resolveComicPageAspectRatio(page, nodeDetail)
                    val imgCommentCount = nodeDetail.commentCounts.images[page.id] ?: 0

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(page.id, slideIdx, rtl, totalSlides) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (pageZoom > 1.2f) {
                                            pageZoom = 1f
                                            pagePan = Offset.Zero
                                            currentPageZoomed = false
                                        } else {
                                            pageZoom = 2.2f
                                            currentPageZoomed = true
                                        }
                                    },
                                    onLongPress = { onLongPressPage(page, url, nodeDetail) },
                                    onTap = { pos ->
                                        if (latestChromeVisible) {
                                            latestOnCloseChrome()
                                            return@detectTapGestures
                                        }
                                        val rx = pos.x / size.width.coerceAtLeast(1)
                                        val delta = when {
                                            rx in 0.30f..0.70f -> 0
                                            rx < 0.30f -> if (rtl) +1 else -1
                                            else -> if (rtl) -1 else +1
                                        }
                                        if (delta == 0) {
                                            latestOnToggleChrome()
                                        } else {
                                            val target = slideIdx + delta
                                            when {
                                                target < 0 -> latestOnPrevEpisode(true)
                                                target >= totalSlides -> latestOnNextEpisode()
                                                else -> scope.launch { pagerState.animateScrollToPage(target) }
                                            }
                                        }
                                    },
                                )
                            }
                            .pointerInput(page.id) {
                                detectComicPinchOrZoomedPan(
                                    currentZoom = { pageZoom },
                                    singleFingerPanHorizontalOnly = false,
                                    onTransform = { panChange, zoomChange ->
                                        val next = resolveComicPinchZoom(pageZoom * zoomChange)
                                        pageZoom = next
                                        currentPageZoomed = isComicZoomed(next)
                                        if (!isComicZoomed(next)) {
                                            pagePan = Offset.Zero
                                        } else {
                                            val maxX = (size.width * (next - 1f)) / 2f
                                            val maxY = (size.height * (next - 1f)) / 2f
                                            pagePan = Offset(
                                                x = (pagePan.x + panChange.x).coerceIn(-maxX, maxX),
                                                y = (pagePan.y + panChange.y).coerceIn(-maxY, maxY),
                                            )
                                        }
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        IgngThumbnailImage(
                            model = LocalReaderImages.current.model(url),
                            contentDescription = page.alt ?: "$episodeTitle 第 ${slideIdx + 1} 页",
                            shape = RoundedCornerShape(0.dp),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(aspect)
                                .graphicsLayer {
                                    scaleX = pageZoom
                                    scaleY = pageZoom
                                    translationX = pagePan.x
                                    translationY = pagePan.y
                                },
                        )
                        if (imgCommentCount > 0) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 14.dp, bottom = 44.dp + navBottom)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .clickable { onOpenImageComments(page, episodeTitle) }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ChatBubbleOutline,
                                    contentDescription = "查看图评",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text("$imgCommentCount", style = IgngTheme.type.badge, color = Color.White)
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(onClick = onToggleChrome),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "本话暂无画页",
                            style = IgngTheme.type.body,
                            color = Color(0xFF9AA3B2),
                        )
                    }
                }
            }

            // Bottom-left book & page progress pill + bottom-right clock & battery icon pill
            if (pages.isNotEmpty() && pagerState.currentPage in pages.indices) {
                val pageProgressLabel = remember(
                    bookProgressIndex,
                    nodeDetail.node.id,
                    episodeIndex,
                    pagerState.currentPage,
                    pages.size,
                    hasNextEpisode,
                    rtl,
                ) {
                    val snapshot = bookProgressIndex.computeComicPage(
                        episodeNodeId = nodeDetail.node.id,
                        episodeIndex = episodeIndex,
                        pageIndex = pagerState.currentPage,
                        pageCount = pages.size,
                        hasNextEpisode = hasNextEpisode,
                    )
                    formatComicFooterProgress(
                        snapshot = snapshot,
                        pageIndex = pagerState.currentPage,
                        pageCount = pages.size,
                        rtl = rtl,
                    )
                }
                ComicBottomStatusPills(
                    progressLabel = pageProgressLabel,
                    statusClockState = statusClockState,
                    navBottom = navBottom,
                )
            }
        }
    }
}

@Composable
private fun BoxScope.ComicBottomStatusPills(
    progressLabel: String,
    statusClockState: ReaderStatusClockState,
    navBottom: Dp,
) {
    val pillBg = Color.Black.copy(alpha = 0.55f)
    val pillText = Color.White.copy(alpha = 0.88f)
    Box(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(start = 12.dp, bottom = 10.dp + navBottom)
            .clip(RoundedCornerShape(999.dp))
            .background(pillBg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = progressLabel,
            style = IgngTheme.type.meta,
            color = pillText,
            maxLines = 1,
        )
    }
    Box(
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 12.dp, bottom = 10.dp + navBottom)
            .clip(RoundedCornerShape(999.dp))
            .background(pillBg)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        ReaderClockBatteryRow(
            statusClockState = statusClockState,
            textColor = pillText,
            mutedColor = pillText,
            bgColor = Color(0xFF14161A),
            isDark = true,
        )
    }
}

@Composable
private fun ComicEpisodeEndMark(
    episodeTitle: String,
    episodeCommentCount: Int,
    onOpenEpisodeComments: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(28.dp)
                    .height(0.75.dp)
                    .background(Color.White.copy(alpha = 0.22f)),
            )
            Text(
                text = "$episodeTitle · 本话完",
                style = IgngTheme.type.meta,
                color = Color(0xFF9AA3B2),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .width(28.dp)
                    .height(0.75.dp)
                    .background(Color.White.copy(alpha = 0.22f)),
            )
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onOpenEpisodeComments)
                .padding(horizontal = 10.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.ChatBubbleOutline,
                contentDescription = null,
                tint = Color(0xFFB4BDCB),
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = if (episodeCommentCount > 0) "本话讨论（$episodeCommentCount）" else "发表本话评论",
                style = IgngTheme.type.meta,
                color = Color(0xFFB4BDCB),
            )
        }
    }
}

@Composable
private fun ComicSeriesEndFooter(
    isCompleted: Boolean,
    episodeTitle: String,
    episodeIndex: Int,
    totalEpisodes: Int,
    episodeCommentCount: Int,
    accent: Color,
    onOpenEpisodeComments: () -> Unit,
    onOpenWorkDetail: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF1A1E25))
            .border(0.75.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(14.dp))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = if (isCompleted) "全作完结" else "已读到最新一话",
            style = IgngTheme.type.cardTitle,
            color = Color(0xFFEAECEF),
        )
        Text(
            text = "$episodeTitle · 第 ${episodeIndex + 1} / ${totalEpisodes.coerceAtLeast(1)} 话",
            style = IgngTheme.type.meta,
            color = Color(0xFF9AA3B2),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IgngButton(
                text = if (episodeCommentCount > 0) "本话讨论 ($episodeCommentCount)" else "本话讨论",
                icon = Icons.Outlined.ChatBubbleOutline,
                style = IgngButtonStyle.Secondary,
                compact = true,
                onClick = onOpenEpisodeComments,
                modifier = Modifier.weight(1f),
            )
            IgngButton(
                text = "作品详情",
                style = IgngButtonStyle.Primary,
                compact = true,
                onClick = onOpenWorkDetail,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun resolveComicPageAspectRatio(
    page: InkComicPageDto,
    nodeDetail: InkNodeDetailDto,
): Float {
    val w = page.width ?: nodeDetail.mediaMeta[page.mediaId]?.width ?: 0
    val h = page.height ?: nodeDetail.mediaMeta[page.mediaId]?.height ?: 0
    return if (w > 0 && h > 0) {
        (w.toFloat() / h.toFloat()).coerceIn(0.25f, 3.0f)
    } else {
        0.70f
    }
}

/**
 * Pinch-to-zoom & zoomed-pan gesture detector that leaves single-finger swipes/scrolls completely
 * unconsumed while at 1x scale so parent HorizontalPager and LazyColumn stay responsive.
 */
private suspend fun PointerInputScope.detectComicPinchOrZoomedPan(
    currentZoom: () -> Float,
    singleFingerPanHorizontalOnly: Boolean,
    onTransform: (panChange: Offset, zoomChange: Float) -> Unit,
) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var zoomAccum = 1f
        var panAccum = Offset.Zero
        var pastTouchSlop = false
        val touchSlop = viewConfiguration.touchSlop

        do {
            val event = awaitPointerEvent()
            if (event.changes.any { it.isConsumed }) break

            val pressedCount = event.changes.count { it.pressed }
            val zoomedIn = isComicZoomed(currentZoom())
            val canTransform = pressedCount >= 2 || zoomedIn
            if (!canTransform) continue

            val zoomChange = event.calculateZoom()
            val panChange = event.calculatePan()

            if (!pastTouchSlop) {
                zoomAccum *= zoomChange
                panAccum += panChange
                val centroidSize = event.calculateCentroidSize(useCurrent = false)
                val zoomMotion = abs(1f - zoomAccum) * centroidSize
                val panMotion = panAccum.getDistance()
                val panMatchesAxis = if (pressedCount == 1 && singleFingerPanHorizontalOnly) {
                    abs(panAccum.x) > touchSlop && abs(panAccum.x) > abs(panAccum.y) * 1.15f
                } else {
                    panMotion > touchSlop
                }
                if ((pressedCount >= 2 && zoomMotion > touchSlop) || (zoomedIn && panMatchesAxis)) {
                    pastTouchSlop = true
                }
            }

            if (pastTouchSlop) {
                if (zoomChange != 1f || panChange != Offset.Zero) {
                    onTransform(panChange, zoomChange)
                }
                event.changes.forEach { change ->
                    if (change.positionChanged()) {
                        change.consume()
                    }
                }
            }
        } while (event.changes.any { it.pressed })
    }
}
