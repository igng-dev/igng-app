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

internal fun String.parts() = split(',', '，', '、', '\n').map { it.trim() }.filter { it.isNotBlank() }.distinct()

@Composable internal fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { change(!value) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(value, change)
        Text(label, style = IgngTheme.type.body, color = IgngTheme.colors.textPrimary)
    }
}

@Composable private fun Studio.Picture(label: String, media: String, width: Int, height: Int, set: (String) -> Unit) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) perform { set(upload(context, uri, width, height)) }
    }
    if (media.isNotBlank()) Artwork(media, Modifier.fillMaxWidth().height(180.dp))
    Strip {
        Action(label, !busy) { picker.launch("image/*") }
        if (media.isNotBlank()) Action("移除", !busy) { set("") }
    }
    if (width > 0) Hint("上传时居中裁剪至 $width × $height")
}

@Composable internal fun Studio.Profile() {
    val original = book.sub("metadata")
    var meta by remember { mutableStateOf(original) }
    var tags by rememberSaveable { mutableStateOf(original.strings("tags").joinToString("，")) }
    var sources by rememberSaveable { mutableStateOf(original.rows("sourceWorks").joinToString("，") { it.name }) }
    @Composable fun field(key: String, label: String, lines: Int = 1) {
        IgngTextField(meta.str(key), { meta = meta.change(key to it) }, label, singleLine = lines == 1, minLines = lines)
    }
    @Composable fun choice(key: String, options: Map<String, String>) {
        Choices(meta.str(key), options) { meta = meta.change(key to it) }
    }
    Form {
        Heading("基本信息")
        Picture("选择封面", meta.str("coverId"), if (book.gallery) 900 else 800, 1200) { meta = meta.change("coverId" to it) }
        field("title", "作品名")
        field("description", "简介", 4)
        IgngTextField(tags, { tags = it }, "题材标签 · 逗号分隔，最多 12 项")
        choice("completion", mapOf("SERIAL" to "连载", "COMPLETED" to "完结", "DISCONTINUED" to "断更"))
        if (book.gallery) choice("galleryFormat", mapOf("COMIC" to "漫画", "COLLECTION" to "画集"))
        Heading("创作与授权")
        if (book.str("originLocked") == "true") Hint("作品来源已锁定")
        else choice("creationOrigin", mapOf("ORIGINAL" to "原创", "REPRINT" to "转载"))
        val reprint = meta.str("creationOrigin") == "REPRINT"
        if (reprint) {
            field("reprintOriginalAuthor", "原作者")
            choice("reprintBasis", mapOf("PUBLIC_DOMAIN" to "公版", "OPEN_LICENSE" to "开放许可",
                "AUTHORIZED" to "授权转载", "PERSONAL_ARCHIVE" to "个人归档"))
            field("reprintSourceUrl", "原作链接")
            field("reprintNote", "授权说明", 2)
        } else {
            Toggle("二次创作", meta.str("isDerivative") == "true") { meta = meta.change("isDerivative" to it) }
            if (meta.str("isDerivative") == "true") {
                IgngTextField(sources, { sources = it }, "原作名称 · 逗号分隔")
                field("derivativeNote", "二创说明")
            }
            Hint("AI 参与程度")
            choice("aiLevel", mapOf("LOW_OR_NONE" to "人工主导", "AI_WRITING" to "人工构思，AI 创作", "AI_FULL" to "AI 主导"))
            if (book.gallery && meta.str("aiLevel") == "AI_WRITING") {
                for ((key, title) in mapOf("aiOutlineMode" to "故事大纲", "aiVisualMode" to "画面构思")) {
                    Hint(title)
                    choice(key, mapOf("HUMAN" to "人工构思", "AI_WISH" to "AI 生成"))
                }
            }
            field("aiDeclaration", "AI 使用说明", 2)
        }
        if (book.str("licenseLocked") == "true") Hint("授权已锁定 · " + meta.str("license"))
        else if (!reprint || meta.str("reprintBasis") == "OPEN_LICENSE") {
            val licenses = mapOf("BY-NC-ND" to "BY-NC-ND", "BY-NC-SA" to "BY-NC-SA", "BY-SA" to "BY-SA")
            choice("license", if (reprint) licenses + ("BY" to "BY") else mapOf("RESERVED" to "保留权利") + licenses)
        }
        field("licenseNote", "授权补充说明")
        field("materialRepo", "素材库链接")
        if (meta.str("materialRepo").isNotBlank()) Action("检查素材库", !busy) {
            perform {
                val result = send("checkRepo", obj("url" to meta.str("materialRepo")))
                notice = result.str("message").ifBlank { result.str("status").ifBlank { "已检查，请核对链接" } }
            }
        }
        IgngButton("保存资料", {
            perform {
                val edits = meta.change("tags" to tags.parts(),
                    "sourceWorks" to sources.parts().map { name -> original.rows("sourceWorks").find { it.name == name } ?: obj("name" to name) })
                save(metadata = Obj(edits.filter { (k, v) -> v != original[k] }))
            }
        }, Modifier.fillMaxWidth(), enabled = !busy && meta.str("title").isNotBlank())
    }
}

internal fun Obj.units() = rows("nodes").filter { it.kind == if (gallery) "FOLDER" else "CHAPTER" }

