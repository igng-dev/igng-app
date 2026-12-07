package net.igng.ink.feature.profile

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberConditionalSwrResource
import net.igng.core.data.rememberIgngDevicesResource
import net.igng.core.data.toConditionalFetchResult
import net.igng.core.designsystem.IgngAmbientCanvas
import net.igng.core.designsystem.IgngAppSettingsScaffold
import net.igng.core.designsystem.IgngAvatar
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngBrowserLauncher
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngDevicesSecurityScreen
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngFamilySsoBanner
import net.igng.core.designsystem.IgngGroupedSection
import net.igng.core.designsystem.IgngInteractiveTile
import net.igng.core.designsystem.IgngListRow
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngProfileHeaderCard
import net.igng.core.designsystem.IgngProfileTopBar
import net.igng.core.designsystem.IgngPullToRefreshBox
import net.igng.core.designsystem.IgngSectionHeader
import net.igng.core.designsystem.IgngSegmentedTabs
import net.igng.core.designsystem.IgngSessionExpiredBanner
import net.igng.core.designsystem.IgngSettingsActionRow
import net.igng.core.designsystem.IgngSignInHeroCard
import net.igng.core.designsystem.IgngSwitchRow
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTextField
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.designsystem.rememberIgngPageContentPadding
import net.igng.core.model.FamilySharedAccountHint
import net.igng.core.model.SessionAuthStatus
import net.igng.core.network.ApiResult
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkCachePolicies
import net.igng.ink.core.data.InkCacheTags
import net.igng.ink.core.data.InkDiskCodecs
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkCreateAppealRequest
import net.igng.ink.core.model.InkFollowingAuthorsDto
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkLibraryStatsDto
import net.igng.ink.core.model.InkModeratedItemDto
import net.igng.ink.core.model.InkMyModerationDto

/**
 * Tab 4 ("我的") — Unified BBS-style account hub, reading summary badges, history,
 * followed authors, moderation appeals, external Creator Studio link, and policies.
 */
