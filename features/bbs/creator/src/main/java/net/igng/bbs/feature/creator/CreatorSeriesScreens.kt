package net.igng.bbs.feature.creator

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import net.igng.core.designsystem.IgngContentWidths
import net.igng.core.designsystem.igngContentWidth
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Reorder
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.data.BbsCacheKeys
import net.igng.bbs.core.data.BbsCachePolicies
import net.igng.bbs.core.data.BbsCacheTags
import net.igng.bbs.core.data.CreateSeriesRequest
import net.igng.bbs.core.data.UpdateSeriesRequest
import net.igng.bbs.core.model.BbsFormatters
import net.igng.bbs.core.model.CreatorSeriesDetailDto
import net.igng.bbs.core.model.ListWrapperDto
import net.igng.bbs.core.model.SeriesPostEntryDto
import net.igng.bbs.core.model.SeriesSummaryDto
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberSwrResource
import net.igng.core.data.toKotlinResult
import net.igng.core.designsystem.ChartPoint
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngConfirmDialog
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngHapticKind
import net.igng.core.designsystem.IgngInfoBanner
import net.igng.core.designsystem.IgngLineChart
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngPrimaryButton
import net.igng.core.designsystem.IgngPullToRefreshBox
import net.igng.core.designsystem.IgngRadius
import net.igng.core.designsystem.IgngSecondaryButton
import net.igng.core.designsystem.IgngSegmentedTabs
import net.igng.core.designsystem.IgngStroke
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.designsystem.rememberIgngHaptics
import net.igng.core.designsystem.rememberIgngPageContentPadding
import net.igng.core.network.ApiResult

private enum class SeriesSheetTab(val label: String) {
    CHAPTERS("章节排序"),
    TREND("阅读趋势"),
}

internal fun <T> moveItemInList(items: List<T>, fromIndex: Int, toIndex: Int): List<T> {
    if (fromIndex == toIndex || fromIndex !in items.indices || toIndex !in items.indices) return items
    return items.toMutableList().apply {
        val moved = removeAt(fromIndex)
        add(toIndex, moved)
    }
}

