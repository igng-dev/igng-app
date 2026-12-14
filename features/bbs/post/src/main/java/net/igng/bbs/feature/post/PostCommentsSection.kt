package net.igng.bbs.feature.post

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.ThumbUpOffAlt
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.data.BbsCacheKeys
import net.igng.bbs.core.data.BbsCachePolicies
import net.igng.bbs.core.data.BbsCacheTags
import net.igng.bbs.core.data.CreateCommentRequest
import net.igng.bbs.core.model.BbsFormatters
import net.igng.bbs.core.model.CommentDto
import net.igng.bbs.core.model.CommentsListResponseDto
import net.igng.bbs.core.model.UserBriefDto
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.LaunchedForegroundPollingEffect
import net.igng.core.data.rememberScreenHolder
import net.igng.core.data.rememberSwrResource
import net.igng.core.data.toKotlinResult
import net.igng.core.designsystem.IgngAvatar
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngConfirmDialog
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngFoldedCoreGlyph
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngHapticKind
import net.igng.core.designsystem.IgngInfoBanner
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngMotion
import net.igng.core.designsystem.IgngRadius
import net.igng.core.designsystem.IgngSearchField
import net.igng.core.designsystem.IgngStroke
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone
import net.igng.core.designsystem.rememberIgngHaptics
import net.igng.core.network.ApiResult

private const val COMMENTS_PAGE_SIZE = 30
private const val TARGET_COMMENT_MAX_SCAN_PAGES = 6

internal fun findCommentRootIndex(comments: List<CommentDto>, targetCommentId: String): Int =
    comments.indexOfFirst { root ->
        root.id == targetCommentId || root.replies.any { reply -> reply.id == targetCommentId }
    }

private class PostCommentsUiHolder {
    val sortByState = mutableStateOf("oldest")
    val draftTextState = mutableStateOf("")
    val hasNewCommentsState = mutableStateOf(false)
    val expandedFolded = mutableStateMapOf<String, Boolean>()
    val replyTargetState = mutableStateOf<CommentDto?>(null)
    val reEditTargetState = mutableStateOf<CommentDto?>(null)
    val selectedMentionIdsState = mutableStateOf<List<String>>(emptyList())

    var extraSortKey by mutableStateOf("")
    var extraComments by mutableStateOf<List<CommentDto>>(emptyList())
    var loadedPage by mutableIntStateOf(1)
    var extraTotalPages by mutableIntStateOf(1)
    var loadingMore by mutableStateOf(false)
    var handledTargetCommentId by mutableStateOf<String?>(null)
    var triedNewestFallbackForTargetId by mutableStateOf<String?>(null)

    fun resetPagination(sortKey: String) {
        extraSortKey = sortKey
        extraComments = emptyList()
        loadedPage = 1
        extraTotalPages = 1
        loadingMore = false
    }
}

private fun patchCommentLikeRecursive(
    list: List<CommentDto>,
    targetId: String,
    liked: Boolean,
    likeCount: Int,
): List<CommentDto> = list.map { item ->
    val updatedSelf = if (item.id == targetId) {
        item.copy(isLiked = liked, likeCount = likeCount)
    } else {
        item
    }
    if (updatedSelf.replies.isEmpty()) {
        updatedSelf
    } else {
        updatedSelf.copy(
            replies = patchCommentLikeRecursive(updatedSelf.replies, targetId, liked, likeCount),
        )
    }
}

/**
 * Lightweight single-row entry placed at the end of an article so readers finishing the post
 * can open the modal comments sheet directly without scrolling or inflating reading progress.
 */
