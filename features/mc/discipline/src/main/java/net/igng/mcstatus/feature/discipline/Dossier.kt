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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val appealLabels = mapOf("open" to "申诉中", "ai_reviewed" to "待复审", "upheld" to "维持原判",
    "reduced" to "已减刑", "overturned" to "已撤销")
private val visibility = mapOf("internal_note" to "内部备注", "internal_evidence" to "内部证据", "case_record" to "公开说明")

@Composable
internal fun Upload(repo: DisciplineRepository, code: String, files: List<String>, uploading: (Boolean) -> Unit, set: (List<String>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            uploading(true)
            error = null
            runSuspendCatching {
                withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    val mime = resolver.getType(uri) ?: error("未知文件类型")
                    val out = ByteArrayOutputStream()
                    resolver.openInputStream(uri)?.use { stream ->
                        val chunk = ByteArray(8192)
                        while (true) {
                            val count = stream.read(chunk)
                            if (count < 0) break
                            require(out.size() + count <= 25 * 1024 * 1024) { "移动端单次上传最多 25 MB" }
                            out.write(chunk, 0, count)
                        }
                    } ?: error("无法读取附件")
                    val extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
                    repo.upload(code, "evidence.$extension", mime, out.toByteArray())
                }
            }.onSuccess { set((files + it).distinct()) }.onFailure { error = it.message ?: "上传失败" }
            busy = false
            uploading(false)
        }
    }
    IgngButton("上传证据 · ${files.size}", { picker.launch(arrayOf("image/*", "video/*", "audio/*")) }, compact = true,
        enabled = !busy && files.size < 20, loading = busy, style = IgngButtonStyle.Secondary)
    files.forEachIndexed { i, id -> IgngButton("移除附件 ${i + 1}", { set(files - id) }, compact = true, style = IgngButtonStyle.Secondary) }
    error?.let { McCaption(it) }
}

@Composable
internal fun Dossier(repo: DisciplineRepository, code: String, admin: Boolean, ticket: (Int) -> Unit, reload: () -> Unit) {
    var tab by rememberSaveable(code) { mutableStateOf("概览") }
    McLoad(code, { repo.detail(code, admin) }) { data ->
        val row = data.obj("case")
        val access = data.obj("access")
        val write = admin && access.flag("can_manage_discipline")
        val state = row.text("status")
        val decision = write && state in setOf("draft", "evaluating", "pending_approval")
        val tabs = buildList {
            add("概览")
            add("材料")
            if (admin) add("聊天")
            if (decision) add("裁定")
            add("申诉")
            add("执行")
            if (admin) add("操作记录")
        }
        McHeading(row.text("title"))
        McCaption("$code · ${row.text("server_name")} · ${statuses[state]} · 规则 v${row.num("rulebook_version")}")
        val selected = tab.takeIf { it in tabs } ?: "概览"
        McChoices(tabs.associateWith { it }, selected) { tab = it }
        when (selected) {
            "概览" -> {
                if (admin && row.num("source_ticket_id") > 0) IgngButton("来源工单 #${row.num("source_ticket_id")}",
                    { ticket(row.num("source_ticket_id")) }, compact = true)
                if (admin) McCaption("${row.text("creator_name")} · ${row.date("created_at")} 立案")
                row.rows("groups").forEach { group ->
                    McHeading(group.text("name"))
                    group.rows("subjects").forEach {
                        McCaption("${it.text("mc_username")} · 既往违规 ${it.num("prior_offense_count")} 次 · 记分 ${it.num("prior_points")}")
                    }
                    group.rows("decisions").forEach {
                        McCaption("${it.text("mc_username")} · ${it.penalty()} · ${it.text("reason_text")}")
                    }
                }
                row.rows("cited_rules").forEach { McCaption("${it.text("code")} ${it.text("title")} · ${it.text("summary")}") }
                row.rows("sanctions").forEach {
                    McHeading("${it.text("mc_username")} · ${it.penalty()}")
                    McCaption("${syncLabels[it.text("sync_status")].orEmpty()} · ${it.date("starts_at")} 至 ${it.date("ends_at")}")
                }
                if (!admin && row.flag("can_appeal")) IgngButton("发起申诉", { tab = "申诉" })
                val canRestore = state == "voided" && row.text("enforced_at").isBlank() &&
                    (access.flag("is_owner") || data.num("operator_id") == row.num("creator_user_id"))
                if (write && (decision || canRestore)) Groups(repo, code, row, reload)
            }
            "材料" -> {
                if (row.rows("messages").isEmpty()) McCaption("暂无材料")
                row.rows("messages").forEach { msg ->
                    IgngTile(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                        McCaption("${msg.text("sender_real_name").ifBlank { msg.text("sender_label") }} · ${msg.date("created_at")}")
                        visibility[msg.text("visibility")]?.let { McHeading(it) }
                        Text(msg.text("content"), color = IgngTheme.colors.textPrimary)
                        if (write && msg.num("legacy_evidence_pending") > 0) {
                            McLoad(msg.num("id"), { repo.evidence(code, msg.num("id")) }) { review ->
                                review.rows("evidence").forEach { file ->
                                    McCaption("旧附件 · ${file.text("media_id")} · ${file.text("status")}")
                                    if (state in setOf("draft", "evaluating") && file.text("status") in setOf("verified_owner", "verified_report")) {
                                        CaseButton("补建证据引用", confirm = "已验证附件来源，补建后将重新取证。") {
                                            repo.act(code, "evidence/${msg.num("id")}", buildJsonObject { put("media_id", file.text("media_id")) })
                                            reload()
                                        }
                                    }
                                }
                            }
                        }
                        msg.rows("attachments").forEach { attachment ->
                            McPrivateMedia(attachment.text("original_name").ifBlank { "查看证据" }, attachment.text("mime_type")) {
                                repo.download(msg.num("id"), attachment.text("id"), it)
                            }
                        }
                    }
                }
                if (write && state != "voided") NewMessage(repo, code, row, reload)
            }
            "聊天" -> {
                McCaption("仅供核查，聊天记录未经验证")
                if (data.rows("recent_chatlogs").isEmpty()) McCaption("暂无可用记录")
                data.rows("recent_chatlogs").forEach { msg ->
                    McCaption("${msg.text("player_name")} · ${msg.date("sent_at")}")
                    Text(msg.text("content"), color = IgngTheme.colors.textPrimary)
                }
            }
            "裁定" -> Verdict(repo, row, access.flag("can_approve_high_risk_verdict"), reload)
            "申诉" -> {
                if (!admin) PlayerAppeal(repo, code, row, reload)
                if (row.rows("appeals").isEmpty()) McCaption("暂无申诉记录")
                row.rows("appeals").forEach { appeal ->
                    McHeading("第 ${appeal.num("round_no")} 轮 · ${appealLabels[appeal.text("status")].orEmpty()}")
                    Text(appeal.text("reason"), color = IgngTheme.colors.textPrimary)
                    McCaption(appeal.text("resolution_note"))
                    if (write && appeal.text("status") in setOf("open", "ai_reviewed")) {
                        val sanction = row.rows("sanctions").find { it.num("id") == appeal.num("sanction_id") }
                        AppealResolution(repo, code, appeal, sanction, reload)
                    }
                }
            }
            "执行" -> {
                if (row.rows("sanctions").isEmpty()) McCaption("暂无执行记录")
                row.rows("sanctions").forEach { sanction ->
                    McHeading("${sanction.text("mc_username")} · ${sanction.penalty()}")
                    McCaption("${syncLabels[sanction.text("sync_status")]} · 记分 ${sanction.num("violation_points")} · ${sanction.date("last_synced_at")}")
                    sanction.rows("execution_actions").forEach {
                        McCaption("${it.text("action_type")} · ${it.text("status")} · 队列 ${it.text("queue_id")} · LiteBans ${it.text("litebans_id")}")
                    }
                    if (write) Adjust(repo, code, sanction, reload)
                }
            }
            "操作记录" -> row.rows("events").forEach { event ->
                McCaption("${event.date("created_at")} · ${event.text("actor_name")} · ${event.text("event_type")}")
                Text(event.text("reason"), color = IgngTheme.colors.textPrimary)
            }
        }
    }
}

