package net.igng.bbs.feature.creator

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Publish
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import net.igng.bbs.core.model.BbsBootstrapDto
import net.igng.bbs.core.model.BbsFormatters
import net.igng.bbs.core.model.ColumnSummaryDto
import net.igng.bbs.core.model.CreatorPostDetailDto
import net.igng.bbs.core.model.PostVersionDto
import net.igng.bbs.core.model.SiteEndpoints
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.model.IgngCoreFormatters
import net.igng.core.designsystem.IgngContentImage
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngInfoBanner
import net.igng.core.designsystem.IgngListRow
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngRadius
import net.igng.core.designsystem.IgngStroke
import net.igng.core.designsystem.IgngSwitchRow
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArticleSettingsSheet(
    isOwner: Boolean,
    format: String,
    isExistingPost: Boolean,
    bootstrap: BbsBootstrapDto?,
    myColumns: List<ColumnSummaryDto>,
    selectedCategoryId: String?,
    onSelectCategory: (String) -> Unit,
    selectedColumnId: String?,
    onSelectColumn: (String?) -> Unit,
    visibility: String,
    onSelectVisibility: (String) -> Unit,
    commentsEnabled: Boolean,
    onCommentsEnabledChange: (Boolean) -> Unit,
    copyright: String,
    onCopyrightChange: (String) -> Unit,
    coverMediaId: String,
    endpoints: SiteEndpoints,
    currentPostId: String?,
    uploadingCover: Boolean,
    onPickCover: () -> Unit,
    onRemoveCover: () -> Unit,
    tagsInput: String,
    onTagsInputChange: (String) -> Unit,
    suggestedTags: List<String>,
    summary: String,
    onSummaryChange: (String) -> Unit,
    canPublish: Boolean,
    busy: Boolean,
    onSaveDraft: () -> Unit,
    onProceedToPublish: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    IgngDetailSheet(
        onDismiss = onDismiss,
        title = "文章设置",
        subtitle = "配置分区、专栏归属、可见范围与标签摘要",
        scrollable = true,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isOwner) {
                Text(
                    text = "所属分区",
                    style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                    color = colors.textSecondary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    bootstrap?.categories.orEmpty().forEach { cat ->
                        IgngTagChip(
                            text = BbsFormatters.categoryDisplayName(cat),
                            selected = selectedCategoryId == cat.id,
                            onClick = { onSelectCategory(cat.id) },
                        )
                    }
                }

                if (myColumns.isNotEmpty()) {
                    Text(
                        text = "投稿到专栏（可选）",
                        style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                        color = colors.textSecondary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IgngTagChip(
                            text = "不投专栏",
                            selected = selectedColumnId == null,
                            onClick = { onSelectColumn(null) },
                        )
                        myColumns.forEach { col ->
                            IgngTagChip(
                                text = col.name,
                                selected = selectedColumnId == col.id,
                                onClick = { onSelectColumn(col.id) },
                            )
                        }
                    }
                }

                Text(
                    text = "可见范围",
                    style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                    color = colors.textSecondary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "public" to "公开",
                        "followers" to "仅粉丝",
                        "following" to "仅关注",
                        "private" to "私密",
                    ).forEach { (k, label) ->
                        IgngTagChip(
                            text = label,
                            selected = visibility == k,
                            onClick = { onSelectVisibility(k) },
                        )
                    }
                }

                IgngSwitchRow(
                    title = "允许评论",
                    checked = commentsEnabled,
                    onCheckedChange = onCommentsEnabledChange,
                )

                OutlinedTextField(
                    value = copyright,
                    onValueChange = { onCopyrightChange(it.take(160)) },
                    label = { Text("转载声明（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "文章封面",
                        style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                        color = colors.textSecondary,
                    )
                    if (coverMediaId.isNotBlank()) {
                        val coverUrl = endpoints.resolveMediaUrl(
                            "/api/media/files/$coverMediaId/content",
                            currentPostId,
                        )
                        IgngContentImage(
                            model = coverUrl,
                            contentDescription = "文章封面预览",
                            shape = RoundedCornerShape(IgngRadius.control),
                            maxPlaceholderHeight = 150.dp,
                            maxKnownPlaceholderHeight = 180.dp,
                            compactError = true,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IgngTagChip(
                            text = when {
                                uploadingCover -> "封面上传中…"
                                coverMediaId.isBlank() -> "上传封面"
                                else -> "更换封面"
                            },
                            tone = IgngTone.ACCENT,
                            onClick = { if (!uploadingCover) onPickCover() },
                        )
                        if (coverMediaId.isNotBlank()) {
                            IgngTagChip(
                                text = "移除封面",
                                tone = IgngTone.DANGER,
                                onClick = onRemoveCover,
                            )
                        }
                    }
                }

                Text(
                    text = "可见范围、评论开关与专栏归属将在保存草稿或发布后生效。",
                    style = IgngTheme.type.meta,
                    color = colors.textMuted,
                )
            }

            // Locked document format indicator aligned with desktop EditorClient.js
            IgngTile(soft = true, padding = PaddingValues(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("文章排版格式", style = IgngTheme.type.caption, color = colors.textSecondary)
                    Text(
                        text = if (format.equals("html", ignoreCase = true)) "HTML（已锁定）" else "Markdown（已锁定）",
                        style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary,
                    )
                }
                if (isExistingPost) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "正文排版格式与网页端共用，创建后锁定不可更改。",
                        style = IgngTheme.type.meta,
                        color = colors.textMuted,
                    )
                }
            }

            OutlinedTextField(
                value = tagsInput,
                onValueChange = onTagsInputChange,
                label = { Text("标签（逗号分隔，最多 32 个）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            ArticleSuggestions(suggestedTags, tagsInput, onTagsInputChange)

            OutlinedTextField(
                value = summary,
                onValueChange = onSummaryChange,
                label = { Text("文章摘要（选填）") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                IgngButton(
                    text = "保存草稿",
                    icon = Icons.Rounded.Save,
                    style = IgngButtonStyle.Secondary,
                    enabled = !busy,
                    onClick = onSaveDraft,
                    modifier = Modifier.weight(1f),
                )
                if (canPublish) {
                    IgngButton(
                        text = "去发布",
                        icon = Icons.Rounded.Publish,
                        enabled = !busy,
                        onClick = onProceedToPublish,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
internal fun ArticlePublishSheet(
    title: String,
    categoryName: String,
    tagsInput: String,
    contentLength: Int,
    plainLength: Int,
    isOwner: Boolean,
    schedulingEnabled: Boolean,
    schedule: Boolean,
    onScheduleChange: (Boolean) -> Unit,
    planVersion: Int?,
    scheduleTime: LocalDateTime,
    onScheduleTimeChange: (LocalDateTime) -> Unit,
    requestSummary: Boolean,
    onRequestSummaryChange: (Boolean) -> Unit,
    requestTags: Boolean,
    onRequestTagsChange: (Boolean) -> Unit,
    busy: Boolean,
    onOpenSettings: () -> Unit,
    onSaveDraft: () -> Unit,
    onSubmitPublish: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    val parsedTags = remember(tagsInput) { parseTagsCsv(tagsInput) }
    val isOverLimit = title.length > MAX_ARTICLE_TITLE_LENGTH || contentLength > MAX_ARTICLE_CONTENT_LENGTH

    IgngDetailSheet(
        onDismiss = onDismiss,
        title = if (planVersion != null) "替换定时发布" else "发布确认",
        scrollable = true,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IgngTile(soft = true, padding = PaddingValues(14.dp)) {
                Text(
                    text = title.ifBlank { "（未填写标题）" },
                    style = IgngTheme.type.cardTitle,
                    color = colors.textPrimary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildList {
                        if (categoryName.isNotBlank()) add(categoryName)
                        if (parsedTags.isNotEmpty()) add(parsedTags.take(5).joinToString(" · "))
                        add("$plainLength 字")
                    }.joinToString("  ·  "),
                    style = IgngTheme.type.meta,
                    color = colors.textSecondary,
                )
                Spacer(Modifier.height(10.dp))
                IgngButton(
                    text = "修改文章设置",
                    icon = Icons.Rounded.Tune,
                    style = IgngButtonStyle.Secondary,
                    compact = true,
                    onClick = onOpenSettings,
                )
            }

            if (isOverLimit) {
                IgngInfoBanner(
                    title = "字数超出限制",
                    message = "标题上限 $MAX_ARTICLE_TITLE_LENGTH，源码上限 $MAX_ARTICLE_CONTENT_LENGTH 字符，请精简后再发布。",
                    tone = IgngTone.DANGER,
                )
            }

            if (isOwner && schedulingEnabled) {
                Text(
                    text = "发布时机",
                    style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                    color = colors.textSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IgngTagChip(
                        text = "立即送审",
                        selected = !schedule,
                        onClick = { onScheduleChange(false) },
                    )
                    IgngTagChip(
                        text = "定时发布",
                        selected = schedule,
                        onClick = { onScheduleChange(true) },
                    )
                }
                if (schedule) {
                    PlanPicker(scheduleTime, onScheduleTimeChange)
                }
                if (planVersion != null) {
                    Text(
                        text = "确认后会替换原定时计划；仅保存草稿不会改变定时版本。",
                        style = IgngTheme.type.caption,
                        color = colors.warning,
                    )
                }
            }

            IgngSwitchRow(
                title = "请求 AI 建议摘要",
                checked = requestSummary,
                onCheckedChange = onRequestSummaryChange,
            )
            IgngSwitchRow(
                title = "发布时请求 AI 推荐标签",
                checked = requestTags,
                onCheckedChange = onRequestTagsChange,
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                IgngButton(
                    text = "存为草稿",
                    icon = Icons.Rounded.Save,
                    style = IgngButtonStyle.Secondary,
                    enabled = !busy,
                    onClick = onSaveDraft,
                    modifier = Modifier.weight(1f),
                )
                IgngButton(
                    text = if (busy) "提交中…" else if (schedule) "确认定时" else "提交发布",
                    icon = Icons.Rounded.Publish,
                    enabled = !busy && !isOverLimit,
                    loading = busy,
                    onClick = onSubmitPublish,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun EditorMoreMenuSheet(
    format: String,
    titleLength: Int,
    contentLength: Int,
    plainLength: Int,
    hasExistingPost: Boolean,
    isSourceMode: Boolean,
    onSaveCloudDraft: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleSourceMode: () -> Unit,
    onOpenVersions: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    val estMinutes = ((plainLength / 350.0).coerceAtLeast(1.0)).toInt()
    val ratio = (contentLength.toFloat() / MAX_ARTICLE_CONTENT_LENGTH.toFloat()).coerceIn(0f, 1f)

    IgngDetailSheet(
        onDismiss = onDismiss,
        title = "编辑器选项与文档信息",
        scrollable = true,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            IgngTile(soft = true, padding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("正文字数 / 源码容量", style = IgngTheme.type.caption, color = colors.textSecondary)
                    Text(
                        text = "${IgngCoreFormatters.formatNumber(plainLength)} 字 · 预计 $estMinutes 分钟读完",
                        style = IgngTheme.type.meta.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary,
                    )
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(IgngRadius.pill)),
                    color = if (contentLength > MAX_ARTICLE_CONTENT_LENGTH) colors.danger else colors.accent,
                    trackColor = colors.line,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "标题 $titleLength/$MAX_ARTICLE_TITLE_LENGTH · 源码 ${IgngCoreFormatters.formatNumber(contentLength)}/${IgngCoreFormatters.formatNumber(MAX_ARTICLE_CONTENT_LENGTH)} · 格式 ${if (format.equals("html", ignoreCase = true)) "HTML" else "Markdown"}",
                    style = IgngTheme.type.meta,
                    color = colors.textMuted,
                )
            }

            IgngTile(padding = PaddingValues(0.dp)) {
                IgngListRow(
                    title = "立即保存到云端草稿",
                    subtitle = "同步正文与所有元数据到服务器",
                    icon = Icons.Rounded.Save,
                    onClick = {
                        onDismiss()
                        onSaveCloudDraft()
                    },
                    showDivider = true,
                )
                IgngListRow(
                    title = "文章设置",
                    subtitle = "分区、封面、专栏、可见范围与标签",
                    icon = Icons.Rounded.Settings,
                    onClick = {
                        onDismiss()
                        onOpenSettings()
                    },
                    showDivider = true,
                )
                IgngListRow(
                    title = if (isSourceMode) "返回所见即所得画布" else "切换源码模式",
                    subtitle = if (isSourceMode) "切回富文本连续编辑界面" else "直接查看或微调 ${if (format.equals("html", ignoreCase = true)) "HTML" else "Markdown"} 源码",
                    icon = Icons.Rounded.Code,
                    onClick = {
                        onDismiss()
                        onToggleSourceMode()
                    },
                    showDivider = hasExistingPost,
                )
                if (hasExistingPost) {
                    IgngListRow(
                        title = "历史版本",
                        subtitle = "查看并恢复已发布的修订快照",
                        icon = Icons.Rounded.History,
                        onClick = {
                            onDismiss()
                            onOpenVersions()
                        },
                        showDivider = false,
                    )
                }
            }
        }
    }
}

@Composable
internal fun EditorVersionsSheet(
    loading: Boolean,
    error: String?,
    versions: List<PostVersionDto>,
    restoring: Boolean,
    onRestore: (PostVersionDto) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    IgngDetailSheet(
        onDismiss = onDismiss,
        title = "历史版本",
        subtitle = "恢复后将覆盖当前编辑器草稿，需再次发布才生效",
        scrollable = true,
    ) {
        when {
            loading -> IgngLoadingCenter(loading = true)
            !error.isNullOrBlank() -> IgngInfoBanner(title = "加载失败", message = error, tone = IgngTone.DANGER)
            versions.isEmpty() -> Text(
                text = "这篇文章尚无历史发布快照。",
                style = IgngTheme.type.body,
                color = colors.textSecondary,
            )
            else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                versions.forEach { rev ->
                    IgngTile(soft = true, padding = PaddingValues(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "v${rev.revisionNo} · ${rev.title}",
                                    style = IgngTheme.type.bodyMedium,
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = BbsFormatters.fullDateTime(rev.publishedAt),
                                    style = IgngTheme.type.meta,
                                    color = colors.textMuted,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            IgngTagChip(
                                text = if (restoring) "恢复中…" else "恢复到草稿",
                                tone = IgngTone.ACCENT,
                                onClick = { if (!restoring) onRestore(rev) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EditorConflictDialog(
    cloud: CreatorPostDetailDto,
    localTitle: String,
    localContent: String,
    onCopyLocal: () -> Unit,
    onUseCloud: () -> Unit,
    onKeepLocalOverwrite: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    var selectedTab by remember { mutableStateOf(0) }
    val cloudTitle = cloud.draft?.title ?: cloud.title
    val cloudContent = cloud.draft?.content ?: cloud.content

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.tile,
        shape = IgngTheme.radii.lg,
        title = { Text("检测到云端更新（版本冲突）", style = IgngTheme.type.sectionTitle, color = colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "另一台设备或窗口已保存新版本，已暂停自动保存以免误覆盖。",
                    style = IgngTheme.type.caption,
                    color = colors.textSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IgngTagChip(text = "云端版本", selected = selectedTab == 0, onClick = { selectedTab = 0 })
                    IgngTagChip(text = "本机编辑", selected = selectedTab == 1, onClick = { selectedTab = 1 })
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 240.dp)
                        .clip(RoundedCornerShape(IgngRadius.control))
                        .background(colors.tileSoft)
                        .border(IgngStroke.hairline, colors.line, RoundedCornerShape(IgngRadius.control))
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (selectedTab == 0) cloudTitle else localTitle,
                            style = IgngTheme.type.bodyMedium,
                            color = colors.textPrimary,
                        )
                        HorizontalDivider(thickness = IgngStroke.hairline, color = colors.line)
                        Text(
                            text = if (selectedTab == 0) cloudContent else localContent,
                            style = IgngTheme.type.caption.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                            color = colors.textSecondary,
                        )
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IgngTagChip(text = "复制本机全文", onClick = onCopyLocal)
                    IgngTagChip(text = "采用云端版", tone = IgngTone.ACCENT, onClick = onUseCloud)
                }
            }
        },
        confirmButton = {
            IgngButton(
                text = "保留本机并合并保存",
                compact = true,
                onClick = onKeepLocalOverwrite,
            )
        },
        dismissButton = {
            IgngButton(
                text = "取消",
                style = IgngButtonStyle.Secondary,
                compact = true,
                onClick = onDismiss,
            )
        },
    )
}