@Composable
fun InkProfileCenterScreen(
    container: InkAppContainer,
    bottomPadding: Dp,
    onLogin: () -> Unit,
    onSyncFamilyAccount: (FamilySharedAccountHint) -> Unit,
    onOpenStats: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenFollowedAuthors: () -> Unit,
    onOpenAppeals: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = IgngTheme.colors
    val context = LocalContext.current
    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val familyAccounts by container.familyAccounts.collectAsState()
    val bootstrap by container.bootstrap.collectAsState()
    val updateSnapshot by container.appUpdateManager.snapshot.collectAsState()
    val offlineCatalog by container.offlineStorage.catalog.collectAsState()
    val downloadTasks by container.offlineDownloadManager.tasks.collectAsState()

    val offlineCount = offlineCatalog.size
    val offlineBytes = remember(offlineCatalog) { offlineCatalog.values.sumOf { it.totalBytes } }
    val activeDownloadCount = remember(downloadTasks) { downloadTasks.values.count { it.isActive } }
    val offlineRowValue = when {
        activeDownloadCount > 0 -> "下载中 ($activeDownloadCount)"
        offlineCount > 0 -> "$offlineCount 本 · ${InkFormatters.formatStorageSize(offlineBytes)}"
        else -> null
    }

    val sessionExpired = activeAccount != null && sessionAuthStatus.requiresReauth
    val authed = activeAccount != null && sessionAuthStatus == SessionAuthStatus.ACTIVE

    val (statsState, statsHandle) = rememberConditionalSwrResource<InkLibraryStatsDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.libraryStats(30),
        scope = IgngCacheScope.USER_ONLY,
        policy = InkCachePolicies.Stats,
        tags = setOf(InkCacheTags.STATS),
        diskCodec = InkDiskCodecs.LIBRARY_STATS_30,
        enabled = authed,
        slotKey = "ink_profile_stats_preview",
    ) { etag ->
        container.libraryRepository.getReadingStatsConditional(days = 30, ifNoneMatch = etag).toConditionalFetchResult()
    }

    val summary = statsState.data?.summary
    val followingCount = bootstrap?.viewer?.followingAuthorsCount ?: 0

    IgngAmbientCanvas {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            IgngProfileTopBar(
                sessionExpired = sessionExpired,
                hasAppUpdate = updateSnapshot.hasBadgeAlert,
                onOpenSettings = onOpenSettings,
            )

            IgngPullToRefreshBox(
                isRefreshing = statsState.isUserRefreshing,
                isRevalidating = false,
                onRefresh = {
                    if (authed) statsHandle.refresh()
                    container.syncFamilyAccountsAndAutoSignIn(forceRetry = true)
                },
                modifier = Modifier.weight(1f),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = bottomPadding + 20.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // Cross-app family SSO discovery banner when signed out
                    if (activeAccount == null && familyAccounts.isNotEmpty()) {
                        item(key = "family_sso") {
                            IgngFamilySsoBanner(
                                familyAccounts = familyAccounts,
                                onContinueWithFamilyAccount = onSyncFamilyAccount,
                            )
                        }
                    }

                    // Non-destructive session expired / legacy upgrade banner (retains identity card below)
                    if (sessionExpired) {
                        item(key = "session_expired") {
                            IgngSessionExpiredBanner(
                                sessionAuthStatus = sessionAuthStatus,
                                activeAccount = activeAccount,
                                familyAccounts = familyAccounts,
                                legacyDescription = "需要升级至 OAuth 2.1 授权以恢复书架云端同步与评分评论功能。",
                                expiredDescription = "登录会话已过期，重新授权后即可继续同步阅读进度与书架。",
                                onSignInWithBrowser = onLogin,
                                onSyncWithFamilyAccount = onSyncFamilyAccount,
                            )
                        }
                    }

                    // 1. Lightweight BBS-style Account Header / Sign-in Hero
                    item(key = "account_header") {
                        if (activeAccount == null) {
                            IgngSignInHeroCard(
                                description = "登录 IGNG 账户后可跨设备同步书架、阅读进度、30 天阅读统计、评分书评与关注作者更新提醒。",
                                hasFamilyAccounts = familyAccounts.isNotEmpty(),
                                onSignIn = onLogin,
                            )
                        } else {
                            val acc = activeAccount!!
                            val rawAvatar = bootstrap?.viewer?.user?.avatarUrl ?: acc.avatarUrl
                            IgngProfileHeaderCard(
                                account = acc,
                                avatarUrlOverride = container.endpoints.resolveMediaUrl(rawAvatar),
                                sessionExpired = sessionExpired,
                                badges = if (authed && summary != null) {
                                    {
                                        IgngBadge(
                                            text = "今日 ${InkFormatters.formatDuration(summary.todaySeconds)} · 连续 ${summary.streakDays} 天",
                                            tone = IgngBadgeTone.Accent,
                                        )
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }

                    // 2. Unified Single-Line Grouped Lists
                    if (activeAccount != null) {
                        item(key = "group_reading") {
                            IgngGroupedSection(title = "阅读与互动") {
                                IgngListRow(
                                    title = "离线下载",
                                    icon = Icons.Outlined.DownloadForOffline,
                                    value = offlineRowValue,
                                    onClick = onOpenDownloads,
                                    showDivider = true,
                                )
                                IgngListRow(
                                    title = "阅读历史",
                                    icon = Icons.Outlined.History,
                                    onClick = onOpenHistory,
                                    showDivider = true,
                                )
                                IgngListRow(
                                    title = "阅读统计",
                                    icon = Icons.Outlined.BarChart,
                                    value = if (authed && summary != null) "读过 ${summary.worksReadCount} 本" else null,
                                    onClick = onOpenStats,
                                    showDivider = true,
                                )
                                IgngListRow(
                                    title = "关注的作者",
                                    icon = Icons.Outlined.PeopleOutline,
                                    value = if (authed && followingCount > 0) "$followingCount 位" else null,
                                    onClick = onOpenFollowedAuthors,
                                    showDivider = true,
                                )
                                IgngListRow(
                                    title = "我的申诉与审核记录",
                                    icon = Icons.Outlined.Gavel,
                                    onClick = onOpenAppeals,
                                    showDivider = true,
                                )
                                IgngListRow(
                                    title = "前往创作中心",
                                    icon = Icons.Outlined.Create,
                                    trailing = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = "外部打开",
                                            tint = colors.textMuted,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    showChevron = false,
                                    onClick = {
                                        val url = bootstrap?.urls?.bbsDashUrl?.takeIf { it.isNotBlank() }
                                            ?: container.endpoints.bbsDashBaseUrl
                                        IgngBrowserLauncher.openExternalUrl(context, url, colors.isDark)
                                    },
                                )
                            }
                        }

                        item(key = "group_about") {
                            IgngGroupedSection(title = "规范与条款") {
                                IgngListRow(
                                    title = "IGNG Ink 社区规则",
                                    icon = Icons.Outlined.Policy,
                                    trailing = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = "外部打开",
                                            tint = colors.textMuted,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    showChevron = false,
                                    showDivider = true,
                                    onClick = {
                                        IgngBrowserLauncher.openExternalUrl(context, container.endpoints.rulesWebUrl(), colors.isDark)
                                    },
                                )
                                IgngListRow(
                                    title = "服务条款与隐私说明",
                                    icon = Icons.Outlined.Description,
                                    trailing = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = "外部打开",
                                            tint = colors.textMuted,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    showChevron = false,
                                    onClick = {
                                        IgngBrowserLauncher.openExternalUrl(context, container.endpoints.termsWebUrl(), colors.isDark)
                                    },
                                )
                            }
                        }
                    } else {
                        item(key = "guest_shortcuts") {
                            IgngGroupedSection(title = "阅读与规范") {
                                IgngListRow(
                                    title = "离线下载",
                                    icon = Icons.Outlined.DownloadForOffline,
                                    value = offlineRowValue,
                                    onClick = onOpenDownloads,
                                    showDivider = true,
                                )
                                IgngListRow(
                                    title = "本地阅读历史",
                                    icon = Icons.Outlined.History,
                                    onClick = onOpenHistory,
                                    showDivider = true,
                                )
                                IgngListRow(
                                    title = "IGNG Ink 社区规则",
                                    icon = Icons.Outlined.Policy,
                                    trailing = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = "外部打开",
                                            tint = colors.textMuted,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    showChevron = false,
                                    showDivider = true,
                                    onClick = {
                                        IgngBrowserLauncher.openExternalUrl(context, container.endpoints.rulesWebUrl(), colors.isDark)
                                    },
                                )
                                IgngListRow(
                                    title = "服务条款与隐私说明",
                                    icon = Icons.Outlined.Description,
                                    trailing = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = "外部打开",
                                            tint = colors.textMuted,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    showChevron = false,
                                    onClick = {
                                        IgngBrowserLauncher.openExternalUrl(context, container.endpoints.termsWebUrl(), colors.isDark)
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

/**
 * Followed authors management screen (`GET /api/v1/ink/me/following-authors`).
 */
@Composable
fun FollowedAuthorsScreen(
    container: InkAppContainer,
    onBack: () -> Unit,
    onOpenAuthor: (Int) -> Unit,
    onOpenWorkDetail: (Int) -> Unit,
    onLogin: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val authed = activeAccount != null && sessionAuthStatus == SessionAuthStatus.ACTIVE

    val (state, handle) = rememberConditionalSwrResource<InkFollowingAuthorsDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.FOLLOWING_AUTHORS,
        scope = IgngCacheScope.USER_ONLY,
        policy = InkCachePolicies.Author,
        tags = setOf(InkCacheTags.AUTHORS),
        diskCodec = InkDiskCodecs.FOLLOWING_AUTHORS,
        enabled = authed,
        slotKey = "ink_followed_authors",
    ) { etag ->
        container.discoverRepository.listFollowingAuthorsConditional(ifNoneMatch = etag).toConditionalFetchResult()
    }

    val authors = state.data?.authors.orEmpty()
    var unfollowingIds by remember { mutableStateOf<Set<Int>>(emptySet()) }

    IgngAmbientCanvas {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            IgngTopBar(
                title = "关注的作者",
                subtitle = if (authors.isNotEmpty()) "共 ${authors.size} 位" else null,
                onBack = onBack,
            )

            if (!authed) {
                Box(Modifier.padding(16.dp)) {
                    IgngEmptyTile(
                        title = "请先登录 IGNG 账户",
                        subtitle = "登录后可查看关注的作者与作品更新动态。",
                        actionLabel = "立即登录",
                        onAction = onLogin,
                    )
                }
            } else {
                IgngPullToRefreshBox(
                    isRefreshing = state.isUserRefreshing,
                    isRevalidating = false,
                    onRefresh = { handle.refresh() },
                    modifier = Modifier.weight(1f),
                ) {
                    when {
                        state.isInitialLoading && state.data == null -> IgngLoadingCenter(loading = true)
                        state.error != null && state.data == null -> Box(Modifier.padding(16.dp)) {
                            IgngErrorTile(message = state.error!!, onRetry = { handle.refresh() })
                        }
                        authors.isEmpty() -> Box(Modifier.padding(16.dp)) {
                            IgngEmptyTile(
                                title = "还没有关注的作者",
                                subtitle = "在作品详情页点击作者名进入主页即可关注。",
                            )
                        }
                        else -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = rememberIgngPageContentPadding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(authors, key = { it.id }) { author ->
                                IgngInteractiveTile(
                                    onClick = { onOpenAuthor(author.id) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        IgngAvatar(
                                            name = author.displayName,
                                            avatarUrl = container.endpoints.resolveMediaUrl(author.avatarUrl),
                                            size = 44.dp,
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = author.displayName,
                                                style = IgngTheme.type.cardTitle,
                                                color = colors.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "@${author.username} · ${author.worksCount} 部公开作品",
                                                style = IgngTheme.type.caption,
                                                color = colors.textSecondary,
                                            )
                                        }
                                        IgngTagChip(
                                            text = if (author.id in unfollowingIds) "处理中…" else "取消关注",
                                            tone = IgngTone.NEUTRAL,
                                            onClick = {
                                                if (author.id in unfollowingIds) return@IgngTagChip
                                                scope.launch {
                                                    unfollowingIds = unfollowingIds + author.id
                                                    when (val res = container.discoverRepository.toggleFollowAuthor(author.id, false)) {
                                                        is ApiResult.Success -> {
                                                            handle.silentRefresh()
                                                            onShowMessage("已取消关注 ${author.displayName}")
                                                        }
                                                        is ApiResult.Failure -> onShowMessage(res.error.message)
                                                    }
                                                    unfollowingIds = unfollowingIds - author.id
                                                }
                                            },
                                        )
                                    }
                                    author.latestWork?.let { latest ->
                                        Spacer(Modifier.height(10.dp))
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(colors.tileSoft)
                                                .clickable { onOpenWorkDetail(latest.id) }
                                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = "最新：${latest.title}",
                                                style = IgngTheme.type.caption,
                                                color = colors.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            val timeText = InkFormatters.relativeTime(latest.updatedAt)
                                            if (timeText.isNotBlank()) {
                                                Text(
                                                    text = timeText,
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
        }
    }
}

private enum class AppealsTab(val label: String) {
    COMMENTS("评论记录"),
    RATINGS("评分记录"),
}

/**
 * Moderation status & Appeals screen (`GET /api/v1/ink/me/moderation`, `POST /api/v1/ink/appeals`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MyAppealsScreen(
    container: InkAppContainer,
    onBack: () -> Unit,
    onOpenWorkDetail: (Int) -> Unit,
    onLogin: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val bootstrap by container.bootstrap.collectAsState()
    val authed = activeAccount != null && sessionAuthStatus == SessionAuthStatus.ACTIVE

    var tab by remember { mutableStateOf(AppealsTab.COMMENTS) }
    var appealTarget by remember { mutableStateOf<Pair<String, InkModeratedItemDto>?>(null) }
    var selectedGrounds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var appealReason by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }

    val (state, handle) = rememberConditionalSwrResource<InkMyModerationDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.MODERATION,
        scope = IgngCacheScope.USER_ONLY,
        policy = InkCachePolicies.Moderation,
        tags = setOf(InkCacheTags.APPEALS),
        diskCodec = InkDiskCodecs.MODERATION,
        enabled = authed,
        slotKey = "ink_my_moderation",
    ) { etag ->
        container.workRepository.getMyModerationConditional(ifNoneMatch = etag).toConditionalFetchResult()
    }

    val itemsList = remember(state.data, tab) {
        when (tab) {
            AppealsTab.COMMENTS -> state.data?.comments.orEmpty()
            AppealsTab.RATINGS -> state.data?.ratings.orEmpty()
        }
    }

    IgngAmbientCanvas {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            IgngTopBar(
                title = "我的申诉与审核记录",
                onBack = onBack,
            )

            if (!authed) {
                Box(Modifier.padding(16.dp)) {
                    IgngEmptyTile(
                        title = "请先登录 IGNG 账户",
                        subtitle = "登录后可查看你的评论与评分审核状态并提交申诉。",
                        actionLabel = "立即登录",
                        onAction = onLogin,
                    )
                }
            } else {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    IgngSegmentedTabs(
                        items = AppealsTab.entries,
                        selected = tab,
                        labelOf = { t ->
                            val count = if (t == AppealsTab.COMMENTS) state.data?.comments?.size ?: 0 else state.data?.ratings?.size ?: 0
                            "${t.label} ($count)"
                        },
                        onSelect = { tab = it },
                    )
                }

                IgngPullToRefreshBox(
                    isRefreshing = state.isUserRefreshing,
                    isRevalidating = false,
                    onRefresh = { handle.refresh() },
                    modifier = Modifier.weight(1f),
                ) {
                    when {
                        state.isInitialLoading && state.data == null -> IgngLoadingCenter(loading = true)
                        state.error != null && state.data == null -> Box(Modifier.padding(16.dp)) {
                            IgngErrorTile(message = state.error!!, onRetry = { handle.refresh() })
                        }
                        itemsList.isEmpty() -> Box(Modifier.padding(16.dp)) {
                            IgngEmptyTile(
                                title = "暂无异常审核记录",
                                subtitle = "你的${tab.label}目前均处于正常状态。",
                            )
                        }
                        else -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = rememberIgngPageContentPadding(top = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(itemsList, key = { "${tab.name}_${it.id}" }) { item ->
                                IgngTile(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = item.workTitle.ifBlank { "作品 #${item.workId}" },
                                            style = IgngTheme.type.cardTitle,
                                            color = colors.accent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { if (item.workId > 0) onOpenWorkDetail(item.workId) },
                                        )
                                        IgngBadge(
                                            text = when (item.status) {
                                                "REJECTED" -> "未通过"
                                                "PENDING" -> "审核中"
                                                "HIDDEN" -> "已隐藏"
                                                else -> item.status
                                            },
                                            tone = if (item.status == "PENDING") IgngBadgeTone.Warning else IgngBadgeTone.Danger,
                                        )
                                    }
                                    if (item.text.isNotBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = item.text,
                                            style = IgngTheme.type.body,
                                            color = colors.textPrimary,
                                            maxLines = 4,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (!item.reason.isNullOrBlank() || !item.clause.isNullOrBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = listOfNotNull(
                                                item.clause?.takeIf { it.isNotBlank() }?.let { "条款：$it" },
                                                item.reason?.takeIf { it.isNotBlank() }?.let { "说明：$it" },
                                            ).joinToString(" · "),
                                            style = IgngTheme.type.caption,
                                            color = colors.danger,
                                        )
                                    }
                                    item.appeals.firstOrNull()?.let { latestAppeal ->
                                        Spacer(Modifier.height(8.dp))
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(colors.tileSoft)
                                                .padding(10.dp),
                                        ) {
                                            Text(
                                                text = buildString {
                                                    append("申诉状态：${latestAppeal.status}")
                                                    latestAppeal.decisionReason?.takeIf { it.isNotBlank() }?.let {
                                                        append(" · 复核意见：$it")
                                                    }
                                                },
                                                style = IgngTheme.type.caption,
                                                color = colors.textSecondary,
                                            )
                                        }
                                    }
                                    if (item.canAppeal) {
                                        Spacer(Modifier.height(10.dp))
                                        IgngButton(
                                            text = "发起申诉",
                                            style = IgngButtonStyle.Secondary,
                                            compact = true,
                                            onClick = {
                                                val targetType = if (tab == AppealsTab.COMMENTS) "COMMENT" else "RATING"
                                                selectedGrounds = emptySet()
                                                appealReason = ""
                                                appealTarget = targetType to item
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
    }

    appealTarget?.let { (targetType, item) ->
        val grounds = bootstrap?.appealGrounds.orEmpty()
        IgngDetailSheet(
            onDismiss = { appealTarget = null },
            title = "提交复核申诉",
            subtitle = item.workTitle,
            scrollable = true,
        ) {
            if (grounds.isNotEmpty()) {
                Text("选择申诉依据（可多选）", style = IgngTheme.type.caption, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    grounds.forEach { g ->
                        val selected = g.code in selectedGrounds
                        IgngTagChip(
                            text = g.label.ifBlank { g.code },
                            selected = selected,
                            tone = if (selected) IgngTone.ACCENT else IgngTone.NEUTRAL,
                            onClick = {
                                selectedGrounds = if (selected) selectedGrounds - g.code else selectedGrounds + g.code
                            },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            IgngTextField(
                value = appealReason,
                onValueChange = { appealReason = it },
                label = "补充申诉说明",
                placeholder = "请简述复核理由…",
                singleLine = false,
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            IgngButton(
                text = "提交申诉",
                loading = submitting,
                enabled = appealReason.trim().isNotEmpty() && !submitting,
                onClick = {
                    scope.launch {
                        submitting = true
                        when (
                            val res = container.workRepository.submitAppeal(
                                InkCreateAppealRequest(
                                    targetType = targetType,
                                    targetId = item.id,
                                    grounds = selectedGrounds.toList(),
                                    reason = appealReason.trim(),
                                ),
                            )
                        ) {
                            is ApiResult.Success -> {
                                appealTarget = null
                                handle.refresh()
                                onShowMessage("申诉已提交，请留意审核状态更新")
                            }
                            is ApiResult.Failure -> onShowMessage(res.error.message)
                        }
                        submitting = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * Unified App Settings Screen sharing [IgngAppSettingsScaffold] identically with BBS and MC,
 * plus Ink's dedicated Reader Preferences card.
 */
@Composable
fun InkSettingsScreen(
    container: InkAppContainer,
    onBack: () -> Unit,
    onOpenLoginDevices: () -> Unit,
    onOpenDefaultReaderPrefs: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onSignIn: () -> Unit,
    onAddAccount: () -> Unit,
    onSyncFamilyAccount: (FamilySharedAccountHint) -> Unit,
    onShowMessage: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val prefs by container.settingsRepository.preferences.collectAsState(initial = InkAppPreferences())
    val accounts by container.accounts.collectAsState()
    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val familyAccounts by container.familyAccounts.collectAsState()
    val bootstrap by container.bootstrap.collectAsState()
    val updateSnapshot by container.appUpdateManager.snapshot.collectAsState()
    val offlineCatalog by container.offlineStorage.catalog.collectAsState()
    val offlineTotalBytes = remember(offlineCatalog) { offlineCatalog.values.sumOf { it.totalBytes } }

    val authed = activeAccount != null && !sessionAuthStatus.requiresReauth
    val devicesController = rememberIgngDevicesResource(
        cache = container.swrCache,
        accountRepository = container.accountRepository,
        cacheKey = InkCacheKeys.DEVICES,
        policy = InkCachePolicies.Devices,
        tags = setOf(InkCacheTags.DEVICES),
        enabled = authed,
        slotKey = "ink_devices_slot",
        onShowMessage = onShowMessage,
    )

    val resolvedAvatar = container.endpoints.resolveMediaUrl(
        bootstrap?.viewer?.user?.avatarUrl ?: activeAccount?.avatarUrl,
    )

    IgngAppSettingsScaffold(
        appName = "IGNG Ink",
        packageName = container.appPackageName,
        versionName = container.appVersion,
        versionCode = container.appVersionCode,
        activeAccount = activeAccount,
        accounts = accounts,
        sessionAuthStatus = sessionAuthStatus,
        familyAccounts = familyAccounts,
        avatarUrlOverride = resolvedAvatar,
        devices = devicesController.devices,
        devicesTotalCount = devicesController.totalCount,
        devicesLoading = devicesController.isInitialLoading,
        devicesError = devicesController.error,
        themeMode = prefs.themeMode,
        motionIntensity = prefs.motionIntensity,
        hapticsEnabled = prefs.hapticsEnabled,
        cacheSubtitlePrefix = "书架封面、临时章节与更新包（不含离线下载）",
        updateSnapshot = updateSnapshot,
        onBack = onBack,
        onInitialSync = { container.syncFamilyAccountsAndAutoSignIn() },
        onResumeUpdateHost = { container.appUpdateManager.onResumeHost() },
        onSignIn = onSignIn,
        onAddAccount = onAddAccount,
        onSyncFamilyAccount = onSyncFamilyAccount,
        onSwitchAccount = { uid -> container.switchAccount(uid) },
        onRemoveAccount = { uid -> container.removeAccount(uid) },
        onLogoutActive = { userId ->
            if (container.activeAccount.value?.userId != userId) {
                null
            } else {
                container.logoutActive(userId)
            }
        },
        onUploadAvatar = { fileName, mime, bytes ->
            when (val r = container.accountRepository.uploadAvatar(fileName, mime, bytes)) {
                is ApiResult.Success -> {
                    container.sessionManager.updateActiveProfile(avatarUrl = r.data.avatarUrl)
                    container.refreshBootstrap(force = true)
                    Result.success(Unit)
                }
                is ApiResult.Failure -> Result.failure(IllegalStateException(r.error.message))
            }
        },
        onSaveUsername = { next ->
            when (val r = container.accountRepository.updateUsername(next)) {
                is ApiResult.Success -> {
                    container.sessionManager.updateActiveProfile(username = r.data.username)
                    container.refreshBootstrap(force = true)
                    Result.success(Unit)
                }
                is ApiResult.Failure -> Result.failure(IllegalStateException(r.error.message))
            }
        },
        onOpenLoginDevices = onOpenLoginDevices,
        onThemeModeChange = { mode ->
            scope.launch { container.settingsRepository.updatePreferences { it.copy(themeMode = mode) } }
        },
        onMotionIntensityChange = { intensity ->
            scope.launch { container.settingsRepository.updatePreferences { it.copy(motionIntensity = intensity) } }
        },
        onHapticsEnabledChange = { enabled ->
            scope.launch { container.settingsRepository.updatePreferences { it.copy(hapticsEnabled = enabled) } }
        },
        loadCacheSizeBytes = { container.cacheSizeBytes() },
        onClearAllCaches = { container.clearAllCaches() },
        onCheckUpdateNow = { container.appUpdateManager.checkForUpdatesAsync(manual = true) },
        onStartUpdate = { container.appUpdateManager.startOneClickUpdate() },
        onCancelUpdateDownload = { container.appUpdateManager.cancelDownload() },
        onOpenInstallPermission = { container.appUpdateManager.openInstallPermissionSettings() },
        onTogglePrerelease = { enabled -> container.appUpdateManager.setIncludePrerelease(enabled) },
        onShowMessage = onShowMessage,
        appSpecificSections = {
            item(key = "ink_preferences") {
                IgngTile(modifier = Modifier.fillMaxWidth()) {
                    IgngSectionHeader(
                        title = "阅读偏好",
                        subtitle = "IGNG Ink 默认小说与漫画阅读体验",
                        prominent = true,
                    )
                    Spacer(Modifier.height(10.dp))
                    IgngSettingsActionRow(
                        title = "默认阅读器排版与交互",
                        subtitle = "${prefs.readerThemeId.label} · ${prefs.fontSizeSp.toInt()}sp · ${prefs.novelFlipMode.label} / ${prefs.comicReadMode.label}",
                        onClick = onOpenDefaultReaderPrefs,
                    )
                }
            }
            item(key = "ink_offline_settings") {
                IgngTile(modifier = Modifier.fillMaxWidth()) {
                    IgngSectionHeader(
                        title = "离线下载与存储",
                        subtitle = "独立保存在本机私有空间，清除缓存或退出账号不会删除",
                        prominent = true,
                    )
                    Spacer(Modifier.height(10.dp))
                    IgngSwitchRow(
                        title = "仅在 Wi-Fi 下下载",
                        subtitle = "开启后在移动网络点击下载时会弹窗提示，避免误耗流量",
                        checked = prefs.downloadWifiOnly,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                container.settingsRepository.updatePreferences { it.copy(downloadWifiOnly = enabled) }
                            }
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    IgngSettingsActionRow(
                        title = "管理本机离线作品",
                        subtitle = if (offlineCatalog.isNotEmpty()) {
                            "已离线 ${offlineCatalog.size} 本 · 占用 ${InkFormatters.formatStorageSize(offlineTotalBytes)}"
                        } else {
                            "暂无已下载小说或漫画"
                        },
                        onClick = onOpenDownloads,
                    )
                }
            }
        },
    )
}

/**
 * Dedicated secondary screen for active login devices management (`/api/v1/devices`).
 */
@Composable
fun InkLoginDevicesScreen(
    container: InkAppContainer,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit = {},
) {
    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val authed = activeAccount != null && !sessionAuthStatus.requiresReauth

    val devicesController = rememberIgngDevicesResource(
        cache = container.swrCache,
        accountRepository = container.accountRepository,
        cacheKey = InkCacheKeys.DEVICES,
        policy = InkCachePolicies.Devices,
        tags = setOf(InkCacheTags.DEVICES),
        enabled = authed,
        slotKey = "ink_login_devices",
        onShowMessage = onShowMessage,
    )

    IgngDevicesSecurityScreen(
        devices = devicesController.devices,
        totalCount = devicesController.totalCount,
        loading = devicesController.isInitialLoading,
        refreshing = devicesController.isUserRefreshing,
        revalidating = devicesController.isRevalidating,
        error = devicesController.error,
        authenticated = authed,
        hasMore = devicesController.hasMore,
        loadingMore = devicesController.loadingMore,
        busyDeviceIds = devicesController.busyDeviceIds,
        onBack = onBack,
        onRefresh = { devicesController.refresh() },
        onLoadMore = { devicesController.loadMore() },
        onRenameDevice = { deviceId, newName -> devicesController.renameDevice(deviceId, newName) },
        onRevokeDevice = { deviceId -> devicesController.revokeDevice(deviceId) },
    )
}
