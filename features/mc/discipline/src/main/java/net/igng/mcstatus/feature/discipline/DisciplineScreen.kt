package net.igng.mcstatus.feature.discipline

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import net.igng.core.data.runSuspendCatching
import net.igng.core.designsystem.*
import net.igng.mcstatus.common.*
import net.igng.mcstatus.core.data.DisciplineRepository
import net.igng.mcstatus.core.model.IgngFormatters as F
import net.igng.mcstatus.core.data.AdminRepository
import java.time.Instant

internal fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.num(key: String) = text(key).toIntOrNull() ?: 0
internal fun JsonObject.flag(key: String) = text(key) == "true"
internal fun JsonObject.obj(key: String) = get(key) as? JsonObject ?: JsonObject(emptyMap())
internal fun JsonObject.rows(key: String) = (get(key) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
internal fun JsonObject.values(key: String) = (get(key) as? JsonArray).orEmpty().filterIsInstance<JsonPrimitive>().mapNotNull { it.contentOrNull }
internal fun JsonObject.date(key: String) = F.formatIsoDateTime(text(key))
internal val statuses = mapOf(
    "draft" to "取证中", "evaluating" to "辅助评定中", "pending_approval" to "待服主审批",
    "enforcing" to "等待游戏确认", "enforced" to "已裁决", "appealing" to "申诉中",
    "modified" to "已减刑", "pardoned" to "已赦免", "overturned" to "已撤销", "expired" to "已到期", "voided" to "已作废",
)
internal val penalties = mapOf("none" to "不予处罚", "warn" to "警告", "mute" to "禁言", "ban" to "封禁")
internal val syncLabels = mapOf(
    "pending" to "等待执行", "queued" to "排队中", "waiting" to "等待游戏确认", "disabled" to "已暂停",
    "needs_review" to "待人工核验", "confirmed" to "游戏已确认", "expired" to "已到期",
    "partial" to "部分确认", "superseded" to "已被取代", "retry" to "等待重试",
    "not_required" to "无需执行", "synced" to "已确认", "failed" to "失败", "drift" to "与游戏记录不符",
)
internal fun JsonObject.penalty() = "${penalties[text("punishment_type")].orEmpty()} ${text("duration_label")}"
internal fun JsonObject.current(): Boolean {
    val ends = runCatching { Instant.parse(text("ends_at")) }.getOrNull()
    return text("lifecycle_status") !in setOf("overturned", "pardoned", "expired") &&
        text("punishment_type") in setOf("ban", "mute") && (ends == null || ends > Instant.now())
}

@Composable
internal fun CaseButton(
    title: String,
    enabled: Boolean = true,
    confirm: String? = null,
    action: suspend () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirmOpen by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun submit() {
        if (busy || !enabled) return
        busy = true
        error = null
        scope.launch {
            runSuspendCatching { action() }.onFailure { error = it.message ?: "操作失败，请重新核对" }
            busy = false
        }
    }
    error?.let { Text(it, color = IgngTheme.colors.danger) }
    IgngButton(title, { if (confirm == null) submit() else confirmOpen = true }, enabled = enabled && !busy, loading = busy)
    if (confirmOpen && confirm != null) IgngConfirmDialog(title, confirm, "确认",
        { confirmOpen = false; submit() }, { confirmOpen = false }, danger = true)
}

@Composable
fun AppealGuide(repo: DisciplineRepository, open: (String) -> Unit) {
    IgngTile(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        McHeading("有案号？请在处罚详情中申诉")
        McCaption("无案号的旧处罚或共用 IP 限制可继续填写工单")
        McLoad(Unit, { repo.mine() }) { data ->
            data.rows("cases").filter { it.flag("can_appeal") }.take(3).forEach { row ->
                IgngListRow(row.text("case_code"), { open(row.text("case_code")) }, subtitle = row.text("title"))
            }
        }
        McChoices(mapOf("" to "我的处罚", "claim" to "用案号查询"), "none", open)
    }
}

@Composable
fun CaseSummary(repo: DisciplineRepository, open: (String) -> Unit) {
    McLoad(Unit, { repo.queue() }) { data ->
        val stats = data.obj("summary")
        McChoices(mapOf("todo" to "待处理 ${stats.num("todo_count")}", "approval" to "待审批 ${stats.num("pending_approval_count")}",
            "sync" to "执行异常 ${stats.num("sync_case_count")}"), "todo", open)
    }
}

@Composable
fun DisciplineScreen(
    repo: DisciplineRepository, tickets: AdminRepository, admin: Boolean,
    code: String, initialQueue: String, ticket: Int,
    back: () -> Unit, onOpen: (String) -> Unit, onTicket: (Int) -> Unit,
) {
    var refresh by remember { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf("") }
    var created by remember { mutableStateOf("") }
    val single = code.ifBlank { created }
    IgngAmbientCanvas {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            val title = when {
                single == "claim" -> "用案号查询"
                single.isNotBlank() -> single
                ticket > 0 -> "举报转案"
                admin -> "秩序裁决"
                else -> "我的处罚与申诉"
            }
            IgngTopBar(title, onBack = back, actions = {
                if (single != "claim") IgngButton("刷新", { refresh++ }, compact = true, style = IgngButtonStyle.Secondary)
            })
            BoxWithConstraints(Modifier.weight(1f)) {
                val wide = maxWidth >= 840.dp && single.isEmpty() && ticket == 0
                Row(Modifier.fillMaxSize()) {
                    val open: (String) -> Unit = { if (wide && it != "claim") selected = it else onOpen(it) }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(rememberIgngPageContentPadding()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        key(refresh) {
                            when {
                                single == "claim" -> Claim(repo, onOpen)
                                single.isNotBlank() -> Dossier(repo, single, admin, onTicket) { refresh++ }
                                admin -> Queue(repo, tickets, initialQueue, ticket, open) {
                                    if (ticket > 0) created = it else open(it)
                                }
                                else -> MyPenalties(repo, open)
                            }
                        }
                    }
                    if (wide) key(selected, refresh) {
                        Column(Modifier.weight(1.3f).verticalScroll(rememberScrollState()).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (selected.isEmpty()) IgngStateBlock("选择左侧案件查看详情")
                            else Dossier(repo, selected, admin, onTicket) { refresh++ }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Claim(repo: DisciplineRepository, onOpen: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    McCaption("使用游戏提示中的案号验证角色。进服密码经加密提交，离开页面后清除。")
    IgngTextField(code, { code = it }, "案号")
    IgngTextField(name, { name = it }, "游戏角色")
    IgngTextField(password, { password = it }, "进服密码", isPassword = true)
    CaseButton("验证并查看", code.isNotBlank() && name.isNotBlank() && password.isNotEmpty()) {
        val current = password
        password = ""
        onOpen(repo.claim(code.trim(), name.trim(), current).text("case_code"))
    }
}

@Composable
private fun MyPenalties(repo: DisciplineRepository, open: (String) -> Unit) {
    IgngButton("用案号查询", { open("claim") }, compact = true)
    McLoad(Unit, { repo.mine() }) { response ->
        val credit = response.obj("credit_summary")
        McHeading("有效记分 · ${credit.num("active_points")} 分")
        McCaption("有效封禁 ${credit.num("active_ban_count")} 次 · 有效禁言 ${credit.num("active_mute_count")} 次")
        if (credit.text("next_point_decay_at").isNotBlank()) McCaption("下次减分 ${credit.date("next_point_decay_at")}")
        val records = response.rows("cases").flatMap { row ->
            row.rows("sanctions").ifEmpty { listOf(JsonObject(emptyMap())) }.map { row to it }
        }
        for (current in listOf(true, false)) {
            IgngSectionHeader(if (current) "当前处罚" else "历史记录")
            val rows = records.filter { it.second.current() == current }
            if (rows.isEmpty()) McCaption("暂无记录")
            rows.forEach { (row, sanction) ->
                IgngInteractiveTile({ open(row.text("case_code")) }, Modifier.fillMaxWidth()) {
                    McHeading(if (sanction.isEmpty()) row.text("title") else "${sanction.text("mc_username")} · ${sanction.penalty()}")
                    McCaption("${row.text("server_name")} · ${row.text("case_code")} · ${statuses[row.text("status")].orEmpty()}")
                    McCaption("${syncLabels[sanction.text("sync_status")].orEmpty()}  ${if (row.flag("can_appeal")) "可申诉" else ""}")
                    if (sanction.text("ends_at").isNotBlank()) McCaption("截止 ${sanction.date("ends_at")}")
                }
            }
        }
    }
}

@Composable
private fun Queue(
    repo: DisciplineRepository, tickets: AdminRepository, initial: String, ticket: Int,
    open: (String) -> Unit, created: (String) -> Unit,
) {
    var queue by rememberSaveable { mutableStateOf(initial) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var profile by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    var input by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf("") }
    var create by remember { mutableStateOf(ticket > 0) }
    var hold by remember { mutableStateOf("") }
    var rules by remember { mutableStateOf(false) }
    if (!create && !rules) {
        McChoices(mapOf("todo" to "待处理", "draft" to "取证中", "approval" to "待审批", "sync" to "执行异常", "all" to "全部"), queue) {
            queue = it; page = 1; status = ""
        }
        IgngSearchField(input, { input = it }, "案号、标题或角色", onSubmit = { search = input; page = 1 }, onClear = { input = ""; search = ""; page = 1 })
        McChoices(mapOf("" to "全部区服", "clear" to "纯净服", "ban" to "作弊服"), profile) { profile = it; page = 1 }
        if (queue == "all") McChoices(mapOf("" to "全部状态") + statuses, status) { status = it; page = 1 }
    }
    McLoad(listOf(queue, page, profile, status, search), { repo.queue(queue, page, search, profile, status) }) { data ->
        val write = data.obj("access").flag("can_manage_discipline")
        when {
            create && write -> {
                if (ticket == 0) IgngButton("返回案件列表", { create = false; hold = "" }, compact = true)
                McLoad(hold to ticket, {
                    val origin = if (ticket > 0) tickets.fetchAdminTicketDetail(ticket) else null
                    val source = if (hold.isNotBlank()) repo.hold(hold).obj("hold") else null
                    origin to source
                }) { (origin, source) ->
                    CreateCase(repo, data.rows("servers"), origin, source) { create = false; hold = ""; created(it) }
                }
            }
            create -> IgngStateBlock("当前账号无立案权限")
            rules -> {
                IgngButton("返回案件列表", { rules = false }, compact = true)
                Rules(repo)
            }
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (write) IgngButton("新建案件", { create = true }, compact = true)
                    IgngButton("裁量规则库", { rules = true }, style = IgngButtonStyle.Secondary, compact = true)
                }
                if (queue == "todo" && page == 1) data.rows("open_holds").forEach { h ->
                    IgngTile(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                        McHeading("临时隔离 · ${h.text("target_name")} · ${h.penalty()}")
                        McCaption("${h.text("hold_code")} · ${h.text("reason_text")} · ${h.date("expires_at")} 到期")
                        if (write && h.num("server_id") > 0 && h.flag("verified") && h.text("status") in setOf("open", "expired")) {
                            IgngButton(if (h.text("status") == "expired") "补录隔离" else "转为案件",
                                { hold = h.text("hold_code"); create = true }, compact = true)
                        }
                    }
                }
                data.rows("cases").forEach { row ->
                    IgngInteractiveTile({ open(row.text("case_code")) }, Modifier.fillMaxWidth()) {
                        McHeading(row.text("title"))
                        McCaption("${row.text("case_code")} · ${row.text("server_name")} · ${statuses[row.text("status")].orEmpty()}")
                        McCaption(row.rows("groups").flatMap { it.rows("subjects") }.joinToString("、") { it.text("mc_username") })
                        McCaption("申诉 ${row.num("open_appeals_count")} · 材料 ${row.num("message_count")} · ${row.date("updated_at")}")
                    }
                }
                if (data.num("total") == 0) IgngStateBlock("当前队列暂无案件")
                McPages(page, data.num("total_pages"), data.num("total")) { page = it }
            }
        }
    }
}
