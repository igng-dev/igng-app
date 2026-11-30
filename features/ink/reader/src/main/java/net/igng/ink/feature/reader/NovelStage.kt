package net.igng.ink.feature.reader

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngContentImage
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngTheme
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNovelFlipMode
import net.igng.ink.core.model.InkReaderFontId
import net.igng.ink.core.model.InkReaderThemeId
import net.igng.ink.core.model.InkSiteEndpoints
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private data class NovelPageSlice(
    val showChapterHeader: Boolean,
    val showChapterFooter: Boolean,
    val items: List<NovelPageItem>,
)

private sealed interface NovelPageItem {
    data class TextChunk(
        val block: InkBodyBlockDto,
        val text: AnnotatedString,
        val isLastSliceOfBlock: Boolean,
    ) : NovelPageItem

    data class ImageBlock(val block: InkBodyBlockDto) : NovelPageItem
    data object DividerBlock : NovelPageItem
}

/**
 * Native Ink Novel Stage supporting:
 * - Ink Body Format v2 (heading h2/h3, quote, paragraph, inline marks + 5-color theme whitelist, divider, image)
 * - Continuous Scroll Mode (`SCROLL`)
 * - Paginated Flip Modes (`COVER`, `SIMULATION`, `SLIDE`, `INSTANT`) with 9-zone tap & horizontal drag
 * - Quiet paragraph comments (only shown on paragraphs with comments > 0; long-press any paragraph to comment/copy/report)
 */
@Composable
fun NovelStage(
    workId: Int,
    nodeDetail: InkNodeDetailDto,
    chapterIndex: Int,
    totalChapters: Int,
    initialStartFromEnd: Boolean,
    prefs: InkAppPreferences,
    readerTheme: InkReaderThemeId,
    endpoints: InkSiteEndpoints,
    pageTurnEvents: Flow<Int>,
    onToggleChrome: () -> Unit,
    onPrevChapter: (startFromEnd: Boolean) -> Unit,
    onNextChapter: () -> Unit,
    onOpenChapterComments: () -> Unit,
    onOpenBlockComments: (InkBodyBlockDto) -> Unit,
    onLongPressBlock: (InkBodyBlockDto) -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onVisibleProgress: (blockId: String?, offset: Double, visibleUnitIds: List<String>) -> Unit,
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
            nodeDetail = nodeDetail,
            chapterTitle = chapterTitle,
            chapterIndex = chapterIndex,
            totalChapters = totalChapters,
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
            onToggleChrome = onToggleChrome,
            onPrevChapter = { onPrevChapter(false) },
            onNextChapter = onNextChapter,
            onOpenChapterComments = onOpenChapterComments,
            onOpenBlockComments = onOpenBlockComments,
            onLongPressBlock = onLongPressBlock,
            onOpenImageLightbox = onOpenImageLightbox,
            onVisibleProgress = onVisibleProgress,
            modifier = modifier,
        )
    } else {
        NovelPagedStage(
            workId = workId,
            nodeDetail = nodeDetail,
            chapterTitle = chapterTitle,
            chapterIndex = chapterIndex,
            totalChapters = totalChapters,
            initialStartFromEnd = initialStartFromEnd,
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
            onToggleChrome = onToggleChrome,
            onPrevChapter = onPrevChapter,
            onNextChapter = onNextChapter,
            onOpenChapterComments = onOpenChapterComments,
            onOpenBlockComments = onOpenBlockComments,
            onLongPressBlock = onLongPressBlock,
            onOpenImageLightbox = onOpenImageLightbox,
            onVisibleProgress = onVisibleProgress,
            modifier = modifier,
        )
    }
}

