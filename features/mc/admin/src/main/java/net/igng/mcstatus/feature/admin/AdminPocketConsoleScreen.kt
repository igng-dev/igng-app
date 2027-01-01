package net.igng.mcstatus.feature.admin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import net.igng.core.designsystem.*
import net.igng.core.markdown.IgngMarkdownDocumentView
import net.igng.core.markdown.MarkdownParser
import net.igng.mcstatus.common.*
import net.igng.mcstatus.core.data.*
import net.igng.mcstatus.core.model.IgngFormatters as F
import net.igng.mcstatus.core.model.McAccess
import net.igng.mcstatus.core.model.SiteEndpoints

enum class AdminPage(val title: String, val capability: String, val path: String, val section: String = "") {
    HOME("管理中心", "canAccessAdminConsole", ""),
    TICKETS("工单管理", "canAccessTickets", "moderation/tickets"),
    RANKING("工单玩家统计", "canAccessTickets", "moderation/tickets"),
    CASES("秩序裁决", "canAccessDiscipline", "discipline"),
    PUNISHMENTS("处罚记录", "canAccessPunishments", "moderation/punishments"),
    PLAYERS("玩家管理", "canAccessPlayers", "players"),
    STATS("游戏数据统计", "canAccessStats", "stats", "stats"),
    MEDALS("勋章记录", "canAccessStats", "stats", "medals"),
    REPORTS("观察日报与周报", "canAccessHistorian", "historian"),
    HEALTH("服务健康", "canAccessHealth", "operations/health"),
    TRAFFIC("运维流量", "canAccessOps", "operations/traffic"),
    SECURITY("登录安全审计", "canAccessOps", "operations/security", "security"),
    LANDS("领地管理", "canAccessLands", "world/lands", "lands"),
    PERMISSIONS("权限组与继承", "canViewLuckPerms", "luckperms", "permissions"),
}

