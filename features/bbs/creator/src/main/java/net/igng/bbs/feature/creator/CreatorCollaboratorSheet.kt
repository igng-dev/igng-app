package net.igng.bbs.feature.creator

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.data.InviteCollaboratorRequest
import net.igng.bbs.core.model.CreatorPostDetailDto
import net.igng.bbs.core.model.PostCollaboratorDto
import net.igng.bbs.core.model.PostSummaryDto
import net.igng.bbs.core.model.UserBriefDto
import net.igng.core.designsystem.IgngAvatar
import net.igng.core.designsystem.IgngBadge
import net.igng.core.designsystem.IgngBadgeTone
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngConfirmDialog
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngInfoBanner
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngPrimaryButton
import net.igng.core.designsystem.IgngRadius
import net.igng.core.designsystem.IgngSearchField
import net.igng.core.designsystem.IgngSecondaryButton
import net.igng.core.designsystem.IgngSegmentedTabs
import net.igng.core.designsystem.IgngStroke
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone
import net.igng.core.network.ApiResult

private enum class CollaboratorPermissionOption(
    val value: String,
    val label: String,
    val hint: String,
) {
    EDIT("edit", "编辑协作", "可共同修改文章草稿并署名展示"),
    VIEW_CREDIT("view_credit", "仅署名致谢", "仅在文章顶部展示署名，不可修改正文"),
}

