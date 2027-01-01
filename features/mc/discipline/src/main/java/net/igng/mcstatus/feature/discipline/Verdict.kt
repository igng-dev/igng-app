package net.igng.mcstatus.feature.discipline

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import net.igng.core.designsystem.*
import net.igng.mcstatus.common.*
import net.igng.mcstatus.core.data.DisciplineRepository

internal val ipModes = mapOf("account_only" to "仅账号", "account_and_ip" to "账号和 IP", "account_perm_ip_timed" to "账号永久，IP 限期")
private val durations = mapOf("43200" to "12 小时", "86400" to "1 天", "259200" to "3 天", "604800" to "7 天",
    "1209600" to "14 天", "2419200" to "28 天", "2592000" to "30 天", "5184000" to "60 天",
    "7776000" to "90 天", "315360000" to "10 年", "630720000" to "20 年", "-1" to "永久")

@Composable
internal fun Groups(repo: DisciplineRepository, code: String, row: JsonObject, reload: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var content by remember {
        mutableStateOf(row.rows("groups").joinToString("\n") { g ->
            g.text("name") + ": " + g.rows("subjects").joinToString(", ") { it.text("mc_username") }
        })
    }
    val reopen = row.text("status") == "voided"
    if (reopen && row.text("enforced_at").isNotBlank()) return
    var reason by remember { mutableStateOf("") }
    IgngButton(if (editing) "收起" else "案件操作", { editing = !editing }, compact = true)
    if (editing) {
        IgngTextField(reason, { reason = it }, "操作理由")
        if (row.text("status") == "pending_approval") {
            CaseButton("撤回提案", reason.isNotBlank(), "撤回后需重新裁定。") {
                repo.act(code, "verdict", buildJsonObject { put("reopen", true); put("reason", reason) })
                reload()
            }
        } else {
            if (!reopen) IgngTextField(content, { content = it }, "分组 · 每行格式为 组名: 玩家1, 玩家2", singleLine = false, minLines = 3)
            CaseButton(if (reopen) "恢复案件" else "保存分组", content.isNotBlank() && reason.isNotBlank(), content) {
                repo.act(code, "groups", buildJsonObject {
                    put("reopen", reopen)
                    if (!reopen) put("groups", playerGroups(content))
                    put("reason", reason)
                })
                reload()
            }
            if (!reopen) CaseButton("作废案件", reason.isNotBlank(), "作废 $code，理由为 $reason") {
                repo.act(code, "void", buildJsonObject { put("reason", reason) })
                reload()
            }
        }
    }
}

private data class Decision(
    val type: String = "none",
    val seconds: String = "86400",
    val rules: List<String> = emptyList(),
    val mode: String = "account_only",
    val reason: String = "",
    val override: String = "",
    val escalation: Boolean = false,
) {
    fun payload(id: Int, subject: Boolean = false) = buildJsonObject {
        if (subject) put("subject_id", id) else {
            put("group_id", id)
            put("reason_text", reason.trim())
            put("apply_escalation", escalation)
            put("rule_codes", JsonArray(rules.map(::JsonPrimitive)))
            rules.firstOrNull()?.let { put("primary_rule_code", it) }
        }
        put("punishment_type", type)
        put("ip_enforcement_mode", mode)
        put("duration_seconds", if (type in listOf("warn", "none")) 0 else seconds.toInt())
        if (override.isNotBlank()) put("override_reason", override)
    }
}

@Composable
private fun PenaltyChoices(d: Decision, change: (Decision) -> Unit) {
    McChoices(penalties, d.type) { change(d.copy(type = it, mode = "account_only", escalation = false)) }
    if (d.type == "ban" || d.type == "mute") {
        McChoices(durations, d.seconds) { change(d.copy(seconds = it, mode = "account_only")) }
        McChoices(ipModes.filterKeys { it != "account_perm_ip_timed" || d.seconds == "-1" }, d.mode) { change(d.copy(mode = it)) }
    }
}

