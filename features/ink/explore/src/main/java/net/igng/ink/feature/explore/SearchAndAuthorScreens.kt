package net.igng.ink.feature.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberConditionalSwrResource
import net.igng.core.data.toConditionalFetchResult
import net.igng.core.data.toKotlinResult
import net.igng.core.designsystem.IgngAmbientCanvas
import net.igng.core.designsystem.IgngAvatar
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngLoadingBlock
import net.igng.core.designsystem.IgngSearchField
import net.igng.core.designsystem.IgngSegmentedTabs
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.network.ApiResult
import net.igng.ink.common.InkWorkRow
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkCachePolicies
import net.igng.ink.core.data.InkCacheTags
import net.igng.ink.core.data.InkDiskCodecs
import net.igng.ink.core.model.InkAuthorPageDto
import net.igng.ink.core.model.InkTagsResponseDto
import net.igng.ink.core.model.InkWorkSummaryDto
import net.igng.ink.core.model.InkWorksListDto

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InkSearchScreen(
    container: InkAppContainer,
    initialType: String? = null,
    onBack: () -> Unit,
    onOpenWorkDetail: (workId: Int) -> Unit,
) {
    val stamp by container.swrCache.sessionStamp.collectAsState()
    val account by container.activeAccount.collectAsState()
    key(stamp, account?.userId) {
        SearchSession(container, initialType, onBack, onOpenWorkDetail, account?.userId, stamp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchSession(
    container: InkAppContainer,
    initialType: String?,
    onBack: () -> Unit,
    onOpenWorkDetail: (workId: Int) -> Unit,
    userId: Long?,
    stamp: String,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val history by remember(userId) { container.settingsRepository.searchHistory(userId) }.collectAsState(initial = emptyList())
    var searchEpoch by remember { mutableStateOf(0) }

    var queryText by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var typeScope by rememberSaveable(initialType) { mutableStateOf(initialType ?: "ALL") }
    var results by remember { mutableStateOf<List<InkWorkSummaryDto>>(emptyList()) }
    var nextCursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val (tagsState, _) = rememberConditionalSwrResource<InkTagsResponseDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.TAGS,
        scope = IgngCacheScope.PUBLIC,
        policy = InkCachePolicies.Tags,
        tags = setOf(InkCacheTags.TAGS),
        diskCodec = InkDiskCodecs.TAGS,
        slotKey = "ink_search_tags",
    ) { etag ->
        container.discoverRepository.listTagsConditional(ifNoneMatch = etag).toConditionalFetchResult()
    }

    fun executeSearch(term: String, scopeType: String, cursor: String? = null, forceRefresh: Boolean = false) {
        val clean = term.trim()
        if (clean.isEmpty()) return
        searchEpoch++
        val request = searchEpoch
        fun isCurrent() = request == searchEpoch && stamp == container.swrCache.sessionStamp.value
        val effectiveType = if (scopeType == "ALL") null else scopeType
        val cacheKey = InkCacheKeys.search(effectiveType, clean)
        if (cursor == null) {
            submittedQuery = clean
            loadingMore = false
            results = emptyList()
            nextCursor = null
            val peeked = if (!forceRefresh) container.swrCache.peek<InkWorksListDto>(cacheKey) else null
            if (peeked != null) {
                results = peeked.data.works
                nextCursor = peeked.data.nextCursor
                error = null
                loading = false
            } else {
                loading = true
                error = null
            }
        } else {
            loadingMore = true
        }
        scope.launch {
            if (cursor == null) {
                container.settingsRepository.recordSearchQuery(clean, userId)
                if (!isCurrent()) return@launch
                val fetched = container.swrCache.fetch(
                    key = cacheKey,
                    scope = IgngCacheScope.SESSION_AWARE,
                    policy = InkCachePolicies.Search,
                    tags = setOf(InkCacheTags.SEARCH),
                    force = forceRefresh,
                ) {
                    container.discoverRepository.listWorks(
                        type = effectiveType,
                        q = clean,
                        sortBy = "updated",
                    ).toKotlinResult()
                }
                if (!isCurrent()) return@launch
                fetched.onSuccess { data ->
                    results = data.works
                    nextCursor = data.nextCursor
                    error = null
                    container.reconcileWorksSnapshot(data.works)
                }.onFailure { err ->
                    if (results.isEmpty()) error = err.message ?: "搜索失败"
                }
            } else {
                when (
                    val res = container.discoverRepository.listWorks(
                        type = effectiveType,
                        q = clean,
                        sortBy = "updated",
                        cursor = cursor,
                    )
                ) {
                    is ApiResult.Success -> {
                        if (!isCurrent()) return@launch
                        results = (results + res.data.works).associateBy { it.id }.values.toList()
                        nextCursor = res.data.nextCursor
                        error = null
                    }
                    is ApiResult.Failure -> {
                        if (isCurrent()) error = res.error.message
                    }
                }
            }
            if (!isCurrent()) return@launch
            loading = false
            loadingMore = false
        }
    }

    LaunchedEffect(submittedQuery, typeScope) {
        if (submittedQuery.isNotBlank() && results.isEmpty() && !loading) {
            executeSearch(submittedQuery, typeScope)
        }
    }

    IgngAmbientCanvas {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            IgngTopBar(title = "搜索作品", onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IgngSearchField(
                        value = queryText,
                        onValueChange = {
                            queryText = it
                            if (it.isBlank()) {
                                searchEpoch++
                                loading = false
                                submittedQuery = ""
                                results = emptyList()
                            }
                        },
                        placeholder = "书名、简介或题材标签…",
                        onSubmit = { executeSearch(queryText, typeScope) },
                        modifier = Modifier.weight(1f),
                    )
                    IgngButton(
                        text = "搜索",
                        enabled = queryText.trim().isNotEmpty(),
                        onClick = { executeSearch(queryText, typeScope) },
                    )
                }

                IgngSegmentedTabs(
                    items = listOf("ALL", "MANUSCRIPT", "GALLERY"),
                    selected = typeScope,
                    labelOf = { code ->
                        when (code) {
                            "MANUSCRIPT" -> "小说"
                            "GALLERY" -> "漫画"
                            else -> "全部"
                        }
                    },
                    onSelect = { next ->
                        typeScope = next
                        if (submittedQuery.isNotEmpty()) executeSearch(submittedQuery, next)
                    },
                )
            }

            if (submittedQuery.isEmpty()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (history.isNotEmpty()) {
                        item(key = "history") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("最近搜索", style = IgngTheme.type.sectionTitle, color = colors.textPrimary)
                                    Text(
                                        text = "清空",
                                        style = IgngTheme.type.caption,
                                        color = colors.textMuted,
                                        modifier = Modifier.clickable {
                                            scope.launch { container.settingsRepository.clearSearchHistory(userId) }
                                        },
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    history.forEach { item ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(colors.tile)
                                                .border(0.75.dp, colors.line, RoundedCornerShape(8.dp))
                                                .clickable {
                                                    queryText = item
                                                    executeSearch(item, typeScope)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Text(item, style = IgngTheme.type.caption, color = colors.textSecondary)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val hotTags = tagsState.data?.tags.orEmpty()
                    if (hotTags.isNotEmpty()) {
                        item(key = "hot_tags") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("热门题材", style = IgngTheme.type.sectionTitle, color = colors.textPrimary)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    hotTags.take(16).forEach { tag ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(colors.accentSoft)
                                                .clickable {
                                                    queryText = tag.name
                                                    executeSearch(tag.name, typeScope)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Text("#${tag.name}", style = IgngTheme.type.caption, color = colors.accent)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                when {
                    loading -> IgngLoadingBlock()
                    !error.isNullOrBlank() && results.isEmpty() -> {
                        Box(modifier = Modifier.padding(16.dp)) {
                            IgngErrorTile(title = "搜索失败", message = error!!, onRetry = { executeSearch(submittedQuery, typeScope, forceRefresh = true) })
                        }
                    }
                    results.isEmpty() -> {
                        Box(modifier = Modifier.padding(16.dp)) {
                            IgngEmptyTile(title = "未找到「$submittedQuery」相关作品", subtitle = "换个关键词或切换「全部」分类试试。")
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 24.dp),
                        ) {
                            items(results, key = { it.id }) { work ->
                                InkWorkRow(
                                    work = work,
                                    endpoints = container.endpoints,
                                    onClick = { onOpenWorkDetail(work.id) },
                                )
                            }
                            if (!nextCursor.isNullOrBlank()) {
                                item(key = "load_more") {
                                    Box(modifier = Modifier.padding(16.dp)) {
                                        IgngButton(
                                            text = if (loadingMore) "加载更多中…" else "加载更多",
                                            style = IgngButtonStyle.Secondary,
                                            enabled = !loadingMore,
                                            onClick = { executeSearch(submittedQuery, typeScope, nextCursor) },
                                            modifier = Modifier.fillMaxWidth(),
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
}

@Composable
fun InkAuthorScreen(
    container: InkAppContainer,
    authorId: Int,
    onBack: () -> Unit,
    onOpenWorkDetail: (workId: Int) -> Unit,
    onRequireLogin: () -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val activeAccount by container.activeAccount.collectAsState()

    val (authorState, authorHandle) = rememberConditionalSwrResource<InkAuthorPageDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.authorPage(authorId),
        scope = IgngCacheScope.SESSION_AWARE,
        policy = InkCachePolicies.Author,
        tags = setOf(InkCacheTags.AUTHORS),
        diskCodec = InkDiskCodecs.authorPage(authorId),
        slotKey = "ink_author_$authorId",
    ) { etag ->
        container.discoverRepository.getAuthorPageConditional(authorId, ifNoneMatch = etag).toConditionalFetchResult()
    }

    val stamp by container.swrCache.sessionStamp.collectAsState()
    val pages = remember(stamp, authorId, authorState.data?.works, authorState.data?.nextCursor) {
        WorkPages(authorState.data?.works.orEmpty(), authorState.data?.nextCursor)
    }
    var followBusy by remember(stamp) { mutableStateOf(false) }
    var followOverride by remember(stamp, authorId) { mutableStateOf<Boolean?>(null) }
    var followersDelta by remember(stamp, authorId) { mutableStateOf(0) }

    LaunchedEffect(authorState.data) {
        authorState.data?.works?.let { container.reconcileWorksSnapshot(it) }
        followOverride = null
        followersDelta = 0
    }

    IgngAmbientCanvas {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            IgngTopBar(title = authorState.data?.author?.displayName ?: "作者主页", onBack = onBack)

            when {
                authorState.isInitialLoading -> IgngLoadingBlock()
                authorState.error != null && authorState.data == null -> {
                    Box(modifier = Modifier.padding(16.dp)) {
                        IgngErrorTile(
                            title = "作者信息加载失败",
                            message = authorState.error ?: "网络异常",
                            onRetry = { authorHandle.refresh() },
                        )
                    }
                }
                else -> {
                    val data = authorState.data ?: return@Column
                    val isFollowing = followOverride ?: data.following
                    val followerCount = (data.followers + followersDelta).coerceAtLeast(0)
                    val isSelf = activeAccount?.userId == authorId.toLong()

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        item(key = "author_head") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.tile)
                                    .border(0.75.dp, colors.line, RoundedCornerShape(14.dp))
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                IgngAvatar(
                                    name = data.author.displayName,
                                    avatarUrl = data.author.avatarUrl,
                                    size = 52.dp,
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(data.author.displayName, style = IgngTheme.type.sectionTitle, color = colors.textPrimary)
                                    Text(
                                        text = "${pages.works.size} 部可见作品 · $followerCount 人关注",
                                        style = IgngTheme.type.caption,
                                        color = colors.textSecondary,
                                    )
                                }
                                if (!isSelf) {
                                    IgngButton(
                                        text = if (isFollowing) "已关注" else "关注",
                                        style = if (isFollowing) IgngButtonStyle.Secondary else IgngButtonStyle.Primary,
                                        enabled = !followBusy,
                                        onClick = {
                                            if (activeAccount == null) {
                                                onRequireLogin()
                                            } else {
                                                scope.launch {
                                                    followBusy = true
                                                    val next = !isFollowing
                                                    if (container.discoverRepository.toggleFollowAuthor(authorId, next) is ApiResult.Success) {
                                                        followOverride = next
                                                        followersDelta += if (next) 1 else -1
                                                    }
                                                    followBusy = false
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        if (pages.works.isEmpty()) {
                            item(key = "no_works") {
                                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    IgngEmptyTile(title = "暂无可见作品", subtitle = "当前没有可浏览的作品。")
                                }
                            }
                        } else {
                            items(pages.works, key = { it.id }) { work ->
                                InkWorkRow(
                                    work = work,
                                    endpoints = container.endpoints,
                                    onClick = { onOpenWorkDetail(work.id) },
                                )
                            }
                        }
                        val cursor = pages.cursor
                        if (!cursor.isNullOrBlank()) {
                            item(key = "more_by_author") {
                                IgngButton(
                                    text = pages.buttonText,
                                    style = IgngButtonStyle.Secondary,
                                    enabled = !pages.loading,
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    onClick = {
                                        pages.loading = true
                                        scope.launch {
                                            when (val response = container.discoverRepository.getAuthorPage(authorId, cursor = cursor)) {
                                                is ApiResult.Success -> pages.append(response.data.works, response.data.nextCursor)
                                                is ApiResult.Failure -> pages.failed = true
                                            }
                                            pages.loading = false
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
