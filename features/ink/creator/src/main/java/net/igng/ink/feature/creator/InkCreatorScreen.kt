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
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCreatorRepository
import java.io.File

@Composable internal fun Action(label: String, enabled: Boolean = true, main: Boolean = false, click: () -> Unit) =
    IgngButton(label, click, enabled = enabled, compact = true,
        style = if (main) IgngButtonStyle.Primary else IgngButtonStyle.Ghost)

@Composable internal fun Hint(message: String) {
    Text(message, style = IgngTheme.type.meta, color = IgngTheme.colors.textSecondary)
}
@Composable internal fun Heading(message: String) {
    Text(message, style = IgngTheme.type.cardTitle, color = IgngTheme.colors.textPrimary)
}
@Composable internal fun Strip(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}
@Composable internal fun Choices(selected: String, options: Map<String, String>, pick: (String) -> Unit) {
    Strip { options.forEach { (key, label) -> FilterChip(selected == key, { pick(key) }, { Text(label) }) } }
}
@Composable internal fun Form(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}
@Composable internal fun Confirm(title: String, message: String, close: () -> Unit, accept: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Heading(title) }, text = { Text(message) },
        confirmButton = { Action("确认") { close(); accept() } }, dismissButton = { Action("取消", click = close) })
}

@Composable
fun InkCreatorScreen(container: InkAppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val account by container.activeAccount.collectAsState()
    val uid = account?.userId
    if (uid == null) {
        Column(Modifier.statusBarsPadding()) {
            IgngTopBar("创作中心", onBack = onBack)
            Action("登录后创作") { container.oauthManager.launchLogin(context) }
        }
        return
    }
    key(uid) {
        val scope = rememberCoroutineScope()
        val studio = remember {
            Studio(InkCreatorRepository(container.httpClient, uid),
                Shelf(File(context.noBackupFilesDir, "creator/$uid")), uid, scope)
        }
        CreatorWorkspace(studio, onBack) { container.oauthManager.launchLogin(context) }
    }
}

@Composable
internal fun CreatorWorkspace(studio: Studio, onBack: () -> Unit, login: () -> Unit) {
    var previousWork by rememberSaveable { mutableIntStateOf(0) }
    var previousNode by rememberSaveable { mutableStateOf("") }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(studio) {
        if (previousWork == 0) studio.home() else studio.perform {
            open(previousWork)
            if (previousNode.isNotEmpty()) edit(previousNode)
        }
        initialized = true
    }
    with(studio) {
        SideEffect {
            if (initialized && !busy) {
                previousWork = work
                previousNode = editor?.id.orEmpty()
            }
        }
        val back: () -> Unit = {
            if (!busy) when {
                panel == Panel.HOME -> onBack()
                panel == Panel.EDIT -> perform {
                    editor?.close()
                    editor = null
                    panel = Panel.BOOK
                    open()
                }
                panel == Panel.BOOK && folder.isNotEmpty() -> folder = ""
                panel == Panel.BOOK || work == 0 -> home()
                else -> panel = Panel.BOOK
            }
        }
        IgngLocalBackHandler(onBack = back)
        Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding(), Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 820.dp).fillMaxSize()) {
                IgngTopBar(if (panel == Panel.BOOK) book.title else panel.label,
                    subtitle = if (panel == Panel.EDIT) editor?.status else if (offline) "离线副本" else null,
                    onBack = back, actions = {
                        when (panel) {
                            Panel.EDIT -> Action("同步", !busy && editor?.syncing == false) { perform { editor?.sync() } }
                            Panel.BOOK -> Action("发布", !busy && !offline, true) { panel = Panel.SUBMIT }
                            Panel.HOME -> Action("刷新", !busy) { home() }
                            else -> Unit
                        }
                    })
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (notice.isNotBlank()) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(notice, Modifier.weight(1f), style = IgngTheme.type.meta, color = IgngTheme.colors.textPrimary)
                    if (notice.contains("登录")) Action("登录", click = login)
                    Action("关闭") { notice = "" }
                }
                if (busy && panel in listOf(Panel.EDIT, Panel.PROFILE, Panel.NOTES) && editor?.syncing != true) {
                    androidx.compose.ui.window.Dialog(onDismissRequest = {}) {
                        Surface(shape = IgngTheme.radii.lg) {
                            Row(Modifier.padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(24.dp))
                                Spacer(Modifier.width(16.dp))
                                Heading("处理中…")
                            }
                        }
                    }
                }
                key(panel, work) {
                    when (panel) {
                        Panel.HOME -> Books()
                        Panel.BOOK -> Directory()
                        Panel.EDIT -> editor?.let { key(it.id) { Editor(it) } }
                        Panel.PROFILE -> Profile()
                        Panel.NOTES -> Essays()
                        Panel.SUBMIT -> Submit()
                        Panel.REVIEW -> Reviews()
                        Panel.ACCESS -> Access()
                        Panel.STATS -> Analytics()
                        Panel.IMPORT -> ImportBook()
                        Panel.EXPORT -> ExportBook()
                        Panel.QUEUE -> UploadQueue()
                    }
                }
            }
        }
    }
}