@Composable
private fun NovelScrollStage(
    workId: Int,
    nodeDetail: InkNodeDetailDto,
    chapterTitle: String,
    chapterIndex: Int,
    totalChapters: Int,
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
    onToggleChrome: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onOpenChapterComments: () -> Unit,
    onOpenBlockComments: (InkBodyBlockDto) -> Unit,
    onLongPressBlock: (InkBodyBlockDto) -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onVisibleProgress: (blockId: String?, offset: Double, visibleUnitIds: List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val blocks = nodeDetail.node.blocks
    val listState = rememberLazyListState()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // Reset scroll when switching chapters
    LaunchedEffect(nodeDetail.node.id) {
        listState.scrollToItem(0)
    }

    // Volume key scroll support
    LaunchedEffect(pageTurnEvents, nodeDetail.node.id) {
        pageTurnEvents.collect { dir ->
            val targetIdx = (listState.firstVisibleItemIndex + if (dir > 0) 3 else -3)
                .coerceIn(0, (blocks.size + 1).coerceAtLeast(0))
            listState.animateScrollToItem(targetIdx)
        }
    }

    // Report visible blocks for reading coverage heartbeat
    LaunchedEffect(listState, nodeDetail.node.id) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.index } }
            .collect { indices ->
                val blockIndices = indices.mapNotNull { idx -> (idx - 1).takeIf { it in blocks.indices } }
                val firstBlock = blockIndices.firstOrNull()?.let { blocks[it] }
                val unitIds = blockIndices.mapNotNull { unitByBlockId[blocks[it].id] }
                val progress = if (blocks.isEmpty()) 1.0 else {
                    ((blockIndices.lastOrNull() ?: 0) + 1).toDouble() / blocks.size.toDouble()
                }
                onVisibleProgress(firstBlock?.id, progress.coerceIn(0.0, 1.0), unitIds)
            }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { onToggleChrome() })
                },
            contentPadding = PaddingValues(
                start = prefs.horizontalMarginDp.dp,
                end = prefs.horizontalMarginDp.dp,
                top = 18.dp,
                bottom = 48.dp + navBottom,
            ),
            verticalArrangement = Arrangement.spacedBy(prefs.paragraphGapDp.dp),
        ) {
            item(key = "chapter_header_${nodeDetail.node.id}") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = 18.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = chapterTitle,
                        style = TextStyle(
                            fontFamily = resolveReaderFontFamily(prefs.fontId),
                            fontSize = (prefs.fontSizeSp + 5f).sp,
                            lineHeight = (prefs.fontSizeSp * 1.45f + 6f).sp,
                            fontWeight = FontWeight.Bold,
                            color = inkColor,
                        ),
                    )
                    Text(
                        text = "第 ${chapterIndex + 1} / ${totalChapters.coerceAtLeast(1)} 章",
                        style = IgngTheme.type.meta,
                        color = mutedColor,
                    )
                }
            }

            itemsIndexed(
                items = blocks,
                key = { idx, block -> "${nodeDetail.node.id}_${block.id.ifBlank { idx.toString() }}" },
            ) { _, block ->
                val count = nodeDetail.commentCounts.blocks[block.id] ?: 0
                NovelBodyBlockView(
                    workId = workId,
                    block = block,
                    nodeDetail = nodeDetail,
                    prefs = prefs,
                    readerTheme = readerTheme,
                    inkColor = inkColor,
                    mutedColor = mutedColor,
                    accentColor = accentColor,
                    surfaceColor = surfaceColor,
                    endpoints = endpoints,
                    commentCount = if (prefs.showParagraphComments) count else 0,
                    onTapBody = onToggleChrome,
                    onOpenBlockComments = { onOpenBlockComments(block) },
                    onLongPressBlock = { onLongPressBlock(block) },
                    onOpenImageLightbox = onOpenImageLightbox,
                )
            }

            item(key = "chapter_footer_${nodeDetail.node.id}") {
                ChapterEndFooter(
                    chapterCommentCount = nodeDetail.commentCounts.chapter,
                    hasPrev = nodeDetail.previous != null,
                    hasNext = nodeDetail.next != null,
                    inkColor = inkColor,
                    mutedColor = mutedColor,
                    surfaceColor = surfaceColor,
                    accentColor = accentColor,
                    onOpenChapterComments = onOpenChapterComments,
                    onPrevChapter = onPrevChapter,
                    onNextChapter = onNextChapter,
                )
            }
        }
    }
}

