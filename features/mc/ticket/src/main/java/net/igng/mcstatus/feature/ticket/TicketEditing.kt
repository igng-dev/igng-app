package net.igng.mcstatus.feature.ticket

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.igng.core.data.runSuspendCatching
import net.igng.core.designsystem.*
import net.igng.mcstatus.common.*
import net.igng.mcstatus.core.data.*
import net.igng.mcstatus.core.model.IgngFormatters

internal val standardRule = TicketAccessRule(targetGroupEnabled = false, scope = "staff", groupCodes = ticketStaff.keys.toList())
internal val standardPolicy = TicketAccessPolicy(standardRule, standardRule, standardRule)

internal fun TicketAccessRule.label(): String {
    val rule = normalized()
    val audience = when (rule.scope) {
        "public" -> "公开"
        "owner" -> "仅服主"
        "staff" -> rule.groupCodes.joinToString("、") { ticketStaff[it] ?: it }
        else -> "不可用"
    }
    return audience + if (rule.targetGroupEnabled) " + 涉事玩家" else ""
}

@Composable
internal fun TicketPolicyEditor(
    policy: TicketAccessPolicy,
    allowManage: Boolean,
    onChange: (TicketAccessPolicy) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    IgngGroupedSection(title = "权限分配", actionLabel = if (expanded) "收起" else "调整", onAction = { expanded = !expanded }) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (expanded && allowManage) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IgngButton("默认权限", { onChange(standardPolicy) }, compact = true, style = IgngButtonStyle.Secondary)
                    IgngButton("仅服主", {
                        val rule = TicketAccessRule(scope = "owner", targetGroupEnabled = false)
                        onChange(TicketAccessPolicy(rule, rule, rule))
                    }, compact = true, style = IgngButtonStyle.Secondary)
                }
            }
            listOf("查看" to policy.view, "参与" to policy.participate, "管理" to policy.manage).forEachIndexed { index, (title, raw) ->
                val rule = raw.normalized()
                fun change(next: TicketAccessRule) = onChange(when (index) {
                    0 -> policy.copy(view = next)
                    1 -> policy.copy(participate = next)
                    else -> policy.copy(manage = next)
                })
                McCaption("$title · ${rule.label()}")
                if (expanded && (allowManage || index != 2)) {
                    McChoices(mapOf("owner" to "仅服主", "staff" to "指定管理组", "public" to "公开"), rule.scope.orEmpty()) {
                        change(rule.copy(scope = it, groupCodes = if (it == "staff") standardRule.groupCodes else emptyList()))
                    }
                    if (rule.scope == "staff") {
                        ticketStaff.forEach { (key, label) ->
                            Toggle(label, key in rule.groupCodes) { checked ->
                                change(rule.copy(groupCodes = if (checked) rule.groupCodes + key else rule.groupCodes - key))
                            }
                        }
                    }
                    Toggle("包含涉事玩家", rule.targetGroupEnabled) { change(rule.copy(targetGroupEnabled = it)) }
                }
            }
            if (expanded && !allowManage) McCaption("仅发起人和服主可调整管理组")
        }
    }
}

@Composable
private fun Toggle(title: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        McHeading(title)
        IgngSwitch(checked = checked, onCheckedChange = change)
    }
}

@Composable
internal fun TicketEditor(
    ticket: TicketDetailDto,
    dismiss: () -> Unit,
    save: suspend (TicketDetailDto, UpdateTicketPayload) -> Unit,
) {
    // Keep the original ETag while editing even when the background refresh finishes.
    val original = remember { ticket }
    var title by remember { mutableStateOf(original.title) }
    var type by remember { mutableStateOf(original.type) }
    val players = original.targets.joinToString(", ") { it.mcUsername }
    var names by remember { mutableStateOf(players) }
    var policy by remember { mutableStateOf(original.accessPolicy) }
    var error by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    IgngDetailSheet({ if (!sending) dismiss() }, "编辑工单", scrollable = true) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            IgngTextField(title, { title = it }, "标题")
            McChoices(mapOf("report" to "举报", "appeal" to "申诉", "feedback" to "反馈"), type) { type = it }
            IgngTextField(names, { names = it }, "涉事玩家", placeholder = "多个游戏角色名以逗号分隔")
            val targets = names.split(',', '，').map(String::trim).filter(String::isNotBlank).distinct()
            if (original.canManagePolicy) TicketPolicyEditor(policy, original.canManageAdminPolicy) { policy = it }
            val invalid = if (policy != original.accessPolicy) policy.validationError(targets.isNotEmpty()) else null
            (invalid ?: error)?.let { Text(it, color = IgngTheme.colors.danger) }
            IgngButton("保存修改", {
                scope.launch {
                    sending = true
                    runSuspendCatching {
                        save(original, UpdateTicketPayload(
                            title = title.trim(),
                            ticketType = type.takeIf { it != original.type },
                            targets = targets.takeIf { names != players },
                            accessPolicy = policy.takeIf { it != original.accessPolicy },
                        ))
                    }.onSuccess { dismiss() }.onFailure { error = it.message ?: "修改失败，请刷新重试" }
                    sending = false
                }
            }, Modifier.fillMaxWidth(), enabled = !sending && title.isNotBlank() && invalid == null, loading = sending)
        }
    }
}

@Composable
internal fun MessageEditor(
    message: TicketMessageDto,
    id: Int,
    repository: TicketRepository,
    editable: Boolean,
    dismiss: () -> Unit,
    changed: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(message.content) }
    var before by remember { mutableStateOf<Long?>(null) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    IgngDetailSheet(dismiss, "消息记录", scrollable = true) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (editable) {
                IgngTextField(text, { text = it }, "编辑自己的消息", singleLine = false, minLines = 3)
                error?.let { Text(it, color = IgngTheme.colors.danger) }
                IgngButton("保存", {
                    scope.launch {
                        sending = true
                        runSuspendCatching { repository.editMessage(id, message, text.trim()) }
                            .onSuccess { changed(); dismiss() }
                            .onFailure { error = it.message ?: "修改失败" }
                        sending = false
                    }
                }, enabled = text.isNotBlank() && !sending && text.trim() != message.content, loading = sending)
            }
            if (message.editCount > 0) {
                McHeading("历史版本")
                McLoad(before ?: 0L, { repository.revisions(id, message.id, before) }) { page ->
                    page.revisions.forEach {
                        McCaption(IgngFormatters.formatIsoDateTime(it.created))
                        Text(it.content, color = IgngTheme.colors.textPrimary)
                    }
                    page.before?.let { IgngButton("更早的版本", { before = it }, compact = true) }
                    if (before != null) IgngButton("回到最新", { before = null }, compact = true)
                }
            }
        }
    }
}
