package net.igng.ink.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Reply
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.igng.core.data.IgngCacheScope
import net.igng.core.data.toKotlinResult
import net.igng.core.designsystem.IgngAvatar
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngLoadingBlock
import net.igng.core.designsystem.IgngTextField
import net.igng.core.designsystem.IgngTheme
import net.igng.core.network.ApiResult
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkCachePolicies
import net.igng.ink.core.data.InkCacheTags
import net.igng.ink.core.model.InkCommentItemDto
import net.igng.ink.core.model.InkCommentsResponseDto
import net.igng.ink.core.model.InkCreateCommentRequest
import net.igng.ink.core.model.InkCreateReportRequest
import net.igng.ink.core.model.InkFormatters
import net.igng.ink.core.model.InkOwnRatingDto
import net.igng.ink.core.model.InkReadingQualificationDto
import net.igng.ink.core.model.InkSubmitRatingRequest

/**
 * Reusable Ink Discussion & Rating panel used across:
 * - Work reviews (WORK)
 * - Volume discussions (VOLUME)
 * - Chapter / Episode discussions (CHAPTER)
 * - Paragraph comments / 段落想法 (BLOCK)
 * - Comic image comments (IMAGE)
 * - Character discussions (CHARACTER)
 */
@Composable
fun InkDiscussionSheet(
    container: InkAppContainer,
    workId: Int,
    editionVersion: Int,
    targetType: String,
    title: String,
    subtitle: String? = null,
    quoteExcerpt: String? = null,
    nodeId: String? = null,
    blockId: String? = null,
    characterId: String? = null,
    isWorkOwner: Boolean = false,
    readingQualification: InkReadingQualificationDto? = null,
    onRequireLogin: () -> Unit,
    onDismiss: () -> Unit,
    onCommentPosted: () -> Unit = {},
) {
    IgngDetailSheet(
        onDismiss = onDismiss,
        title = title,
        subtitle = subtitle,
    ) {
        InkDiscussionContent(
            container = container,
            workId = workId,
            editionVersion = editionVersion,
            targetType = targetType,
            quoteExcerpt = quoteExcerpt,
            nodeId = nodeId,
            blockId = blockId,
            characterId = characterId,
            isWorkOwner = isWorkOwner,
            readingQualification = readingQualification,
            onRequireLogin = onRequireLogin,
            onCommentPosted = onCommentPosted,
            modifier = Modifier.heightIn(min = 280.dp, max = 560.dp),
        )
    }
}