@Composable
private fun NovelPagedStage(
    workId: Int,
    nodeDetail: InkNodeDetailDto,
    chapterTitle: String,
    chapterIndex: Int,
    totalChapters: Int,
    initialStartFromEnd: Boolean,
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
    onToggleChrome: () -> Unit,
    onPrevChapter: (startFromEnd: Boolean) -> Unit,
    onNextChapter: () -> Unit,
    onOpenChapterComments: () -> Unit,
    onOpenBlockComments: (InkBodyBlockDto) -> Unit,
    onLongPressBlock: (InkBodyBlockDto) -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onVisibleProgress: (blockId: String?, offset: Double, visibleUnitIds: List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val clockText = rememberClockText()
    val batteryLevel = rememberBatteryPercent()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor),
    ) {
        val pageWidthPx = with(density) { (maxWidth - (prefs.horizontalMarginDp * 2).dp).toPx().toInt().coerceAtLeast(120) }
        val statusBarReserve = 36.dp
        val footerReserve = 30.dp + navBottom
        val availableHeightPx = with(density) {
            (maxHeight - statusBarReserve - footerReserve - 42.dp).toPx().toInt().coerceAtLeast(240)
        }
        val paraGapPx = with(density) { prefs.paragraphGapDp.dp.toPx().toInt() }
        val headerHeightPx = with(density) { (prefs.fontSizeSp * 3.8f).dp.toPx().toInt() }
        val imageHeightPx = with(density) { 210.dp.toPx().toInt() }
        val dividerHeightPx = with(density) { 26.dp.toPx().toInt() }
        val footerCardHeightPx = with(density) { 150.dp.toPx().toInt() }

        val pages = remember(
            nodeDetail.node.id,
            nodeDetail.node.blocks,
            pageWidthPx,
            availableHeightPx,
            prefs.fontSizeSp,
            prefs.fontId,
            prefs.lineHeightMultiplier,
            prefs.paragraphGapDp,
            prefs.firstLineIndent,
            prefs.uniformTextColor,
            readerTheme,
        ) {
            paginateBlocks(
                blocks = nodeDetail.node.blocks,
                prefs = prefs,
                readerTheme = readerTheme,
                inkColor = inkColor,
                mutedColor = mutedColor,
                accentColor = accentColor,
                textMeasurer = textMeasurer,
                maxWidthPx = pageWidthPx,
                maxHeightPx = availableHeightPx,
                paraGapPx = paraGapPx,
                headerHeightPx = headerHeightPx,
                imageHeightPx = imageHeightPx,
                dividerHeightPx = dividerHeightPx,
                footerCardHeightPx = footerCardHeightPx,
            )
        }

        var currentPage by remember(nodeDetail.node.id, pages.size, initialStartFromEnd) {
            mutableIntStateOf(if (initialStartFromEnd) (pages.size - 1).coerceAtLeast(0) else 0)
        }
        val safePage = currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))

        // Drag / flip transition state
        val dragOffset = remember { Animatable(0f) }
        val fullWidthPx = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
        var flipTargetPage by remember { mutableIntStateOf(-1) }
        var isFlipAnimating by remember { mutableStateOf(false) }

        fun animateTurn(delta: Int) {
            if (isFlipAnimating) return
            val target = safePage + delta
            if (target < 0) {
                onPrevChapter(true)
                return
            }
            if (target >= pages.size) {
                onNextChapter()
                return
            }
            if (prefs.novelFlipMode == InkNovelFlipMode.INSTANT) {
                currentPage = target
                return
            }
            scope.launch {
                isFlipAnimating = true
                flipTargetPage = target
                dragOffset.snapTo(0f)
                val targetX = if (delta > 0) -fullWidthPx else fullWidthPx
                dragOffset.animateTo(targetX, animationSpec = tween(durationMillis = 220))
                currentPage = target
                flipTargetPage = -1
                dragOffset.snapTo(0f)
                isFlipAnimating = false
            }
        }

        LaunchedEffect(pageTurnEvents, nodeDetail.node.id, pages.size) {
            pageTurnEvents.collect { dir ->
                animateTurn(if (dir >= 0) 1 else -1)
            }
        }

        // Report visible units on current page for reading coverage
        LaunchedEffect(nodeDetail.node.id, safePage, pages.size) {
            val slice = pages.getOrNull(safePage) ?: return@LaunchedEffect
            val pageBlocks = slice.items.mapNotNull { item ->
                when (item) {
                    is NovelPageItem.TextChunk -> item.block
                    is NovelPageItem.ImageBlock -> item.block
                    NovelPageItem.DividerBlock -> null
                }
            }
            val unitIds = pageBlocks.mapNotNull { unitByBlockId[it.id] }.distinct()
            val progress = (safePage + 1).toDouble() / pages.size.coerceAtLeast(1).toDouble()
            onVisibleProgress(pageBlocks.firstOrNull()?.id, progress.coerceIn(0.0, 1.0), unitIds)
        }

        val currentOffset = dragOffset.value
        val activeSecondaryPage = when {
            flipTargetPage in pages.indices -> flipTargetPage
            currentOffset < -2f && safePage + 1 < pages.size -> safePage + 1
            currentOffset > 2f && safePage - 1 >= 0 -> safePage - 1
            else -> -1
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(safePage, pages.size, prefs.novelFlipMode, prefs.leftHandTapMode) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val ox = dragOffset.value
                            val threshold = fullWidthPx * 0.18f
                            scope.launch {
                                when {
                                    ox < -threshold -> {
                                        if (safePage + 1 < pages.size) {
                                            isFlipAnimating = true
                                            flipTargetPage = safePage + 1
                                            dragOffset.animateTo(-fullWidthPx, tween(180))
                                            currentPage = safePage + 1
                                            flipTargetPage = -1
                                            dragOffset.snapTo(0f)
                                            isFlipAnimating = false
                                        } else {
                                            dragOffset.animateTo(0f, tween(150))
                                            onNextChapter()
                                        }
                                    }
                                    ox > threshold -> {
                                        if (safePage - 1 >= 0) {
                                            isFlipAnimating = true
                                            flipTargetPage = safePage - 1
                                            dragOffset.animateTo(fullWidthPx, tween(180))
                                            currentPage = safePage - 1
                                            flipTargetPage = -1
                                            dragOffset.snapTo(0f)
                                            isFlipAnimating = false
                                        } else {
                                            dragOffset.animateTo(0f, tween(150))
                                            onPrevChapter(true)
                                        }
                                    }
                                    else -> dragOffset.animateTo(0f, tween(150))
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch { dragOffset.animateTo(0f, tween(150)) }
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            if (!isFlipAnimating) {
                                scope.launch {
                                    val next = (dragOffset.value + dragAmount).coerceIn(-fullWidthPx, fullWidthPx)
                                    dragOffset.snapTo(next)
                                }
                            }
                        },
                    )
                }
                .pointerInput(safePage, pages.size, prefs.leftHandTapMode) {
                    detectTapGestures(
                        onTap = { pos ->
                            val rx = pos.x / size.width.coerceAtLeast(1)
                            val ry = pos.y / size.height.coerceAtLeast(1)
                            val inCenter = rx in 0.30f..0.70f && ry in 0.22f..0.78f
                            when {
                                inCenter -> onToggleChrome()
                                prefs.leftHandTapMode && rx < 0.35f && ry > 0.55f -> animateTurn(+1)
                                rx < 0.33f -> animateTurn(-1)
                                else -> animateTurn(+1)
                            }
                        },
                    )
                },
        ) {
            // Render underlying page during COVER / SIMULATION / SLIDE transition
            if (activeSecondaryPage in pages.indices) {
                val underModifier = when (prefs.novelFlipMode) {
                    InkNovelFlipMode.SLIDE -> Modifier.graphicsLayer {
                        translationX = if (currentOffset < 0f) fullWidthPx + currentOffset else -fullWidthPx + currentOffset
                    }
                    InkNovelFlipMode.COVER, InkNovelFlipMode.SIMULATION -> {
                        if (currentOffset < 0f) {
                            Modifier // Revealed beneath sliding top sheet
                        } else {
                            // Pulling previous page in from left
                            Modifier.graphicsLayer {
                                translationX = -fullWidthPx + currentOffset
                            }
                        }
                    }
                    else -> Modifier
                }
                if (currentOffset < 0f || prefs.novelFlipMode == InkNovelFlipMode.SLIDE) {
                    NovelPageCanvas(
                        slice = pages[activeSecondaryPage],
                        pageIndex = activeSecondaryPage,
                        pageCount = pages.size,
                        workId = workId,
                        nodeDetail = nodeDetail,
                        chapterTitle = chapterTitle,
                        chapterIndex = chapterIndex,
                        totalChapters = totalChapters,
                        clockText = clockText,
                        batteryLevel = batteryLevel,
                        prefs = prefs,
                        readerTheme = readerTheme,
                        bgColor = bgColor,
                        surfaceColor = surfaceColor,
                        inkColor = inkColor,
                        mutedColor = mutedColor,
                        accentColor = accentColor,
                        endpoints = endpoints,
                        onOpenChapterComments = onOpenChapterComments,
                        onOpenBlockComments = onOpenBlockComments,
                        onLongPressBlock = onLongPressBlock,
                        onOpenImageLightbox = onOpenImageLightbox,
                        onPrevChapter = { onPrevChapter(false) },
                        onNextChapter = onNextChapter,
                        modifier = underModifier,
                    )
                }
            }

            // Current active page
            val topModifier = when (prefs.novelFlipMode) {
                InkNovelFlipMode.SLIDE -> Modifier.graphicsLayer { translationX = currentOffset }
                InkNovelFlipMode.COVER -> {
                    if (currentOffset < 0f) {
                        Modifier
                            .graphicsLayer { translationX = currentOffset }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        listOf(Color.Black.copy(alpha = 0.16f), Color.Transparent),
                                        startX = size.width - 28f,
                                        endX = size.width,
                                    ),
                                )
                            }
                    } else {
                        Modifier
                    }
                }
                InkNovelFlipMode.SIMULATION -> {
                    if (currentOffset < 0f) {
                        val frac = (abs(currentOffset) / fullWidthPx).coerceIn(0f, 1f)
                        Modifier
                            .graphicsLayer {
                                translationX = currentOffset
                                rotationY = -frac * 14f
                                cameraDistance = 16f * density.density
                            }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        listOf(
                                            Color.Transparent,
                                            Color.Black.copy(alpha = 0.22f * frac),
                                        ),
                                        startX = size.width - 64f,
                                        endX = size.width,
                                    ),
                                )
                            }
                    } else {
                        Modifier
                    }
                }
                else -> Modifier
            }

            NovelPageCanvas(
                slice = pages[safePage],
                pageIndex = safePage,
                pageCount = pages.size,
                workId = workId,
                nodeDetail = nodeDetail,
                chapterTitle = chapterTitle,
                chapterIndex = chapterIndex,
                totalChapters = totalChapters,
                clockText = clockText,
                batteryLevel = batteryLevel,
                prefs = prefs,
                readerTheme = readerTheme,
                bgColor = bgColor,
                surfaceColor = surfaceColor,
                inkColor = inkColor,
                mutedColor = mutedColor,
                accentColor = accentColor,
                endpoints = endpoints,
                onOpenChapterComments = onOpenChapterComments,
                onOpenBlockComments = onOpenBlockComments,
                onLongPressBlock = onLongPressBlock,
                onOpenImageLightbox = onOpenImageLightbox,
                onPrevChapter = { onPrevChapter(false) },
                onNextChapter = onNextChapter,
                modifier = topModifier,
            )

            // When dragging right (pulling previous page in over current page in COVER / SIMULATION)
            if (activeSecondaryPage in pages.indices && currentOffset > 2f &&
                (prefs.novelFlipMode == InkNovelFlipMode.COVER || prefs.novelFlipMode == InkNovelFlipMode.SIMULATION)
            ) {
                NovelPageCanvas(
                    slice = pages[activeSecondaryPage],
                    pageIndex = activeSecondaryPage,
                    pageCount = pages.size,
                    workId = workId,
                    nodeDetail = nodeDetail,
                    chapterTitle = chapterTitle,
                    chapterIndex = chapterIndex,
                    totalChapters = totalChapters,
                    clockText = clockText,
                    batteryLevel = batteryLevel,
                    prefs = prefs,
                    readerTheme = readerTheme,
                    bgColor = bgColor,
                    surfaceColor = surfaceColor,
                    inkColor = inkColor,
                    mutedColor = mutedColor,
                    accentColor = accentColor,
                    endpoints = endpoints,
                    onOpenChapterComments = onOpenChapterComments,
                    onOpenBlockComments = onOpenBlockComments,
                    onLongPressBlock = onLongPressBlock,
                    onOpenImageLightbox = onOpenImageLightbox,
                    onPrevChapter = { onPrevChapter(false) },
                    onNextChapter = onNextChapter,
                    modifier = Modifier.graphicsLayer { translationX = -fullWidthPx + currentOffset },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NovelPageCanvas(
    slice: NovelPageSlice,
    pageIndex: Int,
    pageCount: Int,
    workId: Int,
    nodeDetail: InkNodeDetailDto,
    chapterTitle: String,
    chapterIndex: Int,
    totalChapters: Int,
    clockText: String,
    batteryLevel: Int?,
    prefs: InkAppPreferences,
    readerTheme: InkReaderThemeId,
    bgColor: Color,
    surfaceColor: Color,
    inkColor: Color,
    mutedColor: Color,
    accentColor: Color,
    endpoints: InkSiteEndpoints,
    onOpenChapterComments: () -> Unit,
    onOpenBlockComments: (InkBodyBlockDto) -> Unit,
    onLongPressBlock: (InkBodyBlockDto) -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val fontFamily = resolveReaderFontFamily(prefs.fontId)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .statusBarsPadding()
            .padding(
                start = prefs.horizontalMarginDp.dp,
                end = prefs.horizontalMarginDp.dp,
                top = 8.dp,
                bottom = 8.dp + navBottom,
            ),
    ) {
        // Minimal top status line
        Text(
            text = chapterTitle,
            style = IgngTheme.type.meta,
            color = mutedColor.copy(alpha = 0.78f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 10.dp),
        )

        // Page content
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(prefs.paragraphGapDp.dp),
        ) {
            if (slice.showChapterHeader) {
                Text(
                    text = chapterTitle,
                    style = TextStyle(
                        fontFamily = fontFamily,
                        fontSize = (prefs.fontSizeSp + 5f).sp,
                        lineHeight = (prefs.fontSizeSp * 1.45f + 6f).sp,
                        fontWeight = FontWeight.Bold,
                        color = inkColor,
                    ),
                    modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
                )
            }

            slice.items.forEach { item ->
                when (item) {
                    is NovelPageItem.TextChunk -> {
                        val block = item.block
                        val style = textStyleForBlock(block, prefs, inkColor, mutedColor)
                        val count = if (prefs.showParagraphComments && item.isLastSliceOfBlock) {
                            nodeDetail.commentCounts.blocks[block.id] ?: 0
                        } else {
                            0
                        }
                        val isQuote = block.style == "quote"
                        Column(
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
                                )
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = { onLongPressBlock(block) },
                                ),
                        ) {
                            Text(
                                text = item.text,
                                style = style,
                            )
                            if (count > 0) {
                                Spacer(Modifier.height(4.dp))
                                ParagraphCommentPill(
                                    count = count,
                                    accentColor = accentColor,
                                    surfaceColor = surfaceColor,
                                    onClick = { onOpenBlockComments(block) },
                                )
                            }
                        }
                    }

                    is NovelPageItem.ImageBlock -> {
                        NovelImageBlockView(
                            workId = workId,
                            block = item.block,
                            nodeDetail = nodeDetail,
                            mutedColor = mutedColor,
                            endpoints = endpoints,
                            onOpenImageLightbox = onOpenImageLightbox,
                        )
                    }

                    NovelPageItem.DividerBlock -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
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
                Spacer(Modifier.height(4.dp))
                ChapterEndFooter(
                    chapterCommentCount = nodeDetail.commentCounts.chapter,
                    hasPrev = nodeDetail.previous != null,
                    hasNext = nodeDetail.next != null,
                    inkColor = inkColor,
                    mutedColor = mutedColor,
                    surfaceColor = surfaceColor,
                    accentColor = accentColor,
                    onOpenChapterComments = onOpenChapterComments,
                    onPrevChapter = onPrevChapter,
                    onNextChapter = onNextChapter,
                )
            }
        }

        // Minimal bottom status line (clock + battery + chapter/page progress)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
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
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NovelBodyBlockView(
    workId: Int,
    block: InkBodyBlockDto,
    nodeDetail: InkNodeDetailDto,
    prefs: InkAppPreferences,
    readerTheme: InkReaderThemeId,
    inkColor: Color,
    mutedColor: Color,
    accentColor: Color,
    surfaceColor: Color,
    endpoints: InkSiteEndpoints,
    commentCount: Int,
    onTapBody: () -> Unit,
    onOpenBlockComments: () -> Unit,
    onLongPressBlock: () -> Unit,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
) {
    when (block.type) {
        "divider" -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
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
            NovelImageBlockView(
                workId = workId,
                block = block,
                nodeDetail = nodeDetail,
                mutedColor = mutedColor,
                endpoints = endpoints,
                onOpenImageLightbox = onOpenImageLightbox,
            )
        }

        else -> {
            val annotated = remember(block, prefs.firstLineIndent, prefs.uniformTextColor, readerTheme) {
                buildBlockAnnotatedString(block, prefs, readerTheme, inkColor, mutedColor, accentColor)
            }
            val style = textStyleForBlock(block, prefs, inkColor, mutedColor)
            val isQuote = block.style == "quote"

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isQuote) {
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(surfaceColor.copy(alpha = 0.65f))
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        } else {
                            Modifier
                        },
                    )
                    .combinedClickable(
                        onClick = onTapBody,
                        onLongClick = onLongPressBlock,
                    ),
            ) {
                Text(
                    text = annotated,
                    style = style,
                )
                if (commentCount > 0) {
                    Spacer(Modifier.height(5.dp))
                    ParagraphCommentPill(
                        count = commentCount,
                        accentColor = accentColor,
                        surfaceColor = surfaceColor,
                        onClick = onOpenBlockComments,
                    )
                }
            }
        }
    }
}

