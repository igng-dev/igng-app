package net.igng.bbs.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.igng.bbs.common.BbsContinueReadingCard
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.data.ReadingCache
import net.igng.bbs.core.model.*
import net.igng.core.designsystem.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun ReadingHistoryScreen(container: BbsAppContainer, onBack: () -> Unit, onLogin: () -> Unit, onOpenPost: (String, Boolean) -> Unit) {
    val account by container.activeAccount.collectAsState()
    key(account?.userId) { HistoryContent(container, account?.userId, onBack, onLogin, onOpenPost) }
}

private fun groupLabel(ms: Long): String {
    val date = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    val days = LocalDate.now().toEpochDay() - date.toEpochDay()
    return when {
        days <= 0 -> "今天"
        days == 1L -> "昨天"
        days < 7 -> "近 7 天"
        else -> "更早"
    }
}

private fun duration(seconds: Int) = when {
    seconds < 60 -> "$seconds 秒"
    seconds < 3600 -> "${seconds / 60} 分钟"
    else -> "${seconds / 3600} 小时 ${seconds / 60 % 60} 分钟"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryContent(container: BbsAppContainer, uid: Long?, onBack: () -> Unit, onLogin: () -> Unit, open: (String, Boolean) -> Unit) {
    val repo = container.reading
    val colors = IgngTheme.colors
    val scope = rememberCoroutineScope()
    val cache by remember { repo.cache(uid) }.collectAsState(ReadingCache())
    val legacy by remember { container.settingsRepository.readingHistory(uid) }.collectAsState(emptyList())
    val guests by remember { repo.cache(null) }.collectAsState(ReadingCache())
    val oldGuests by remember { container.settingsRepository.readingHistory(null) }.collectAsState(emptyList())
    val imports = if (legacy.isNotEmpty()) legacy else (guests.entries + oldGuests).distinctBy { it.postId }
    var query by remember { mutableStateOf("") }
    var search by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("all") }
    var edit by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf<ReadingOp?>(null) }
    var showImport by remember { mutableStateOf(true) }
    var rerun by remember { mutableIntStateOf(0) }
    var month by remember { mutableStateOf(YearMonth.now(ZoneOffset.UTC)) }
    var calendar by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf<ReadingPage?>(null) }
    var rows by remember { mutableStateOf<List<LocalReadingHistoryEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf<LocalReadingHistoryEntry?>(null) }
    var undoJob by remember { mutableStateOf<Job?>(null) }
    var paging by remember { mutableStateOf<Job?>(null) }
    val local = uid == null || page == null
    val removed = cache.queue.filter { it.op.action == "remove" }.map { it.op.postId }.toSet()
    val visible = (if (local) (cache.entries + if (uid == null) legacy else emptyList()).distinctBy { it.postId } else rows)
        .filter { it.postId != undo?.postId && it.postId !in removed && it.title.contains(query.trim(), true) &&
            (status == "all" || it.completed == (status == "completed")) }
    val featured = visible.firstOrNull { !it.completed && it.progressRatio > 0 && !edit && !search && status == "all" }
    fun toggle(id: String) { selected = if (id in selected) selected - id else selected + id }
    fun remove(items: List<LocalReadingHistoryEntry>) {
        container.appScope.launch {
            repo.remove(uid, items)
            repo.refresh(uid)
        }
        rows = rows.filterNot { it in items }
        selected = emptySet()
    }
    fun delayRemove(item: LocalReadingHistoryEntry) {
        undo?.let { remove(listOf(it)) }
        undoJob?.cancel()
        undo = item
        undoJob = scope.launch { delay(5000); remove(listOf(item)); undo = null }
    }
    DisposableEffect(Unit) { onDispose { undo?.let { remove(listOf(it)) } } }
    LifecycleResumeEffect(uid) {
        rerun++
        onPauseOrDispose { }
    }
    LaunchedEffect(rerun) { if (uid != null) repo.synchronize(uid) }
    LaunchedEffect(query, status, month, cache.syncedAt, rerun) {
        paging?.cancel()
        more = false
        selected = emptySet()
        if (uid == null) return@LaunchedEffect
        loading = true
        if (query.isNotBlank()) delay(300)
        val loaded = repo.page(uid, status, query.trim(), month = month.toString())
        page = loaded
        rows = loaded?.items?.mapNotNull { it.local() }.orEmpty()
        loading = false
    }
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding().navigationBarsPadding()) {
        IgngTopBar(title = "阅读记录", onBack = onBack, actions = {
            IconButton(onClick = { search = !search; query = "" }) {
                Icon(Icons.Rounded.Search, "搜索标题", tint = colors.textPrimary)
            }
            IgngTagChip(if (edit) "完成" else "管理", onClick = { edit = !edit; selected = emptySet() })
        })
        if (search) IgngTextField(query, { query = it.take(80) }, "", Modifier.padding(horizontal = 16.dp), "搜索读过的帖子标题")
        IgngPullToRefreshBox(loading, { rerun++ }, Modifier.weight(1f)) {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    val sync = when {
                        cache.paused && cache.offline -> "已在本机暂停，联网后同步"
                        cache.paused -> "已暂停记录，恢复后只记录新的阅读"
                        uid == null -> "仅保存在本机"
                        cache.offline || (!loading && page == null) -> if (cache.syncedAt == 0L) "同步失败，当前仅显示缓存"
                            else "仅显示缓存 · 上次同步 " + Instant.ofEpochMilli(cache.syncedAt)
                                .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                        cache.queue.isNotEmpty() || loading -> "正在同步"
                        else -> "已同步至云端"
                    }
                    IgngSectionHeader(sync, actionLabel = if (uid == null) "登录同步" else "刷新",
                        onAction = { if (uid == null) onLogin() else rerun++ })
                    (error ?: cache.message)?.let { Text(it, color = colors.danger) }
                    page?.let { p ->
                        TextButton(onClick = { calendar = !calendar }) {
                            Text("近 7 天 · 阅读 ${duration(p.seconds)} · 读完 ${p.completed} 次  ${if (calendar) "收起" else "日历"}", color = colors.accent)
                        }
                        if (calendar) ReadingCalendar(month, p.daily) { month = it }
                    }
                }
                if (uid != null && !cache.paused && imports.isNotEmpty() && (showImport || edit)) item {
                    IgngTile(padding = PaddingValues(14.dp)) {
                        Text(if (legacy.isNotEmpty()) "本账号有 ${imports.size} 条旧版记录" else "本机有 ${imports.size} 条访客记录", color = colors.textPrimary)
                        Row {
                            TextButton(onClick = { confirm = ReadingOp("import") }) { Text("合并到当前账号") }
                            if (!edit) TextButton(onClick = { showImport = false }) { Text("暂不合并") }
                        }
                    }
                }
                if (uid != null) items(cache.conflicts, key = { "conflict_" + it.local.postId }) { c ->
                    IgngTile(padding = PaddingValues(14.dp)) {
                        Text(c.local.title, color = colors.textPrimary)
                        Text("其他设备更新了这篇文章的进度", color = colors.textSecondary)
                        Row {
                            for (keep in listOf(false, true)) TextButton(onClick = {
                                scope.launch { repo.resolve(uid, c, keep); rerun++ }
                            }) { Text(if (keep) "用本机 ${(c.local.progressRatio * 100).roundToInt()}%" else "用云端 ${c.remote.percent}%") }
                        }
                    }
                }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((id, name) in listOf("all" to "全部", "unfinished" to "未读完", "completed" to "已读完")) {
                            IgngTagChip(name, selected = status == id, onClick = { status = id })
                        }
                    }
                }
                if (edit || cache.paused) item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IgngTagChip(if (cache.paused) "恢复记录" else "暂停记录", onClick = {
                            scope.launch {
                                error = if (repo.control(uid, ReadingOp(if (cache.paused) "resume" else "pause"))) null else "操作未生效，请联网刷新"
                                rerun++
                            }
                        })
                        if (edit) {
                            if (uid != null) IgngTagChip("按日期清理", onClick = { confirm = ReadingOp("range") })
                            IgngTagChip("清空全部", tone = IgngTone.DANGER, onClick = { confirm = ReadingOp("clear") })
                            if (visible.isNotEmpty()) IgngTagChip(if (selected.size == visible.size) "取消全选" else "全选已加载", onClick = {
                                selected = if (selected.size == visible.size) emptySet() else visible.map { it.postId }.toSet()
                            })
                        }
                    }
                }
                featured?.let { row -> item { BbsContinueReadingCard(row, { open(row.postId, true) }) } }
                if (!loading && visible.isEmpty()) item {
                    if (query.isBlank() && status == "all") IgngEmptyTile("暂无阅读记录", "读过的帖子会出现在这里。")
                    else IgngSecondaryButton("没有匹配的记录 · 清除筛选", onClick = { query = ""; status = "all" })
                }
                visible.filterNot { it == featured }.groupBy { groupLabel(it.visitedAtEpochMs) }.forEach { (label, group) ->
                    item { IgngSectionHeader(label) }
                    items(group, key = { it.postId }) { entry ->
                        HistoryItem(entry, edit, entry.postId in selected, onSelect = { edit = true; toggle(entry.postId) },
                            onNext = { open(it, true) }, onOpen = { open(entry.postId, it) }, onRemove = { delayRemove(entry) })
                    }
                }
                val cursor = page?.cursor
                if (uid != null && cursor != null && !loading) item {
                    IgngSecondaryButton(if (more) "加载中…" else "加载更多", onClick = {
                        if (!more) paging = scope.launch {
                            more = true
                            val next = repo.page(uid, status, query.trim(), cursor, month.toString())
                            if (next != null) {
                                rows = (rows + next.items.mapNotNull { it.local() }).distinctBy { it.postId }
                                page = next
                            } else error = "加载失败，请重试"
                            more = false
                        }
                    })
                }
            }
        }
        if (edit && selected.isNotEmpty()) IgngPrimaryButton("移除所选（${selected.size}）", onClick = { confirm = ReadingOp("remove") })
        undo?.let {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("已移除 1 条记录", Modifier.weight(1f), color = colors.textPrimary)
                TextButton(onClick = { undoJob?.cancel(); undo = null }) { Text("撤销") }
            }
        }
    }

    confirm?.let { op ->
        if (op.action == "range" && op.from == null) {
            DateRangeDialog(onDismiss = { confirm = null }) { start, end ->
                confirm = op.copy(from = start, until = end)
            }
        } else {
            val importing = op.action == "import"
            val all = op.action == "clear"
            IgngConfirmDialog(
                title = when (op.action) {
                    "import" -> "合并到当前账号？"
                    "range" -> "移除所选日期内的记录？"
                    "clear" -> "清空全部阅读记录？"
                    else -> "移除所选的 ${selected.size} 条记录？"
                },
                message = when {
                    importing -> "仅补充缺失的阅读位置，不增加时长。确认这些记录属于你。"
                    uid == null -> "仅移除本机记录和续读位置。"
                    else -> "将移除此账号所有设备的记录与续读位置，保留收藏和汇总统计。" + if (all) "包括筛选外的全部记录。" else ""
                },
                confirmLabel = if (importing) "合并" else "移除", danger = !importing,
                onDismiss = { confirm = null },
                onConfirm = {
                    confirm = null
                    if (op.action == "remove") remove(visible.filter { it.postId in selected })
                    else scope.launch {
                        val ok = if (importing && uid != null) repo.merge(uid, uid.takeIf { legacy.isNotEmpty() }, imports)
                            else repo.control(uid, op)
                        error = if (ok) null else "操作未完成，请联网刷新后重试"
                        rerun++
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryItem(entry: LocalReadingHistoryEntry, edit: Boolean, checked: Boolean,
    onSelect: () -> Unit, onNext: (String) -> Unit, onOpen: (Boolean) -> Unit, onRemove: () -> Unit) {
    val colors = IgngTheme.colors
    val percent = (entry.progressRatio * 100).roundToInt()
    val status = when {
        entry.completed && percent in 1..94 -> "重读至 $percent%"
        entry.completed -> "已读完"
        percent >= 100 -> "已到文末"
        percent > 0 -> "读到 $percent%"
        else -> "浏览过"
    }
    val date = Instant.ofEpochMilli(entry.visitedAtEpochMs).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    var menu by remember { mutableStateOf(false) }
    val swipe = rememberSwipeToDismissBoxState()
    LaunchedEffect(swipe.currentValue) {
        if (swipe.currentValue == SwipeToDismissBoxValue.EndToStart) { onRemove(); swipe.reset() }
    }
    SwipeToDismissBox(state = swipe, enableDismissFromStartToEnd = false, enableDismissFromEndToStart = !edit,
        backgroundContent = { Box(Modifier.fillMaxSize().background(colors.dangerBg), contentAlignment = Alignment.CenterEnd) {
            Text("移除  ", color = colors.danger)
        } }) {
        IgngTile(modifier = Modifier.fillMaxWidth().combinedClickable(
            onClick = { if (edit) onSelect() else onOpen(!entry.completed && percent > 0) }, onLongClick = onSelect),
            padding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(entry.title, style = IgngTheme.type.bodyMedium, color = colors.textPrimary, maxLines = 2)
                    Text(listOfNotNull(entry.authorName, entry.categoryName, entry.series).joinToString(" · "), style = IgngTheme.type.meta, color = colors.textSecondary)
                    Text("$date · $status", style = IgngTheme.type.meta, color = colors.accent)
                }
                if (edit) Checkbox(checked, { onSelect() })
                else Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreHoriz, "更多操作", tint = colors.textSecondary) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("从头阅读") }, { menu = false; onOpen(false) })
                        DropdownMenuItem({ Text("移除记录") }, { menu = false; onRemove() })
                    }
                }
            }
            if (entry.completed && !edit) entry.nextPost?.let { next ->
                TextButton(onClick = { onNext(next.id) }) { Text("下一篇 · " + next.title, maxLines = 1, color = colors.accent) }
            }
            if (!entry.completed && percent > 0) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { entry.progressRatio }, Modifier.fillMaxWidth(), color = colors.accent)
            }
        }
    }
}
