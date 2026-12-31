package net.igng.core.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class ReviewSessionTest {
    private val base = "https://example.test/api/v1"
    private var generation = 0
    private var time = 0L
    private val session = ReviewSession(base, { generation }, { time })

    private fun headers(path: String) = session.headers(path.toHttpUrl())
    private fun ack(path: String) = headers(path)[ReviewSession.ACK_HEADER]

    @Test
    fun exactVersionedAttachmentsOnly() {
        val target = "$base/resource/1"
        val file = "$base/files/7?context=1&version=42"
        assertNull(ack(target))
        assertTrue(session.confirm(target, "signed"))
        assertNull(ack(file))
        session.bindAttachments(target, listOf(file, "https://external.test/api/v1/files/7"))
        assertEquals("signed", ack(file))
        assertNull(ack("$base/files/7?context=2&version=42"))
        assertNull(ack("$base/files/7"))
        assertNull(ack("$target/other"))
        assertFalse(session.confirm(target, "bad\r\nheader"))
        for (url in listOf("https://external.test/api/v1/f", "http://example.test/api/v1/f",
            "https://example.test:9000/api/v1/f", "https://example.test/api/v10/f")
        ) {
            assertFalse(session.confirm(url, "signed"))
            assertTrue(headers(url).isEmpty())
        }
    }

    @Test
    fun forgettingOneTargetDropsAllItsSubjectsOnly() {
        val root = "$base/resource/1"
        assertTrue(session.confirm(root, "root", ""))
        assertTrue(session.confirm(root, "cover", "cover"))
        assertTrue(session.confirm("${root}0", "other", ""))
        session.forget(root)
        assertNull(ack("$root/media/7"))
        assertEquals("other", ack("${root}0"))
    }

    @Test
    fun rootAndChildAreScopedAndExpireWithSession() {
        val root = "$base/resource/1"
        val identifier = headers(root)[ReviewSession.SESSION_HEADER]
        assertTrue(session.confirm(root, "root", ""))
        assertTrue(session.confirm(root, "child", "item2"))
        assertEquals("root,child", ack("$root/media/7?item=2"))
        assertNull(ack("$base/resource/10"))
        assertTrue(session.confirm(root, "volume,chapter", "item3"))
        assertEquals("root,volume,chapter,child", ack("$root/media/7?item=3"))
        assertFalse(session.confirm(root, "a,,b", "item3"))
        assertFalse(session.confirm(root, "1,2,3,4,5,6,7,8,9", "item4"))
        assertTrue(session.hasConfirmation(root, setOf("", "cover")))
        assertFalse(session.hasConfirmation(root, setOf("cover")))
        time += 30 * 60_000
        assertFalse(session.hasConfirmation(root, setOf("", "cover")))
        assertNull(ack(root))
        assertTrue(session.confirm(root, "new"))
        assertTrue(session.confirm(root, "cover", "cover"))
        generation++
        assertFalse(session.hasConfirmation(root, setOf("", "cover")))
        assertNotEquals(identifier, headers(root)[ReviewSession.SESSION_HEADER])
        assertNull(ack(root))
    }
}
