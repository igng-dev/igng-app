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
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import androidx.work.*
import net.igng.core.network.ApiException
import net.igng.ink.core.data.InkCreatorRepository
import java.io.ByteArrayOutputStream
import java.io.File

private const val MAX_IMAGE = 24 * 1024 * 1024
internal fun decode(bytes: ByteArray, target: Int): Bitmap {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    check(opts.outWidth > 0 && opts.outHeight > 0) { "无法识别的图片" }
    opts.inJustDecodeBounds = false
    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > target * 2) opts.inSampleSize *= 2
    return checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)) { "图片解码失败" }
}

private fun readImage(context: Context, uri: Uri): ByteArray {
    val out = ByteArrayOutputStream()
    checkNotNull(context.contentResolver.openInputStream(uri)) { "无法打开图片" }.use { input ->
        val buffer = ByteArray(32768)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            check(out.size() + count <= MAX_IMAGE) { "单张图片不能超过 24 MB" }
            out.write(buffer, 0, count)
        }
    }
    return out.toByteArray()
}

private fun crop(bytes: ByteArray, width: Int, height: Int): ByteArray {
    val source = decode(bytes, 1600)
    val scale = minOf(source.width.toFloat() / width, source.height.toFloat() / height)
    check(scale >= 0.5f) { "图片尺寸太小，请换一张更清晰的图片" }
    val dx = (source.width - width * scale).toInt() / 2
    val dy = (source.height - height * scale).toInt() / 2
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(bitmap).drawBitmap(source, Rect(dx, dy, source.width - dx, source.height - dy),
        Rect(0, 0, width, height), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
    val out = ByteArrayOutputStream()
    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
    return out.toByteArray()
}

internal data class ImageOptions(val privateOnly: Boolean = false, val limited: Boolean = false) {
    val visibility: String get() = if (privateOnly) "PRIVATE" else "PUBLIC"
    val fields: Map<String, String> get() = mapOf("visibility" to visibility, "authorLimited" to if (limited) "1" else "0")
}

@Composable
internal fun ImageOptionsForm(options: ImageOptions, update: (ImageOptions) -> Unit) {
    Toggle("图片设为私密", options.privateOnly) { update(options.copy(privateOnly = it)) }
    Toggle("图片限制查看", options.limited) { update(options.copy(limited = it)) }
    if (options.privateOnly) Hint("仅你可单独查看。分享作品后，获准阅读的人仍能看到封面和文内插图。")
    if (options.limited) Hint("图片将跳过内容审核，单独打开时你也会看到警告。")
}

@Composable
internal fun NewImageOptions(onCancel: () -> Unit, onUpload: (ImageOptions) -> Unit) {
    var options by remember { mutableStateOf(ImageOptions()) }
    AlertDialog(onDismissRequest = onCancel, title = { Heading("新图片的可见范围") },
        text = { Column { ImageOptionsForm(options) { options = it } } },
        confirmButton = { Action("上传") { onUpload(options) } },
        dismissButton = { Action("取消", click = onCancel) })
}

internal suspend fun Studio.upload(context: Context, uri: Uri, options: ImageOptions, width: Int = 0, height: Int = 0): String =
    withContext(Dispatchers.IO) {
        val raw = readImage(context, uri)
        val bytes = if (width > 0) crop(raw, width, height) else raw
        val mime = if (width > 0) "image/png" else context.contentResolver.getType(uri) ?: "image/jpeg"
        val id = repo.uploadImage("image." + mime.substringAfter('/'), mime, bytes, fields = options.fields).result().sub("media").id
        check(id.matches(Regex("[a-f0-9]{32}"))) { "未收到图片编号" }
        id
    }

@Composable internal fun Studio.Artwork(media: String, modifier: Modifier) {
    key(owner, work, media) {
        var refresh by remember { mutableIntStateOf(0) }
        var challenge by remember { mutableStateOf<String?>(null) }
        var restricted by remember { mutableStateOf(false) }
        var hint by remember { mutableStateOf("图片预览") }
        val bitmap by produceState<Bitmap?>(null, refresh) {
            var state: String? = null
            var received: String? = null
            val bytes = runCatching { repo.file("image", work, media) { display, token ->
                state = display
                received = token
            } }.getOrNull()
            challenge = received
            restricted = state == "WARN_IMAGE"
            hint = when (state) {
                "WARN_IMAGE" -> "限制查看图片，可能包含不适宜内容"
                "PENDING_PLACEHOLDER" -> "图片正在审核"
                "LIMITED_PLACEHOLDER" -> "图片限制查看"
                else -> "暂时无法预览图片"
            }
            value = if (bytes != null && state in setOf(null, "IMAGE")) {
                withContext(Dispatchers.IO) { runCatching { decode(bytes, 800) }.getOrNull() }
            } else null
        }
        Box(modifier, contentAlignment = Alignment.Center) {
            bitmap?.let { Image(it.asImageBitmap(), "作品图片", Modifier.fillMaxWidth()) } ?: Column {
                Hint(hint)
                if (restricted) Action("继续查看") {
                    if (repo.confirmImage(work, media, challenge)) refresh++
                    else hint = "请刷新后重新确认"
                }
            }
        }
    }
}

private fun enqueue(context: Context, owner: Long, batch: String, wifi: Boolean) {
    val request = OneTimeWorkRequestBuilder<CreatorUploadWorker>()
        .setInputData(workDataOf("owner" to owner, "batch" to batch))
        .setConstraints(Constraints.Builder().setRequiredNetworkType(
            if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED).build()).build()
    WorkManager.getInstance(context).enqueueUniqueWork("creator-$batch", ExistingWorkPolicy.KEEP, request)
}

internal fun pendingPages(draft: Obj, job: Obj): List<Obj> {
    val parent = job.str("parent")
    check(draft.children().any { it.id == parent && it.kind == "FOLDER" }) { "目标话已删除，请重新排页" }
    val pages = job.rows("pages")
    val existing = draft.rows("nodes").associateBy { it.id }
    if (pages.all { existing[it.id]?.str("mediaId") == it.str("mediaId") }) return emptyList()
    check(pages.none { existing.containsKey(it.id) }) { "页面已变化，请先核对目录" }
    val offset = (draft.children(parent).maxOfOrNull { it.num("order") } ?: -1) + 1
    return pages.mapIndexed { index, page ->
        obj("id" to page.id, "parentId" to parent, "order" to index + offset, "name" to "第" + (offset + index + 1) + "页",
            "kind" to "IMAGE", "space" to "BODY", "mediaId" to page.str("mediaId"))
    }
}

internal suspend fun processPages(repo: InkCreatorRepository, shelf: Shelf, batch: String, account: () -> Unit) {
    val key = "queue_$batch"
    var job = shelf.read(key) ?: error("找不到上传任务")
    if (job.str("status") == "已完成") return
    val work = job.num("work")
    suspend fun checkpoint(status: String) {
        job = job.change("status" to status)
        shelf.put(key, job)
    }
    account()
    val pages = job.rows("pages").toMutableList()
    for ((index, page) in pages.withIndex()) {
        currentCoroutineContext().ensureActive()
        if (page.str("mediaId").isNotBlank()) continue
        account()
        checkpoint("正在上传第 " + (index + 1) + " 页")
        val bytes = File(shelf.root, page.id).readBytes()
        val mime = page.str("mime")
        val options = ImageOptions(page.str("visibility") == "PRIVATE", page.str("authorLimited") == "true")
        val media = repo.uploadImage(page.id + "." + mime.substringAfter('/'), mime, bytes, page.id, options.fields).result().sub("media").id
        check(media.matches(Regex("[a-f0-9]{32}"))) { "图片上传失败" }
        pages[index] = page.change("mediaId" to media)
        job = job.change("pages" to pages)
        checkpoint("已上传 " + (index + 1) + " 页")
    }
    currentCoroutineContext().ensureActive()
    account()
    val draft = repo.query("draft", work).result()
    check(draft.num("bodyFormatVersion") == 2) { "请升级应用" }
    val changes = pendingPages(draft, job)
    if (changes.isNotEmpty()) {
        checkpoint("正在保存排页")
        repo.command("save", work, input = obj("version" to draft.num("version"),
            "bodyFormatVersion" to 2, "changes" to changes)).result()
    }
    checkpoint("已完成")
    pages.forEach { File(shelf.root, it.id).delete() }
}

class CreatorUploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val owner = inputData.getLong("owner", 0)
        val batch = inputData.getString("batch") ?: return@withContext Result.failure()
        val container = (applicationContext as CreatorHost).container
        val repo = InkCreatorRepository(container.httpClient, owner)
        val shelf = Shelf(File(applicationContext.noBackupFilesDir, "creator/$owner"))
        try {
            processPages(repo, shelf, batch) {
                check(container.activeAccount.value?.userId == owner) { "请切回原账号后重试" }
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val retry = e is ApiException && (e.statusCode !in 400..499 || e.statusCode in listOf(409, 429)) && runAttemptCount < 5
            val key = "queue_$batch"
            val status = (if (retry) "等待重试 · " else "已暂停 · ") + e.explain()
            shelf.read(key)?.let { shelf.put(key, it.change("status" to status)) }
            if (retry) Result.retry() else Result.failure()
        }
    }
}

