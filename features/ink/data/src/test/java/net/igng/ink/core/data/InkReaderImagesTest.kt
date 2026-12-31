package net.igng.ink.core.data

import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InkReaderImagesTest {
    @get:Rule val root = TemporaryFolder()
    private val page = "https://example.org/api/v1/ink/works/7/media/p1?v=1&g=2&a=3"

    private fun visit(
        localCopy: Boolean = false,
        active: () -> Boolean = { true },
        offline: suspend (String) -> File? = { null },
        fetch: suspend (String, File) -> Unit,
    ) = InkReaderImages({ root.root }, active, localCopy, offline, fetch)

    @Test
    fun scrollingBackReusesBytesUntilExitAndVariantsStaySeparate() = runBlocking {
        val requests = AtomicInteger()
        val images = visit { url, file ->
            requests.incrementAndGet()
            file.writeText(url)
        }
        val pages = (1..50).map { "$page&node=$it" }
        val files = pages.associateWith { images.resolve(it) }
        pages.reversed().forEach { assertEquals(files[it], images.resolve(it)) }
        assertEquals(50, requests.get())
        assertEquals(50, files.values.distinct().size)
        assertNotEquals(images.resolve(page), images.resolve(page.replace("&g=2", "&g=3")))
        images.stop()
        images.cleanup()
        assertFalse(files.values.any { it.exists() })
        assertTrue(runCatching { images.resolve(page) }.exceptionOrNull() is IOException)

        val fresh = visit { _, file -> file.writeText("fresh") }
        assertNotEquals(images.model(page), fresh.model(page))
        assertEquals("fresh", fresh.resolve(page).readText())
        fresh.stop()
        fresh.cleanup()
    }

    @Test
    fun recycledCellDoesNotCancelSharedRequestAndFailureCanRetry() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val proceed = CompletableDeferred<Unit>()
        val requests = AtomicInteger()
        val images = visit { url, file ->
            requests.incrementAndGet()
            file.writeText("partial")
            if (url == page) {
                started.complete(Unit)
                proceed.await()
            } else if (requests.get() == 2) {
                throw IOException("interrupted")
            }
            file.writeText("complete")
        }
        val first = async { images.resolve(page) }
        started.await()
        first.cancelAndJoin()
        val returns = List(6) { async { images.resolve(page) } }
        proceed.complete(Unit)
        assertEquals(1, returns.awaitAll().distinct().size)
        assertEquals(1, requests.get())
        val other = "$page&node=2"
        assertTrue(runCatching { images.resolve(other) }.exceptionOrNull() is IOException)
        assertEquals(1, root.root.walk().count { it.isFile })
        assertEquals("complete", images.resolve(other).readText())
        assertEquals(3, requests.get())
        images.stop()
        images.cleanup()
    }

    @Test
    fun exitCancelsPendingPageAndCleansPartialFile() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val images = visit { _, file ->
            file.writeText("partial")
            started.complete(Unit)
            awaitCancellation()
        }
        val request = async { images.resolve(page) }
        started.await()
        images.stop()
        images.cleanup()
        request.join()
        assertTrue(request.isCancelled)
        assertTrue(root.root.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun localReaderNeverFetchesOrDeletesDownloadsAndStopsOnAccountChange() = runBlocking {
        val saved = root.newFile().apply { writeText("saved") }
        var sameAccount = true
        val images = visit(
            localCopy = true,
            active = { sameAccount },
            offline = { url -> saved.takeIf { url == page } },
        ) { _, _ -> error("local read contacted the server") }
        assertEquals(saved, images.resolve(page))
        images.invalidate(page, saved)
        assertTrue(runCatching { images.resolve("$page&missing") }.exceptionOrNull() is IOException)
        sameAccount = false
        assertTrue(runCatching { images.resolve(page) }.exceptionOrNull() is IOException)
        images.stop()
        images.cleanup()
        assertEquals("saved", saved.readText())
    }
}
