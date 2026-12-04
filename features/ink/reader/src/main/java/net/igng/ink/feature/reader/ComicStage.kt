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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.request.ImageRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngThumbnailImage
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkComicPageDto
import net.igng.ink.core.model.InkComicReadMode
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkNodeDetailDto
import kotlin.math.abs

/**
 * Native Ink Comic (GALLERY) Reader Stage supporting:
 * - Strip scroll mode (`SCROLL`, default) with pre-sized aspect ratios, pinch/double-tap zoom, & Coil 4-page ahead prefetch
 * - Single-page LTR & RTL Japanese manga modes (`PAGE_LTR`, `PAGE_RTL`) via HorizontalPager
 * - Quiet floating image comment pills (only shown when count > 0) + long-press image quick menu
 */
@Composable
internal fun ComicStage(
    container: InkAppContainer,
    workId: Int,
    nodeDetail: InkNodeDetailDto,
    episodeIndex: Int,
    totalEpisodes: Int,
    chromeVisible: Boolean,
    safeInsets: ReaderSafeInsets,
    prefs: InkAppPreferences,
    pageTurnEvents: Flow<Int>,
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onPrevEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onOpenEpisodeComments: () -> Unit,
    onOpenImageComments: (InkComicPageDto) -> Unit,
    onLongPressPage: (InkComicPageDto, String) -> Unit,
    onVisibleProgress: (pageNodeId: String?, offset: Double, visibleUnitIds: List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pages = nodeDetail.pages
    val episodeTitle = remember(nodeDetail.node) { InkFormatters.displayNodeTitle(nodeDetail.node) }
    val pageUrls = remember(pages, workId, nodeDetail.mediaDelivery, nodeDetail.mediaUrls) {
        pages.map { page ->
            page.url?.let { container.endpoints.resolveMediaUrl(it, workId) }
                ?: nodeDetail.resolveMediaUrl(workId, page.mediaId, container.endpoints)
                ?: ""
        }
    }
    val unitByNodeId = remember(nodeDetail.units) {
        nodeDetail.units.mapNotNull { u -> (u.nodeId ?: u.blockId)?.let { it to u.id } }.toMap()
    }

    if (prefs.comicReadMode == InkComicReadMode.SCROLL) {
        ComicStripScrollStage(
            container = container,
            workId = workId,
            nodeDetail = nodeDetail,
            episodeTitle = episodeTitle,
            episodeIndex = episodeIndex,
            totalEpisodes = totalEpisodes,
            chromeVisible = chromeVisible,
            safeInsets = safeInsets,
            pages = pages,
            pageUrls = pageUrls,
            unitByNodeId = unitByNodeId,
            pageTurnEvents = pageTurnEvents,
            onToggleChrome = onToggleChrome,
            onCloseChrome = onCloseChrome,
            onPrevEpisode = onPrevEpisode,
            onNextEpisode = onNextEpisode,
            onOpenEpisodeComments = onOpenEpisodeComments,
            onOpenImageComments = onOpenImageComments,
            onLongPressPage = onLongPressPage,
            onVisibleProgress = onVisibleProgress,
            modifier = modifier,
        )
    } else {
        ComicSinglePageStage(
            container = container,
            workId = workId,
            nodeDetail = nodeDetail,
            episodeTitle = episodeTitle,
            episodeIndex = episodeIndex,
            totalEpisodes = totalEpisodes,
            chromeVisible = chromeVisible,
            safeInsets = safeInsets,
            pages = pages,
            pageUrls = pageUrls,
            rtl = prefs.comicReadMode == InkComicReadMode.PAGE_RTL,
            unitByNodeId = unitByNodeId,
            pageTurnEvents = pageTurnEvents,
            onToggleChrome = onToggleChrome,
            onCloseChrome = onCloseChrome,
            onPrevEpisode = onPrevEpisode,
            onNextEpisode = onNextEpisode,
            onOpenEpisodeComments = onOpenEpisodeComments,
            onOpenImageComments = onOpenImageComments,
            onLongPressPage = onLongPressPage,
            onVisibleProgress = onVisibleProgress,
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ComicStripScrollStage(
    container: InkAppContainer,
    workId: Int,
    nodeDetail: InkNodeDetailDto,
    episodeTitle: String,
    episodeIndex: Int,
    totalEpisodes: Int,
    chromeVisible: Boolean,
    safeInsets: ReaderSafeInsets,
    pages: List<InkComicPageDto>,
    pageUrls: List<String>,
    unitByNodeId: Map<String, String>,
    pageTurnEvents: Flow<Int>,
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onPrevEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onOpenEpisodeComments: () -> Unit,
    onOpenImageComments: (InkComicPageDto) -> Unit,
    onLongPressPage: (InkComicPageDto, String) -> Unit,
    onVisibleProgress: (pageNodeId: String?, offset: Double, visibleUnitIds: List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val navBottom = safeInsets.bottom
    val bgColor = Color(0xFF0E1013)
    val accent = IgngTheme.colors.accent

    var stripZoom by remember(nodeDetail.node.id) { mutableFloatStateOf(1f) }
    var stripPanX by remember(nodeDetail.node.id) { mutableFloatStateOf(0f) }

    LaunchedEffect(nodeDetail.node.id) {
        listState.scrollToItem(0)
    }

    LaunchedEffect(pageTurnEvents, nodeDetail.node.id) {
        pageTurnEvents.collect { dir ->
            val next = (listState.firstVisibleItemIndex + if (dir > 0) 1 else -1).coerceIn(0, pages.size)
            listState.animateScrollToItem(next)
        }
    }

    // Track visible comic pages & prefetch next 4 pages into Coil cache
    LaunchedEffect(listState, nodeDetail.node.id, pageUrls) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.index } }
            .collect { indices ->
                val valid = indices.filter { it in pages.indices }
                if (valid.isNotEmpty()) {
                    val lastIdx = valid.last()
                    val unitIds = valid.mapNotNull { unitByNodeId[pages[it].id] }
                    val progress = (lastIdx + 1).toDouble() / pages.size.coerceAtLeast(1).toDouble()
                    onVisibleProgress(pages[valid.first()].id, progress.coerceIn(0.0, 1.0), unitIds)

                    // Prefetch next 4 comic panels
                    for (ahead in (lastIdx + 1)..(lastIdx + 4).coerceAtMost(pageUrls.lastIndex)) {
                        val req = ImageRequest.Builder(context)
                            .data(pageUrls[ahead])
                            .build()
                        container.imageLoader.enqueue(req)
                    }
                    // When nearing episode end, warm up the first 4 panels of the next episode
                    val nextNodeId = nodeDetail.next
                    if (!nextNodeId.isNullOrBlank() && lastIdx >= (pages.lastIndex - 3).coerceAtLeast(0)) {
                        container.prefetchComicEpisodeImages(workId, nextNodeId)
                    }
                }
            }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .pointerInput(nodeDetail.node.id) {
                detectComicPinchOrZoomedPan(
                    currentZoom = { stripZoom },
                    singleFingerPanHorizontalOnly = true,
                    onTransform = { pan, zoom ->
                        val nextZoom = (stripZoom * zoom).coerceIn(1f, 2.8f)
                        stripZoom = nextZoom
                        stripPanX = if (nextZoom <= 1.02f) 0f else {
                            val limit = (size.width * (nextZoom - 1f)) / 2f
                            (stripPanX + pan.x).coerceIn(-limit, limit)
                        }
                    },
                )
            },
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = stripZoom
                    scaleY = stripZoom
                    translationX = stripPanX
                },
            contentPadding = PaddingValues(bottom = 36.dp + navBottom),
        ) {
            itemsIndexed(
                items = pages,
                key = { idx, page -> "${nodeDetail.node.id}_${page.id.ifBlank { idx.toString() }}" },
            ) { idx, page ->
                val url = pageUrls[idx]
                val aspect = resolveComicPageAspectRatio(page, nodeDetail)
                val imgCommentCount = nodeDetail.commentCounts.images[page.id] ?: 0

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { if (chromeVisible) onCloseChrome() else onToggleChrome() },
                            onDoubleClick = {
                                stripZoom = if (stripZoom > 1.2f) 1f else 2f
                                if (stripZoom == 1f) stripPanX = 0f
                            },
                            onLongClick = { onLongPressPage(page, url) },
                        ),
                ) {
                    IgngThumbnailImage(
                        model = url,
                        contentDescription = page.alt ?: page.caption ?: "$episodeTitle 第 ${idx + 1} 页",
                        shape = RoundedCornerShape(0.dp),
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(aspect),
                    )

                    if (imgCommentCount > 0) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.Black.copy(alpha = 0.62f))
                                .border(0.6.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(999.dp))
                                .clickable { onOpenImageComments(page) }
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

            item(key = "comic_footer_${nodeDetail.node.id}") {
                ComicEpisodeFooter(
                    episodeTitle = episodeTitle,
                    episodeIndex = episodeIndex,
                    totalEpisodes = totalEpisodes,
                    episodeCommentCount = nodeDetail.commentCounts.chapter,
                    hasPrev = nodeDetail.previous != null,
                    hasNext = nodeDetail.next != null,
                    accent = accent,
                    onOpenEpisodeComments = onOpenEpisodeComments,
                    onPrevEpisode = onPrevEpisode,
                    onNextEpisode = onNextEpisode,
                )
            }
        }
    }
}