@Composable
private fun SubjectDecisions(group: JsonObject, base: Decision, custom: MutableMap<Int, Decision>) {
    group.rows("subjects").forEach { subject ->
        val id = subject.num("id")
        val decision = custom[id]
        IgngListRow(subject.text("mc_username"), {
            if (decision == null) custom[id] = base.copy(override = "") else custom.remove(id)
        }, value = if (decision == null) "单独裁定" else "恢复组内裁定", showChevron = false)
        if (decision != null) {
            PenaltyChoices(decision) { custom[id] = it }
            IgngTextField(decision.override, { custom[id] = decision.copy(override = it) }, "单独裁定理由")
        }
    }
}

@Composable
private fun Decide(group: JsonObject, rules: List<JsonObject>, d: Decision, change: (Decision) -> Unit) {
    McHeading("${group.text("name")} · ${group.rows("subjects").joinToString { it.text("mc_username") }}")
    group.obj("ai_recommendation").takeIf { it.isNotEmpty() }?.let { ai ->
        McCaption("辅助建议 · ${ai.text("recommendation_status")} · ${ai.text("primary_rule_code")} · ${penalties[ai.text("base_punishment_type")].orEmpty()} ${ai.text("base_duration_label")}")
    }
    PenaltyChoices(d, change)
    if (d.type == "ban" || d.type == "mute") {
        McCaption("按累犯规则调整期限")
        IgngSwitch(d.escalation, { change(d.copy(escalation = it)) })
    }
    var expand by remember { mutableStateOf(false) }
    IgngButton("条款 · ${d.rules.joinToString().ifBlank { "选择条款" }}", { expand = !expand }, compact = true, style = IgngButtonStyle.Secondary)
    if (expand) {
        McCaption("首选条款为主条款")
        rules.forEach { rule ->
            val code = rule.text("rule_code")
            IgngListRow(rule.text("title"), {
                change(d.copy(rules = if (code in d.rules) d.rules - code else d.rules + code))
            }, subtitle = code, value = if (code in d.rules) "已选" else "", showChevron = false)
        }
    }
    IgngTextField(d.reason, { change(d.copy(reason = it)) }, "游戏内理由")
    IgngTextField(d.override, { change(d.copy(override = it)) }, "偏离辅助建议时填写原因")
}