@Composable
fun AdminPocketConsoleScreen(
    page: AdminPage,
    access: McAccess,
    endpoints: SiteEndpoints,
    repository: AdminRepository,
    open: (AdminPage) -> Unit,
    tickets: (TicketQuery) -> Unit,
    caseSummary: @Composable () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val isDark = IgngTheme.colors.isDark
    val web: (String) -> Unit = { path ->
        IgngBrowserLauncher.openExternalUrl(context, "${endpoints.dash}/mc/admin/$path", isDark)
    }
    var revision by remember { mutableIntStateOf(0) }
    IgngAmbientCanvas {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            IgngTopBar(page.title, subtitle = access.label, onBack = onBack, actions = {
                IgngButton("刷新", { revision++ }, compact = true, style = IgngButtonStyle.Secondary)
            })
            if (!access.allows(page.capability)) {
                IgngStateBlock("当前账号无访问权限")
                return@Column
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(rememberIgngPageContentPadding()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                key(revision) {
                    when (page) {
                        AdminPage.HOME -> {
                            if (access.allows("canAccessHealth")) Health(repository, true) { open(AdminPage.HEALTH) }
                            if (access.allows("canAccessTickets")) {
                                McLoad(Unit, { repository.fetchTicketOverview() }) { summary ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        IgngInteractiveTile({ tickets(TicketQuery(admin = true, pending = true)) }, Modifier.weight(1f)) {
                                            McCaption("待回复")
                                            McHeading(summary.pending.toString())
                                        }
                                        IgngInteractiveTile({ tickets(TicketQuery(admin = true, status = "open")) }, Modifier.weight(1f)) {
                                            McCaption("进行中")
                                            McHeading(summary.openCount.toString())
                                        }
                                    }
                                }
                            }
                            if (access.allows("canAccessDiscipline")) caseSummary()
                            listOf(
                                "社区与秩序" to listOf(AdminPage.TICKETS, AdminPage.RANKING, AdminPage.CASES, AdminPage.PUNISHMENTS),
                                "玩家与数据" to listOf(AdminPage.PLAYERS, AdminPage.STATS, AdminPage.MEDALS, AdminPage.REPORTS),
                                "服务器运维" to listOf(AdminPage.HEALTH, AdminPage.TRAFFIC, AdminPage.SECURITY),
                                "世界与权限" to listOf(AdminPage.LANDS, AdminPage.PERMISSIONS),
                            ).forEach { (title, items) ->
                                val visible = items.filter { access.allows(it.capability) }
                                if (visible.isNotEmpty()) IgngGroupedSection(title = title) {
                                    visible.forEachIndexed { index, item ->
                                        IgngListRow(item.title, { open(item) }, showDivider = index < visible.lastIndex)
                                    }
                                }
                            }
                            val links = buildMap {
                                if (access.allows("canManageMcWiki")) put("Wiki 维护", "content/wiki")
                                if (access.allows("canViewPerfect")) put("完美之人", "perfect")
                                if (access.allows("canViewLuckPerms")) {
                                    put("权限核查", "luckperms/check")
                                    put("权限日志", "luckperms/logs")
                                }
                                if (access.allows("canEditLuckPerms")) put("批量权限管理", "luckperms/bulk")
                                if (access.allows("canAccessOps")) {
                                    put("服务器配置", "content/servers")
                                    put("社交配置", "content/social")
                                    put("工单客户端", "content/ticket-client")
                                }
                            }
                            if (links.isNotEmpty()) IgngGroupedSection(title = "站点管理") {
                                links.forEach { (title, path) -> IgngListRow(title, { web(path) }, showDivider = true) }
                            }
                        }
                        AdminPage.RANKING -> Ranking(repository, tickets)
                        AdminPage.PLAYERS -> Players(repository, web, access, tickets)
                        AdminPage.PUNISHMENTS -> Punishments(repository)
                        AdminPage.HEALTH -> Health(repository, false) {}
                        AdminPage.TRAFFIC -> Traffic(repository)
                        AdminPage.REPORTS -> Reports(repository)
                        AdminPage.CASES, AdminPage.TICKETS -> Unit // direct destinations
                        else -> Insights(repository, page.section)
                    }
                }
                IgngButton("在站点打开${page.title}", { web(page.path) }, Modifier.fillMaxWidth(), style = IgngButtonStyle.Secondary)
            }
        }
    }
}

@Composable
private fun Ranking(repo: AdminRepository, tickets: (TicketQuery) -> Unit) {
    var mode by rememberSaveable { mutableStateOf("created") }
    var page by rememberSaveable { mutableIntStateOf(1) }
    McChoices(mapOf("created" to "发起人 · IGNG 账号", "participated" to "参与人 · 游戏角色"), mode) { mode = it; page = 1 }
    McLoad(mode to page, { repo.ticketRanking(mode, page) }) { result ->
        IgngGroupedSection(title = "按可见工单数量排序") {
            result.data.forEachIndexed { i, row ->
                IgngListRow("${(page - 1) * 25 + i + 1}  ${row.name}", {
                    tickets(TicketQuery(admin = true, creatorId = row.userId.orEmpty(), player = row.username.orEmpty()))
                }, value = "${row.count} 张", showDivider = true)
            }
        }
        McPages(page, result.pagination.totalPages, result.pagination.total) { page = it }
    }
}

@Composable
private fun Search(placeholder: String, submit: (String) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    IgngSearchField(input, { input = it }, placeholder, onSubmit = { submit(input.trim()) }, onClear = { input = ""; submit("") })
}

@Composable
private fun Insights(repo: AdminRepository, section: String, name: String? = null) {
    var query by rememberSaveable(name) { mutableStateOf(name.orEmpty()) }
    var page by rememberSaveable(name) { mutableIntStateOf(1) }
    if (name == null) Search("关键词搜索") { query = it; page = 1 }
    McLoad(query to page, { repo.insights(section, query, page) }) { result ->
        if (result.data.isEmpty()) IgngStateBlock("暂无符合条件的记录")
        result.data.forEach { row ->
            var expanded by remember(row) { mutableStateOf(false) }
            IgngInteractiveTile({ expanded = !expanded }, Modifier.fillMaxWidth()) {
                McHeading(row.title)
                row.subtitle?.let { McCaption(it) }
                if (expanded) row.details.forEach { Text(it, color = IgngTheme.colors.textPrimary, style = IgngTheme.type.body) }
                else if (row.details.isNotEmpty()) McCaption("点击展开 · ${row.details.size} 项")
            }
        }
        McPages(page, result.pagination.totalPages, result.pagination.total) { page = it }
    }
}

