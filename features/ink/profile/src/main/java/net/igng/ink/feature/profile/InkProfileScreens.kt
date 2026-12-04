package net.igng.ink.feature.profile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberConditionalSwrResource
import net.igng.core.data.rememberIgngDevicesResource
import net.igng.core.data.toConditionalFetchResult
import net.igng.core.designsystem.IgngAboutAppCard
import net.igng.core.designsystem.IgngAccountVaultCard
import net.igng.core.designsystem.IgngAmbientCanvas
import net.igng.core.designsystem.IgngAppUpdateCard
import net.igng.core.designsystem.IgngAppUpdateSheet
import net.igng.core.designsystem.IgngAppearanceMotionSettingsCard
import net.igng.core.designsystem.IgngAvatar
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngBrowserLauncher
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngCacheCard
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngDevicesSecurityEntryCard
import net.igng.core.designsystem.IgngDevicesSecurityScreen
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngFamilySsoBanner
import net.igng.core.designsystem.IgngGroupedSection
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngInteractiveTile
import net.igng.core.designsystem.IgngListRow
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngNavRowTile
import net.igng.core.designsystem.IgngProfileIdentityCard
import net.igng.core.designsystem.IgngPullToRefreshBox
import net.igng.core.designsystem.IgngSegmentedTabs
import net.igng.core.designsystem.IgngSessionExpiredBanner
import net.igng.core.designsystem.IgngSignInHeroCard
import net.igng.core.designsystem.IgngStatTile
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTextField
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.designsystem.IgngUpdateDotBadge
import net.igng.core.designsystem.rememberIgngPageContentPadding
import net.igng.core.model.FamilySharedAccountHint
import net.igng.core.model.SessionAuthStatus
import net.igng.core.network.ApiResult
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheBreakdown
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
 * Tab 4 ("我的") — Account hub, reading stats summary, history, followed authors,
 * moderation appeals, external Creator Studio link, default reader preferences, and settings.
 */