@Composable
fun PostCommentsEntryStrip(
    commentsEnabled: Boolean,
    commentCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IgngTheme.colors
    IgngTile(
        modifier = modifier.fillMaxWidth(),
        padding = PaddingValues(horizontal = 14.dp, vertical = 13.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Comment,
                contentDescription = null,
                tint = if (commentsEnabled) colors.accent else colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = when {
                        commentCount > 0 -> "讨论区 · ${BbsFormatters.compactCount(commentCount)} 条评论"
                        commentsEnabled -> "参与讨论"
                        else -> "讨论区"
                    },
                    style = IgngTheme.type.bodyMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        !commentsEnabled && commentCount == 0 -> "作者已关闭评论"
                        !commentsEnabled -> "作者已关闭新评论 · 点击查看已有讨论"
                        commentCount == 0 -> "还没有评论，来发表第一条观点"
                        else -> "点击查看全部讨论与发表评论"
                    },
                    style = IgngTheme.type.meta,
                    color = colors.textMuted,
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

/**
 * Modal bottom-sheet comments experience for [PostReaderScreen].
 * Opening or interacting with comments never disturbs the article's scroll position or reading progress.
 * Draft text, reply/re-edit target, sort selection, and folded expansion state survive dismiss/re-open
 * within the same post visit via [PostCommentsUiHolder].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostCommentsSheet(
    commentsEnabled: Boolean,
    totalCommentCount: Int,
    container: BbsAppContainer,
    postId: String,
    targetCommentId: String? = null,
    externalNotice: String? = null,
    onConsumeExternalNotice: () -> Unit = {},
    onDismiss: () -> Unit,
    onOpenUser: (String) -> Unit,
    onReportComment: (String) -> Unit,
    onRequireLogin: () -> Unit,
) {
    val colors = IgngTheme.colors
    val intensity = IgngTheme.motionIntensity
    val scope = rememberCoroutineScope()
    val haptic = rememberIgngHaptics()
    val activeAccount by container.sessionStore.activeAccount.collectAsState()

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val commentsListState = rememberLazyListState()
    val composerFocusRequester = remember { FocusRequester() }

    val holder = rememberScreenHolder("bbs_post_comments_ui_$postId") { PostCommentsUiHolder() }
    var sortBy by holder.sortByState
    var draftText by holder.draftTextState
    var hasNewComments by holder.hasNewCommentsState
    val expandedFolded = holder.expandedFolded
    var replyTarget by holder.replyTargetState
    var reEditTarget by holder.reEditTargetState
    var selectedMentionIds by holder.selectedMentionIdsState

    // Before v1.30 the API rejects target_id. Keep the existing page-by-page
    // locator for older servers and for targets missing from the first page.
    val bootstrap by container.bootstrap.collectAsState()
    val contractMinor = bootstrap?.contractVersion?.split('.')?.getOrNull(1)?.toIntOrNull() ?: 0
    val requestedTarget = targetCommentId?.trim()?.takeIf { it.isNotEmpty() && contractMinor >= 30 }
    val (commentsState, commentsHandle) = rememberSwrResource<CommentsListResponseDto>(
        cache = container.swrCache,
        cacheKey = BbsCacheKeys.postComments(postId, sortBy) + (requestedTarget?.let { ":$it" } ?: ""),
        scope = IgngCacheScope.SESSION_AWARE,
        policy = BbsCachePolicies.Realtime,
        tags = setOf(BbsCacheTags.COMMENTS),
        slotKey = "bbs_post_comments_$postId",
    ) {
        container.postRepository.listComments(
            postId = postId,
            page = 1,
            pageSize = COMMENTS_PAGE_SIZE,
            targetId = requestedTarget,
            sortBy = sortBy,
        ).toKotlinResult()
    }

    val page1Comments = commentsState.data?.data.orEmpty()
    val extraComments = if (holder.extraSortKey == sortBy) holder.extraComments else emptyList()
    val comments = remember(page1Comments, extraComments) {
        if (extraComments.isEmpty()) {
            page1Comments
        } else {
            val seen = page1Comments.mapTo(HashSet(page1Comments.size)) { it.id }
            page1Comments + extraComments.filterNot { it.id in seen }
        }
    }
    val page = if (holder.extraSortKey == sortBy && holder.loadedPage > 1) {
        holder.loadedPage
    } else {
        commentsState.data?.pagination?.page ?: 1
    }
    val totalPages = if (holder.extraSortKey == sortBy && holder.loadedPage > 1) {
        holder.extraTotalPages.coerceAtLeast(commentsState.data?.pagination?.totalPages ?: 1)
    } else {
        (commentsState.data?.pagination?.totalPages ?: 1).coerceAtLeast(1)
    }
    val loadingMore = holder.loadingMore && holder.extraSortKey == sortBy

    val latestCommentId = commentsState.data?.latestCommentId
    val isInitialLoading = commentsState.isInitialLoading && commentsState.data == null
    val error = if (commentsState.data == null) commentsState.error else null

    var sending by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var locatingTarget by remember(postId, targetCommentId) { mutableStateOf(false) }
    var highlightedCommentId by remember(postId) { mutableStateOf<String?>(null) }
    var deletePendingComment by remember { mutableStateOf<CommentDto?>(null) }
    var deletingComment by remember { mutableStateOf(false) }

    // Surface external feedback (e.g., report submission result) directly inside the open sheet
    LaunchedEffect(externalNotice) {
        if (!externalNotice.isNullOrBlank()) {
            notice = externalNotice
            onConsumeExternalNotice()
        }
    }

    // @mention picker state
    var showMentionPicker by remember { mutableStateOf(false) }
    var mentionQuery by remember { mutableStateOf("") }
    var mentionCandidates by remember { mutableStateOf<List<UserBriefDto>>(emptyList()) }

    fun reloadComments() {
        hasNewComments = false
        holder.resetPagination(sortBy)
        commentsHandle.silentRefresh()
    }

    suspend fun loadNextPage() {
        if (holder.loadingMore || page >= totalPages) return
        val targetSort = sortBy
        val nextPage = page + 1
        holder.loadingMore = true
        when (
            val res = container.postRepository.listComments(
                postId = postId,
                page = nextPage,
                pageSize = COMMENTS_PAGE_SIZE,
                sortBy = targetSort,
            )
        ) {
            is ApiResult.Success -> {
                if (sortBy == targetSort) {
                    val existing = if (holder.extraSortKey == targetSort) holder.extraComments else emptyList()
                    val seen = HashSet<String>(page1Comments.size + existing.size)
                    page1Comments.forEach { seen.add(it.id) }
                    existing.forEach { seen.add(it.id) }
                    holder.extraSortKey = targetSort
                    holder.extraComments = existing + res.data.data.filterNot { it.id in seen }
                    holder.loadedPage = res.data.pagination.page
                    holder.extraTotalPages = res.data.pagination.totalPages.coerceAtLeast(1)
                }
            }
            is ApiResult.Failure -> Unit
        }
        holder.loadingMore = false
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisible = commentsListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= (commentsListState.layoutInfo.totalItemsCount - 4).coerceAtLeast(0)
        }
    }
    LaunchedEffect(shouldLoadMore, comments.size, sortBy) {
        if (shouldLoadMore && comments.isNotEmpty() && page < totalPages && !holder.loadingMore) {
            loadNextPage()
        }
    }

    // Lifecycle-aware 15-second poll runs ONLY while this comments sheet is open
    LaunchedForegroundPollingEffect(
        intervalMs = 15_000L,
        key1 = postId,
        key2 = latestCommentId,
        enabled = latestCommentId != null,
    ) {
        val anchor = latestCommentId ?: return@LaunchedForegroundPollingEffect
        when (val res = container.postRepository.listComments(postId = postId, pageSize = 5, afterId = anchor)) {
            is ApiResult.Success -> {
                if (res.data.data.isNotEmpty() || (res.data.latestCommentId != null && res.data.latestCommentId != anchor)) {
                    hasNewComments = true
                }
            }
            is ApiResult.Failure -> Unit
        }
    }

    LaunchedEffect(mentionQuery, showMentionPicker) {
        if (!showMentionPicker || mentionQuery.trim().isEmpty()) {
            mentionCandidates = emptyList()
            return@LaunchedEffect
        }
        delay(220L)
        when (val res = container.postRepository.searchUsers(mentionQuery.trim(), 8)) {
            is ApiResult.Success -> mentionCandidates = res.data.data
            is ApiResult.Failure -> Unit
        }
    }

    // Locate target comment across pages once per post visit, unfold & highlight in view
    LaunchedEffect(targetCommentId, commentsState.data, sortBy) {
        val targetId = targetCommentId?.trim()?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        val page1Payload = commentsState.data ?: return@LaunchedEffect
        if (holder.handledTargetCommentId == targetId) return@LaunchedEffect

        val currentSort = sortBy
        locatingTarget = true
        try {
            var working = comments
            var foundIdx = findCommentRootIndex(working, targetId)
            val currentTotalPages = totalPages.coerceAtLeast(page1Payload.pagination.totalPages.coerceAtLeast(1))

            if (foundIdx < 0 && currentTotalPages > 1) {
                val maxAutoPage = minOf(currentTotalPages, TARGET_COMMENT_MAX_SCAN_PAGES)
                val appended = if (holder.extraSortKey == currentSort) holder.extraComments.toMutableList() else mutableListOf()
                val seen = HashSet<String>(page1Comments.size + appended.size)
                page1Comments.forEach { seen.add(it.id) }
                appended.forEach { seen.add(it.id) }
                var latestLoadedPage = if (holder.extraSortKey == currentSort) holder.loadedPage.coerceAtLeast(1) else 1

                for (nextPage in (latestLoadedPage + 1)..maxAutoPage) {
                    val res = container.postRepository.listComments(
                        postId = postId,
                        page = nextPage,
                        pageSize = COMMENTS_PAGE_SIZE,
                        sortBy = currentSort,
                    )
                    if (res is ApiResult.Success) {
                        latestLoadedPage = nextPage
                        res.data.data.forEach { item ->
                            if (seen.add(item.id)) appended.add(item)
                        }
                        if (sortBy == currentSort) {
                            holder.extraSortKey = currentSort
                            holder.extraComments = appended.toList()
                            holder.loadedPage = nextPage
                            holder.extraTotalPages = res.data.pagination.totalPages.coerceAtLeast(1)
                        }
                        val merged = page1Comments + appended
                        foundIdx = findCommentRootIndex(merged, targetId)
                        if (foundIdx >= 0) {
                            working = merged
                            break
                        }
                    } else {
                        break
                    }
                }
            }

            // Mega-thread fallback (>180 root comments): check newest page 1 once
            if (
                foundIdx < 0 &&
                currentTotalPages > TARGET_COMMENT_MAX_SCAN_PAGES &&
                currentSort != "newest" &&
                holder.triedNewestFallbackForTargetId != targetId
            ) {
                holder.triedNewestFallbackForTargetId = targetId
                val newestRes = container.postRepository.listComments(
                    postId = postId,
                    page = 1,
                    pageSize = COMMENTS_PAGE_SIZE,
                    sortBy = "newest",
                )
                if (newestRes is ApiResult.Success && findCommentRootIndex(newestRes.data.data, targetId) >= 0) {
                    holder.resetPagination("newest")
                    sortBy = "newest"
                    return@LaunchedEffect
                }
            }

            holder.handledTargetCommentId = targetId
            if (foundIdx >= 0) {
                val rootComment = working[foundIdx]
                if (rootComment.folded) {
                    expandedFolded[rootComment.id] = true
                }
                delay(90L)
                // Item index 0 in LazyColumn is "comments_banners"
                commentsListState.animateScrollToItem(foundIdx + 1)
                highlightedCommentId = targetId
                scope.launch {
                    delay(2600L)
                    if (highlightedCommentId == targetId) {
                        highlightedCommentId = null
                    }
                }
            } else {
                delay(80L)
                commentsListState.animateScrollToItem(0)
                notice = "未找到目标评论，可能已被删除或暂不可见"
            }
        } finally {
            locatingTarget = false
        }
    }

    fun dismissSmoothly() {
        scope.launch {
            runCatching { sheetState.hide() }
            onDismiss()
        }
    }

    val displayedCount = if (totalCommentCount > 0) totalCommentCount else comments.size

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.lineStrong) },
        containerColor = colors.tile,
        contentColor = colors.textPrimary,
        scrimColor = colors.scrim,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // 1. Fixed Sheet Header: Title + Count + Sort Toggle + Close Button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 6.dp, top = 0.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "讨论区",
                        style = IgngTheme.type.subpageTitle,
                        color = colors.textPrimary,
                        maxLines = 1,
                    )
                    if (!isInitialLoading || totalCommentCount > 0) {
                        Text(
                            text = BbsFormatters.compactCount(displayedCount),
                            style = IgngTheme.type.meta.copy(fontWeight = FontWeight.Medium),
                            color = colors.textMuted,
                            maxLines = 1,
                        )
                    }
                }
                CommentsSortToggle(
                    sortBy = sortBy,
                    onSelect = { next ->
                        if (sortBy != next) {
                            haptic(IgngHapticKind.Tick)
                            sortBy = next
                            hasNewComments = false
                            holder.resetPagination(next)
                            scope.launch { commentsListState.scrollToItem(0) }
                        }
                    },
                )
                IconButton(
                    onClick = {
                        haptic(IgngHapticKind.Tap)
                        dismissSmoothly()
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭评论区",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            IgngHairlineDivider()

            // 2. Scrollable Middle Area (virtualized LazyColumn with independent scroll & pagination)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    isInitialLoading -> IgngLoadingCenter(loading = true)
                    error != null -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        IgngErrorTile(message = error, onRetry = { commentsHandle.refresh() })
                    }
                    else -> {
                        LazyColumn(
                            state = commentsListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                        ) {
                            item(key = "comments_banners") {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (locatingTarget) {
                                        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                                            IgngInfoBanner(
                                                title = "定位评论中",
                                                message = "正在查找目标评论位置…",
                                                tone = IgngTone.ACCENT,
                                            )
                                        }
                                    }
                                    AnimatedVisibility(
                                        visible = hasNewComments,
                                        enter = expandVertically(IgngMotion.standardSpring(intensity)) +
                                            fadeIn(IgngMotion.microTween(intensity)),
                                        exit = shrinkVertically(IgngMotion.standardSpring(intensity)) +
                                            fadeOut(IgngMotion.microTween(intensity)),
                                    ) {
                                        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                                            IgngInfoBanner(
                                                title = "有新评论发表",
                                                message = "点击刷新即可查看最新讨论。",
                                                tone = IgngTone.ACCENT,
                                                actionLabel = "立即刷新",
                                                onAction = { reloadComments() },
                                            )
                                        }
                                    }
                                    notice?.let { msg ->
                                        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                                            IgngInfoBanner(
                                                title = "评论提示",
                                                message = msg,
                                                tone = IgngTone.ACCENT,
                                                actionLabel = "知道了",
                                                onAction = { notice = null },
                                            )
                                        }
                                    }
                                }
                            }

                            if (comments.isEmpty()) {
                                item(key = "empty_comments") {
                                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)) {
                                        IgngEmptyTile(
                                            title = "还没有评论",
                                            subtitle = if (commentsEnabled) "欢迎发表第一条观点。" else "作者已关闭评论。",
                                        )
                                    }
                                }
                            } else {
                                itemsIndexed(
                                    items = comments,
                                    key = { _, cmt -> "cmt_${cmt.id}" },
                                ) { idx, comment ->
                                    CommentThreadRow(
                                        commentsEnabled = commentsEnabled,
                                        comment = comment,
                                        highlightedCommentId = highlightedCommentId,
                                        isFoldedExpanded = expandedFolded[comment.id] == true,
                                        showDivider = idx < comments.lastIndex,
                                        onToggleFold = {
                                            expandedFolded[comment.id] = !(expandedFolded[comment.id] ?: false)
                                        },
                                        onOpenUser = { uid ->
                                            onDismiss()
                                            onOpenUser(uid)
                                        },
                                        onReply = { target ->
                                            if (activeAccount == null) {
                                                onDismiss()
                                                onRequireLogin()
                                            } else {
                                                haptic(IgngHapticKind.Tick)
                                                reEditTarget = null
                                                replyTarget = target
                                                runCatching { composerFocusRequester.requestFocus() }
                                            }
                                        },
                                        onReEdit = { target ->
                                            haptic(IgngHapticKind.Tick)
                                            replyTarget = null
                                            reEditTarget = target
                                            draftText = target.content
                                            runCatching { composerFocusRequester.requestFocus() }
                                        },
                                        onLike = { target ->
                                            if (activeAccount == null) {
                                                onDismiss()
                                                onRequireLogin()
                                                return@CommentThreadRow
                                            }
                                            haptic(IgngHapticKind.Tick)
                                            scope.launch {
                                                when (val r = container.postRepository.toggleCommentLike(target.id)) {
                                                    is ApiResult.Success -> {
                                                        commentsHandle.mutateLocal { cur ->
                                                            cur.copy(
                                                                data = patchCommentLikeRecursive(
                                                                    cur.data,
                                                                    target.id,
                                                                    r.data.liked,
                                                                    r.data.likeCount,
                                                                ),
                                                            )
                                                        }
                                                        if (holder.extraSortKey == sortBy && holder.extraComments.isNotEmpty()) {
                                                            holder.extraComments = patchCommentLikeRecursive(
                                                                holder.extraComments,
                                                                target.id,
                                                                r.data.liked,
                                                                r.data.likeCount,
                                                            )
                                                        }
                                                    }
                                                    is ApiResult.Failure -> notice = r.error.message
                                                }
                                            }
                                        },
                                        onDelete = { target ->
                                            haptic(IgngHapticKind.Warning)
                                            deletePendingComment = target
                                        },
                                        onReport = { cmtId ->
                                            if (activeAccount == null) {
                                                onDismiss()
                                                onRequireLogin()
                                            } else {
                                                onReportComment(cmtId)
                                            }
                                        },
                                    )
                                }

                                item(key = "comments_footer") {
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = loadingMore,
                                        enter = fadeIn(IgngMotion.microTween(intensity)),
                                        exit = fadeOut(IgngMotion.microTween(intensity)),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 14.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            IgngFoldedCoreGlyph(size = 22.dp)
                                        }
                                    }
                                    if (!loadingMore && page >= totalPages) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 14.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "已加载全部评论",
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

            // 3. Pinned Bottom Composer Dock (with @mention tray & IME avoidance)
            IgngHairlineDivider()
            CommentsComposerDock(
                commentsEnabled = commentsEnabled,
                isSignedIn = activeAccount != null,
                draftText = draftText,
                onDraftChange = { draftText = it },
                replyTarget = replyTarget,
                onClearReply = { replyTarget = null },
                reEditTarget = reEditTarget,
                onClearReEdit = {
                    reEditTarget = null
                    draftText = ""
                },
                sending = sending,
                showMentionPicker = showMentionPicker,
                onToggleMentionPicker = { showMentionPicker = !showMentionPicker },
                mentionQuery = mentionQuery,
                onMentionQueryChange = { mentionQuery = it },
                mentionCandidates = mentionCandidates,
                onSelectMention = { u ->
                    draftText = "$draftText @${u.username} ".trimStart()
                    selectedMentionIds = (selectedMentionIds + u.id).distinct()
                    mentionQuery = ""
                    showMentionPicker = false
                },
                focusRequester = composerFocusRequester,
                onRequireLogin = {
                    onDismiss()
                    onRequireLogin()
                },
                onSubmit = {
                    val text = draftText.trim()
                    if (text.isEmpty() || sending) return@CommentsComposerDock
                    sending = true
                    scope.launch {
                        when (
                            val res = container.postRepository.createComment(
                                postId = postId,
                                request = CreateCommentRequest(
                                    content = text,
                                    parentId = replyTarget?.id,
                                    reEditCommentId = reEditTarget?.id,
                                    mentionUserIds = selectedMentionIds.takeIf { it.isNotEmpty() },
                                ),
                            )
                        ) {
                            is ApiResult.Success -> {
                                haptic(IgngHapticKind.Confirm)
                                draftText = ""
                                replyTarget = null
                                reEditTarget = null
                                selectedMentionIds = emptyList()
                                showMentionPicker = false
                                notice = if (res.data.reviewPending) "评论已提交，正在等待审核" else "评论发表成功"
                                reloadComments()
                            }
                            is ApiResult.Failure -> notice = res.error.message
                        }
                        sending = false
                    }
                },
            )
        }
    }

    deletePendingComment?.let { target ->
        IgngConfirmDialog(
            title = "删除这条评论？",
            message = "删除后无法恢复，相关回复也可能不再展示。",
            confirmLabel = "确认删除",
            danger = true,
            loading = deletingComment,
            extraContent = {
                IgngTile(
                    soft = true,
                    padding = PaddingValues(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = target.author?.displayName ?: "匿名用户",
                        style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = target.content,
                        style = IgngTheme.type.body,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            onConfirm = {
                if (deletingComment) return@IgngConfirmDialog
                deletingComment = true
                scope.launch {
                    when (val r = container.postRepository.deleteComment(target.id)) {
                        is ApiResult.Success -> {
                            if (replyTarget?.id == target.id) replyTarget = null
                            if (reEditTarget?.id == target.id) {
                                reEditTarget = null
                                draftText = ""
                            }
                            deletePendingComment = null
                            notice = "评论已删除"
                            container.postRepository.adjustCachedCommentCount(postId, -1)
                            reloadComments()
                        }
                        is ApiResult.Failure -> {
                            deletePendingComment = null
                            notice = r.error.message
                        }
                    }
                    deletingComment = false
                }
            },
            onDismiss = { if (!deletingComment) deletePendingComment = null },
        )
    }
}

@Composable
private fun CommentsSortToggle(
    sortBy: String,
    onSelect: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val trackShape = RoundedCornerShape(8.dp)
    val thumbShape = RoundedCornerShape(6.dp)
    Row(
        modifier = Modifier
            .clip(trackShape)
            .background(colors.tileSoft)
            .border(IgngStroke.hairline, colors.line, trackShape)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf("oldest" to "最早", "newest" to "最新", "hot" to "最热").forEach { (key, label) ->
            val picked = sortBy == key
            Box(
                modifier = Modifier
                    .clip(thumbShape)
                    .background(if (picked) colors.tile else Color.Transparent)
                    .then(
                        if (picked) Modifier.border(IgngStroke.hairline, colors.line, thumbShape) else Modifier,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSelect(key) },
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = IgngTheme.type.meta.copy(
                        fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (picked) colors.accent else colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun CommentsComposerDock(
    commentsEnabled: Boolean,
    isSignedIn: Boolean,
    draftText: String,
    onDraftChange: (String) -> Unit,
    replyTarget: CommentDto?,
    onClearReply: () -> Unit,
    reEditTarget: CommentDto?,
    onClearReEdit: () -> Unit,
    sending: Boolean,
    showMentionPicker: Boolean,
    onToggleMentionPicker: () -> Unit,
    mentionQuery: String,
    onMentionQueryChange: (String) -> Unit,
    mentionCandidates: List<UserBriefDto>,
    onSelectMention: (UserBriefDto) -> Unit,
    focusRequester: FocusRequester,
    onRequireLogin: () -> Unit,
    onSubmit: () -> Unit,
) {
    val colors = IgngTheme.colors
    val intensity = IgngTheme.motionIntensity
    var inputFocused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.tile)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!commentsEnabled) {
            Text(
                text = "作者已关闭评论",
                style = IgngTheme.type.caption,
                color = colors.textMuted,
                modifier = Modifier.padding(vertical = 4.dp),
            )
            return
        }

        if (!isSignedIn) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "登录后参与讨论与 @提及互动",
                    style = IgngTheme.type.caption,
                    color = colors.textSecondary,
                )
                IgngButton(
                    text = "去登录",
                    style = IgngButtonStyle.Primary,
                    compact = true,
                    onClick = onRequireLogin,
                )
            }
            return
        }

        // @mention picker tray expanding cleanly above the input bar
        AnimatedVisibility(
            visible = showMentionPicker,
            enter = expandVertically(IgngMotion.standardSpring(intensity)) + fadeIn(IgngMotion.microTween(intensity)),
            exit = shrinkVertically(IgngMotion.standardSpring(intensity)) + fadeOut(IgngMotion.microTween(intensity)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(IgngRadius.inner))
                    .background(colors.tileSoft)
                    .border(IgngStroke.hairline, colors.line, RoundedCornerShape(IgngRadius.inner))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IgngSearchField(
                    value = mentionQuery,
                    onValueChange = onMentionQueryChange,
                    placeholder = "输入用户名或昵称搜索 @提及对象",
                    modifier = Modifier.fillMaxWidth(),
                )
                if (mentionCandidates.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 168.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        mentionCandidates.forEach { u ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(IgngRadius.control))
                                    .background(colors.tile)
                                    .clickable { onSelectMention(u) }
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                IgngAvatar(u.avatarUrl, u.displayName, size = 24.dp)
                                Text(
                                    text = "${u.displayName} (@${u.username})",
                                    style = IgngTheme.type.caption,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Active reply / re-edit context bar
        replyTarget?.let { target ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.accentSoft)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "回复 ${target.author?.displayName ?: "评论"}",
                    style = IgngTheme.type.meta.copy(fontWeight = FontWeight.Medium),
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "取消",
                    style = IgngTheme.type.meta,
                    color = colors.textSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onClearReply)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        reEditTarget?.let {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.warningBg)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "修改未通过的评论并重新送审",
                    style = IgngTheme.type.meta.copy(fontWeight = FontWeight.Medium),
                    color = colors.warning,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "取消",
                    style = IgngTheme.type.meta,
                    color = colors.textSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onClearReEdit)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // Compact bottom input row
        val fieldShape = RoundedCornerShape(IgngRadius.control)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(
                onClick = onToggleMentionPicker,
                modifier = Modifier.size(38.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AlternateEmail,
                    contentDescription = "提及用户",
                    tint = if (showMentionPicker) colors.accent else colors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(fieldShape)
                    .background(colors.tileSoft)
                    .border(
                        width = if (inputFocused) IgngStroke.focus else IgngStroke.hairline,
                        color = if (inputFocused) colors.accent else colors.lineStrong,
                        shape = fieldShape,
                    )
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                if (draftText.isEmpty()) {
                    Text(
                        text = replyTarget?.let { "回复 ${it.author?.displayName ?: "评论"}…" }
                            ?: "写下你的看法，支持 @提及…",
                        style = IgngTheme.type.body,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = draftText,
                    onValueChange = onDraftChange,
                    textStyle = IgngTheme.type.body.copy(color = colors.textPrimary),
                    cursorBrush = SolidColor(colors.accent),
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { inputFocused = it.isFocused },
                )
            }
            IgngButton(
                text = if (reEditTarget != null) "重提" else "发送",
                style = IgngButtonStyle.Primary,
                compact = true,
                enabled = draftText.isNotBlank(),
                loading = sending,
                onClick = onSubmit,
            )
        }
    }
}

@Composable
private fun CommentThreadRow(
    comment: CommentDto,
    commentsEnabled: Boolean,
    highlightedCommentId: String?,
    isFoldedExpanded: Boolean,
    showDivider: Boolean,
    onToggleFold: () -> Unit,
    onOpenUser: (String) -> Unit,
    onReply: (CommentDto) -> Unit,
    onReEdit: (CommentDto) -> Unit,
    onLike: (CommentDto) -> Unit,
    onDelete: (CommentDto) -> Unit,
    onReport: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            CommentContentBlock(
                comment = comment,
                commentsEnabled = commentsEnabled,
                highlightedCommentId = highlightedCommentId,
                isFoldedExpanded = isFoldedExpanded,
                isReply = false,
                onToggleFold = onToggleFold,
                onOpenUser = onOpenUser,
                onReply = onReply,
                onReEdit = onReEdit,
                onLike = onLike,
                onDelete = onDelete,
                onReport = onReport,
            )

            if (comment.replies.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 42.dp, end = 8.dp, bottom = 6.dp)
                        .clip(RoundedCornerShape(IgngRadius.inner))
                        .background(colors.tileSoft)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                ) {
                    comment.replies.forEachIndexed { rIdx, reply ->
                        CommentContentBlock(
                            comment = reply,
                            commentsEnabled = commentsEnabled,
                            highlightedCommentId = highlightedCommentId,
                            isFoldedExpanded = true,
                            isReply = true,
                            onToggleFold = {},
                            onOpenUser = onOpenUser,
                            onReply = onReply,
                            onReEdit = onReEdit,
                            onLike = onLike,
                            onDelete = onDelete,
                            onReport = onReport,
                        )
                        if (rIdx < comment.replies.lastIndex) {
                            Spacer(Modifier.height(4.dp))
                            IgngHairlineDivider(startIndent = 6.dp, endIndent = 6.dp)
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }
        }
        if (showDivider) {
            IgngHairlineDivider(startIndent = 16.dp, endIndent = 16.dp)
        }
    }
}

@Composable
private fun CommentContentBlock(
    comment: CommentDto,
    commentsEnabled: Boolean,
    highlightedCommentId: String?,
    isFoldedExpanded: Boolean,
    isReply: Boolean,
    onToggleFold: () -> Unit,
    onOpenUser: (String) -> Unit,
    onReply: (CommentDto) -> Unit,
    onReEdit: (CommentDto) -> Unit,
    onLike: (CommentDto) -> Unit,
    onDelete: (CommentDto) -> Unit,
    onReport: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val intensity = IgngTheme.motionIntensity
    val isHighlighted = highlightedCommentId == comment.id
    val bringIntoViewRequester = remember { BringIntoViewRequester() }

    LaunchedEffect(isHighlighted) {
        if (isHighlighted) {
            delay(200L)
            runCatching { bringIntoViewRequester.bringIntoView() }
        }
    }

    val highlightBg by animateColorAsState(
        targetValue = if (isHighlighted) colors.accentSoft else Color.Transparent,
        animationSpec = IgngMotion.normalTween(intensity),
        label = "commentHighlightBg",
    )
    val highlightBorder by animateColorAsState(
        targetValue = if (isHighlighted) colors.accent else Color.Transparent,
        animationSpec = IgngMotion.normalTween(intensity),
        label = "commentHighlightBorder",
    )
    val highlightShape = RoundedCornerShape(if (isReply) IgngRadius.control else IgngRadius.inner)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoViewRequester)
            .clip(highlightShape)
            .background(highlightBg, highlightShape)
            .then(
                if (highlightBorder.alpha > 0.01f) {
                    Modifier.border(IgngStroke.focus, highlightBorder, highlightShape)
                } else {
                    Modifier
                },
            )
            .padding(
                horizontal = if (isReply) 6.dp else 8.dp,
                vertical = if (isReply) 4.dp else 6.dp,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IgngAvatar(
                avatarUrl = comment.author?.avatarUrl,
                displayName = comment.author?.displayName ?: "用户",
                size = if (isReply) 20.dp else 26.dp,
                onClick = comment.author?.id?.let { uid -> { onOpenUser(uid) } },
            )
            Text(
                text = comment.author?.displayName ?: "匿名用户",
                style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .let { mod ->
                        val uid = comment.author?.id
                        if (uid != null) mod.clickable { onOpenUser(uid) } else mod
                    },
            )
            Text(
                text = BbsFormatters.relativeTime(comment.createdAt),
                style = IgngTheme.type.meta,
                color = colors.textMuted,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            if (comment.status == 2) {
                IgngBadge(text = "审核中", tone = IgngBadgeTone.Warning)
            } else if (comment.status == 1) {
                IgngBadge(text = "未通过", tone = IgngBadgeTone.Danger)
            }
        }

        Spacer(Modifier.height(6.dp))

        val contentStartIndent = if (isReply) 0.dp else 34.dp
        Column(modifier = Modifier.padding(start = contentStartIndent)) {
            if (comment.folded && !isFoldedExpanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(IgngRadius.control))
                        .background(colors.tileSoft)
                        .clickable(onClick = onToggleFold)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("该评论已被社区规则折叠", style = IgngTheme.type.caption, color = colors.textMuted)
                    Text("展开查看", style = IgngTheme.type.meta.copy(fontWeight = FontWeight.Medium), color = colors.accent)
                }
            } else {
                Text(
                    text = comment.content,
                    style = IgngTheme.type.body,
                    color = colors.textPrimary,
                )
                comment.moderation?.summary?.takeIf { it.isNotBlank() }?.let { modSummary ->
                    Spacer(Modifier.height(4.dp))
                    Text("审核提示：$modSummary", style = IgngTheme.type.caption, color = colors.warning)
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onLike(comment) }
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (comment.isLiked) Icons.Rounded.ThumbUp else Icons.Rounded.ThumbUpOffAlt,
                        contentDescription = "点赞",
                        tint = if (comment.isLiked) colors.accent else colors.textMuted,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = BbsFormatters.compactCount(comment.likeCount),
                        style = IgngTheme.type.meta,
                        color = if (comment.isLiked) colors.accent else colors.textMuted,
                    )
                }
                if (commentsEnabled && !isReply) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onReply(comment) }
                            .padding(horizontal = 4.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Reply,
                            contentDescription = "回复",
                            tint = colors.textMuted,
                            modifier = Modifier.size(15.dp),
                        )
                        Text("回复", style = IgngTheme.type.meta, color = colors.textMuted)
                    }
                }
                if (commentsEnabled && comment.canReEdit) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onReEdit(comment) }
                            .padding(horizontal = 4.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "修改重提",
                            tint = colors.warning,
                            modifier = Modifier.size(15.dp),
                        )
                        Text("修改重提", style = IgngTheme.type.meta, color = colors.warning)
                    }
                }
                Spacer(Modifier.weight(1f))
                if (comment.canDelete) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onDelete(comment) }
                            .padding(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "删除",
                            tint = colors.danger,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onReport(comment.id) }
                            .padding(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Flag,
                            contentDescription = "举报",
                            tint = colors.textMuted,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }
}
