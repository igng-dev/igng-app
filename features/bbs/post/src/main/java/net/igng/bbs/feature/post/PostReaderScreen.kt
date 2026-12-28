package net.igng.bbs.feature.post

import android.content.Intent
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.igng.bbs.common.BbsFloatingArticleBar
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.data.BbsCacheTags
import net.igng.bbs.core.data.CreateReportRequest
import net.igng.bbs.core.model.AppPreferences
import net.igng.bbs.core.model.BbsFormatters
import net.igng.bbs.core.model.PostDetailDto
import net.igng.core.designsystem.IgngAvatar
import net.igng.core.designsystem.IgngContentWidths
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngImageLightbox
import net.igng.core.designsystem.IgngInfoBanner
import net.igng.core.designsystem.IgngLazyColumnScrollbar
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngPrimaryButton
import net.igng.core.designsystem.IgngPullToRefreshBox
import net.igng.core.designsystem.IgngReaderTypographySheet
import net.igng.core.designsystem.IgngSecondaryButton
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.designsystem.IgngTopRefreshBar
import net.igng.core.designsystem.ProvideIgngReaderSurface
import net.igng.core.designsystem.igngContentWidth
import net.igng.core.designsystem.readerSurfaceColors
import net.igng.core.designsystem.rememberIgngScrollBarVisibility
import net.igng.core.markdown.IgngMarkdownBlockView
import net.igng.core.markdown.MarkdownBlock
import net.igng.core.markdown.MarkdownParser
import net.igng.core.network.ApiResult

