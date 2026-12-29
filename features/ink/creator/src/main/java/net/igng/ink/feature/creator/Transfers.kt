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
import android.provider.OpenableColumns
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private fun Shelf.importFile(id: String) = File(root, "import-$id")

private suspend fun Studio.transfer(initial: Obj): Obj {
    var job = initial
    val source = shelf.importFile(job.id)
    check(source.isFile && source.length() == job.str("fileBytes").toLong()) { "本机源文件已丢失，请取消后重新导入" }
    while (job.str("status") == "UPLOADING") {
        val offset = job.num("uploadedBytes")
        val remaining = source.length() - offset
        check(remaining > 0) { "上传进度异常，请刷新" }
        val bytes = withContext(Dispatchers.IO) {
            RandomAccessFile(source, "r").use { file ->
                file.seek(offset.toLong())
                ByteArray(minOf(remaining, 4L * 1024 * 1024).toInt()).also { file.readFully(it) }
            }
        }
        notice = "上传中 · " + (offset * 100L / source.length()) + "%"
        job = repo.uploadImage("chunk.bin", "application/octet-stream", bytes, fields = mapOf(
            "job" to job.id, "offset" to offset.toString(), "finalize" to if (remaining == bytes.size.toLong()) "1" else "0"
        )).result().sub("job")
        check(job.num("uploadedBytes") > offset || job.str("status") != "UPLOADING") { "分片未被接收" }
    }
    source.delete()
    notice = ""
    return job
}

@Composable internal fun Studio.ImportBook() {
    val context = LocalContext.current
    var job by remember { mutableStateOf(obj()) }
    suspend fun load(id: String) {
        job = query("importStatus", id).sub("job")
    }
    LaunchedEffect(Unit) {
        perform { shelf.read("import")?.id?.takeIf { it.isNotBlank() }?.let { load(it) } }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform {
            val file = File(shelf.root, "incoming-" + uuid())
            try {
                val name = withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    val display = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    } ?: error("无法读取文件名称")
                    file.parentFile?.mkdirs()
                    checkNotNull(resolver.openInputStream(uri)).use { input ->
                        file.outputStream().use { out ->
                            val buffer = ByteArray(65536)
                            var total = 0L
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                total += n
                                check(total <= 500L * 1024 * 1024) { "文件超过 500 MB" }
                                out.write(buffer, 0, n)
                            }
                        }
                    }
                    display
                }
                job = send("importInit", obj("mode" to "CREATE_WORK", "fileName" to name, "fileBytes" to file.length())).sub("job")
                check(job.id.isNotBlank())
                shelf.put("import", obj("id" to job.id))
                check(file.renameTo(shelf.importFile(job.id))) { "无法保留本机文件" }
                job = transfer(job)
            } finally { file.delete() }
        }
    }
    val status = job.str("status")
    LaunchedEffect(job.id, status) {
        if (status in setOf("PARSING", "COMMITTING", "QUEUED")) {
            while (isActive) {
                delay(2500)
                if (!busy) perform { load(job.id) }
            }
        }
    }
    Form {
        if (job.isEmpty()) {
            Heading("从文件创建私密作品")
            Hint("支持 TXT、Markdown、DOCX、EPUB、MOBI、AZW3、PDF、CBZ、CBR 和 ZIP。文件将上传解析，确认预览后才创建作品。")
            Action("选择文件", !busy, true) { picker.launch(arrayOf("*/*")) }
        } else {
            Heading(job.str("fileName"))
            Hint(job.str("stageLabel") + " " + job.str("errorMessage"))
            if (status == "UPLOADING") Action("继续上传", !busy) {
                perform { load(job.id); if (job.str("status") == "UPLOADING") job = transfer(job) }
            }
            if (status == "PREVIEW_READY") ImportPreview(job) { job = it }
            if (status == "COMPLETED") Action("打开导入作品", !busy, true) {
                perform {
                    open(job.num("workId"))
                    shelf.put("import", obj())
                }
            }
            Strip {
                Action("刷新", !busy) { perform { load(job.id) } }
                Action(if (status == "COMPLETED") "完成" else "取消导入", !busy) {
                    perform {
                        if (status !in listOf("COMPLETED", "FAILED", "CANCELLED", "EXPIRED")) send("importCancel", id = job.id)
                        shelf.importFile(job.id).delete()
                        shelf.put("import", obj())
                        job = obj()
                    }
                }
            }
        }
    }
}

