package net.igng.ink.feature.creator

import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import net.igng.core.designsystem.*

private val visibilityOptions = mapOf("PRIVATE" to "仅自己", "PARTIAL" to "部分可见", "PUBLIC" to "公开")

@Composable private fun Studio.Rights(accepted: Boolean, change: (Boolean) -> Unit) {
    val meta = book.sub("metadata")
    Heading("Ink 用户协议与授权说明")
    Hint("当前授权 · " + meta.str("license").ifBlank { "尚未选择" })
    Hint("全书正文、插图、角色与设定共用一个许可。请在授权说明中标明第三方内容，外部素材库遵循其各自的协议。首次发布后授权将锁定，已合法授出的 CC 许可不可撤回。")
    if (meta.str("isDerivative") == "true") Hint("二创授权仅覆盖你新增的表达，不包含原作版权。")
    if (meta.str("creationOrigin") == "REPRINT") Hint("请确认原作署名、来源和转载依据真实有效。未获公开传播权时仅限私有或小范围共读。")
    Toggle("我已阅读并同意上述说明，确认拥有所选范围内的发布和授权权利", accepted, change)
}

@Composable internal fun Studio.Submit() {
    val first = book.num("publicEditionVersion") == 0
    var scope by remember { mutableStateOf(book.str("visibility").ifBlank { "PRIVATE" }) }
    var metadata by remember { mutableStateOf(first) }
    var reviewOnly by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var notes by remember { mutableStateOf(emptySet<Int>()) }
    var essays by remember { mutableStateOf(emptyList<Obj>()) }
    var accepted by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(emptySet<String>()) }
    var ready by remember { mutableStateOf(false) }
    val version = book.num("version")
    val rows = book.rows("nodes").filter { it.kind != "IMAGE" && (book.gallery || it.kind != "FOLDER") }
    LaunchedEffect(Unit) {
        perform {
            dirty = rows.filter { shelf.read("node_" + work + "_" + it.id)?.str("dirty") == "true" }.map { it.id }.toSet()
            essays = query("essays").rows("essays")
            ready = true
        }
    }
    Form {
        Heading(book.title)
        Hint("将提交云端草稿 v$version。未同步的本机内容不会发布。")
        if (first) {
            Toggle("只送审所选内容，暂不发布", reviewOnly) { reviewOnly = it; metadata = !it }
            if (!reviewOnly) Choices(scope, visibilityOptions) { scope = it; accepted = false }
        } else Hint("当前范围 · " + visibilityOptions[scope])
        if (!reviewOnly) Toggle("包含作品资料", metadata) { metadata = it }
        if (book.gallery) Hint("漫画按整话提交。跨话移动过的画页会连同原话和目标话一起送审。")
        if (dirty.isNotEmpty()) Hint("有 " + dirty.size + " 项尚未同步，请先打开对应内容解决冲突或重试。")
        Strip {
            Action("全选可提交内容") { selected = rows.map { it.id }.toSet() - dirty }
            Action("清空") { selected = emptySet(); notes = emptySet() }
        }
        rows.forEach { row ->
            if (row.id in dirty) Hint(row.name + " · 未同步")
            else Toggle(row.name, row.id in selected) { selected = if (it) selected + row.id else selected - row.id }
        }
        if (essays.isNotEmpty() && !reviewOnly) {
            Heading("随笔")
            essays.forEach { essay ->
                val id = essay.num("id")
                Toggle(essay.str("title").ifEmpty { "未命名随笔" }, id in notes) { notes = if (it) notes + id else notes - id }
            }
        }
        Rights(accepted) { accepted = it }
        IgngButton("核对提交内容", { confirm = true }, Modifier.fillMaxWidth(),
            enabled = ready && !busy && accepted && (selected.isNotEmpty() || metadata || (!reviewOnly && notes.isNotEmpty())))
    }
    if (confirm) Confirm(if (reviewOnly) "仅提交审核？" else "确认提交发布？",
        "内容 " + selected.size + " 项，随笔 " + (if (reviewOnly) 0 else notes.size) + " 篇。" +
            (if (metadata) "包含作品资料。" else "") + (if (reviewOnly) "暂不发布。" else "范围为" + visibilityOptions[scope] + "。"),
        { confirm = false }) {
        perform {
            val payload = obj("version" to version, "metadata" to metadata, "nodeIds" to selected,
                "essayIds" to if (reviewOnly) emptySet() else notes, "rightsAccepted" to accepted,
                "reviewOnly" to reviewOnly)
            val selection = if (first && !reviewOnly) payload.change("targetVisibility" to scope) else payload
            val pendingKey = "submit_$work"
            val last = shelf.read(pendingKey)
            val requestId = if (last?.sub("selection") == selection) last.id else uuid()
            shelf.put(pendingKey, obj("id" to requestId, "selection" to selection))
            send("submit", selection.change("idempotencyKey" to requestId))
            shelf.put(pendingKey, obj())
            open(target = Panel.REVIEW)
            notice = "已提交，请查看审核记录与发布状态"
        }
    }
}

