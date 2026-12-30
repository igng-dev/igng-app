package net.igng.ink.feature.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberConditionalSwrResource
import net.igng.core.data.toConditionalFetchResult
import net.igng.core.designsystem.IgngAmbientCanvas
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngLoadingBlock
import net.igng.core.designsystem.IgngPullToRefreshBox
import net.igng.core.designsystem.IgngSwitchRow
import net.igng.core.designsystem.IgngTheme
import net.igng.core.network.ApiResult
import net.igng.ink.common.InkCoverArt
import net.igng.ink.common.InkWorkGridCard
import net.igng.ink.common.InkWorkRow
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkCachePolicies
import net.igng.ink.core.data.InkCacheTags
import net.igng.ink.core.data.InkDiskCodecs
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkRecommendEntryDto
import net.igng.ink.core.model.InkRecommendResponseDto
import net.igng.ink.core.model.InkTagsResponseDto
import net.igng.ink.core.model.InkViewMode
import net.igng.ink.core.model.InkWorkSummaryDto
import net.igng.ink.core.model.InkWorksListDto

/**
 * Shared exploration screen powering both Tab 2 (Novels: MANUSCRIPT) and Tab 3 (Comics: GALLERY).
 * Defaults to sort_by = "updated" matching mainstream web-novel reading apps.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExploreCollectionScreen(
    container: InkAppContainer,
    workType: String, // "MANUSCRIPT" | "GALLERY"
    bottomPadding: Dp,
    initialTag: String? = null,
    onOpenSearch: (defaultType: String) -> Unit,
    onOpenWorkDetail: (workId: Int) -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val prefs by container.settingsRepository.preferences.collectAsState(initial = InkAppPreferences())
    val isGallery = workType == "GALLERY"
    val title = if (isGallery) "漫画" else "小说"
    val searchHint = if (isGallery) "搜索漫画名称、简介或题材…" else "搜索小说名称、简介或题材…"
    val gridColumns = if (isGallery) 2 else 3

    var sortBy by remember { mutableStateOf(prefs.defaultExploreSort.ifBlank { "updated" }) }
    var selectedTag by remember(initialTag) { mutableStateOf(initialTag.orEmpty()) }
    var includeAiFull by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showAllTagsSheet by remember { mutableStateOf(false) }

    val stamp by container.swrCache.sessionStamp.collectAsState()
    var refreshEpoch by remember { mutableStateOf(0) }

    val defaultCodec = if (selectedTag.isEmpty() && !includeAiFull) {
        when (sortBy) {
            "updated" -> if (isGallery) InkDiskCodecs.DEFAULT_COMICS else InkDiskCodecs.DEFAULT_NOVELS
            "new" -> if (isGallery) InkDiskCodecs.DEFAULT_COMICS_NEW else InkDiskCodecs.DEFAULT_NOVELS_NEW
            else -> null
        }
    } else null

    val (worksState, worksHandle) = rememberConditionalSwrResource<InkWorksListDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.works(workType, sortBy, selectedTag.ifBlank { null }, null, includeAiFull),
        scope = IgngCacheScope.SESSION_AWARE,
        policy = InkCachePolicies.Explore,
        tags = setOf(InkCacheTags.EXPLORE),
        diskCodec = defaultCodec,
        slotKey = "ink_explore_${workType}_${sortBy}_${selectedTag}_$includeAiFull",
    ) { etag ->
        container.discoverRepository.listWorksConditional(
            type = workType,
            tag = selectedTag.ifBlank { null },
            sortBy = sortBy,
            includeAiFull = includeAiFull,
            ifNoneMatch = etag,
        ).toConditionalFetchResult()
    }

    val (recState, _) = rememberConditionalSwrResource<InkRecommendResponseDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.recommend(workType),
        scope = IgngCacheScope.SESSION_AWARE,
        policy = InkCachePolicies.Recommend,
        tags = setOf(InkCacheTags.RECOMMEND),
        diskCodec = if (isGallery) InkDiskCodecs.RECOMMEND_COMICS else InkDiskCodecs.RECOMMEND_NOVELS,
        slotKey = "ink_rec_$workType",
    ) { etag ->
        container.discoverRepository.listRecommendedConditional(type = workType, ifNoneMatch = etag).toConditionalFetchResult()
    }

    val (tagsState, _) = rememberConditionalSwrResource<InkTagsResponseDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.TAGS,
        scope = IgngCacheScope.PUBLIC,
        policy = InkCachePolicies.Tags,
        tags = setOf(InkCacheTags.TAGS),
        diskCodec = InkDiskCodecs.TAGS,
        slotKey = "ink_explore_tags",
    ) { etag ->
        container.discoverRepository.listTagsConditional(ifNoneMatch = etag).toConditionalFetchResult()
    }

    val pages = remember(stamp, workType, sortBy, selectedTag, includeAiFull, worksState.data, refreshEpoch) {
        WorkPages(worksState.data?.works.orEmpty(), worksState.data?.nextCursor)
    }
    val allWorks = pages.works
    val effectiveCursor = pages.cursor
    val filtered = selectedTag.isNotEmpty() || includeAiFull
    val recommendations = if (!filtered) recState.data?.entries.orEmpty() else emptyList()
    val tags = tagsState.data?.tags.orEmpty()

    // Fallback featured hero when recommendations < 3 (matches web Ink WorkCollection)
    val featuredHero = remember(filtered, recommendations, allWorks) {
        if (filtered || recommendations.size >= 3) null
        else allWorks.filter { it.canRecommend }
            .maxByOrNull { it.rating.average ?: 0.0 }
    }

    LaunchedEffect(worksState.data) {
        worksState.data?.works?.let { container.reconcileWorksSnapshot(it) }
    }

    IgngAmbientCanvas {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // Header with title + search pill
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(title, style = IgngTheme.type.pageTitle, color = colors.textPrimary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                val next = if (prefs.exploreViewMode == InkViewMode.GRID) InkViewMode.LIST else InkViewMode.GRID
                                scope.launch {
                                    container.settingsRepository.updatePreferences { it.copy(exploreViewMode = next) }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (prefs.exploreViewMode == InkViewMode.GRID) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                                contentDescription = "切换视图",
                                tint = colors.textPrimary,
                            )
                        }
                        IconButton(onClick = { showFilterSheet = true }) {
                            Icon(
                                imageVector = Icons.Outlined.FilterList,
                                contentDescription = "筛选",
                                tint = if (includeAiFull) colors.accent else colors.textPrimary,
                            )
                        }
                    }
                }

                // Tappable search bar entry
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.tile)
                        .border(0.75.dp, colors.line, RoundedCornerShape(10.dp))
                        .clickable { onOpenSearch(workType) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.Search, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(18.dp))
                    Text(searchHint, style = IgngTheme.type.body, color = colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            IgngPullToRefreshBox(
                isRefreshing = worksState.isUserRefreshing,
                isRevalidating = false,
                onRefresh = {
                    refreshEpoch++
                    worksHandle.refresh()
                },
                modifier = Modifier.weight(1f),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = bottomPadding + 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Tag filter strip + Sort bar
                    item(key = "filter_controls") {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (tags.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ExploreFilterChip(
                                        label = "全部题材",
                                        selected = selectedTag.isEmpty(),
                                        onClick = { selectedTag = "" },
                                    )
                                    tags.take(10).forEach { tag ->
                                        val key = tag.normalized.ifBlank { tag.name }
                                        ExploreFilterChip(
                                            label = tag.name,
                                            selected = selectedTag.equals(key, ignoreCase = true) || selectedTag == tag.name,
                                            onClick = { selectedTag = if (selectedTag == key) "" else key },
                                        )
                                    }
                                    if (tags.size > 10) {
                                        ExploreFilterChip(
                                            label = "更多标签 ▾",
                                            selected = false,
                                            onClick = { showAllTagsSheet = true },
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    SortTextTab(
                                        label = "最近更新",
                                        selected = sortBy == "updated",
                                        onClick = { sortBy = "updated" },
                                    )
                                    SortTextTab(
                                        label = "最新上架",
                                        selected = sortBy == "new",
                                        onClick = { sortBy = "new" },
                                    )
                                }
                                if (filtered) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        modifier = Modifier.clickable {
                                            selectedTag = ""
                                            includeAiFull = false
                                        },
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = null, tint = colors.accent, modifier = Modifier.size(14.dp))
                                        Text("重置筛选", style = IgngTheme.type.caption, color = colors.accent)
                                    }
                                }
                            }
                        }
                    }

                    // Recommend Rail (>=3 items) or Featured Hero Card (<3 items)
                    if (recommendations.size >= 3) {
                        item(key = "recommend_rail") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "推荐阅读",
                                    style = IgngTheme.type.sectionTitle,
                                    color = colors.textPrimary,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(recommendations, key = { "rec_${it.id}" }) { card ->
                                        RecommendCarouselCard(
                                            entry = card,
                                            endpoints = container.endpoints,
                                            onClick = { onOpenWorkDetail(card.id) },
                                        )
                                    }
                                }
                            }
                        }
                    } else if (featuredHero != null) {
                        item(key = "featured_hero") {
                            FeaturedHeroCard(
                                work = featuredHero,
                                endpoints = container.endpoints,
                                onClick = { onOpenWorkDetail(featuredHero.id) },
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }

                    // Works list / grid
                    when {
                        worksState.isInitialLoading -> {
                            item(key = "loading") { IgngLoadingBlock() }
                        }
                        worksState.error != null && allWorks.isEmpty() -> {
                            item(key = "error") {
                                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    IgngErrorTile(
                                        title = "${title}列表加载失败",
                                        message = worksState.error ?: "网络异常",
                                        onRetry = { worksHandle.refresh() },
                                    )
                                }
                            }
                        }
                        allWorks.isEmpty() -> {
                            item(key = "empty") {
                                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    IgngEmptyTile(
                                        title = if (filtered) "没有符合条件的$title" else "暂无公开$title",
                                        subtitle = if (filtered) "可以尝试清除标签筛选或切换排序方式。" else "作者发布作品后会第一时间出现在这里。",
                                    )
                                }
                            }
                        }
                        prefs.exploreViewMode == InkViewMode.GRID -> {
                            val chunks = allWorks.chunked(gridColumns)
                            items(chunks, key = { row -> "grid_${row.joinToString("_") { it.id.toString() }}" }) { rowItems ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    rowItems.forEach { work ->
                                        InkWorkGridCard(
                                            work = work,
                                            endpoints = container.endpoints,
                                            onClick = { onOpenWorkDetail(work.id) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(gridColumns - rowItems.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                        else -> {
                            items(allWorks, key = { "row_${it.id}" }) { work ->
                                InkWorkRow(
                                    work = work,
                                    endpoints = container.endpoints,
                                    onClick = { onOpenWorkDetail(work.id) },
                                )
                            }
                        }
                    }

                    if (!effectiveCursor.isNullOrBlank()) {
                        item(key = "load_more") {
                            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                                IgngButton(
                                    text = pages.buttonText,
                                    style = IgngButtonStyle.Secondary,
                                    enabled = !pages.loading,
                                    onClick = {
                                        scope.launch {
                                            pages.loading = true
                                            when (
                                                val res = container.discoverRepository.listWorks(
                                                    type = workType,
                                                    tag = selectedTag.ifBlank { null },
                                                    sortBy = sortBy,
                                                    includeAiFull = includeAiFull,
                                                    cursor = effectiveCursor,
                                                )
                                            ) {
                                                is ApiResult.Success -> {
                                                    if (stamp != container.swrCache.sessionStamp.value) return@launch
                                                    pages.append(res.data.works, res.data.nextCursor)
                                                }
                                                is ApiResult.Failure -> pages.failed = true
                                            }
                                            pages.loading = false
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        IgngDetailSheet(
            onDismiss = { showFilterSheet = false },
            title = "探索筛选",
            subtitle = "保持书城清爽，高级选项收纳在此",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                IgngSwitchRow(
                    title = "显示 AI 主力构思与创作作品",
                    subtitle = "默认仅展示人工主导与人工构思大纲的作品",
                    checked = includeAiFull,
                    onCheckedChange = { includeAiFull = it },
                )
                IgngButton(
                    text = "完成",
                    onClick = { showFilterSheet = false },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (showAllTagsSheet) {
        IgngDetailSheet(
            onDismiss = { showAllTagsSheet = false },
            title = "全部题材标签",
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tags.forEach { tag ->
                    val key = tag.normalized.ifBlank { tag.name }
                    ExploreFilterChip(
                        label = "${tag.name} (${tag.count})",
                        selected = selectedTag.equals(key, ignoreCase = true),
                        onClick = {
                            selectedTag = if (selectedTag == key) "" else key
                            showAllTagsSheet = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ExploreFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = IgngTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.accent else colors.tile)
            .border(0.75.dp, if (selected) colors.accent else colors.line, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = IgngTheme.type.caption,
            color = if (selected) colors.onAccent else colors.textSecondary,
        )
    }
}

@Composable
private fun SortTextTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = IgngTheme.colors
    Text(
        text = label,
        style = if (selected) IgngTheme.type.bodyMedium else IgngTheme.type.body,
        color = if (selected) colors.accent else colors.textMuted,
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun RecommendCarouselCard(
    entry: InkRecommendEntryDto,
    endpoints: net.igng.ink.core.model.InkSiteEndpoints,
    onClick: () -> Unit,
) {
    val colors = IgngTheme.colors
    Row(
        modifier = Modifier
            .width(268.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.tile)
            .border(0.75.dp, colors.line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InkCoverArt(
            coverUrl = entry.coverUrl,
            title = entry.title,
            isGallery = entry.isGallery,
            endpoints = endpoints,
            cornerRadius = 6.dp,
            modifier = Modifier.width(64.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val reasonText = entry.reason
            if (!reasonText.isNullOrBlank()) {
                IgngBadge(reasonText, tone = IgngBadgeTone.Accent)
            }
            Text(entry.title, style = IgngTheme.type.bodyMedium, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.author.displayName, style = IgngTheme.type.caption, color = colors.textSecondary, maxLines = 1)
            if (entry.description.isNotBlank()) {
                Text(entry.description.trim(), style = IgngTheme.type.meta, color = colors.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun FeaturedHeroCard(
    work: InkWorkSummaryDto,
    endpoints: net.igng.ink.core.model.InkSiteEndpoints,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IgngTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.tile)
            .border(0.75.dp, colors.line, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InkCoverArt(
            coverUrl = work.coverUrl,
            workId = work.id,
            coverDelivery = work.coverDelivery,
            title = work.title,
            isGallery = work.isGallery,
            endpoints = endpoints,
            cornerRadius = 8.dp,
            modifier = Modifier.width(84.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            IgngBadge("推荐阅读", tone = IgngBadgeTone.Accent)
            Text(work.title, style = IgngTheme.type.sectionTitle, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(work.author.displayName, style = IgngTheme.type.caption, color = colors.textSecondary)
                if (work.rating.count > 0) {
                    Icon(Icons.Rounded.Star, contentDescription = null, tint = colors.warning, modifier = Modifier.size(13.dp))
                    Text(InkFormatters.formatRating(work.rating), style = IgngTheme.type.caption, color = colors.warning)
                }
            }
            if (work.metadata.description.isNotBlank()) {
                Text(work.metadata.description.trim(), style = IgngTheme.type.caption, color = colors.textMuted, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Owned by a single account, filter set and first page. Old requests can only update their own instance. */
internal class WorkPages(first: List<InkWorkSummaryDto>, cursor: String?) {
    var works by mutableStateOf(first)
        private set
    var cursor by mutableStateOf(cursor)
        private set
    var loading by mutableStateOf(false)
    var failed by mutableStateOf(false)
    val buttonText get() = when {
        loading -> "加载更多中…"
        failed -> "加载失败，点此重试"
        else -> "加载更多"
    }

    fun append(items: List<InkWorkSummaryDto>, next: String?) {
        works = (works + items).associateBy { it.id }.values.toList()
        cursor = next?.takeUnless { it == cursor }
        failed = false
    }
}
