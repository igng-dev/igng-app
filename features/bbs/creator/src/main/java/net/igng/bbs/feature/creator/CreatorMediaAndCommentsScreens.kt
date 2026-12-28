package net.igng.bbs.feature.creator

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.ThumbUpOffAlt
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.data.BbsCacheKeys
import net.igng.bbs.core.data.BbsCachePolicies
import net.igng.bbs.core.data.BbsCacheTags
import net.igng.bbs.core.model.AppPreferences
import net.igng.bbs.core.model.BbsFormatters
import net.igng.bbs.core.model.CreatorCommentDto
import net.igng.bbs.core.model.CreatorMediaFileDto
import net.igng.bbs.core.model.CreatorMediaListDto
import net.igng.bbs.core.model.PaginatedResponseDto
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.rememberSwrResource
import net.igng.core.data.toKotlinResult
import net.igng.core.designsystem.IgngAvatar
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngConfirmDialog
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngGroupedSection
import net.igng.core.designsystem.IgngImageLightbox
import net.igng.core.designsystem.IgngInfoBanner
import net.igng.core.designsystem.IgngListRow
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngPrimaryButton
import net.igng.core.designsystem.IgngPullToRefreshBox
import net.igng.core.designsystem.IgngRadius
import net.igng.core.designsystem.IgngSecondaryButton
import net.igng.core.designsystem.IgngSegmentedTabs
import net.igng.core.designsystem.IgngStroke
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngThumbnailImage
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone
import net.igng.core.designsystem.IgngTopBar
import net.igng.core.designsystem.copyTextToClipboard
import net.igng.core.designsystem.rememberIgngPageContentPadding
import net.igng.core.network.ApiResult

private enum class MediaViewMode(val label: String) {
    GALLERY("图库"),
    LIST("列表"),
}

