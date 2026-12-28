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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

internal fun Obj.styled(): AnnotatedString = buildAnnotatedString {
    for (run in rows("runs")) {
        val tags = run.sub("marks")
        val decorations = listOfNotNull(
            TextDecoration.Underline.takeIf { tags.str("underline") == "true" },
            TextDecoration.LineThrough.takeIf { tags.str("strike") == "true" })
        withStyle(SpanStyle(
            fontWeight = FontWeight.Bold.takeIf { tags.str("bold") == "true" },
            fontStyle = FontStyle.Italic.takeIf { tags.str("italic") == "true" },
            textDecoration = decorations.takeIf { it.isNotEmpty() }?.let { TextDecoration.combine(it) },
            fontFamily = when (tags.str("font")) { "serif" -> FontFamily.Serif; "mono" -> FontFamily.Monospace; else -> null },
            color = runCatching { Color(android.graphics.Color.parseColor(tags.str("color"))) }.getOrDefault(Color.Unspecified)
        )) { append(run.str("text")) }
    }
}

internal fun Obj.summary(): String = listOf(name, str("summary"), str("authorNote"),
    rows("blocks").joinToString("\n") { if (it.str("type") == "text") it.text() else it.str("caption").ifBlank { "〔插图或分隔线〕" } },
    (rows("contents") + rows("hiddenEntries")).joinToString("\n") { it.str("title") + " " + it.str("body") }
).filter { it.isNotBlank() }.joinToString("\n")

@Composable internal fun Studio.Editor(session: WritingSession) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(session, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) scope.launch { runCatching { session.persist() }.onFailure { session.status = "本机写入失败" } }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            scope.launch(NonCancellable) { runCatching { session.persist() } }
        }
    }
    val node = session.node
    var compare by remember(session.remote) { mutableStateOf(session.remote != null) }
    if (session.remote != null) {
        Action("比较本机与云端版本", main = true) { compare = true }
        if (compare) AlertDialog(onDismissRequest = { compare = false }, title = { Heading("另一端更新了这份草稿") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Hint("未采用的版本会在本机保留一份备份。选择保留本机后，将尝试同步覆盖当前云端版本。")
                Heading("本机")
                androidx.compose.foundation.text.selection.SelectionContainer { Text(node.summary()) }
                Heading("云端")
                Text(session.remote?.sub("node")?.summary().orEmpty())
            } }, confirmButton = { Action("保留本机") { perform { session.resolve(false) } } },
            dismissButton = { Action("采用云端") { perform { session.resolve(true) } } })
    }
    when (node.kind) {
        "CHAPTER" -> Manuscript(session)
        "FOLDER" -> Form { UnitDetails(session) }
        else -> Form { Supplement(session) }
    }
}

@Composable private fun UnitDetails(session: WritingSession) {
    val node = session.node
    val publication = node.sub("publication")
    IgngTextField(node.name, { session.update(node.change("name" to it)) }, "标题")
    IgngTextField(publication.str("number"), {
        session.update(node.change("publication" to publication.change("number" to it)))
    }, "编号")
    Choices(publication.str("category").ifEmpty { "MAIN" },
        mapOf("MAIN" to "正文", "EXTRA" to "番外", "ANNOUNCEMENT" to "公告")) {
        session.update(node.change("publication" to publication.change("category" to it)))
    }
    IgngTextField(node.str("authorNote"), { session.update(node.change("authorNote" to it)) },
        "作者的话", singleLine = false, minLines = 4)
}