@Composable
fun InkDiscussionContent(
    container: InkAppContainer,
    workId: Int,
    editionVersion: Int,
    targetType: String,
    quoteExcerpt: String? = null,
    nodeId: String? = null,
    blockId: String? = null,
    characterId: String? = null,
    isWorkOwner: Boolean = false,
    readingQualification: InkReadingQualificationDto? = null,
    onRequireLogin: () -> Unit,
    onCommentPosted: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val activeAccount by container.activeAccount.collectAsState()
    val bootstrap by container.bootstrap.collectAsState()
    val showSpoilers by container.settingsRepository.showSpoilersFlow(workId).collectAsState(initial = false)

    val commentsCacheKey = remember(workId, targetType, nodeId, blockId, characterId, showSpoilers) {
        InkCacheKeys.comments(
            workId = workId,
            targetType = targetType,
            nodeId = nodeId,
            blockId = blockId,
            characterId = characterId,
            includeSpoilers = showSpoilers,
        )
    }
    val initialCached = remember(commentsCacheKey) {
        container.swrCache.peek<InkCommentsResponseDto>(commentsCacheKey)?.data
    }

    var comments by remember(commentsCacheKey) { mutableStateOf(initialCached?.comments.orEmpty()) }
    var hiddenSpoilerCount by remember(commentsCacheKey) { mutableIntStateOf(initialCached?.hiddenSpoilerCount ?: 0) }
    var nextCursor by remember(commentsCacheKey) { mutableStateOf(initialCached?.nextCursor) }
    var serverIsOwner by remember(commentsCacheKey) { mutableStateOf((initialCached?.isWorkOwner == true) || isWorkOwner) }
    var ownRating by remember(commentsCacheKey) { mutableStateOf(initialCached?.mine) }
    var loading by remember(commentsCacheKey) { mutableStateOf(initialCached == null) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember(commentsCacheKey) { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    // Composer state
    var replyTarget by remember { mutableStateOf<InkCommentItemDto?>(null) }
    var inputText by remember { mutableStateOf("") }
    var inputSpoiler by remember { mutableStateOf(false) }
    var ratingScore by remember { mutableIntStateOf(initialCached?.mine?.score?.coerceIn(1, 5) ?: 5) }
    var posting by remember { mutableStateOf(false) }

    // Report dialog state
    var reportingComment by remember { mutableStateOf<InkCommentItemDto?>(null) }
    var reportSubmitting by remember { mutableStateOf(false) }
    var reportError by remember { mutableStateOf<String?>(null) }

    val effectiveOwner = isWorkOwner || serverIsOwner
    val isReaderWorkReview = targetType == "WORK" && !effectiveOwner && replyTarget == null

    fun applyResponse(data: InkCommentsResponseDto, append: Boolean) {
        comments = if (append) comments + data.comments else data.comments
        hiddenSpoilerCount = data.hiddenSpoilerCount
        nextCursor = data.nextCursor
        if (targetType == "WORK") {
            serverIsOwner = data.isWorkOwner || isWorkOwner
            val mineRating = data.mine
            ownRating = mineRating
            if (!append && inputText.isEmpty() && mineRating != null) {
                mineRating.score?.let { ratingScore = it.coerceIn(1, 5) }
            }
        }
        error = null
    }

    fun loadComments(cursor: String? = null, spoilerFlag: Boolean = showSpoilers, forceRefresh: Boolean = false) {
        val key = InkCacheKeys.comments(
            workId = workId,
            targetType = targetType,
            nodeId = nodeId,
            blockId = blockId,
            characterId = characterId,
            includeSpoilers = spoilerFlag,
        )
        scope.launch {
            if (cursor == null) {
                val peeked = if (!forceRefresh) container.swrCache.peek<InkCommentsResponseDto>(key)?.data else null
                if (peeked != null) {
                    applyResponse(peeked, append = false)
                    loading = false
                } else if (comments.isEmpty()) {
                    loading = true
                    error = null
                }
                val fetched = container.swrCache.fetch(
                    key = key,
                    scope = IgngCacheScope.SESSION_AWARE,
                    policy = InkCachePolicies.Comments,
                    tags = setOf(InkCacheTags.COMMENTS, InkCacheTags.work(workId)),
                    force = forceRefresh,
                ) {
                    container.workRepository.listComments(
                        workId = workId,
                        targetType = targetType,
                        nodeId = nodeId,
                        blockId = blockId,
                        characterId = characterId,
                        includeSpoilers = spoilerFlag,
                        cursor = null,
                    ).toKotlinResult()
                }
                fetched.onSuccess { data ->
                    applyResponse(data, append = false)
                }.onFailure { err ->
                    if (comments.isEmpty()) error = err.message ?: "加载讨论失败"
                }
            } else {
                loadingMore = true
                when (
                    val res = container.workRepository.listComments(
                        workId = workId,
                        targetType = targetType,
                        nodeId = nodeId,
                        blockId = blockId,
                        characterId = characterId,
                        includeSpoilers = spoilerFlag,
                        cursor = cursor,
                    )
                ) {
                    is ApiResult.Success -> applyResponse(res.data, append = true)
                    is ApiResult.Failure -> error = res.error.message
                }
            }
            loading = false
            loadingMore = false
        }
    }

    LaunchedEffect(workId, targetType, nodeId, blockId, characterId, showSpoilers) {
        loadComments(cursor = null, spoilerFlag = showSpoilers, forceRefresh = false)
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!quoteExcerpt.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.tileSoft)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(34.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.accent),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(max = 180.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = quoteExcerpt.trim(),
                        style = IgngTheme.type.caption,
                        color = colors.textSecondary,
                    )
                }
            }
        }

        // Per-work spoiler toggle bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (hiddenSpoilerCount > 0 && !showSpoilers) {
                    "已默认隐藏 $hiddenSpoilerCount 条含剧透内容"
                } else {
                    "按作品同步剧透偏好"
                },
                style = IgngTheme.type.caption,
                color = colors.textSecondary,
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (showSpoilers) colors.warningBg else colors.tileSoft)
                    .clickable {
                        scope.launch { container.settingsRepository.setShowSpoilers(workId, !showSpoilers) }
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (showSpoilers) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                    contentDescription = null,
                    tint = if (showSpoilers) colors.warning else colors.textSecondary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = if (showSpoilers) "隐藏剧透" else "显示剧透",
                    style = IgngTheme.type.caption,
                    color = if (showSpoilers) colors.warning else colors.textSecondary,
                )
            }
        }

        if (!notice.isNullOrBlank()) {
            IgngBadge(notice!!, tone = IgngBadgeTone.Success)
        }

        // Composer area
        if (activeAccount == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.tileSoft)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (isReaderWorkReview) "登录后即可为作品评分与写书评" else "登录后参与讨论与互动",
                    style = IgngTheme.type.caption,
                    color = colors.textSecondary,
                )
                IgngButton(text = "登录", style = IgngButtonStyle.Secondary, onClick = onRequireLogin)
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.tileSoft)
                    .border(0.75.dp, colors.line, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (replyTarget != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "回复 @${replyTarget?.user?.displayName ?: "读者"}",
                            style = IgngTheme.type.caption,
                            color = colors.accent,
                        )
                        Text(
                            text = "取消回复",
                            style = IgngTheme.type.caption,
                            color = colors.textMuted,
                            modifier = Modifier.clickable { replyTarget = null },
                        )
                    }
                } else if (isReaderWorkReview) {
                    val qual = readingQualification
                    if (qual != null && !qual.qualified) {
                        val covRatio = if (qual.requiredCoverage > 0) (qual.read / qual.requiredCoverage).toFloat().coerceIn(0f, 1f) else 1f
                        val secRatio = if (qual.requiredSeconds > 0) (qual.seconds.toFloat() / qual.requiredSeconds.toFloat()).coerceIn(0f, 1f) else 1f
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "发表整书书评需先读满进度与时长（已读 ${InkFormatters.formatDuration(qual.seconds)} / 需 ${InkFormatters.formatDuration(qual.requiredSeconds)}）",
                                style = IgngTheme.type.caption,
                                color = colors.warning,
                            )
                            LinearProgressIndicator(
                                progress = { minOf(covRatio, secRatio) },
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                                color = colors.warning,
                                trackColor = colors.line,
                            )
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("评分：", style = IgngTheme.type.caption, color = colors.textSecondary)
                            (1..5).forEach { star ->
                                IconButton(
                                    onClick = { ratingScore = star },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = if (star <= ratingScore) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                        contentDescription = "${star}星",
                                        tint = if (star <= ratingScore) colors.warning else colors.textMuted,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            if (ownRating?.status == "PENDING") {
                                IgngBadge("已有待审评分", tone = IgngBadgeTone.Warning)
                            }
                        }
                    }
                }

                val canCompose = !isReaderWorkReview || readingQualification == null || readingQualification.qualified
                if (canCompose) {
                    IgngTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        label = when {
                            replyTarget != null -> "写下你的回复…"
                            isReaderWorkReview -> "写下你的书评（至少 20 字）…"
                            effectiveOwner && targetType == "WORK" -> "以作者身份发表置顶评论…"
                            else -> "写下你的想法…"
                        },
                        singleLine = false,
                        minLines = 2,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { inputSpoiler = !inputSpoiler },
                        ) {
                            Checkbox(
                                checked = inputSpoiler,
                                onCheckedChange = { inputSpoiler = it },
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("含剧透", style = IgngTheme.type.caption, color = colors.textSecondary)
                        }
                        val minLen = if (isReaderWorkReview) 20 else 1
                        IgngButton(
                            text = if (posting) "发布中…" else if (isReaderWorkReview) "提交书评" else "发布",
                            enabled = !posting && inputText.trim().length >= minLen,
                            onClick = {
                                scope.launch {
                                    posting = true
                                    notice = null
                                    error = null
                                    if (isReaderWorkReview) {
                                        when (
                                            val res = container.workRepository.submitRating(
                                                workId = workId,
                                                request = InkSubmitRatingRequest(
                                                    score = ratingScore,
                                                    text = inputText.trim(),
                                                    spoiler = inputSpoiler,
                                                ),
                                            )
                                        ) {
                                            is ApiResult.Success -> {
                                                inputText = ""
                                                inputSpoiler = false
                                                notice = "评分书评已提交，审核通过后公开显示"
                                                onCommentPosted()
                                                loadComments(null, showSpoilers, forceRefresh = true)
                                            }
                                            is ApiResult.Failure -> error = res.error.message
                                        }
                                    } else {
                                        when (
                                            val res = container.workRepository.createComment(
                                                workId = workId,
                                                request = InkCreateCommentRequest(
                                                    targetType = targetType,
                                                    nodeId = nodeId,
                                                    blockId = blockId,
                                                    characterId = characterId,
                                                    parentId = replyTarget?.id,
                                                    editionVersion = editionVersion,
                                                    text = inputText.trim(),
                                                    spoiler = inputSpoiler,
                                                ),
                                            )
                                        ) {
                                            is ApiResult.Success -> {
                                                inputText = ""
                                                inputSpoiler = false
                                                replyTarget = null
                                                notice = "评论已发布"
                                                onCommentPosted()
                                                loadComments(null, showSpoilers, forceRefresh = true)
                                            }
                                            is ApiResult.Failure -> error = res.error.message
                                        }
                                    }
                                    posting = false
                                }
                            },
                        )
                    }
                }
            }
        }

        // Comment list
        when {
            loading -> IgngLoadingBlock(compact = true)
            !error.isNullOrBlank() && comments.isEmpty() -> IgngErrorTile(
                title = "加载讨论失败",
                message = error!!,
                onRetry = { loadComments(null, showSpoilers, forceRefresh = true) },
            )
            comments.isEmpty() -> IgngEmptyTile(
                title = "暂无公开讨论",
                subtitle = if (hiddenSpoilerCount > 0 && !showSpoilers) {
                    "当前有 $hiddenSpoilerCount 条含剧透讨论已折叠，点击上方「显示剧透」可查看。"
                } else {
                    "读完留下你的第一条想法吧。"
                },
            )
            else -> {
                if (!error.isNullOrBlank()) {
                    IgngBadge(error!!, tone = IgngBadgeTone.Danger)
                }
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(comments, key = { it.id }) { comment ->
                        InkCommentCard(
                            comment = comment,
                            canMarkSpoiler = effectiveOwner && !comment.spoiler && !comment.redacted,
                            onLike = { target ->
                                if (activeAccount == null) {
                                    onRequireLogin()
                                } else {
                                    scope.launch {
                                        val nextLiked = !target.liked
                                        if (container.workRepository.toggleCommentLike(workId, target.id, nextLiked) is ApiResult.Success) {
                                            loadComments(null, showSpoilers, forceRefresh = true)
                                        }
                                    }
                                }
                            },
                            onReply = { target ->
                                if (activeAccount == null) onRequireLogin() else replyTarget = target
                            },
                            onMarkSpoiler = { target ->
                                scope.launch {
                                    if (container.workRepository.markCommentSpoiler(workId, target.id) is ApiResult.Success) {
                                        notice = "已标记为剧透评论"
                                        loadComments(null, showSpoilers, forceRefresh = true)
                                    }
                                }
                            },
                            onReport = { target ->
                                if (activeAccount == null) onRequireLogin() else reportingComment = target
                            },
                        )
                    }
                    if (!nextCursor.isNullOrBlank()) {
                        item(key = "load_more") {
                            IgngButton(
                                text = if (loadingMore) "加载更多中…" else "加载更多",
                                style = IgngButtonStyle.Secondary,
                                enabled = !loadingMore,
                                onClick = { loadComments(nextCursor, showSpoilers) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }

    reportingComment?.let { target ->
        InkReportSheet(
            title = "举报评论",
            reasons = bootstrap?.reportReasons.orEmpty(),
            submitting = reportSubmitting,
            errorMessage = reportError,
            onDismiss = {
                reportingComment = null
                reportError = null
            },
            onSubmit = { reasonCode, detail ->
                scope.launch {
                    reportSubmitting = true
                    reportError = null
                    when (
                        val res = container.workRepository.submitReport(
                            workId = workId,
                            request = InkCreateReportRequest(
                                targetType = "COMMENT",
                                targetId = target.id.toString(),
                                reason = detail,
                                reasonCode = reasonCode,
                            ),
                        )
                    ) {
                        is ApiResult.Success -> {
                            reportingComment = null
                            notice = "举报已提交管理员处理"
                        }
                        is ApiResult.Failure -> reportError = res.error.message
                    }
                    reportSubmitting = false
                }
            },
        )
    }
}

@Composable
private fun InkCommentCard(
    comment: InkCommentItemDto,
    canMarkSpoiler: Boolean,
    onLike: (InkCommentItemDto) -> Unit,
    onReply: (InkCommentItemDto) -> Unit,
    onMarkSpoiler: (InkCommentItemDto) -> Unit,
    onReport: (InkCommentItemDto) -> Unit,
) {
    val colors = IgngTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (comment.isAuthor) colors.accentSoft.copy(alpha = 0.45f) else colors.tile)
            .border(0.75.dp, if (comment.isAuthor) colors.accent.copy(alpha = 0.28f) else colors.line, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (comment.redacted) {
            Text(
                text = if (comment.redactedReason == "CHECKING") "一条评论正在进行剧透检测…" else "一条含剧透评论已默认折叠",
                style = IgngTheme.type.caption,
                color = colors.textMuted,
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IgngAvatar(
                    name = comment.user?.displayName ?: "读者",
                    avatarUrl = comment.user?.avatarUrl,
                    size = 26.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = comment.user?.displayName ?: "读者",
                            style = IgngTheme.type.bodyMedium,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (comment.isAuthor) {
                            IgngBadge("作者", tone = IgngBadgeTone.Accent)
                        }
                        val commentScore = comment.score
                        if (commentScore != null && commentScore > 0 && !comment.isAuthor) {
                            Text(
                                text = "★ $commentScore",
                                style = IgngTheme.type.caption,
                                color = colors.warning,
                            )
                        }
                    }
                    val meta = InkFormatters.relativeTime(comment.createdAt)
                    if (meta.isNotEmpty()) {
                        Text(meta, style = IgngTheme.type.meta, color = colors.textMuted)
                    }
                }
                if (comment.spoiler || (comment.isOwn && comment.spoilerStatus == "PENDING")) {
                    val label = when {
                        comment.isOwn && comment.spoilerStatus == "PENDING" -> "剧透检测中"
                        comment.spoilerSource == "AI" -> "AI 检出剧透"
                        else -> "含剧透"
                    }
                    IgngBadge(label, tone = IgngBadgeTone.Warning)
                }
            }

            if (comment.originalChanged) {
                InkAnchorHistory(comment)
            }

            val commentText = comment.text
            if (!commentText.isNullOrBlank()) {
                Text(
                    text = commentText,
                    style = IgngTheme.type.body,
                    color = colors.textPrimary,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.clickable { onLike(comment) },
                ) {
                    Icon(
                        imageVector = if (comment.liked) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp,
                        contentDescription = "点赞",
                        tint = if (comment.liked) colors.accent else colors.textMuted,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (comment.counts.likes > 0) comment.counts.likes.toString() else "赞",
                        style = IgngTheme.type.caption,
                        color = if (comment.liked) colors.accent else colors.textMuted,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.clickable { onReply(comment) },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Reply,
                        contentDescription = "回复",
                        tint = colors.textMuted,
                        modifier = Modifier.size(15.dp),
                    )
                    Text("回复", style = IgngTheme.type.caption, color = colors.textMuted)
                }
                if (canMarkSpoiler) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.clickable { onMarkSpoiler(comment) },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = "标剧透",
                            tint = colors.warning,
                            modifier = Modifier.size(15.dp),
                        )
                        Text("标剧透", style = IgngTheme.type.caption, color = colors.warning)
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!comment.isOwn) {
                    Icon(
                        imageVector = Icons.Outlined.Flag,
                        contentDescription = "举报",
                        tint = colors.textMuted,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { onReport(comment) },
                    )
                }
            }
        }

        if (comment.replies.isNotEmpty()) {
            IgngHairlineDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                comment.replies.forEach { reply ->
                    if (reply.redacted) {
                        Text("一条含剧透回复已折叠", style = IgngTheme.type.meta, color = colors.textMuted)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = reply.user?.displayName ?: "读者",
                                    style = IgngTheme.type.caption,
                                    color = colors.textSecondary,
                                )
                                if (reply.isAuthor) {
                                    IgngBadge("作者", tone = IgngBadgeTone.Accent)
                                }
                                Text(
                                    text = InkFormatters.relativeTime(reply.createdAt),
                                    style = IgngTheme.type.meta,
                                    color = colors.textMuted,
                                )
                            }
                            Text(
                                text = reply.text.orEmpty(),
                                style = IgngTheme.type.caption,
                                color = colors.textPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Mirrors the web reader's "原段落／图片已更新" disclosure: when the anchored paragraph changed
 * after the comment was written, readers can reveal the original context that was frozen server-side.
 */
@Composable
private fun InkAnchorHistory(comment: InkCommentItemDto) {
    val colors = IgngTheme.colors
    var expanded by remember(comment.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = if (expanded) "收起原评论上下文" else "原段落／图片已更新，查看原评论上下文",
            style = IgngTheme.type.meta,
            color = colors.accent,
            modifier = Modifier.clickable { expanded = !expanded },
        )
        if (expanded) {
            Text(
                text = comment.context?.takeIf { it.isNotBlank() } ?: "原内容是图片",
                style = IgngTheme.type.caption,
                color = colors.textSecondary,
            )
            Text(
                text = "评论不自动迁移至新的内容。",
                style = IgngTheme.type.meta,
                color = colors.textMuted,
            )
        }
    }
}