@Composable
private fun NewMessage(repo: DisciplineRepository, code: String, row: JsonObject, reload: () -> Unit) {
    var kind by remember { mutableStateOf("internal_note") }
    var text by remember { mutableStateOf("") }
    var files by remember { mutableStateOf(listOf<String>()) }
    var uploading by remember { mutableStateOf(false) }
    var appeal by remember { mutableStateOf("") }
    if (row.text("status") in setOf("draft", "evaluating", "appealing")) {
        McChoices(visibility, kind) { kind = it }
    }
    val appeals = row.rows("appeals").filter { it.text("status") in setOf("open", "ai_reviewed") }
    if (appeals.isNotEmpty()) McChoices(mapOf("" to "案件材料") + appeals.associate { it.text("id") to "第 ${it.num("round_no")} 轮申诉" }, appeal) { appeal = it }
    IgngTextField(text, { text = it }, visibility[kind].orEmpty(), singleLine = false, minLines = 3)
    Upload(repo, code, files, { uploading = it }) { files = it }
    CaseButton("提交材料", !uploading && (text.isNotBlank() || files.isNotEmpty()) && (row.text("status") != "appealing" || kind == "internal_note" || appeal.isNotBlank()),
        if (kind == "case_record") "内容对涉案玩家可见。请核实不含不应公开的个人资料。" else null) {
        repo.act(code, "messages", buildJsonObject {
            put("visibility", kind)
            put("content", text)
            put("attachments", JsonArray(files.map(::JsonPrimitive)))
            if (appeal.isNotBlank()) put("appeal_id", appeal.toInt())
        })
        reload()
    }
}

@Composable
private fun PlayerAppeal(repo: DisciplineRepository, code: String, row: JsonObject, reload: () -> Unit) {
    val choices = row.rows("appeal_choices").filter { it.flag("can_appeal") }
    if (choices.isEmpty()) { McCaption("当前没有可申诉的处分"); return }
    var selected by remember { mutableStateOf(choices.first().text("sanction_id")) }
    var reason by remember { mutableStateOf("") }
    var files by remember { mutableStateOf(listOf<String>()) }
    var uploading by remember { mutableStateOf(false) }
    McChoices(choices.associate { it.text("sanction_id") to "${it.text("mc_username")} #${it.text("sanction_id")}" }, selected) { selected = it }
    val item = choices.first { it.text("sanction_id") == selected }
    McCaption("剩余 ${item.num("max_rounds") - item.num("rounds_used")} 次申诉")
    IgngTextField(reason, { reason = it }, "申诉理由（10–6000 字）", singleLine = false, minLines = 4)
    Upload(repo, code, files, { uploading = it }) { files = it }
    CaseButton("提交申诉", !uploading && reason.trim().length in 10..6000, "请确认申诉对象和证据，本次提交将占用一次申诉机会。") {
        repo.appeal(code, buildJsonObject {
            put("sanction_id", selected.toInt())
            put("reason", reason.trim())
            put("attachments", JsonArray(files.map(::JsonPrimitive)))
        })
        reload()
    }
}