@Composable private fun Studio.Manuscript(session: WritingSession) {
    val node = session.node
    val empty = remember { paragraph() }
    val blocks = remember(node) { node.rows("blocks").ifEmpty { listOf(empty) } }
    var selected by remember { mutableStateOf(blocks.first().id) }
    var caret by remember { mutableStateOf(TextRange.Zero) }
    var focus by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var preview by rememberSaveable { mutableStateOf(false) }
    var size by rememberSaveable { mutableIntStateOf(18) }
    var splitting by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var find by remember { mutableStateOf(false) }
    var styles by remember { mutableStateOf(false) }
    val state = rememberLazyListState()
    val context = LocalContext.current
    val active = blocks.indexOfFirst { it.id == selected }.coerceAtLeast(0)
    val block = blocks[active]
    fun setBlocks(next: List<Obj>) = session.update(session.node.change("blocks" to next, "formatVersion" to 2))
    fun replace(index: Int, count: Int, changes: List<Obj>) {
        setBlocks(blocks.take(index) + changes + blocks.drop(index + count))
    }
    fun jump(id: String, offset: Int) {
        selected = id
        caret = TextRange(offset)
        focus = id to offset
    }
    LaunchedEffect(focus) {
        val target = focus ?: return@LaunchedEffect
        val index = blocks.indexOfFirst { it.id == target.first }
        if (index >= 0 && state.layoutInfo.visibleItemsInfo.none { it.key == target.first }) state.scrollToItem(index + 1)
    }
    fun insert(item: Obj) {
        val next = paragraph()
        replace(active + 1, 0, listOf(item, next))
        jump(next.id, 0)
    }
    var pickedImage by remember { mutableStateOf<android.net.Uri?>(null) }
    val image = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { pickedImage = it }
    pickedImage?.let { uri ->
        NewImageOptions({ pickedImage = null }) { options ->
            pickedImage = null
            val after = block.id
            perform {
                val media = upload(context, uri, options)
                val latest = session.node.rows("blocks").ifEmpty { listOf(empty) }
                val index = latest.indexOfFirst { it.id == after }
                check(index >= 0) { "原段落已移动，请重新选择插图位置" }
                val imageBlock = obj("id" to uuid(), "type" to "image", "mediaId" to media)
                setBlocks(latest.take(index + 1) + imageBlock + paragraph() + latest.drop(index + 1))
            }
        }
    }
    if (splitting) Confirm("从光标处拆成两章？", "后面的内容将移入新章节，原稿会保存在历史版本中。", { splitting = false }) {
        perform { session.split(active, caret.min) }
    }
    if (details) AlertDialog(onDismissRequest = { details = false }, title = { Heading("章节信息") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { UnitDetails(session) } },
        confirmButton = { Action("完成") { details = false } })
    if (find) {
        var query by remember { mutableStateOf("") }
        var replacement by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { find = false }, title = { Heading("查找与替换") },
            text = { Column {
                IgngTextField(query, { query = it }, "查找")
                IgngTextField(replacement, { replacement = it }, "替换为")
                if (query.isNotEmpty()) Hint("匹配 " + blocks.sumOf { it.text().split(query).size - 1 } + " 处")
            } }, confirmButton = { Action("全部替换", query.isNotEmpty()) {
                setBlocks(blocks.map { b ->
                    if (b.str("type") != "text") b else {
                        val matches = Regex(Regex.escape(query)).findAll(b.text()).toList()
                        matches.asReversed().fold(b) { current, match ->
                            current.replaceRange(match.range.first, match.range.last + 1, replacement)
                        }
                    }
                })
                find = false
            } }, dismissButton = { Action("定位", query.isNotEmpty()) {
                val match = (blocks.drop(active) + blocks.take(active)).firstOrNull { it.text().contains(query) }
                if (match != null) { jump(match.id, match.text().indexOf(query)); find = false }
            } })
    }
    Column(Modifier.fillMaxSize()) {
        Strip {
            Spacer(Modifier.width(14.dp))
            Hint(blocks.sumOf { it.text().length }.toString() + " 字")
            Action(if (preview) "写作" else "预览") { preview = !preview }
            Action("章节信息") { details = true }
            Action("字号 $size") { size = if (size >= 24) 16 else size + 2 }
            Action("查找") { find = true }
            Action("拆章", !busy && !preview && session.remote == null) { splitting = true }
            Action("冲突备份") {
                perform {
                    val backup = shelf.read("backup_" + session.key)?.sub("node") ?: error("暂无冲突备份")
                    session.update(backup)
                    notice = "已载入备份，可撤销"
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state, contentPadding = PaddingValues(20.dp, 10.dp, 20.dp, 100.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item("title") {
                if (preview) Heading(node.name) else BasicTextField(node.name, { session.update(node.change("name" to it)) },
                    Modifier.fillMaxWidth().padding(vertical = 10.dp), singleLine = true,
                    textStyle = IgngTheme.type.pageTitle.copy(color = IgngTheme.colors.textPrimary))
            }
            itemsIndexed(blocks, key = { _, b -> b.id }) { index, b ->
                val type = b.str("type")
                if (type == "text") {
                    val heading = b.str("style") == "heading"
                    val quote = b.str("style") == "quote"
                    val style = IgngTheme.type.body.copy(
                        fontSize = (size + if (heading) 4 else 0).sp, lineHeight = (size * 1.8).sp,
                        fontWeight = if (heading) FontWeight.Bold else FontWeight.Normal,
                        color = if (quote) IgngTheme.colors.textSecondary else IgngTheme.colors.textPrimary)
                    val mod = Modifier.fillMaxWidth().padding(start = if (quote) 18.dp else 0.dp)
                    if (preview) Text(b.styled(), mod, style = style) else {
                        val requester = remember { FocusRequester() }
                        var input by remember { mutableStateOf(TextFieldValue(b.text())) }
                        val current = if (input.text == b.text()) input else TextFieldValue(b.text(), input.selection)
                        LaunchedEffect(focus, b.id) {
                            if (focus?.first == b.id) {
                                input = current.copy(selection = TextRange(focus!!.second.coerceIn(0, current.text.length)))
                                requester.requestFocus()
                                focus = null
                            }
                        }
                        BasicTextField(current, { value ->
                            input = value
                            selected = b.id
                            caret = value.selection
                            if (value.text != b.text()) {
                                val edited = b.typed(value.text, value.selection.min)
                                if ('\n' in value.text) {
                                    val lines = edited.splitLines()
                                    replace(index, 1, lines)
                                    val before = value.text.take(value.selection.min)
                                    jump(lines[before.count { it == '\n' }].id, before.substringAfterLast('\n').length)
                                } else replace(index, 1, listOf(edited))
                            }
                        }, mod.focusRequester(requester).onFocusChanged {
                            if (it.isFocused) { selected = b.id; caret = input.selection }
                        }.onPreviewKeyEvent {
                            if (it.type == KeyEventType.KeyDown && it.key == Key.Backspace &&
                                current.selection == TextRange.Zero && index > 0 && blocks[index - 1].str("type") == "text") {
                                val prev = blocks[index - 1]
                                replace(index - 1, 2, listOf(prev.withRuns(prev.rows("runs") + b.rows("runs"))))
                                jump(prev.id, prev.text().length)
                                true
                            } else false
                        }, textStyle = style, cursorBrush = SolidColor(IgngTheme.colors.accent),
                            visualTransformation = VisualTransformation { original ->
                                TransformedText(if (original.text == b.text()) b.styled() else original, OffsetMapping.Identity)
                            }, decorationBox = { inner ->
                                Box {
                                    if (blocks.size == 1 && current.text.isBlank()) Hint("从这里开始写作…")
                                    inner()
                                }
                            })
                    }
                } else {
                    if (type == "divider") HorizontalDivider(Modifier.padding(20.dp)) else {
                        Artwork(b.str("mediaId"), Modifier.fillMaxWidth().heightIn(max = 400.dp))
                        if (preview) Hint(b.str("caption")) else {
                            IgngTextField(b.str("caption"), { replace(index, 1, listOf(b.change("caption" to it))) }, "图注")
                            IgngTextField(b.str("alt"), { replace(index, 1, listOf(b.change("alt" to it))) }, "图片描述")
                        }
                    }
                    if (!preview) Action("移除此块") { replace(index, 1, emptyList()) }
                }
            }
            if (preview && node.str("authorNote").isNotBlank()) item { Hint("作者的话  " + node.str("authorNote")) }
            if (!preview) item { Action("添加段落") {
                val next = paragraph()
                setBlocks(blocks + next)
                jump(next.id, 0)
            } }
        }
        if (!preview) {
            HorizontalDivider()
            if (styles && block.str("type") == "text") Strip {
                for ((label, pair) in mapOf("粗体" to ("bold" to true), "斜体" to ("italic" to true),
                    "下划线" to ("underline" to true), "删除线" to ("strike" to true), "衬线" to ("font" to "serif"),
                    "等宽" to ("font" to "mono"), "红" to ("color" to "#dc2626"), "蓝" to ("color" to "#2563eb"),
                    "绿" to ("color" to "#16a34a"), "紫" to ("color" to "#9333ea"), "灰" to ("color" to "#64748b"))) {
                    Action(label) {
                        val end = if (caret.collapsed) block.text().length else caret.max
                        replace(active, 1, listOf(block.format(if (caret.collapsed) 0 else caret.min, end, pair.first, pair.second)))
                    }
                }
                for ((label, style) in mapOf("正文" to "paragraph", "小标题" to "heading", "引用" to "quote")) {
                    Action(label) { replace(active, 1, listOf(block.change("style" to style, "level" to 2))) }
                }
            }
            Strip {
                Action("格式", main = styles) { styles = !styles }
                Action("撤销") { session.step(true) }
                Action("重做") { session.step(false) }
                for (symbol in listOf("“”", "……", "——", "、", "《》", "「」", "　　")) {
                    Action(symbol, block.str("type") == "text") {
                        val pair = symbol in listOf("“”", "《》", "「」")
                        val start = caret.min.coerceAtMost(block.text().length)
                        val end = caret.max.coerceAtMost(block.text().length)
                        val next = if (pair) block.replaceRange(end, end, symbol.takeLast(1)).replaceRange(start, start, symbol.take(1))
                            else block.replaceRange(start, end, symbol)
                        replace(active, 1, listOf(next))
                        jump(block.id, start + if (pair) 1 else symbol.length)
                    }
                }
                Action("插图", !busy) { image.launch("image/*") }
                Action("分隔线") { insert(obj("type" to "divider", "id" to uuid())) }
            }
        }
    }
}
