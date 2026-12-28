package net.igng.ink.feature.creator

import android.util.AtomicFile
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import net.igng.core.network.ApiException
import net.igng.core.network.ApiResult
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCreatorRepository
import java.io.File
import java.util.UUID

interface CreatorHost { val container: InkAppContainer }

internal typealias Obj = JsonObject
internal fun uuid() = UUID.randomUUID().toString()
private fun element(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is Number -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is Iterable<*> -> JsonArray(value.map(::element))
    is String -> JsonPrimitive(value)
    else -> error("不支持的字段类型")
}
internal fun obj(vararg values: Pair<String, Any?>) = Obj(values.associate { it.first to element(it.second) })
internal fun Obj.change(vararg values: Pair<String, Any?>) = Obj(this + obj(*values))
internal fun Obj.str(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun Obj.num(key: String) = str(key).toIntOrNull() ?: 0
internal fun Obj.sub(key: String) = get(key) as? Obj ?: obj()
internal fun Obj.rows(key: String) = (get(key) as? JsonArray).orEmpty().filterIsInstance<Obj>()
internal fun Obj.strings(key: String) = (get(key) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
internal val Obj.id get() = str("id")
internal val Obj.kind get() = str("kind")
internal val Obj.name get() = str("name")
internal val Obj.title get() = sub("metadata").str("title").ifBlank { "未命名作品" }
internal val Obj.gallery get() = str("type") == "GALLERY"
internal fun Obj.children(parent: String = "") = rows("nodes").filter {
    it.str("space") != "SUPPLEMENTAL" && it.str("parentId") == parent
}.sortedBy { it.num("order") }

internal fun ApiResult<Obj>.result(): Obj = when (this) {
    is ApiResult.Success -> data["result"] as? Obj ?: error("服务返回的数据不完整，请刷新")
    is ApiResult.Failure -> throw error
}
internal fun Throwable.explain() = when {
    this is ApiException && errorCode == "auth.insufficient_scope" -> "需要创作权限，请重新登录授权"
    this is ApiException -> serverMessage.ifBlank { message }
    this is IllegalStateException -> message ?: "操作失败"
    else -> "请检查网络或设备存储空间后重试"
}

internal class Shelf(val root: File) {
    private fun file(key: String): AtomicFile {
        require(key.matches(Regex("[a-zA-Z0-9_-]+")))
        return AtomicFile(File(root, "$key.json"))
    }
    suspend fun read(key: String): Obj? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            try { Json.parseToJsonElement(file(key).readFully().decodeToString()).jsonObject }
            catch (_: java.io.FileNotFoundException) { null }
        }
    }
    suspend fun put(key: String, data: Obj) = withContext(Dispatchers.IO + NonCancellable) {
        val bytes = data.toString().encodeToByteArray()
        synchronized(lock) {
            val file = file(key)
            val out = file.startWrite()
            try {
                out.write(bytes)
                file.finishWrite(out)
            } catch (e: Exception) {
                file.failWrite(out)
                throw e
            }
        }
    }
    companion object { private val lock = Any() }
}

internal enum class Panel(val label: String) {
    HOME("创作中心"), BOOK("作品目录"), EDIT("编辑"), PROFILE("作品资料"),
    NOTES("随笔"), SUBMIT("发布与送审"), REVIEW("审核记录"), ACCESS("读者权限"),
    STATS("创作数据"), IMPORT("导入作品"), EXPORT("导出作品"), QUEUE("上传队列")
}

internal class Studio(
    val repo: InkCreatorRepository,
    val shelf: Shelf,
    val owner: Long,
    val scope: CoroutineScope,
) {
    var panel by mutableStateOf(Panel.HOME)
    var busy by mutableStateOf(false)
    var notice by mutableStateOf("")
    var works by mutableStateOf(emptyList<Obj>())
    var search by mutableStateOf("")
    var filter by mutableStateOf("ALL")
    var cursor by mutableStateOf("")
    var book by mutableStateOf(obj())
    var lastReceipt by mutableStateOf(obj())
    var editor by mutableStateOf<WritingSession?>(null)
    val work get() = book.num("id")
    var folder by mutableStateOf("")
    var offline by mutableStateOf(false)

    fun perform(action: suspend Studio.() -> Unit) {
        if (busy) return
        busy = true
        notice = ""
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { notice = e.explain() }
            finally { busy = false }
        }
    }

    suspend fun query(op: String, id: String? = null, vararg args: Pair<String, String?>) =
        repo.query(op, work.takeIf { it > 0 }, id, mapOf(*args)).result()

    suspend fun send(op: String, input: Obj = obj(), id: String? = null) =
        repo.command(op, work.takeIf { it > 0 }, id, input).result()

    fun home(more: Boolean = false) = perform {
        panel = Panel.HOME
        book = obj()
        folder = ""
        val cache = search.isBlank() && filter == "ALL"
        if (!more) {
            cursor = ""
            works = emptyList()
        }
        try {
            val page = query("works", null, "q" to search.ifBlank { null }, "status" to filter,
                "cursor" to cursor.takeIf { more })
            val items = ((if (more) works else emptyList()) + page.rows("works")).distinctBy { it.id }
            // Publish the list after the final suspension so the first tap can navigate.
            if (cache) {
                try { shelf.put("works", obj("works" to items)) }
                catch (_: java.io.IOException) { notice = "无法缓存作品列表" }
            }
            cursor = page.str("nextCursor")
            offline = false
            works = items
        } catch (e: ApiException) {
            if (cache && !more && e.statusCode !in 400..499) {
                works = shelf.read("works")?.rows("works").orEmpty()
                offline = true
            }
            throw e
        }
    }

    suspend fun open(id: Int = work, target: Panel = Panel.BOOK) {
        val key = "book_$id"
        val draft = try {
            repo.query("draft", id).result().also {
                check(it.num("bodyFormatVersion") == 2 && it.num("id") == id) { "请更新应用后再编辑" }
                shelf.put(key, it)
                offline = false
            }
        } catch (e: ApiException) {
            if (e.statusCode in 400..499) throw e
            offline = true
            shelf.read(key) ?: throw e
        }
        if (work != id) lastReceipt = obj()
        book = draft
        if (book.children().none { it.id == folder }) folder = ""
        panel = target
    }

    suspend fun save(changes: List<Obj> = emptyList(), delete: List<String> = emptyList(), metadata: Obj? = null) {
        check(!offline) { "请联网刷新目录后再操作" }
        val fields = obj("version" to book.num("version"), "bodyFormatVersion" to 2,
            "changes" to changes, "deletedIds" to delete)
        send("save", if (metadata == null) fields else fields.change("metadata" to metadata))
        open()
        notice = "已保存"
    }

    suspend fun edit(id: String) {
        val session = WritingSession(this, id)
        session.load()
        editor = session
        panel = Panel.EDIT
    }
}
