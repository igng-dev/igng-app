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

internal fun reorder(items: List<Obj>, from: Int, to: Int): List<Obj> {
    if (from !in items.indices || to !in items.indices) return emptyList()
    val order = items.toMutableList()
    order.add(to, order.removeAt(from))
    return order.mapIndexedNotNull { i, item ->
        if (item.num("order") == i) null else obj("id" to item.id, "order" to i)
    }
}

@Composable internal fun Studio.Directory() {
    var creating by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Obj?>(null) }
    var delete by remember { mutableStateOf<Obj?>(null) }
    var history by remember { mutableStateOf<Obj?>(null) }
    var extras by rememberSaveable { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    val parent = book.children().find { it.id == folder }
    val gallery = book.gallery
    val entries = if (extras) book.rows("nodes").filter { it.str("space") == "SUPPLEMENTAL" }.sortedBy { it.num("order") }
        else book.children(folder)
    val canChange = !busy && !offline
    Column(Modifier.padding(horizontal = 16.dp)) {
        Strip {
            Action("目录", main = !extras) { extras = false; folder = "" }
            Action("角色与设定", main = extras) { extras = true; folder = "" }
            listOf(Panel.PROFILE, Panel.NOTES, Panel.REVIEW, Panel.ACCESS, Panel.STATS, Panel.EXPORT, Panel.QUEUE).forEach {
                Action(it.label, !busy) { panel = it }
            }
        }
        Strip {
            if (extras) {
                Action("新建角色", canChange, true) { creating = "CHARACTER" }
                Action("新建设定", canChange) { creating = "LORE" }
            } else {
                if (parent != null) Action("‹ 全部") { folder = "" }
                if (!gallery) Action("新建章节", canChange, true) { creating = "CHAPTER" }
                if (parent == null) Action(if (gallery) "新建一话" else "新建分卷", canChange, gallery) { creating = "FOLDER" }
                if (gallery && parent != null) AddPages()
            }
            Action("刷新", !busy) { perform { open() } }
        }
        if (parent != null) Heading(parent.name + " · " + entries.size + if (gallery) " 页" else " 章")
        if (entries.size > 8 || searchText.isNotEmpty()) IgngTextField(searchText, { searchText = it }, "在当前目录查找")
        if (entries.isEmpty()) Hint(if (gallery && parent != null) "选择图片，按顺序上传到这一话。" else "这里还没有内容。")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(entries, key = { _, row -> row.id }) { index, row ->
                if (!row.name.contains(searchText, true)) return@itemsIndexed
                IgngInteractiveTile({
                    if (!busy) when (row.kind) {
                        "FOLDER" -> folder = row.id
                        "IMAGE" -> selected = row
                        else -> perform { edit(row.id) }
                    }
                }, Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (row.kind == "IMAGE") Artwork(row.str("mediaId"), Modifier.size(72.dp))
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Heading(row.name.ifEmpty { "未命名" })
                            Hint(when (row.kind) {
                                "FOLDER" -> if (gallery) "整话 · " + book.children(row.id).size + " 页" else "分卷"
                                "CHARACTER" -> "角色卡"
                                "LORE" -> "设定"
                                "IMAGE" -> "第 " + (index + 1) + " 页"
                                else -> row.str("chars").ifBlank { "0" } + " 字"
                            })
                        }
                        Action("更多", !busy) { selected = row }
                    }
                }
            }
        }
    }
    if (creating.isNotEmpty()) {
        var name by rememberSaveable { mutableStateOf("") }
        val kind = creating
        val id = rememberSaveable(kind) { (when (kind) { "CHARACTER" -> "sup-c-"; "LORE" -> "sup-l-"; else -> "" }) + uuid() }
        AlertDialog(onDismissRequest = { creating = "" }, title = { Heading("新建内容") },
            text = { Column { IgngTextField(name, { name = it }, "名称"); Hint(notice) } },
            confirmButton = { Action("创建", name.isNotBlank() && canChange) {
                perform {
                    val node = obj("id" to id, "parentId" to folder.ifBlank { null }, "kind" to kind,
                        "order" to ((entries.maxOfOrNull { it.num("order") } ?: -1) + 1),
                        "space" to if (extras) "SUPPLEMENTAL" else "BODY", "name" to name.trim())
                    save(listOf(when (kind) {
                        "CHAPTER" -> node.change("blocks" to listOf(paragraph()), "formatVersion" to 2)
                        "CHARACTER" -> node.change("role" to "OTHER", "hiddenEntries" to emptyList<String>())
                        "LORE" -> node.change("contents" to emptyList<String>())
                        else -> node
                    }))
                    creating = ""
                    if (kind == "FOLDER") folder = id else edit(id)
                }
            } }, dismissButton = { Action("取消") { creating = "" } })
    }
    selected?.let { row ->
        val index = entries.indexOf(row)
        var name by remember(row.id) { mutableStateOf(row.name) }
        fun applyChanges(changes: List<Obj>) {
            selected = null
            perform { save(changes) }
        }
        AlertDialog(onDismissRequest = { selected = null }, title = { Heading("管理内容") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                if (row.kind == "IMAGE") Artwork(row.str("mediaId"), Modifier.fillMaxWidth().height(280.dp))
                IgngTextField(name, { name = it }, "名称")
                Strip {
                    Action("重命名", name.isNotBlank() && name != row.name && canChange) {
                        applyChanges(listOf(obj("id" to row.id, "name" to name.trim())))
                    }
                    Action("上移", index > 0 && canChange) { applyChanges(reorder(entries, index, index - 1)) }
                    Action("下移", index < entries.lastIndex && canChange) { applyChanges(reorder(entries, index, index + 1)) }
                }
                if (row.kind == "IMAGE" || row.kind == "CHAPTER") {
                    Hint("移动到")
                    Strip {
                        val folders = book.children().filter { it.kind == "FOLDER" }
                        (if (gallery) folders else listOf(obj("name" to "根目录")) + folders).filter { it.id != folder }.forEach { target ->
                            Action(target.name, canChange) {
                                val next = (book.children(target.id).maxOfOrNull { it.num("order") } ?: -1) + 1
                                applyChanges(listOf(obj("id" to row.id, "parentId" to target.id.ifEmpty { null }, "order" to next)))
                            }
                        }
                    }
                }
                if (gallery && row.kind == "FOLDER") Action("话数与作者的话") {
                    selected = null
                    perform { edit(row.id) }
                }
                Action("历史版本", canChange) {
                    selected = null
                    perform { history = query("history", row.id) }
                }
                Action("删除", canChange && (row.kind != "FOLDER" || book.children(row.id).isEmpty())) {
                    selected = null
                    delete = row
                }
                if (row.kind == "FOLDER" && book.children(row.id).isNotEmpty()) Hint("请先移走或删除目录内的内容。")
            } }, confirmButton = { Action("完成") { selected = null } })
    }
    delete?.let { row ->
        Confirm("删除「" + row.name + "」？", "云端草稿中的这条内容将被移除。", { delete = null }) {
            perform { save(delete = listOf(row.id)) }
        }
    }
    history?.let { result ->
        var restore by remember { mutableStateOf<Obj?>(null) }
        AlertDialog(onDismissRequest = { history = null }, title = { Heading("历史版本") },
            text = { LazyColumn {
                if (result.rows("revisions").isEmpty()) item { Hint("暂无历史版本") }
                items(result.rows("revisions")) { revision ->
                    Heading(revision.name + " · v" + revision.str("version"))
                    Hint(revision.str("createdAt").take(10) + " " + revision.str("preview"))
                    Action("恢复此版本") { restore = revision }
                }
            } }, confirmButton = { Action("关闭") { history = null } })
        restore?.let { rev ->
            Confirm("恢复历史版本？", "当前云端草稿将被替换，已发布内容不变。", { restore = null }) {
                history = null
                perform {
                    send("restore", obj("nodeRevisionId" to rev.num("id"), "workVersion" to book.num("version"), "baseVersion" to result.num("currentVersion")), result.str("nodeId"))
                    open()
                }
            }
        }
    }
}
