package net.igng.ink.feature.work

import android.content.Intent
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberConditionalSwrResource
import net.igng.core.data.rememberSwrResource
import net.igng.core.data.toConditionalFetchResult
import net.igng.core.data.toKotlinResult
import net.igng.core.designsystem.IgngAmbientCanvas
import net.igng.core.designsystem.IgngAvatar
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngHapticKind
import net.igng.core.designsystem.IgngImageLightbox
import net.igng.core.designsystem.IgngInteractiveTile
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngPullToRefreshBox
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.designsystem.rememberIgngHaptics
import net.igng.core.model.SessionAuthStatus
import net.igng.core.network.ApiResult
import net.igng.ink.common.InkCoverArt
import net.igng.ink.common.InkDiscussionSheet
import net.igng.ink.common.InkOfflineDownloadSheet
import net.igng.ink.common.InkReportSheet
import net.igng.ink.common.InkTocSheet
import net.igng.ink.common.InkAdditionalWarnings
import net.igng.ink.common.InkReadingWarning
import net.igng.ink.common.rememberInkReadingVisit
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkCachePolicies
import net.igng.ink.core.data.InkCacheTags
import net.igng.ink.core.data.InkDiskCodecs
import net.igng.ink.core.data.InkOfflineBookmarkLogic
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkBookmarksResponseDto
import net.igng.ink.core.model.InkCommentItemDto
import net.igng.ink.core.model.InkCommentsResponseDto
import net.igng.ink.core.model.InkCreateReportRequest
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkDownloadTaskState
import net.igng.ink.core.model.InkEssaysResponseDto
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkOfflineWorkSummary
import net.igng.ink.core.model.InkWorkDetailDto

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkDetailScreen(
    container: InkAppContainer,
    workId: Int,
    onBack: () -> Unit,
    onOpenReader: (workId: Int, nodeId: String?, explicitNode: Boolean) -> Unit,
    onOpenBookmark: (workId: Int, bookmark: InkBookmarkDto) -> Unit = { wid, bm -> onOpenReader(wid, bm.nodeId, true) },
    onOpenAuthor: (Int) -> Unit,
    onOpenTag: (type: String, tag: String) -> Unit,
    onOpenEssays: (Int) -> Unit,
    onOpenBackstage: (Int) -> Unit,
    onOpenDownloads: () -> Unit = {},
    onRequireLogin: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = rememberIgngHaptics()

    val activeAccount by container.activeAccount.collectAsState()
    val sessionAuthStatus by container.sessionAuthStatus.collectAsState()
    val bootstrap by container.bootstrap.collectAsState()
    val authed = activeAccount != null && !sessionAuthStatus.requiresReauth
    val isAuthenticated = activeAccount != null && sessionAuthStatus == SessionAuthStatus.ACTIVE
    val scopedUserId = if (isAuthenticated) activeAccount?.userId else null
    val localHistory by remember(scopedUserId) {
        container.settingsRepository.localReadHistoryFlow(scopedUserId)
    }.collectAsState(initial = emptyList())

    val workState = rememberInkReadingVisit(container, "work:$workId") {
        container.workRepository.getWorkDetailCached(workId)
    }
    val warning = workState.data?.takeIf { it.requiresWarning }
    if (warning != null) {
        InkReadingWarning(container, workId, warning.warningChallenge, warning.warningMessage, onBack, workState::refresh)
        return
    }

    val offlineCatalog by container.offlineStorage.catalog.collectAsState()
    val completedByWork by container.offlineStorage.completedNodesByWork.collectAsState()
    val downloadTasks by container.offlineDownloadManager.tasks.collectAsState()
    val offlineSummary = offlineCatalog[workId]
    val downloadedNodeIds = completedByWork[workId].orEmpty()
    val activeDownloadTask = downloadTasks[workId]

    val work = workState.data
    var favoriteOverride by remember(workId) { mutableStateOf<Boolean?>(null) }
    var favoriteBusy by remember { mutableStateOf(false) }
    var synopsisExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(work?.favorite) {
        favoriteOverride = null
    }
    LaunchedEffect(work?.editionVersion, work?.nodes?.size) {
        val loaded = work ?: return@LaunchedEffect
        if (container.offlineStorage.hasWork(workId)) {
            container.offlineStorage.recordObservedRemoteVersion(
                workId = workId,
                editionVersion = loaded.editionVersion,
                nodeCount = loaded.readableDirectoryNodes().size,
            )
        }
    }
    LaunchedEffect(isAuthenticated, workId) {
        if (isAuthenticated) {
            container.syncPendingLocalBookmarks(workIdFilter = workId)
        }
    }

    val (cloudBookmarksState, cloudBookmarksHandle) = rememberConditionalSwrResource<InkBookmarksResponseDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.bookmarks(workId),
        scope = IgngCacheScope.USER_ONLY,
        policy = InkCachePolicies.Bookmarks,
        tags = setOf(InkCacheTags.BOOKMARKS, InkCacheTags.work(workId)),
        diskCodec = InkDiskCodecs.bookmarks(workId),
        enabled = authed && work != null,
        slotKey = "ink_work_detail_bookmarks_$workId",
    ) { etag ->
        container.libraryRepository.listBookmarksConditional(workId, ifNoneMatch = etag).toConditionalFetchResult()
    }
    val bookmarkScopeKey = remember(scopedUserId) { InkOfflineBookmarkLogic.scopeKeyForUser(scopedUserId) }
    val localScopedBookmarks by remember(bookmarkScopeKey, workId) {
        container.settingsRepository.localBookmarksFlow(scopeKey = bookmarkScopeKey, workId = workId)
    }.collectAsState(initial = emptyList())
    val pendingDeletedBookmarkIds by remember(bookmarkScopeKey, workId) {
        container.settingsRepository.pendingBookmarkDeletesFlow(scopeKey = bookmarkScopeKey, workId = workId)
    }.collectAsState(initial = emptySet())
    val mergedBookmarks = remember(authed, cloudBookmarksState.data?.bookmarks, localScopedBookmarks, pendingDeletedBookmarkIds) {
        if (authed) {
            InkOfflineBookmarkLogic.mergeBookmarks(
                cloud = cloudBookmarksState.data?.bookmarks.orEmpty(),
                pendingLocal = localScopedBookmarks,
                pendingDeleteIds = pendingDeletedBookmarkIds,
            )
        } else {
            localScopedBookmarks
        }
    }

    val bookmarks = remember(work, mergedBookmarks) { work?.visibleBookmarks(mergedBookmarks).orEmpty() }
    // Non-blocking SWR-backed secondary previews shared with WorkEssaysListScreen & InkDiscussionSheet.
    // Novel essays live directly inside the novel reader (chapter/volume/book endings); only comics
    // keep the detail-page essays entry until the comic reader renders essays inline.
    val essaysState = rememberInkReadingVisit(container, "essays:$workId", enabled = work?.isGallery == true) {
        container.workRepository.listEssays(workId)
    }
    val (reviewsState, reviewsHandle) = rememberSwrResource<InkCommentsResponseDto>(
        cache = container.swrCache,
        cacheKey = InkCacheKeys.comments(workId = workId, targetType = "WORK", includeSpoilers = false),
        scope = IgngCacheScope.SESSION_AWARE,
        policy = InkCachePolicies.Comments,
        tags = setOf(InkCacheTags.COMMENTS, InkCacheTags.work(workId)),
        enabled = work != null,
        slotKey = "ink_work_detail_reviews_$workId",
    ) {
        container.workRepository.listComments(
            workId = workId,
            targetType = "WORK",
            includeSpoilers = false,
        ).toKotlinResult()
    }

    val essays = essaysState.data?.essays.orEmpty()
    val reviewPreviews = remember(reviewsState.data?.comments) {
        reviewsState.data?.comments.orEmpty()
            .filter { !it.spoiler && !it.redacted && !it.text.isNullOrBlank() }
            .sortedWith(compareByDescending<InkCommentItemDto> { it.isAuthor }.thenByDescending { it.counts.likes })
            .take(3)
    }
    val totalReviewHint = reviewsState.data?.comments?.size ?: 0

    var showTocSheet by remember { mutableStateOf(false) }
    var showDownloadSheet by remember { mutableStateOf(false) }
    var showReviewsSheet by remember { mutableStateOf(false) }
    var volumeDiscussionTarget by remember { mutableStateOf<InkDirectoryNodeDto?>(null) }
    var showReportSheet by remember { mutableStateOf(false) }
    var coverLightboxUrl by remember(workState, work?.coverUrl, work?.coverDelivery) { mutableStateOf<String?>(null) }

    val isFavorited = favoriteOverride ?: work?.favorite ?: false
    val localRecord = remember(localHistory, workId) { localHistory.firstOrNull { it.workId == workId } }

    // Resolve resume chapter/episode node + readable chapter list (comic IMAGE page IDs map cleanly to their parent episode)
    val readableNodes = remember(work) {
        work?.readableDirectoryNodes().orEmpty()
    }

    val rawResumeNodeId = remember(work, localRecord, readableNodes, isAuthenticated) {
        when {
            !isAuthenticated ->
                localRecord?.nodeId?.takeIf { it.isNotBlank() }
                    ?: readableNodes.firstOrNull()?.id
            localRecord?.pendingSync == true ->
                localRecord.nodeId?.takeIf { it.isNotBlank() }
                    ?: work?.position?.nodeId?.takeIf { it.isNotBlank() }
                    ?: readableNodes.firstOrNull()?.id
            else ->
                work?.position?.nodeId?.takeIf { it.isNotBlank() }
                    ?: localRecord?.nodeId?.takeIf { it.isNotBlank() }
                    ?: readableNodes.firstOrNull()?.id
        }
    }
    val resumeEpisodeId = remember(work, rawResumeNodeId, localRecord, readableNodes) {
        val resolved = work?.resolveEpisodeNodeId(rawResumeNodeId)
        resolved?.takeIf { id -> readableNodes.any { it.id == id } }
            ?: localRecord?.effectiveEpisodeNodeId?.takeIf { id -> readableNodes.any { it.id == id } }
            ?: rawResumeNodeId
    }
    val resumeNode = remember(resumeEpisodeId, readableNodes) {
        readableNodes.firstOrNull { it.id == resumeEpisodeId }
    }
    val hasStartedReading = (isAuthenticated && !work?.position?.nodeId.isNullOrBlank()) ||
        (!localRecord?.nodeId.isNullOrBlank())
    val latestNode = readableNodes.lastOrNull()
    val unitLabel = InkFormatters.episodeUnitLabel(work?.type, work?.metadata?.galleryFormat)

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    IgngAmbientCanvas {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
            ) {
                IgngTopBar(
                    title = work?.title ?: "作品详情",
                    subtitle = work?.let { InkFormatters.workTypeLabel(it.type) },
                    onBack = onBack,
                    actions = {
                        if (work != null) {
                            if (work.permitsOffline) {
                                IconButton(
                                    onClick = { showDownloadSheet = true },
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    when {
                                        activeDownloadTask != null && activeDownloadTask.isActive -> {
                                            CircularProgressIndicator(
                                                progress = { activeDownloadTask.progressFraction.coerceAtLeast(0.08f) },
                                                strokeWidth = 2.dp,
                                                color = colors.accent,
                                                trackColor = colors.line,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                        offlineSummary?.hasUpdate == true -> {
                                            Icon(
                                                imageVector = Icons.Rounded.SystemUpdateAlt,
                                                contentDescription = "更新离线章节",
                                                tint = colors.accent,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        downloadedNodeIds.isNotEmpty() -> {
                                            Icon(
                                                imageVector = Icons.Rounded.DownloadDone,
                                                contentDescription = "管理离线下载",
                                                tint = colors.success,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        else -> {
                                            Icon(
                                                imageVector = Icons.Outlined.DownloadForOffline,
                                                contentDescription = "离线下载",
                                                tint = colors.textPrimary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            IconButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(
                                            Intent.EXTRA_TEXT,
                                            "「${work.title}」- ${work.author.displayName} | IGNG Ink\n${container.endpoints.workWebUrl(work.id)}",
                                        )
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "分享作品"))
                                },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Share,
                                    contentDescription = "分享作品",
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (!authed) {
                                        onRequireLogin()
                                    } else {
                                        showReportSheet = true
                                    }
                                },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Flag,
                                    contentDescription = "举报作品",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    },
                )

                IgngPullToRefreshBox(
                    isRefreshing = workState.isUserRefreshing,
                    isRevalidating = false,
                    onRefresh = {
                        scope.launch {
                            if (isAuthenticated) {
                                container.syncPendingLocalProgress(workIdFilter = workId)
                                container.syncPendingLocalBookmarks(workIdFilter = workId)
                            }
                            workState.refresh()
                            if (work?.isGallery == true) essaysState.refresh()
                            reviewsHandle.silentRefresh()
                            if (authed) cloudBookmarksHandle.silentRefresh()
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    when {
                        workState.isInitialLoading && work == null -> IgngLoadingCenter(loading = true)
                        workState.error != null && work == null -> Box(Modifier.padding(16.dp)) {
                            IgngErrorTile(message = workState.error!!, onRetry = { workState.refresh() })
                        }
                        work != null -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 92.dp + navBottom,
                            ),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            // 1. De-forumized Reading Stage Header
                            item(key = "hero") {
                                InkAdditionalWarnings(
                                    container, workId,
                                    work.mediaDelivery.filterKeys { it != work.metadata.coverId },
                                    work.supplementalWarnings, workState::refresh,
                                )
                                WorkHeroStage(
                                    work = work,
                                    endpoints = container.endpoints,
                                    onCoverClick = { coverLightboxUrl = it },
                                    onAuthorClick = {
                                        if (work.author.id > 0) onOpenAuthor(work.author.id)
                                    },
                                )
                            }

                            // 2. Clean 4-item Metrics Strip
                            item(key = "metrics") {
                                WorkMetricsStrip(
                                    work = work,
                                    chapterCount = readableNodes.size,
                                    unitLabel = unitLabel,
                                    onClickRating = { showReviewsSheet = true },
                                    onClickChapters = { showTocSheet = true },
                                )
                            }

                            // 3. Collapsible Synopsis & Clickable Tags
                            if (work.metadata.description.isNotBlank() || work.metadata.tags.isNotEmpty()) {
                                item(key = "synopsis") {
                                    IgngTile(modifier = Modifier.fillMaxWidth()) {
                                        if (work.metadata.description.isNotBlank()) {
                                            Text(
                                                text = "作品简介",
                                                style = IgngTheme.type.sectionTitle,
                                                color = colors.textPrimary,
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                text = work.metadata.description.trim(),
                                                style = IgngTheme.type.body,
                                                color = colors.textSecondary,
                                                maxLines = if (synopsisExpanded) Int.MAX_VALUE else 5,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (work.metadata.description.length > 120 || work.metadata.description.count { it == '\n' } >= 4) {
                                                Spacer(Modifier.height(6.dp))
                                                Text(
                                                    text = if (synopsisExpanded) "收起简介" else "展开全部",
                                                    style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                                                    color = colors.accent,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .clickable { synopsisExpanded = !synopsisExpanded }
                                                        .padding(vertical = 2.dp),
                                                )
                                            }
                                        }
                                        if (work.metadata.tags.isNotEmpty()) {
                                            if (work.metadata.description.isNotBlank()) Spacer(Modifier.height(12.dp))
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                work.metadata.tags.forEach { tag ->
                                                    IgngTagChip(
                                                        text = "# $tag",
                                                        onClick = { onOpenTag(work.type, tag) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // 4. Directory Entry Card (secondary entry; comic shows latest 4 quick pills)
                            item(key = "directory_entry") {
                                DirectoryEntryCard(
                                    work = work,
                                    readableNodes = readableNodes,
                                    latestNode = latestNode,
                                    resumeNode = if (hasStartedReading) resumeNode else null,
                                    unitLabel = unitLabel,
                                    offlineSummary = offlineSummary,
                                    activeDownloadTask = activeDownloadTask,
                                    onOpenToc = { showTocSheet = true },
                                    onOpenDownload = { showDownloadSheet = true },
                                    onOpenChapter = { node ->
                                        val review = work.reviews[node.id]
                                        if (review?.level == "BANNED") {
                                            onShowMessage("该章节当前禁止查看")
                                        } else {
                                            onOpenReader(work.id, node.id, true)
                                        }
                                    },
                                )
                            }

                            // 5. Book Reviews Entry Card (rating + 2-3 non-spoiler previews)
                            item(key = "reviews_entry") {
                                ReviewsEntryCard(
                                    work = work,
                                    previews = reviewPreviews,
                                    previewCountHint = maxOf(work.rating.count, totalReviewHint),
                                    onOpenReviews = { showReviewsSheet = true },
                                )
                            }

                            // 6. Conditional Author Essays Entry (comics only; novels display essays inside reader)
                            if (work.isGallery && essays.isNotEmpty()) {
                                item(key = "essays_entry") {
                                    IgngInteractiveTile(
                                        onClick = { onOpenEssays(work.id) },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Article,
                                                contentDescription = null,
                                                tint = colors.accent,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = "作者随笔与创作札记（${essays.size}）",
                                                    style = IgngTheme.type.cardTitle,
                                                    color = colors.textPrimary,
                                                )
                                                Text(
                                                    text = essays.first().title,
                                                    style = IgngTheme.type.caption,
                                                    color = colors.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.Rounded.ChevronRight,
                                                contentDescription = null,
                                                tint = colors.textMuted,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            // 7. Weak Colophon Footer (license + single link to Backstage)
                            item(key = "colophon") {
                                ColophonFooter(
                                    work = work,
                                    onOpenBackstage = { onOpenBackstage(work.id) },
                                )
                            }
                        }
                    }
                }
            }

            // Fixed Bottom Dual-Action Bar (Shelf Toggle + Single Primary Read CTA)
            if (work != null) {
                WorkDetailBottomBar(
                    isFavorited = isFavorited,
                    favoriteBusy = favoriteBusy,
                    hasStartedReading = hasStartedReading,
                    resumeLabel = resumeNode?.let { InkFormatters.displayNodeTitle(it) },
                    canStart = readableNodes.isNotEmpty(),
                    onToggleShelf = {
                        if (!authed) {
                            onRequireLogin()
                            return@WorkDetailBottomBar
                        }
                        if (favoriteBusy) return@WorkDetailBottomBar
                        val targetFav = !isFavorited
                        haptic(IgngHapticKind.Confirm)
                        scope.launch {
                            favoriteBusy = true
                            favoriteOverride = targetFav
                            when (val res = container.libraryRepository.setFavorite(work.id, targetFav)) {
                                is ApiResult.Success -> {
                                    favoriteOverride = res.data.favorite
                                    onShowMessage(if (res.data.favorite) "已加入书架" else "已移出书架")
                                }
                                is ApiResult.Failure -> {
                                    favoriteOverride = null
                                    onShowMessage(res.error.message)
                                }
                            }
                            favoriteBusy = false
                        }
                    },
                    onPrimaryRead = {
                        haptic(IgngHapticKind.Confirm)
                        onOpenReader(work.id, rawResumeNodeId, false)
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }

    if (showTocSheet && work != null) {
        InkTocSheet(
            work = work,
            currentNodeId = if (hasStartedReading) resumeEpisodeId else null,
            bookmarks = bookmarks,
            showBookmarksTab = true,
            downloadedNodeIds = downloadedNodeIds,
            isOffline = !container.isNetworkConnected(),
            onSelectChapter = { node ->
                showTocSheet = false
                onOpenReader(work.id, node.id, true)
            },
            onSelectBookmark = { bm ->
                val review = work.reviews[bm.nodeId]
                if (review?.level == "BANNED") {
                    onShowMessage("该章节当前禁止查看")
                } else {
                    showTocSheet = false
                    onOpenBookmark(work.id, bm)
                }
            },
            onDeleteBookmark = { bm ->
                scope.launch {
                    when (val res = container.deleteBookmark(work.id, bm)) {
                        is ApiResult.Success -> onShowMessage(if (res.data) "已删除书签" else "已本地移除，联网后同步")
                        is ApiResult.Failure -> onShowMessage(res.error.message)
                    }
                }
            },
            onOpenVolumeDiscussion = { vol ->
                showTocSheet = false
                volumeDiscussionTarget = vol
            },
            onDismiss = { showTocSheet = false },
        )
    }

    if (showDownloadSheet && work?.permitsOffline == true) {
        InkOfflineDownloadSheet(
            container = container,
            work = work,
            currentNodeId = if (hasStartedReading) resumeEpisodeId else null,
            onOpenDownloadsManager = onOpenDownloads,
            onShowMessage = onShowMessage,
            onDismiss = { showDownloadSheet = false },
        )
    }

    if (showReviewsSheet && work != null) {
        InkDiscussionSheet(
            container = container,
            workId = work.id,
            editionVersion = work.editionVersion,
            targetType = "WORK",
            title = "书评与评分",
            subtitle = work.title,
            isWorkOwner = work.isOwner,
            readingQualification = work.reading,
            onRequireLogin = onRequireLogin,
            onDismiss = { showReviewsSheet = false },
            onCommentPosted = {
                workState.refresh()
                reviewsHandle.silentRefresh()
            },
        )
    }

    volumeDiscussionTarget?.let { vol ->
        if (work != null) {
            InkDiscussionSheet(
                container = container,
                workId = work.id,
                editionVersion = work.editionVersion,
                targetType = "VOLUME",
                title = "分卷讨论",
                subtitle = InkFormatters.displayNodeTitle(vol),
                nodeId = vol.id,
                isWorkOwner = work.isOwner,
                onRequireLogin = onRequireLogin,
                onDismiss = { volumeDiscussionTarget = null },
            )
        }
    }

    if (showReportSheet && work != null) {
        InkReportSheet(
            title = "举报作品「${work.title}」",
            reasons = bootstrap?.reportReasons.orEmpty(),
            onSubmit = { reasonCode, detail ->
                scope.launch {
                    when (
                        val res = container.workRepository.submitReport(
                            work.id,
                            InkCreateReportRequest(
                                targetType = "WORK",
                                targetId = work.id.toString(),
                                reason = detail,
                                reasonCode = reasonCode,
                            ),
                        )
                    ) {
                        is ApiResult.Success -> {
                            showReportSheet = false
                            onShowMessage("举报已提交，感谢你的反馈")
                        }
                        is ApiResult.Failure -> onShowMessage(res.error.message)
                    }
                }
            },
            onDismiss = { showReportSheet = false },
        )
    }

    coverLightboxUrl?.let { url ->
        IgngImageLightbox(
            imageUrls = listOf(url),
            initialIndex = 0,
            titles = listOf(work?.title ?: "作品封面"),
            onDismiss = { coverLightboxUrl = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkHeroStage(
    work: InkWorkDetailDto,
    endpoints: net.igng.ink.core.model.InkSiteEndpoints,
    onCoverClick: (String) -> Unit,
    onAuthorClick: () -> Unit,
) {
    val colors = IgngTheme.colors
    val aiBadge = InkFormatters.aiLevelBadge(work.aiLevel ?: work.metadata.aiLevel, work.type)
    val visibilityBadge = InkFormatters.visibilityBadge(work.visibility)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(IgngTheme.radii.md)
            .background(
                Brush.verticalGradient(
                    listOf(
                        colors.tile,
                        colors.tileSoft.copy(alpha = 0.65f),
                    ),
                ),
            )
            .border(0.75.dp, colors.line, IgngTheme.radii.md)
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            InkCoverArt(
                coverUrl = work.coverUrl,
                title = work.title,
                isGallery = work.isGallery,
                endpoints = endpoints,
                cornerRadius = 10.dp,
                modifier = Modifier.width(if (work.isGallery) 108.dp else 102.dp),
                workId = work.id,
                coverDelivery = work.coverDelivery ?: work.metadata.coverId?.let { work.mediaDelivery[it] },
                onViewCover = onCoverClick,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = work.title,
                    style = IgngTheme.type.pageTitle,
                    color = colors.textPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                // Clickable author row
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onAuthorClick)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IgngAvatar(
                        name = work.author.displayName,
                        avatarUrl = endpoints.resolveMediaUrl(work.author.avatarUrl),
                        size = 22.dp,
                    )
                    Text(
                        text = work.author.displayName,
                        style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }

                // Factual status badges (completion, visibility, single AI fact badge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IgngBadge(
                        text = InkFormatters.completionLabel(work.metadata.completion, work.type),
                        tone = if (work.metadata.completion == "COMPLETED") IgngBadgeTone.Success else IgngBadgeTone.Accent,
                    )
                    if (work.limited) IgngBadge(text = "限制查看", tone = IgngBadgeTone.Warning)
                    if (visibilityBadge != null) {
                        IgngBadge(text = visibilityBadge, tone = IgngBadgeTone.Warning)
                    }
                    if (aiBadge != null) {
                        IgngBadge(text = aiBadge, tone = IgngBadgeTone.Neutral)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkMetricsStrip(
    work: InkWorkDetailDto,
    chapterCount: Int,
    unitLabel: String,
    onClickRating: () -> Unit,
    onClickChapters: () -> Unit,
) {
    val colors = IgngTheme.colors
    IgngTile(
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MetricCell(
                value = if (work.rating.count > 0) "${InkFormatters.formatRating(work.rating)} 分" else "暂无",
                label = if (work.rating.count > 0) "${work.rating.count} 人评分" else "等待评分",
                accent = work.rating.count > 0,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onClickRating)
                    .padding(vertical = 4.dp),
            )
            MetricCell(
                value = "$chapterCount $unitLabel",
                label = "全部目录",
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onClickChapters)
                    .padding(vertical = 4.dp),
            )
            MetricCell(
                value = InkFormatters.formatCount(work.stats.totalReaders),
                label = "累计读者",
                modifier = Modifier.weight(1f).padding(vertical = 4.dp),
            )
            MetricCell(
                value = InkFormatters.formatCount(work.stats.shelfCount),
                label = "在读/书架",
                modifier = Modifier.weight(1f).padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun MetricCell(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
) {
    val colors = IgngTheme.colors
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = IgngTheme.type.cardTitle.copy(fontWeight = FontWeight.Bold),
            color = if (accent) colors.accent else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            style = IgngTheme.type.meta,
            color = colors.textMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun DirectoryEntryCard(
    work: InkWorkDetailDto,
    readableNodes: List<InkDirectoryNodeDto>,
    latestNode: InkDirectoryNodeDto?,
    resumeNode: InkDirectoryNodeDto?,
    unitLabel: String,
    offlineSummary: InkOfflineWorkSummary?,
    activeDownloadTask: InkDownloadTaskState?,
    onOpenToc: () -> Unit,
    onOpenDownload: () -> Unit,
    onOpenChapter: (InkDirectoryNodeDto) -> Unit,
) {
    val colors = IgngTheme.colors
    IgngInteractiveTile(
        onClick = onOpenToc,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.FormatListBulleted,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "目录 · 共 ${readableNodes.size} $unitLabel",
                    style = IgngTheme.type.sectionTitle,
                    color = colors.textPrimary,
                )
                val latestText = latestNode?.let { "最新：${InkFormatters.displayNodeTitle(it)}" } ?: "暂无已发布章节"
                val timePart = InkFormatters.relativeTime(work.submittedAt).takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                Text(
                    text = latestText + timePart,
                    style = IgngTheme.type.caption,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "打开目录",
                tint = colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }

        if (resumeNode != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "上次读到：${InkFormatters.displayNodeTitle(resumeNode)}",
                style = IgngTheme.type.meta,
                color = colors.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Compact inline offline status / quick download bar
        if (work.permitsOffline) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.tileSoft)
                    .clickable(onClick = onOpenDownload)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = when {
                        offlineSummary?.hasUpdate == true -> Icons.Rounded.SystemUpdateAlt
                        (offlineSummary?.downloadedNodeCount ?: 0) > 0 -> Icons.Rounded.DownloadDone
                        else -> Icons.Outlined.DownloadForOffline
                    },
                    contentDescription = null,
                    tint = when {
                        activeDownloadTask?.isActive == true || offlineSummary?.hasUpdate == true -> colors.accent
                        (offlineSummary?.downloadedNodeCount ?: 0) > 0 -> colors.success
                        else -> colors.textSecondary
                    },
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = when {
                        activeDownloadTask != null && activeDownloadTask.isActive ->
                            "离线下载中 · ${activeDownloadTask.doneCount}/${activeDownloadTask.totalTargetCount} $unitLabel"
                        offlineSummary?.hasUpdate == true ->
                            "已离线 ${offlineSummary.downloadedNodeCount} $unitLabel · 有新章可更新"
                        offlineSummary != null && offlineSummary.downloadedNodeCount > 0 ->
                            "已离线 ${offlineSummary.downloadedNodeCount}/${readableNodes.size} $unitLabel · ${InkFormatters.formatStorageSize(offlineSummary.totalBytes)}"
                        else -> "离线下载到本地，无网络也能打开阅读"
                    },
                    style = IgngTheme.type.meta,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = when {
                        activeDownloadTask?.isActive == true -> "查看"
                        offlineSummary?.hasUpdate == true -> "更新"
                        (offlineSummary?.downloadedNodeCount ?: 0) > 0 -> "管理"
                        else -> "下载"
                    },
                    style = IgngTheme.type.meta.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accent,
                )
            }
        }
        // For comics (GALLERY), provide Fanqie/Bilibili-style quick pills for the latest 4 episodes
        if (work.isGallery && readableNodes.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            val recentEpisodes = remember(readableNodes) { readableNodes.takeLast(4).reversed() }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(recentEpisodes, key = { it.id }) { ep ->
                    val prog = work.chapterProgress[ep.id]
                    val label = ep.publication?.number?.takeIf { it.isNotBlank() } ?: ep.name.take(10)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (prog?.completed == true) colors.tileSoft else colors.accentSoft)
                            .border(0.75.dp, colors.line, RoundedCornerShape(8.dp))
                            .clickable { onOpenChapter(ep) }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = label,
                            style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                            color = if (prog?.completed == true) colors.textSecondary else colors.accent,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewsEntryCard(
    work: InkWorkDetailDto,
    previews: List<InkCommentItemDto>,
    previewCountHint: Int,
    onOpenReviews: () -> Unit,
) {
    val colors = IgngTheme.colors
    IgngInteractiveTile(
        onClick = onOpenReviews,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "书评与评分",
                    style = IgngTheme.type.sectionTitle,
                    color = colors.textPrimary,
                )
                if (work.rating.count > 0) {
                    IgngBadge(
                        text = "${InkFormatters.formatRating(work.rating)} 分",
                        tone = IgngBadgeTone.Accent,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (previewCountHint > 0) "全部 $previewCountHint 条" else "去写首评",
                    style = IgngTheme.type.caption,
                    color = colors.accent,
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        if (previews.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "阅读达标后即可撰写评分书评，防剧透筛选默认开启。",
                style = IgngTheme.type.caption,
                color = colors.textMuted,
            )
        } else {
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                previews.forEach { item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.tileSoft)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = item.user?.displayName ?: "读者",
                                style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.textPrimary,
                            )
                            if (item.isAuthor) {
                                IgngBadge("作者", tone = IgngBadgeTone.Accent)
                            }
                            item.score?.let { sc ->
                                Text(
                                    text = "★ $sc",
                                    style = IgngTheme.type.badge,
                                    color = colors.accent,
                                )
                            }
                        }
                        Text(
                            text = item.text.orEmpty().trim(),
                            style = IgngTheme.type.caption,
                            color = colors.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColophonFooter(
    work: InkWorkDetailDto,
    onOpenBackstage: () -> Unit,
) {
    val colors = IgngTheme.colors
    val licenseText = InkFormatters.licenseLabel(work.rights.license.ifBlank { work.metadata.license })
    val hasRepo = work.metadata.materialRepo.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IgngHairlineDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onOpenBackstage)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "版权许可：$licenseText",
                    style = IgngTheme.type.meta,
                    color = colors.textSecondary,
                )
                Text(
                    text = if (hasRepo) "查看完整 AI 创作声明与公开素材仓库" else "查看完整 AI 创作声明与版权页信息",
                    style = IgngTheme.type.meta,
                    color = colors.textMuted,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "进入幕后与版权页",
                tint = colors.textMuted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun WorkDetailBottomBar(
    isFavorited: Boolean,
    favoriteBusy: Boolean,
    hasStartedReading: Boolean,
    resumeLabel: String?,
    canStart: Boolean,
    onToggleShelf: () -> Unit,
    onPrimaryRead: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IgngTheme.colors
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.tile.copy(alpha = 0.97f)),
    ) {
        IgngHairlineDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = 10.dp,
                    bottom = 10.dp + navBottom,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IgngButton(
                text = if (isFavorited) "已在书架" else "加入书架",
                icon = if (isFavorited) Icons.Rounded.CollectionsBookmark else Icons.Outlined.CollectionsBookmark,
                style = IgngButtonStyle.Secondary,
                loading = favoriteBusy,
                onClick = onToggleShelf,
                modifier = Modifier.weight(0.42f),
            )

            val readLabel = when {
                !canStart -> "暂无可阅读章节"
                hasStartedReading && !resumeLabel.isNullOrBlank() -> "继续阅读"
                else -> "开始阅读"
            }
            IgngButton(
                text = readLabel,
                icon = Icons.AutoMirrored.Rounded.MenuBook,
                style = IgngButtonStyle.Primary,
                enabled = canStart,
                onClick = onPrimaryRead,
                modifier = Modifier.weight(0.58f),
            )
        }
    }
}
