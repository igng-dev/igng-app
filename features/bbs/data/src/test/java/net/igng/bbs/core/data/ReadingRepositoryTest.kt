package net.igng.bbs.core.data

import net.igng.bbs.core.model.*
import org.junit.Assert.*
import org.junit.Test

class ReadingRepositoryTest {
    private val row = LocalReadingHistoryEntry("post_1", 1, "文章", "作者", progressRatio = 0.6f)
    private fun pending(id: String) = PendingRead(2, ReadingOp("read", opId = id, postId = "post_1",
        revision = 4, percent = 60, seconds = 3, readAt = "2026-12-14T01:00:00Z"))
    private val first = pending("reading1")
    private val second = pending("reading2")
    private val cache = ReadingCache(epoch = 2, entries = listOf(row))

    @Test fun coalescesOnlyUnsentDeltas() {
        assertEquals(6, cache.enqueue(first).enqueue(second).queue.single().op.seconds)
        val sent = first.copy(sent = true)
        val staging = cache.enqueue(sent).enqueue(second)
        assertEquals(2, staging.queue.size)
        val result = staging.acknowledge(listOf(sent), ReadingReceipt(2, false,
            listOf(ReadingResult("reading1", "duplicate", 5))))
        assertEquals(5, result.queue.single().op.revision)
        assertEquals(3, result.queue.single().op.seconds)
    }

    @Test fun prioritizeRemovalsWithoutReorderingSameArticleWrites() {
        val remove = PendingRead(2, ReadingOp("remove", postId = "post_2"))
        val same = PendingRead(2, ReadingOp("remove", postId = "post_1"))
        assertEquals(listOf(remove), cache.copy(queue = listOf(first, remove)).nextBatch())
        assertEquals(listOf(first), cache.copy(queue = listOf(first, same)).nextBatch())
    }

    @Test fun neverCoalesceAcrossUtcDaysOrGenerations() {
        val tomorrow = second.copy(op = second.op.copy(readAt = "2026-12-15T00:00:01Z"))
        assertEquals(2, cache.enqueue(first).enqueue(tomorrow).queue.size)
        assertEquals(2, cache.enqueue(first).enqueue(second.copy(epoch = 3)).queue.size)
    }

    @Test fun privacyChangeDiscardsUnsentProgressAndAcknowledgements() {
        val pause = PendingRead(2, ReadingOp("pause", opId = "pause0001"))
        val result = cache.copy(acknowledged = mapOf("post_1" to 4), queue = listOf(pause, second))
            .acknowledge(listOf(pause), ReadingReceipt(3, true, listOf(ReadingResult("pause0001", "saved"))))
        assertTrue(result.paused)
        assertTrue(result.acknowledged.isEmpty())
        assertTrue(result.queue.isEmpty())
    }

    @Test fun clearInvalidatesLocalQueueAndResume() {
        val result = cache.enqueue(first).enqueue(second).acknowledge(listOf(first),
            ReadingReceipt(3, false, listOf(ReadingResult("reading1", "expired"))))
        assertTrue(result.entries.isEmpty())
        assertTrue(result.queue.isEmpty())
        assertTrue(result.conflicts.isEmpty())
    }

    @Test fun conflictingReadingPositionsRequireExplicitChoice() {
        val remote = ReadingProgress(revision = 8, percent = 85)
        val result = cache.enqueue(first).acknowledge(listOf(first),
            ReadingReceipt(2, false, listOf(ReadingResult("reading1", "conflict", 8, remote))))
        assertEquals(85, result.conflicts.single().remote.percent)
        assertEquals(row, result.conflicts.single().local)
        assertTrue(result.queue.isEmpty())
    }
}