@Composable
private fun Players(repo: AdminRepository, web: (String) -> Unit, access: McAccess, tickets: (TicketQuery) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var scope by rememberSaveable { mutableStateOf("all") }
    var server by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<AdminPlayerResultDto?>(null) }
    Search("搜索 IGNG 账号、游戏角色或 UUID") { query = it }
    McChoices(mapOf("all" to "全部", "bound" to "已绑定", "unbound" to "未绑定"), scope) { scope = it }
    McLoad(Triple(query, scope, server), { repo.players(query, scope, server) }) { result ->
        McChoices(mapOf("" to "全部服务器") + result.servers.associate { it.serverId to it.serverName }, server) { server = it }
        McCaption("共 ${result.total} 条结果，显示前 ${result.results.size} 条")
        result.results.forEach { row ->
            IgngInteractiveTile({ selected = row }, Modifier.fillMaxWidth()) {
                McHeading(row.mcUsername ?: row.displayName ?: "未知账号")
                McCaption("${row.displayName ?: "未绑定"} · ${row.playTimeFormatted} · ${row.medalCount} 枚勋章")
            }
        }
    }
    selected?.let { row ->
        IgngDetailSheet({ selected = null }, "玩家档案", scrollable = true) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                McHeading(row.mcUsername ?: row.displayName.orEmpty())
                McCaption("${row.displayName ?: "未绑定"}   ${row.userId.orEmpty()}")
                row.mcUuid?.let { McCaption(it) }
                McCaption("最近登录 · ${F.formatIsoDateTime(row.lastLoginAt)}")
                McCaption("挖掘 ${row.blocksMined} · 击杀 ${row.mobKills} · 勋章 ${row.medalCount}")
                row.igngId?.let { IgngButton("站点账号详情", { web("players/$it") }, compact = true) }
                row.mcUsername?.let { name ->
                    IgngButton("角色详情", { web("players/mc/${android.net.Uri.encode(name)}") }, compact = true)
                    if (access.allows("canAccessTickets")) {
                        IgngButton("该角色涉及的工单", { tickets(TicketQuery(admin = true, player = name)) }, compact = true)
                    }
                    McHeading("绑定与核验轨迹")
                    Insights(repo, "bindings", name)
                }
            }
        }
    }
}

@Composable
private fun Punishments(repo: AdminRepository) {
    var query by rememberSaveable { mutableStateOf("") }
    var searchBy by rememberSaveable { mutableStateOf("player") }
    var type by rememberSaveable { mutableStateOf("") }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var start by rememberSaveable { mutableStateOf("") }
    var end by rememberSaveable { mutableStateOf("") }
    var filters by remember { mutableStateOf(false) }
    Search("输入玩家或执行人名称") { query = it; page = 1 }
    McChoices(mapOf("player" to "按玩家", "admin" to "按执行人"), searchBy) { searchBy = it; page = 1 }
    McChoices(mapOf("" to "全部类型", "ban" to "封禁", "mute" to "禁言"), type) { type = it; page = 1 }
    IgngButton(if (start.isBlank() && end.isBlank()) "选择时间范围" else "$start 至 $end", { filters = true }, compact = true)
    if (filters) {
        var from by remember { mutableStateOf(start) }
        var to by remember { mutableStateOf(end) }
        IgngDetailSheet({ filters = false }, "按开始时间筛选") {
            IgngTextField(from, { from = it }, "起始日 (UTC)", placeholder = "YYYY-MM-DD")
            IgngTextField(to, { to = it }, "截止日 (UTC)", placeholder = "YYYY-MM-DD")
            IgngButton("应用", { start = from; end = to; filters = false; page = 1 })
        }
    }
    McLoad(listOf(query, searchBy, type, start, end, page), { repo.punishments(query, searchBy, page, type, start, end) }) { result ->
        if (result.records.isEmpty()) IgngStateBlock("暂无处罚记录")
        result.records.forEach { record ->
            IgngTile(Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                McHeading("${record.player_name} · ${if (record.type == "ban") "封禁" else "禁言"}")
                McCaption("${record.serverOrigin ?: "全服"} · 执行人 ${record.admin_name} · ${F.formatIsoDateTime(record.started_at)}")
                Text(record.reason.orEmpty(), color = IgngTheme.colors.textPrimary)
                McCaption(when {
                    record.removedAt != null -> "由 ${record.removedBy} 撤销于 ${F.formatIsoDateTime(record.removedAt)}"
                    record.isPermanent -> "永久 · ${if (record.isActive) "生效中" else "已失效"}"
                    else -> "${record.durationLabel.orEmpty()} · ${if (record.isActive) "生效至" else "到期于"} ${F.formatIsoDateTime(record.expiresAt)}"
                })
            }
        }
        McPages(page, result.pagination.totalPages, result.total) { page = it }
    }
}