@Composable
fun InkProfileCenterScreen(
    container: InkAppContainer,
    bottomPadding: Dp,
    onLogin: () -> Unit,
    onSyncFamilyAccount: (FamilySharedAccountHint) -> Unit,
    onOpenStats: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenFollowedAuthors: () -> Unit,
    onOpenAppeals: () -> Unit,
    onOpenDefaultReaderPrefs: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = IgngTheme.colors
    val context = LocalContext.current
    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val familyAccounts by container.familyAccounts.collectAsState()
    val bootstrap by container.bootstrap.collectAsState()
    val updateSnapshot by container.appUpdateManager.snapshot.collectAsState()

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
    val hasSilentUpdate = updateSnapshot.hasBadgeAlert

    IgngAmbientCanvas {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            IgngTopBar(
                title = "我的",
                subtitle = if (authed) "IGNG Ink · 账户与阅读档案" else "登录后同步云端书架与阅读进度",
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
                        top = 8.dp,
                        bottom = bottomPadding + 20.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // 1. Account Identity / Sign-in Hero / Session Expired Banner
                    item(key = "account_header") {
                        when {
                            activeAccount == null -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (familyAccounts.isNotEmpty()) {
                                    IgngFamilySsoBanner(
                                        familyAccounts = familyAccounts,
                                        onContinueWithFamilyAccount = onSyncFamilyAccount,
                                    )
                                }
                                IgngSignInHeroCard(
                                    description = "登录 IGNG 账户后可跨设备同步书架、阅读进度、30 天阅读统计、评分书评与关注作者更新提醒。",
                                    hasFamilyAccounts = familyAccounts.isNotEmpty(),
                                    onSignIn = onLogin,
                                )
                            }

                            sessionAuthStatus.requiresReauth -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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

                            else -> {
                                val acc = activeAccount!!
                                val avatarUrl = bootstrap?.viewer?.user?.avatarUrl ?: acc.avatarUrl
                                IgngInteractiveTile(
                                    onClick = onOpenSettings,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    ) {
                                        IgngAvatar(
                                            name = acc.displayName,
                                            avatarUrl = container.endpoints.resolveMediaUrl(avatarUrl),
                                            size = 54.dp,
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Text(
                                                text = acc.displayName,
                                                style = IgngTheme.type.sectionTitle,
                                                color = colors.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "@${acc.username} · #${acc.userId}",
                                                style = IgngTheme.type.caption,
                                                color = colors.textSecondary,
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = "管理账户",
                                            tint = colors.textMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 2. Compact 30-day Reading Stats Strip (tap → ReadingStatsScreen)
                    if (authed) {
                        item(key = "stats_strip") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onOpenStats),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                IgngStatTile(
                                    label = "今日阅读",
                                    value = InkFormatters.formatDuration(summary?.todaySeconds ?: 0),
                                    modifier = Modifier.weight(1f),
                                )
                                IgngStatTile(
                                    label = "连续阅读",
                                    value = "${summary?.streakDays ?: 0} 天",
                                    modifier = Modifier.weight(1f),
                                )
                                IgngStatTile(
                                    label = "读过作品",
                                    value = "${summary?.worksReadCount ?: 0} 本",
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    // 3. Reading & Community Group
                    item(key = "group_reading") {
                        IgngGroupedSection(title = "阅读与互动") {
                            IgngListRow(
                                title = "阅读历史",
                                subtitle = "查看最近读过的小说与漫画并继续阅读",
                                icon = Icons.Outlined.History,
                                onClick = onOpenHistory,
                            )
                            IgngHairlineDivider()
                            IgngListRow(
                                title = "阅读统计",
                                subtitle = "近 30 天阅读时长曲线、连续打卡与品类分布",
                                icon = Icons.Outlined.Description,
                                onClick = onOpenStats,
                            )
                            IgngHairlineDivider()
                            IgngListRow(
                                title = "关注的作者",
                                subtitle = if (followingCount > 0) "已关注 $followingCount 位创作者" else "查看并管理关注的创作者",
                                icon = Icons.Outlined.PeopleOutline,
                                onClick = onOpenFollowedAuthors,
                            )
                            IgngHairlineDivider()
                            IgngListRow(
                                title = "我的申诉与审核记录",
                                subtitle = "查看书评/评分审核状态并提交申诉",
                                icon = Icons.Outlined.Gavel,
                                onClick = onOpenAppeals,
                            )
                            IgngHairlineDivider()
                            IgngListRow(
                                title = "前往创作中心",
                                subtitle = "在 Web 创作后台管理作品、章节与设定集",
                                icon = Icons.Outlined.Create,
                                trailing = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = "外部打开",
                                        tint = colors.textMuted,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                onClick = {
                                    val url = bootstrap?.urls?.bbsDashUrl?.takeIf { it.isNotBlank() }
                                        ?: container.endpoints.bbsDashBaseUrl
                                    IgngBrowserLauncher.openExternalUrl(context, url, colors.isDark)
                                },
                            )
                        }
                    }

                    // 4. Reader Preferences & App Settings Group
                    item(key = "group_preferences") {
                        IgngGroupedSection(title = "阅读偏好与应用设置") {
                            IgngListRow(
                                title = "默认阅读偏好",
                                subtitle = "字号、纸张主题、翻页方式、音量键与漫画模式",
                                icon = Icons.Outlined.Tune,
                                onClick = onOpenDefaultReaderPrefs,
                            )
                            IgngHairlineDivider()
                            IgngListRow(
                                title = "账户、安全与应用设置",
                                subtitle = "多账号切换、头像昵称、登录设备、外观缓存与更新",
                                icon = Icons.Outlined.Settings,
                                trailing = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (hasSilentUpdate) {
                                            IgngUpdateDotBadge()
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = colors.textMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                },
                                onClick = onOpenSettings,
                            )
                        }
                    }

                    // 5. Community Rules & Policies
                    item(key = "group_about") {
                        IgngGroupedSection(title = "规范与条款") {
                            IgngListRow(
                                title = "IGNG Ink 社区规则",
                                subtitle = "阅读分级、剧透礼仪与 AI 创作事实声明说明",
                                icon = Icons.Outlined.Policy,
                                trailing = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = null,
                                        tint = colors.textMuted,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                onClick = {
                                    IgngBrowserLauncher.openExternalUrl(context, container.endpoints.rulesWebUrl(), colors.isDark)
                                },
                            )
                            IgngHairlineDivider()
                            IgngListRow(
                                title = "服务条款与隐私说明",
                                subtitle = "IGNG Ink 用户协议",
                                icon = Icons.Outlined.Description,
                                trailing = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = null,
                                        tint = colors.textMuted,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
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
 * Unified App Settings Screen mirroring BBS/MC:
 * Account Vault, Profile Identity, compact Devices Security entry (delegated), Appearance/Motion,
 * Default Reader Preferences entry, Cache, App Updater, and About Card.
 */
@Composable
fun InkSettingsScreen(
    container: InkAppContainer,
    onBack: () -> Unit,
    onOpenLoginDevices: () -> Unit,
    onOpenDefaultReaderPrefs: () -> Unit,
    onSignIn: () -> Unit,
    onAddAccount: () -> Unit,
    onSyncFamilyAccount: (FamilySharedAccountHint) -> Unit,
    onShowMessage: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val prefs by container.settingsRepository.preferences.collectAsState(initial = InkAppPreferences())
    val accounts by container.accounts.collectAsState()
    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val familyAccounts by container.familyAccounts.collectAsState()
    val bootstrap by container.bootstrap.collectAsState()
    val updateSnapshot by container.appUpdateManager.snapshot.collectAsState()

    var cacheBreakdown by remember { mutableStateOf(InkCacheBreakdown(0L, 0L, 0L, 0L)) }
    var clearingCache by remember { mutableStateOf(false) }
    var showUpdateSheet by remember { mutableStateOf(false) }

    var usernameInput by remember(activeAccount?.username) { mutableStateOf(activeAccount?.username.orEmpty()) }
    var uploadingAvatar by remember { mutableStateOf(false) }
    var savingUsername by remember { mutableStateOf(false) }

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

    LaunchedEffect(Unit) {
        cacheBreakdown = container.cacheBreakdown()
        container.syncFamilyAccountsAndAutoSignIn()
    }

    LifecycleResumeEffect(Unit) {
        container.appUpdateManager.onResumeHost()
        onPauseOrDispose { }
    }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            uploadingAvatar = true
            val payload = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
                    Triple(bytes, mime, "avatar_${System.currentTimeMillis()}.jpg")
                }.getOrNull()
            }
            if (payload != null) {
                when (val r = container.accountRepository.uploadAvatar(payload.third, payload.second, payload.first)) {
                    is ApiResult.Success -> {
                        container.sessionManager.updateActiveProfile(avatarUrl = r.data.avatarUrl)
                        container.refreshBootstrap(force = true)
                        onShowMessage("头像已更新并同步")
                    }
                    is ApiResult.Failure -> onShowMessage(r.error.message)
                }
            } else {
                onShowMessage("无法读取所选图片")
            }
            uploadingAvatar = false
        }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    IgngAmbientCanvas {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            IgngTopBar(title = "设置", onBack = onBack)
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = 24.dp + navBottom,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // 1. Multi-Account Vault + Family SSO
                item(key = "accounts") {
                    IgngAccountVaultCard(
                        activeAccount = activeAccount,
                        accounts = accounts,
                        sessionAuthStatus = sessionAuthStatus,
                        familyAccounts = familyAccounts,
                        onSignIn = onSignIn,
                        onAddAccount = onAddAccount,
                        onSyncFamilyAccount = onSyncFamilyAccount,
                        onSwitchAccount = { uid ->
                            scope.launch {
                                container.switchAccount(uid)
                                onShowMessage("已切换当前账户")
                            }
                        },
                        onRemoveAccount = { uid ->
                            container.removeAccount(uid)
                            onShowMessage("已移除该账户记录")
                        },
                        onLogoutActive = {
                            activeAccount?.userId?.let { userId ->
                                scope.launch {
                                    if (container.activeAccount.value?.userId != userId) return@launch
                                    val revoked = container.logoutActive(userId)
                                    onShowMessage(if (revoked) "已退出当前账户" else "已在本机退出，请稍后在登录设备中确认")
                                }
                            }
                        },
                    )
                }

                // 2. Profile Identity & Compact Login Devices Entry
                if (authed) {
                    item(key = "profile_identity") {
                        IgngProfileIdentityCard(
                            activeAccount = activeAccount!!,
                            avatarUrlOverride = bootstrap?.viewer?.user?.avatarUrl ?: activeAccount?.avatarUrl,
                            usernameInput = usernameInput,
                            onUsernameChange = { usernameInput = it },
                            uploadingAvatar = uploadingAvatar,
                            savingUsername = savingUsername,
                            onPickAvatar = {
                                avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            onSaveUsername = {
                                val next = usernameInput.trim()
                                if (next.isEmpty()) return@IgngProfileIdentityCard
                                scope.launch {
                                    savingUsername = true
                                    when (val r = container.accountRepository.updateUsername(next)) {
                                        is ApiResult.Success -> {
                                            container.sessionManager.updateActiveProfile(username = r.data.username)
                                            container.refreshBootstrap(force = true)
                                            onShowMessage("用户名已更新")
                                        }
                                        is ApiResult.Failure -> onShowMessage(r.error.message)
                                    }
                                    savingUsername = false
                                }
                            },
                        )
                    }

                    item(key = "devices") {
                        IgngDevicesSecurityEntryCard(
                            devices = devicesController.devices,
                            totalCount = devicesController.totalCount,
                            loading = devicesController.isInitialLoading,
                            error = devicesController.error,
                            onClick = onOpenLoginDevices,
                        )
                    }
                }

                // 3. Appearance, Motion & Haptics
                item(key = "appearance") {
                    IgngAppearanceMotionSettingsCard(
                        themeMode = prefs.themeMode,
                        motionIntensity = prefs.motionIntensity,
                        hapticsEnabled = prefs.hapticsEnabled,
                        onThemeModeChange = { mode ->
                            scope.launch { container.settingsRepository.updatePreferences { it.copy(themeMode = mode) } }
                        },
                        onMotionIntensityChange = { intensity ->
                            scope.launch { container.settingsRepository.updatePreferences { it.copy(motionIntensity = intensity) } }
                        },
                        onHapticsEnabledChange = { enabled ->
                            scope.launch { container.settingsRepository.updatePreferences { it.copy(hapticsEnabled = enabled) } }
                        },
                    )
                }

                // 4. Default Reader Preferences Shortcut
                item(key = "reader_defaults") {
                    IgngNavRowTile(
                        title = "默认阅读器排版与交互",
                        subtitle = "${prefs.readerThemeId.label} · ${prefs.fontSizeSp.toInt()}sp · ${prefs.novelFlipMode.label} / ${prefs.comicReadMode.label}",
                        icon = Icons.Outlined.Tune,
                        onClick = onOpenDefaultReaderPrefs,
                    )
                }

                // 5. Local Cache, Self-Update & About
                item(key = "cache") {
                    val subtitle = if (cacheBreakdown.totalBytes > 0L) {
                        "封面 ${InkFormatters.formatFileSize(cacheBreakdown.coverBytes)} · 图漫 ${InkFormatters.formatFileSize(cacheBreakdown.contentImageBytes)} · 章节数据 ${InkFormatters.formatFileSize(cacheBreakdown.dataBytes)}"
                    } else {
                        "书架封面、正文插图、预读章节与更新缓存"
                    }
                    IgngCacheCard(
                        cacheBytes = cacheBreakdown.totalBytes,
                        subtitlePrefix = subtitle,
                        clearing = clearingCache,
                        onClearCache = {
                            scope.launch {
                                clearingCache = true
                                container.clearAllCaches()
                                cacheBreakdown = container.cacheBreakdown()
                                clearingCache = false
                                onShowMessage("本地缓存已清理")
                            }
                        },
                    )
                }

                item(key = "app_update") {
                    IgngAppUpdateCard(
                        snapshot = updateSnapshot,
                        onCheckNow = { container.appUpdateManager.checkForUpdatesAsync(manual = true) },
                        onStartUpdate = { container.appUpdateManager.startOneClickUpdate() },
                        onCancelDownload = { container.appUpdateManager.cancelDownload() },
                        onOpenInstallPermission = {
                            container.appUpdateManager.openInstallPermissionSettings().onFailure {
                                onShowMessage("无法打开系统安装权限设置，请在系统应用设置中手动开启")
                            }
                        },
                        onTogglePrerelease = { enabled -> container.appUpdateManager.setIncludePrerelease(enabled) },
                        onOpenReleasePage = { url -> IgngBrowserLauncher.openExternalUrl(context, url, colors.isDark) },
                        onOpenDetails = { showUpdateSheet = true },
                    )
                }

                item(key = "about") {
                    IgngAboutAppCard(
                        appName = "IGNG Ink",
                        packageName = "net.igng.ink",
                        versionName = container.appVersion,
                        versionCode = container.appVersionCode,
                    )
                }
            }
        }
    }

    if (showUpdateSheet) {
        updateSnapshot.activeRelease?.let { release ->
            IgngAppUpdateSheet(
                snapshot = updateSnapshot,
                release = release,
                onDismiss = { showUpdateSheet = false },
                onStartUpdate = { container.appUpdateManager.startOneClickUpdate() },
                onCancelDownload = { container.appUpdateManager.cancelDownload() },
                onOpenInstallPermission = {
                    container.appUpdateManager.openInstallPermissionSettings().onFailure {
                        onShowMessage("无法打开系统安装权限设置，请在系统应用设置中手动开启")
                    }
                },
                onOpenReleasePage = { url -> IgngBrowserLauncher.openExternalUrl(context, url, colors.isDark) },
            )
        }
    }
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