@Composable
fun CreatorSeriesScreen(
    container: BbsAppContainer,
    onBack: () -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()

    val (seriesState, seriesHandle) = rememberSwrResource<ListWrapperDto<SeriesSummaryDto>>(
        cache = container.swrCache,
        cacheKey = BbsCacheKeys.CREATOR_SERIES,
        scope = IgngCacheScope.USER_ONLY,
        policy = BbsCachePolicies.Standard,
        tags = setOf(BbsCacheTags.CREATOR),
        slotKey = "bbs_creator_series_slot",
    ) {
        container.creatorRepository.listSeries().toKotlinResult()
    }

    val seriesList = seriesState.data?.data.orEmpty()
    var activeSeries by remember { mutableStateOf<CreatorSeriesDetailDto?>(null) }
    var loadingSeriesId by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<SeriesSummaryDto?>(null) }
    var deletingSeries by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var slug by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }

    fun openSeriesDetail(ser: SeriesSummaryDto) {
        if (loadingSeriesId != null) return
        loadingSeriesId = ser.id
        scope.launch {
            when (val d = container.creatorRepository.getSeriesDetail(ser.id)) {
                is ApiResult.Success -> activeSeries = d.data
                is ApiResult.Failure -> notice = d.error.message
            }
            loadingSeriesId = null
        }
    }

    Column(
        modifier = Modifier
            .igngContentWidth(IgngContentWidths.Feed)
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding(),
    ) {
        IgngTopBar(
            title = "系列管理",
            onBack = onBack,
            actions = {
                IgngButton(
                    text = "新建系列",
                    icon = Icons.Rounded.Add,
                    style = IgngButtonStyle.Primary,
                    compact = true,
                    onClick = {
                        createError = null
                        showCreate = true
                    },
                )
            },
        )
        IgngPullToRefreshBox(
            isRefreshing = seriesState.isUserRefreshing,
            isRevalidating = seriesState.isRevalidating,
            onRefresh = { seriesHandle.refresh() },
            modifier = Modifier.weight(1f),
        ) {
            when {
                seriesState.isInitialLoading && seriesList.isEmpty() -> IgngLoadingCenter(loading = true)
                seriesState.error != null && seriesList.isEmpty() -> Box(Modifier.padding(16.dp)) {
                    IgngErrorTile(message = seriesState.error!!, onRetry = { seriesHandle.refresh() })
                }
                else -> LazyColumn(
                    contentPadding = rememberIgngPageContentPadding(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    notice?.let { msg ->
                        item(key = "series_notice") {
                            IgngInfoBanner(title = "提示", message = msg, tone = IgngTone.ACCENT)
                        }
                    }
                    if (seriesList.isEmpty()) {
                        item(key = "series_empty") {
                            IgngEmptyTile(
                                title = "还没有系列合集",
                                subtitle = "把多篇连载或教程文章编排为一个系列，方便读者按章节顺序连续阅读。",
                                actionLabel = "新建第一个系列",
                                onAction = {
                                    createError = null
                                    showCreate = true
                                },
                            )
                        }
                    } else {
                        itemsIndexed(seriesList, key = { _, ser -> ser.id }) { _, ser ->
                            IgngTile(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { openSeriesDetail(ser) },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = ser.name,
                                        style = IgngTheme.type.cardTitle,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IgngBadge(
                                        text = "${ser.postCount} 篇",
                                        tone = IgngBadgeTone.Accent,
                                    )
                                }
                                ser.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = desc,
                                        style = IgngTheme.type.caption,
                                        color = colors.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "${BbsFormatters.compactCount(ser.views)} 次浏览 · /${ser.slug}",
                                    style = IgngTheme.type.meta,
                                    color = colors.textMuted,
                                )
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    IgngButton(
                                        text = if (loadingSeriesId == ser.id) "读取中…" else "编排章节与趋势",
                                        icon = Icons.Rounded.Reorder,
                                        style = IgngButtonStyle.Secondary,
                                        compact = true,
                                        loading = loadingSeriesId == ser.id,
                                        enabled = loadingSeriesId == null,
                                        onClick = { openSeriesDetail(ser) },
                                        modifier = Modifier.weight(1f),
                                    )
                                    IgngButton(
                                        text = "删除",
                                        icon = Icons.Rounded.DeleteOutline,
                                        style = IgngButtonStyle.Danger,
                                        compact = true,
                                        enabled = loadingSeriesId == null,
                                        onClick = { deleteTarget = ser },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    activeSeries?.let { detail ->
        SeriesReorderSheet(
            container = container,
            detail = detail,
            onUpdated = { updated ->
                activeSeries = updated
                notice = "章节排序已保存"
                seriesHandle.silentRefresh()
            },
            onDismiss = { activeSeries = null },
        )
    }

    deleteTarget?.let { target ->
        IgngConfirmDialog(
            title = "删除系列「${target.name}」？",
            message = "删除系列仅解散合集目录，不会删除系列内已发布的文章或草稿。",
            confirmLabel = "确认删除",
            danger = true,
            loading = deletingSeries,
            onConfirm = {
                if (deletingSeries) return@IgngConfirmDialog
                deletingSeries = true
                scope.launch {
                    when (val d = container.creatorRepository.deleteSeries(target.id)) {
                        is ApiResult.Success -> {
                            deleteTarget = null
                            notice = "系列「${target.name}」已删除"
                            seriesHandle.silentRefresh()
                        }
                        is ApiResult.Failure -> {
                            deleteTarget = null
                            notice = d.error.message
                        }
                    }
                    deletingSeries = false
                }
            },
            onDismiss = { if (!deletingSeries) deleteTarget = null },
        )
    }

    if (showCreate) {
        IgngDetailSheet(
            onDismiss = { if (!creating) showCreate = false },
            title = "新建系列合集",
            subtitle = "将连载或专题文章归入同一系列以便读者顺序阅读",
            scrollable = true,
            footer = {
                createError?.let { err ->
                    Text(
                        text = err,
                        style = IgngTheme.type.caption,
                        color = colors.danger,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IgngSecondaryButton(
                        text = "取消",
                        enabled = !creating,
                        onClick = { showCreate = false },
                        modifier = Modifier.weight(1f),
                    )
                    IgngPrimaryButton(
                        text = if (creating) "创建中…" else "创建系列",
                        enabled = name.isNotBlank() && slug.isNotBlank() && !creating,
                        loading = creating,
                        onClick = {
                            if (name.isBlank() || slug.isBlank() || creating) return@IgngPrimaryButton
                            creating = true
                            createError = null
                            scope.launch {
                                when (
                                    val r = container.creatorRepository.createSeries(
                                        CreateSeriesRequest(
                                            name = name.trim(),
                                            slug = slug.trim(),
                                            description = description.trim().ifBlank { null },
                                        ),
                                    )
                                ) {
                                    is ApiResult.Success -> {
                                        showCreate = false
                                        notice = "系列「${name.trim()}」已创建"
                                        name = ""
                                        slug = ""
                                        description = ""
                                        seriesHandle.silentRefresh()
                                    }
                                    is ApiResult.Failure -> createError = r.error.message
                                }
                                creating = false
                            }
                        },
                        modifier = Modifier.weight(1.3f),
                    )
                }
            },
        ) {
            CreatorFormGroupCard(title = "基本信息") {
                CreatorFieldBlock(label = "系列名称") {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = { Text("例如：Compose 架构实战", style = IgngTheme.type.body) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                CreatorFieldBlock(label = "英文标识 slug", hint = "用于 URL 路径，仅字母数字和连字符") {
                    OutlinedTextField(
                        value = slug,
                        onValueChange = { slug = it },
                        placeholder = { Text("例如：compose-architecture", style = IgngTheme.type.body) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                CreatorFieldBlock(label = "系列简介", hint = "选填") {
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        placeholder = { Text("介绍该系列的主题与更新计划…", style = IgngTheme.type.body) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun SeriesReorderSheet(
    container: BbsAppContainer,
    detail: CreatorSeriesDetailDto,
    onUpdated: (CreatorSeriesDetailDto) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    val haptic = rememberIgngHaptics()
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var selectedTab by remember(detail.id) { mutableStateOf(SeriesSheetTab.CHAPTERS) }
    var orderedPosts by remember(detail.id, detail.posts) { mutableStateOf(detail.posts) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var showDiscardDialog by remember { mutableStateOf(false) }

    val initialIds = remember(detail.posts) { detail.posts.map { it.post.id } }
    val currentIds = remember(orderedPosts) { orderedPosts.map { it.post.id } }
    val hasChanges = initialIds != currentIds

    // Drag-to-reorder state
    var draggedPostId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var autoScrollSpeed by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(draggedPostId) {
        if (draggedPostId == null) {
            autoScrollSpeed = 0f
            return@LaunchedEffect
        }
        while (isActive && draggedPostId != null) {
            if (autoScrollSpeed != 0f) {
                listState.scrollBy(autoScrollSpeed)
                // Re-evaluate swaps while auto-scrolling
                val draggedIdx = orderedPosts.indexOfFirst { it.post.id == draggedPostId }
                if (draggedIdx >= 0) {
                    val swapped = computeNeighborSwap(listState, orderedPosts, draggedIdx, dragOffsetY)
                    if (swapped != null) {
                        val (targetIdx, deltaCompensate) = swapped
                        orderedPosts = moveItemInList(orderedPosts, draggedIdx, targetIdx)
                        dragOffsetY += deltaCompensate
                        haptic(IgngHapticKind.Tick)
                    }
                }
            }
            delay(16L)
        }
    }

    fun tryDismiss() {
        if (saving) return
        if (hasChanges) {
            showDiscardDialog = true
        } else {
            onDismiss()
        }
    }

    IgngDetailSheet(
        onDismiss = ::tryDismiss,
        title = detail.name,
        subtitle = "${orderedPosts.size} 篇章节 · ${BbsFormatters.compactCount(detail.views)} 次浏览",
        scrollable = false,
        sheetGesturesEnabled = false,
        footer = {
            saveError?.let { err ->
                Text(
                    text = err,
                    style = IgngTheme.type.caption,
                    color = colors.danger,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            if (selectedTab == SeriesSheetTab.CHAPTERS && orderedPosts.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IgngSecondaryButton(
                        text = if (hasChanges) "还原顺序" else "关闭",
                        enabled = !saving,
                        onClick = {
                            if (hasChanges) {
                                orderedPosts = detail.posts
                                saveError = null
                            } else {
                                onDismiss()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    IgngPrimaryButton(
                        text = if (saving) "保存中…" else "保存排序",
                        enabled = hasChanges && !saving,
                        loading = saving,
                        onClick = {
                            if (!hasChanges || saving) return@IgngPrimaryButton
                            saving = true
                            saveError = null
                            scope.launch {
                                when (
                                    val r = container.creatorRepository.updateSeries(
                                        seriesId = detail.id,
                                        request = UpdateSeriesRequest(postIds = orderedPosts.map { it.post.id }),
                                    )
                                ) {
                                    is ApiResult.Success -> onUpdated(r.data)
                                    is ApiResult.Failure -> saveError = r.error.message
                                }
                                saving = false
                            }
                        },
                        modifier = Modifier.weight(1.3f),
                    )
                }
            } else {
                IgngSecondaryButton(
                    text = "关闭",
                    enabled = !saving,
                    onClick = ::tryDismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (detail.viewsTrend.isNotEmpty()) {
                IgngSegmentedTabs(
                    items = SeriesSheetTab.entries,
                    selected = selectedTab,
                    labelOf = { it.label },
                    onSelect = { selectedTab = it },
                )
            }

            if (selectedTab == SeriesSheetTab.TREND) {
                IgngTile(modifier = Modifier.fillMaxWidth(), soft = true) {
                    Text("近 30 天阅读趋势", style = IgngTheme.type.sectionTitle, color = colors.textPrimary)
                    Spacer(Modifier.height(10.dp))
                    IgngLineChart(points = detail.viewsTrend.map { ChartPoint(it.date, it.views) })
                }
            } else if (orderedPosts.isEmpty()) {
                IgngEmptyTile(
                    title = "当前系列暂无收录文章",
                    subtitle = "前往「文章管理 -> 文章设置」中为文章选择该系列，即可加入此处编排顺序。",
                )
            } else {
                if (orderedPosts.size > 1) {
                    Text(
                        text = if (hasChanges) {
                            "顺序已调整，请点击底部「保存排序」生效。"
                        } else {
                            "按住右侧拖动手柄或长按章节卡片上下拖动排序，排完后统一保存。"
                        },
                        style = IgngTheme.type.meta,
                        color = if (hasChanges) colors.accent else colors.textSecondary,
                    )
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    itemsIndexed(orderedPosts, key = { _, item -> item.post.id }) { idx, entry ->
                        val isDragging = draggedPostId == entry.post.id
                        val elevation by animateDpAsState(if (isDragging) 6.dp else 0.dp, label = "dragElevation")
                        val scale by animateFloatAsState(if (isDragging) 1.02f else 1f, label = "dragScale")

                        fun beginDrag() {
                            if (saving || orderedPosts.size <= 1) return
                            draggedPostId = entry.post.id
                            dragOffsetY = 0f
                            haptic(IgngHapticKind.Tick)
                        }

                        fun stepDrag(deltaY: Float) {
                            if (draggedPostId != entry.post.id) return
                            dragOffsetY += deltaY
                            val currentIdx = orderedPosts.indexOfFirst { it.post.id == entry.post.id }
                            if (currentIdx < 0) return

                            val itemInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == entry.post.id }
                            if (itemInfo != null) {
                                val viewportStart = listState.layoutInfo.viewportStartOffset
                                val viewportEnd = listState.layoutInfo.viewportEndOffset
                                val topEdge = itemInfo.offset + dragOffsetY
                                val bottomEdge = topEdge + itemInfo.size
                                val threshold = 96f
                                autoScrollSpeed = when {
                                    topEdge < viewportStart + threshold -> -18f
                                    bottomEdge > viewportEnd - threshold -> 18f
                                    else -> 0f
                                }
                            }

                            val swapped = computeNeighborSwap(listState, orderedPosts, currentIdx, dragOffsetY)
                            if (swapped != null) {
                                val (targetIdx, deltaCompensate) = swapped
                                orderedPosts = moveItemInList(orderedPosts, currentIdx, targetIdx)
                                dragOffsetY += deltaCompensate
                                haptic(IgngHapticKind.Tick)
                            }
                        }

                        fun endDrag() {
                            draggedPostId = null
                            dragOffsetY = 0f
                            autoScrollSpeed = 0f
                        }

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (isDragging) Modifier else Modifier.animateItem())
                                .zIndex(if (isDragging) 10f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragging) dragOffsetY else 0f
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = if (isDragging) 0.96f else 1f
                                }
                                .pointerInput(entry.post.id, orderedPosts.size, saving) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { beginDrag() },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            stepDrag(dragAmount.y)
                                        },
                                        onDragEnd = { endDrag() },
                                        onDragCancel = { endDrag() },
                                    )
                                }
                                .semantics {
                                    customActions = buildList {
                                        if (idx > 0) {
                                            add(
                                                CustomAccessibilityAction("上移一章") {
                                                    orderedPosts = moveItemInList(orderedPosts, idx, idx - 1)
                                                    true
                                                },
                                            )
                                        }
                                        if (idx < orderedPosts.lastIndex) {
                                            add(
                                                CustomAccessibilityAction("下移一章") {
                                                    orderedPosts = moveItemInList(orderedPosts, idx, idx + 1)
                                                    true
                                                },
                                            )
                                        }
                                    }
                                },
                            shape = RoundedCornerShape(IgngRadius.control),
                            color = if (isDragging) colors.tile else colors.tileSoft,
                            border = BorderStroke(
                                width = if (isDragging) IgngStroke.focus else IgngStroke.hairline,
                                color = if (isDragging) colors.accent else colors.line,
                            ),
                            shadowElevation = elevation,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(if (isDragging) colors.accent else colors.accentSoft),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        style = IgngTheme.type.meta.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isDragging) colors.onAccent else colors.accent,
                                    )
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.post.title,
                                        style = IgngTheme.type.bodyMedium,
                                        color = colors.textPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${BbsFormatters.postStatusLabel(entry.post.status, entry.post.banStatus, entry.post.moderationStatus)} · ${BbsFormatters.compactCount(entry.post.views)} 阅读",
                                        style = IgngTheme.type.meta,
                                        color = colors.textMuted,
                                    )
                                }

                                if (orderedPosts.size > 1) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .pointerInput(entry.post.id, orderedPosts.size, saving) {
                                                detectVerticalDragGestures(
                                                    onDragStart = { beginDrag() },
                                                    onVerticalDrag = { change, dragAmount ->
                                                        change.consume()
                                                        stepDrag(dragAmount)
                                                    },
                                                    onDragEnd = { endDrag() },
                                                    onDragCancel = { endDrag() },
                                                )
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DragHandle,
                                            contentDescription = "拖动调整顺序",
                                            tint = if (isDragging) colors.accent else colors.textSecondary,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDiscardDialog) {
        IgngConfirmDialog(
            title = "放弃未保存的章节排序？",
            message = "你有尚未保存的章节顺序修改，直接关闭将丢失本次编排。",
            confirmLabel = "放弃关闭",
            danger = true,
            onConfirm = {
                showDiscardDialog = false
                onDismiss()
            },
            onDismiss = { showDiscardDialog = false },
        )
    }
}

private fun computeNeighborSwap(
    listState: LazyListState,
    orderedPosts: List<SeriesPostEntryDto>,
    currentIdx: Int,
    dragOffsetY: Float,
): Pair<Int, Float>? {
    val visible = listState.layoutInfo.visibleItemsInfo
    val currentKey = orderedPosts.getOrNull(currentIdx)?.post?.id ?: return null
    val currentItem = visible.firstOrNull { it.key == currentKey } ?: return null
    val currentMid = currentItem.offset + dragOffsetY + currentItem.size / 2f

    if (dragOffsetY > 0f && currentIdx < orderedPosts.lastIndex) {
        val nextKey = orderedPosts[currentIdx + 1].post.id
        val nextItem = visible.firstOrNull { it.key == nextKey }
        if (nextItem != null) {
            val nextMid = nextItem.offset + nextItem.size / 2f
            if (currentMid > nextMid) {
                val delta = currentItem.offset - nextItem.offset
                return (currentIdx + 1) to delta.toFloat()
            }
        }
    } else if (dragOffsetY < 0f && currentIdx > 0) {
        val prevKey = orderedPosts[currentIdx - 1].post.id
        val prevItem = visible.firstOrNull { it.key == prevKey }
        if (prevItem != null) {
            val prevMid = prevItem.offset + prevItem.size / 2f
            if (currentMid < prevMid) {
                val delta = currentItem.offset - prevItem.offset
                return (currentIdx - 1) to delta.toFloat()
            }
        }
    }
    return null
}