@Composable
fun CreatorCommentsScreen(
    container: BbsAppContainer,
    onBack: () -> Unit,
    onOpenPost: (String) -> Unit,
    onOpenComment: (postId: String, commentId: String) -> Unit = { postId, _ -> onOpenPost(postId) },
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()

    val (commentsState, commentsHandle) = rememberSwrResource<PaginatedResponseDto<CreatorCommentDto>>(
        cache = container.swrCache,
        cacheKey = BbsCacheKeys.CREATOR_COMMENTS,
        scope = IgngCacheScope.USER_ONLY,
        policy = BbsCachePolicies.Standard,
        tags = setOf(BbsCacheTags.CREATOR, BbsCacheTags.COMMENTS),
        slotKey = "bbs_creator_comments_slot",
    ) {
        container.creatorRepository.listComments(pageSize = 40).toKotlinResult()
    }

    var extraComments by remember { mutableStateOf<List<CreatorCommentDto>>(emptyList()) }
    var loadedPage by remember { mutableIntStateOf(1) }
    var loadingMore by remember { mutableStateOf(false) }

    val pageOne = commentsState.data?.data.orEmpty()
    val totalPages = commentsState.data?.pagination?.totalPages ?: 1
    val comments = remember(pageOne, extraComments) {
        if (extraComments.isEmpty()) {
            pageOne
        } else {
            val seen = pageOne.mapTo(HashSet()) { it.id }
            pageOne + extraComments.filter { seen.add(it.id) }
        }
    }

    var notice by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<CreatorCommentDto?>(null) }
    var deleting by remember { mutableStateOf(false) }

    fun reloadAll() {
        extraComments = emptyList()
        loadedPage = 1
        commentsHandle.silentRefresh()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding(),
    ) {
        IgngTopBar(
            title = "评论管理",
            subtitle = commentsState.data?.pagination?.total?.takeIf { it > 0 }?.let { "共 $it 条讨论" },
            onBack = onBack,
        )
        IgngPullToRefreshBox(
            isRefreshing = commentsState.isUserRefreshing,
            isRevalidating = commentsState.isRevalidating,
            onRefresh = {
                extraComments = emptyList()
                loadedPage = 1
                commentsHandle.refresh()
            },
            modifier = Modifier.weight(1f),
        ) {
            when {
                commentsState.isInitialLoading && comments.isEmpty() -> IgngLoadingCenter(loading = true)
                commentsState.error != null && comments.isEmpty() -> Box(Modifier.padding(16.dp)) {
                    IgngErrorTile(message = commentsState.error!!, onRetry = { commentsHandle.refresh() })
                }
                else -> LazyColumn(
                    contentPadding = rememberIgngPageContentPadding(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    notice?.let { msg ->
                        item(key = "comments_notice") {
                            IgngInfoBanner("提示", msg, IgngTone.ACCENT)
                        }
                    }
                    if (comments.isEmpty()) {
                        item(key = "comments_empty") {
                            IgngEmptyTile("暂无评论", "你的文章收到新评论后会集中展示在这里。")
                        }
                    } else {
                        items(comments, key = { it.id }) { c ->
                            IgngTile(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    c.postId?.let { pid -> onOpenComment(pid, c.id) }
                                },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    IgngAvatar(
                                        avatarUrl = c.author?.avatarUrl,
                                        displayName = c.author?.displayName ?: "用户",
                                        size = 32.dp,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = c.author?.displayName ?: "匿名用户",
                                            style = IgngTheme.type.bodyMedium,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = BbsFormatters.relativeTime(c.createdAt),
                                            style = IgngTheme.type.meta,
                                            color = colors.textMuted,
                                        )
                                    }
                                    when {
                                        c.status == 2 -> IgngBadge(text = "审核中", tone = IgngBadgeTone.Warning)
                                        c.status == 1 -> IgngBadge(text = "未通过", tone = IgngBadgeTone.Danger)
                                        c.folded -> IgngBadge(text = "已折叠", tone = IgngBadgeTone.Neutral)
                                    }
                                    IconButton(
                                        onClick = { deleteTarget = c },
                                        modifier = Modifier.size(38.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "删除评论",
                                            tint = colors.danger,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                }

                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = c.content,
                                    style = IgngTheme.type.body,
                                    color = colors.textPrimary,
                                )
                                Spacer(Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "《${c.postTitle}》",
                                        style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                                        color = colors.accent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ThumbUpOffAlt,
                                            contentDescription = null,
                                            tint = colors.textMuted,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = c.likeCount.toString(),
                                            style = IgngTheme.type.meta,
                                            color = colors.textMuted,
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text("查看位置", style = IgngTheme.type.meta, color = colors.accent)
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = null,
                                            tint = colors.accent,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }
                        }

                        if (loadedPage < totalPages) {
                            item(key = "comments_load_more") {
                                IgngSecondaryButton(
                                    text = if (loadingMore) "加载更多中…" else "加载更多评论",
                                    enabled = !loadingMore,
                                    loading = loadingMore,
                                    onClick = {
                                        if (loadingMore || loadedPage >= totalPages) return@IgngSecondaryButton
                                        loadingMore = true
                                        scope.launch {
                                            val nextPage = loadedPage + 1
                                            when (
                                                val res = container.creatorRepository.listComments(
                                                    page = nextPage,
                                                    pageSize = 40,
                                                )
                                            ) {
                                                is ApiResult.Success -> {
                                                    loadedPage = nextPage
                                                    val seen = comments.mapTo(HashSet()) { it.id }
                                                    extraComments = extraComments + res.data.data.filter { seen.add(it.id) }
                                                }
                                                is ApiResult.Failure -> notice = res.error.message
                                            }
                                            loadingMore = false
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

    deleteTarget?.let { target ->
        IgngConfirmDialog(
            title = "删除这条评论？",
            message = "删除后无法恢复，该评论下的相关回复也可能不再显示。",
            confirmLabel = "确认删除",
            danger = true,
            loading = deleting,
            extraContent = {
                IgngTile(soft = true, padding = PaddingValues(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "${target.author?.displayName ?: "匿名用户"} · 《${target.postTitle}》",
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
                if (deleting) return@IgngConfirmDialog
                deleting = true
                scope.launch {
                    when (val r = container.postRepository.deleteComment(target.id)) {
                        is ApiResult.Success -> {
                            deleteTarget = null
                            notice = "已删除该评论"
                            target.postId?.let { container.postRepository.adjustCachedCommentCount(it, -1) }
                            reloadAll()
                        }
                        is ApiResult.Failure -> {
                            deleteTarget = null
                            notice = r.error.message
                        }
                    }
                    deleting = false
                }
            },
            onDismiss = { if (!deleting) deleteTarget = null },
        )
    }
}

@Composable
fun CreatorMediaScreen(
    container: BbsAppContainer,
    onBack: () -> Unit,
) {
    val account by container.sessionStore.activeAccount.collectAsState()
    key(account?.userId) { MediaLibrary(container, onBack) }
}

private data class MediaChoice(val privateFile: Boolean = false, val authorLimited: Boolean = false)

@Composable
private fun MediaLibrary(container: BbsAppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val prefs by container.settingsRepository.preferences.collectAsState(initial = AppPreferences())
    val viewMode = if (prefs.creatorMediaGalleryView) MediaViewMode.GALLERY else MediaViewMode.LIST

    // Media warning challenges are short-lived capabilities. Never put them in SWR or saved state.
    var currentPage by remember { mutableStateOf<CreatorMediaListDto?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refresh) {
        loading = true
        error = null
        when (val result = container.creatorRepository.listMedia(pageSize = 40)) {
            is ApiResult.Success -> currentPage = result.data
            is ApiResult.Failure -> {
                currentPage = null
                error = result.error.message
            }
        }
        loading = false
    }

    var extraFiles by remember { mutableStateOf<List<CreatorMediaFileDto>>(emptyList()) }
    var loadedPage by remember { mutableIntStateOf(1) }
    var loadingMore by remember { mutableStateOf(false) }

    val mediaList = currentPage
    val pageOneFiles = mediaList?.data.orEmpty()
    val totalPages = mediaList?.pagination?.totalPages ?: 1
    val totalCount = (mediaList?.pagination?.total ?: pageOneFiles.size).coerceAtLeast(pageOneFiles.size)
    val allFiles = remember(pageOneFiles, extraFiles) {
        if (extraFiles.isEmpty()) {
            pageOneFiles
        } else {
            val seen = pageOneFiles.mapTo(HashSet()) { it.id }
            pageOneFiles + extraFiles.filter { seen.add(it.id) }
        }
    }

    var uploading by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var lightboxFileId by remember { mutableStateOf<String?>(null) }
    var pendingWarning by remember { mutableStateOf<CreatorMediaFileDto?>(null) }
    var accessEditor by remember { mutableStateOf<CreatorMediaFileDto?>(null) }
    var syncNotice by remember { mutableStateOf<String?>(null) }
    fun open(file: CreatorMediaFileDto) {
        if (file.needsWarning) pendingWarning = file else lightboxFileId = file.id
    }
    var actionMenuFile by remember { mutableStateOf<CreatorMediaFileDto?>(null) }
    var appealMediaId by remember { mutableStateOf<String?>(null) }
    var appealReason by remember { mutableStateOf("") }
    var appealError by remember { mutableStateOf<String?>(null) }
    var appealing by remember { mutableStateOf(false) }
    var copiedInLightbox by remember { mutableStateOf(false) }

    LaunchedEffect(copiedInLightbox) {
        if (copiedInLightbox) {
            delay(1800L)
            copiedInLightbox = false
        }
    }

    fun loadMoreMedia() {
        if (loadingMore || loadedPage >= totalPages) return
        loadingMore = true
        scope.launch {
            val nextPage = loadedPage + 1
            when (val r = container.creatorRepository.listMedia(page = nextPage, pageSize = 40)) {
                is ApiResult.Success -> {
                    loadedPage = nextPage
                    val seen = allFiles.mapTo(HashSet()) { it.id }
                    extraFiles = extraFiles + r.data.data.filter { seen.add(it.id) }
                }
                is ApiResult.Failure -> notice = r.error.message
            }
            loadingMore = false
        }
    }

    var selectedFiles by remember { mutableStateOf<List<Uri>>(emptyList()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        selectedFiles = uris
    }
    if (selectedFiles.isNotEmpty()) {
        var defaults by remember { mutableStateOf(MediaChoice()) }
        var overrides by remember { mutableStateOf<Map<Int, MediaChoice>>(emptyMap()) }
        IgngDetailSheet(
            title = "上传图片",
            subtitle = "默认设置适用于本次所有图片，可逐张调整",
            onDismiss = { selectedFiles = emptyList() },
            scrollable = true,
            footer = {
                IgngPrimaryButton(
                    text = "上传 ${selectedFiles.size} 张图片",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val files = selectedFiles.mapIndexed { index, uri -> uri to (overrides[index] ?: defaults) }
                        selectedFiles = emptyList()
                        scope.launch {
                            uploading = true
                            val results = mutableListOf<String>()
                            try {
                                files.forEachIndexed { index, (uri, choice) ->
                                    val file = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                                            val ext = mime.substringAfter('/').takeIf { it in setOf("png", "gif", "webp") } ?: "jpg"
                                            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                                ?: return@runCatching null
                                            Triple(bytes, mime, "upload_${System.currentTimeMillis()}.$ext")
                                        }.getOrNull()
                                    }
                                    val result = if (file == null) "无法读取" else when (
                                        val res = container.creatorRepository.uploadMedia(
                                            file.third, file.second, file.first, choice.privateFile, choice.authorLimited,
                                        )
                                    ) {
                                        is ApiResult.Success -> res.data.accessLabel
                                        is ApiResult.Failure -> res.error.message
                                    }
                                    results += "第 ${index + 1} 张 · $result"
                                }
                                notice = results.joinToString("\n")
                                extraFiles = emptyList()
                                loadedPage = 1
                                refresh++
                            } finally {
                                uploading = false
                            }
                        }
                    },
                )
            },
        ) {
            MediaAccessSwitches(
                defaults.privateFile, { defaults = defaults.copy(privateFile = it) },
                defaults.authorLimited, { defaults = defaults.copy(authorLimited = it) },
            )
            if (selectedFiles.size > 1) selectedFiles.indices.forEach { index ->
                val choice = overrides[index] ?: defaults
                IgngSecondaryButton(
                    text = "第 ${index + 1} 张 · " + if (index in overrides) "恢复默认" else "单独设置",
                    onClick = { overrides = if (index in overrides) overrides - index else overrides + (index to defaults) },
                )
                if (index in overrides) MediaAccessSwitches(
                    choice.privateFile, { overrides = overrides + (index to choice.copy(privateFile = it)) },
                    choice.authorLimited, { overrides = overrides + (index to choice.copy(authorLimited = it)) },
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding(),
    ) {
        IgngTopBar(
            title = "媒体资产",
            onBack = onBack,
            actions = {
                IgngButton(
                    text = if (uploading) "上传中…" else "上传图片",
                    icon = Icons.Rounded.Upload,
                    style = IgngButtonStyle.Primary,
                    compact = true,
                    enabled = !uploading,
                    loading = uploading,
                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                )
            },
        )
        syncNotice?.let { message ->
            IgngInfoBanner(
                "图片设置已保存", message, IgngTone.WARNING,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                actionLabel = "知道了", onAction = { syncNotice = null },
            )
        }
        IgngPullToRefreshBox(
            isRefreshing = loading && currentPage != null,
            isRevalidating = false,
            onRefresh = {
                extraFiles = emptyList()
                loadedPage = 1
                refresh++
            },
            modifier = Modifier.weight(1f),
        ) {
            when {
                loading && mediaList == null -> IgngLoadingCenter(loading = true)
                error != null && mediaList == null -> Box(Modifier.padding(16.dp)) {
                    IgngErrorTile(message = error!!, onRetry = { refresh++ })
                }
                mediaList != null -> {
                    val quota = mediaList.quota
                    val ratio = if (quota.limitBytes > 0L) (quota.usedBytes.toFloat() / quota.limitBytes.toFloat()).coerceIn(0f, 1f) else 0f

                    val headerSection: @Composable () -> Unit = {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            notice?.let { msg ->
                                IgngInfoBanner("提示", msg, IgngTone.ACCENT)
                            }
                            IgngTile(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("媒体空间配额", style = IgngTheme.type.bodyMedium, color = colors.textPrimary)
                                    Text(
                                        text = "${BbsFormatters.formatBytes(quota.usedBytes)} / ${BbsFormatters.formatBytes(quota.limitBytes)}",
                                        style = IgngTheme.type.meta,
                                        color = colors.textSecondary,
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { ratio },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(IgngRadius.pill)),
                                    color = colors.accent,
                                    trackColor = colors.line,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (allFiles.isEmpty()) "媒体资产" else "共 $totalCount 张图片",
                                    style = IgngTheme.type.sectionLabel,
                                    color = colors.textSecondary,
                                )
                                Box(modifier = Modifier.size(width = 124.dp, height = 38.dp)) {
                                    IgngSegmentedTabs(
                                        items = MediaViewMode.entries,
                                        selected = viewMode,
                                        labelOf = { it.label },
                                        onSelect = { next ->
                                            scope.launch {
                                                container.settingsRepository.setCreatorMediaGalleryView(next == MediaViewMode.GALLERY)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (allFiles.isEmpty()) {
                        LazyColumn(
                            contentPadding = rememberIgngPageContentPadding(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            item(key = "media_header") { headerSection() }
                            item(key = "media_empty") {
                                IgngEmptyTile(
                                    title = "还没有上传图片",
                                    subtitle = "点击右上角上传图片，即可一键复制 Markdown 引用链接。",
                                    actionLabel = "上传图片",
                                    onAction = {
                                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                                )
                            }
                        }
                    } else {
                        AnimatedContent(
                            targetState = viewMode,
                            label = "creatorMediaViewMode",
                            modifier = Modifier.fillMaxSize(),
                        ) { mode ->
                            when (mode) {
                                MediaViewMode.GALLERY -> {
                                    LazyVerticalGrid(
                                        columns = GridCells.Adaptive(minSize = 112.dp),
                                        contentPadding = rememberIgngPageContentPadding(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        item(span = { GridItemSpan(maxLineSpan) }, key = "gallery_header") {
                                            headerSection()
                                        }
                                        itemsIndexed(allFiles, key = { _, file -> file.id }) { _, file ->
                                            val resolvedUrl = if (file.needsWarning) null else container.endpoints.resolveMediaUrl(file.url)
                                            val shape = RoundedCornerShape(IgngRadius.control)
                                            val flagged = file.auditStatus == "rejected" || file.auditStatus == "flagged"
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(1f)
                                                    .clip(shape)
                                                    .border(IgngStroke.hairline, colors.line, shape)
                                                    .combinedClickable(
                                                        onClick = { open(file) },
                                                        onLongClick = { actionMenuFile = file },
                                                    ),
                                            ) {
                                                IgngThumbnailImage(
                                                    model = resolvedUrl,
                                                    contentDescription = file.originalName ?: "媒体图片",
                                                    modifier = Modifier.fillMaxSize(),
                                                    shape = shape,
                                                    decodeWidthPx = 360,
                                                )
                                                if (file.needsWarning || file.isPrivate) {
                                                    IgngBadge(text = file.accessLabel, tone = IgngBadgeTone.Warning)
                                                } else if (flagged) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .padding(5.dp),
                                                    ) {
                                                        IgngBadge(
                                                            text = if (file.auditStatus == "rejected") "未通过" else "异常",
                                                            tone = if (file.auditStatus == "rejected") IgngBadgeTone.Danger else IgngBadgeTone.Warning,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (loadedPage < totalPages) {
                                            item(span = { GridItemSpan(maxLineSpan) }, key = "gallery_load_more") {
                                                Spacer(Modifier.height(4.dp))
                                                IgngSecondaryButton(
                                                    text = if (loadingMore) "加载更多中…" else "加载更多图片",
                                                    enabled = !loadingMore,
                                                    loading = loadingMore,
                                                    onClick = ::loadMoreMedia,
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                        }
                                    }
                                }

                                MediaViewMode.LIST -> {
                                    LazyColumn(
                                        contentPadding = rememberIgngPageContentPadding(),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        item(key = "list_header") { headerSection() }
                                        itemsIndexed(allFiles, key = { _, file -> file.id }) { _, file ->
                                            val resolvedUrl = if (file.needsWarning) null else container.endpoints.resolveMediaUrl(file.url)
                                            val flagged = file.auditStatus == "rejected" || file.auditStatus == "flagged"
                                            IgngTile(
                                                modifier = Modifier.fillMaxWidth(),
                                                padding = PaddingValues(12.dp),
                                                onClick = { open(file) },
                                            ) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    IgngThumbnailImage(
                                                        model = resolvedUrl,
                                                        contentDescription = file.originalName,
                                                        modifier = Modifier.size(76.dp),
                                                        shape = RoundedCornerShape(IgngRadius.control),
                                                        decodeWidthPx = 280,
                                                    )
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        ) {
                                                            Text(
                                                                text = file.originalName ?: file.id,
                                                                style = IgngTheme.type.bodyMedium,
                                                                color = colors.textPrimary,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f),
                                                            )
                                                            if (flagged) {
                                                                IgngBadge(
                                                                    text = if (file.auditStatus == "rejected") "未通过" else "待复核",
                                                                    tone = if (file.auditStatus == "rejected") IgngBadgeTone.Danger else IgngBadgeTone.Warning,
                                                                )
                                                            }
                                                        }
                                                        Spacer(Modifier.height(2.dp))
                                                        Text(
                                                            text = buildString {
                                                                append(BbsFormatters.formatBytes(file.sizeBytes))
                                                                if (file.width > 0 && file.height > 0) append(" · ${file.width}×${file.height}")
                                                                file.createdAt?.let { append(" · ${BbsFormatters.relativeTime(it)}") }
                                                            },
                                                            style = IgngTheme.type.meta,
                                                            color = colors.textMuted,
                                                        )
                                                        IgngSecondaryButton(
                                                            text = file.accessLabel + " · 设置",
                                                            onClick = { actionMenuFile = file },
                                                        )
                                                        file.auditReason?.takeIf { it.isNotBlank() && flagged }?.let { reason ->
                                                            Spacer(Modifier.height(2.dp))
                                                            Text(
                                                                text = "原因：$reason",
                                                                style = IgngTheme.type.caption,
                                                                color = colors.danger,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                        }
                                                        Spacer(Modifier.height(8.dp))
                                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            IgngButton(
                                                                text = "复制 Markdown",
                                                                icon = Icons.Rounded.ContentCopy,
                                                                style = IgngButtonStyle.Secondary,
                                                                compact = true,
                                                                onClick = {
                                                                    copyTextToClipboard(context, "md", "![](${file.markdownUrl})")
                                                                    notice = "已复制图片 Markdown 引用"
                                                                },
                                                            )
                                                            if (flagged) {
                                                                IgngButton(
                                                                    text = "申诉图片",
                                                                    icon = Icons.Rounded.Gavel,
                                                                    style = IgngButtonStyle.Danger,
                                                                    compact = true,
                                                                    onClick = {
                                                                        appealError = null
                                                                        appealMediaId = file.id
                                                                    },
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (loadedPage < totalPages) {
                                            item(key = "list_load_more") {
                                                IgngSecondaryButton(
                                                    text = if (loadingMore) "加载更多中…" else "加载更多图片",
                                                    enabled = !loadingMore,
                                                    loading = loadingMore,
                                                    onClick = ::loadMoreMedia,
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
    }

    pendingWarning?.let { file ->
        IgngConfirmDialog(
            title = "图片限制查看",
            message = file.warningMessage ?: "这张图片可能包含敏感内容，继续后可查看原图。",
            confirmLabel = if (file.warningChallenge.isNullOrBlank()) "刷新权限" else "继续查看",
            onDismiss = { pendingWarning = null },
            onConfirm = {
                val url = container.endpoints.resolveMediaUrl(file.url)
                pendingWarning = null
                if (url != null && container.httpClient.reviewSession.confirm(url, file.warningChallenge)) {
                    lightboxFileId = file.id
                } else {
                    refresh++
                }
            },
        )
    }
    accessEditor?.let { file ->
        val generation = file.accessGeneration ?: return@let
        var privateFile by remember { mutableStateOf(file.isPrivate) }
        var limited by remember { mutableStateOf(file.authorLimited) }
        var saving by remember { mutableStateOf(false) }
        IgngConfirmDialog(
            title = "图片可见范围与提醒",
            message = "修改会影响引用这张图片的所有内容。已下载的副本无法收回。",
            confirmLabel = "保存设置",
            loading = saving,
            onDismiss = { accessEditor = null },
            extraContent = { MediaAccessSwitches(privateFile, { privateFile = it }, limited, { limited = it }) },
            onConfirm = {
                saving = true
                scope.launch {
                    val result = container.creatorRepository.changeMediaAccess(file.id, generation, privateFile, limited)
                    notice = when (result) {
                        is ApiResult.Success -> {
                            syncNotice = result.data.accessSyncNotice
                            if (syncNotice == null) "已保存 · " + result.data.accessLabel else null
                        }
                        is ApiResult.Failure -> result.error.message
                    }
                    accessEditor = null
                    extraFiles = emptyList()
                    loadedPage = 1
                    refresh++
                }
            },
        )
    }
    // Full-screen zoomable lightbox with bottom metadata & quick actions
    lightboxFileId?.let { id ->
        // Never page into or preload a different image that still needs its own warning.
        val gallery = allFiles.filter { it.id == id || !it.needsWarning }
        val initialIdx = gallery.indexOfFirst { it.id == id }
        if (initialIdx < 0) return@let
        val urls = remember(gallery) { gallery.map { container.endpoints.resolveMediaUrl(it.url) ?: it.url } }
        val titles = remember(gallery) { gallery.map { it.originalName?.takeIf { n -> n.isNotBlank() } ?: it.id } }
        IgngImageLightbox(
            imageUrls = urls,
            initialIndex = initialIdx,
            titles = titles,
            bottomOverlay = { pageIdx ->
                val currentFile = gallery.getOrNull(pageIdx) ?: return@IgngImageLightbox
                val flagged = currentFile.auditStatus == "rejected" || currentFile.auditStatus == "flagged"
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .clip(IgngTheme.radii.lg)
                        .background(Color.Black.copy(alpha = 0.72f))
                        .border(IgngStroke.hairline, Color.White.copy(alpha = 0.16f), IgngTheme.radii.lg)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentFile.originalName?.takeIf { it.isNotBlank() } ?: currentFile.id,
                                style = IgngTheme.type.bodyMedium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildString {
                                    if (currentFile.width > 0 && currentFile.height > 0) append("${currentFile.width}×${currentFile.height} · ")
                                    append(BbsFormatters.formatBytes(currentFile.sizeBytes))
                                    currentFile.createdAt?.let { append(" · ${BbsFormatters.relativeTime(it)}") }
                                },
                                style = IgngTheme.type.meta,
                                color = Color.White.copy(alpha = 0.72f),
                            )
                        }
                        if (flagged) {
                            IgngBadge(
                                text = if (currentFile.auditStatus == "rejected") "未通过" else "待复核",
                                tone = if (currentFile.auditStatus == "rejected") IgngBadgeTone.Danger else IgngBadgeTone.Warning,
                            )
                        }
                    }

                    currentFile.auditReason?.takeIf { it.isNotBlank() && flagged }?.let { reason ->
                        Text(
                            text = "审核说明：$reason",
                            style = IgngTheme.type.caption,
                            color = Color(0xFFFFB4AB),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        IgngPrimaryButton(
                            text = if (copiedInLightbox) "已复制 Markdown" else "复制 Markdown",
                            icon = if (copiedInLightbox) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            onClick = {
                                copyTextToClipboard(context, "md", "![](${currentFile.markdownUrl})")
                                copiedInLightbox = true
                                notice = "已复制图片 Markdown 引用"
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (flagged) {
                            IgngButton(
                                text = "提交图片申诉",
                                icon = Icons.Rounded.Gavel,
                                style = IgngButtonStyle.Danger,
                                onClick = {
                                    lightboxFileId = null
                                    appealError = null
                                    appealMediaId = currentFile.id
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            },
            onDismiss = { lightboxFileId = null },
        )
    }

    // Long-press quick actions sheet in gallery view
    actionMenuFile?.let { file ->
        val flagged = file.auditStatus == "rejected" || file.auditStatus == "flagged"
        IgngDetailSheet(
            onDismiss = { actionMenuFile = null },
            title = file.originalName?.takeIf { it.isNotBlank() } ?: file.id,
            subtitle = buildString {
                if (file.width > 0 && file.height > 0) append("${file.width}×${file.height} · ")
                append(BbsFormatters.formatBytes(file.sizeBytes))
            },
            scrollable = false,
            footer = {
                IgngSecondaryButton(
                    text = "关闭",
                    onClick = { actionMenuFile = null },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            if (file.accessGeneration != null) {
                IgngSecondaryButton(
                    text = file.accessLabel + " · 修改设置",
                    onClick = { actionMenuFile = null; accessEditor = file },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            IgngGroupedSection {
                IgngListRow(
                    title = "放大查看原图",
                    icon = Icons.Outlined.ZoomIn,
                    showDivider = true,
                    onClick = {
                        val idx = allFiles.indexOfFirst { it.id == file.id }
                        actionMenuFile = null
                        if (idx >= 0) open(file)
                    },
                )
                IgngListRow(
                    title = "复制 Markdown 引用",
                    icon = Icons.Outlined.ContentCopy,
                    showDivider = true,
                    onClick = {
                        copyTextToClipboard(context, "md", "![](${file.markdownUrl})")
                        actionMenuFile = null
                        notice = "已复制图片 Markdown 引用"
                    },
                )
                IgngListRow(
                    title = "复制图片链接",
                    icon = Icons.Outlined.Link,
                    showDivider = flagged,
                    onClick = {
                        val url = container.endpoints.resolveMediaUrl(file.url) ?: file.url
                        copyTextToClipboard(context, "url", url)
                        actionMenuFile = null
                        notice = "已复制图片链接"
                    },
                )
                if (flagged) {
                    IgngListRow(
                        title = "提交图片审核申诉",
                        icon = Icons.Outlined.Gavel,
                        iconTint = colors.danger,
                        showDivider = false,
                        onClick = {
                            actionMenuFile = null
                            appealError = null
                            appealMediaId = file.id
                        },
                    )
                }
            }
        }
    }

    // Appeal sheet (L1 equal-width big buttons)
    appealMediaId?.let { mid ->
        IgngDetailSheet(
            onDismiss = { if (!appealing) appealMediaId = null },
            title = "提交图片审核申诉",
            subtitle = "请说明图片实际内容与上下文，以便管理员复核",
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
                        onClick = { appealMediaId = null },
                        modifier = Modifier.weight(1f),
                    )
                    IgngPrimaryButton(
                        text = if (appealing) "提交中…" else "提交申诉",
                        enabled = appealReason.trim().isNotEmpty() && !appealing,
                        loading = appealing,
                        onClick = {
                            if (appealReason.isBlank() || appealing) return@IgngPrimaryButton
                            appealing = true
                            appealError = null
                            scope.launch {
                                when (val r = container.creatorRepository.appealMedia(mid, appealReason.trim())) {
                                    is ApiResult.Success -> {
                                        appealMediaId = null
                                        appealReason = ""
                                        notice = "图片申诉已提交"
                                        refresh++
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
            CreatorFormGroupCard(title = "申诉说明") {
                OutlinedTextField(
                    value = appealReason,
                    onValueChange = { appealReason = it },
                    placeholder = { Text("请具体说明图片用途、来源及无违规之处…", style = IgngTheme.type.body) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
