package net.igng.bbs.feature.creator

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Publish
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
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
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngGroupedSection
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngInfoBanner
import net.igng.core.designsystem.IgngListRow
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngPrimaryButton
import net.igng.core.designsystem.IgngRadius
import net.igng.core.designsystem.IgngSecondaryButton
import net.igng.core.designsystem.IgngSegmentedTabs
import net.igng.core.designsystem.IgngStroke
import net.igng.core.designsystem.IgngSwitchRow
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone
import net.igng.core.model.IgngCoreFormatters

private enum class EditorPublishTiming(val schedule: Boolean, val label: String) {
    IMMEDIATE(false, "立即送审"),
    SCHEDULED(true, "定时发布"),
}

private enum class ConflictVersionTab(val label: String) {
    CLOUD("云端版本"),
    LOCAL("本机编辑"),
}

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
    authorLimited: Boolean,
    onAuthorLimitedChange: (Boolean) -> Unit,
    privateUploads: Boolean,
    onPrivateUploadsChange: (Boolean) -> Unit,
    limitedUploads: Boolean,
    onLimitedUploadsChange: (Boolean) -> Unit,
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
    onPickCoverFromLibrary: (() -> Unit)? = null,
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
        onDismiss = { if (!busy) onDismiss() },
        title = "文章设置",
        subtitle = "配置展示封面、分区归属、可见范围与标签摘要",
        scrollable = true,
        footer = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                IgngSecondaryButton(
                    text = "保存草稿",
                    icon = Icons.Rounded.Save,
                    enabled = !busy,
                    onClick = onSaveDraft,
                    modifier = Modifier.weight(1f),
                )
                if (canPublish) {
                    IgngPrimaryButton(
                        text = "去发布",
                        icon = Icons.Rounded.Publish,
                        enabled = !busy,
                        onClick = onProceedToPublish,
                        modifier = Modifier.weight(1.2f),
                    )
                }
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Section 1: Display Info (Cover + Summary)
            CreatorFormGroupCard(title = "展示信息") {
                if (isOwner) {
                    CreatorFieldBlock(label = "文章封面") {
                        CreatorCoverPickerField(
                            coverMediaId = coverMediaId,
                            previewUrl = endpoints.resolveMediaIdPreviewUrl(coverMediaId, currentPostId),
                            onPickFromMediaLibrary = { onPickCoverFromLibrary?.invoke() ?: onPickCover() },
                            onUploadFromGallery = onPickCover,
                            onRemoveCover = onRemoveCover,
                            uploading = uploadingCover,
                        )
                    }
                }
                CreatorFieldBlock(label = "文章摘要", hint = "选填，展示在信息流与阅读页顶部") {
                    OutlinedTextField(
                        value = summary,
                        onValueChange = onSummaryChange,
                        placeholder = { Text("简明概括文章核心内容…", style = IgngTheme.type.body) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Section 2: Categorization & Organization
            CreatorFormGroupCard(title = "分类与归属") {
                if (isOwner) {
                    CreatorFieldBlock(label = "所属分区") {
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
                    }
                }

                CreatorFieldBlock(label = "文章标签", hint = "逗号分隔，最多 32 个") {
                    OutlinedTextField(
                        value = tagsInput,
                        onValueChange = onTagsInputChange,
                        placeholder = { Text("例如：教程, Kotlin, 笔记", style = IgngTheme.type.body) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (suggestedTags.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        ArticleSuggestions(suggestedTags, tagsInput, onTagsInputChange)
                    }
                }

                if (isOwner && myColumns.isNotEmpty()) {
                    CreatorFieldBlock(label = "投稿到专栏（可选）") {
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
                }
            }

            // Section 3: Permissions & Interaction
            CreatorFormGroupCard(title = "新上传的图片和封面", subtitle = "只作用于接下来的上传，不修改图库已有文件") {
                MediaAccessSwitches(privateUploads, onPrivateUploadsChange, limitedUploads, onLimitedUploadsChange)
            }
            if (isOwner) {
                CreatorFormGroupCard(
                    title = "权限与互动",
                    subtitle = "可见范围、评论开关与专栏归属将在保存草稿或发布后生效",
                ) {
                    CreatorFieldBlock(label = "可见范围") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            BBS_VISIBILITY_OPTIONS.forEach { (k, label) ->
                                IgngTagChip(
                                    text = label,
                                    selected = visibility == k,
                                    onClick = { onSelectVisibility(k) },
                                )
                            }
                        }
                    }

                    IgngHairlineDivider()

                    ArticleWarningSwitch(authorLimited, onAuthorLimitedChange)
                    IgngSwitchRow(
                        title = "允许评论",
                        subtitle = "关闭后读者将无法发表新评论",
                        checked = commentsEnabled,
                        onCheckedChange = onCommentsEnabledChange,
                    )

                    IgngHairlineDivider()

                    CreatorFieldBlock(label = "转载与版权声明", hint = "${copyright.length} / 160") {
                        OutlinedTextField(
                            value = copyright,
                            onValueChange = { onCopyrightChange(it.take(160)) },
                            placeholder = { Text("例如：转载请注明出处（选填）", style = IgngTheme.type.body) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // Locked document format indicator aligned with desktop EditorClient.js
            CreatorFormGroupCard(title = "文档格式") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("文章排版格式", style = IgngTheme.type.bodyMedium, color = colors.textSecondary)
                    Text(
                        text = if (format.equals("html", ignoreCase = true)) "HTML（已锁定）" else "Markdown（已锁定）",
                        style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary,
                    )
                }
                if (isExistingPost) {
                    Text(
                        text = "正文排版格式与网页端共用，创建后锁定不可更改。",
                        style = IgngTheme.type.meta,
                        color = colors.textMuted,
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
    authorLimited: Boolean,
    onAuthorLimitedChange: (Boolean) -> Unit,
    privateArticle: Boolean,
    allowLateRelease: Boolean,
    onAllowLateReleaseChange: (Boolean) -> Unit,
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
        onDismiss = { if (!busy) onDismiss() },
        title = if (planVersion != null) "替换定时发布" else "发布确认",
        subtitle = "核对文章摘要、发布时机与 AI 辅助选项",
        scrollable = true,
        footer = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                IgngSecondaryButton(
                    text = "存为草稿",
                    icon = Icons.Rounded.Save,
                    enabled = !busy,
                    onClick = onSaveDraft,
                    modifier = Modifier.weight(1f),
                )
                IgngPrimaryButton(
                    text = if (busy) "提交中…" else if (schedule) "确认定时" else "提交发布",
                    icon = Icons.Rounded.Publish,
                    enabled = !busy && !isOverLimit,
                    loading = busy,
                    onClick = onSubmitPublish,
                    modifier = Modifier.weight(1.2f),
                )
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CreatorFormGroupCard(title = "发布摘要") {
                Text(
                    text = title.ifBlank { "（未填写标题）" },
                    style = IgngTheme.type.cardTitle,
                    color = colors.textPrimary,
                )
                Text(
                    text = buildList {
                        if (categoryName.isNotBlank()) add(categoryName)
                        if (parsedTags.isNotEmpty()) add(parsedTags.take(5).joinToString(" · "))
                        add("$plainLength 字")
                    }.joinToString("  ·  "),
                    style = IgngTheme.type.meta,
                    color = colors.textSecondary,
                )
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

            if (isOwner) {
                CreatorFormGroupCard(title = if (privateArticle) "仅自己可见" else "阅读提醒") {
                    ArticleWarningSwitch(authorLimited, onAuthorLimitedChange)
                }
            }
            if (isOwner && schedulingEnabled) {
                CreatorFormGroupCard(title = "发布时机") {
                    IgngSegmentedTabs(
                        items = EditorPublishTiming.entries,
                        selected = if (schedule) EditorPublishTiming.SCHEDULED else EditorPublishTiming.IMMEDIATE,
                        labelOf = { it.label },
                        onSelect = { onScheduleChange(it.schedule) },
                    )
                    if (schedule) {
                        PlanPicker(scheduleTime, onScheduleTimeChange)
                        LateReleaseSwitch(allowLateRelease, onAllowLateReleaseChange)
                    }
                    if (planVersion != null) {
                        IgngInfoBanner(
                            title = "定时版本提示",
                            message = "确认后会替换原定时计划；仅保存草稿不会改变定时版本。",
                            tone = IgngTone.WARNING,
                        )
                    }
                }
            }

            if (!authorLimited && !privateArticle) CreatorFormGroupCard(title = "AI 辅助选项") {
                IgngSwitchRow(
                    title = "请求 AI 建议摘要",
                    subtitle = "提交后异步生成推荐摘要，可在文章设置中采用",
                    checked = requestSummary,
                    onCheckedChange = onRequestSummaryChange,
                )
                IgngHairlineDivider()
                IgngSwitchRow(
                    title = "发布时请求 AI 推荐标签",
                    subtitle = "结合正文内容推荐补充标签",
                    checked = requestTags,
                    onCheckedChange = onRequestTagsChange,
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
        footer = {
            IgngSecondaryButton(
                text = "关闭",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            IgngTile(modifier = Modifier.fillMaxWidth(), soft = true, padding = PaddingValues(14.dp)) {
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

            IgngGroupedSection {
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
        onDismiss = { if (!restoring) onDismiss() },
        title = "历史版本",
        subtitle = "恢复后将覆盖当前编辑器草稿，需再次发布才生效",
        scrollable = true,
        footer = {
            IgngSecondaryButton(
                text = "关闭",
                enabled = !restoring,
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        when {
            loading -> IgngLoadingCenter(loading = true)
            !error.isNullOrBlank() -> IgngInfoBanner(title = "加载失败", message = error, tone = IgngTone.DANGER)
            versions.isEmpty() -> IgngEmptyTile(
                title = "尚无历史发布快照",
                subtitle = "文章正式发布后，每次发布更新都会在此保留可恢复的版本。",
            )
            else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                versions.forEach { rev ->
                    IgngTile(modifier = Modifier.fillMaxWidth(), soft = true, padding = PaddingValues(12.dp)) {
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
                            IgngButton(
                                text = if (restoring) "恢复中…" else "恢复到草稿",
                                style = IgngButtonStyle.Primary,
                                compact = true,
                                enabled = !restoring,
                                loading = restoring,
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
    var selectedTab by remember { mutableStateOf(ConflictVersionTab.CLOUD) }
    val cloudTitle = cloud.draft?.title ?: cloud.title
    val cloudContent = cloud.draft?.content ?: cloud.content

    IgngDetailSheet(
        onDismiss = onDismiss,
        title = "检测到云端更新（版本冲突）",
        subtitle = "另一台设备或窗口已保存新版本，已暂停自动保存以免误覆盖",
        scrollable = true,
        footer = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IgngSecondaryButton(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                IgngPrimaryButton(
                    text = "保留本机并合并保存",
                    onClick = onKeepLocalOverwrite,
                    modifier = Modifier.weight(1.4f),
                )
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            IgngSegmentedTabs(
                items = ConflictVersionTab.entries,
                selected = selectedTab,
                labelOf = { it.label },
                onSelect = { selectedTab = it },
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 260.dp)
                    .clip(RoundedCornerShape(IgngRadius.control))
                    .background(colors.tileSoft)
                    .border(IgngStroke.hairline, colors.line, RoundedCornerShape(IgngRadius.control))
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (selectedTab == ConflictVersionTab.CLOUD) cloudTitle else localTitle,
                        style = IgngTheme.type.bodyMedium,
                        color = colors.textPrimary,
                    )
                    HorizontalDivider(thickness = IgngStroke.hairline, color = colors.line)
                    Text(
                        text = if (selectedTab == ConflictVersionTab.CLOUD) cloudContent else localContent,
                        style = IgngTheme.type.caption.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                        color = colors.textSecondary,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IgngButton(
                    text = "复制本机全文",
                    icon = Icons.Rounded.ContentCopy,
                    style = IgngButtonStyle.Secondary,
                    compact = true,
                    onClick = onCopyLocal,
                    modifier = Modifier.weight(1f),
                )
                IgngButton(
                    text = "采用云端版本",
                    icon = Icons.Rounded.Restore,
                    style = IgngButtonStyle.Secondary,
                    compact = true,
                    onClick = onUseCloud,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun ArticleWarningSwitch(checked: Boolean, change: (Boolean) -> Unit) {
    IgngSwitchRow(
        title = "限制查看本文",
        subtitle = "跳过本文审核，打开前会有提醒。仅自己可见时也会提醒，不改变已上传图片。",
        checked = checked,
        onCheckedChange = change,
    )
}

@Composable
internal fun LateReleaseSwitch(checked: Boolean, change: (Boolean) -> Unit) {
    IgngSwitchRow(
        title = "允许最多延后 15 分钟发布",
        subtitle = "需要先审核时，等到结论再发。关闭后若错过指定时间，需要重新排期。",
        checked = checked,
        onCheckedChange = change,
    )
}

@Composable
internal fun MediaAccessSwitches(
    privateFile: Boolean, changePrivacy: (Boolean) -> Unit,
    authorLimited: Boolean, changeLimited: (Boolean) -> Unit,
) {
    IgngSwitchRow(
        title = "图片仅自己可见",
        subtitle = "引用到公开内容时，其他人也无法看到私密图片。",
        checked = privateFile,
        onCheckedChange = changePrivacy,
    )
    IgngSwitchRow(
        title = "图片限制查看",
        subtitle = "跳过图片审核，单独打开前会有提醒，自己也需要确认。",
        checked = authorLimited,
        onCheckedChange = changeLimited,
    )
}
