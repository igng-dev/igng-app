package net.igng.bbs.feature.post

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.ThumbUpOffAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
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
import net.igng.core.data.rememberScreenHolder
import net.igng.core.data.rememberSwrResource
import net.igng.core.data.toKotlinResult
import net.igng.core.designsystem.IgngAvatar
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngErrorTile
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngInfoBanner
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngRadius
import net.igng.core.designsystem.IgngSearchField
import net.igng.core.designsystem.IgngSectionHeader
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone
import net.igng.core.network.ApiResult

private class PostCommentsUiHolder {
    val sortByState = mutableStateOf("oldest")
    val draftTextState = mutableStateOf("")
    val hasNewCommentsState = mutableStateOf(false)
    val expandedFolded = mutableStateMapOf<String, Boolean>()
}

@Composable
fun PostCommentsSection(
    commentsEnabled: Boolean = true,
    container: BbsAppContainer,
    postId: String,
    refreshSignal: Int = 0,
    onOpenUser: (String) -> Unit,
    onReportComment: (String) -> Unit,
    onRequireLogin: () -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val activeAccount by container.sessionStore.activeAccount.collectAsState()

    val holder = rememberScreenHolder("bbs_post_comments_ui_$postId") { PostCommentsUiHolder() }
    var sortBy by holder.sortByState
    var draftText by holder.draftTextState
    var hasNewComments by holder.hasNewCommentsState
    val expandedFolded = holder.expandedFolded

    val (commentsState, commentsHandle) = rememberSwrResource<CommentsListResponseDto>(
        cache = container.swrCache,
        cacheKey = BbsCacheKeys.postComments(postId, sortBy),
        scope = IgngCacheScope.SESSION_AWARE,
        policy = BbsCachePolicies.Realtime,
        tags = setOf(BbsCacheTags.COMMENTS),
        slotKey = "bbs_post_comments_$postId",
    ) {
        container.postRepository.listComments(postId = postId, sortBy = sortBy, pageSize = 50).toKotlinResult()
    }

    val comments = commentsState.data?.data.orEmpty()
    val latestCommentId = commentsState.data?.latestCommentId
    val isInitialLoading = commentsState.isInitialLoading && commentsState.data == null
    val error = if (commentsState.data == null) commentsState.error else null

    var replyTarget by remember { mutableStateOf<CommentDto?>(null) }
    var reEditTarget by remember { mutableStateOf<CommentDto?>(null) }
    var sending by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    // @mention picker state
    var showMentionPicker by remember { mutableStateOf(false) }
    var mentionQuery by remember { mutableStateOf("") }
    var mentionCandidates by remember { mutableStateOf<List<UserBriefDto>>(emptyList()) }
    var selectedMentionIds by remember { mutableStateOf<List<String>>(emptyList()) }

    fun reloadComments() {
        hasNewComments = false
        commentsHandle.silentRefresh()
    }

    LaunchedEffect(refreshSignal) {
        if (refreshSignal > 0) {
            reloadComments()
        }
    }

    // Lifecycle-aware 15-second foreground poll for new comments (pauses automatically in background)
    net.igng.core.data.LaunchedForegroundPollingEffect(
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

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        IgngHairlineDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IgngSectionHeader(
                title = if (isInitialLoading) "讨论区" else "讨论区（${comments.size}）",
                modifier = Modifier.weight(1f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IgngTagChip(text = "最早", selected = sortBy == "oldest", onClick = { sortBy = "oldest"; hasNewComments = false })
                IgngTagChip(text = "最新", selected = sortBy == "newest", onClick = { sortBy = "newest"; hasNewComments = false })
                IgngTagChip(text = "最热", selected = sortBy == "hot", onClick = { sortBy = "hot"; hasNewComments = false })
            }
        }

        val cmtIntensity = IgngTheme.motionIntensity
        AnimatedVisibility(
            visible = hasNewComments,
            enter = androidx.compose.animation.expandVertically(net.igng.core.designsystem.IgngMotion.standardSpring(cmtIntensity)) +
                androidx.compose.animation.fadeIn(net.igng.core.designsystem.IgngMotion.microTween(cmtIntensity)),
            exit = androidx.compose.animation.shrinkVertically(net.igng.core.designsystem.IgngMotion.standardSpring(cmtIntensity)) +
                androidx.compose.animation.fadeOut(net.igng.core.designsystem.IgngMotion.microTween(cmtIntensity)),
        ) {
            IgngInfoBanner(
                title = "有新评论发表",
                message = "点击刷新即可查看最新讨论，不会打断当前阅读位置。",
                tone = IgngTone.ACCENT,
                actionLabel = "立即刷新",
                onAction = { reloadComments() },
            )
        }

        notice?.let { msg ->
            IgngInfoBanner(title = "评论状态", message = msg, tone = IgngTone.SUCCESS)
        }

        // Composer card
        IgngTile(padding = PaddingValues(14.dp)) {
            if (!commentsEnabled) { Text("作者已关闭评论") } else if (activeAccount == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("登录后参与讨论与 @提及互动", style = IgngTheme.type.caption, color = colors.textSecondary)
                    IgngTagChip(text = "去登录", tone = IgngTone.ACCENT, onClick = onRequireLogin)
                }
            } else {
                replyTarget?.let { target ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("回复 ${target.author?.displayName ?: "评论"}", style = IgngTheme.type.meta.copy(fontWeight = FontWeight.Medium), color = colors.accent)
                        Text("取消", style = IgngTheme.type.meta, color = colors.textMuted, modifier = Modifier.clickable { replyTarget = null })
                    }
                    Spacer(Modifier.height(6.dp))
                }
                reEditTarget?.let { target ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("修改未通过的评论并重新送审", style = IgngTheme.type.meta.copy(fontWeight = FontWeight.Medium), color = colors.warning)
                        Text("取消", style = IgngTheme.type.meta, color = colors.textMuted, modifier = Modifier.clickable { reEditTarget = null; draftText = "" })
                    }
                    Spacer(Modifier.height(6.dp))
                }

                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it },
                    placeholder = { Text("写下你的看法，支持 @提及用户…", style = IgngTheme.type.caption) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 5,
                    shape = RoundedCornerShape(IgngRadius.control),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.line,
                    ),
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(onClick = { showMentionPicker = !showMentionPicker }) {
                        Icon(Icons.Rounded.AlternateEmail, contentDescription = "提及用户", tint = colors.accent)
                    }
                    IgngTagChip(
                        text = if (sending) "发送中…" else if (reEditTarget != null) "重提审核" else "发表评论",
                        tone = IgngTone.ACCENT,
                        selected = true,
                        onClick = {
                            val text = draftText.trim()
                            if (text.isEmpty() || sending) return@IgngTagChip
                            sending = true
                            scope.launch {
                                when (val res = container.postRepository.createComment(
                                    postId = postId,
                                    request = CreateCommentRequest(
                                        content = text,
                                        parentId = replyTarget?.id,
                                        reEditCommentId = reEditTarget?.id,
                                        mentionUserIds = selectedMentionIds.takeIf { it.isNotEmpty() },
                                    ),
                                )) {
                                    is ApiResult.Success -> {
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

                val mentionIntensity = IgngTheme.motionIntensity
                AnimatedVisibility(
                    visible = showMentionPicker,
                    enter = androidx.compose.animation.expandVertically(net.igng.core.designsystem.IgngMotion.standardSpring(mentionIntensity)) +
                        androidx.compose.animation.fadeIn(net.igng.core.designsystem.IgngMotion.microTween(mentionIntensity)),
                    exit = androidx.compose.animation.shrinkVertically(net.igng.core.designsystem.IgngMotion.standardSpring(mentionIntensity)) +
                        androidx.compose.animation.fadeOut(net.igng.core.designsystem.IgngMotion.microTween(mentionIntensity)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        IgngSearchField(
                            value = mentionQuery,
                            onValueChange = { mentionQuery = it },
                            placeholder = "输入用户名或昵称搜索 @提及对象",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        mentionCandidates.forEach { u ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(IgngRadius.control))
                                    .background(colors.tileSoft)
                                    .clickable {
                                        draftText = "$draftText @${u.username} ".trimStart()
                                        selectedMentionIds = (selectedMentionIds + u.id).distinct()
                                        mentionQuery = ""
                                        showMentionPicker = false
                                    }
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                IgngAvatar(u.avatarUrl, u.displayName, size = 24.dp)
                                Text("${u.displayName} (@${u.username})", style = IgngTheme.type.caption, color = colors.textPrimary)
                            }
                        }
                    }
                }
            }
        }

        if (isInitialLoading) {
            IgngLoadingCenter(loading = true)
        } else if (error != null) {
            IgngErrorTile(message = error, onRetry = { commentsHandle.refresh() })
        } else if (comments.isEmpty()) {
            IgngEmptyTile(title = "还没有评论", subtitle = if (commentsEnabled) "欢迎发表第一条观点。" else "评论已关闭")
        } else {
            comments.forEach { comment ->
                CommentItemCard(
                    commentsEnabled = commentsEnabled,
                    comment = comment,
                    isFoldedExpanded = expandedFolded[comment.id] == true,
                    onToggleFold = { expandedFolded[comment.id] = !(expandedFolded[comment.id] ?: false) },
                    onOpenUser = onOpenUser,
                    onReply = {
                        if (activeAccount == null) onRequireLogin() else {
                            reEditTarget = null
                            replyTarget = it
                        }
                    },
                    onReEdit = {
                        replyTarget = null
                        reEditTarget = it
                        draftText = it.content
                    },
                    onLike = { target ->
                        if (activeAccount == null) { onRequireLogin(); return@CommentItemCard }
                        scope.launch {
                            when (val r = container.postRepository.toggleCommentLike(target.id)) {
                                is ApiResult.Success -> reloadComments()
                                is ApiResult.Failure -> notice = r.error.message
                            }
                        }
                    },
                    onDelete = { target ->
                        scope.launch {
                            when (val r = container.postRepository.deleteComment(target.id)) {
                                is ApiResult.Success -> {
                                    notice = "评论已删除"
                                    container.postRepository.adjustCachedCommentCount(postId, -1)
                                    reloadComments()
                                }
                                is ApiResult.Failure -> notice = r.error.message
                            }
                        }
                    },
                    onReport = onReportComment,
                )
            }
        }
    }
}

