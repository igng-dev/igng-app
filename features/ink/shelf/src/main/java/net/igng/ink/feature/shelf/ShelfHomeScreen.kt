package net.igng.ink.feature.shelf

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import java.time.Instant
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
import net.igng.core.designsystem.IgngFamilySsoBanner
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngHapticKind
import net.igng.core.designsystem.IgngListRow
import net.igng.core.designsystem.IgngLoadingBlock
import net.igng.core.designsystem.IgngPullToRefreshBox
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.rememberIgngHaptics
import net.igng.core.model.FamilySharedAccountHint
import net.igng.core.model.SessionAuthStatus
import net.igng.core.network.ApiResult
import net.igng.ink.common.InkCoverArt
import net.igng.ink.common.InkOfflineDownloadSheet
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkCachePolicies
import net.igng.ink.core.data.InkCacheTags
import net.igng.ink.core.data.InkDiskCodecs
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkDownloadTaskState
import net.igng.ink.core.model.InkFollowingUpdateDto
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkLibraryDto
import net.igng.ink.core.model.InkLibraryFavoriteDto
import net.igng.ink.core.model.InkLibraryProgressDto
import net.igng.ink.core.model.InkMediaDeliveryDto
import net.igng.ink.core.model.InkOfflineWorkSummary
import net.igng.ink.core.model.InkViewMode
import net.igng.ink.core.model.InkWorkDetailDto

private enum class ShelfFilter(val label: String) {
    ALL("全部收藏"),
    OWNED("我的作品"),
    INVITED("受邀作品"),
    DOWNLOADED("已下载"),
    UPDATED("有更新"),
    NOVEL("小说"),
    COMIC("漫画"),
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShelfHomeScreen(
    container: InkAppContainer,
    bottomPadding: Dp,
    onOpenReader: (workId: Int, nodeId: String?) -> Unit,
    onOpenWorkDetail: (workId: Int) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenExploreNovels: () -> Unit,
    onOpenExploreComics: () -> Unit,
    onLogin: () -> Unit,
    onSyncFamilyAccount: (FamilySharedAccountHint) -> Unit,
    onShowMessage: (String) -> Unit = {},
) {
    val colors = IgngTheme.colors
    val haptics = rememberIgngHaptics()
    val scope = rememberCoroutineScope()
    val prefs by container.settingsRepository.preferences.collectAsState(initial = InkAppPreferences())
    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val familyAccounts by container.familyAccounts.collectAsState()

    val isAuthenticated = activeAccount != null && sessionAuthStatus == SessionAuthStatus.ACTIVE
    val scopedUserId = if (isAuthenticated) activeAccount?.userId else null
    val stamp by container.swrCache.sessionStamp.collectAsState()
    val localHistory by androidx.compose.runtime.key(scopedUserId) {
        remember(scopedUserId) { container.settingsRepository.localReadHistoryFlow(scopedUserId) }
            .collectAsState(initial = emptyList())
    }

    val (libraryState, libraryHandle) = rememberConditionalSwrResource<InkLibraryDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.LIBRARY,
        scope = IgngCacheScope.USER_ONLY,
        policy = InkCachePolicies.Shelf,
        tags = setOf(InkCacheTags.LIBRARY),
        diskCodec = InkDiskCodecs.LIBRARY,
        enabled = isAuthenticated,
        slotKey = "ink_shelf_library",
    ) { etag ->
        container.libraryRepository.getLibraryConditional(ifNoneMatch = etag).toConditionalFetchResult()
    }

    LaunchedEffect(libraryState.data) {
        libraryState.data?.let { lib ->
            container.reconcileLibrarySnapshot(lib)
            container.prefetchShelfCovers(lib)
        }
    }

    var filter by remember(stamp) { mutableStateOf(ShelfFilter.ALL) }
    val personalTab = filter == ShelfFilter.OWNED || filter == ShelfFilter.INVITED
    val canManage = !personalTab && filter != ShelfFilter.DOWNLOADED
    var manageMode by remember(stamp) { mutableStateOf(false) }
    var selectedIds by remember(stamp) { mutableStateOf<Set<Int>>(emptySet()) }
    var actionSheetBook by remember(stamp) { mutableStateOf<InkLibraryFavoriteDto?>(null) }
    var showUpdatesSheet by remember(stamp) { mutableStateOf(false) }
    var batchBusy by remember(stamp) { mutableStateOf(false) }
    var downloadSheetWork by remember(stamp) { mutableStateOf<InkWorkDetailDto?>(null) }

    val offlineCatalog by container.offlineStorage.catalog.collectAsState()
    val completedByWork by container.offlineStorage.completedNodesByWork.collectAsState()
    val downloadTasks by container.offlineDownloadManager.tasks.collectAsState()
    val offlineWorks = remember(offlineCatalog) {
        offlineCatalog.values.sortedByDescending { it.updatedAtMs }
    }
    val hasActiveDownloads = remember(downloadTasks) {
        downloadTasks.values.any { it.isActive }
    }

    val library = if (isAuthenticated) libraryState.data else null
    val favorites = library?.favorites.orEmpty()
    val cloudProgress = library?.progress.orEmpty()
    val followingUpdates = library?.followingUpdates.orEmpty()

    val progressByWorkId = remember(cloudProgress) { cloudProgress.associateBy { it.work.id } }
    val localByWorkId = remember(localHistory) { localHistory.associateBy { it.workId } }
    val updatedCount = remember(favorites) { favorites.count { it.hasUpdate && it.available } }