@Composable private fun Studio.Gate(value: String, set: (String?) -> Unit) {
    Hint("读到指定章节后解锁")
    Choices(value, mapOf("" to "不限制") + book.units().associate { it.id to it.name }) { set(it.ifEmpty { null }) }
}

@Composable private fun Studio.Illustrations(items: List<Obj>, gates: Boolean, replace: (List<Obj>) -> Unit) {
    items.forEachIndexed { index, image ->
        fun update(next: Obj) = replace(items.toMutableList().apply { set(index, next) })
        Artwork(image.str("mediaId"), Modifier.fillMaxWidth().height(160.dp))
        IgngTextField(image.str("caption"), { update(image.change("caption" to it)) }, "图注")
        if (gates) Gate(image.str("revealAfter")) { update(image.change("revealAfter" to it)) }
        Action("移除插图") { replace(items - image) }
    }
    Picture("添加插图", "", 0, 0) { replace(items + obj("id" to uuid(), "mediaId" to it)) }
}

@Composable internal fun Studio.Supplement(session: WritingSession) {
    val node = session.node
    val character = node.kind == "CHARACTER"
    fun set(key: String, value: Any?) = session.update(session.node.change(key to value))
    IgngTextField(node.name, { set("name", it) }, if (character) "角色名" else "设定名")
    if (character) {
        Picture("选择角色封面", node.str("mediaId"), 600, 800) { set("mediaId", it) }
        Choices(node.str("role"), mapOf("MAIN" to "主角", "SUPPORTING" to "配角", "OTHER" to "其他")) { set("role", it) }
        var aliases by remember { mutableStateOf(node.strings("aliases").joinToString("，")) }
        IgngTextField(aliases, { aliases = it; set("aliases", it.parts()) }, "别名 · 逗号分隔")
        IgngTextField(node.str("summary"), { set("summary", it) }, "角色简介", singleLine = false, minLines = 4)
        Illustrations(node.rows("illustrations"), true) { set("illustrations", it) }
    } else {
        IgngTextField(node.str("category"), { set("category", it) }, "分类")
        Gate(node.str("revealAfter")) { set("revealAfter", it) }
    }
    val field = if (character) "hiddenEntries" else "contents"
    val entries = node.rows(field)
    Heading(if (character) "隐藏资料" else "设定条目")
    entries.forEachIndexed { index, item ->
        fun update(key: String, value: Any?) {
            val current = session.node.rows(field).toMutableList()
            if (current.getOrNull(index)?.id == item.id) {
                current[index] = current[index].change(key to value)
                set(field, current)
            }
        }
        if (!character) IgngTextField(item.str("title"), { update("title", it) }, "条目标题")
        IgngTextField(item.str("body"), { update("body", it) }, "内容", singleLine = false, minLines = 4)
        Gate(item.str("revealAfter")) { update("revealAfter", it) }
        if (!character) Illustrations(item.rows("illustrations"), false) { update("illustrations", it) }
        Action("移除条目") { set(field, entries - item) }
    }
    Action("添加条目") { set(field, entries + obj("id" to uuid(), "body" to "")) }
    Strip {
        Action("撤销") { session.step(true) }
        Action("重做") { session.step(false) }
    }
}

@Composable internal fun Studio.Essays() {
    var essays by remember { mutableStateOf(emptyList<Obj>()) }
    var draft by remember { mutableStateOf<Obj?>(null) }
    var deleting by remember { mutableStateOf(false) }
    suspend fun reload() { essays = query("essays").rows("essays") }
    LaunchedEffect(Unit) { perform { reload() } }
    Form {
        val note = draft
        if (note == null) {
            Action("写随笔", !busy, true) { draft = obj("scope" to "WORK") }
            essays.forEach { essay ->
                IgngInteractiveTile({ draft = essay }, Modifier.fillMaxWidth()) {
                    Heading(essay.str("title").ifBlank { "未命名随笔" })
                    Hint(essay.str("targetName").ifBlank { "全书" } + " · " + essay.str("excerpt").take(60))
                }
            }
        } else {
            IgngTextField(note.str("title"), { draft = note.change("title" to it) }, "标题")
            Choices(note.str("scope"), mapOf("WORK" to "全书", "CHAPTER" to if (book.gallery) "单话" else "章节") +
                if (book.gallery) emptyMap() else mapOf("VOLUME" to "分卷")) {
                draft = note.change("scope" to it, "nodeId" to null)
            }
            if (note.str("scope") != "WORK") {
                val targets = if (note.str("scope") == "VOLUME") book.children().filter { it.kind == "FOLDER" } else book.units()
                Choices(note.str("nodeId"), targets.associate { it.id to it.name }) { draft = note.change("nodeId" to it) }
            }
            IgngTextField(note.str("markdown"), { draft = note.change("markdown" to it) }, "随笔正文 · Markdown",
                singleLine = false, minLines = 9)
            Strip {
                Action("保存草稿", !busy, true) {
                    perform {
                        send(if (note.id.isEmpty()) "essaySave" else "essayEdit", note, note.id.ifEmpty { null })
                        draft = null
                        reload()
                    }
                }
                Action("取消", !busy) { draft = null }
                if (note.id.isNotEmpty()) Action("删除", !busy) { deleting = true }
            }
            if (deleting) Confirm("删除随笔？", "这篇随笔将从作品中移除。", { deleting = false }) {
                perform {
                    send("essayRemove", obj("version" to note.num("version")), note.id)
                    draft = null
                    reload()
                }
            }
        }
    }
}