@Composable
private fun NovelImageBlockView(
    workId: Int,
    block: InkBodyBlockDto,
    nodeDetail: InkNodeDetailDto,
    mutedColor: Color,
    endpoints: InkSiteEndpoints,
    onOpenImageLightbox: (url: String, caption: String?) -> Unit,
) {
    val mediaId = block.mediaId?.takeIf { it.isNotBlank() } ?: return
    val url = remember(workId, mediaId) { endpoints.workMediaUrl(workId, mediaId) } ?: return
    val ratio = nodeDetail.mediaMeta[mediaId]?.aspectRatio ?: 1.5f

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IgngContentImage(
            model = url,
            contentDescription = block.alt ?: block.caption ?: "章节插图",
            aspectRatioHint = ratio,
            onClick = { onOpenImageLightbox(url, block.caption) },
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp)),
        )
        val captionText = block.caption
        if (!captionText.isNullOrBlank()) {
            Text(
                text = captionText.trim(),
                style = IgngTheme.type.meta,
                color = mutedColor,
            )
        }
    }
}

@Composable
private fun ParagraphCommentPill(
    count: Int,
    accentColor: Color,
    surfaceColor: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(surfaceColor)
            .border(0.6.dp, accentColor.copy(alpha = 0.32f), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.ChatBubbleOutline,
            contentDescription = "查看段评",
            tint = accentColor,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = "$count",
            style = IgngTheme.type.badge,
            color = accentColor,
        )
    }
}

