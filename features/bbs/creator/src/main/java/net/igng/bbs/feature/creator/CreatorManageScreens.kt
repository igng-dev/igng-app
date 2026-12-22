package net.igng.bbs.feature.creator

import android.net.Uri
import net.igng.core.designsystem.IgngContentWidths
import net.igng.core.designsystem.igngContentWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.igng.bbs.common.BbsRiskMeterCard
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.data.BbsCacheKeys
import net.igng.bbs.core.data.BbsCachePolicies
import net.igng.bbs.core.data.BbsCacheTags
import net.igng.bbs.core.data.CreateAppealRequest
import net.igng.bbs.core.data.CreateCreatorColumnRequest
import net.igng.bbs.core.data.CreatorColumnActionRequest
import net.igng.bbs.core.data.CreatorColumnDetailDto
import net.igng.bbs.core.model.BbsFormatters
import net.igng.bbs.core.model.ColumnEventDto
import net.igng.bbs.core.model.ColumnSummaryDto
import net.igng.bbs.core.model.ListWrapperDto
import net.igng.bbs.core.model.PaginatedResponseDto
import net.igng.bbs.core.model.PostAnalyticsDto
import net.igng.bbs.core.model.PostSummaryDto
import net.igng.bbs.core.model.PostVersionDto
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberScreenHolder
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
import net.igng.core.designsystem.IgngGroupedSection
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngHorizontalBarList
import net.igng.core.designsystem.IgngInfoBanner
import net.igng.core.designsystem.IgngLineChart
import net.igng.core.designsystem.IgngListRow
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngPrimaryButton
import net.igng.core.designsystem.IgngPullToRefreshBox
import net.igng.core.designsystem.IgngSecondaryButton
import net.igng.core.designsystem.IgngSectionHeader
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.designsystem.copyTextToClipboard
import net.igng.core.designsystem.rememberIgngPageContentPadding
import net.igng.core.network.ApiResult

private class CreatorPostsUiHolder {
    val filterState = mutableStateOf("all")
}

