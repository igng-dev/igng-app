package net.igng.bbs.feature.creator

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.igng.core.designsystem.IgngThumbnailImage
import kotlinx.coroutines.launch
import net.igng.bbs.core.data.ArticleAction
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTone
import net.igng.bbs.core.model.*
import net.igng.core.network.ApiResult

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    var media by remember { mutableStateOf<List<CreatorMediaFileDto>>(emptyList()) }
    var columns by remember { mutableStateOf<List<ColumnSummaryDto>>(emptyList()) }
    var series by remember { mutableStateOf<List<SeriesSummaryDto>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var tagMode by remember { mutableStateOf(if (mode == "batch") "append" else "replace") }
    var summary by remember { mutableStateOf("") }
    var cover by remember { mutableStateOf("") }
    var copyright by remember { mutableStateOf("") }
    var comments by remember { mutableStateOf(true) }
    var visibility by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf<String?>(null) }
    var column by remember { mutableStateOf<String?>(null) }
    var seriesId by remember { mutableStateOf<String?>(null) }
    var order by remember { mutableStateOf("1") }
    var removeSeries by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf(false) }
    var time by remember { mutableStateOf(parsePlan(single?.scheduledAt) ?: defaultTime()) }
    val batch = mode == "batch"
    val names =
        mapOf(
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
            "submit" to "提交更新审核",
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
        visibility = p.visibility
        comments = p.commentsEnabled
        cover = (if (draft?.categoryId != null) draft.coverMediaId else p.coverMediaId).orEmpty()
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
        val changes = action in listOf("save", "organize", "submit")
        val content = action == "save" || action == "submit"
        val parsed =
            tags
                .split(',', '，', '、')
                .map { it.trim().removePrefix("#") }
                .filter { it.isNotBlank() }
                .distinct()
        if (changes && parsed.size > 32) {
            error = "最多 32 个标签"
            return
        }
        if (
            batch &&
                action == "organize" &&
                category == null &&
                column == null &&
                visibility == null &&
                tags.isBlank() &&
                seriesId == null
        ) {
            error = "请选择要修改的项目"
            return
        }
        if (seriesId != null && (order.toIntOrNull() ?: 0) < 1) {
            error = "请输入有效序号"
            return
        }
        busy = true
        scope.launch {
            var count = 0
            try {
                for (p in targets) {
                    val request =
                        ArticleAction(
                            action,
                            detail?.workspaceVersion ?: p.workspaceVersion,
                            replaceVersion =
                                if (action == "schedule" || action == "submit") detail?.scheduleVersion ?: p.scheduleVersion
                                else null,
                            scheduledAt =
                                if (action == "schedule" || action == "reschedule") time.asUtc()
                                else null,
                            confirm = action == "purge",
                            collaboratorId = collaborator?.id,
                            canPublish = collaborator?.canPublish?.not(),
                            title = if (content) title else null,
                            summary = if (content) summary else null,
                            categoryId = if (changes) category else null,
                            columnId = if (changes) column else null,
                            seriesId = seriesId,
                            seriesOrder = if (seriesId != null) order.toIntOrNull() else null,
                            removeSeries = removeSeries,
                            visibility = if (changes) visibility else null,
                            commentsEnabled = if (content) comments else null,
                            tags = if (changes && (!batch || tags.isNotBlank())) parsed else null,
                            tagMode = tagMode,
                            coverMediaId = if (content) cover else null,
                            copyright = if (content) copyright else null,
                        )
                    when (val result = repo.articleAction(p.id, request)) {
                        is ApiResult.Success -> count++
                        is ApiResult.Failure -> {
                            if (count > 0) done("已完成 " + count + " 篇，其余未完成。" + result.error.message)
                            else error = result.error.message
                            return@launch
                        }
                    }
                }
                done(names[action] + "成功 · " + count + " 篇")
            } finally {
                busy = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = { if (!busy) close() }, containerColor = colors.tile) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(18.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                when (mode) {
                    "settings" -> "文章设置"
                    "batch" -> "批量设置"
                    "plan" -> "定时计划"
                    else -> names[mode].orEmpty()
                },
                style = IgngTheme.type.subpageTitle,
                color = colors.textPrimary,
            )
            Text(single?.title ?: "已选 " + targets.size + " 篇", color = colors.textSecondary)
            when (mode) {
                "settings",
                "batch" ->
                    if (batch || detail != null) {
                        if (!batch && single?.status == 0) {
                            IgngTagChip(
                                "仅调整线上归属和标签，保留正文草稿",
                                selected = live,
                                onClick = { detail?.let { populate(it, !live) } },
                            )
                        }
                        if (!live && !batch)
                            OutlinedTextField(
                                title,
                                { title = it },
                                label = { Text("标题") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        Text("分类", color = colors.textSecondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            bootstrap?.categories.orEmpty().forEach { c ->
                                IgngTagChip(
                                    c.name,
                                    selected = category == c.id,
                                    onClick = { category = c.id },
                                )
                            }
                        }
                        if (batch)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                mapOf("append" to "追加", "remove" to "移除", "replace" to "替换")
                                    .forEach { (id, label) ->
                                        IgngTagChip(
                                            label,
                                            selected = tagMode == id,
                                            onClick = { tagMode = id },
                                        )
                                    }
                            }
                        OutlinedTextField(
                            tags,
                            { tags = it },
                            label = { Text("标签 · 用逗号分隔") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        ArticleSuggestions(detail?.suggestedTags.orEmpty(), tags) { tags = it }
                        Text("可见范围、评论、专栏和系列随保存立即生效。", color = colors.textSecondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            mapOf(
                                    "public" to "公开",
                                    "private" to "仅自己",
                                    "followers" to "粉丝",
                                    "following" to "我关注的人",
                                )
                                .forEach { (id, label) ->
                                    IgngTagChip(
                                        label,
                                        selected = visibility == id,
                                        onClick = { visibility = id },
                                    )
                                }
                        }
                        Text("专栏", color = colors.textSecondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IgngTagChip("无专栏", selected = column == "", onClick = { column = "" })
                            columns.forEach { c ->
                                IgngTagChip(
                                    c.name,
                                    selected = column == c.id,
                                    onClick = { column = c.id },
                                )
                            }
                        }
                        if (series.isNotEmpty()) {
                            Text("编辑系列", color = colors.textSecondary)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                series.forEach { c ->
                                    IgngTagChip(
                                        c.name,
                                        selected = seriesId == c.id,
                                        onClick = {
                                            seriesId = if (seriesId == c.id) null else c.id
                                        },
                                    )
                                }
                            }
                            if (seriesId != null) {
                                OutlinedTextField(order, { order = it }, label = { Text("系列顺序") })
                                IgngTagChip(
                                    "移出系列",
                                    selected = removeSeries,
                                    onClick = { removeSeries = !removeSeries },
                                )
                            }
                        }
                        if (!batch && !live) {
                            OutlinedTextField(
                                summary,
                                { summary = it },
                                label = { Text("文章摘要") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            detail?.suggestedSummary?.let { suggestion ->
                                Text(suggestion, color = colors.textSecondary)
                                IgngTagChip("采用摘要建议", onClick = { summary = suggestion })
                            }
                            OutlinedTextField(
                                copyright,
                                { copyright = it.take(160) },
                                label = { Text("转载声明") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            IgngTagChip(
                                if (comments) "允许评论" else "已关闭评论",
                                selected = comments,
                                onClick = { comments = !comments },
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                IgngTagChip(
                                    "从媒体库选封面",
                                    onClick = {
                                        scope.launch {
                                            when (val r = repo.listMedia()) {
                                                is ApiResult.Success -> media = r.data.data
                                                is ApiResult.Failure -> error = r.error.message
                                            }
                                        }
                                    },
                                )
                                if (cover.isNotBlank())
                                    IgngTagChip("移除封面", onClick = { cover = "" })
                            }
                            media.forEach { file ->
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    IgngThumbnailImage(container.endpoints.resolveMediaUrl(file.url), "封面", Modifier.size(54.dp))
                                    IgngTagChip(
                                        file.originalName ?: "选择图片",
                                        selected = cover == file.id,
                                        onClick = { cover = file.id },
                                    )
                                }
                            }
                            detail
                                ?.collaborators
                                ?.filter { it.permission == "edit" }
                                ?.forEach { c ->
                                    IgngTagChip(
                                        (c.user?.nickname ?: c.roleTitle) +
                                            if (c.canPublish) " · 取消发布权限" else " · 允许提交更新",
                                        onClick = { run("permission", c) },
                                    )
                                }
                        }
                        if (single?.scheduleVersion != null)
                            Text("保存草稿不会修改定时计划。", color = colors.textSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (live || batch) IgngTagChip("应用设置", onClick = { run("organize") })
                            else {
                                IgngTagChip("保存草稿", onClick = { run("save") })
                                if (single?.scheduleVersion == null)
                                    IgngTagChip(
                                        "整篇草稿送审",
                                        tone = IgngTone.ACCENT,
                                        onClick = { run("submit") },
                                    )
                            }
                        }
                    } else if (error == null) CircularProgressIndicator()
                "plan" -> if (detail == null) {
                    if (error == null) CircularProgressIndicator()
                } else {
                    detail?.scheduled?.let { plan ->
                        var expanded by remember { mutableStateOf(false) }
                        IgngTagChip("查看定时版本 · " + plan.title, onClick = { expanded = !expanded })
                        if (expanded) Text(plan.content, color = colors.textPrimary)
                    }
                    Text(
                        "当前草稿 · " +
                            (detail?.draft?.title ?: detail?.title ?: single?.title.orEmpty()),
                        color = colors.textSecondary,
                    )
                    PlanPicker(time) { time = it }
                    if (single?.scheduleVersion != null) {
                        IgngTagChip("仅修改时间", onClick = { run("reschedule") })
                        IgngTagChip("取消定时并保留草稿", onClick = { run("cancel") })
                    }
                    IgngTagChip(
                        if (single?.scheduleVersion == null) "提交草稿并定时发布" else "用最新草稿替换定时版本",
                        tone = IgngTone.ACCENT,
                        onClick = { run("schedule") },
                    )
                }
                else -> {
                    Text(
                        when (mode) {
                            "trash" -> "将停止展示并取消定时、送审和申诉。30 天内可恢复到草稿。"
                            "purge" -> "将永久清除正文、草稿和历史版本，无法恢复。"
                            "restore" -> "恢复后不会自动发布或恢复原定时计划。"
                            "copy" -> "复制最新草稿，不会发布。"
                            else -> "原链接将停止展示，需重新发布。"
                        },
                        color = colors.textSecondary,
                    )
                    IgngTagChip(
                        names[mode].orEmpty(),
                        tone =
                            if (mode == "restore" || mode == "copy") IgngTone.ACCENT
                            else IgngTone.DANGER,
                        onClick = { run(mode) },
                    )
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = colors.danger) }
            if (!busy) IgngTagChip("关闭", onClick = close)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArticleSuggestions(suggestions: List<String>, raw: String, change: (String) -> Unit) {
    val parts = raw.split(',', '，', '、').map { it.trim() }
    val prefix = parts.lastOrNull().orEmpty()
    val matching = suggestions.filter { it !in parts && it.contains(prefix, ignoreCase = true) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        matching.take(6).forEach { tag ->
            IgngTagChip(
                "+ $tag",
                onClick = {
                    change(
                        (parts.dropLast(1).filter { it.isNotBlank() } + tag).joinToString(", ") +
                            ", "
                    )
                },
            )
        }
    }
}
