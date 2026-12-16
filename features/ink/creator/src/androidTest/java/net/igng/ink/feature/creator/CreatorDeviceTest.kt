package net.igng.ink.feature.creator

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import net.igng.core.designsystem.IgngTheme
import net.igng.core.model.ThemeMode
import net.igng.core.network.IgngClientConfig
import net.igng.core.network.IgngHttpClient
import net.igng.ink.core.data.InkCreatorRepository
import net.igng.ink.core.model.InkSiteEndpoints
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*

class CreatorDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val server = MockWebServer()
    private val saves = ConcurrentLinkedQueue<Obj>()
    private val shelf = Shelf(File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, uuid()))
    private lateinit var studio: Studio
    @Volatile private var conflict = false

    @Volatile private var offline = false
    private val uploads = ConcurrentLinkedQueue<String>()
    private val pagesSaved = ConcurrentLinkedQueue<Obj>()

    @Before fun start() {
        val book = obj("id" to 12, "type" to "MANUSCRIPT", "metadata" to obj("title" to "海边"),
            "version" to 17, "bodyFormatVersion" to 2)
        val row = obj("id" to "line1234", "kind" to "CHAPTER", "space" to "BODY", "name" to "渡口", "version" to 4)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (offline) return MockResponse().setResponseCode(503).setBody("{}")
                if (request.requestUrl?.encodedPath?.endsWith("/upload") == true) {
                    uploads.add(request.getHeader("Idempotency-Key") ?: "")
                    if (uploads.size == 2) return MockResponse().setResponseCode(503).setBody("{}")
                    val media = obj("id" to uploads.size.toString().repeat(32))
                    return MockResponse().setBody(obj("result" to obj("media" to media)).toString())
                }
                val body = if (request.method == "POST") Json.parseToJsonElement(request.body.readUtf8()).jsonObject else obj()
                val op = request.requestUrl?.queryParameter("op") ?: body.str("op")
                val result = when (op) {
                    "works" -> obj("works" to listOf(book))
                    "draft" -> book.change("nodes" to listOf(row, obj("id" to "episode", "kind" to "FOLDER", "name" to "插画")))
                    "save" -> {
                        pagesSaved.add(body.sub("input"))
                        obj("version" to 18)
                    }
                    "node" -> obj("version" to if (conflict) 8 else 4, "bodyFormatVersion" to 2,
                        "node" to row.change("blocks" to listOf(paragraph(if (conflict) "远端修订" else "海风吹过。"))))
                    "edit" -> {
                        saves.add(body)
                        if (conflict) return MockResponse().setResponseCode(409).setBody("{}")
                        obj("version" to 18, "node" to row.change("version" to 7), "bodyFormatVersion" to 2)
                    }
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setHeader("Content-Type", "application/json").setBody(obj("result" to result).toString())
            }
        }
        server.start()
        val base = server.url("/").toString()
        val client = IgngHttpClient(IgngClientConfig("igng_ink_android", "1", "test", InkSiteEndpoints(base, base)),
            { "device" }, { "fixture" })
        compose.setContent {
            val scope = rememberCoroutineScope()
            studio = remember { Studio(InkCreatorRepository(client, 21), shelf, 21, scope) }
            IgngTheme(themeMode = ThemeMode.SYSTEM, hapticsEnabled = false) { CreatorWorkspace(studio, {}, {}) }
        }
    }

    @After fun finish() { server.shutdown() }

    private fun waitFor(text: String) {
        compose.waitUntil(20000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun write() {
        waitFor("海边")
        compose.onNodeWithText("海边").performClick()
        waitFor("渡口")
        compose.onNodeWithText("渡口").performClick()
        waitFor("海风吹过。")
        compose.onNodeWithText("海风吹过。").performTextReplacement("海风吹过。\n潮水退去。")
        waitFor("潮水退去。")
    }

    @Test fun directoryOpensBodyAndSyncUsesNodeVersion() {
        write()
        compose.onNodeWithText("同步").performClick()
        compose.waitUntil(15000) { saves.isNotEmpty() && studio.editor?.status == "已同步" }
        val sent = saves.first()
        assertEquals("21", sent.str("owner"))
        assertEquals(4, sent.sub("input").num("baseVersion"))
        assertEquals(2, sent.sub("input").sub("node").rows("blocks").size)
        compose.onNodeWithText("预览").performClick()
        compose.onNodeWithText("潮水退去。").assertExists()
        compose.onNodeWithText("写作").performClick()
        compose.onNodeWithText("潮水退去。").performTextReplacement("退潮。")
        compose.onNodeWithText("同步").performClick()
        compose.waitUntil(15000) { saves.size == 2 }
        assertEquals(7, saves.last().sub("input").num("baseVersion"))
    }

    @Test fun versionConflictNeverSilentlyOverwrites() {
        write()
        conflict = true
        compose.onNodeWithText("同步").performClick()
        waitFor("另一端更新了这份草稿")
        compose.onNodeWithText("采用云端").performClick()
        waitFor("远端修订")
        val backup = runBlocking { shelf.read("backup_node_12_line1234") }
        assertTrue(backup!!.sub("node").summary().contains("潮水退去。"))
        assertEquals(1, saves.size)
    }

    @Test fun failedSyncRecoversLocalDraftAfterLeavingEditor() {
        write()
        offline = true
        compose.onNodeWithContentDescription("返回").performClick()
        waitFor("新建章节")
        compose.waitUntil(20000) { !studio.busy }
        compose.onNodeWithText("渡口").performClick()
        waitFor("潮水退去。")
        assertTrue(saves.isEmpty())
        val local = runBlocking { shelf.read("node_12_line1234") }
        assertEquals("true", local?.str("dirty"))
        assertEquals(4, local?.num("version"))
    }

    @Test fun pageRetrySkipsCompletedFileAndAttachesWholeBatch() {
        waitFor("海边")
        val pages = List(2) { obj("id" to uuid(), "mime" to "image/png") }
        val batch = uuid()
        runBlocking {
            shelf.put("queue_$batch", obj("id" to batch, "parent" to "episode", "work" to 12, "pages" to pages))
            pages.forEach { File(shelf.root, it.id).writeBytes(byteArrayOf(1, 2)) }
            assertTrue(runCatching { processPages(studio.repo, shelf, batch) {} }.isFailure)
            assertEquals(0, pagesSaved.size)
            assertEquals(1, shelf.read("queue_$batch")!!.rows("pages").count { it.str("mediaId").isNotEmpty() })
            processPages(studio.repo, shelf, batch) {}
            assertEquals("已完成", shelf.read("queue_$batch")?.str("status"))
            assertTrue(pages.none { File(shelf.root, it.id).exists() })
        }
        assertEquals(listOf(pages[0].id, pages[1].id, pages[1].id), uploads.toList())
        assertEquals(pages.map { it.id }, pagesSaved.single().rows("changes").map { it.id })
        assertEquals(17, pagesSaved.single().num("version"))
    }
}