    val owned = remember(library?.personalWorks) { library?.personalBooks(owned = true).orEmpty() }
    val invited = remember(library?.personalWorks) { library?.personalBooks(owned = false).orEmpty() }
    val visibleBooks = remember(favorites, owned, invited, filter, offlineCatalog) {
        when (filter) {
            ShelfFilter.ALL -> favorites
            ShelfFilter.OWNED -> owned
            ShelfFilter.INVITED -> invited
            ShelfFilter.DOWNLOADED -> favorites.filter { it.id in offlineCatalog }
            ShelfFilter.UPDATED -> favorites.filter { it.hasUpdate && it.available }
            ShelfFilter.NOVEL -> favorites.filter { !it.isGallery }
            ShelfFilter.COMIC -> favorites.filter { it.isGallery }
        }
    }

    // Most recent reading item (cloud + unsynced local offline fallback when logged in; local record when guest)
    val latestProgress = remember(isAuthenticated, library) {
        if (isAuthenticated && cloudProgress.isNotEmpty()) {
            cloudProgress.firstOrNull { it.work.available && library?.allowsResume(it.work.id) == true }
        } else {
            null
        }
    }
    val latestPendingLocal = remember(isAuthenticated, localHistory, library) {
        if (isAuthenticated) {
            localHistory.firstOrNull {
                it.pendingSync && !it.nodeId.isNullOrBlank() && library?.allowsResume(it.workId) == true
            }
        } else {
            null
        }
    }
    val preferPendingLocalHero = remember(latestPendingLocal, latestProgress) {
        if (latestPendingLocal == null) {
            false
        } else if (latestProgress == null) {
            true
        } else {
            val cloudMs = latestProgress.lastReadAt
                ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
                ?: 0L
            latestPendingLocal.updatedAtMs > cloudMs
        }
    }
    val latestGuestRecord = remember(isAuthenticated, localHistory) {
        if (!isAuthenticated) localHistory.firstOrNull() else null
    }

    fun openFavoriteToRead(item: InkLibraryFavoriteDto) {
        if (!item.available) {
            actionSheetBook = item
            return
        }
        if (!personalTab && item.hasUpdate && isAuthenticated && !item.limited) {
            scope.launch { container.libraryRepository.markSeen(item.id) }
        }
        val pendingLocalNode = localByWorkId[item.id]?.takeIf { it.pendingSync }?.nodeId?.takeIf { it.isNotBlank() }
        val progNode = progressByWorkId[item.id]?.targetNodeId?.takeIf { it.isNotBlank() }
        val targetNode = pendingLocalNode ?: progNode ?: item.progressNodeId ?: item.firstNodeId
        if (!targetNode.isNullOrBlank()) {
            onOpenReader(item.id, targetNode)
        } else {
            onOpenWorkDetail(item.id)
        }
    }