@Composable
internal fun Verdict(repo: DisciplineRepository, row: JsonObject, approve: Boolean, reload: () -> Unit) {
    val code = row.text("case_code")
    val waiting = row.text("status") == "pending_approval"
    val decisions = remember { mutableStateMapOf<Int, Decision>() }
    val overrides = remember { mutableStateMapOf<Int, Decision>() }
    var summary by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<JsonObject?>(null) }
    var snapshot by remember { mutableStateOf<JsonObject?>(null) }
    val plan = preview
    if (plan == null) {
        if (!waiting) {
            row.rows("evaluations").forEach {
                McCaption("辅助评定 #${it.num("eval_revision")} · ${it.text("status")} · ${it.date("created_at")}")
            }
            CaseButton("请求辅助评定") {
                repo.act(code, "evaluate", buildJsonObject {})
                reload()
            }
            row.rows("groups").forEach { group ->
                val id = group.num("id")
                Decide(group, row.rows("applicable_rules"), decisions[id] ?: Decision()) { decisions[id] = it }
                SubjectDecisions(group, decisions[id] ?: Decision(), overrides)
            }
            IgngTextField(summary, { summary = it }, "公开裁决说明", singleLine = false, minLines = 3)
        }
        CaseButton("预览裁决方案", waiting || (summary.isNotBlank() && overrides.values.all { it.override.isNotBlank() } && row.rows("groups").all { group ->
            val d = decisions[group.num("id")] ?: return@all false
            val ruleRequired = d.type != "none" || group.rows("subjects").any { (overrides[it.num("id")]?.type ?: "none") != "none" }
            d.reason.isNotBlank() && (!ruleRequired || d.rules.isNotEmpty())
        })) {
            val body = buildJsonObject {
                if (!waiting) {
                    put("groups", JsonArray(row.rows("groups").map { decisions.getValue(it.num("id")).payload(it.num("id")) }))
                    if (overrides.isNotEmpty()) put("subject_overrides", JsonArray(overrides.map { (id, d) -> d.payload(id, subject = true) }))
                    put("public_verdict_summary", summary)
                }
            }
            snapshot = body
            preview = repo.act(code, "verdict", JsonObject(body + ("dry_run" to JsonPrimitive(true))))
        }
    } else {
        plan.values("blockers").forEach { Text(it, color = IgngTheme.colors.danger) }
        plan.values("warnings").forEach { Text(it, color = IgngTheme.colors.warning) }
        plan.rows("groups").forEach { group ->
            McHeading("${group.text("group_name")} · ${group.values("rule_codes").joinToString()}")
            McCaption(group.text("reason_text"))
            group.rows("subjects").forEach {
                McHeading("${it.text("mc_username")} · ${it.penalty()}")
                McCaption("${it.text("server_scope")} · ${ipModes[it.text("ip_enforcement_mode")].orEmpty()} · 记 ${it.num("violation_points")} 分")
                McCaption(it.text("formula_label"))
            }
        }
        McHeading("玩家将看到")
        Text(plan.text("public_verdict_summary"), color = IgngTheme.colors.textPrimary)
        IgngButton("返回调整", { preview = null }, compact = true, style = IgngButtonStyle.Secondary)
        if (waiting && !approve) McCaption("等待服主审批")
        else {
            val title = when { waiting -> "批准提案"; plan.flag("requires_approval") -> "提交服主审批"; else -> "正式裁定" }
            val version = plan.text("plan_version")
            CaseButton(title, version.isNotBlank() && plan.values("blockers").isEmpty() && plan.flag("waiting_approval") == waiting,
                "确认对 $code 执行「$title」？请再次核对处罚对象及范围。") {
                val body = buildJsonObject {
                    snapshot?.forEach { (k, v) -> put(k, v) }
                    put("plan_version", version)
                    if (waiting) put("approve_version", version)
                }
                repo.act(code, "verdict", body)
                reload()
            }
        }
    }
}

@Composable
internal fun AppealResolution(repo: DisciplineRepository, code: String, appeal: JsonObject, sanction: JsonObject?, reload: () -> Unit) {
    var outcome by remember { mutableStateOf("upheld") }
    var reason by remember { mutableStateOf("") }
    var review by remember { mutableStateOf("") }
    var reduction by remember { mutableStateOf<Reduction?>(null) }
    var same by remember { mutableStateOf("") }
    CaseButton("请求申诉辅助评定") {
        repo.act(code, "evaluate", buildJsonObject { put("appeal_id", appeal.num("id")) })
        reload()
    }
    val reducible = sanction?.text("punishment_type") in listOf("ban", "mute")
    McChoices(appealLabels.filterKeys { it == "upheld" || it == "overturned" || (it == "reduced" && reducible) }, outcome) { outcome = it }
    if (outcome == "reduced" && sanction != null) ReductionFields(sanction) { reduction = it }
    IgngTextField(reason, { reason = it }, "复议说明", singleLine = false, minLines = 2)
    IgngTextField(review, { review = it }, "未完成辅助评定时填写人工复审理由")
    IgngTextField(same, { same = it }, "由原裁定人复审时填写原因")
    CaseButton("提交复议", reason.isNotBlank() && (outcome != "reduced" || reduction != null), "${appealLabels[outcome]}${if (outcome == "reduced") reduction?.label.orEmpty() else ""} · $reason") {
        repo.act(code, "appeals/${appeal.num("id")}", buildJsonObject {
            put("outcome", outcome)
            put("resolution_note", reason)
            put("expected_appeal_status", appeal.text("status"))
            if (appeal.num("ai_evaluation_id") > 0) put("expected_evaluation_id", appeal.num("ai_evaluation_id"))
            if (review.isNotBlank()) put("manual_review_reason", review)
            if (same.isNotBlank()) put("same_admin_reason", same)
            if (outcome == "reduced") requireNotNull(reduction).writeTo(this)
        })
        reload()
    }
}