@Composable
private fun ComicSinglePageStage(
    container: InkAppContainer,
    workId: Int,
    nodeDetail: InkNodeDetailDto,
    episodeTitle: String,
    episodeIndex: Int,
    totalEpisodes: Int,
    chromeVisible: Boolean,
    safeInsets: ReaderSafeInsets,
    pages: List<InkComicPageDto>,
    pageUrls: List<String>,
    rtl: Boolean,
    unitByNodeId: Map<String, String>,
    pageTurnEvents: Flow<Int>,
    onToggleChrome: () -> Unit,
    onCloseChrome: () -> Unit,
    onPrevEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onOpenEpisodeComments: () -> Unit,
    onOpenImageComments: (InkComicPageDto) -> Unit,
    onLongPressPage: (InkComicPageDto, String) -> Unit,
    onVisibleProgress: (pageNodeId: String?, offset: Double, visibleUnitIds: List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val totalSlides = pages.size + 1 // +1 for episode end card
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { totalSlides.coerceAtLeast(1) })
    val navBottom = safeInsets.bottom
    val bgColor = Color(0xFF0E1013)
    val accent = IgngTheme.colors.accent
    val latestChromeVisible by rememberUpdatedState(chromeVisible)
    val latestOnToggleChrome by rememberUpdatedState(onToggleChrome)
    val latestOnCloseChrome by rememberUpdatedState(onCloseChrome)

    LaunchedEffect(nodeDetail.node.id) {
        pagerState.scrollToPage(0)
    }

    LaunchedEffect(pageTurnEvents, nodeDetail.node.id, totalSlides) {
        pageTurnEvents.collect { dir ->
            val target = pagerState.currentPage + if (dir >= 0) 1 else -1
            when {
                target < 0 -> onPrevEpisode()
                target >= totalSlides -> onNextEpisode()
                else -> pagerState.animateScrollToPage(target)
            }
        }
    }

    LaunchedEffect(pagerState.currentPage, nodeDetail.node.id) {
        val idx = pagerState.currentPage
        if (idx in pages.indices) {
            val page = pages[idx]
            val unitIds = listOfNotNull(unitByNodeId[page.id])
            val progress = (idx + 1).toDouble() / pages.size.coerceAtLeast(1).toDouble()
            onVisibleProgress(page.id, progress.coerceIn(0.0, 1.0), unitIds)
            for (ahead in (idx + 1)..(idx + 3).coerceAtMost(pageUrls.lastIndex)) {
                container.imageLoader.enqueue(ImageRequest.Builder(context).data(pageUrls[ahead]).build())
            }
            val nextNodeId = nodeDetail.next
            if (!nextNodeId.isNullOrBlank() && idx >= (pages.lastIndex - 2).coerceAtLeast(0)) {
                container.prefetchComicEpisodeImages(workId, nextNodeId)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor),
    ) {
        HorizontalPager(
            state = pagerState,
            reverseLayout = rtl,
            modifier = Modifier.fillMaxSize(),
        ) { slideIdx ->
            if (slideIdx in pages.indices) {
                val page = pages[slideIdx]
                val url = pageUrls[slideIdx]
                val aspect = resolveComicPageAspectRatio(page, nodeDetail)
                val imgCommentCount = nodeDetail.commentCounts.images[page.id] ?: 0
                var zoom by remember(page.id) { mutableFloatStateOf(1f) }
                var pan by remember(page.id) { mutableStateOf(Offset.Zero) }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(page.id, slideIdx, rtl) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (zoom > 1.2f) {
                                        zoom = 1f
                                        pan = Offset.Zero
                                    } else {
                                        zoom = 2.2f
                                    }
                                },
                                onLongPress = { onLongPressPage(page, url) },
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
                                            target < 0 -> onPrevEpisode()
                                            target >= totalSlides -> onNextEpisode()
                                            else -> scope.launch { pagerState.animateScrollToPage(target) }
                                        }
                                    }
                                },
                            )
                        }
                        .pointerInput(page.id) {
                            detectComicPinchOrZoomedPan(
                                currentZoom = { zoom },
                                singleFingerPanHorizontalOnly = false,
                                onTransform = { panChange, zoomChange ->
                                    val next = (zoom * zoomChange).coerceIn(1f, 3.2f)
                                    zoom = next
                                    if (next <= 1.02f) {
                                        pan = Offset.Zero
                                    } else {
                                        val maxX = (size.width * (next - 1f)) / 2f
                                        val maxY = (size.height * (next - 1f)) / 2f
                                        pan = Offset(
                                            x = (pan.x + panChange.x).coerceIn(-maxX, maxX),
                                            y = (pan.y + panChange.y).coerceIn(-maxY, maxY),
                                        )
                                    }
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    IgngThumbnailImage(
                        model = url,
                        contentDescription = page.alt ?: "$episodeTitle 第 ${slideIdx + 1} 页",
                        shape = RoundedCornerShape(0.dp),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(aspect)
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = pan.x
                                translationY = pan.y
                            },
                    )
                    if (imgCommentCount > 0) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 14.dp, bottom = 44.dp + navBottom)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.Black.copy(alpha = 0.65f))
                                .clickable { onOpenImageComments(page) }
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
                        .clickable(onClick = onToggleChrome)
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ComicEpisodeFooter(
                        episodeTitle = episodeTitle,
                        episodeIndex = episodeIndex,
                        totalEpisodes = totalEpisodes,
                        episodeCommentCount = nodeDetail.commentCounts.chapter,
                        hasPrev = nodeDetail.previous != null,
                        hasNext = nodeDetail.next != null,
                        accent = accent,
                        onOpenEpisodeComments = onOpenEpisodeComments,
                        onPrevEpisode = onPrevEpisode,
                        onNextEpisode = onNextEpisode,
                    )
                }
            }
        }

        // Minimal bottom-left page indicator
        if (pages.isNotEmpty() && pagerState.currentPage in pages.indices) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 10.dp + navBottom)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "${pagerState.currentPage + 1} / ${pages.size}" + if (rtl) " · 日漫" else "",
                    style = IgngTheme.type.mono,
                    color = Color.White.copy(alpha = 0.88f),
                )
            }
        }
    }
}