@Composable internal fun Studio.AddPages() {
    val context = LocalContext.current
    var pages by remember { mutableStateOf(emptyList<Uri>()) }
    var wifi by rememberSaveable { mutableStateOf(false) }
    var defaults by remember { mutableStateOf(ImageOptions()) }
    val overrides = remember { mutableStateMapOf<Uri, ImageOptions>() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) {
        overrides.clear()
        defaults = ImageOptions()
        pages = it.distinct()
    }
    Action("添加画页", !busy, true) { picker.launch("image/*") }
    if (pages.isNotEmpty()) AlertDialog(onDismissRequest = { if (!busy) pages = emptyList() },
        title = { Heading("确认顺序 · " + pages.size + " 页") },
        text = { Column {
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(wifi, { wifi = it }); Hint("仅在非计费网络上传") }
            ImageOptionsForm(defaults) { defaults = it; overrides.clear() }
            if (busy) LinearProgressIndicator()
            if (notice.isNotBlank()) Hint(notice)
            LazyColumn {
                itemsIndexed(pages, key = { _, uri -> uri.toString() }) { i, uri ->
                    val thumb by produceState<Bitmap?>(null, uri) {
                        value = withContext(Dispatchers.IO) { runCatching { decode(readImage(context, uri), 150) }.getOrNull() }
                    }
                    val options = overrides[uri] ?: defaults
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Hint((i + 1).toString())
                        thumb?.let { Image(it.asImageBitmap(), "第 " + (i + 1) + " 页", Modifier.size(60.dp)) }
                        Strip {
                            FilterChip(options.privateOnly, { overrides[uri] = options.copy(privateOnly = !options.privateOnly) }, { Text("私密") })
                            FilterChip(options.limited, { overrides[uri] = options.copy(limited = !options.limited) }, { Text("限制查看") })
                            Action("上移", !busy && i > 0) { pages = pages.toMutableList().apply { add(i - 1, removeAt(i)) } }
                            Action("下移", !busy && i < pages.lastIndex) { pages = pages.toMutableList().apply { add(i + 1, removeAt(i)) } }
                            Action("移除", !busy) { pages = pages - uri }
                        }
                    }
                }
            }
        } },
        confirmButton = { Action("加入队列", !busy) {
            perform {
                val batch = uuid()
                val prepared = pages.map {
                    val options = overrides[it] ?: defaults
                    obj("id" to uuid(), "mime" to (context.contentResolver.getType(it) ?: "image/jpeg"),
                        "visibility" to options.visibility, "authorLimited" to options.limited)
                }
                withContext(Dispatchers.IO) {
                    try {
                        pages.forEachIndexed { index, uri -> File(shelf.root, prepared[index].id).writeBytes(readImage(context, uri)) }
                        shelf.put("queue_$batch", obj("id" to batch, "work" to work, "parent" to folder,
                            "name" to (book.title + " · " + book.children().first { it.id == folder }.name),
                            "pages" to prepared, "wifi" to wifi, "status" to "等待上传"))
                    } catch (e: Exception) {
                        prepared.forEach { File(shelf.root, it.id).delete() }
                        throw e
                    }
                }
                enqueue(context, owner, batch, wifi)
                pages = emptyList()
                panel = Panel.QUEUE
            }
        } }, dismissButton = { Action("取消", !busy) { pages = emptyList() } })
}