    IgngAmbientCanvas {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // Single-row clean top bar (Fanqie / Qidian bookshelf header)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (manageMode) "已选 ${selectedIds.size} 本" else "书架",
                        style = IgngTheme.type.pageTitle,
                        color = colors.textPrimary,
                    )
                    if (!manageMode && visibleBooks.isNotEmpty()) {
                        Text(
                            text = "${visibleBooks.size}",
                            style = IgngTheme.type.caption,
                            color = colors.textMuted,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (manageMode) {
                        IgngButton(
                            text = "完成",
                            style = IgngButtonStyle.Secondary,
                            onClick = {
                                manageMode = false
                                selectedIds = emptySet()
                            },
                        )
                    } else {
                        IconButton(onClick = onOpenSearch) {
                            Icon(Icons.Outlined.Search, contentDescription = "搜索作品", tint = colors.textPrimary)
                        }
                        IconButton(onClick = onOpenDownloads) {
                            Icon(
                                imageVector = Icons.Outlined.DownloadForOffline,
                                contentDescription = "离线下载",
                                tint = if (hasActiveDownloads) colors.accent else colors.textPrimary,
                            )
                        }
                        IconButton(onClick = onOpenHistory) {
                            Icon(Icons.Outlined.History, contentDescription = "阅读历史", tint = colors.textPrimary)
                        }
                        IconButton(
                            onClick = {
                                val next = if (prefs.shelfViewMode == InkViewMode.GRID) InkViewMode.LIST else InkViewMode.GRID
                                scope.launch {
                                    container.settingsRepository.updatePreferences { it.copy(shelfViewMode = next) }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (prefs.shelfViewMode == InkViewMode.GRID) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                                contentDescription = "切换视图",
                                tint = colors.textPrimary,
                            )
                        }
                        if (canManage && favorites.isNotEmpty()) {
                            IconButton(onClick = { manageMode = true }) {
                                Icon(Icons.Outlined.Edit, contentDescription = "书架管理", tint = colors.textPrimary)
                            }
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                IgngPullToRefreshBox(
                    isRefreshing = libraryState.isUserRefreshing,
                    isRevalidating = false,
                    onRefresh = {
                        container.syncFamilyAccountsAndAutoSignIn(forceRetry = true)
                        if (isAuthenticated) {
                            scope.launch {
                                container.syncPendingLocalProgress()
                                container.syncPendingLocalBookmarks()
                                libraryHandle.refresh()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = bottomPadding + if (manageMode) 76.dp else 20.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Guest mode 1-tap Family SSO or login nudge
                        if (!isAuthenticated) {
                            if (familyAccounts.isNotEmpty()) {
                                item(key = "family_sso") {
                                    IgngFamilySsoBanner(
                                        familyAccounts = familyAccounts,
                                        onContinueWithFamilyAccount = onSyncFamilyAccount,
                                        title = "一键同步云端书架",
                                        subtitle = "检测到同机已登录的 IGNG 家族账号，免密同步追更与阅读进度",
                                    )
                                }
                            } else {
                                item(key = "guest_banner") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(colors.tile)
                                            .border(0.75.dp, colors.line, RoundedCornerShape(12.dp))
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("登录同步云端书架", style = IgngTheme.type.bodyMedium, color = colors.textPrimary)
                                            Text("跨设备保存追更红点、章节进度与阅读统计", style = IgngTheme.type.caption, color = colors.textSecondary)
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        IgngButton(text = "登录", onClick = onLogin)
                                    }
                                }
                            }
                        }

                        // Continue Reading Card (pending local offline progress, cloud progress, or local guest record)
                        if (preferPendingLocalHero && latestPendingLocal != null && !manageMode) {
                            item(key = "continue_pending_local") {
                                val ratio = if (latestPendingLocal.nodeIndex != null && latestPendingLocal.nodeTotal != null && latestPendingLocal.nodeTotal!! > 0) {
                                    (latestPendingLocal.nodeIndex!!.toFloat() / latestPendingLocal.nodeTotal!!.toFloat()).coerceIn(0f, 1f)
                                } else null
                                val remote = progressByWorkId[latestPendingLocal.workId]?.work
                                val favorite = favorites.firstOrNull { it.id == latestPendingLocal.workId }
                                    ?: library?.personalWorks?.firstOrNull { it.id == latestPendingLocal.workId }
                                val limited = remote?.limited == true || favorite?.limited == true
                                ContinueReadingCard(
                                    title = remote?.title ?: favorite?.title ?: latestPendingLocal.title,
                                    coverUrl = when {
                                        remote != null -> remote.coverUrl
                                        favorite != null -> favorite.coverUrl
                                        else -> latestPendingLocal.coverUrl
                                    },
                                    workId = latestPendingLocal.workId,
                                    coverDelivery = if (remote != null) remote.coverDelivery else favorite?.coverDelivery,
                                    limited = limited,
                                    isGallery = latestPendingLocal.type == "GALLERY",
                                    chapterLabel = if (limited) "继续阅读" else latestPendingLocal.nodeTitle ?: "继续阅读",
                                    progressRatio = ratio,
                                    durationSec = latestPendingLocal.seconds,
                                    endpoints = container.endpoints,
                                    onContinue = { onOpenReader(latestPendingLocal.workId, latestPendingLocal.nodeId) },
                                    onOpenDetail = { onOpenWorkDetail(latestPendingLocal.workId) },
                                )
                            }
                        } else if (latestProgress != null && !manageMode) {
                            item(key = "continue_cloud") {
                                val localPending = localByWorkId[latestProgress.work.id]?.takeIf { it.pendingSync }
                                ContinueReadingCard(
                                    title = latestProgress.work.title,
                                    coverUrl = latestProgress.work.coverUrl,
                                    workId = latestProgress.work.id,
                                    coverDelivery = latestProgress.work.coverDelivery,
                                    limited = latestProgress.work.limited,
                                    isGallery = latestProgress.work.isGallery,
                                    chapterLabel = if (latestProgress.work.limited) "继续阅读"
                                        else localPending?.nodeTitle ?: latestProgress.nodeTitle ?: "继续阅读",
                                    progressRatio = latestProgress.progressRatio,
                                    durationSec = maxOf(latestProgress.seconds, localPending?.seconds ?: 0),
                                    endpoints = container.endpoints,
                                    onContinue = {
                                        onOpenReader(
                                            latestProgress.work.id,
                                            localPending?.nodeId ?: latestProgress.targetNodeId,
                                        )
                                    },
                                    onOpenDetail = { onOpenWorkDetail(latestProgress.work.id) },
                                )
                            }
                        } else if (latestGuestRecord != null && !manageMode) {
                            item(key = "continue_guest") {
                                val ratio = if (latestGuestRecord.nodeIndex != null && latestGuestRecord.nodeTotal != null && latestGuestRecord.nodeTotal!! > 0) {
                                    (latestGuestRecord.nodeIndex!!.toFloat() / latestGuestRecord.nodeTotal!!.toFloat()).coerceIn(0f, 1f)
                                } else null
                                ContinueReadingCard(
                                    title = latestGuestRecord.title,
                                    coverUrl = latestGuestRecord.coverUrl,
                                    isGallery = latestGuestRecord.type == "GALLERY",
                                    chapterLabel = latestGuestRecord.nodeTitle ?: "本机续读",
                                    progressRatio = ratio,
                                    durationSec = latestGuestRecord.seconds,
                                    endpoints = container.endpoints,
                                    onContinue = { onOpenReader(latestGuestRecord.workId, latestGuestRecord.nodeId) },
                                    onOpenDetail = { onOpenWorkDetail(latestGuestRecord.workId) },
                                )
                            }
                        }

                        // Followed author updates lightweight banner
                        if (followingUpdates.isNotEmpty() && !manageMode) {
                            item(key = "following_updates") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.accentSoft)
                                        .clickable { showUpdatesSheet = true }
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "关注作者最近更新了 ${followingUpdates.size} 部作品",
                                        style = IgngTheme.type.caption,
                                        color = colors.accent,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        // Filter chip strip
                        if (isAuthenticated || offlineWorks.isNotEmpty()) {
                            item(key = "shelf_filters") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ShelfFilter.entries.forEach { tab ->
                                        if ((!isAuthenticated || manageMode) && (tab == ShelfFilter.OWNED || tab == ShelfFilter.INVITED)) return@forEach
                                        if (manageMode && tab == ShelfFilter.DOWNLOADED) return@forEach
                                        val selected = filter == tab
                                        val label = when {
                                            tab == ShelfFilter.OWNED -> "我的作品 (${owned.size})"
                                            tab == ShelfFilter.INVITED -> "受邀作品 (${invited.size})"
                                            tab == ShelfFilter.UPDATED && updatedCount > 0 -> "${tab.label} ($updatedCount)"
                                            tab == ShelfFilter.DOWNLOADED && offlineWorks.isNotEmpty() -> "${tab.label} (${offlineWorks.size})"
                                            else -> tab.label
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (selected) colors.accent else colors.tile)
                                                .border(0.75.dp, if (selected) colors.accent else colors.line, RoundedCornerShape(8.dp))
                                                .clickable { filter = tab }
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Text(
                                                text = label,
                                                style = IgngTheme.type.caption,
                                                color = if (selected) colors.onAccent else colors.textSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Main shelf body
                        when {
                            filter == ShelfFilter.DOWNLOADED -> {
                                if (offlineWorks.isEmpty()) {
                                    item(key = "offline_empty") {
                                        IgngEmptyTile(
                                            title = "暂无离线作品",
                                            subtitle = "在作品详情页或阅读器菜单点击「离线下载」，无网络时也能直接打开阅读。",
                                            actionLabel = "打开离线管理",
                                            onAction = onOpenDownloads,
                                        )
                                    }
                                } else {
                                    items(offlineWorks, key = { "shelf_offline_${it.workId}" }) { off ->
                                        val localRec = localByWorkId[off.workId]
                                        val prog = progressByWorkId[off.workId]
                                        val task = downloadTasks[off.workId]
                                        ShelfOfflineSummaryRow(
                                            summary = off,
                                            task = task,
                                            chapterHint = localRec?.nodeTitle ?: prog?.nodeTitle,
                                            endpoints = container.endpoints,
                                            onClick = {
                                                scope.launch {
                                                    val completed = completedByWork[off.workId].orEmpty()
                                                    val candidate = localRec?.nodeId?.takeIf { it.isNotBlank() }
                                                        ?: prog?.targetNodeId?.takeIf { it.isNotBlank() }
                                                    val targetNode = if (candidate != null && (completed.isEmpty() || candidate in completed || container.isNetworkConnected())) {
                                                        candidate
                                                    } else {
                                                        container.offlineStorage.readWorkDetail(off.workId)
                                                            ?.readableDirectoryNodes()
                                                            ?.firstOrNull { it.id in completed }
                                                            ?.id
                                                            ?: completed.firstOrNull()
                                                            ?: candidate
                                                    }
                                                    onOpenReader(off.workId, targetNode)
                                                }
                                            },
                                            onOpenDetail = { onOpenWorkDetail(off.workId) },
                                        )
                                    }
                                }
                            }
                            isAuthenticated && libraryState.isInitialLoading && offlineWorks.isEmpty() -> {
                                item(key = "loading") { IgngLoadingBlock() }
                            }
                            isAuthenticated && libraryState.error != null && visibleBooks.isEmpty() -> {
                                item(key = "error") {
                                    IgngErrorTile(
                                        title = "书架加载失败",
                                        message = libraryState.error ?: "网络异常",
                                        onRetry = { libraryHandle.refresh() },
                                    )
                                }
                                if (offlineWorks.isNotEmpty()) {
                                    item(key = "offline_fallback_header") {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text("本机离线书库 (${offlineWorks.size})", style = IgngTheme.type.sectionTitle, color = colors.textPrimary)
                                            Text(
                                                text = "管理",
                                                style = IgngTheme.type.caption,
                                                color = colors.accent,
                                                modifier = Modifier.clickable(onClick = onOpenDownloads),
                                            )
                                        }
                                    }
                                    items(offlineWorks, key = { "err_offline_${it.workId}" }) { off ->
                                        ShelfOfflineSummaryRow(
                                            summary = off,
                                            task = downloadTasks[off.workId],
                                            chapterHint = localByWorkId[off.workId]?.nodeTitle,
                                            endpoints = container.endpoints,
                                            onClick = { onOpenReader(off.workId, localByWorkId[off.workId]?.nodeId ?: completedByWork[off.workId]?.firstOrNull()) },
                                            onOpenDetail = { onOpenWorkDetail(off.workId) },
                                        )
                                    }
                                }
                            }
                            !isAuthenticated -> {
                                if (offlineWorks.isNotEmpty()) {
                                    item(key = "guest_offline_header") {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text("本机离线作品 (${offlineWorks.size})", style = IgngTheme.type.sectionTitle, color = colors.textPrimary)
                                            Text(
                                                text = "管理",
                                                style = IgngTheme.type.caption,
                                                color = colors.accent,
                                                modifier = Modifier.clickable(onClick = onOpenDownloads),
                                            )
                                        }
                                    }
                                    items(offlineWorks, key = { "guest_offline_${it.workId}" }) { off ->
                                        ShelfOfflineSummaryRow(
                                            summary = off,
                                            task = downloadTasks[off.workId],
                                            chapterHint = localByWorkId[off.workId]?.nodeTitle,
                                            endpoints = container.endpoints,
                                            onClick = { onOpenReader(off.workId, localByWorkId[off.workId]?.nodeId ?: completedByWork[off.workId]?.firstOrNull()) },
                                            onOpenDetail = { onOpenWorkDetail(off.workId) },
                                        )
                                    }
                                }
                                if (localHistory.isEmpty() && offlineWorks.isEmpty()) {
                                    item(key = "guest_empty") {
                                        ShelfEmptyGuide(
                                            title = "书架还有空位",
                                            subtitle = "挑一本喜欢的小说或漫画开始读，本机会自动记录进度。",
                                            onExploreNovels = onOpenExploreNovels,
                                            onExploreComics = onOpenExploreComics,
                                        )
                                    }
                                } else if (localHistory.isNotEmpty()) {
                                    item(key = "guest_header") {
                                        Text("本机最近阅读", style = IgngTheme.type.sectionTitle, color = colors.textPrimary)
                                    }
                                    items(localHistory, key = { "guest_${it.workId}" }) { rec ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(colors.tile)
                                                .border(0.75.dp, colors.line, RoundedCornerShape(10.dp))
                                                .clickable { onOpenReader(rec.workId, rec.nodeId) }
                                                .padding(10.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            InkCoverArt(
                                                coverUrl = rec.coverUrl,
                                                title = rec.title,
                                                isGallery = rec.type == "GALLERY",
                                                endpoints = container.endpoints,
                                                cornerRadius = 6.dp,
                                                modifier = Modifier.width(50.dp),
                                            )
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(rec.title, style = IgngTheme.type.bodyMedium, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(
                                                    text = rec.nodeTitle ?: "继续阅读",
                                                    style = IgngTheme.type.caption,
                                                    color = colors.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = "继续阅读", tint = colors.accent)
                                        }
                                    }
                                }
                            }
                            personalTab && visibleBooks.isEmpty() -> {
                                item(key = "empty_personal") {
                                    IgngEmptyTile(
                                        title = if (filter == ShelfFilter.OWNED) "暂无我的作品" else "暂无受邀作品",
                                        subtitle = if (filter == ShelfFilter.OWNED) "发布后的作品会在这里显示，无需加入收藏。"
                                            else "作者邀请你查看的作品会在这里显示，无需加入收藏。",
                                    )
                                }
                            }
                            visibleBooks.isEmpty() -> {
                                item(key = "empty_shelf") {
                                    ShelfEmptyGuide(
                                        title = if (favorites.isEmpty()) "书架还有空位" else "当前筛选下暂无作品",
                                        subtitle = if (favorites.isEmpty()) {
                                            "去小说或漫画书城挑一本好故事加入书架吧。"
                                        } else {
                                            "试试切换「全部收藏」查看已收藏的作品。"
                                        },
                                        onExploreNovels = onOpenExploreNovels,
                                        onExploreComics = onOpenExploreComics,
                                    )
                                }
                            }
                            prefs.shelfViewMode == InkViewMode.GRID -> {
                                val rows = visibleBooks.chunked(3)
                                items(rows, key = { chunk -> "row_${chunk.joinToString("_") { it.id.toString() }}" }) { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        rowItems.forEach { book ->
                                            val prog = progressByWorkId[book.id]
                                            val localRec = localByWorkId[book.id]
                                            val selected = selectedIds.contains(book.id)
                                            ShelfGridBookCell(
                                                book = book,
                                                progress = prog,
                                                hasSyncConflict = localRec?.conflictPending == true,
                                                offlineSummary = offlineCatalog[book.id],
                                                activeTask = downloadTasks[book.id],
                                                endpoints = container.endpoints,
                                                manageMode = manageMode,
                                                selected = selected,
                                                onClick = {
                                                    if (manageMode) {
                                                        selectedIds = if (selected) selectedIds - book.id else selectedIds + book.id
                                                    } else {
                                                        openFavoriteToRead(book)
                                                    }
                                                },
                                                onLongClick = {
                                                    haptics(IgngHapticKind.Confirm)
                                                    if (!manageMode) actionSheetBook = book
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(3 - rowItems.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                            else -> {
                                items(visibleBooks, key = { "list_${it.id}" }) { book ->
                                    val prog = progressByWorkId[book.id]
                                    val localRec = localByWorkId[book.id]
                                    val selected = selectedIds.contains(book.id)
                                    ShelfListBookRow(
                                        book = book,
                                        progress = prog,
                                        hasSyncConflict = localRec?.conflictPending == true,
                                        offlineSummary = offlineCatalog[book.id],
                                        activeTask = downloadTasks[book.id],
                                        endpoints = container.endpoints,
                                        manageMode = manageMode,
                                        selected = selected,
                                        onClick = {
                                            if (manageMode) {
                                                selectedIds = if (selected) selectedIds - book.id else selectedIds + book.id
                                            } else {
                                                openFavoriteToRead(book)
                                            }
                                        },
                                        onLongClick = {
                                            haptics(IgngHapticKind.Confirm)
                                            if (!manageMode) actionSheetBook = book
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // Batch manage floating bottom action bar
                if (manageMode && canManage) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = bottomPadding + 10.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.tile)
                            .border(1.dp, colors.lineStrong, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (selectedIds.size == visibleBooks.size) "取消全选" else "全选",
                            style = IgngTheme.type.bodyMedium,
                            color = colors.accent,
                            modifier = Modifier.clickable {
                                selectedIds = if (selectedIds.size == visibleBooks.size) {
                                    emptySet()
                                } else {
                                    visibleBooks.map { it.id }.toSet()
                                }
                            },
                        )
                        IgngButton(
                            text = if (batchBusy) "移出中…" else "移出书架 (${selectedIds.size})",
                            style = IgngButtonStyle.Danger,
                            enabled = selectedIds.isNotEmpty() && !batchBusy,
                            onClick = {
                                scope.launch {
                                    batchBusy = true
                                    val idsToRemove = selectedIds.intersect(favorites.map { it.id }.toSet())
                                    idsToRemove.forEach { wid ->
                                        if (stamp != container.swrCache.sessionStamp.value) return@launch
                                        container.libraryRepository.setFavorite(wid, false)
                                    }
                                    selectedIds = emptySet()
                                    manageMode = false
                                    batchBusy = false
                                    libraryHandle.silentRefresh()
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    // Long-press quick action sheet (Qidian / Fanqie style)
    visibleBooks.firstOrNull { it.id == actionSheetBook?.id }?.let { book ->
        val prog = progressByWorkId[book.id]
        val localPending = localByWorkId[book.id]?.takeIf { it.pendingSync }
        IgngDetailSheet(
            onDismiss = { actionSheetBook = null },
            title = book.title.ifBlank { "未命名作品" },
            subtitle = buildString {
                append(InkFormatters.workTypeLabel(book.type))
                book.author?.displayName?.let { append(" · ").append(it) }
                if (!book.available) append(" · ${book.statusReason ?: "暂不可访问"}")
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (book.available) {
                    IgngListRow(
                        title = if (book.hasProgress || prog != null || localPending != null) "继续阅读" else "开始阅读",
                        subtitle = if (book.limited) "限制查看" else localPending?.nodeTitle ?: prog?.nodeTitle,
                        icon = Icons.Outlined.AutoStories,
                        onClick = {
                            actionSheetBook = null
                            openFavoriteToRead(book)
                        },
                    )
                    IgngHairlineDivider()
                    IgngListRow(
                        title = "查看作品详情",
                        icon = Icons.Outlined.Info,
                        onClick = {
                            actionSheetBook = null
                            onOpenWorkDetail(book.id)
                        },
                    )
                    IgngHairlineDivider()
                    val existingOffline = offlineCatalog[book.id]
                    if (book.visibility == "PUBLIC" && !book.limited && book.coverDelivery?.display != "WARN_IMAGE") {
                        IgngListRow(
                            title = when {
                                existingOffline?.hasUpdate == true -> "更新离线章节"
                                existingOffline != null -> "管理 / 补下离线章节"
                                else -> "离线下载到本地"
                            },
                            subtitle = existingOffline?.let {
                                "已离线 ${it.downloadedNodeCount} ${InkFormatters.episodeUnitLabel(book.type)} · ${InkFormatters.formatStorageSize(it.totalBytes)}"
                            },
                            icon = Icons.Outlined.DownloadForOffline,
                            onClick = {
                                actionSheetBook = null
                                scope.launch {
                                    when (val res = container.workRepository.getWorkDetailCached(book.id)) {
                                        is ApiResult.Success -> {
                                            if (res.data.permitsOffline) downloadSheetWork = res.data
                                            else onShowMessage("该作品暂不支持离线下载")
                                        }
                                        is ApiResult.Failure -> onShowMessage(res.error.message)
                                    }
                                }
                            },
                        )
                    }
                    if (existingOffline != null) {
                        IgngHairlineDivider()
                        IgngListRow(
                            title = "删除本机离线数据",
                            subtitle = "仅释放本机 ${InkFormatters.formatStorageSize(existingOffline.totalBytes)}，保留书架收藏",
                            icon = Icons.Outlined.DeleteOutline,
                            onClick = {
                                actionSheetBook = null
                                scope.launch {
                                    container.offlineDownloadManager.deleteOfflineWork(book.id)
                                    onShowMessage("已删除本机离线数据")
                                }
                            },
                        )
                    }
                    if (canManage && book.hasUpdate) {
                        IgngHairlineDivider()
                        IgngListRow(
                            title = "标记已读（消除更新红点）",
                            icon = Icons.Outlined.DoneAll,
                            onClick = {
                                actionSheetBook = null
                                scope.launch {
                                    container.libraryRepository.markSeen(book.id)
                                }
                            },
                        )
                    }
                    IgngHairlineDivider()
                }
                if (canManage) {
                    IgngListRow(
                        title = "进入批量管理",
                        icon = Icons.Outlined.Edit,
                        onClick = {
                            actionSheetBook = null
                            manageMode = true
                            selectedIds = setOf(book.id)
                        },
                    )
                    IgngHairlineDivider()
                    IgngListRow(
                        title = "移出书架",
                        icon = Icons.Outlined.DeleteOutline,
                        onClick = {
                            actionSheetBook = null
                            scope.launch {
                                container.libraryRepository.setFavorite(book.id, false)
                                libraryHandle.silentRefresh()
                            }
                        },
                    )
                }
            }
        }
    }

    if (showUpdatesSheet) {
        IgngDetailSheet(
            onDismiss = { showUpdatesSheet = false },
            title = "关注作者更新",
            subtitle = "你关注的作者近期发布的更新动态",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                followingUpdates.forEachIndexed { idx, item ->
                    IgngListRow(
                        title = item.title,
                        subtitle = "${item.author.displayName} · ${InkFormatters.relativeTime(item.updatedAt)}",
                        icon = Icons.Outlined.MenuBook,
                        onClick = {
                            showUpdatesSheet = false
                            onOpenWorkDetail(item.id)
                        },
                    )
                    if (idx < followingUpdates.lastIndex) IgngHairlineDivider()
                }
            }
        }
    }

    downloadSheetWork?.takeIf { it.permitsOffline && library?.allowsResume(it.id) == true }?.let { detail ->
        val curNodeId = localByWorkId[detail.id]?.effectiveEpisodeNodeId
            ?: progressByWorkId[detail.id]?.targetNodeId
        InkOfflineDownloadSheet(
            container = container,
            work = detail,
            currentNodeId = curNodeId,
            onOpenDownloadsManager = onOpenDownloads,
            onShowMessage = onShowMessage,
            onDismiss = { downloadSheetWork = null },
        )
    }
}

@Composable
private fun ShelfOfflineSummaryRow(
    summary: InkOfflineWorkSummary,
    task: InkDownloadTaskState?,
    chapterHint: String?,
    endpoints: net.igng.ink.core.model.InkSiteEndpoints,
    onClick: () -> Unit,
    onOpenDetail: () -> Unit,
) {
    val colors = IgngTheme.colors
    val unit = InkFormatters.episodeUnitLabel(summary.type)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.tile)
            .border(0.75.dp, colors.line, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InkCoverArt(
            coverUrl = summary.coverUrl,
            title = summary.title,
            isGallery = summary.isGallery,
            endpoints = endpoints,
            cornerRadius = 6.dp,
            topStartBadge = if (summary.isGallery) "漫" else null,
            modifier = Modifier
                .width(52.dp)
                .clickable(onClick = onOpenDetail),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = summary.title.ifBlank { "作品 #${summary.workId}" },
                    style = IgngTheme.type.bodyMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (summary.hasUpdate) {
                    IgngBadge("可更新", tone = IgngBadgeTone.Accent)
                }
            }
            Text(
                text = buildString {
                    if (!chapterHint.isNullOrBlank()) {
                        append(chapterHint)
                        append(" · ")
                    }
                    append("已离线 ${summary.downloadedNodeCount} $unit")
                    if (summary.totalBytes > 0L) {
                        append(" · ${InkFormatters.formatStorageSize(summary.totalBytes)}")
                    }
                },
                style = IgngTheme.type.caption,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (task != null && task.isActive) {
                LinearProgressIndicator(
                    progress = { task.progressFraction },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = colors.accent,
                    trackColor = colors.line,
                )
            }
        }
        Icon(Icons.Rounded.PlayArrow, contentDescription = "离线阅读", tint = colors.accent)
    }
}

@Composable
private fun ContinueReadingCard(
    title: String,
    coverUrl: String?,
    isGallery: Boolean,
    chapterLabel: String,
    progressRatio: Float?,
    durationSec: Int,
    endpoints: net.igng.ink.core.model.InkSiteEndpoints,
    onContinue: () -> Unit,
    onOpenDetail: () -> Unit,
    workId: Int = 0,
    coverDelivery: InkMediaDeliveryDto? = null,
    limited: Boolean = false,
) {
    val colors = IgngTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.tile)
            .border(0.75.dp, colors.line, RoundedCornerShape(14.dp))
            .clickable(onClick = onContinue)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InkCoverArt(
            coverUrl = coverUrl,
            workId = workId,
            coverDelivery = coverDelivery,
            limited = limited,
            title = title,
            isGallery = isGallery,
            endpoints = endpoints,
            cornerRadius = 6.dp,
            modifier = Modifier
                .width(50.dp)
                .clickable(onClick = onOpenDetail),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("继续阅读", style = IgngTheme.type.meta, color = colors.accent)
            Text(title, style = IgngTheme.type.bodyMedium, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = buildString {
                    append(chapterLabel)
                    if (durationSec > 0) append(" · ").append(InkFormatters.formatDuration(durationSec))
                },
                style = IgngTheme.type.caption,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (progressRatio != null) {
                LinearProgressIndicator(
                    progress = { progressRatio },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = colors.accent,
                    trackColor = colors.line,
                )
            }
        }
        IgngButton(text = "续读", onClick = onContinue)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfGridBookCell(
    book: InkLibraryFavoriteDto,
    progress: InkLibraryProgressDto?,
    hasSyncConflict: Boolean = false,
    offlineSummary: InkOfflineWorkSummary?,
    activeTask: InkDownloadTaskState?,
    endpoints: net.igng.ink.core.model.InkSiteEndpoints,
    manageMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IgngTheme.colors
    val unit = InkFormatters.episodeUnitLabel(book.type)
    val lockedLabel = if (!book.available) {
        when (book.accessState) {
            "VISIBILITY_PRIVATE" -> "已设私有"
            "VISIBILITY_RESTRICTED" -> "暂无权限"
            else -> "不可访问"
        }
    } else null

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // Uniform 2:3 tray with bottom-aligned strict aspect cover so novels (2:3) & comics (3:4) sit cleanly on the same shelf line
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f),
            contentAlignment = Alignment.BottomCenter,
        ) {
            InkCoverArt(
                coverUrl = book.coverUrl,
                workId = book.id,
                coverDelivery = book.coverDelivery,
                limited = book.limited,
                title = book.title,
                isGallery = book.isGallery,
                endpoints = endpoints,
                topStartBadge = when {
                    book.visibility != "PUBLIC" && book.available -> InkFormatters.visibilityBadge(book.visibility)
                    book.isGallery -> "漫"
                    else -> null
                },
                showUpdateDot = book.hasUpdate && book.available && !manageMode,
                lockedBadge = lockedLabel,
                modifier = Modifier.fillMaxWidth(),
            )
            if (manageMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (selected) colors.accent else colors.tile.copy(alpha = 0.9f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (selected) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                        contentDescription = null,
                        tint = if (selected) colors.onAccent else colors.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            } else if (activeTask != null && activeTask.isActive) {
                LinearProgressIndicator(
                    progress = { activeTask.progressFraction },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp),
                    color = colors.accent,
                    trackColor = colors.tile.copy(alpha = 0.7f),
                )
            } else if (offlineSummary != null && offlineSummary.downloadedNodeCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(colors.tile.copy(alpha = 0.9f))
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = "已离线",
                        tint = colors.success,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        Text(
            text = book.title.ifBlank { "未命名作品" },
            style = IgngTheme.type.caption,
            color = if (book.available) colors.textPrimary else colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = when {
            !book.available -> lockedLabel ?: "不可访问"
            hasSyncConflict -> "进度待合并"
            progress?.nodeIndex != null && progress.nodeTotal != null ->
                "读至 ${progress.nodeIndex}/${progress.nodeTotal}$unit"
            book.hasUpdate -> "有新更新"
            book.nodeCount > 0 -> "未读 · ${book.nodeCount}$unit"
            else -> "已加入书架"
        }
        Text(
            text = sub,
            style = IgngTheme.type.meta,
            color = when {
                hasSyncConflict -> colors.warning
                book.hasUpdate && book.available -> colors.danger
                else -> colors.textMuted
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfListBookRow(
    book: InkLibraryFavoriteDto,
    progress: InkLibraryProgressDto?,
    hasSyncConflict: Boolean = false,
    offlineSummary: InkOfflineWorkSummary?,
    activeTask: InkDownloadTaskState?,
    endpoints: net.igng.ink.core.model.InkSiteEndpoints,
    manageMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = IgngTheme.colors
    val unit = InkFormatters.episodeUnitLabel(book.type)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.tile)
            .border(0.75.dp, if (selected) colors.accent else colors.line, RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (manageMode) {
            Icon(
                imageVector = if (selected) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                contentDescription = null,
                tint = if (selected) colors.accent else colors.textMuted,
            )
        }
        InkCoverArt(
            coverUrl = book.coverUrl,
            workId = book.id,
            coverDelivery = book.coverDelivery,
            limited = book.limited,
            title = book.title,
            isGallery = book.isGallery,
            endpoints = endpoints,
            cornerRadius = 6.dp,
            showUpdateDot = book.hasUpdate && book.available && !manageMode,
            lockedBadge = if (!book.available) "受限" else null,
            modifier = Modifier.width(52.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = book.title.ifBlank { "未命名作品" },
                    style = IgngTheme.type.bodyMedium,
                    color = if (book.available) colors.textPrimary else colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (book.available) InkFormatters.visibilityBadge(book.visibility)?.let { IgngBadge(it, tone = IgngBadgeTone.Warning) }
                if (book.isGallery) IgngBadge("漫画", tone = IgngBadgeTone.Neutral)
                if (hasSyncConflict) IgngBadge("进度待合并", tone = IgngBadgeTone.Accent)
                if (activeTask != null && activeTask.isActive) {
                    IgngBadge("下载中", tone = IgngBadgeTone.Accent)
                } else if (offlineSummary != null && offlineSummary.downloadedNodeCount > 0) {
                    IgngBadge("离线", tone = IgngBadgeTone.Success)
                }
            }
            Text(
                text = when {
                    !book.available -> book.statusReason ?: "作品暂不可访问"
                    progress?.nodeTitle != null -> "读到：${progress.nodeTitle}"
                    book.hasUpdate -> "有新章节更新"
                    else -> "共 ${book.nodeCount} $unit · 点击开始阅读"
                },
                style = IgngTheme.type.caption,
                color = if (book.hasUpdate && book.available) colors.danger else colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            progress?.progressRatio?.let { ratio ->
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = colors.accent,
                    trackColor = colors.line,
                )
            }
        }
    }
}

@Composable
private fun ShelfEmptyGuide(
    title: String,
    subtitle: String,
    onExploreNovels: () -> Unit,
    onExploreComics: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IgngEmptyTile(title = title, subtitle = subtitle)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IgngButton(text = "去逛小说", onClick = onExploreNovels)
            IgngButton(text = "去逛漫画", style = IgngButtonStyle.Secondary, onClick = onExploreComics)
        }
    }
}
