package net.igng.mcstatus.feature.ticket

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.igng.core.data.rememberScreenHolder
import net.igng.core.data.runSuspendCatching
import net.igng.core.designsystem.*
import net.igng.mcstatus.common.*
import net.igng.mcstatus.core.data.*
import net.igng.mcstatus.core.model.IgngFormatters

private class TicketListState(initial: TicketQuery) {
    var query by mutableStateOf(initial)
    var search by mutableStateOf(initial.text)
    var rows by mutableStateOf<List<TicketSummaryDto>>(emptyList())
    var total by mutableIntStateOf(0)
    var pages by mutableIntStateOf(0)
    var page by mutableIntStateOf(0)
    var scroll by mutableStateOf(LazyListState())

    fun replace(next: TicketQuery) {
        if (next == query) return
        search = next.text
        query = next
        rows = emptyList()
        total = 0
        pages = 0
        page = 0
        scroll = LazyListState()
    }
}

@Composable
fun TicketsScreen(
    ticketRepository: TicketRepository,
    adminRepository: AdminRepository,
    accountKey: String,
    rememberTab: (String) -> Unit,
    canAdmin: Boolean,
    initial: TicketQuery,
    onBack: () -> Unit,
    onOpenDetail: (Int, Boolean) -> Unit,
    onCreateTicket: () -> Unit,
) {
    val state = rememberScreenHolder("tickets-$accountKey-$canAdmin") { TicketListState(initial) }
    val q = state.query
    var filtering by remember { mutableStateOf(false) }
    var refreshing by remember(q) { mutableStateOf(true) }
    var loading by remember(q) { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var more by remember(q) { mutableIntStateOf(0) }
    var problem by remember(q) { mutableStateOf<String?>(null) }

    // Reconcile loaded pages after a mutation so a moved row cannot leave a hole on another page.
    LaunchedEffect(state, q, refresh, more) {
        val append = more > state.page
        val first = if (append) state.page + 1 else 1
        val last = if (append) first else state.page.coerceAtLeast(1)
        loading = true
        refreshing = !append
        problem = null
        runSuspendCatching {
            var rows = if (append) state.rows else emptyList()
            var result = ticketRepository.list(q, first)
            rows = rows + result.data
            for (p in (first + 1)..last) {
                if (p > result.pagination.totalPages) break
                result = ticketRepository.list(q, p)
                rows = rows + result.data
            }
            state.total = result.total
            state.pages = result.pagination.totalPages
            state.page = result.pagination.page
            state.rows = rows.distinctBy { it.v1Id }
        }.onFailure {
            if (!append) {
                state.rows = emptyList()
                state.total = 0
                state.page = 0
                state.pages = 0
            }
            problem = it.message ?: "读取失败"
        }
        refreshing = false
        loading = false
    }

    IgngAmbientCanvas {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            IgngTopBar("工单中心", subtitle = if (state.page > 0) "已加载 ${state.rows.size} / ${state.total}" else null,
                onBack = onBack, actions = { IgngButton("新建", onCreateTicket, compact = true) })
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val choices = listOf("我的相关", "可参与") + if (canAdmin) listOf("管理队列") else emptyList()
                val tab = when { q.admin -> "管理队列"; q.relation == "eligible" -> "可参与"; else -> "我的相关" }
                IgngSegmentedTabs(choices, tab, { it }, {
                    if (it != tab) {
                        rememberTab(when (it) { "管理队列" -> "admin"; "可参与" -> "eligible"; else -> "all" })
                        state.replace(TicketQuery(admin = it == "管理队列", relation = if (it == "可参与") "eligible" else "all"))
                    }
                })
                if (q.admin) {
                    McLoad(refresh, { adminRepository.fetchTicketOverview() }) { summary ->
                        McChoices(
                            mapOf("" to "全部 ${summary.totalCount}", "open" to "进行中 ${summary.openCount}",
                                "pending" to "待回复 ${summary.pending}", "closed" to "已结单 ${summary.closedCount}"),
                            if (q.pending) "pending" else q.status,
                        ) { status ->
                            state.replace(q.copy(status = if (status == "pending") "open" else status, pending = status == "pending"))
                        }
                        summary.visibility?.let { McCaption(it) }
                    }
                } else {
                    McChoices(mapOf("" to "全部状态", "open" to "进行中", "closed" to "已结单"), q.status) {
                        state.replace(q.copy(status = it))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IgngSearchField(state.search, { state.search = it }, "标题或工单编号", Modifier.weight(1f),
                        onSubmit = { state.replace(q.copy(text = state.search.trim())) },
                        onClear = { state.search = ""; state.replace(q.copy(text = "")) })
                    IgngButton("筛选", { filtering = true }, style = IgngButtonStyle.Secondary, compact = true)
                }
                val summary = listOf(q.creatorId, q.creator, q.player, q.type, q.server, q.from, q.to)
                    .filter(String::isNotBlank).joinToString(" · ")
                if (summary.isNotEmpty()) McCaption(summary)
            }
            IgngPullToRefreshBox(
                isRefreshing = refreshing && state.rows.isNotEmpty(),
                onRefresh = { if (!loading) { more = 0; refresh++ } },
                modifier = Modifier.weight(1f),
            ) {
                LazyColumn(state = state.scroll, modifier = Modifier.fillMaxSize(),
                    contentPadding = rememberIgngPageContentPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(state.rows, key = { it.v1Id }) { t ->
                        IgngInteractiveTile({ onOpenDetail(t.id, q.admin) }, Modifier.fillMaxWidth()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("#${t.id}  ${t.title}", style = IgngTheme.type.cardTitle, color = IgngTheme.colors.textPrimary,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                IgngBadge(if (t.pendingReply) "待回复" else t.statusLabel, tone = when {
                                    t.pendingReply -> IgngBadgeTone.Warning
                                    t.status == "open" -> IgngBadgeTone.Success
                                    else -> IgngBadgeTone.Neutral
                                })
                            }
                            Spacer(Modifier.height(6.dp))
                            McCaption("${t.typeLabel} · ${t.serverName ?: "全服"} · ${t.creatorName} · ${IgngFormatters.formatRelativeTime(t.updatedAt)}")
                            t.preview?.takeIf(String::isNotBlank)?.let {
                                Text(it, style = IgngTheme.type.body, color = IgngTheme.colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    item {
                        when {
                            problem != null -> IgngStateBlock("读取失败", problem, isError = true, actionLabel = "重试", onAction = { refresh++ })
                            loading || refreshing -> IgngSkeletonRows(2)
                            state.rows.isEmpty() -> IgngStateBlock("暂无符合条件的工单", "可以调整筛选条件或尝试其他关键词。")
                            state.page < state.pages -> LaunchedEffect(state.page) { more = state.page + 1 }
                            else -> McCaption("共 ${state.total} 条工单")
                        }
                    }
                }
            }
        }
    }
    if (filtering) TicketFilters(q.copy(text = state.search.trim()), ticketRepository, { filtering = false }) {
        state.replace(it)
        filtering = false
    }
}

@Composable
private fun TicketFilters(initial: TicketQuery, repo: TicketRepository, dismiss: () -> Unit, apply: (TicketQuery) -> Unit) {
    var q by remember { mutableStateOf(initial) }
    IgngDetailSheet(dismiss, "筛选工单", scrollable = true) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!q.admin && q.relation != "eligible") {
                McChoices(mapOf("all" to "我的相关", "created" to "我发起的", "participated" to "已参与"), q.relation) {
                    q = q.copy(relation = it)
                }
            }
            McChoices(mapOf("" to "全部类型", "report" to "举报", "appeal" to "申诉", "feedback" to "反馈"), q.type) { q = q.copy(type = it) }
            McLoad(Unit, { repo.fetchOptions() }) { data ->
                McChoices(mapOf("" to "全部服务器") + data.servers.associate { it.v1Id to it.name }, q.server) { q = q.copy(server = it) }
            }
            McChoices(mapOf("-updated_at" to "最近更新", "-created_at" to "最新创建", "created_at" to "最早创建", "updated_at" to "最早更新"), q.sort) {
                q = q.copy(sort = it)
            }
            IgngTextField(q.from, { q = q.copy(from = it) }, "创建起始日 (UTC)", placeholder = "YYYY-MM-DD")
            IgngTextField(q.to, { q = q.copy(to = it) }, "截止日 (UTC)", placeholder = "YYYY-MM-DD")
            if (q.admin) {
                IgngTextField(q.creator, { q = q.copy(creator = it, creatorId = "") }, "发起人", placeholder = q.creatorId)
                IgngTextField(q.player, { q = q.copy(player = it) }, "涉事玩家")
            }
            IgngButton("应用筛选", { apply(q) }, Modifier.fillMaxWidth())
            IgngButton("重置", { apply(TicketQuery(admin = q.admin, relation = if (q.relation == "eligible") "eligible" else "all")) },
                Modifier.fillMaxWidth(), style = IgngButtonStyle.Secondary)
        }
    }
}