@Composable internal fun Studio.UploadQueue() {
    val context = LocalContext.current
    var jobs by remember { mutableStateOf(emptyList<Obj>()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            jobs = withContext(Dispatchers.IO) {
                shelf.root.listFiles().orEmpty().filter { it.name.startsWith("queue_") && it.extension == "json" }
                    .sortedByDescending { it.lastModified() }.mapNotNull { shelf.read(it.nameWithoutExtension) }
            }
            delay(1500)
        }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (jobs.isEmpty()) item { Hint("暂无上传任务。在漫画目录中打开一话即可添加画页。") }
        items(jobs, key = { it.id }) { job ->
            val pages = job.rows("pages")
            val done = pages.count { it.str("mediaId").isNotBlank() }
            Heading(job.name)
            Hint(job.str("status") + " · " + done + "/" + pages.size)
            LinearProgressIndicator(progress = { done.toFloat() / pages.size }, modifier = Modifier.fillMaxWidth())
            Strip {
                Action("打开目录") { perform { open(job.num("work")); folder = job.str("parent") } }
                if (job.str("status") != "已完成") {
                    Action("暂停", !busy) {
                        perform {
                            withContext(Dispatchers.IO) {
                                WorkManager.getInstance(context).cancelUniqueWork("creator-" + job.id).result.get()
                                val key = "queue_" + job.id
                                shelf.read(key)?.takeIf { it.str("status") != "已完成" }?.let {
                                    shelf.put(key, it.change("status" to "已暂停"))
                                }
                            }
                        }
                    }
                    Action("继续", !busy) { enqueue(context, owner, job.id, job.str("wifi") == "true") }
                } else Action("清除记录") { File(shelf.root, "queue_" + job.id + ".json").delete() }
            }
        }
    }
}