@Composable internal fun Studio.Reviews() {
    var tab by remember { mutableStateOf("processing") }
    var next by remember { mutableStateOf("") }
    var cards by remember { mutableStateOf(emptyList<Obj>()) }
    var detail by remember { mutableStateOf<Obj?>(null) }
    var withdraw by remember { mutableStateOf(false) }
    var appeal by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }
    var grounds by remember { mutableStateOf("MISREAD") }
    suspend fun reload(more: Boolean = false) {
        val page = query("reviews", null, "workId" to work.toString(), "tab" to tab, "cursor" to next.takeIf { more })
        cards = (if (more) cards else emptyList()) + page.rows("submissions")
        next = page.str("nextCursor")
    }
    LaunchedEffect(Unit) { perform { reload() } }
    Form {
        val snap = detail
        if (snap == null) {
            Choices(tab, mapOf("processing" to "处理中", "action" to "需处理", "history" to "历史记录")) {
                if (!busy) { tab = it; cards = emptyList(); perform { reload() } }
            }
            if (!busy && cards.isEmpty()) Hint("这里暂无审核记录")
            cards.forEach { card ->
                IgngInteractiveTile({ perform {
                    check(card.str("snapshotId").isNotEmpty()) { "该记录暂无审核快照" }
                    detail = query("submission", card.id)
                    reason = ""
                } }, Modifier.fillMaxWidth()) {
                    Heading(card.str("displayName"))
                    Hint(card.str("resourceTypeLabel") + " · " + card.str("status") + " · " + card.str("createdAt").take(10))
                    Hint(card.str("reason"))
                }
            }
            if (next.isNotBlank()) Action("加载更多", !busy) { perform { reload(true) } }
            Action("刷新", !busy) { perform { reload() } }
        } else {
            Action("‹ 全部记录") { detail = null }
            Heading(snap.str("displayName") + " · v" + snap.str("version"))
            Hint(snap.str("status") + " · " + snap.str("createdAt").take(10))
            Hint(snap.str("reason").ifBlank { snap.sub("disposition").str("reason") })
            val payload = snap.sub("snapshotPayload")
            Text(payload.summary().ifBlank { payload.str("markdown").ifBlank { payload.str("description") } },
                style = IgngTheme.type.body, color = IgngTheme.colors.textPrimary)
            val snapshot = snap.num("snapshotId").takeIf { it > 0 } ?: snap.num("targetId")
            if (snap.sub("actions").str("canWithdraw") == "true") Action("撤回审核", !busy) { withdraw = true }
            if (withdraw) Confirm("撤回这次审核？", "草稿将保留，可编辑后再次提交。", { withdraw = false }) {
                perform {
                    send("withdraw", obj("snapshotId" to snapshot, "resourceId" to snap.str("resourceId"),
                        "resourceType" to snap.str("resourceType")))
                    detail = null
                    reload()
                }
            }
            if (snap.sub("actions").str("canAppeal") == "true") {
                Choices(grounds, mapOf("MISREAD" to "内容误读", "CONTEXT" to "上下文", "WRONG_RULE" to "条款不适用",
                    "HAVE_PROOF" to "有证明", "OTHER" to "其他")) { grounds = it }
                IgngTextField(reason, { reason = it }, "申诉理由", singleLine = false, minLines = 4)
                Action("提交申诉", !busy && reason.isNotBlank(), true) { appeal = true }
                if (appeal) Confirm("提交申诉？", "申诉将进入自动复核，请确认已写清理由。", { appeal = false }) {
                    perform {
                        send("appeal", obj("targetType" to "SNAPSHOT", "targetId" to snapshot, "reason" to reason, "grounds" to grounds))
                        detail = null
                        reload()
                        notice = "申诉已提交"
                    }
                }
            }
        }
    }
}