@Composable
fun CreatorPostsScreen(
    container: BbsAppContainer,
    onBack: () -> Unit,
    onNewArticle: () -> Unit,
    onEditPost: (String) -> Unit,
    onOpenPost: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val holder = rememberScreenHolder("bbs_creator_posts_ui") { CreatorPostsUiHolder() }
    var filter by holder.filterState
    val context = LocalContext.current
    val bootstrap by container.bootstrap.collectAsState()
    var menu by remember { mutableStateOf<PostSummaryDto?>(null) }
    var mode by remember { mutableStateOf("") }
    var targets by remember { mutableStateOf<List<PostSummaryDto>>(emptyList()) }
    var checked by remember(filter) { mutableStateOf(setOf<String>()) }
    var search by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var showFilters by remember { mutableStateOf(false) }
    var page by remember(filter, search, tag, category) { mutableStateOf(1) }

    var calendar by remember { mutableStateOf(false) }
    var day by remember(filter) { mutableStateOf<java.time.LocalDate?>(null) }
    var comparison by remember { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf<PostSummaryDto?>(null) }

    fun open(action: String, items: List<PostSummaryDto>) {
        menu = null
        mode = action
        targets = items
    }

    var settled by remember { mutableStateOf(Pair("", "")) }
    LaunchedEffect(search, tag) {
        if (search.isNotBlank() || tag.isNotBlank()) delay(350)
        settled = Pair(search.trim(), tag.trim())
    }
    val queryKey = listOf(filter, category, settled.first, settled.second).joinToString("|") { Uri.encode(it.orEmpty()) }
    LaunchedEffect(queryKey, calendar) { page = 1; checked = emptySet(); day = null }
    LaunchedEffect(undo) { if (undo != null) { delay(8000); undo = null } }

    val (postsState, postsHandle) = rememberSwrResource<PaginatedResponseDto<PostSummaryDto>>(
        cache = container.swrCache,
        cacheKey = BbsCacheKeys.creatorPosts("$queryKey:$page:$calendar"),
        scope = IgngCacheScope.USER_ONLY,
        policy = BbsCachePolicies.Standard,
        tags = setOf(BbsCacheTags.CREATOR),
        slotKey = "bbs_creator_posts_slot",
    ) {
        suspend fun fetchPage(index: Int) = container.creatorRepository.listPosts(
            filter = filter,
            pageSize = 30,
            page = index,
            categoryId = category,
            query = settled.first.ifBlank { null },
            tag = settled.second.ifBlank { null },
        ).toKotlinResult()
        fetchPage(page).mapCatching { first ->
            if (!calendar || filter != "scheduled") {
                first
            } else {
                val rows = first.data.toMutableList()
                for (index in 2..first.pagination.totalPages) {
                    rows.addAll(fetchPage(index).getOrThrow().data)
                }
                first.copy(data = rows.distinctBy { it.id })
            }
        }
    }

    val (invitesState, invitesHandle) = rememberSwrResource<net.igng.bbs.core.model.CreatorInvitesDto>(
        cache = container.swrCache,
        cacheKey = BbsCacheKeys.CREATOR_INVITES,
        scope = IgngCacheScope.USER_ONLY,
        policy = BbsCachePolicies.Standard,
        tags = setOf(BbsCacheTags.CREATOR),
        slotKey = "bbs_creator_invites_slot",
    ) {
        container.creatorRepository.listInvites().toKotlinResult()
    }

    val schedulingEnabled = bootstrap?.articleSchedulingEnabled == true
    val posts = postsState.data?.data.orEmpty()
    val selected = posts.filter { it.id in checked }
    val displayed = posts.filter {
        filter != "scheduled" || !calendar || day == null || parsePlan(it.scheduledAt)?.toLocalDate() == day
    }

    val invites = invitesState.data
    var notice by remember { mutableStateOf<String?>(null) }

    var analyticsData by remember { mutableStateOf<PostAnalyticsDto?>(null) }
    var versionsPostId by remember { mutableStateOf<String?>(null) }
    var versionsList by remember { mutableStateOf<List<PostVersionDto>>(emptyList()) }
    var inviteTargetPost by remember { mutableStateOf<PostSummaryDto?>(null) }

    fun reloadSilently() {
        postsHandle.silentRefresh()
        invitesHandle.silentRefresh()
    }

    Column(
        modifier = Modifier
            .igngContentWidth(IgngContentWidths.Feed)
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding(),
    ) {
        IgngTopBar(
            title = "文章管理",
            onBack = onBack,
            actions = {
                IgngButton(
                    text = "写文章",
                    icon = Icons.Rounded.Add,
                    style = IgngButtonStyle.Primary,
                    compact = true,
                    onClick = onNewArticle,
                )
            },
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                listOf(
                    "all" to "全部",
                    "scheduled" to "定时发布",
                    "trash" to "回收站",
                    "published" to "已发布",
                    "draft" to "草稿",
                    "pending" to "审核中",
                    "rejected" to "未通过",
                    "collab" to "参与协作",
                ).filter { schedulingEnabled || it.first != "scheduled" },
                key = { it.first },
            ) { (k, label) ->
                IgngTagChip(text = label, selected = filter == k, onClick = { filter = k })
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                IgngTagChip(
                    text = if (showFilters) "收起筛选" else "筛选",
                    selected = showFilters,
                    onClick = { showFilters = !showFilters },
                )
            }
            if (filter == "scheduled") {
                item { IgngTagChip("日历视图", selected = calendar, onClick = { calendar = !calendar }) }
            }
            if (filter != "collab") {
                item {
                    IgngTagChip(
                        text = if (checked.isEmpty()) "多选" else "取消多选（${checked.size}）",
                        selected = checked.isNotEmpty(),
                        onClick = {
                            checked = if (checked.isEmpty()) {
                                displayed.filter { it.isOwner }.map { it.id }.toSet()
                            } else {
                                emptySet()
                            }
                        },
                    )
                }
            }
            if (selected.isNotEmpty()) {
                if (filter == "trash") {
                    item { IgngTagChip("批量恢复", tone = IgngTone.ACCENT, onClick = { open("restore", selected) }) }
                } else {
                    item { IgngTagChip("批量设置", tone = IgngTone.ACCENT, onClick = { open("batch", selected) }) }
                    item { IgngTagChip("移入回收站", tone = IgngTone.DANGER, onClick = { open("trash", selected) }) }
                }
            }
        }
        if (showFilters) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("标题") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = tag,
                    onValueChange = { tag = it },
                    label = { Text("标签") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { IgngTagChip("全部分类", selected = category == null, onClick = { category = null }) }
                items(bootstrap?.categories.orEmpty(), key = { it.id }) { c ->
                    IgngTagChip(
                        text = BbsFormatters.categoryDisplayName(c),
                        selected = category == c.id,
                        onClick = { category = c.id },
                    )
                }
            }
        }

        IgngPullToRefreshBox(
            isRefreshing = postsState.isUserRefreshing,
            isRevalidating = postsState.isRevalidating || invitesState.isRevalidating,
            onRefresh = {
                postsHandle.refresh()
                invitesHandle.silentRefresh()
            },
            modifier = Modifier.weight(1f),
        ) {
            when {
                postsState.isInitialLoading && posts.isEmpty() -> IgngLoadingCenter(loading = true)
                postsState.error != null && posts.isEmpty() -> Box(Modifier.padding(16.dp)) {
                    IgngErrorTile(message = postsState.error!!, onRetry = { postsHandle.refresh() })
                }
                else -> LazyColumn(
                    contentPadding = rememberIgngPageContentPadding(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    notice?.let { msg -> item { IgngInfoBanner("提示", msg, IgngTone.ACCENT) } }

                    val pendingReceived = invites?.received?.filter { it.status == "pending" }.orEmpty()
                    if (pendingReceived.isNotEmpty()) {
                        item { IgngSectionHeader(title = "收到的协作邀请（${pendingReceived.size}）") }
                        items(pendingReceived, key = { it.id }) { inv ->
                            IgngTile(modifier = Modifier.fillMaxWidth(), soft = true) {
                                Text(
                                    text = "《${inv.postTitle}》 · ${inv.roleTitle}",
                                    style = IgngTheme.type.bodyMedium,
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = "来自 ${inv.counterparty?.displayName ?: "作者"} · 权限：${if (inv.permission == "edit") "编辑协作" else "仅署名致谢"}",
                                    style = IgngTheme.type.caption,
                                    color = colors.textSecondary,
                                )
                                inv.message?.takeIf { it.isNotBlank() }?.let { msg ->
                                    Spacer(Modifier.height(4.dp))
                                    Text("附言：$msg", style = IgngTheme.type.caption, color = colors.textMuted)
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    IgngButton(
                                        text = "拒绝",
                                        style = IgngButtonStyle.Danger,
                                        compact = true,
                                        onClick = {
                                            scope.launch {
                                                when (val r = container.creatorRepository.respondInvite(inv.id, "reject")) {
                                                    is ApiResult.Success -> {
                                                        notice = "已拒绝邀请"
                                                        reloadSilently()
                                                    }
                                                    is ApiResult.Failure -> notice = r.error.message
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    IgngButton(
                                        text = "接受邀请",
                                        style = IgngButtonStyle.Primary,
                                        compact = true,
                                        onClick = {
                                            scope.launch {
                                                when (val r = container.creatorRepository.respondInvite(inv.id, "accept")) {
                                                    is ApiResult.Success -> {
                                                        notice = "已接受协作邀请"
                                                        reloadSilently()
                                                    }
                                                    is ApiResult.Failure -> notice = r.error.message
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1.3f),
                                    )
                                }
                            }
                        }
                    }

                    undo?.let { row ->
                        item {
                            IgngInfoBanner(
                                title = "已移入回收站",
                                message = "《${row.title}》可在 30 天内恢复。",
                                tone = IgngTone.WARNING,
                                actionLabel = "撤销删除",
                                onAction = {
                                    open("restore", listOf(row))
                                    undo = null
                                },
                            )
                        }
                    }

                    if (calendar && filter == "scheduled") {
                        item {
                            ArticleCalendar(
                                dates = posts.mapNotNull { parsePlan(it.scheduledAt)?.toLocalDate() },
                                selected = day,
                            ) { day = it }
                        }
                    }

                    if (posts.isEmpty()) {
                        item {
                            IgngEmptyTile(
                                title = "该分类下暂无文章",
                                subtitle = "点击右上角即可开始写作。",
                                actionLabel = "写文章",
                                onAction = onNewArticle,
                            )
                        }
                    } else {
                        items(displayed, key = { it.id }) { post ->
                            fun toggle() {
                                checked = if (post.id in checked) checked - post.id else checked + post.id
                            }
                            IgngTile(
                                soft = post.id in checked,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onLongClick = { if (post.isOwner) toggle() },
                                        onClick = {
                                            if (checked.isNotEmpty() && post.isOwner) {
                                                toggle()
                                            } else if (filter != "trash") {
                                                menu = post
                                            }
                                        },
                                    ),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = post.title,
                                        style = IgngTheme.type.cardTitle,
                                        color = colors.textPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IgngBadge(
                                        text = BbsFormatters.postStatusLabel(post.status, post.banStatus, post.moderationStatus),
                                        tone = when (post.moderationStatus) {
                                            "pending" -> IgngBadgeTone.Warning
                                            "rejected" -> IgngBadgeTone.Danger
                                            else -> IgngBadgeTone.Neutral
                                        },
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "${BbsFormatters.compactCount(post.views)} 阅读 · ${post.likeCount} 赞 · ${post.commentCount} 评论 · ${BbsFormatters.relativeTime(post.updatedAt)}",
                                    style = IgngTheme.type.meta,
                                    color = colors.textMuted,
                                )
                                post.rejectionReason?.takeIf { it.isNotBlank() }?.let { reason ->
                                    Spacer(Modifier.height(4.dp))
                                    Text("审核意见：$reason", style = IgngTheme.type.caption, color = colors.danger)
                                }
                                post.scheduleState?.let { state ->
                                    val label = mapOf(
                                        "review" to "定时待审",
                                        "ready" to "等待发布",
                                        "missed" to "已错过",
                                        "failed" to "发布失败",
                                        "rejected" to "审核退回",
                                    )[state].orEmpty()
                                    Spacer(Modifier.height(4.dp))
                                    Text("$label · ${planText(post.scheduledAt)}", style = IgngTheme.type.caption, color = colors.accent)
                                }
                                post.deletedAt?.let { deleted ->
                                    Spacer(Modifier.height(4.dp))
                                    Text("删除于 ${planText(deleted)} · 保留 30 天", style = IgngTheme.type.caption, color = colors.textSecondary)
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (checked.isNotEmpty() && post.isOwner) {
                                        IgngButton(
                                            text = if (post.id in checked) "已选中" else "选择",
                                            style = if (post.id in checked) IgngButtonStyle.Primary else IgngButtonStyle.Secondary,
                                            compact = true,
                                            onClick = { toggle() },
                                        )
                                    } else if (filter == "trash") {
                                        IgngButton(
                                            text = "恢复到草稿",
                                            icon = Icons.Rounded.RestoreFromTrash,
                                            style = IgngButtonStyle.Secondary,
                                            compact = true,
                                            onClick = { open("restore", listOf(post)) },
                                        )
                                        IgngButton(
                                            text = "永久删除",
                                            icon = Icons.Rounded.DeleteOutline,
                                            style = IgngButtonStyle.Danger,
                                            compact = true,
                                            onClick = { open("purge", listOf(post)) },
                                        )
                                    } else {
                                        if (post.canEdit) {
                                            IgngButton(
                                                text = "编辑",
                                                icon = Icons.Rounded.Edit,
                                                style = IgngButtonStyle.Primary,
                                                compact = true,
                                                onClick = { onEditPost(post.id) },
                                            )
                                        }
                                        if (post.isOwner) {
                                            IgngButton(
                                                text = "文章设置",
                                                icon = Icons.Rounded.Tune,
                                                style = IgngButtonStyle.Secondary,
                                                compact = true,
                                                onClick = { open("settings", listOf(post)) },
                                            )
                                        }
                                        IgngButton(
                                            text = "更多",
                                            icon = Icons.Rounded.MoreHoriz,
                                            style = IgngButtonStyle.Secondary,
                                            compact = true,
                                            onClick = { menu = post },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val totalPages = postsState.data?.pagination?.totalPages ?: 1
                    if ((filter != "scheduled" || !calendar) && totalPages > 1) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (page > 1) {
                                    IgngSecondaryButton(
                                        text = "上一页",
                                        onClick = { page--; checked = emptySet() },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (page < totalPages) {
                                    IgngSecondaryButton(
                                        text = "下一页",
                                        onClick = { page++; checked = emptySet() },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (targets.isNotEmpty()) {
        ArticleActions(
            container = container,
            targets = targets,
            mode = mode,
            close = { targets = emptyList() },
        ) { message ->
            if (mode == "trash" && targets.size == 1) {
                undo = targets.first().copy(workspaceVersion = targets.first().workspaceVersion + 1)
            }
            notice = message
            targets = emptyList()
            checked = emptySet()
            scope.launch { reloadSilently() }
        }
    }

    // L2 grouped list action sheet for individual post
    menu?.let { p ->
        val showReadGroup = p.status == 0 || p.canEdit
        val showManageGroup = p.isOwner || (p.canEdit && p.moderationStatus == "pending" && p.scheduleVersion == null)
        IgngDetailSheet(
            onDismiss = { menu = null },
            title = p.title,
            subtitle = BbsFormatters.postStatusLabel(p.status, p.banStatus, p.moderationStatus),
            scrollable = true,
            footer = {
                IgngSecondaryButton(
                    text = "关闭",
                    onClick = { menu = null },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (showReadGroup) {
                    IgngGroupedSection(title = "查看与数据") {
                        if (p.status == 0) {
                            IgngListRow(
                                title = "阅读原文",
                                icon = Icons.AutoMirrored.Outlined.Article,
                                showDivider = p.webUrl != null || p.canEdit,
                                onClick = {
                                    menu = null
                                    onOpenPost(p.id)
                                },
                            )
                            p.webUrl?.let { url ->
                                IgngListRow(
                                    title = "复制文章链接",
                                    icon = Icons.Outlined.Link,
                                    showDivider = p.canEdit,
                                    onClick = {
                                        copyTextToClipboard(context, p.title, url)
                                        menu = null
                                        notice = "已复制链接"
                                    },
                                )
                            }
                        }
                        if (p.canEdit) {
                            IgngListRow(
                                title = "阅读数据透视",
                                subtitle = "查看近 30 天阅读趋势与来源渠道",
                                icon = Icons.Outlined.Analytics,
                                showDivider = true,
                                onClick = {
                                    menu = null
                                    scope.launch {
                                        when (val r = container.creatorRepository.getPostAnalytics(p.id, 30)) {
                                            is ApiResult.Success -> analyticsData = r.data
                                            is ApiResult.Failure -> notice = r.error.message
                                        }
                                    }
                                },
                            )
                            IgngListRow(
                                title = "历史版本与对比",
                                icon = Icons.Outlined.History,
                                showDivider = false,
                                onClick = {
                                    menu = null
                                    scope.launch {
                                        when (val r = container.creatorRepository.listVersions(p.id)) {
                                            is ApiResult.Success -> {
                                                versionsPostId = p.id
                                                versionsList = r.data.data
                                            }
                                            is ApiResult.Failure -> notice = r.error.message
                                        }
                                    }
                                },
                            )
                        }
                    }
                }

                if (showManageGroup) {
                    IgngGroupedSection(title = "流转与协作") {
                        val canWithdrawSubmission = p.canEdit && p.moderationStatus == "pending" && p.scheduleVersion == null
                        if (canWithdrawSubmission) {
                            IgngListRow(
                                title = "撤回送审",
                                icon = Icons.AutoMirrored.Outlined.Undo,
                                showDivider = p.isOwner,
                                onClick = {
                                    menu = null
                                    scope.launch {
                                        when (val r = container.creatorRepository.withdrawSubmission(p.id)) {
                                            is ApiResult.Success -> {
                                                notice = "已撤回送审"
                                                reloadSilently()
                                            }
                                            is ApiResult.Failure -> notice = r.error.message
                                        }
                                    }
                                },
                            )
                        }
                        if (p.isOwner) {
                            IgngListRow(
                                title = "文章设置",
                                subtitle = "分类 · 标签 · 可见范围 · 封面 · 系列",
                                icon = Icons.Outlined.Tune,
                                showDivider = true,
                                onClick = { open("settings", listOf(p)) },
                            )
                            if (schedulingEnabled) {
                                IgngListRow(
                                    title = when {
                                        p.scheduleVersion != null -> "管理定时计划"
                                        p.status == 0 -> "定时更新"
                                        else -> "定时发布"
                                    },
                                    icon = Icons.Outlined.Schedule,
                                    showDivider = true,
                                    onClick = { open("plan", listOf(p)) },
                                )
                            }
                            IgngListRow(
                                title = "邀请协作者",
                                subtitle = "搜索用户 · 管理当前协作人员",
                                icon = Icons.Outlined.PersonAdd,
                                showDivider = true,
                                onClick = {
                                    menu = null
                                    inviteTargetPost = p
                                },
                            )
                            IgngListRow(
                                title = "复制为新文章",
                                icon = Icons.Outlined.ContentCopy,
                                showDivider = false,
                                onClick = { open("copy", listOf(p)) },
                            )
                        }
                    }
                }

                if (p.isOwner) {
                    IgngGroupedSection(title = "危险操作") {
                        if (p.status == 0) {
                            IgngListRow(
                                title = "撤回为草稿",
                                subtitle = "停止公开展示并转为草稿",
                                icon = Icons.AutoMirrored.Outlined.Undo,
                                iconTint = colors.danger,
                                showDivider = true,
                                onClick = { open("unpublish", listOf(p)) },
                            )
                        }
                        IgngListRow(
                            title = "移入回收站",
                            subtitle = "30 天内可在回收站恢复",
                            icon = Icons.Outlined.DeleteOutline,
                            iconTint = colors.danger,
                            showDivider = false,
                            onClick = { open("trash", listOf(p)) },
                        )
                    }
                }
            }
        }
    }

    analyticsData?.let { stat ->
        IgngDetailSheet(
            onDismiss = { analyticsData = null },
            title = "数据透视 · ${stat.title}",
            subtitle = "累计阅读 ${stat.lifetimeViews} · 近 ${stat.windowDays} 天 ${stat.totals.views}",
            scrollable = true,
            footer = {
                IgngSecondaryButton(
                    text = "关闭",
                    onClick = { analyticsData = null },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                IgngTile(soft = true, modifier = Modifier.fillMaxWidth()) {
                    IgngLineChart(points = stat.daily.map { ChartPoint(it.date, it.totalViews) })
                }
                IgngTile(soft = true, modifier = Modifier.fillMaxWidth()) {
                    Text("访问来源分布", style = IgngTheme.type.bodyMedium, color = colors.textPrimary)
                    Spacer(Modifier.height(10.dp))
                    IgngHorizontalBarList(
                        items = listOf(
                            "站内跳转" to stat.totals.internalRef,
                            "搜索引擎" to stat.totals.searchRef,
                            "外部链接" to stat.totals.externalRef,
                        ),
                    )
                }
            }
        }
    }

    versionsPostId?.let { pid ->
        IgngDetailSheet(
            onDismiss = {
                versionsPostId = null
                comparison = null
            },
            title = "历史已发布版本（${versionsList.size}）",
            subtitle = "可与当前草稿对比，或将指定版本恢复到草稿",
            scrollable = true,
            footer = {
                IgngSecondaryButton(
                    text = "关闭",
                    onClick = {
                        versionsPostId = null
                        comparison = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                comparison?.let { diffText ->
                    IgngTile(soft = true, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("版本对比预览", style = IgngTheme.type.bodyMedium, color = colors.accent)
                            IgngButton(
                                text = "收起对比",
                                style = IgngButtonStyle.Ghost,
                                compact = true,
                                onClick = { comparison = null },
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(diffText, style = IgngTheme.type.caption, color = colors.textPrimary)
                    }
                }

                if (versionsList.isEmpty()) {
                    IgngEmptyTile("尚无历史发布快照", "文章正式发布后，每次发布更新都会保留版本快照。")
                } else {
                    versionsList.forEach { rev ->
                        IgngTile(soft = true, padding = PaddingValues(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Text("v${rev.revisionNo} · ${rev.title}", style = IgngTheme.type.bodyMedium, color = colors.textPrimary)
                            Spacer(Modifier.height(2.dp))
                            Text(BbsFormatters.fullDateTime(rev.publishedAt), style = IgngTheme.type.meta, color = colors.textMuted)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IgngButton(
                                    text = "对比当前",
                                    style = IgngButtonStyle.Secondary,
                                    compact = true,
                                    onClick = {
                                        scope.launch {
                                            val historical = container.creatorRepository.version(pid, rev.revisionNo)
                                            val current = container.creatorRepository.getPostDetail(pid)
                                            comparison = if (historical is ApiResult.Success && current is ApiResult.Success) {
                                                "【历史版 v${rev.revisionNo} · ${rev.title}】\n" +
                                                    historical.data.data.firstOrNull()?.content.orEmpty() +
                                                    "\n\n【当前草稿】\n" +
                                                    (current.data.draft?.content ?: current.data.content)
                                            } else {
                                                "读取版本对比失败，请重试"
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                IgngButton(
                                    text = "恢复到草稿",
                                    style = IgngButtonStyle.Primary,
                                    compact = true,
                                    onClick = {
                                        scope.launch {
                                            when (
                                                val r = container.creatorRepository.restoreVersion(
                                                    postId = pid,
                                                    revisionNo = rev.revisionNo,
                                                    expectedVersion = posts.find { it.id == pid }?.workspaceVersion,
                                                )
                                            ) {
                                                is ApiResult.Success -> {
                                                    notice = "已恢复版本 v${rev.revisionNo} 到草稿"
                                                    versionsPostId = null
                                                    comparison = null
                                                    reloadSilently()
                                                }
                                                is ApiResult.Failure -> notice = r.error.message
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    inviteTargetPost?.let { post ->
        InviteCollaboratorSheet(
            container = container,
            post = post,
            onDismiss = { inviteTargetPost = null },
            onDone = { msg ->
                inviteTargetPost = null
                notice = msg
                reloadSilently()
            },
        )
    }
}

@Composable
fun CreatorColumnsScreen(
    container: BbsAppContainer,
    onBack: () -> Unit,
    onOpenColumn: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()

    val (colsState, colsHandle) = rememberSwrResource<ListWrapperDto<ColumnSummaryDto>>(
        cache = container.swrCache,
        cacheKey = BbsCacheKeys.CREATOR_COLUMNS,
        scope = IgngCacheScope.USER_ONLY,
        policy = BbsCachePolicies.Standard,
        tags = setOf(BbsCacheTags.CREATOR, BbsCacheTags.COLUMNS),
        slotKey = "bbs_creator_columns_slot",
    ) {
        container.creatorRepository.listColumns().toKotlinResult()
    }

    val (eventsState, eventsHandle) = rememberSwrResource<ListWrapperDto<ColumnEventDto>>(
        cache = container.swrCache,
        cacheKey = BbsCacheKeys.CREATOR_COLUMN_EVENTS,
        scope = IgngCacheScope.USER_ONLY,
        policy = BbsCachePolicies.Standard,
        tags = setOf(BbsCacheTags.CREATOR, BbsCacheTags.COLUMNS),
        slotKey = "bbs_creator_col_events_slot",
    ) {
        container.creatorRepository.listColumnEvents().toKotlinResult()
    }

    val columns = colsState.data?.data.orEmpty()
    val events = eventsState.data?.data.orEmpty()
    var manageDetail by remember { mutableStateOf<CreatorColumnDetailDto?>(null) }
    var deleteColumnTarget by remember { mutableStateOf<ColumnSummaryDto?>(null) }
    var deletingColumn by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newSlug by remember { mutableStateOf("") }
    var newDesc by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }

    fun reloadSilently() {
        colsHandle.silentRefresh()
        eventsHandle.silentRefresh()
    }

    Column(
        modifier = Modifier
            .igngContentWidth(IgngContentWidths.Feed)
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding(),
    ) {
        IgngTopBar(
            title = "专栏管理",
            onBack = onBack,
            actions = {
                IgngButton(
                    text = "新建专栏",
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
            isRefreshing = colsState.isUserRefreshing,
            isRevalidating = colsState.isRevalidating || eventsState.isRevalidating,
            onRefresh = {
                colsHandle.refresh()
                eventsHandle.silentRefresh()
            },
            modifier = Modifier.weight(1f),
        ) {
            when {
                colsState.isInitialLoading && columns.isEmpty() -> IgngLoadingCenter(loading = true)
                colsState.error != null && columns.isEmpty() -> Box(Modifier.padding(16.dp)) {
                    IgngErrorTile(message = colsState.error!!, onRetry = { colsHandle.refresh() })
                }
                else -> LazyColumn(
                    contentPadding = rememberIgngPageContentPadding(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    notice?.let { msg -> item { IgngInfoBanner("提示", msg, IgngTone.ACCENT) } }

                    val pendingEvents = events.filter { it.canRespond }
                    if (pendingEvents.isNotEmpty()) {
                        item { IgngSectionHeader("待回应专栏申请与邀请（${pendingEvents.size}）") }
                        items(pendingEvents, key = { it.id }) { ev ->
                            IgngTile(modifier = Modifier.fillMaxWidth(), soft = true) {
                                Text(
                                    text = "${ev.column?.name ?: "专栏"} · ${ev.type}",
                                    style = IgngTheme.type.bodyMedium,
                                    color = colors.textPrimary,
                                )
                                ev.message?.takeIf { it.isNotBlank() }?.let {
                                    Spacer(Modifier.height(4.dp))
                                    Text(it, style = IgngTheme.type.caption, color = colors.textSecondary)
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    IgngButton(
                                        text = "拒绝",
                                        style = IgngButtonStyle.Danger,
                                        compact = true,
                                        onClick = {
                                            scope.launch {
                                                when (val r = container.creatorRepository.respondColumnEvent(ev.id, "reject")) {
                                                    is ApiResult.Success -> {
                                                        notice = r.data.message ?: "已拒绝"
                                                        reloadSilently()
                                                    }
                                                    is ApiResult.Failure -> notice = r.error.message
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    IgngButton(
                                        text = "同意",
                                        style = IgngButtonStyle.Primary,
                                        compact = true,
                                        onClick = {
                                            scope.launch {
                                                when (val r = container.creatorRepository.respondColumnEvent(ev.id, "accept")) {
                                                    is ApiResult.Success -> {
                                                        notice = r.data.message ?: "已同意"
                                                        reloadSilently()
                                                    }
                                                    is ApiResult.Failure -> notice = r.error.message
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1.3f),
                                    )
                                }
                            }
                        }
                    }

                    item { IgngSectionHeader("我管理的专栏（${columns.size}）") }
                    if (columns.isEmpty()) {
                        item {
                            IgngEmptyTile(
                                title = "还没有专栏",
                                subtitle = "创建一个主题专栏来组织和汇聚系列文章。",
                                actionLabel = "新建专栏",
                                onAction = {
                                    createError = null
                                    showCreate = true
                                },
                            )
                        }
                    } else {
                        items(columns, key = { it.id }) { col ->
                            IgngTile(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = col.name,
                                        style = IgngTheme.type.cardTitle,
                                        color = colors.textPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IgngBadge(text = col.myRole ?: "member", tone = IgngBadgeTone.Accent)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "${col.postCount} 篇 · ${col.memberCount} 成员 · ${col.subscriberCount} 订阅",
                                    style = IgngTheme.type.meta,
                                    color = colors.textMuted,
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    IgngButton(
                                        text = "查看专栏",
                                        style = IgngButtonStyle.Secondary,
                                        compact = true,
                                        onClick = { onOpenColumn(col.id) },
                                    )
                                    if (col.myRole == "creator" || col.myRole == "manager") {
                                        IgngButton(
                                            text = "管理审批",
                                            style = IgngButtonStyle.Primary,
                                            compact = true,
                                            onClick = {
                                                scope.launch {
                                                    when (val r = container.creatorRepository.getColumnDetail(col.id)) {
                                                        is ApiResult.Success -> manageDetail = r.data
                                                        is ApiResult.Failure -> notice = r.error.message
                                                    }
                                                }
                                            },
                                        )
                                    }
                                    if (col.myRole == "creator") {
                                        IgngButton(
                                            text = "删除",
                                            style = IgngButtonStyle.Danger,
                                            compact = true,
                                            onClick = { deleteColumnTarget = col },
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

    manageDetail?.let { detail ->
        IgngDetailSheet(
            onDismiss = { manageDetail = null },
            title = "专栏管理 · ${detail.name}",
            subtitle = "成员 ${detail.members.size} 人 · 管理员 ${detail.managers.size} 人 · 订阅记录 ${detail.subscriptions.size} 条",
            scrollable = true,
            footer = {
                IgngSecondaryButton(
                    text = "关闭",
                    onClick = { manageDetail = null },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                val pendingSubs = detail.subscriptions.filter { it.status == "pending" }
                if (pendingSubs.isNotEmpty()) {
                    CreatorFormGroupCard(title = "待审订阅（${pendingSubs.size}）") {
                        pendingSubs.forEachIndexed { idx, sub ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(sub.user.displayName, style = IgngTheme.type.bodyMedium, color = colors.textPrimary, modifier = Modifier.weight(1f))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    IgngButton(
                                        text = "拒绝",
                                        style = IgngButtonStyle.Danger,
                                        compact = true,
                                        onClick = {
                                            scope.launch {
                                                container.creatorRepository.performColumnAction(
                                                    detail.id,
                                                    CreatorColumnActionRequest("review_subscription", subscriptionId = sub.id, approved = false),
                                                )
                                                manageDetail = null
                                                reloadSilently()
                                            }
                                        },
                                    )
                                    IgngButton(
                                        text = "批准",
                                        style = IgngButtonStyle.Primary,
                                        compact = true,
                                        onClick = {
                                            scope.launch {
                                                container.creatorRepository.performColumnAction(
                                                    detail.id,
                                                    CreatorColumnActionRequest("review_subscription", subscriptionId = sub.id, approved = true),
                                                )
                                                manageDetail = null
                                                reloadSilently()
                                            }
                                        },
                                    )
                                }
                            }
                            if (idx < pendingSubs.lastIndex) IgngHairlineDivider()
                        }
                    }
                }
                if (detail.blacklist.isNotEmpty()) {
                    CreatorFormGroupCard(title = "专栏黑名单（${detail.blacklist.size}）") {
                        detail.blacklist.forEachIndexed { idx, b ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(b.user.displayName, style = IgngTheme.type.bodyMedium, color = colors.textPrimary, modifier = Modifier.weight(1f))
                                IgngButton(
                                    text = "移出黑名单",
                                    style = IgngButtonStyle.Secondary,
                                    compact = true,
                                    onClick = {
                                        scope.launch {
                                            container.creatorRepository.performColumnAction(
                                                detail.id,
                                                CreatorColumnActionRequest("unblacklist", targetUserId = b.user.id),
                                            )
                                            manageDetail = null
                                            reloadSilently()
                                        }
                                    },
                                )
                            }
                            if (idx < detail.blacklist.lastIndex) IgngHairlineDivider()
                        }
                    }
                }
                if (pendingSubs.isEmpty() && detail.blacklist.isEmpty()) {
                    IgngEmptyTile("暂无待办审批", "当前没有待审批订阅或黑名单记录。")
                }
            }
        }
    }

    deleteColumnTarget?.let { col ->
        IgngConfirmDialog(
            title = "删除专栏「${col.name}」？",
            message = "删除专栏后成员与订阅关系将被解散，专栏内的文章不会丢失。",
            confirmLabel = "确认删除",
            danger = true,
            loading = deletingColumn,
            onConfirm = {
                if (deletingColumn) return@IgngConfirmDialog
                deletingColumn = true
                scope.launch {
                    when (val r = container.creatorRepository.deleteColumn(col.id)) {
                        is ApiResult.Success -> {
                            deleteColumnTarget = null
                            notice = "专栏「${col.name}」已删除"
                            reloadSilently()
                        }
                        is ApiResult.Failure -> {
                            deleteColumnTarget = null
                            notice = r.error.message
                        }
                    }
                    deletingColumn = false
                }
            },
            onDismiss = { if (!deletingColumn) deleteColumnTarget = null },
        )
    }

    if (showCreate) {
        IgngDetailSheet(
            onDismiss = { if (!creating) showCreate = false },
            title = "创建新专栏",
            subtitle = "创建一个主题专栏汇聚系列文章与成员创作",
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
                        text = if (creating) "创建中…" else "创建专栏",
                        enabled = newName.isNotBlank() && newSlug.isNotBlank() && !creating,
                        loading = creating,
                        onClick = {
                            if (newName.isBlank() || newSlug.isBlank() || creating) return@IgngPrimaryButton
                            creating = true
                            createError = null
                            scope.launch {
                                when (
                                    val r = container.creatorRepository.createColumn(
                                        CreateCreatorColumnRequest(
                                            name = newName.trim(),
                                            slug = newSlug.trim(),
                                            description = newDesc.trim().ifBlank { null },
                                        ),
                                    )
                                ) {
                                    is ApiResult.Success -> {
                                        showCreate = false
                                        notice = "专栏已创建"
                                        newName = ""
                                        newSlug = ""
                                        newDesc = ""
                                        reloadSilently()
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
            CreatorFormGroupCard(title = "专栏信息") {
                CreatorFieldBlock(label = "专栏名称") {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("例如：开发日志", style = IgngTheme.type.body) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                CreatorFieldBlock(label = "英文标识 slug", hint = "用于链接路径，如 dev-notes") {
                    OutlinedTextField(
                        value = newSlug,
                        onValueChange = { newSlug = it },
                        placeholder = { Text("dev-notes", style = IgngTheme.type.body) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                CreatorFieldBlock(label = "专栏简介", hint = "选填") {
                    OutlinedTextField(
                        value = newDesc,
                        onValueChange = { newDesc = it },
                        placeholder = { Text("简述专栏内容方向与收录规范…", style = IgngTheme.type.body) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private class CreatorReviewsUiHolder {
    val includePassedState = mutableStateOf(false)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreatorReviewsScreen(
    container: BbsAppContainer,
    onBack: () -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val bootstrap by container.bootstrap.collectAsState()
    val holder = rememberScreenHolder("bbs_creator_reviews_ui") { CreatorReviewsUiHolder() }
    var includePassed by holder.includePassedState

    val (reviewsState, reviewsHandle) = rememberSwrResource<net.igng.bbs.core.model.CreatorReviewsResponseDto>(
        cache = container.swrCache,
        cacheKey = BbsCacheKeys.creatorReviews(includePassed),
        scope = IgngCacheScope.USER_ONLY,
        policy = BbsCachePolicies.Standard,
        tags = setOf(BbsCacheTags.CREATOR),
        slotKey = "bbs_creator_reviews_slot",
    ) {
        container.creatorRepository.listReviews(includePassed = includePassed).toKotlinResult()
    }

    val data = reviewsState.data
    var notice by remember { mutableStateOf<String?>(null) }
    var appealTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var appealGround by remember { mutableStateOf("CONTEXT_MISREAD") }
    var appealReason by remember { mutableStateOf("") }
    var appealError by remember { mutableStateOf<String?>(null) }
    var appealing by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .igngContentWidth(IgngContentWidths.Feed)
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding(),
    ) {
        IgngTopBar(
            title = "审核与申诉中心",
            onBack = onBack,
            actions = {
                IgngTagChip(
                    text = if (includePassed) "含已通过" else "仅待处理/驳回",
                    selected = includePassed,
                    onClick = { includePassed = !includePassed },
                )
            },
        )
        IgngPullToRefreshBox(
            isRefreshing = reviewsState.isUserRefreshing,
            isRevalidating = reviewsState.isRevalidating,
            onRefresh = { reviewsHandle.refresh() },
            modifier = Modifier.weight(1f),
        ) {
            when {
                reviewsState.isInitialLoading && data == null -> IgngLoadingCenter(loading = true)
                reviewsState.error != null && data == null -> Box(Modifier.padding(16.dp)) {
                    IgngErrorTile(message = reviewsState.error!!, onRetry = { reviewsHandle.refresh() })
                }
                data != null -> {
                    LazyColumn(
                        contentPadding = rememberIgngPageContentPadding(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        notice?.let { item { IgngInfoBanner("提示", it, IgngTone.ACCENT) } }
                        item { BbsRiskMeterCard(risk = data.risk) }
                        item { IgngSectionHeader("审核记录（${data.reviews.size}）") }
                        if (data.reviews.isEmpty()) {
                            item { IgngEmptyTile("暂无异常审核记录", "你近期提交的内容均正常通过或尚未提交。") }
                        } else {
                            items(data.reviews, key = { it.id }) { rev ->
                                IgngTile(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = rev.targetTitle,
                                            style = IgngTheme.type.bodyMedium,
                                            color = colors.textPrimary,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IgngBadge(
                                            text = rev.outcome ?: rev.status,
                                            tone = when (rev.outcome) {
                                                "rejected" -> IgngBadgeTone.Danger
                                                "approved" -> IgngBadgeTone.Success
                                                else -> IgngBadgeTone.Warning
                                            },
                                        )
                                    }
                                    rev.rejectionReason?.takeIf { it.isNotBlank() }?.let {
                                        Spacer(Modifier.height(4.dp))
                                        Text("原因：$it", style = IgngTheme.type.caption, color = colors.danger)
                                    }
                                    rev.suggestion?.takeIf { it.isNotBlank() }?.let {
                                        Spacer(Modifier.height(2.dp))
                                        Text("修改建议：$it", style = IgngTheme.type.caption, color = colors.textSecondary)
                                    }
                                    if (rev.outcome == "rejected" && !rev.hasPendingAppeal) {
                                        Spacer(Modifier.height(10.dp))
                                        IgngButton(
                                            text = "发起申诉",
                                            icon = Icons.Rounded.Gavel,
                                            style = IgngButtonStyle.Primary,
                                            compact = true,
                                            onClick = {
                                                appealError = null
                                                appealTarget = rev.targetType to rev.targetId
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        if (data.appeals.isNotEmpty()) {
                            item { IgngSectionHeader("我的申诉记录（${data.appeals.size}）") }
                            items(data.appeals, key = { it.id }) { apl ->
                                IgngTile(modifier = Modifier.fillMaxWidth(), soft = true) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "第 ${apl.round}/${apl.maxRounds} 轮申诉 · ${apl.targetId}",
                                            style = IgngTheme.type.bodyMedium,
                                            color = colors.textPrimary,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IgngBadge(
                                            text = apl.status,
                                            tone = when (apl.status) {
                                                "approved" -> IgngBadgeTone.Success
                                                "rejected" -> IgngBadgeTone.Danger
                                                else -> IgngBadgeTone.Warning
                                            },
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text("申诉陈述：${apl.reason}", style = IgngTheme.type.caption, color = colors.textSecondary)
                                    apl.reply?.takeIf { it.isNotBlank() }?.let {
                                        Spacer(Modifier.height(4.dp))
                                        Text("复核答复：$it", style = IgngTheme.type.caption, color = colors.textPrimary)
                                    }
                                    apl.arguments.forEach { arg ->
                                        Text(
                                            text = "· [${if (arg.accepted) "采纳" else "未采纳"}] ${arg.point}：${arg.reply}",
                                            style = IgngTheme.type.meta,
                                            color = colors.textMuted,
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

    appealTarget?.let { (tType, tId) ->
        IgngDetailSheet(
            onDismiss = { if (!appealing) appealTarget = null },
            title = "提交内容复核申诉",
            subtitle = "请补充事实依据与上下文说明（至少 4 个字）",
            scrollable = true,
            footer = {
                appealError?.let { err ->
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
                        enabled = !appealing,
                        onClick = { appealTarget = null },
                        modifier = Modifier.weight(1f),
                    )
                    IgngPrimaryButton(
                        text = if (appealing) "提交中…" else "提交申诉",
                        enabled = appealReason.trim().length >= 4 && !appealing,
                        loading = appealing,
                        onClick = {
                            if (appealReason.trim().length < 4 || appealing) return@IgngPrimaryButton
                            appealing = true
                            appealError = null
                            scope.launch {
                                when (
                                    val r = container.creatorRepository.submitAppeal(
                                        CreateAppealRequest(tType, tId, appealReason.trim(), appealGround),
                                    )
                                ) {
                                    is ApiResult.Success -> {
                                        appealTarget = null
                                        notice = "申诉已提交（第 ${r.data.round}/${r.data.maxRounds} 轮）"
                                        appealReason = ""
                                        reviewsHandle.silentRefresh()
                                    }
                                    is ApiResult.Failure -> appealError = r.error.message
                                }
                                appealing = false
                            }
                        },
                        modifier = Modifier.weight(1.3f),
                    )
                }
            },
        ) {
            CreatorFormGroupCard(title = "申诉理由与说明") {
                val grounds = bootstrap?.appealGrounds.orEmpty()
                if (grounds.isNotEmpty()) {
                    CreatorFieldBlock(label = "申诉事由分类") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            grounds.forEach { g ->
                                IgngTagChip(
                                    text = g.label,
                                    selected = appealGround == g.code,
                                    onClick = { appealGround = g.code },
                                )
                            }
                        }
                    }
                }
                CreatorFieldBlock(label = "具体申诉陈述", hint = "至少 4 个字符") {
                    OutlinedTextField(
                        value = appealReason,
                        onValueChange = { appealReason = it },
                        placeholder = { Text("请说明具体申诉理由与上下文…", style = IgngTheme.type.body) },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
