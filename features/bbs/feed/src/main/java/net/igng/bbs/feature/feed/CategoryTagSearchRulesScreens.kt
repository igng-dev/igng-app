package net.igng.bbs.feature.feed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.igng.bbs.common.BbsPostRow
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.data.BbsCacheKeys
import net.igng.bbs.core.data.BbsCachePolicies
import net.igng.bbs.core.data.BbsCacheTags
import net.igng.bbs.core.data.BbsDiskCodecs
import net.igng.bbs.core.model.BbsFormatters
import net.igng.bbs.core.model.BbsRulesDto
import net.igng.bbs.core.model.ListWrapperDto
import net.igng.bbs.core.model.PaginatedResponseDto
import net.igng.bbs.core.model.PostSummaryDto
import net.igng.bbs.core.model.SearchResponseDto
import net.igng.bbs.core.model.TagStatDto
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberScreenHolder
import net.igng.core.data.rememberSwrResource
import net.igng.core.data.toKotlinResult
import net.igng.core.designsystem.IgngAvatar
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngContentWidths
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngGroupedListItem
import net.igng.core.designsystem.IgngGroupedSection
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngPullToRefreshBox
import net.igng.core.designsystem.IgngSearchField
import net.igng.core.designsystem.IgngSectionHeader
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.designsystem.igngContentWidth
import net.igng.core.designsystem.igngGroupedPosition
import net.igng.core.designsystem.rememberIgngPageContentPadding
import net.igng.core.network.ApiResult

@Composable
fun CategoryFeedScreen(
    container: BbsAppContainer,
    categorySlug: String,
    categoryTitle: String,
    onBack: () -> Unit,
    onOpenPost: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onOpenTag: (String) -> Unit,
) {
    FilteredPostListScreen(
        container = container,
        title = BbsFormatters.categoryDisplayName(categorySlug, categoryTitle),
        subtitle = "分区文章",
        categorySlug = categorySlug,
        tag = null,
        onBack = onBack,
        onOpenPost = onOpenPost,
        onOpenUser = onOpenUser,
        onOpenTag = onOpenTag,
    )
}

@Composable
fun TagFeedScreen(
    container: BbsAppContainer,
    tag: String,
    onBack: () -> Unit,
    onOpenPost: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onOpenTag: (String) -> Unit,
) {
    FilteredPostListScreen(
        container = container,
        title = BbsFormatters.tagDisplayLabel(tag),
        subtitle = "标签聚合",
        categorySlug = null,
        tag = tag,
        onBack = onBack,
        onOpenPost = onOpenPost,
        onOpenUser = onOpenUser,
        onOpenTag = onOpenTag,
    )
}

private class FilteredFeedUiHolder {
    var extraKey by mutableStateOf("")
    var extraPosts by mutableStateOf<List<PostSummaryDto>>(emptyList())
    var loadedPage by mutableIntStateOf(1)
    var extraTotalPages by mutableIntStateOf(1)

    fun resetPagination(key: String) {
        extraKey = key
        extraPosts = emptyList()
        loadedPage = 1
        extraTotalPages = 1
    }
}