@Composable
private fun CommentItemCard(
    comment: CommentDto,
    commentsEnabled: Boolean,
    isFoldedExpanded: Boolean,
    onToggleFold: () -> Unit,
    onOpenUser: (String) -> Unit,
    onReply: (CommentDto) -> Unit,
    onReEdit: (CommentDto) -> Unit,
    onLike: (CommentDto) -> Unit,
    onDelete: (CommentDto) -> Unit,
    onReport: (String) -> Unit,
    isReply: Boolean = false,
) {
    val colors = IgngTheme.colors
    IgngTile(
        soft = isReply,
        padding = PaddingValues(13.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IgngAvatar(
                avatarUrl = comment.author?.avatarUrl,
                displayName = comment.author?.displayName ?: "用户",
                size = if (isReply) 22.dp else 26.dp,
                onClick = comment.author?.id?.let { uid -> { onOpenUser(uid) } },
            )
            Text(
                text = comment.author?.displayName ?: "匿名用户",
                style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary,
            )
            Text(
                text = BbsFormatters.relativeTime(comment.createdAt),
                style = IgngTheme.type.meta,
                color = colors.textMuted,
            )
            Spacer(Modifier.weight(1f))
            if (comment.status == 2) {
                IgngBadge(text = "审核中", tone = IgngBadgeTone.Warning)
            } else if (comment.status == 1) {
                IgngBadge(text = "未通过", tone = IgngBadgeTone.Danger)
            }
        }

        Spacer(Modifier.height(6.dp))

        if (comment.folded && !isFoldedExpanded) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(IgngRadius.control))
                    .background(colors.tileSoft)
                    .clickable(onClick = onToggleFold)
                    .padding(10.dp),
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

        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.clickable { onLike(comment) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (comment.isLiked) Icons.Rounded.ThumbUp else Icons.Rounded.ThumbUpOffAlt,
                    contentDescription = "点赞",
                    tint = if (comment.isLiked) colors.accent else colors.textMuted,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = comment.likeCount.toString(),
                    style = IgngTheme.type.meta,
                    color = if (comment.isLiked) colors.accent else colors.textMuted,
                )
            }
            if (commentsEnabled && !isReply) {
                Row(
                    modifier = Modifier.clickable { onReply(comment) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = "回复", tint = colors.textMuted, modifier = Modifier.size(16.dp))
                    Text("回复", style = IgngTheme.type.meta, color = colors.textMuted)
                }
            }
            if (commentsEnabled && comment.canReEdit) {
                Row(
                    modifier = Modifier.clickable { onReEdit(comment) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = "修改重提", tint = colors.warning, modifier = Modifier.size(16.dp))
                    Text("修改重提", style = IgngTheme.type.meta, color = colors.warning)
                }
            }
            Spacer(Modifier.weight(1f))
            if (comment.canDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "删除",
                    tint = colors.danger,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { onDelete(comment) },
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Flag,
                    contentDescription = "举报",
                    tint = colors.textMuted,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { onReport(comment.id) },
                )
            }
        }

        if (comment.replies.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                comment.replies.forEach { reply ->
                    CommentItemCard(
                    commentsEnabled = commentsEnabled,
                        comment = reply,
                        isFoldedExpanded = true,
                        onToggleFold = {},
                        onOpenUser = onOpenUser,
                        onReply = onReply,
                        onReEdit = onReEdit,
                        onLike = onLike,
                        onDelete = onDelete,
                        onReport = onReport,
                        isReply = true,
                    )
                }
            }
        }
    }
}
