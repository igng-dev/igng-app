package net.igng.ink.feature.reader

import androidx.compose.ui.text.AnnotatedString
import net.igng.ink.core.model.InkBodyBlockDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderNavigationAndPaginationTest {

    // ---------------------------------------------------------------------
    // Chapter navigation state machine
    // ---------------------------------------------------------------------

    @Test
    fun sameTargetWithoutLoadedPayloadForcesReloadInsteadOfNoOp() {
        assertTrue(ReaderChapterNavigation.shouldForceReload("ch_2", "ch_1", loading = false))
        // Already loaded or currently in flight: nothing to do.
        assertFalse(ReaderChapterNavigation.shouldForceReload("ch_2", "ch_2", loading = false))
        assertFalse(ReaderChapterNavigation.shouldForceReload("ch_2", "ch_1", loading = true))
        assertFalse(ReaderChapterNavigation.shouldForceReload(null, "ch_1", loading = false))
        assertFalse(ReaderChapterNavigation.shouldForceReload("", "ch_1", loading = false))
    }

    @Test
    fun transitionIsOnlyReportedWhileRequestedChapterDiffersFromLoadedOne() {
        assertTrue(ReaderChapterNavigation.isTransitioning("ch_2", "ch_1"))
        assertFalse(ReaderChapterNavigation.isTransitioning("ch_1", "ch_1"))
        assertFalse(ReaderChapterNavigation.isTransitioning("ch_2", null))
        assertFalse(ReaderChapterNavigation.isTransitioning(null, "ch_1"))
        assertFalse(ReaderChapterNavigation.isTransitioning("", "ch_1"))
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
}
