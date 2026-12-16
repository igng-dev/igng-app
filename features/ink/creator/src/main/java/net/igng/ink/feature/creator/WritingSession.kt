package net.igng.ink.feature.creator

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.igng.core.network.ApiException

internal fun Obj.text() = rows("runs").joinToString("") { it.str("text") }
internal fun paragraph(text: String = "") = obj("id" to uuid(), "type" to "text",
    "runs" to if (text.isEmpty()) emptyList() else listOf(obj("text" to text, "marks" to obj())))

internal fun Obj.slice(from: Int, to: Int): List<Obj> {
    var offset = 0
    return rows("runs").mapNotNull { run ->
        val text = run.str("text")
        val begin = maxOf(0, from - offset)
        val end = minOf(text.length, to - offset)
        offset += text.length
        if (end > begin) run.change("text" to text.substring(begin, end)) else null
    }
}

internal fun Obj.withRuns(runs: List<Obj>): Obj {
    val result = mutableListOf<Obj>()
    for (run in runs) {
        if (run.str("text").isEmpty()) continue
        val prev = result.lastOrNull()
        if (prev != null && prev.sub("marks") == run.sub("marks")) {
            result[result.lastIndex] = prev.change("text" to prev.str("text") + run.str("text"))
        } else result.add(run)
    }
    return change("runs" to result)
}

internal fun Obj.replaceRange(start: Int, end: Int, insert: String): Obj {
    val left = slice(0, start)
    val right = slice(end, Int.MAX_VALUE)
    val source = if (end > start) slice(start, end).firstOrNull() else left.lastOrNull() ?: right.firstOrNull()
    return withRuns(left + obj("text" to insert, "marks" to (source?.sub("marks") ?: obj())) + right)
}

internal fun Obj.typed(next: String, cursor: Int): Obj {
    val old = text()
    val prefix = old.commonPrefixWith(next).length.coerceAtMost(cursor)
    val suffix = old.substring(prefix).commonSuffixWith(next.substring(prefix)).length
    return replaceRange(prefix, old.length - suffix, next.substring(prefix, next.length - suffix))
}

internal fun Obj.format(start: Int, end: Int, mark: String, value: Any): Obj {
    val selection = slice(start, end)
    val clear = selection.all { it.sub("marks").str(mark) == value.toString() }
    return withRuns(slice(0, start) + selection.map {
        val marks = it.sub("marks")
        it.change("marks" to if (clear) Obj(marks - mark) else marks.change(mark to value))
    } + slice(end, Int.MAX_VALUE))
}

internal fun Obj.splitLines(): List<Obj> {
    val lines = text().split('\n')
    var start = 0
    return lines.mapIndexed { index, line ->
        val block = if (index == 0) this else paragraph()
        block.withRuns(slice(start, start + line.length)).also { start += line.length + 1 }
    }
}

internal class WritingSession(private val studio: Studio, val id: String) {
    private val work = studio.work
    val key = "node_" + work + "_" + id
    private var base = 0
    private var dirty = false
    private val upload = Mutex()
    private val disk = Mutex()
    private var timer: Job? = null
    private var pending: Job? = null
    private val undo = ArrayDeque<Obj>()
    private val redo = ArrayDeque<Obj>()
    var node by mutableStateOf(obj())
        private set
    var remote by mutableStateOf<Obj?>(null)
        private set
    var status by mutableStateOf("")
    var syncing by mutableStateOf(false)

    private suspend fun fetch(): Obj {
        val response = studio.repo.query("node", work, id).result()
        val full = response.sub("node")
        check(response.num("version") > 0 && response.num("bodyFormatVersion") == 2 && full.id == id &&
            (full.kind != "CHAPTER" || (full["blocks"] is kotlinx.serialization.json.JsonArray &&
                full.rows("blocks").all { it.str("type") in listOf("text", "divider", "image") }))) {
            "正文格式暂不兼容，请更新应用"
        }
        return response
    }

    suspend fun load() {
        val local = studio.shelf.read(key)
        val cloud = try { fetch() } catch (e: ApiException) {
            if (local == null || e.statusCode in 400..499) throw e
            null
        }
        val state = if (local?.str("dirty") == "true" || cloud == null) checkNotNull(local) else cloud
        base = state.num("version")
        node = state.sub("node")
        dirty = state.str("dirty") == "true"
        check(base > 0 && node.id == id) { "本机草稿无法读取" }
        if (cloud != null && base != cloud.num("version")) remote = cloud
        persist()
        status = when {
            remote != null -> "发现其他端的修改"
            dirty -> "本机草稿 · 等待同步"
            cloud == null -> "离线副本"
            else -> "已同步"
        }
        if (dirty && remote == null && cloud != null) schedule()
    }

    suspend fun persist() = disk.withLock {
        studio.shelf.put(key, obj("version" to base, "dirty" to dirty, "node" to node))
    }

