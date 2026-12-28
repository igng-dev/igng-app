package net.igng.bbs.feature.creator

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.igng.bbs.core.data.ArticleAction
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.model.BbsFormatters
import net.igng.bbs.core.model.ColumnSummaryDto
import net.igng.bbs.core.model.CreatorPostDetailDto
import net.igng.bbs.core.model.publicationLabel
import net.igng.bbs.core.model.PostCollaboratorDto
import net.igng.bbs.core.model.PostSummaryDto
import net.igng.bbs.core.model.SeriesSummaryDto
import net.igng.core.designsystem.IgngAvatar
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngHairlineDivider
import net.igng.core.designsystem.IgngInfoBanner
import net.igng.core.designsystem.IgngLoadingCenter
import net.igng.core.designsystem.IgngPrimaryButton
import net.igng.core.designsystem.IgngSecondaryButton
import net.igng.core.designsystem.IgngSegmentedTabs
import net.igng.core.designsystem.IgngSwitch
import net.igng.core.designsystem.IgngSwitchRow
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.designsystem.IgngTone
import net.igng.core.network.ApiResult

private enum class SettingsEditScope(val label: String) {
    DRAFT("编辑草稿并设置"),
    LIVE_ONLY("仅改线上归属"),
}

private enum class BatchTagMode(val id: String, val label: String) {
    APPEND("append", "追加"),
    REMOVE("remove", "移除"),
    REPLACE("replace", "替换"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArticleActions(
    container: BbsAppContainer,
    targets: List<PostSummaryDto>,
    mode: String,
    close: () -> Unit,
    done: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val bootstrap by container.bootstrap.collectAsState()
    val single = targets.singleOrNull()
    val repo = container.creatorRepository

    var detail by remember { mutableStateOf<CreatorPostDetailDto?>(null) }
    var columns by remember { mutableStateOf<List<ColumnSummaryDto>>(emptyList()) }
    var series by remember { mutableStateOf<List<SeriesSummaryDto>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    var title by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var tagMode by remember { mutableStateOf(if (mode == "batch") "append" else "replace") }
    var summary by remember { mutableStateOf("") }
    var cover by remember { mutableStateOf("") }
    var coverPreviewUrl by remember { mutableStateOf<String?>(null) }
    var coverWarning by remember { mutableStateOf<net.igng.bbs.core.model.MediaMetaDto?>(null) }
    var showCoverPicker by remember { mutableStateOf(false) }
    var copyright by remember { mutableStateOf("") }
    var comments by remember { mutableStateOf(true) }
    var authorLimited by remember { mutableStateOf<Boolean?>(null) }
    var allowLateRelease by remember { mutableStateOf(false) }
    var visibility by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf<String?>(null) }
    var column by remember { mutableStateOf<String?>(null) }
    var seriesId by remember { mutableStateOf<String?>(null) }
    var order by remember { mutableStateOf("1") }
    var removeSeries by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf(false) }
    var time by remember { mutableStateOf(parsePlan(single?.scheduledAt) ?: defaultTime()) }

    val batch = mode == "batch"
    val names = mapOf(
        "trash" to "移入回收站",
        "restore" to "恢复到草稿",
        "purge" to "永久删除",
        "copy" to "复制为私密草稿",
        "cancel" to "取消定时",
        "unpublish" to "撤回为草稿",
        "save" to "保存草稿",
        "organize" to "应用设置",
        "reschedule" to "修改时间",
        "schedule" to "确认定时",
        "submit" to "发布整篇草稿",
        "permission" to "更新协作权限",
    )

    fun populate(p: CreatorPostDetailDto, original: Boolean) {
        live = original
        val draft = if (original) null else p.draft
        title = draft?.title ?: p.title
        tags = (draft?.tags ?: p.tags).joinToString(", ")
        category = draft?.categoryId ?: p.category?.id
        summary = (draft?.summary ?: p.summary).orEmpty()
        column = p.column?.id.orEmpty()
        visibility = draft?.visibility ?: p.visibility
        authorLimited = draft?.authorLimited ?: p.authorLimited
        allowLateRelease = p.allowLateRelease
        comments = p.commentsEnabled
        val nextCover = (if (draft?.categoryId != null) draft.coverMediaId else p.coverMediaId).orEmpty()
        cover = nextCover
        coverPreviewUrl = container.endpoints.resolveMediaIdPreviewUrl(nextCover, mediaUrls = p.mediaUrls)
        coverWarning = p.mediaMeta[nextCover.removePrefix("med_")]?.takeIf { it.needsConfirmation() }
        copyright = (if (draft?.categoryId != null) draft.copyright else p.copyright).orEmpty()
    }

    LaunchedEffect(mode, single?.id) {
        if ((mode == "settings" || mode == "plan") && single != null) {
            when (val result = repo.getPostDetail(single.id)) {
                is ApiResult.Success -> {
                    detail = result.data
                    populate(result.data, false)
                }
                is ApiResult.Failure -> error = result.error.message
            }
        }
        if (mode == "settings" || batch) {
            val cols = repo.listColumns()
            if (cols is ApiResult.Success) columns = cols.data.data
            val list = repo.listSeries()
            if (list is ApiResult.Success) series = list.data.data
        }
    }

    fun run(action: String, collaborator: PostCollaboratorDto? = null) {
        if (busy) return
        error = null
        val changes = action in listOf("save", "organize", "submit")
        val content = action == "save" || action == "submit"
        val parsed = tags
            .split(',', '，', '、')
            .map { it.trim().removePrefix("#") }
            .filter { it.isNotBlank() }
            .distinct()
        if (changes && parsed.size > 32) {
            error = "标签最多 32 个"
            return
        }
        if (
            batch &&
            action == "organize" &&
            category == null &&
            column == null &&
            visibility == null && authorLimited == null &&
            tags.isBlank() &&
            seriesId == null
        ) {
            error = "请至少选择一项要批量修改的设置"
            return
        }
        if (seriesId != null && !removeSeries && (order.toIntOrNull() ?: 0) < 1) {
            error = "请输入有效的系列序号（至少为 1）"
            return
        }
        busy = true
        scope.launch {
            var count = 0
            var receipt: String? = null
            try {
                for (p in targets) {
                    val request = ArticleAction(
                        action = action,
                        expectedVersion = detail?.workspaceVersion ?: p.workspaceVersion,
                        replaceVersion = if (action in setOf("schedule", "submit", "reschedule", "cancel")) {
                            detail?.scheduleVersion ?: p.scheduleVersion
                        } else {
                            null
                        },
                        scheduledAt = if (action == "schedule" || action == "reschedule") time.asUtc() else null,
                        authorLimited = if (changes || action == "schedule") authorLimited else null,
                        allowLateRelease = if (action == "schedule" || action == "reschedule") allowLateRelease else null,
                        confirm = action == "purge",
                        collaboratorId = collaborator?.id,
                        canPublish = collaborator?.canPublish?.not(),
                        title = if (content) title else null,
                        summary = if (content) summary else null,
                        categoryId = if (changes) category else null,
                        columnId = if (changes) column else null,
                        seriesId = seriesId,
                        seriesOrder = if (seriesId != null && !removeSeries) order.toIntOrNull() else null,
                        removeSeries = if (seriesId != null) removeSeries else false,
                        visibility = if (changes) visibility else null,
                        commentsEnabled = if (content) comments else null,
                        tags = if (changes && (!batch || tags.isNotBlank())) parsed else null,
                        tagMode = tagMode,
                        coverMediaId = if (content) cover else null,
                        copyright = if (content) copyright else null,
                    )
                    when (val result = repo.articleAction(p.id, request)) {
                        is ApiResult.Success -> {
                            if (action == "submit") receipt = result.data.publicationLabel
                            count++
                        }
                        is ApiResult.Failure -> {
                            if (count > 0) done("已完成 $count 篇，其余未完成：${result.error.message}")
                            else error = result.error.message
                            return@launch
                        }
                    }
                }
                done(receipt ?: "${names[action]}成功 · $count 篇")
            } finally {
                busy = false
            }
        }
    }

    val sheetTitle = when (mode) {
        "settings" -> "文章设置"
        "batch" -> "批量设置"
        "plan" -> "定时发布计划"
        else -> names[mode].orEmpty()
    }
    val sheetSubtitle = single?.title ?: "已选择 ${targets.size} 篇文章"
    val isFormReady = when (mode) {
        "settings", "plan" -> detail != null
        else -> true
    }

    IgngDetailSheet(
        onDismiss = { if (!busy) close() },
        title = sheetTitle,
        subtitle = sheetSubtitle,
        scrollable = true,
        footer = {
            if (busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
            }
            error?.let { err ->
                Text(
                    text = err,
                    style = IgngTheme.type.caption,
                    color = colors.danger,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            when (mode) {
                "settings", "batch" -> {
                    if (isFormReady) {
                        if (live || batch) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                IgngSecondaryButton(
                                    text = "取消",
                                    enabled = !busy,
                                    onClick = close,
                                    modifier = Modifier.weight(1f),
                                )
                                IgngPrimaryButton(
                                    text = "应用设置",
                                    enabled = !busy,
                                    loading = busy,
                                    onClick = { run("organize") },
                                    modifier = Modifier.weight(1.4f),
                                )
                            }
                        } else if (single?.scheduleVersion != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                IgngSecondaryButton(
                                    text = "取消",
                                    enabled = !busy,
                                    onClick = close,
                                    modifier = Modifier.weight(1f),
                                )
                                IgngPrimaryButton(
                                    text = "保存草稿",
                                    enabled = !busy,
                                    loading = busy,
                                    onClick = { run("save") },
                                    modifier = Modifier.weight(1.4f),
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                IgngSecondaryButton(
                                    text = "保存草稿",
                                    enabled = !busy,
                                    onClick = { run("save") },
                                    modifier = Modifier.weight(1f),
                                )
                                IgngPrimaryButton(
                                    text = "发布整篇草稿",
                                    enabled = !busy,
                                    loading = busy,
                                    onClick = { run("submit") },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    } else {
                        IgngSecondaryButton(
                            text = "关闭",
                            enabled = !busy,
                            onClick = close,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                "plan" -> {
                    if (isFormReady) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            IgngPrimaryButton(
                                text = if (single?.scheduleVersion == null) "提交草稿并定时发布" else "用最新草稿替换定时版本",
                                enabled = !busy,
                                loading = busy,
                                onClick = { run("schedule") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (single?.scheduleVersion != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    IgngSecondaryButton(
                                        text = "仅修改时间",
                                        enabled = !busy,
                                        onClick = { run("reschedule") },
                                        modifier = Modifier.weight(1f),
                                    )
                                    IgngButton(
                                        text = "取消定时",
                                        style = IgngButtonStyle.Danger,
                                        enabled = !busy,
                                        onClick = { run("cancel") },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            } else {
                                IgngSecondaryButton(
                                    text = "取消",
                                    enabled = !busy,
                                    onClick = close,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    } else {
                        IgngSecondaryButton(
                            text = "关闭",
                            enabled = !busy,
                            onClick = close,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                else -> {
                    val isDestructive = mode != "restore" && mode != "copy"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        IgngSecondaryButton(
                            text = "取消",
                            enabled = !busy,
                            onClick = close,
                            modifier = Modifier.weight(1f),
                        )
                        IgngButton(
                            text = names[mode].orEmpty(),
                            style = if (isDestructive) IgngButtonStyle.Danger else IgngButtonStyle.Primary,
                            enabled = !busy,
                            loading = busy,
                            onClick = { run(mode) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            when (mode) {
                "settings", "batch" -> {
                    if (!isFormReady) {
                        if (error == null) IgngLoadingCenter(loading = true)
                    } else {
                        // Top scope selector for published single articles
                        if (!batch && single?.status == 0) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                IgngSegmentedTabs(
                                    items = SettingsEditScope.entries,
                                    selected = if (live) SettingsEditScope.LIVE_ONLY else SettingsEditScope.DRAFT,
                                    labelOf = { it.label },
                                    onSelect = { next ->
                                        detail?.let { populate(it, original = next == SettingsEditScope.LIVE_ONLY) }
                                    },
                                )
                                Text(
                                    text = if (live) {
                                        "仅调整已发布版本的分类、标签、可见范围、专栏和系列，不会改动未发布草稿。"
                                    } else {
                                        "同时编辑标题、摘要、封面等展示信息；可见范围、评论、专栏和系列随保存立即生效。"
                                    },
                                    style = IgngTheme.type.meta,
                                    color = colors.textMuted,
                                )
                            }
                        }

                        if (single?.scheduleVersion != null) {
                            IgngInfoBanner(
                                title = "存在定时发布计划",
                                message = "当前保存草稿不会修改已排定的定时版本，如需替换请前往「管理定时计划」。",
                                tone = IgngTone.WARNING,
                            )
                        }

                        // Section 1: Display Information (Title, Cover, Summary)
                        if (!batch && !live) {
                            CreatorFormGroupCard(title = "展示信息") {
                                CreatorFieldBlock(label = "文章标题") {
                                    OutlinedTextField(
                                        value = title,
                                        onValueChange = { title = it },
                                        placeholder = { Text("输入文章标题", style = IgngTheme.type.body) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }

                                CreatorFieldBlock(label = "封面图") {
                                    CreatorCoverPickerField(
                                        coverMediaId = cover,
                                        previewUrl = coverPreviewUrl,
                                        onConfirmCover = coverWarning?.let { warning -> {
                                            val url = coverPreviewUrl
                                            if (url != null && container.httpClient.reviewSession.confirm(url, warning.warningChallenge)) {
                                                coverWarning = null
                                            } else {
                                                error = "图片确认已失效，请重新打开设置。"
                                            }
                                        } },
                                        onPickFromMediaLibrary = { showCoverPicker = true },
                                        onRemoveCover = {
                                            cover = ""
                                            coverPreviewUrl = null
                                            coverWarning = null
                                        },
                                    )
                                }

                                CreatorFieldBlock(label = "文章摘要", hint = "展示在信息流与阅读页顶部") {
                                    OutlinedTextField(
                                        value = summary,
                                        onValueChange = { summary = it },
                                        placeholder = { Text("简明概括文章核心内容（选填）", style = IgngTheme.type.body) },
                                        minLines = 2,
                                        maxLines = 4,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    detail?.suggestedSummary?.takeIf { it.isNotBlank() }?.let { suggestion ->
                                        Spacer(Modifier.height(8.dp))
                                        IgngTile(
                                            modifier = Modifier.fillMaxWidth(),
                                            padding = PaddingValues(12.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.AutoAwesome,
                                                    contentDescription = null,
                                                    tint = colors.accent,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                                Text(
                                                    text = "AI 摘要建议",
                                                    style = IgngTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                                                    color = colors.accent,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                IgngButton(
                                                    text = "采用建议",
                                                    style = IgngButtonStyle.Ghost,
                                                    compact = true,
                                                    onClick = { summary = suggestion },
                                                )
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = suggestion,
                                                style = IgngTheme.type.caption,
                                                color = colors.textSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Section 2: Categorization & Organization
                        CreatorFormGroupCard(
                            title = "分类与归属",
                            subtitle = if (batch) "仅填写或点选需要统一修改的项，留空项保持原样" else null,
                        ) {
                            CreatorFieldBlock(label = "所属分类") {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    bootstrap?.categories.orEmpty().forEach { c ->
                                        IgngTagChip(
                                            text = BbsFormatters.categoryDisplayName(c),
                                            selected = category == c.id,
                                            onClick = { category = c.id },
                                        )
                                    }
                                }
                            }

                            CreatorFieldBlock(label = "文章标签", hint = "逗号分隔，最多 32 个") {
                                if (batch) {
                                    IgngSegmentedTabs(
                                        items = BatchTagMode.entries,
                                        selected = BatchTagMode.entries.firstOrNull { it.id == tagMode } ?: BatchTagMode.APPEND,
                                        labelOf = { it.label },
                                        onSelect = { tagMode = it.id },
                                    )
                                    Spacer(Modifier.height(8.dp))
                                }
                                OutlinedTextField(
                                    value = tags,
                                    onValueChange = { tags = it },
                                    placeholder = { Text("例如：教程, Kotlin, 经验分享", style = IgngTheme.type.body) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                val suggested = detail?.suggestedTags.orEmpty()
                                if (suggested.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    ArticleSuggestions(suggested, tags) { tags = it }
                                }
                            }

                            CreatorFieldBlock(label = "投稿专栏") {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    IgngTagChip(
                                        text = "不投专栏",
                                        selected = column == "",
                                        onClick = { column = "" },
                                    )
                                    columns.forEach { c ->
                                        IgngTagChip(
                                            text = c.name,
                                            selected = column == c.id,
                                            onClick = { column = c.id },
                                        )
                                    }
                                }
                            }

                            if (series.isNotEmpty()) {
                                val joinedSeriesIds = detail?.seriesIds.orEmpty().toSet()
                                CreatorFieldBlock(
                                    label = "所属系列",
                                    hint = if (seriesId == null) "点选系列以加入、改序或移出" else null,
                                ) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        series.forEach { c ->
                                            val alreadyIn = c.id in joinedSeriesIds
                                            IgngTagChip(
                                                text = if (alreadyIn) "${c.name} · 已加入" else c.name,
                                                selected = seriesId == c.id,
                                                onClick = {
                                                    if (seriesId == c.id) {
                                                        seriesId = null
                                                        removeSeries = false
                                                    } else {
                                                        seriesId = c.id
                                                        removeSeries = false
                                                    }
                                                },
                                            )
                                        }
                                    }
                                    if (seriesId != null) {
                                        Spacer(Modifier.height(10.dp))
                                        IgngTile(
                                            modifier = Modifier.fillMaxWidth(),
                                            padding = PaddingValues(12.dp),
                                        ) {
                                            IgngSwitchRow(
                                                title = "移出该系列",
                                                subtitle = "开启后将把文章从所选系列中移除",
                                                checked = removeSeries,
                                                onCheckedChange = { removeSeries = it },
                                            )
                                            if (!removeSeries) {
                                                Spacer(Modifier.height(8.dp))
                                                OutlinedTextField(
                                                    value = order,
                                                    onValueChange = { raw ->
                                                        order = raw.filter { it.isDigit() }.take(6)
                                                    },
                                                    label = { Text("系列章节序号（从 1 开始）") },
                                                    singleLine = true,
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Section 3: Visibility, Interaction & Rights
                        CreatorFormGroupCard(
                            title = "权限与互动",
                            subtitle = "可见范围与评论开关随保存立即生效",
                        ) {
                            CreatorFieldBlock(label = "可见范围") {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    BBS_VISIBILITY_OPTIONS.forEach { (id, label) ->
                                        IgngTagChip(
                                            text = label,
                                            selected = visibility == id,
                                            onClick = { visibility = id },
                                        )
                                    }
                                }
                            }

                            if (batch) {
                                CreatorFieldBlock(label = "限制查看") {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(null to "保持原状", true to "自标并跳过审核", false to "撤标并补审").forEach { (value, label) ->
                                            IgngTagChip(text = label, selected = authorLimited == value, onClick = { authorLimited = value })
                                        }
                                    }
                                }
                            } else {
                                ArticleWarningSwitch(authorLimited == true) { authorLimited = it }
                            }
                            if (!batch && !live) {
                                IgngHairlineDivider()
                                IgngSwitchRow(
                                    title = "允许评论",
                                    subtitle = "关闭后读者将无法发表新评论",
                                    checked = comments,
                                    onCheckedChange = { comments = it },
                                )
                                IgngHairlineDivider()
                                CreatorFieldBlock(
                                    label = "转载与版权声明",
                                    hint = "${copyright.length} / 160",
                                ) {
                                    OutlinedTextField(
                                        value = copyright,
                                        onValueChange = { copyright = it.take(160) },
                                        placeholder = { Text("例如：转载请注明出处（选填）", style = IgngTheme.type.body) },
                                        maxLines = 2,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }

                        // Section 4: Collaborator Publish Permissions (when editable collaborators exist)
                        val editableCollabs = if (!batch && !live) {
                            detail?.collaborators?.filter { it.permission == "edit" }.orEmpty()
                        } else {
                            emptyList()
                        }
                        if (editableCollabs.isNotEmpty()) {
                            CreatorFormGroupCard(
                                title = "协作者发布权限",
                                subtitle = "控制具备编辑权限的协作者是否可直接提交更新审核",
                            ) {
                                editableCollabs.forEachIndexed { idx, collab ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        IgngAvatar(
                                            avatarUrl = collab.user?.avatarUrl,
                                            displayName = collab.user?.displayName ?: collab.roleTitle,
                                            size = 34.dp,
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = collab.user?.displayName ?: collab.roleTitle,
                                                style = IgngTheme.type.bodyMedium,
                                                color = colors.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${collab.roleTitle} · ${if (collab.canPublish) "允许提交更新" else "仅可保存草稿"}",
                                                style = IgngTheme.type.meta,
                                                color = colors.textMuted,
                                            )
                                        }
                                        IgngSwitch(
                                            checked = collab.canPublish,
                                            enabled = !busy,
                                            onCheckedChange = { run("permission", collab) },
                                        )
                                    }
                                    if (idx < editableCollabs.lastIndex) {
                                        IgngHairlineDivider()
                                    }
                                }
                            }
                        }
                    }
                }

                "plan" -> {
                    if (!isFormReady) {
                        if (error == null) IgngLoadingCenter(loading = true)
                    } else {
                        ArticleWarningSwitch(authorLimited == true) { authorLimited = it }
                        LateReleaseSwitch(allowLateRelease) { allowLateRelease = it }
                        if (detail?.scheduleVersion != null && authorLimited == true) {
                            IgngSecondaryButton(
                                text = "取消排期，按限制查看立即发布当前草稿",
                                enabled = !busy,
                                onClick = { run("submit") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        detail?.scheduled?.let { plan ->
                            var expanded by remember { mutableStateOf(false) }
                            IgngTile(
                                modifier = Modifier.fillMaxWidth(),
                                soft = true,
                                padding = PaddingValues(14.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(IgngTheme.radii.xs)
                                        .clickable { expanded = !expanded },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("已锁定的定时版本", style = IgngTheme.type.meta, color = colors.accent)
                                        Text(
                                            text = plan.title,
                                            style = IgngTheme.type.bodyMedium,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Icon(
                                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = if (expanded) "收起" else "展开预览",
                                        tint = colors.textSecondary,
                                    )
                                }
                                if (expanded) {
                                    Spacer(Modifier.height(10.dp))
                                    IgngHairlineDivider()
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = plan.content,
                                        style = IgngTheme.type.caption,
                                        color = colors.textSecondary,
                                    )
                                }
                            }
                        }

                        CreatorFormGroupCard(title = "待定时草稿与发布时间") {
                            CreatorFieldBlock(label = "当前草稿标题") {
                                Text(
                                    text = detail?.draft?.title ?: detail?.title ?: single?.title.orEmpty(),
                                    style = IgngTheme.type.bodyMedium,
                                    color = colors.textPrimary,
                                )
                            }
                            IgngHairlineDivider()
                            CreatorFieldBlock(label = "计划发布时刻") {
                                PlanPicker(time) { time = it }
                            }
                        }
                    }
                }

                else -> {
                    IgngInfoBanner(
                        title = when (mode) {
                            "purge" -> "高危操作 · 不可恢复"
                            "trash" -> "移入回收站说明"
                            "restore" -> "恢复到草稿说明"
                            "copy" -> "复制文章说明"
                            else -> "撤回发布说明"
                        },
                        message = when (mode) {
                            "trash" -> "文章将停止公开展示，同时取消定时发布、审核与申诉。移入后 30 天内可在回收站恢复到草稿。"
                            "purge" -> "将永久清除正文、草稿和所有历史发布版本，此操作无法撤销。"
                            "restore" -> "文章将恢复为草稿状态，不会自动公开，也不会恢复原有的定时发布计划。"
                            "copy" -> "将以当前最新草稿内容复制一份全新的私密草稿，不会自动发布。"
                            else -> "原文章链接将停止公开展示并转为草稿，后续需要重新提交发布。"
                        },
                        tone = if (mode == "restore" || mode == "copy") IgngTone.ACCENT else IgngTone.DANGER,
                    )
                }
            }
        }
    }

    if (showCoverPicker) {
        CreatorMediaPickerSheet(
            container = container,
            selectedMediaId = cover,
            onSelect = { file ->
                cover = file.id
                coverPreviewUrl = container.endpoints.resolveMediaUrl(file.url)
                coverWarning = file.previewMeta().takeIf { it.needsConfirmation() }
                showCoverPicker = false
            },
            onDismiss = { showCoverPicker = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArticleSuggestions(suggestions: List<String>, raw: String, change: (String) -> Unit) {
    val parts = raw.split(',', '，', '、').map { it.trim() }
    val prefix = parts.lastOrNull().orEmpty()
    val matching = suggestions.filter { it !in parts && it.contains(prefix, ignoreCase = true) }
    if (matching.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        matching.take(6).forEach { tag ->
            IgngTagChip(
                text = "+ $tag",
                onClick = {
                    change(
                        (parts.dropLast(1).filter { it.isNotBlank() } + tag).joinToString(", ") + ", ",
                    )
                },
            )
        }
    }
}