@Composable private fun Studio.ImportPreview(job: Obj, update: (Obj) -> Unit) {
    val preview = job.sub("preview")
    var title by remember { mutableStateOf(preview.sub("metadata").str("title").ifBlank { job.str("fileName").substringBeforeLast('.') }) }
    var description by remember { mutableStateOf(preview.sub("metadata").str("description")) }
    var type by remember { mutableStateOf(job.str("detectedType").ifBlank { "MANUSCRIPT" }) }
    var gallery by remember { mutableStateOf(preview.str("galleryFormat").ifBlank { "COMIC" }) }
    var origin by remember { mutableStateOf("ORIGINAL") }
    var limited by remember { mutableStateOf(false) }
    var mediaLimited by remember { mutableStateOf(false) }
    var author by remember { mutableStateOf(preview.sub("metadata").str("originalAuthor")) }
    var cover by remember { mutableStateOf(preview.sub("cover").str("available") == "true") }
    val units = preview.rows(if (type == "GALLERY") "episodes" else "chapters").ifEmpty {
        preview.rows(if (type == "GALLERY") "chapters" else "episodes")
    }
    val excluded = remember(type) { mutableStateListOf<Int>() }
    val rename = remember(type) { mutableStateMapOf<String, String>() }
    preview.strings("warnings").forEach { Hint(it) }
    IgngTextField(title, { title = it }, "作品名")
    IgngTextField(description, { description = it }, "简介", singleLine = false, minLines = 3)
    Choices(type, mapOf("MANUSCRIPT" to "小说", "GALLERY" to "图集")) { type = it }
    if (type == "GALLERY") Choices(gallery, mapOf("COMIC" to "漫画", "COLLECTION" to "画集")) { gallery = it }
    Choices(origin, mapOf("ORIGINAL" to "原创", "REPRINT" to "转载")) { origin = it }
    if (origin == "REPRINT") IgngTextField(author, { author = it }, "原作者")
    WorkRestriction(limited) { limited = it }
    Toggle("同时将本次导入的私图标为限制查看", mediaLimited) { mediaLimited = it }
    Hint("导入后作品和图片均为私密。分享作品时，获准阅读的人仍能看到封面和插图。转载需在资料页补全来源与依据。")
    if (preview.sub("cover").str("available") == "true") Toggle("自动裁剪书中封面", cover) { cover = it }
    Heading("选择导入内容 · " + (units.size - excluded.size) + " 项")
    val indices = units.mapIndexed { i, item -> item.str("index").toIntOrNull() ?: i }
    LazyColumn(Modifier.heightIn(max = 360.dp)) {
        itemsIndexed(units) { i, item ->
            val idx = indices[i]
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(idx !in excluded, { if (it) excluded.remove(idx) else excluded.add(idx) })
                IgngTextField(rename[idx.toString()] ?: item.name, { rename[idx.toString()] = it }, "第 " + (i + 1) + " 项")
            }
        }
    }
    Action("确认导入", !busy && title.isNotBlank() && (units.isEmpty() || excluded.size < units.size), true) {
        perform {
            update(send("importCommit", obj("title" to title, "description" to description, "type" to type,
                "authorLimited" to limited, "mediaAuthorLimited" to mediaLimited,
                "galleryFormat" to gallery, "visibility" to "PRIVATE", "creationOrigin" to origin, "reprintOriginalAuthor" to author,
                "coverMode" to if (cover) "AUTO_CROP" else "NONE", "includedIndices" to indices.filterNot { it in excluded }.ifEmpty { null },
                "renameMap" to JsonObject(rename.mapValues { JsonPrimitive(it.value) })), job.id).sub("job"))
        }
    }
}

@Composable internal fun Studio.ExportBook() {
    val context = LocalContext.current
    var options by remember { mutableStateOf(obj()) }
    var format by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var artifact by remember { mutableStateOf(obj()) }
    val key = "export_$work"
    suspend fun status(id: String) { artifact = query("exportStatus", id).sub("artifact") }
    LaunchedEffect(Unit) {
        perform {
            options = query("exports")
            format = options.sub("policy").rows("formats").firstOrNull()?.str("key").orEmpty()
            shelf.read(key)?.id?.takeIf { it.isNotBlank() }?.let { status(it) }
        }
    }
    LaunchedEffect(artifact.id, artifact.str("status")) {
        if (artifact.str("status") in listOf("QUEUED", "BUILDING")) while (isActive) {
            delay(2500)
            if (!busy) perform { status(artifact.id) }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) perform {
            withContext(Dispatchers.IO) {
                val tmp = File.createTempFile("export-", ".part", context.cacheDir)
                try {
                    repo.download(work, artifact.id, tmp)
                    check(tmp.length() > 0 && (artifact.num("fileBytes") == 0 || tmp.length() == artifact.num("fileBytes").toLong())) {
                        "导出文件不完整"
                    }
                    if (artifact.str("fileSha256").isNotBlank()) {
                        val digest = MessageDigest.getInstance("SHA-256")
                        tmp.inputStream().use { input ->
                            val buffer = ByteArray(65536)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                digest.update(buffer, 0, n)
                            }
                        }
                        check(digest.digest().joinToString("") { "%02x".format(it) } == artifact.str("fileSha256")) { "导出校验失败" }
                    }
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { out -> tmp.inputStream().use { it.copyTo(out) } }
                } finally { tmp.delete() }
            }
            notice = "导出文件已保存"
        }
    }
    Form {
        Heading(book.title)
        Hint("导出已发布版本。未勾选时导出全部可用内容。")
        Choices(format, options.sub("policy").rows("formats").associate { it.str("key") to it.str("key") }) { format = it }
        options.rows("units").forEach { unit ->
            Toggle(unit.str("title"), unit.id in selected) { selected = if (it) selected + unit.id else selected - unit.id }
        }
        Action("生成文件", !busy && format.isNotBlank(), true) {
            perform {
                val result = send("export", obj("format" to format, "scope" to obj(
                    "mode" to if (selected.isEmpty()) "FULL" else "NODES", "nodeIds" to selected)))
                artifact = result.sub("artifact")
                check(artifact.id.isNotBlank()) { "导出任务创建失败" }
                shelf.put(key, obj("id" to artifact.id))
            }
        }
        if (artifact.isNotEmpty()) {
            Hint(artifact.str("stageLabel") + " " + artifact.str("errorMessage"))
            if (artifact.str("status") == "READY") Action("保存到设备", !busy, true) { save.launch(artifact.str("fileName")) }
            else Action("刷新进度", !busy) { perform { status(artifact.id) } }
        }
    }
}
