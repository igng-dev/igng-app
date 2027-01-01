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
import net.igng.mcstatus.core.data.TicketDetailDto

internal fun playerGroups(input: String): JsonArray = buildJsonArray {
    input.lines().filter { it.isNotBlank() }.forEachIndexed { i, line ->
        addJsonObject {
            put("name", line.substringBefore(':', "第 ${i + 1} 组").trim())
            putJsonArray("players") {
                line.substringAfter(':').split(',', '，').map { it.trim() }.filter { it.isNotBlank() }.forEach { add(it) }
            }
        }
    }
}

@Composable
internal fun CreateCase(
    repo: DisciplineRepository,
    servers: List<JsonObject>,
    ticket: TicketDetailDto?,
    hold: JsonObject?,
    created: (String) -> Unit,
) {
    var title by remember { mutableStateOf(ticket?.title ?: hold?.let { "临时隔离 · ${it.text("target_name")}" }.orEmpty()) }
    var server by remember { mutableStateOf(servers.find { it.num("server_id") == (ticket?.numericServerId ?: hold?.num("server_id")) }?.text("slug").orEmpty()) }
    var players by remember { mutableStateOf(ticket?.targets?.joinToString(", ") { it.mcUsername } ?: hold?.text("target_name").orEmpty()) }
    var reason by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var inspect by remember { mutableStateOf("") }
    var files by remember { mutableStateOf(listOf<String>()) }
    var uploading by remember { mutableStateOf(false) }
    IgngTextField(title, { title = it }, "案件标题")
    McHeading("选择区服")
    if (ticket?.numericServerId != null || hold != null) {
        McCaption(servers.find { it.text("slug") == server }?.text("name") ?: "来源区服不可用，暂不能立案")
    } else McChoices(servers.associate { it.text("slug") to it.text("name") }, server) { server = it }
    IgngTextField(players, { players = it }, "涉事玩家 · 每组一行", placeholder = "第一组: Alice, Bob", singleLine = false, minLines = 2)
    IgngSearchField(inspect, { inspect = it }, "核查游戏角色或 UUID")
    if (inspect.isNotBlank()) {
        var submitted by remember { mutableStateOf("") }
        IgngButton("核查角色", { submitted = inspect.trim() }, compact = true)
        if (submitted == inspect.trim()) McLoad(submitted, { repo.inspect(submitted) }) {
            val profile = it.obj("profile")
            McCaption("${profile.text("mc_username")} · 既往记分 ${profile.num("prior_points")} · 封禁 ${profile.num("prior_ban_count")} 次 · 禁言 ${profile.num("prior_mute_count")} 次")
        }
    }
    if (ticket != null) {
        McCaption("确认将工单 #${ticket.id} 的首条举报和附件转入内部卷宗")
        IgngSwitch(confirmed, { confirmed = it })
        IgngTextField(reason, { reason = it }, "更换涉事玩家时填写原因")
    }
    if (hold != null) {
        McCaption("来源隔离 ${hold.text("hold_code")} · ${hold.text("reason_text")}")
        if (hold.text("status") == "expired") McCaption("该隔离已到期，将作为历史隔离补录")
    }
    IgngTextField(note, { note = it }, "初始材料", singleLine = false, minLines = 3)
    Upload(repo, "", files, { uploading = it }) { files = it }
    CaseButton("确认立案", !uploading && title.isNotBlank() && players.isNotBlank() && server.isNotBlank() && (ticket == null || confirmed),
        "确认区服、对象及材料来源，提交后会生成独立案号。") {
        val result = repo.create(buildJsonObject {
            put("title", title.trim())
            put("server_slug", server)
            put("groups", playerGroups(players))
            if (ticket != null) {
                put("source_ticket_id", ticket.id)
                put("confirm_report_import", confirmed)
                if (reason.isNotBlank()) put("target_change_reason", reason)
            }
            if (hold != null) {
                put("source_hold_code", hold.text("hold_code"))
                put("archive_expired_hold", hold.text("status") == "expired")
            }
            if (note.isNotBlank()) put("initial_content", note)
            put("initial_attachments", JsonArray(files.map(::JsonPrimitive)))
        })
        created(result.text("case_code"))
    }
}

@Composable
internal fun Rules(repo: DisciplineRepository) {
    var revision by remember { mutableIntStateOf(0) }
    McLoad(revision, { repo.rules() }) { data ->
        val book = data.obj("rulebook")
        val rules = book.rows("rules")
        val owner = data.obj("access").flag("can_manage_discipline_rules")
        val config = book.obj("config")
        var cap by remember { mutableStateOf(config.text("admin_soft_cap_days")) }
        var rounds by remember { mutableStateOf(config.text("max_appeal_rounds")) }
        var approval by remember { mutableStateOf(config.flag("require_approval_for_high_risk")) }
        val changed = remember { mutableStateMapOf<String, Boolean>() }
        McHeading("${book.text("title")} · v${book.num("version")}")
        McCaption(book.text("summary"))
        if (owner) {
            IgngTextField(rounds, { rounds = it }, "每项处分可申诉次数 (1–5)")
            IgngTextField(cap, { cap = it }, "管理员常规处分期限（天） (1–365)")
            McCaption("高风险裁决审批")
            IgngSwitch(approval, { approval = it })
        } else McCaption("申诉上限 $rounds 次 · 超时常规处分期限 $cap 天")
        rules.forEach { rule ->
            val key = rule.text("rule_code")
            IgngTile(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                McHeading("$key · ${rule.text("title")}")
                McCaption("${rule.penalty()} · ${rule.num("points")} 分 · ${rule.values("server_profiles").joinToString()}")
                Text(rule.text("summary"), color = IgngTheme.colors.textPrimary)
                McCaption("适用 · ${rule.text("true_criteria")}")
                McCaption("排除 · ${rule.text("false_criteria")}")
                if (owner) IgngSwitch(changed[key] ?: rule.flag("enabled"), { changed[key] = it })
                else McCaption(if (rule.flag("enabled")) "已启用" else "已停用")
            }
        }
        if (owner) {
            val updates = changed.filter { (code, state) -> rules.find { it.text("rule_code") == code }?.flag("enabled") != state }
            val diff = buildList {
                if (rounds != config.text("max_appeal_rounds")) add("申诉上限 $rounds 次")
                if (cap != config.text("admin_soft_cap_days")) add("常规处分期限 $cap 天")
                if (approval != config.flag("require_approval_for_high_risk")) add("高风险审批${if (approval) "开启" else "关闭"}")
                updates.forEach { (code, enabled) -> add("$code ${if (enabled) "启用" else "停用"}") }
            }
            CaseButton("发布新版本", diff.isNotEmpty() && rounds.toIntOrNull() in 1..5 && cap.toIntOrNull() in 1..365,
                diff.joinToString("、")) {
                check(repo.rules().obj("rulebook").num("version") == book.num("version")) { "规则已有变更，请刷新" }
                repo.publish(buildJsonObject {
                    put("title", "秩序裁决规则库 v${book.num("version") + 1}")
                    put("summary", book.text("summary"))
                    putJsonObject("config") {
                        put("max_appeal_rounds", rounds.toInt())
                        put("admin_soft_cap_days", cap.toInt())
                        put("require_approval_for_high_risk", approval)
                    }
                    put("rules", JsonArray(rules.map { rule ->
                        val enabled = changed[rule.text("rule_code")] ?: rule.flag("enabled")
                        JsonObject(rule.filterValues { it !is JsonNull } + ("enabled" to JsonPrimitive(enabled)))
                    }))
                })
                revision++
            }
        }
    }
}