@Composable
private fun ChapterEndFooter(
    chapterCommentCount: Int,
    hasPrev: Boolean,
    hasNext: Boolean,
    inkColor: Color,
    mutedColor: Color,
    surfaceColor: Color,
    accentColor: Color,
    onOpenChapterComments: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(surfaceColor.copy(alpha = 0.72f))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onOpenChapterComments)
                .padding(vertical = 4.dp),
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
                    tint = accentColor,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (chapterCommentCount > 0) "本章讨论（$chapterCommentCount 条）" else "发表本章感想",
                    style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = inkColor,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = mutedColor,
                modifier = Modifier.size(18.dp),
            )
        }
        IgngHairlineDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IgngButton(
                text = "上一章",
                icon = Icons.Rounded.ChevronLeft,
                style = IgngButtonStyle.Secondary,
                enabled = hasPrev,
                compact = true,
                onClick = onPrevChapter,
                modifier = Modifier.weight(1f),
            )
            IgngButton(
                text = if (hasNext) "下一章" else "已到最新章",
                icon = Icons.Rounded.ChevronRight,
                style = if (hasNext) IgngButtonStyle.Primary else IgngButtonStyle.Secondary,
                enabled = hasNext,
                compact = true,
                onClick = onNextChapter,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun resolveReaderFontFamily(fontId: InkReaderFontId): FontFamily = when (fontId) {
    InkReaderFontId.SERIF -> FontFamily.Serif
    InkReaderFontId.SANS -> FontFamily.SansSerif
    InkReaderFontId.KAI -> FontFamily.Cursive
    InkReaderFontId.MONO -> FontFamily.Monospace
}

private fun textStyleForBlock(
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

private fun buildBlockAnnotatedString(
    block: InkBodyBlockDto,
    prefs: InkAppPreferences,
    readerTheme: InkReaderThemeId,
    inkColor: Color,
    mutedColor: Color,
    accentColor: Color,
): AnnotatedString = buildAnnotatedString {
    val shouldIndent = prefs.firstLineIndent && block.style == null && block.type == "text"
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
                mapWhitelistColor(marks.color, readerTheme.isDark, accentColor, mutedColor)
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
}

/**
 * Maps Ink Body Format v2's 5-color semantic whitelist to readable theme-aware ink tones.
 */
private fun mapWhitelistColor(
    raw: String?,
    isDark: Boolean,
    accentColor: Color,
    mutedColor: Color,
): Color = when (raw?.lowercase()?.trim()) {
    "accent" -> accentColor
    "red", "crimson", "danger" -> if (isDark) Color(0xFFE57373) else Color(0xFFB73A3A)
    "blue", "indigo" -> if (isDark) Color(0xFF79A8F2) else Color(0xFF28589C)
    "green", "emerald" -> if (isDark) Color(0xFF7BC492) else Color(0xFF246B3E)
    "muted", "gray", "grey" -> mutedColor
    else -> Color.Unspecified
}

private fun paginateBlocks(
    blocks: List<InkBodyBlockDto>,
    prefs: InkAppPreferences,
    readerTheme: InkReaderThemeId,
    inkColor: Color,
    mutedColor: Color,
    accentColor: Color,
    textMeasurer: androidx.compose.ui.text.TextMeasurer,
    maxWidthPx: Int,
    maxHeightPx: Int,
    paraGapPx: Int,
    headerHeightPx: Int,
    imageHeightPx: Int,
    dividerHeightPx: Int,
    footerCardHeightPx: Int,
): List<NovelPageSlice> {
    val pages = mutableListOf<NovelPageSlice>()
    var curItems = mutableListOf<NovelPageItem>()
    var curHeight = headerHeightPx
    var isFirstPage = true

    fun commitPage(withFooter: Boolean = false) {
        pages.add(
            NovelPageSlice(
                showChapterHeader = isFirstPage,
                showChapterFooter = withFooter,
                items = curItems.toList(),
            ),
        )
        curItems = mutableListOf()
        curHeight = 0
        isFirstPage = false
    }

    for (block in blocks) {
        when (block.type) {
            "divider" -> {
                if (curItems.isNotEmpty() && curHeight + dividerHeightPx > maxHeightPx) {
                    commitPage()
                }
                curItems.add(NovelPageItem.DividerBlock)
                curHeight += dividerHeightPx + paraGapPx
            }

            "image" -> {
                if (curItems.isNotEmpty() && curHeight + imageHeightPx > maxHeightPx) {
                    commitPage()
                }
                curItems.add(NovelPageItem.ImageBlock(block))
                curHeight += imageHeightPx + paraGapPx
            }

            else -> {
                val annotated = buildBlockAnnotatedString(block, prefs, readerTheme, inkColor, mutedColor, accentColor)
                if (annotated.isEmpty()) continue
                val style = textStyleForBlock(block, prefs, inkColor, mutedColor)
                val layout = textMeasurer.measure(
                    text = annotated,
                    style = style,
                    constraints = Constraints(maxWidth = maxWidthPx),
                )
                val lineCount = layout.lineCount.coerceAtLeast(1)
                var lineCursor = 0
                while (lineCursor < lineCount) {
                    val remaining = maxHeightPx - curHeight
                    val singleLineH = (layout.getLineBottom(lineCursor) - layout.getLineTop(lineCursor)).toInt().coerceAtLeast(24)
                    if (remaining < singleLineH && curItems.isNotEmpty()) {
                        commitPage()
                        continue
                    }
                    val startTop = layout.getLineTop(lineCursor)
                    var endLine = lineCursor
                    while (endLine + 1 < lineCount) {
                        val candidateBottom = layout.getLineBottom(endLine + 1) - startTop
                        if (candidateBottom > (maxHeightPx - curHeight).coerceAtLeast(singleLineH)) break
                        endLine++
                    }
                    val startChar = layout.getLineStart(lineCursor)
                    val endChar = layout.getLineEnd(endLine, visibleEnd = false).coerceIn(startChar, annotated.length)
                    val chunk = annotated.subSequence(startChar, endChar)
                    val isLastSlice = endLine >= lineCount - 1
                    curItems.add(NovelPageItem.TextChunk(block = block, text = chunk, isLastSliceOfBlock = isLastSlice))
                    val usedH = (layout.getLineBottom(endLine) - startTop).toInt().coerceAtLeast(singleLineH)
                    curHeight += usedH + paraGapPx
                    lineCursor = endLine + 1
                    if (!isLastSlice) {
                        commitPage()
                    }
                }
            }
        }
    }

    if (curHeight + footerCardHeightPx <= maxHeightPx || (curItems.isEmpty() && pages.isEmpty())) {
        commitPage(withFooter = true)
    } else {
        if (curItems.isNotEmpty()) commitPage(withFooter = false)
        commitPage(withFooter = true)
    }
    return pages.ifEmpty {
        listOf(NovelPageSlice(showChapterHeader = true, showChapterFooter = true, items = emptyList()))
    }
}

@Composable
private fun rememberClockText(): String {
    val formatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    var text by remember { mutableStateOf(LocalTime.now().format(formatter)) }
    LaunchedEffect(Unit) {
        while (true) {
            text = LocalTime.now().format(formatter)
            delay(30_000L)
        }
    }
    return text
}

@Composable
private fun rememberBatteryPercent(): Int? {
    val context = LocalContext.current
    var level by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val cur = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            level = if (cur >= 0 && scale > 0) ((cur * 100f) / scale).toInt().coerceIn(0, 100) else null
            delay(60_000L)
        }
    }
    return level
}