@Composable private fun Studio.Books() {
    var creating by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Strip {
            Action("新建作品", !busy, true) { creating = true }
            Action("导入", !busy) { panel = Panel.IMPORT }
            Action("上传队列", !busy) { panel = Panel.QUEUE }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IgngTextField(search, { search = it }, "作品名", Modifier.weight(1f))
            Action("搜索", !busy) { home() }
        }
        Choices(filter, mapOf("ALL" to "全部", "DRAFT" to "草稿", "PENDING" to "审核中",
            "REJECTED" to "需处理", "PUBLISHED" to "已发布", "HIDDEN" to "已隐藏")) {
            if (!busy) { filter = it; home() }
        }
        if (works.isEmpty() && !busy) Hint("没有找到作品，可以新建作品或导入书稿。")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(works, key = { it.id }) { item ->
                IgngInteractiveTile({ perform { open(item.num("id")) } }, Modifier.fillMaxWidth()) {
                    Heading(item.title)
                    val last = item.sub("lastNode")
                    val medium = if (item.gallery) "画集 / 漫画" else "小说"
                    Hint(medium + " · " + item.str("leafCount") + (if (item.gallery) " 话" else " 章") +
                        if (item.str("hasPendingReview") == "true") " · 审核中" else "")
                    if (last.id.isNotBlank()) Action("继续 · " + last.name.take(14), !busy) {
                        perform {
                            open(item.num("id"))
                            if (item.gallery) folder = last.id else edit(last.id)
                        }
                    }
                }
            }
            if (cursor.isNotBlank()) item { Action("加载更多", !busy) { home(true) } }
        }
    }
    if (creating) {
        var title by rememberSaveable { mutableStateOf("") }
        var type by rememberSaveable { mutableStateOf("MANUSCRIPT") }
        var limited by rememberSaveable { mutableStateOf(false) }
        val request = rememberSaveable(title, type, limited) { uuid() }
        AlertDialog(onDismissRequest = { creating = false }, title = { Heading("新建私密作品") },
            text = { Column {
                Choices(type, mapOf("MANUSCRIPT" to "小说", "COMIC" to "漫画", "COLLECTION" to "画集")) { type = it }
                IgngTextField(title, { title = it }, "作品名")
                WorkRestriction(limited) { limited = it }
                if (notice.isNotEmpty()) Hint(notice)
            } }, confirmButton = {
                Action("创建", title.isNotBlank() && !busy) {
                    perform {
                        val novel = type == "MANUSCRIPT"
                        val meta = obj("title" to title.trim())
                        val result = send("create", obj("creationRequestId" to request, "visibility" to "PRIVATE", "authorLimited" to limited,
                            "type" to if (novel) type else "GALLERY",
                            "metadata" to if (novel) meta else meta.change("galleryFormat" to type)))
                        creating = false
                        open(result.num("id"))
                    }
                }
            }, dismissButton = { Action("取消") { creating = false } })
    }
}