private val QUICK_ROLE_TITLES = listOf("联合作者", "校对", "排版", "资料整理", "封面设计")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InviteCollaboratorSheet(
    container: BbsAppContainer,
    post: PostSummaryDto,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val activeAccount by container.activeAccount.collectAsState()

    var postDetail by remember(post.id) { mutableStateOf<CreatorPostDetailDto?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var candidates by remember { mutableStateOf<List<UserBriefDto>>(emptyList()) }
    var selectedUser by remember { mutableStateOf<UserBriefDto?>(null) }

    var roleTitle by remember { mutableStateOf("联合作者") }
    var permission by remember { mutableStateOf(CollaboratorPermissionOption.EDIT) }
    var message by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var removeTarget by remember { mutableStateOf<PostCollaboratorDto?>(null) }
    var removing by remember { mutableStateOf(false) }

    fun refreshDetail() {
        scope.launch {
            when (val r = container.creatorRepository.getPostDetail(post.id)) {
                is ApiResult.Success -> postDetail = r.data
                is ApiResult.Failure -> Unit
            }
        }
    }

    LaunchedEffect(post.id) {
        refreshDetail()
    }

    LaunchedEffect(searchQuery, selectedUser) {
        if (selectedUser != null) return@LaunchedEffect
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) {
            candidates = emptyList()
            searching = false
            searchError = null
            return@LaunchedEffect
        }
        searching = true
        searchError = null
        delay(250L)
        when (val res = container.postRepository.searchUsers(trimmed, limit = 12)) {
            is ApiResult.Success -> {
                val selfNumeric = activeAccount?.userId?.toInt()
                val selfPublicId = selfNumeric?.let { "usr_$it" }
                candidates = res.data.data.filterNot { user ->
                    (selfNumeric != null && user.numericId == selfNumeric) ||
                        (selfPublicId != null && user.id == selfPublicId)
                }
            }
            is ApiResult.Failure -> searchError = res.error.message
        }
        searching = false
    }

    val existingCollabIds = remember(postDetail) {
        postDetail?.collaborators?.mapNotNull { it.user?.id }.orEmpty().toSet()
    }
    val pendingInviteIds = remember(postDetail) {
        postDetail?.pendingInvites?.mapNotNull { it.targetUser?.id }.orEmpty().toSet()
    }

    IgngDetailSheet(
        onDismiss = { if (!submitting && !removing) onDismiss() },
        title = "邀请协作者",
        subtitle = "《${post.title}》",
        scrollable = true,
        footer = {
            actionError?.let { err ->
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
                    enabled = !submitting,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                IgngPrimaryButton(
                    text = if (submitting) "发送中…" else "发送邀请",
                    icon = Icons.Rounded.PersonAdd,
                    enabled = selectedUser != null && !submitting,
                    loading = submitting,
                    onClick = {
                        val target = selectedUser ?: return@IgngPrimaryButton
                        submitting = true
                        actionError = null
                        scope.launch {
                            when (
                                val r = container.creatorRepository.inviteCollaborator(
                                    postId = post.id,
                                    request = InviteCollaboratorRequest(
                                        targetUserId = target.id,
                                        roleTitle = roleTitle.trim().ifBlank { "联合作者" },
                                        permission = permission.value,
                                        message = message.trim().ifBlank { null },
                                    ),
                                )
                            ) {
                                is ApiResult.Success -> {
                                    onDone("已向 ${target.displayName} 发送协作邀请")
                                }
                                is ApiResult.Failure -> {
                                    actionError = r.error.message
                                }
                            }
                            submitting = false
                        }
                    },
                    modifier = Modifier.weight(1.3f),
                )
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Step 1: Search & Pick User
            CreatorFormGroupCard(title = "选择协作者") {
                val picked = selectedUser
                if (picked != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(IgngRadius.control))
                            .background(colors.tile)
                            .border(IgngStroke.focus, colors.accent, RoundedCornerShape(IgngRadius.control))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        IgngAvatar(
                            avatarUrl = picked.avatarUrl,
                            displayName = picked.displayName,
                            size = 40.dp,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = picked.displayName,
                                style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "@${picked.username} · ${picked.id}",
                                style = IgngTheme.type.meta,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IgngButton(
                            text = "更换",
                            style = IgngButtonStyle.Secondary,
                            compact = true,
                            onClick = {
                                selectedUser = null
                                actionError = null
                            },
                        )
                    }
                } else {
                    IgngSearchField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = "搜索用户昵称、用户名或 usr_ID",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    when {
                        searchQuery.trim().isEmpty() -> {
                            Text(
                                text = "输入昵称、@用户名或用户编号即可实时匹配作者库。",
                                style = IgngTheme.type.meta,
                                color = colors.textMuted,
                            )
                        }
                        searching -> {
                            IgngLoadingCenter(loading = true, modifier = Modifier.height(64.dp))
                        }
                        searchError != null -> {
                            Text(
                                text = searchError!!,
                                style = IgngTheme.type.caption,
                                color = colors.danger,
                            )
                        }
                        candidates.isEmpty() -> {
                            Text(
                                text = "未找到匹配的可用账户，请检查拼写或编号。",
                                style = IgngTheme.type.caption,
                                color = colors.textSecondary,
                            )
                        }
                        else -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                candidates.forEach { user ->
                                    val isAlreadyCollab = user.id in existingCollabIds
                                    val isPendingInvite = user.id in pendingInviteIds
                                    val selectable = !isAlreadyCollab && !isPendingInvite
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(IgngRadius.control))
                                            .background(colors.tile)
                                            .border(IgngStroke.hairline, colors.line, RoundedCornerShape(IgngRadius.control))
                                            .clickable(enabled = selectable) {
                                                selectedUser = user
                                                actionError = null
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        IgngAvatar(
                                            avatarUrl = user.avatarUrl,
                                            displayName = user.displayName,
                                            size = 36.dp,
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = user.displayName,
                                                style = IgngTheme.type.bodyMedium,
                                                color = if (selectable) colors.textPrimary else colors.textMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "@${user.username} · ${user.id}",
                                                style = IgngTheme.type.meta,
                                                color = colors.textMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        when {
                                            isAlreadyCollab -> IgngBadge(text = "已是协作者", tone = IgngBadgeTone.Success)
                                            isPendingInvite -> IgngBadge(text = "已邀请", tone = IgngBadgeTone.Warning)
                                            else -> Icon(
                                                imageVector = Icons.Rounded.ChevronRight,
                                                contentDescription = "选择",
                                                tint = colors.accent,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Step 2: Role & Permission
            CreatorFormGroupCard(title = "协作角色与权限") {
                CreatorFieldBlock(label = "署名角色") {
                    OutlinedTextField(
                        value = roleTitle,
                        onValueChange = { roleTitle = it.take(50) },
                        placeholder = { Text("例如：联合作者 / 校对", style = IgngTheme.type.body) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QUICK_ROLE_TITLES.forEach { preset ->
                            IgngTagChip(
                                text = preset,
                                selected = roleTitle == preset,
                                onClick = { roleTitle = preset },
                            )
                        }
                    }
                }

                IgngHairlineDivider()

                CreatorFieldBlock(label = "协作权限") {
                    IgngSegmentedTabs(
                        items = CollaboratorPermissionOption.entries,
                        selected = permission,
                        labelOf = { it.label },
                        onSelect = { permission = it },
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = permission.hint,
                        style = IgngTheme.type.meta,
                        color = colors.textSecondary,
                    )
                }

                IgngHairlineDivider()

                CreatorFieldBlock(label = "邀请附言", hint = "选填，最多 500 字") {
                    OutlinedTextField(
                        value = message,
                        onValueChange = { message = it.take(500) },
                        placeholder = { Text("向对方说明协作分工或修改方向…", style = IgngTheme.type.body) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Current Collaborators & Pending Invites overview
            val currentCollabs = postDetail?.collaborators.orEmpty()
            val pendingInvites = postDetail?.pendingInvites.orEmpty()
            if (currentCollabs.isNotEmpty() || pendingInvites.isNotEmpty()) {
                CreatorFormGroupCard(
                    title = "当前协作状态",
                    subtitle = "已加入 ${currentCollabs.size} 位 · 待回应 ${pendingInvites.size} 位",
                ) {
                    currentCollabs.forEachIndexed { idx, collab ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            IgngAvatar(
                                avatarUrl = collab.user?.avatarUrl,
                                displayName = collab.user?.displayName ?: collab.roleTitle,
                                size = 32.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = collab.user?.displayName ?: "协作者",
                                    style = IgngTheme.type.bodyMedium,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${collab.roleTitle} · ${if (collab.permission == "edit") "编辑协作" else "仅署名"}",
                                    style = IgngTheme.type.meta,
                                    color = colors.textMuted,
                                )
                            }
                            IconButton(
                                onClick = { removeTarget = collab },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "移除协作者",
                                    tint = colors.danger,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        if (idx < currentCollabs.lastIndex || pendingInvites.isNotEmpty()) {
                            IgngHairlineDivider()
                        }
                    }

                    pendingInvites.forEachIndexed { idx, inv ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            IgngAvatar(
                                avatarUrl = inv.targetUser?.avatarUrl,
                                displayName = inv.targetUser?.displayName ?: "受邀用户",
                                size = 32.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = inv.targetUser?.displayName ?: "受邀用户",
                                    style = IgngTheme.type.bodyMedium,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${inv.roleTitle} · 等待对方确认",
                                    style = IgngTheme.type.meta,
                                    color = colors.textMuted,
                                )
                            }
                            IgngBadge(text = "待回应", tone = IgngBadgeTone.Warning)
                        }
                        if (idx < pendingInvites.lastIndex) {
                            IgngHairlineDivider()
                        }
                    }
                }
            }
        }
    }

    removeTarget?.let { target ->
        IgngConfirmDialog(
            title = "移除协作者？",
            message = "移除「${target.user?.displayName ?: target.roleTitle}」后，对方将无法再编辑该文章或保留协作署名。",
            confirmLabel = "确认移除",
            danger = true,
            loading = removing,
            onConfirm = {
                if (removing) return@IgngConfirmDialog
                removing = true
                scope.launch {
                    when (val r = container.creatorRepository.removeCollaborator(post.id, target.id)) {
                        is ApiResult.Success -> {
                            removeTarget = null
                            refreshDetail()
                        }
                        is ApiResult.Failure -> {
                            removeTarget = null
                            actionError = r.error.message
                        }
                    }
                    removing = false
                }
            },
            onDismiss = { if (!removing) removeTarget = null },
        )
    }
}