@Composable
private fun Reports(repo: AdminRepository) {
    var server by rememberSaveable { mutableStateOf("") }
    var period by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    var cursors by remember { mutableStateOf(listOf("")) }
    var selected by remember { mutableStateOf<String?>(null) }
    McChoices(mapOf("" to "全部类型", "daily" to "日报", "weekly" to "周报"), period) { period = it; cursors = listOf("") }
    McChoices(mapOf("" to "全部状态", "pending" to "排队", "running" to "生成中", "completed" to "完成", "failed" to "失败"), status) {
        status = it; cursors = listOf("")
    }
    McLoad(listOf(server, period, status, cursors), { repo.reports(server, period, status, cursors.last()) }) { result ->
        McChoices(mapOf("" to "全部服务器") + result.servers.associate { it.serverId to it.serverName }, server) {
            server = it; cursors = listOf("")
        }
        if (result.items.isEmpty()) IgngStateBlock("暂无报告")
        result.items.forEach { item ->
            IgngInteractiveTile({ selected = item.id }, Modifier.fillMaxWidth()) {
                McHeading(item.title ?: "${item.periodStart} · ${if (item.periodKind == "daily") "日报" else "周报"}")
                McCaption("${item.periodStart} · ${result.servers.find { it.serverId == item.serverId }?.serverName.orEmpty()} · ${item.status.orEmpty()}")
                item.error?.let { McCaption(it) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (cursors.size > 1) IgngButton("上一页", { cursors = cursors.dropLast(1) }, compact = true)
            result.nextCursor?.let { IgngButton("下一页", { cursors = cursors + it }, compact = true) }
        }
    }
    selected?.let { id ->
        var version by remember { mutableStateOf("") }
        val context = LocalContext.current
        val dark = IgngTheme.colors.isDark
        IgngDetailSheet({ selected = null }, "服务器观察报告", scrollable = true) {
            McLoad(version, { repo.reportDetail(id, version) }) { result ->
                McChoices(result.runs.associate { it.runId to F.formatIsoDateTime(it.createdAt, short = true) },
                    result.run?.runId.orEmpty()) { version = it }
                result.run?.let { run ->
                    val text = run.markdown ?: run.summary ?: run.error ?: "暂无正文"
                    IgngMarkdownDocumentView(remember(text) { MarkdownParser.parse(text) },
                        onLinkClick = { url -> IgngBrowserLauncher.openExternalUrl(context, url, dark) })
                    (run.statistics as? JsonObject)?.forEach { (key, value) ->
                        if (value is JsonPrimitive) McCaption("$key · ${value.content}")
                    }
                    run.observations.forEach {
                        McHeading(it.title ?: it.category ?: "观察")
                        McCaption(it.detail ?: it.summary.orEmpty())
                    }
                } ?: McCaption("暂无可用版本")
            }
        }
    }
}

@Composable
private fun Health(repo: AdminRepository, compact: Boolean, open: () -> Unit) {
    McLoad(Unit, { repo.fetchAdminCurrentNodes() }) { data ->
        if (compact) {
            IgngInteractiveTile(open, Modifier.fillMaxWidth()) {
                McHeading("${data.servers.sumOf { it.performance?.onlinePlayers ?: 0 }} 在线 · ${data.servers.size} 个节点")
                McCaption("服务健康 · 更新于 ${F.formatIsoDateTime(data.generatedAt)}")
            }
        } else {
            data.servers.forEach { server ->
                IgngTile(Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                    McHeading("${server.serverName} · ${server.status.overall}")
                    server.performance?.let { p ->
                        McCaption("在线 ${p.onlinePlayers ?: "—"} · TPS ${F.formatDecimal(p.tps)} · MSPT ${F.formatDecimal(p.mspt)}")
                        McCaption("CPU ${F.formatDecimal(p.cpuUsage)}% · 内存 ${F.formatDecimal(p.memoryUsageMb)} MB")
                        McCaption(F.formatIsoDateTime(p.recordedAt))
                    }
                    server.latency?.let { l ->
                        McCaption("延迟 ${F.formatDecimal(l.avgLatencyMs)} ms · 丢包 ${F.formatDecimal(l.packetLossPct)}%")
                        McCaption("${l.freshness.orEmpty()} · ${F.formatIsoDateTime(l.timestampAt)}")
                    }
                }
            }
        }
    }
}

@Composable
private fun Traffic(repo: AdminRepository) {
    var hours by rememberSaveable { mutableStateOf("24") }
    var source by rememberSaveable { mutableStateOf("backend") }
    var server by rememberSaveable { mutableStateOf("") }
    var ip by rememberSaveable { mutableStateOf("") }
    McChoices(mapOf("0" to "今日", "24" to "24 小时", "72" to "3 天", "168" to "7 天"), hours) { hours = it }
    McChoices(mapOf("backend" to "后端统计", "velocity" to "VC 统计"), source) { source = it }
    McLoad(Unit, { repo.fetchAdminCurrentNodes() }) { nodes ->
        McChoices(mapOf("" to "全部服务器") + nodes.servers.associate { it.serverId to it.serverName }, server) { server = it }
    }
    Search("查询指定 IP 流量") { ip = it }
    McLoad(listOf(hours, source, server, ip), { repo.fetchAdminTraffic(hours.toLong(), ip, server, source) }) { result ->
        McHeading("总流量 ${F.formatBytes(result.totals.total)}")
        McCaption("发送 ${F.formatBytes(result.totals.tx)} · 接收 ${F.formatBytes(result.totals.rx)}")
        val selected = result.searched ?: result.topIps.firstOrNull()
        if (selected != null) {
            val series = result.series[selected.ip].orEmpty()
            McHeading("${selected.ip} · ${F.formatBytes(selected.total)}")
            if (series.size > 1) {
                val color = IgngTheme.colors.accent
                Canvas(Modifier.fillMaxWidth().height(100.dp)) {
                    val step = size.width / (series.size - 1)
                    val scale = size.height / series.maxOf { it.total }.coerceAtLeast(1)
                    series.zipWithNext().forEachIndexed { i, (left, right) ->
                        drawLine(color, Offset(i * step, size.height - left.total * scale),
                            Offset((i + 1) * step, size.height - right.total * scale), 2.dp.toPx())
                    }
                }
                McCaption("${F.formatIsoDateTime(series.first().bucket)} 至 ${F.formatIsoDateTime(series.last().bucket)}")
            }
        }
        IgngGroupedSection(title = "流量排名") {
            result.topIps.forEach { row ->
                IgngListRow(row.ip, { ip = row.ip }, subtitle = "↑ ${F.formatBytes(row.tx)} · ↓ ${F.formatBytes(row.rx)}",
                    value = F.formatBytes(row.total), showDivider = true)
            }
        }
    }
}