private data class Reduction(val type: String, val seconds: Long) {
    val label get() = " · ${penalties[type]} " + (durations[seconds.toString()] ?: "$seconds 秒")
    fun writeTo(body: JsonObjectBuilder) {
        body.put("new_punishment_type", type)
        body.put("new_duration_seconds", seconds)
    }
}

@Composable
private fun ReductionFields(sanction: JsonObject, change: (Reduction?) -> Unit) {
    val oldType = sanction.text("punishment_type")
    val duration = sanction.text("duration_seconds").toLongOrNull() ?: return
    var type by remember { mutableStateOf(oldType) }
    var selected by remember(type) { mutableStateOf("") }
    McCaption("原处罚 · ${sanction.penalty()}")
    if (oldType == "ban") McChoices(mapOf("ban" to "缩短封禁", "mute" to "降格禁言"), type) { type = it }
    val choices = durations.filterKeys { it.toLong() > 0 && (duration == -1L || it.toLong() < duration) } +
        if (oldType != type) mapOf(duration.toString() to "原期限") else emptyMap()
    McChoices(choices, selected) { selected = it }
    IgngTextField(selected, { selected = it }, "新期限（秒）")
    val seconds = selected.toLongOrNull()
    val valid = seconds != null && (seconds > 0 && (duration == -1L || seconds < duration) || oldType != type && seconds == duration)
    if (!valid) McCaption("请缩短期限，降格禁言时可保留原期限。")
    SideEffect { change(if (valid) Reduction(type, seconds) else null) }
}

@Composable
internal fun Adjust(repo: DisciplineRepository, code: String, sanction: JsonObject, reload: () -> Unit) {
    var operation by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var waive by remember { mutableStateOf(false) }
    var reduction by remember { mutableStateOf<Reduction?>(null) }
    val path = "sanctions/${sanction.num("id")}"
    val reconcile = sanction.flag("can_reconcile_execution")
    if (!sanction.flag("legacy_execution_review") && (reconcile || sanction.text("sync_status") in setOf("failed", "pending", "waiting"))) {
        CaseButton(if (reconcile) "核对执行回执" else "重试执行", confirm = "确定对 ${sanction.text("mc_username")} 核对或重试当前动作？") {
            repo.act(code, path, buildJsonObject { put("action", if (reconcile) "reconcile_sync" else "retry_sync") })
            reload()
        }
    }
    if (sanction.text("lifecycle_status") in setOf("overturned", "pardoned")) return
    val options = mapOf("" to "保留", "reduce" to "减刑", "pardon" to "赦免", "overturn" to "撤销")
    McChoices(options.filterKeys { it != "reduce" || sanction.text("punishment_type") != "warn" }, operation) { operation = it }
    if (operation.isNotEmpty()) {
        if (operation == "reduce") ReductionFields(sanction) { reduction = it }
        McCaption("免除记分")
        IgngSwitch(waive, { waive = it })
        IgngTextField(reason, { reason = it }, "调整理由")
        CaseButton("确认调整", reason.isNotBlank() && (operation != "reduce" || reduction != null), "${sanction.text("mc_username")} · ${options[operation]}${if (operation == "reduce") reduction?.label.orEmpty() else ""} · $reason") {
            repo.act(code, path, buildJsonObject {
                put("action", operation)
                put("reason", reason)
                put("waive_points", waive)
                if (operation == "reduce") requireNotNull(reduction).writeTo(this)
            })
            reload()
        }
    }
}