@Composable
private fun ComicEpisodeFooter(
    episodeTitle: String,
    episodeIndex: Int,
    totalEpisodes: Int,
    episodeCommentCount: Int,
    hasPrev: Boolean,
    hasNext: Boolean,
    accent: Color,
    onOpenEpisodeComments: () -> Unit,
    onPrevEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF1A1E25))
            .border(0.75.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "$episodeTitle · 第 ${episodeIndex + 1} / ${totalEpisodes.coerceAtLeast(1)} 话",
            style = IgngTheme.type.cardTitle,
            color = Color(0xFFEAECEF),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF232833))
                .clickable(onClick = onOpenEpisodeComments)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (episodeCommentCount > 0) "本话评论（$episodeCommentCount 条）" else "发表本话评论",
                    style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = Color(0xFFEAECEF),
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = Color(0xFF9AA3B2),
                modifier = Modifier.size(18.dp),
            )
        }
        IgngHairlineDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IgngButton(
                text = "上一话",
                icon = Icons.Rounded.ChevronLeft,
                style = IgngButtonStyle.Secondary,
                enabled = hasPrev,
                compact = true,
                onClick = onPrevEpisode,
                modifier = Modifier.weight(1f),
            )
            IgngButton(
                text = if (hasNext) "下一话" else "已到最新话",
                icon = Icons.Rounded.ChevronRight,
                style = if (hasNext) IgngButtonStyle.Primary else IgngButtonStyle.Secondary,
                enabled = hasNext,
                compact = true,
                onClick = onNextEpisode,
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
            val zoomedIn = currentZoom() > 1.02f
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