    private fun schedule() {
        pending?.cancel()
        pending = studio.scope.launch {
            delay(180)
            val snapshot = node
            try {
                persist()
                if (snapshot === node && dirty) status = "已存本机"
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                status = "本机写入失败"
            }
        }
        timer?.cancel()
        timer = studio.scope.launch {
            delay(1800)
            studio.scope.launch { sync() }
        }
    }

    fun update(next: Obj, record: Boolean = true) {
        if (next == node) return
        if (record) {
            undo.addLast(node)
            if (undo.size > 60) undo.removeFirst()
            redo.clear()
        }
        node = next
        dirty = true
        status = "编辑中"
        schedule()
    }

    fun step(back: Boolean) {
        val target = (if (back) undo else redo).removeLastOrNull() ?: return
        (if (back) redo else undo).addLast(node)
        update(target, false)
    }

    suspend fun resolve(useCloud: Boolean) = upload.withLock {
        val other = remote ?: return@withLock
        studio.shelf.put("backup_$key", obj("node" to if (useCloud) node else other.sub("node")))
        base = other.num("version")
        if (useCloud) {
            node = other.sub("node")
            undo.clear()
            redo.clear()
        }
        dirty = !useCloud
        remote = null
        persist()
        status = if (useCloud) "已采用云端" else "已保留本机版本"
        if (dirty) schedule()
    }

    suspend fun sync() = upload.withLock {
        if (remote != null || !dirty) return@withLock
        syncing = true
        try {
            val snapshot = node
            persist()
            val response = studio.repo.saveNode(work, id, base, snapshot).result()
            val saved = response.sub("node")
            check(saved.id == id && saved.num("version") >= base) { "未收到章节版本，请刷新" }
            base = saved.num("version")
            dirty = snapshot !== node
            persist()
            status = if (dirty) "已存本机 · 等待同步" else "已同步"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is ApiException && e.statusCode == 409) {
                remote = runCatching { fetch() }.getOrNull()
            }
            status = if (remote != null) "其他端有修改" else "未同步 · " + e.explain()
        } finally { syncing = false }
    }

    suspend fun split(at: Int, offset: Int) {
        val snapshot = node
        close()
        check(!dirty && remote == null && node === snapshot) { "请先同步当前章节，再拆章" }
        val fresh = studio.repo.query("draft", work).result()
        val siblings = fresh.children(snapshot.str("parentId"))
        check(fresh.num("bodyFormatVersion") == 2 && siblings.find { it.id == id }?.num("version") == base) {
            "章节位置或内容已变化，请刷新后重试"
        }
        check(snapshot === node) { "拆章前内容发生变化，请重新选择" }
        val newId = uuid()
        val changes = splitChapter(snapshot, siblings, at, offset, newId)
        studio.repo.command("save", work, input = obj("changes" to changes, "bodyFormatVersion" to 2,
            "version" to fresh.num("version"))).result()
        studio.editor = null
        studio.panel = Panel.BOOK
        studio.open(work)
        studio.edit(newId)
    }

    suspend fun close() {
        timer?.cancel()
        pending?.cancel()
        persist()
        sync()
        persist()
    }
}

internal fun splitChapter(node: Obj, siblings: List<Obj>, at: Int, offset: Int, newId: String): List<Obj> {
    val blocks = node.rows("blocks")
    val current = blocks.getOrNull(at) ?: error("请先在正文中选择拆分位置")
    val text = current.text()
    check(current.str("type") == "text" && offset in 0..text.length) { "请选择文字段落" }
    val left = blocks.take(at) + if (offset > 0) listOf(current.withRuns(current.slice(0, offset))) else emptyList()
    val right = if (offset < text.length) {
        val rest = current.withRuns(current.slice(offset, text.length))
        listOf(if (offset > 0) rest.change("id" to uuid()) else rest) + blocks.drop(at + 1)
    } else blocks.drop(at + 1)
    val index = siblings.indexOfFirst { it.id == node.id }
    check(index >= 0 && left.isNotEmpty() && right.isNotEmpty()) { "请在章节中间拆分" }
    val name = node.name.take(197).trimEnd { it.isHighSurrogate() } + "（下）"
    val order = siblings[index].num("order") + 1
    val created = obj("id" to newId, "kind" to "CHAPTER", "space" to "BODY",
        "name" to name, "parentId" to node["parentId"], "order" to order, "blocks" to right, "formatVersion" to 2)
    val checkpoint = obj("id" to node.id, "blocks" to left, "formatVersion" to 2, "checkpoint" to true)
    var last = order
    val moved = siblings.drop(index + 1).mapNotNull { item ->
        last = maxOf(item.num("order"), last + 1)
        if (last == item.num("order")) null else obj("id" to item.id, "order" to last)
    }
    return listOf(checkpoint, created) + moved
}