// Body, table of contents and attachments are exclusively owned by this visit.
private class PostVisit {
    var data by mutableStateOf<PostDetailDto?>(null)
    var error by mutableStateOf<String?>(null)
    var loading by mutableStateOf(true)
    var request by mutableStateOf(0)
    fun refresh() { request++ }
    fun mutateLocal(transform: (PostDetailDto) -> PostDetailDto) { data = data?.let(transform) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PostReaderScreen(
    container: BbsAppContainer,
    postId: String,
    initialOpenComments: Boolean = false,
    targetCommentId: String? = null,
    commentsRequest: Int = 0,
    resume: Boolean,
    fromStart: Boolean,
    onNextPost: (String) -> Unit,
    onBack: () -> Unit,
    onOpenPost: (String) -> Unit,
    onOpenColumn: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onOpenTag: (String) -> Unit,
    onOpenLink: (String) -> Unit,
    onEditPost: (String) -> Unit,
    onRequireLogin: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = IgngTheme.colors
    val prefs by container.settingsRepository.preferences.collectAsState(initial = AppPreferences())
    val bootstrap by container.bootstrap.collectAsState()
    val activeAccount by container.sessionStore.activeAccount.collectAsState()
    val readingUserId = activeAccount?.userId

    val (_, readerPrimary, readerSecondary) = colors.readerSurfaceColors(prefs.reader.canvasTone)

    val visit = remember(postId, readingUserId) { PostVisit() }
    LaunchedEffect(visit, visit.request) {
        visit.loading = true
        visit.error = null
        when (val result = container.postRepository.getPostDetail(postId)) {
            is ApiResult.Success -> visit.data = result.data
            is ApiResult.Failure -> {
                visit.data = null
                visit.error = result.error.message
            }
        }
        visit.loading = false
    }
    val detail = visit.data
    var confirmedImages by remember(visit, detail?.mediaMeta) { mutableStateOf(emptySet<String>()) }
    val imageWarnings = detail?.mediaMeta.orEmpty().filter { (id, meta) ->
        meta.display == "WARN_IMAGE" && id !in confirmedImages
    }
    val visibleImages = detail?.mediaUrls.orEmpty() - imageWarnings.keys

    val liked = detail?.viewerState?.isLiked ?: false
    val likeCount = detail?.likeCount ?: 0
    val favorited = detail?.viewerState?.isFavorited ?: false
    val followingAuthor = detail?.viewerState?.isFollowingAuthor ?: false

    // The restriction gate below still applies. Restoring a dismissed deep link must not reopen it.
    var showCommentsSheet by rememberSaveable(postId, initialOpenComments, targetCommentId, commentsRequest) {
        mutableStateOf(initialOpenComments || !targetCommentId.isNullOrBlank())
    }
    var commentsExternalNotice by remember { mutableStateOf<String?>(null) }
    var showTocSheet by remember { mutableStateOf(false) }
    var showTypoSheet by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    var reportTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var lightboxIndex by rememberSaveable(postId) { mutableStateOf<Int?>(null) }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }

    // A predictive-back preview can compose the previous entry without resuming it.
    var viewRecorded by rememberSaveable(postId) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, detail?.id, detail?.requiresWarning) {
        val current = detail?.takeUnless { it.requiresWarning } ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!viewRecorded) {
                delay(1200L)
                viewRecorded = true
                container.postRepository.recordView(current.id)
            }
        }
    }

    val document = remember(detail?.requiresWarning, detail?.content, detail?.format, detail?.id, visibleImages, detail?.mediaMeta) {
        val d = detail?.takeUnless { it.requiresWarning } ?: return@remember null
        MarkdownParser.parse(
            source = d.content,
            format = d.format,
            resolveUrl = { raw ->
                container.endpoints.resolvePostMediaUrl(raw, d.id, visibleImages)
            },
            resolveImageAspectRatio = { raw, resolved ->
                container.endpoints.resolvePostMediaAspectRatio(raw, d.mediaMeta)
                    ?: container.endpoints.resolvePostMediaAspectRatio(resolved, d.mediaMeta)
            },
        )
    }

    val listState = rememberLazyListState()
    val headerItemsCount = 2 // meta header + optional summary/column

    val barVisibility = rememberIgngScrollBarVisibility(hideThreshold = 32.dp, showThreshold = 20.dp)
    LaunchedEffect(listState.firstVisibleItemIndex, listState.canScrollForward) {
        if (listState.firstVisibleItemIndex <= 1 || !listState.canScrollForward) {
            barVisibility.forceShow()
        }
    }

    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    ProvideIgngReaderSurface(tone = prefs.reader.canvasTone) {
        val surfaceColors = IgngTheme.colors
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(surfaceColors.canvas)
                .igngContentWidth(IgngContentWidths.Reading)
                .statusBarsPadding(),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                IgngTopBar(
                    title = detail?.category?.let { BbsFormatters.categoryDisplayName(it) } ?: "文章阅读",
                    onBack = onBack,
                    actions = {
                        if (document?.toc?.isNotEmpty() == true) {
                            IconButton(onClick = { showTocSheet = true }) {
                                Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, contentDescription = "文章目录", tint = readerPrimary)
                            }
                        }
                        IconButton(onClick = { showTypoSheet = true }) {
                            Icon(Icons.Rounded.TextFields, contentDescription = "阅读排版", tint = readerPrimary)
                        }
                        if (detail?.viewerState?.canEdit == true) {
                            IconButton(onClick = { onEditPost(detail.id) }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "编辑文章", tint = colors.accent)
                            }
                        }
                        if (detail != null) {
                            IconButton(onClick = {
                                if (activeAccount == null) {
                                    onRequireLogin()
                                } else {
                                    reportTarget = "post" to detail.id
                                    showReportDialog = true
                                }
                            }) {
                                Icon(Icons.Rounded.Flag, contentDescription = "举报", tint = readerSecondary)
                            }
                        }
                    },
                )

                val showArticlePullRefresh = detail != null && !detail.requiresWarning
                if (!showArticlePullRefresh) {
                    IgngTopRefreshBar(
                        active = visit.loading,
                    )
                }

                when {
                    visit.loading && detail == null -> IgngLoadingCenter(loading = true)
                    visit.error != null && detail == null -> Box(Modifier.padding(16.dp)) {
                        IgngErrorTile(message = visit.error!!, onRetry = { visit.refresh() })
                    }
                    detail != null -> {
                        val d = detail
                        if (d.requiresWarning) {
                            Box(modifier = Modifier.padding(16.dp)) {
                                IgngTile {
                                    Text("内容受限提示", style = IgngTheme.type.sectionTitle, color = colors.warning)
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = d.warningMessage?.ifBlank { null } ?: d.restrictedReason?.ifBlank { null }
                                            ?: "本文被标记为受限制内容，仅限通过链接访问并确认后浏览。",
                                        style = IgngTheme.type.body,
                                        color = colors.textSecondary,
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        IgngSecondaryButton(text = "返回", onClick = onBack, modifier = Modifier.weight(1f))
                                        IgngPrimaryButton(
                                            text = if (d.warningChallenge.isNullOrBlank()) "前往网页" else "确认继续阅读",
                                            onClick = {
                                                if (container.postRepository.confirmWarning(postId, d.warningChallenge)) {
                                                    visit.refresh()
                                                } else {
                                                    onOpenLink(d.webUrl ?: container.endpoints.postWebUrl(d.numericId))
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        } else {
                            IgngPullToRefreshBox(
                                isRefreshing = visit.loading,
                                isRevalidating = false,
                                onRefresh = {
                                    visit.refresh()
                                    container.swrCache.markStale(BbsCacheTags.COMMENTS)
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    LazyColumn(
                                    state = listState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .nestedScroll(barVisibility.nestedScrollConnection),
                                    contentPadding = PaddingValues(
                                        start = 18.dp,
                                        end = 18.dp,
                                        top = 12.dp,
                                        bottom = navBottomPadding + 96.dp,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    // Item 0: Title, Author, Collaborators, Meta
                                    item(key = "post_header") {
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            feedbackBanner?.let { msg ->
                                                IgngInfoBanner(title = "提示", message = msg, tone = IgngTone.ACCENT)
                                            }
                                            if (d.moderationStatus == "pending" || d.moderationStatus == "rejected") {
                                                IgngInfoBanner(
                                                    title = if (d.moderationStatus == "pending") "审核处理中" else "审核未通过",
                                                    message = d.rejectionReason?.ifBlank { null }
                                                        ?: "当前版本状态为：${BbsFormatters.postStatusLabel(d.status, d.banStatus, d.moderationStatus)}",
                                                    tone = if (d.moderationStatus == "rejected") IgngTone.DANGER else IgngTone.WARNING,
                                                )
                                            }
                                            Text(
                                                text = d.title,
                                                style = IgngTheme.type.pageTitle.copy(fontWeight = FontWeight.Bold),
                                                color = readerPrimary,
                                            )
                                            // Author row
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                IgngAvatar(
                                                    avatarUrl = d.author?.avatarUrl,
                                                    displayName = d.author?.displayName ?: "作者",
                                                    size = 38.dp,
                                                    onClick = d.author?.id?.let { uid -> { onOpenUser(uid) } },
                                                )
                                                Column(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clickable { d.author?.id?.let(onOpenUser) },
                                                ) {
                                                    Text(
                                                        text = d.author?.displayName ?: "匿名用户",
                                                        style = IgngTheme.type.bodyMedium,
                                                        color = readerPrimary,
                                                    )
                                                    Text(
                                                        text = "${BbsFormatters.relativeTime(d.firstPublishedAt ?: d.createdAt)} · ${BbsFormatters.readingMinutesLabel(d.readingMinutes)} · ${BbsFormatters.compactCount(d.views)} 阅读",
                                                        style = IgngTheme.type.meta,
                                                        color = readerSecondary,
                                                    )
                                                }
                                                val author = d.author
                                                if (!d.viewerState.isOwner && author != null) {
                                                    IgngTagChip(
                                                        text = if (followingAuthor) "已关注" else "+ 关注",
                                                        selected = followingAuthor,
                                                        tone = IgngTone.ACCENT,
                                                        onClick = {
                                                            if (activeAccount == null) { onRequireLogin(); return@IgngTagChip }
                                                            val prevFollowing = followingAuthor
                                                            visit.mutateLocal { cur ->
                                                                cur.copy(viewerState = cur.viewerState.copy(isFollowingAuthor = !prevFollowing))
                                                            }
                                                            scope.launch {
                                                                when (val r = container.profileRepository.toggleFollow(author.id)) {
                                                                    is ApiResult.Success -> Unit
                                                                    is ApiResult.Failure -> {
                                                                        visit.mutateLocal { cur ->
                                                                            cur.copy(viewerState = cur.viewerState.copy(isFollowingAuthor = prevFollowing))
                                                                        }
                                                                        feedbackBanner = r.error.message
                                                                    }
                                                                }
                                                            }
                                                        },
                                                    )
                                                }
                                            }
                                            // Collaborators bylines
                                            if (d.collaborators.isNotEmpty()) {
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    d.collaborators.forEach { c ->
                                                        IgngTagChip(
                                                            text = "${c.roleTitle}：${c.user?.displayName ?: "协作者"}",
                                                            tone = IgngTone.NEUTRAL,
                                                            onClick = c.user?.id?.let { uid -> { onOpenUser(uid) } },
                                                        )
                                                    }
                                                }
                                            }
                                            // Tags
                                            val displayTags = BbsFormatters.visiblePostTags(d.tags, d.category)
                                            if (displayTags.isNotEmpty()) {
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    displayTags.forEach { tag ->
                                                        IgngTagChip(
                                                            text = BbsFormatters.tagDisplayLabel(tag),
                                                            onClick = { onOpenTag(tag) },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // Item 1: Summary + Column card
                                    item(key = "post_context_cards") {
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            imageWarnings.forEach { (id, warning) ->
                                                IgngTile {
                                                    Text(warning.warningMessage ?: "这张图片已设为限制查看。", color = colors.warning)
                                                    IgngSecondaryButton(text = "确认查看图片 · " + id.takeLast(6), onClick = {
                                                        val target = container.endpoints.resolveMediaUrl(d.mediaUrls[id])
                                                        if (target != null && container.httpClient.reviewSession.confirm(target, warning.warningChallenge)) {
                                                            confirmedImages += id
                                                        } else visit.refresh()
                                                    })
                                                }
                                            }
                                            d.coverUrl?.takeIf { url -> imageWarnings.keys.none { d.mediaUrls[it] == url } }
                                                ?.let { net.igng.core.designsystem.IgngContentImage(container.endpoints.resolveMediaUrl(it), "文章封面", Modifier.fillMaxWidth()) }
                                            val displays = d.mediaMeta.values.mapNotNull { it.display }
                                            if ("LIMITED_PLACEHOLDER" in displays || "PENDING_PLACEHOLDER" in displays) {
                                                IgngInfoBanner(
                                                    title = "部分图片已隐藏",
                                                    message = "图片限制查看或待审核，可在账户安全中调整图片显示设置。",
                                                    tone = IgngTone.WARNING,
                                                )
                                            }
                                            d.copyright?.takeIf { it.isNotBlank() }?.let { Text(it, color = colors.textSecondary) }
                                            d.summary?.takeIf { it.isNotBlank() }?.let { summary ->
                                                IgngTile(soft = true, padding = PaddingValues(14.dp)) {
                                                    Text("摘要", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.accent)
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(summary, style = IgngTheme.type.body, color = colors.textSecondary)
                                                }
                                            }
                                            d.column?.let { col ->
                                                IgngTile(
                                                    soft = true,
                                                    padding = PaddingValues(14.dp),
                                                    onClick = { onOpenColumn(col.id) },
                                                ) {
                                                    Text("收录于专栏 · ${col.name}", style = IgngTheme.type.bodyMedium, color = colors.accent)
                                                    col.description?.takeIf { it.isNotBlank() }?.let {
                                                        Spacer(Modifier.height(2.dp))
                                                        Text(it, style = IgngTheme.type.caption, color = colors.textSecondary, maxLines = 1)
                                                    }
                                                }
                                            }
                                            IgngHairlineDivider()
                                        }
                                    }

                                    // Native Markdown / HTML AST Blocks
                                    val blocks = document?.blocks.orEmpty()
                                    itemsIndexed(blocks, key = { idx, _ -> "blk_$idx" }) { _, block ->
                                        IgngMarkdownBlockView(
                                            block = block,
                                            typography = prefs.reader,
                                            onImageClick = { url ->
                                                val idx = document?.imageUrls?.indexOf(url) ?: -1
                                                if (idx >= 0) lightboxIndex = idx
                                            },
                                            onLinkClick = onOpenLink,
                                            onMentionClick = onOpenUser,
                                        )
                                    }

                                    // Series Navigation Card
                                    item(key = "series_nav") {
                                        d.series?.let { ser ->
                                            IgngTile(soft = true) {
                                                Text(
                                                    text = "系列合集 · ${ser.name}（第 ${ser.currentIndex + 1} / ${ser.totalChapters} 篇）",
                                                    style = IgngTheme.type.bodyMedium,
                                                    color = colors.accent,
                                                )
                                                Spacer(Modifier.height(10.dp))
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                                    ser.prevPost?.let { prev ->
                                                        IgngSecondaryButton(
                                                            text = "上一篇",
                                                            onClick = { onOpenPost(prev.id) },
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                    }
                                                    ser.nextPost?.let { next ->
                                                        IgngPrimaryButton(
                                                            text = "下一篇",
                                                            onClick = { onNextPost(next.id) },
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // Keep the discussion outside the indexed article blocks.
                                    item(key = "comments_entry") {
                                        PostCommentsEntryStrip(
                                            commentsEnabled = d.commentsEnabled,
                                            commentCount = d.commentCount,
                                            onClick = { showCommentsSheet = true },
                                        )
                                    }
                                    }

                                    if (activeAccount?.userId == readingUserId && document != null) {
                                        ReadingTracker(container, readingUserId, d, document, listState,
                                            headerItemsCount, resume, fromStart,
                                            articleVisible = !showCommentsSheet, openedForComments = initialOpenComments,
                                            modifier = Modifier.align(Alignment.BottomCenter)
                                                .padding(bottom = navBottomPadding + 86.dp))
                                    }
                                    IgngLazyColumnScrollbar(
                                        listState = listState,
                                        thumbColor = readerSecondary,
                                        activeThumbColor = colors.accent,
                                        bottomPadding = navBottomPadding + 84.dp,
                                        modifier = Modifier.align(Alignment.CenterEnd),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Auto-hiding Floating Article Action Bar
            if (detail != null && !detail.requiresWarning) {
                BbsFloatingArticleBar(
                    visible = barVisibility.visible,
                    liked = liked,
                    likeCount = likeCount,
                    favorited = favorited,
                    commentCount = detail.commentCount,
                    onLike = {
                        if (activeAccount == null) { onRequireLogin(); return@BbsFloatingArticleBar }
                        val prevLiked = liked
                        val prevCount = likeCount
                        val nextLiked = !prevLiked
                        val nextCount = (prevCount + if (nextLiked) 1 else -1).coerceAtLeast(0)
                        visit.mutateLocal { cur ->
                            cur.copy(
                                likeCount = nextCount,
                                viewerState = cur.viewerState.copy(isLiked = nextLiked),
                            )
                        }
                        scope.launch {
                            when (val r = container.postRepository.toggleLike(detail.id)) {
                                is ApiResult.Success -> Unit
                                is ApiResult.Failure -> {
                                    visit.mutateLocal { cur ->
                                        cur.copy(
                                            likeCount = prevCount,
                                            viewerState = cur.viewerState.copy(isLiked = prevLiked),
                                        )
                                    }
                                    feedbackBanner = r.error.message
                                }
                            }
                        }
                    },
                    onFavorite = {
                        if (activeAccount == null) { onRequireLogin(); return@BbsFloatingArticleBar }
                        val prevFav = favorited
                        visit.mutateLocal { cur ->
                            cur.copy(viewerState = cur.viewerState.copy(isFavorited = !prevFav))
                        }
                        scope.launch {
                            when (val r = container.postRepository.toggleFavorite(detail.id)) {
                                is ApiResult.Success -> Unit
                                is ApiResult.Failure -> {
                                    visit.mutateLocal { cur ->
                                        cur.copy(viewerState = cur.viewerState.copy(isFavorited = prevFav))
                                    }
                                    feedbackBanner = r.error.message
                                }
                            }
                        }
                    },
                    onComment = {
                        showCommentsSheet = true
                    },
                    onShare = {
                        val url = detail.webUrl ?: container.endpoints.postWebUrl(detail.numericId)
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, detail.title)
                            putExtra(Intent.EXTRA_TEXT, "${detail.title}\n$url")
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "分享文章"))
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }

        // Modal Comments Sheet inherits active reader canvas tone (Default / Warm Paper / Ink Dark)
        if (showCommentsSheet && detail != null && !detail.requiresWarning) {
            PostCommentsSheet(
                commentsEnabled = detail.commentsEnabled,
                totalCommentCount = detail.commentCount,
                container = container,
                postId = detail.id,
                targetCommentId = targetCommentId,
                externalNotice = commentsExternalNotice,
                onConsumeExternalNotice = { commentsExternalNotice = null },
                onDismiss = { showCommentsSheet = false },
                onOpenUser = onOpenUser,
                onReportComment = { cmtId ->
                    if (activeAccount == null) {
                        showCommentsSheet = false
                        onRequireLogin()
                    } else {
                        reportTarget = "comment" to cmtId
                        showReportDialog = true
                    }
                },
                onRequireLogin = onRequireLogin,
            )
        }
    }

    // Image Lightbox
    lightboxIndex?.takeIf { detail != null && !detail.requiresWarning }?.let { idx ->
        val imageBlocks = remember(document) {
            document?.blocks?.filterIsInstance<MarkdownBlock.Image>().orEmpty()
        }
        IgngImageLightbox(
            imageUrls = imageBlocks.map { it.url }.ifEmpty { document?.imageUrls.orEmpty() },
            initialIndex = idx,
            titles = imageBlocks.map { it.alt.ifBlank { null } },
            onDismiss = { lightboxIndex = null },
        )
    }

    // TOC Bottom Sheet
    if (showTocSheet && document != null) {
        IgngDetailSheet(
            onDismiss = { showTocSheet = false },
            title = "文章目录",
            scrollable = true,
        ) {
            document.toc.forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(IgngTheme.radii.sm)
                        .clickable {
                            showTocSheet = false
                            scope.launch { listState.animateScrollToItem(headerItemsCount + entry.blockIndex) }
                        }
                        .padding(start = ((entry.level - 1) * 14).dp, top = 10.dp, bottom = 10.dp, end = 8.dp),
                ) {
                    Text(entry.title, style = IgngTheme.type.bodyMedium, color = colors.textPrimary)
                }
            }
        }
    }

    // Typography Bottom Sheet
    if (showTypoSheet) {
        IgngReaderTypographySheet(
            prefs = prefs.reader,
            onUpdate = { transform -> scope.launch { container.settingsRepository.updateReaderPrefs(transform) } },
            onDismiss = { showTypoSheet = false },
        )
    }

    // Report Modal with 12-code taxonomy
    if (showReportDialog && reportTarget != null) {
        val reasons = bootstrap?.reportReasons.orEmpty()
        var selectedCode by remember { mutableStateOf(reasons.firstOrNull()?.code ?: "SPAM_AD") }
        var reasonText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showReportDialog = false },
            title = { Text("举报违规内容") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        reasons.forEach { r ->
                            IgngTagChip(
                                text = r.title,
                                selected = selectedCode == r.code,
                                onClick = { selectedCode = r.code },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = reasonText,
                        onValueChange = { reasonText = it },
                        label = { Text("补充说明（选填）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val (tType, tId) = reportTarget!!
                    showReportDialog = false
                    scope.launch {
                        when (
                            val r = container.postRepository.submitReport(
                                CreateReportRequest(
                                    targetType = tType,
                                    targetId = tId,
                                    reasonCode = selectedCode,
                                    reason = reasonText.trim().ifBlank { null },
                                ),
                            )
                        ) {
                            is ApiResult.Success -> {
                                val msg = "举报已受理，感谢你协助维护社区秩序。"
                                if (tType == "comment" && showCommentsSheet) {
                                    commentsExternalNotice = msg
                                } else {
                                    feedbackBanner = msg
                                }
                            }
                            is ApiResult.Failure -> {
                                if (tType == "comment" && showCommentsSheet) {
                                    commentsExternalNotice = r.error.message
                                } else {
                                    feedbackBanner = r.error.message
                                }
                            }
                        }
                    }
                }) { Text("提交举报") }
            },
            dismissButton = { TextButton(onClick = { showReportDialog = false }) { Text("取消") } },
        )
    }
}
