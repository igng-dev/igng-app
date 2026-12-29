package net.igng.ink.feature.reader

import androidx.compose.ui.text.AnnotatedString
import net.igng.core.network.ApiException
import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNodePayloadDto
import net.igng.ink.core.model.InkNodeReviewStatusDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderNavigationAndPaginationTest {

    @Test
    fun currentChapterAndSiblingRevocationsHaveDifferentScopes() {
        fun denied(status: Int, code: String, requested: String = "next") =
            readerRevocation(ApiException(status, code, "测试"), requested, "reading")

        assertEquals(ReaderRevocation.WORK, denied(404, "ink.work_not_found"))
        assertEquals(ReaderRevocation.WORK, denied(403, "ink.work_forbidden"))
        assertEquals(ReaderRevocation.WORK, denied(410, "gone"))
        assertEquals(ReaderRevocation.OTHER_NODE, denied(404, "ink.node_not_found"))
        assertEquals(ReaderRevocation.VISIBLE_NODE, denied(404, "ink.node_not_found", "reading"))
        assertEquals(ReaderRevocation.VISIBLE_NODE, denied(403, "ink.node_not_found", "reading"))
        assertEquals(ReaderRevocation.NONE, denied(503, "ink.work_not_found", "reading"))
        assertEquals(ReaderRevocation.NONE, denied(0, "offline", "reading"))
    }

    @Test
    fun aNewTargetOrCancellationRejectsCompletionsFromTheOldRequest() {
        val navigation = ReaderChapterNavigation()
        val second = navigation.start("chapter_2")
        val third = navigation.start("chapter_3")
        assertFalse(navigation.canPublish(third, second.request))
        assertTrue(navigation.canPublish(third, third.request))
        assertFalse(navigation.canPublish(null, third.request))
    }

    @Test
    fun retryRetainsTheOriginalAnchorAndRejectsLateCompletions() {
        val navigation = ReaderChapterNavigation()
        val restore = PendingChapterRestore(episodeNodeId = "episode_2", comicPageId = "page_4")
        val first = navigation.start("episode_2", fromEnd = true, restore = restore, direction = 1)
        val failed = ReaderChapterTransition.Failed(first.request, "offline")
        assertFalse(navigation.canPublish(failed, first.request))

        val retry = navigation.retry(failed, forceRefresh = true)
        assertEquals(restore, retry.request.restore)
        assertTrue(retry.request.fromEnd)
        assertTrue(retry.request.forceRefresh)
        // The adjacent-hop direction survives a retry so the post-commit peek rotation stays correct.
        assertEquals(1, retry.request.direction)
        assertFalse(navigation.canPublish(retry, first.request))
        assertTrue(navigation.canPublish(retry, retry.request))
    }

    @Test
    fun scrollWindowDoesNotEvictAChapterTheReaderReturnedToWhileLoading() {
        fun chapter(id: String) = InkNodeDetailDto(node = InkNodePayloadDto(id = id))
        val first = chapter("first")
        val second = chapter("second")
        val incoming = chapter("third")
        val window = listOf(first, second)
        assertNull(appendReaderChapter(window, first.node.id, incoming, capacity = 2))
        assertEquals(listOf(second, incoming), appendReaderChapter(window, second.node.id, incoming, capacity = 2))
        assertNull(appendReaderChapter(window, second.node.id, second, capacity = 2))
    }

    @Test
    fun adjacencyUsesThePayloadNeighborOrTheCurrentDirectoryIndex() {
        val chapter = InkNodeDetailDto(node = InkNodePayloadDto(id = "b"))
        val readable = listOf("a", "b", "c")
        assertEquals("a", resolveReaderNeighbor(chapter, readable, -1))
        assertEquals("c", resolveReaderNeighbor(chapter, readable, 1))
        assertEquals("d", resolveReaderNeighbor(chapter.copy(next = "d"), readable, 1))
        assertNull(resolveReaderNeighbor(chapter.copy(node = InkNodePayloadDto(id = "a")), readable, -1))
        assertNull(resolveReaderNeighbor(chapter, listOf("x", "y"), 1))
        assertNull(resolveReaderNeighbor(null, readable, 1))
    }

    // ---------------------------------------------------------------------
    // Novel pagination anchor resolution (half-open chunk ranges)
    // ---------------------------------------------------------------------

    private val block = InkBodyBlockDto(id = "b1", type = "text")

    private fun page(vararg items: NovelPageItem): NovelPageSlice = NovelPageSlice(
        showChapterHeader = false,
        showChapterFooter = false,
        items = items.toList(),
    )

    private fun chunk(
        start: Int,
        end: Int,
        isLastSlice: Boolean,
        blockId: String = "b1",
    ): NovelPageItem.TextChunk = NovelPageItem.TextChunk(
        block = if (blockId == block.id) block else block.copy(id = blockId),
        text = AnnotatedString("x".repeat((end - start).coerceAtLeast(1))),
        isLastSliceOfBlock = isLastSlice,
        blockPlainStart = start,
        blockPlainEnd = end,
        indentPrefixLen = 0,
        selectableEndInChunk = end - start,
        inlineBadgeCount = 0,
    )

    @Test
    fun anchorAtChunkBoundaryResolvesToTheLaterPageNotTheEarlierOne() {
        // One long paragraph split across two pages: page 0 owns [0, 100), page 1 owns [100, 200].
        val pages = listOf(
            page(chunk(start = 0, end = 100, isLastSlice = false)),
            page(chunk(start = 100, end = 200, isLastSlice = true)),
        )

        assertEquals(0, resolvePageIndexForAnchor(pages, ReadingPageAnchor("b1", 0), fallbackPage = 1))
        assertEquals(0, resolvePageIndexForAnchor(pages, ReadingPageAnchor("b1", 99), fallbackPage = 1))
        // This is the regression: blockPlainEnd of page 0 equals blockPlainStart of page 1, so the old
        // inclusive range check resolved page-1 anchors to page 0 and visibly jumped back one page.
        assertEquals(1, resolvePageIndexForAnchor(pages, ReadingPageAnchor("b1", 100), fallbackPage = 0))
        // The block's final slice owns its inclusive end offset.
        assertEquals(1, resolvePageIndexForAnchor(pages, ReadingPageAnchor("b1", 200), fallbackPage = 0))
    }

    @Test
    fun unknownOrMissingAnchorFallsBackToClampedPage() {
        val pages = listOf(page(chunk(0, 50, isLastSlice = true)))
        assertEquals(0, resolvePageIndexForAnchor(pages, null, fallbackPage = 3))
        assertEquals(0, resolvePageIndexForAnchor(pages, ReadingPageAnchor("missing", 10), fallbackPage = 2))
        assertEquals(0, resolvePageIndexForAnchor(emptyList(), ReadingPageAnchor("b1", 0), fallbackPage = 2))
    }

    @Test
    fun imageAnchorResolvesToItsOwnPage() {
        val imageBlock = InkBodyBlockDto(id = "img", type = "image", mediaId = "m1")
        val image = NovelPageItem.ImageBlock(
            block = imageBlock,
            boxPx = NovelImageBoxPx(widthPx = 100, heightPx = 100, hasKnownDims = true),
            commentCount = 0,
        )
        val pages = listOf(
            page(chunk(0, 30, isLastSlice = true)),
            page(image),
        )
        assertEquals(1, resolvePageIndexForAnchor(pages, ReadingPageAnchor("img", 0), fallbackPage = 0))
    }

    // ---------------------------------------------------------------------
    // Comic zoom predicate (eliminates the pager/pan dead band)
    // ---------------------------------------------------------------------

    @Test
    fun nearOneZoomSnapsBackToExactlyOneAndRealZoomIsCapped() {
        assertEquals(1f, resolveComicPinchZoom(1f), 0.0001f)
        // The old 1.02–1.05 band left the pager enabled while the pan detector consumed swipes.
        assertEquals(1f, resolveComicPinchZoom(1.03f), 0.0001f)
        assertEquals(1f, resolveComicPinchZoom(1.05f), 0.0001f)
        assertEquals(1.2f, resolveComicPinchZoom(1.2f), 0.0001f)
        assertEquals(3.2f, resolveComicPinchZoom(9.9f), 0.0001f)
    }

    @Test
    fun zoomPredicateMatchesTheSnappedScale() {
        assertFalse(isComicZoomed(1f))
        assertFalse(isComicZoomed(1.05f))
        assertTrue(isComicZoomed(1.051f))
        assertTrue(isComicZoomed(2.2f))
    }

    @Test
    fun preparedChapterPeekEligibilityRejectsRestrictedRedirectAndDuplicateNodes() {
        val cleanNext = InkNodeDetailDto(
            node = InkNodePayloadDto(id = "ch_2"),
            review = InkNodeReviewStatusDto(level = "PASSED"),
        )
        assertTrue(isPreparedChapterPeekEligible("ch_1", cleanNext, workReviewLevel = null))
        assertTrue(isPreparedChapterPeekEligible("ch_1", cleanNext, workReviewLevel = "PASSED"))
        assertFalse(isPreparedChapterPeekEligible("ch_2", cleanNext, workReviewLevel = null))
        assertFalse(isPreparedChapterPeekEligible("ch_1", cleanNext, workReviewLevel = "LIMITED"))
        assertFalse(isPreparedChapterPeekEligible("ch_1", cleanNext, workReviewLevel = "BANNED"))
        assertFalse(
            isPreparedChapterPeekEligible(
                "ch_1",
                cleanNext.copy(redirectNodeId = "ch_3"),
                workReviewLevel = null,
            ),
        )
        assertFalse(
            isPreparedChapterPeekEligible(
                "ch_1",
                cleanNext.copy(review = InkNodeReviewStatusDto(level = "LIMITED")),
                workReviewLevel = null,
            ),
        )
    }
}