@Composable internal fun Studio.Access() {
    var visibility by remember { mutableStateOf(book.str("visibility")) }
    var accepted by remember { mutableStateOf(false) }
    var download by remember { mutableStateOf(book.sub("download").str("allowedForReaders") == "true") }
    var consent by remember { mutableStateOf(false) }
    var names by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var hide by remember { mutableStateOf(false) }
    var people by remember { mutableStateOf(emptyList<Obj>()) }
    var invites by remember { mutableStateOf(emptyList<Obj>()) }
    var links by remember { mutableStateOf(emptyList<Obj>()) }
    suspend fun loadPeople() {
        people = query("viewers").rows("viewers")
        invites = query("invites").rows("invites")
        links = query("links").rows("links")
    }
    val partial = book.str("visibility") == "PARTIAL"
    LaunchedEffect(partial) { if (partial) perform { loadPeople() } }
    Form {
        Heading("谁可以阅读")
        Choices(visibility, visibilityOptions) { visibility = it; accepted = false }
        if (visibility != book.str("visibility")) {
            Rights(accepted) { accepted = it }
            Action("更新可见范围", !busy && accepted, true) {
                perform {
                    send("visibility", obj("visibility" to visibility, "rightsAccepted" to accepted))
                    open()
                }
            }
        }
        if (partial) {
            Heading("已授权读者")
            people.forEach { person ->
                Action("移除 " + person.str("username"), !busy) {
                    perform { send("removeViewer", id = person.id.ifEmpty { person.str("userId") }); loadPeople() }
                }
            }
            IgngTextField(names, { names = it }, "邀请用户名 · 逗号分隔")
            Action("发送阅读邀请", names.isNotBlank() && !busy) {
                perform {
                    val result = send("invite", obj("usernames" to names.parts()))
                    notice = "已发送 " + result.num("sent") + " 份邀请"
                    loadPeople()
                }
            }
            invites.filter { it.str("status") == "PENDING" }.forEach { invite ->
                Action("撤回邀请 " + invite.str("username"), !busy) {
                    perform { send("revoke", id = invite.id); loadPeople() }
                }
            }
            Action("生成 24 小时单次邀请链接", !busy) {
                perform {
                    url = send("link", obj("expiresInHours" to 24, "maxUses" to 1)).str("inviteUrl")
                    loadPeople()
                }
            }
            if (url.isNotBlank()) androidx.compose.foundation.text.selection.SelectionContainer { Text(url) }
            links.filter { it.str("status") == "ACTIVE" }.forEach { link ->
                Action("撤销链接 " + link.str("tokenPrefix"), !busy) {
                    perform { send("unlink", id = link.id); url = ""; loadPeople() }
                }
            }
        }
        Heading("离线阅读")
        Toggle("允许读者下载", download) { download = it; consent = false }
        Toggle("我确认拥有相应授权，了解已下载的文件无法收回", consent) { consent = it }
        Action("保存下载设置", !busy && consent) {
            perform {
                send("download", obj("allowDownload" to download, "consentAccepted" to consent))
                open()
            }
        }
        if (book.num("publicEditionVersion") > 0) IgngButton("下架作品", { hide = true }, style = IgngButtonStyle.Danger)
        if (hide) Confirm("确认下架作品？", "读者将无法继续在线阅读本作。", { hide = false }) {
            perform { send("unpublish"); open() }
        }
    }
}

@Composable internal fun Studio.Analytics() {
    var range by remember { mutableStateOf("30d") }
    var result by remember { mutableStateOf(obj()) }
    LaunchedEffect(range) { perform { result = query("analytics", null, "range" to range) } }
    val overview = result.sub("overview")
    val period = overview.sub("period")
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Choices(range, mapOf("7d" to "近 7 天", "30d" to "近 30 天", "90d" to "近 90 天", "all" to "累计")) {
                if (!busy) range = it
            }
            if (result.str("published") == "false") Hint("发布作品后可以查看阅读数据。")
            if (overview.isNotEmpty()) {
                Heading("累计读者 " + overview.str("totalReaders") + " · 阅读 " + overview.str("totalViews"))
                Hint("收藏 " + overview.str("shelfCount") + " · 下载 " + overview.str("downloadCount"))
                Heading("期间新增读者 " + period.str("newReaderUv"))
                Hint("阅读人数 " + period.str("readerUv") + " · 新增收藏 " + period.str("shelfAdds"))
                if (result.str("privacyFolded") == "true") Hint("读者较少，部分明细已按隐私规则隐藏。")
            }
        }
        items(result.rows("chapters")) { chapter ->
            Heading(chapter.name)
            Hint("阅读人数 " + chapter.str("uv") + " · 浏览 " + chapter.str("pv") + " · 完读率 " +
                chapter.str("completionRate").let { if (it.isEmpty()) "—" else "$it%" })
        }
    }
}