@Composable
private fun FilteredPostListScreen(
    container: BbsAppContainer,
    title: String,
    subtitle: String,
    categorySlug: String?,
    tag: String?,
    onBack: () -> Unit,
    onOpenPost: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onOpenTag: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val holderKey = "bbs_filtered_${categorySlug.orEmpty()}_${tag.orEmpty()}"
    // The UI holder and the SWR handle below share one entry-scoped registry.
    val holder = rememberScreenHolder("${holderKey}_ui") { FilteredFeedUiHolder() }
    var sort by rememberSaveable(holderKey) { mutableStateOf("latest") }

    val cacheKey = if (categorySlug != null) {
        BbsCacheKeys.feed(categorySlug, sort)
    } else {
        BbsCacheKeys.tagFeed(tag.orEmpty(), sort)
    }

    val (feedState, feedHandle) = rememberSwrResource<PaginatedResponseDto<PostSummaryDto>>(
        cache = container.swrCache,
        cacheKey = cacheKey,
        scope = IgngCacheScope.SESSION_AWARE,
        policy = BbsCachePolicies.Standard,
        tags = setOf(BbsCacheTags.FEED, BbsCacheTags.POST_LISTS),
        slotKey = holderKey,
    ) {
        container.feedRepository.listPosts(
            page = 1,
            pageSize = 20,
            sort = sort,
            category = categorySlug,
            tag = tag,
        ).toKotlinResult()
    }

    val page1Posts = feedState.data?.data.orEmpty()
    val extraPosts = if (holder.extraKey == cacheKey) holder.extraPosts else emptyList()
    val posts = remember(page1Posts, extraPosts) {
        if (extraPosts.isEmpty()) {
            page1Posts
        } else {
            val seen = page1Posts.mapTo(HashSet(page1Posts.size)) { it.id }
            page1Posts + extraPosts.filterNot { it.id in seen }
        }
    }
    val page = if (holder.extraKey == cacheKey && holder.loadedPage > 1) {
        holder.loadedPage
    } else {
        feedState.data?.pagination?.page ?: 1
    }
    val totalPages = if (holder.extraKey == cacheKey && holder.loadedPage > 1) {
        holder.extraTotalPages.coerceAtLeast(feedState.data?.pagination?.totalPages ?: 1)
    } else {
        (feedState.data?.pagination?.totalPages ?: 1).coerceAtLeast(1)
    }

    var loadingMore by remember(cacheKey) { mutableStateOf(false) }

    suspend fun loadMore() {
        if (loadingMore || page >= totalPages) return
        val targetKey = cacheKey
        loadingMore = true
        when (
            val res = container.feedRepository.listPosts(
                page = page + 1,
                pageSize = 20,
                sort = sort,
                category = categorySlug,
                tag = tag,
            )
        ) {
            is ApiResult.Success -> {
                if (cacheKey == targetKey) {
                    val existing = if (holder.extraKey == targetKey) holder.extraPosts else emptyList()
                    val seen = HashSet<String>(page1Posts.size + existing.size)
                    page1Posts.forEach { seen.add(it.id) }
                    existing.forEach { seen.add(it.id) }
                    holder.extraKey = targetKey
                    holder.extraPosts = existing + res.data.data.filterNot { it.id in seen }
                    holder.loadedPage = res.data.pagination.page
                    holder.extraTotalPages = res.data.pagination.totalPages.coerceAtLeast(1)
                }
            }
            is ApiResult.Failure -> Unit
        }
        loadingMore = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding(),
    ) {
        IgngTopBar(
            title = title,
            subtitle = subtitle,
            onBack = onBack,
            actions = {
                IgngTagChip(text = "最新", selected = sort == "latest", onClick = { sort = "latest" })
                Spacer(Modifier.width(4.dp))
                IgngTagChip(text = "热门", selected = sort == "hot", onClick = { sort = "hot" })
            },
        )
        IgngPullToRefreshBox(
            isRefreshing = feedState.isUserRefreshing,
            isRevalidating = feedState.isRevalidating,
            onRefresh = {
                holder.resetPagination(cacheKey)
                feedHandle.refresh()
            },
            modifier = Modifier.weight(1f),
        ) {
            when {
                feedState.isInitialLoading && posts.isEmpty() -> IgngLoadingCenter(loading = true)
                feedState.error != null && posts.isEmpty() -> Box(Modifier.padding(16.dp)) {
                    IgngErrorTile(message = feedState.error!!, onRetry = { feedHandle.refresh() })
                }
                posts.isEmpty() -> Box(Modifier.padding(16.dp)) {
                    IgngEmptyTile(title = "暂无相关文章", subtitle = "这里暂时还没有符合条件的内容。")
                }
                else -> {
                    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    LazyColumn(
                        contentPadding = PaddingValues(top = 10.dp, bottom = navBottom + 24.dp),
                    ) {
                        itemsIndexed(posts, key = { _, p -> p.id }) { idx, post ->
                            IgngGroupedListItem(
                                position = igngGroupedPosition(idx, posts.size),
                                modifier = Modifier.padding(horizontal = 16.dp),
                            ) {
                                BbsPostRow(
                                    post = post,
                                    modifier = Modifier.postSelection(post.id),
                                    onClick = { onOpenPost(post.id) },
                                    onAuthorClick = post.author?.id?.let { uid -> { onOpenUser(uid) } },
                                    onTagClick = onOpenTag,
                                    showCategory = categorySlug == null,
                                    showDivider = idx < posts.lastIndex,
                                )
                            }
                        }
                        if (page < totalPages) {
                            item(key = "load_more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    IgngButton(
                                        text = if (loadingMore) "加载中…" else "加载更多",
                                        style = IgngButtonStyle.Secondary,
                                        compact = true,
                                        loading = loadingMore,
                                        onClick = { scope.launch { loadMore() } },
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

private class SearchUiHolder {
    val resultState = mutableStateOf<SearchResponseDto?>(null)
    val errorState = mutableStateOf<String?>(null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    container: BbsAppContainer,
    onBack: () -> Unit,
    onOpenPost: (String) -> Unit,
    onOpenColumn: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onOpenTag: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val holder = rememberScreenHolder("bbs_search_ui") { SearchUiHolder() }
    var query by rememberSaveable { mutableStateOf("") }
    var result by holder.resultState
    var searching by remember { mutableStateOf(false) }
    var error by holder.errorState

    val (tagsState, _) = rememberSwrResource<ListWrapperDto<TagStatDto>>(
        cache = container.swrCache,
        cacheKey = BbsCacheKeys.TAGS,
        scope = IgngCacheScope.PUBLIC,
        policy = BbsCachePolicies.Static,
        tags = setOf(BbsCacheTags.TAGS),
        diskCodec = BbsDiskCodecs.TAGS,
        slotKey = "bbs_search_tags",
    ) {
        container.feedRepository.listTags(30).toKotlinResult()
    }
    val hotTags = tagsState.data?.data.orEmpty()

    fun executeSearch(input: String) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return
        // Direct jump if user enters post numeric ID or igngbbs.net/post/<id>
        val directId = Regex("^(?:post_)?(\\d+)$").matchEntire(trimmed)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("igngbbs\\.net/post/(\\d+)", RegexOption.IGNORE_CASE).find(trimmed)?.groupValues?.get(1)?.toIntOrNull()
        if (directId != null && trimmed.length <= 64) {
            onOpenPost(net.igng.bbs.core.model.BbsV1Id.post(directId))
            return
        }
        scope.launch {
            searching = true
            error = null
            when (val res = container.feedRepository.search(trimmed)) {
                is ApiResult.Success -> result = res.data
                is ApiResult.Failure -> error = res.error.message
            }
            searching = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = colors.textPrimary)
            }
            IgngSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "关键词 / 文章编号 / igngbbs 链接",
                onSubmit = { executeSearch(query) },
                onClear = { query = ""; result = null; error = null },
                modifier = Modifier.weight(1f),
            )
            IgngButton(
                text = "搜索",
                style = IgngButtonStyle.Primary,
                compact = true,
                onClick = { executeSearch(query) },
            )
        }

        when {
            searching -> IgngLoadingCenter(loading = true)
            error != null -> Box(Modifier.padding(16.dp)) {
                IgngErrorTile(message = error!!, onRetry = { executeSearch(query) })
            }
            result == null -> LazyColumn(
                contentPadding = rememberIgngPageContentPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    IgngTile {
                        Text("热门标签", style = IgngTheme.type.sectionTitle, color = colors.textPrimary)
                        Spacer(Modifier.height(10.dp))
                        if (hotTags.isEmpty()) {
                            Text("输入关键词开始搜索文章、专栏或作者。", style = IgngTheme.type.caption, color = colors.textSecondary)
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                hotTags.forEach { tag ->
                                    IgngTagChip(
                                        text = "${BbsFormatters.tagDisplayLabel(tag.name)} (${tag.count})",
                                        onClick = { onOpenTag(tag.name) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                val res = result!!
                LazyColumn(
                    contentPadding = rememberIgngPageContentPadding(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (res.users.isNotEmpty()) {
                        item(key = "users_group") {
                            IgngGroupedSection(title = "相关用户") {
                                res.users.forEachIndexed { idx, user ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        IgngAvatar(
                                            avatarUrl = user.avatarUrl,
                                            displayName = user.displayName,
                                            size = 34.dp,
                                            onClick = { onOpenUser(user.id) },
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(user.displayName, style = IgngTheme.type.bodyMedium, color = colors.textPrimary)
                                            Text("@${user.username}", style = IgngTheme.type.meta, color = colors.textMuted)
                                        }
                                        IgngButton(
                                            text = "主页",
                                            style = IgngButtonStyle.Secondary,
                                            compact = true,
                                            onClick = { onOpenUser(user.id) },
                                        )
                                    }
                                    if (idx < res.users.lastIndex) {
                                        IgngHairlineDivider(startIndent = 60.dp, endIndent = 16.dp)
                                    }
                                }
                            }
                        }
                    }
                    if (res.columns.isNotEmpty()) {
                        item(key = "columns_group") {
                            IgngGroupedSection(title = "相关专栏") {
                                res.columns.forEachIndexed { idx, col ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(col.name, style = IgngTheme.type.bodyMedium, color = colors.textPrimary, modifier = Modifier.weight(1f))
                                            Spacer(Modifier.width(8.dp))
                                            IgngButton(
                                                text = "进入",
                                                style = IgngButtonStyle.Ghost,
                                                compact = true,
                                                onClick = { onOpenColumn(col.id) },
                                            )
                                        }
                                        col.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                            Spacer(Modifier.height(3.dp))
                                            Text(desc, style = IgngTheme.type.caption, color = colors.textSecondary, maxLines = 2)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text("${col.postCount} 篇文章 · ${col.memberCount} 位成员", style = IgngTheme.type.meta, color = colors.textMuted)
                                    }
                                    if (idx < res.columns.lastIndex) {
                                        IgngHairlineDivider(startIndent = 16.dp, endIndent = 16.dp)
                                    }
                                }
                            }
                        }
                    }
                    if (res.data.isEmpty()) {
                        item { IgngSectionHeader(title = "相关文章（${res.pagination.total}）") }
                        item {
                            IgngEmptyTile(title = "没有匹配的文章", subtitle = "试试更换关键词，或直接输入文章编号跳转。")
                        }
                    } else {
                        item(key = "posts_group") {
                            IgngGroupedSection(title = "相关文章（${res.pagination.total}）") {
                                res.data.forEachIndexed { idx, post ->
                                    BbsPostRow(
                                        post = post,
                                        modifier = Modifier.postSelection(post.id),
                                        onClick = { onOpenPost(post.id) },
                                        onAuthorClick = post.author?.id?.let { uid -> { onOpenUser(uid) } },
                                        onTagClick = onOpenTag,
                                        showDivider = idx < res.data.lastIndex,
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

private class RulesUiHolder {
    val expandedClauseState = mutableStateOf<String?>(null)
}

@Composable
fun RulesScreen(
    container: BbsAppContainer,
    onBack: () -> Unit,
) {
    val colors = IgngTheme.colors
    val holder = rememberScreenHolder("bbs_rules_ui") { RulesUiHolder() }
    var expandedClause by holder.expandedClauseState

    val (rulesState, rulesHandle) = rememberSwrResource<BbsRulesDto>(
        cache = container.swrCache,
        cacheKey = BbsCacheKeys.RULES,
        scope = IgngCacheScope.PUBLIC,
        policy = BbsCachePolicies.Rules,
        tags = setOf(BbsCacheTags.RULES),
        diskCodec = BbsDiskCodecs.RULES,
        slotKey = "bbs_rules_slot",
    ) {
        container.feedRepository.fetchRules().toKotlinResult()
    }
    val rules = rulesState.data

    Column(
        modifier = Modifier
            .igngContentWidth(IgngContentWidths.Reading)
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding(),
    ) {
        IgngTopBar(
            title = "社区规范与申诉准则",
            subtitle = rules?.let { "版本 ${it.version} · 更新于 ${it.updatedAt}" },
            onBack = onBack,
        )
        IgngPullToRefreshBox(
            isRefreshing = rulesState.isUserRefreshing,
            isRevalidating = rulesState.isRevalidating,
            onRefresh = { rulesHandle.refresh() },
            modifier = Modifier.weight(1f),
        ) {
            when {
                rulesState.isInitialLoading && rules == null -> IgngLoadingCenter(loading = true)
                rulesState.error != null && rules == null -> Box(Modifier.padding(16.dp)) {
                    IgngErrorTile(message = rulesState.error!!, onRetry = { rulesHandle.refresh() })
                }
                rules != null -> {
                    LazyColumn(
                        contentPadding = rememberIgngPageContentPadding(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (rules.principles.isNotEmpty()) {
                            item {
                                IgngTile {
                                    Text("基本原则", style = IgngTheme.type.sectionTitle, color = colors.textPrimary)
                                    Spacer(Modifier.height(8.dp))
                                    rules.principles.forEach { p ->
                                        Text(p.title, style = IgngTheme.type.bodyMedium, color = colors.accent)
                                        Text(p.text, style = IgngTheme.type.caption, color = colors.textSecondary)
                                        Spacer(Modifier.height(8.dp))
                                    }
                                }
                            }
                        }
                        item { IgngSectionHeader(title = "细则条款（${rules.clauses.size}）") }
                        items(rules.clauses, key = { it.code }) { clause ->
                            val isOpen = expandedClause == clause.code
                            IgngTile(onClick = { expandedClause = if (isOpen) null else clause.code }) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "${clause.code} · ${clause.title}",
                                        style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.textPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IgngBadge(
                                        text = "S${clause.severity}",
                                        tone = if (clause.severity >= 3) IgngBadgeTone.Danger else if (clause.severity == 2) IgngBadgeTone.Warning else IgngBadgeTone.Neutral,
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(clause.description, style = IgngTheme.type.caption, color = colors.textSecondary)
                                val ruleIntensity = IgngTheme.motionIntensity
                                AnimatedVisibility(
                                    visible = isOpen,
                                    enter = androidx.compose.animation.expandVertically(net.igng.core.designsystem.IgngMotion.standardSpring(ruleIntensity)) +
                                        androidx.compose.animation.fadeIn(net.igng.core.designsystem.IgngMotion.microTween(ruleIntensity)),
                                    exit = androidx.compose.animation.shrinkVertically(net.igng.core.designsystem.IgngMotion.standardSpring(ruleIntensity)) +
                                        androidx.compose.animation.fadeOut(net.igng.core.designsystem.IgngMotion.microTween(ruleIntensity)),
                                ) {
                                    Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (clause.elements.isNotEmpty()) {
                                            Text("构成要件", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.textPrimary)
                                            clause.elements.forEach { e ->
                                                Text("• $e", style = IgngTheme.type.caption, color = colors.textSecondary)
                                            }
                                        }
                                        if (clause.excludes.isNotEmpty()) {
                                            Text("例外情形", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.success)
                                            clause.excludes.forEach { e ->
                                                Text("• $e", style = IgngTheme.type.caption, color = colors.textSecondary)
                                            }
                                        }
                                        if (clause.examples.violate.isNotEmpty()) {
                                            Text("违规示例", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.danger)
                                            clause.examples.violate.forEach { ex ->
                                                Text("× $ex", style = IgngTheme.type.caption, color = colors.textSecondary)
                                            }
                                        }
                                        if (clause.examples.allow.isNotEmpty()) {
                                            Text("允许示例", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.success)
                                            clause.examples.allow.forEach { ex ->
                                                Text("✓ $ex", style = IgngTheme.type.caption, color = colors.textSecondary)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (rules.appeal.isNotEmpty()) {
                            item {
                                IgngTile(soft = true) {
                                    Text("申诉与复核机制", style = IgngTheme.type.sectionTitle, color = colors.textPrimary)
                                    Spacer(Modifier.height(8.dp))
                                    rules.appeal.forEach { item ->
                                        Text(item.title, style = IgngTheme.type.bodyMedium, color = colors.accent)
                                        Text(item.text, style = IgngTheme.type.caption, color = colors.textSecondary)
                                        Spacer(Modifier.height(6.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
