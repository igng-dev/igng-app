package net.igng.ink.feature.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkMediaMetaDto
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNodePayloadDto
import net.igng.ink.core.model.InkReaderThemeId
import net.igng.ink.core.model.InkTextMarksDto
import net.igng.ink.core.model.InkTextRunDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelReaderMetricsAndFreezeTest {

    @Test
    fun readerPageMetricsAreInvariantAcrossFixedSafeInsets() {
        val insets = ReaderSafeInsets(top = 38.dp, bottom = 24.dp, start = 0.dp, end = 0.dp)
        val prefs = InkAppPreferences(horizontalMarginDp = 20f, paragraphGapDp = 14f)
        val density = Density(density = 3f, fontScale = 1f)

        val metrics = computeReaderPageMetrics(
            stageWidthDp = 390.dp,
            stageHeightDp = 844.dp,
            safeInsets = insets,
            prefs = prefs,
            density = density,
        )

        assertEquals(38.dp + 8.dp, metrics.topOuterPaddingDp)
        assertEquals(24.dp + 8.dp, metrics.bottomOuterPaddingDp)
        assertEquals(20.dp, metrics.startPaddingDp)
        assertEquals(20.dp, metrics.endPaddingDp)
        // Content width = (390 - 40) * 3 = 1050 px
        assertEquals(1050, metrics.contentWidthPx)
        // Content height = (844 - 46 - 32 - 22 - 8 - 8 - 22) * 3 = 706 * 3 = 2118 px
        assertEquals(2118, metrics.contentHeightPx)
    }

    @Test
    fun computeNovelImageBoxPxBoundsKnownAndUnknownDimensions() {
        val density = 3f
        val contentW = 1050
        val contentH = 2100
        val maxH = (contentH * 0.56f).toInt() // 1176 px (< 460*3 = 1380)

        // Landscape image 1600x800 -> ratio 2.0 -> fills contentW, height 525
        val landscape = computeNovelImageBoxPx(contentW, contentH, density, 1600, 800)
        assertTrue(landscape.hasKnownDims)
        assertEquals(1050, landscape.widthPx)
        assertEquals(525, landscape.heightPx)

        // Tall portrait image 800x2000 -> ratio 0.4 -> height capped at maxH, width scaled down
        val portrait = computeNovelImageBoxPx(contentW, contentH, density, 800, 2000)
        assertTrue(portrait.hasKnownDims)
        assertTrue(portrait.heightPx <= maxH)
        assertTrue(portrait.widthPx < contentW)

        // Missing dimensions -> deterministic 4:3 fallback box
        val unknown = computeNovelImageBoxPx(contentW, contentH, density, null, null)
        assertFalse(unknown.hasKnownDims)
        assertEquals(contentW, unknown.widthPx)
        assertEquals((contentW * 3f / 4f).toInt(), unknown.heightPx)
    }

    @Test
    fun frozenImageRegistryLocksMissingDimensionsAfterFreeze() {
        val registry = ReaderFrozenImageRegistry()
        val detail = InkNodeDetailDto(
            node = InkNodePayloadDto(
                id = "ch_01",
                blocks = listOf(
                    InkBodyBlockDto(id = "b_known", type = "image", mediaId = "med_known"),
                    InkBodyBlockDto(id = "b_legacy", type = "image", mediaId = "med_legacy"),
                ),
            ),
            mediaMeta = mapOf(
                "med_known" to InkMediaMetaDto(width = 1200, height = 800),
            ),
        )

        // Legacy images reserve a fallback box as soon as the chapter is prepared.
        registry.freezeChapter(detail)
        assertEquals(1200 to 800, registry.resolveDimensions(detail, "med_known"))
        assertNull(registry.resolveDimensions(detail, "med_legacy"))

        // Even if med_legacy decodes later, frozen chapter must keep null so box never resizes
        val enriched = detail.copy(mediaMeta = detail.mediaMeta + ("med_legacy" to InkMediaMetaDto(width = 900, height = 1600)))
        assertNull(registry.resolveDimensions(enriched, "med_legacy"))
        val revised = enriched.copy(revisionId = detail.revisionId + 1)
        assertEquals(900 to 1600, registry.resolveDimensions(revised, "med_legacy"))
    }

    @Test
    fun anchorResolutionFindsExactPageAfterRepagination() {
        val b1 = InkBodyBlockDto(id = "blk_1", runs = listOf(InkTextRunDto("第一段内容")))
        val b2 = InkBodyBlockDto(id = "blk_2", runs = listOf(InkTextRunDto("第二段前半部分第二段后半部分")))
        val pages = listOf(
            NovelPageSlice(
                showChapterHeader = true,
                showChapterFooter = false,
                items = listOf(
                    NovelPageItem.TextChunk(b1, AnnotatedString("第一段内容"), true, 0, 5, 0, 5, 0),
                    NovelPageItem.TextChunk(b2, AnnotatedString("第二段前半部分"), false, 0, 7, 0, 7, 0),
                ),
            ),
            NovelPageSlice(
                showChapterHeader = false,
                showChapterFooter = true,
                items = listOf(
                    NovelPageItem.TextChunk(b2, AnnotatedString("第二段后半部分"), true, 7, 14, 0, 7, 0),
                ),
            ),
        )

        assertEquals(0, resolvePageIndexForAnchor(pages, ReadingPageAnchor("blk_1", 2), fallbackPage = 1))
        assertEquals(1, resolvePageIndexForAnchor(pages, ReadingPageAnchor("blk_2", 10), fallbackPage = 0))
        assertEquals(0, resolvePageIndexForAnchor(pages, ReadingPageAnchor("missing", 0), fallbackPage = 0))
    }

    @Test
    fun whitelistColorMapsCanonicalBodyFormatV2HexTokensAndSemanticNames() {
        val accent = Color(0xFFAA5500)
        val muted = Color(0xFF666666)

        assertEquals(Color(0xFFB91C1C), mapNovelWhitelistColor("#dc2626", false, accent, muted))
        assertEquals(Color(0xFFFCA5A5), mapNovelWhitelistColor("#dc2626", true, accent, muted))
        assertEquals(Color(0xFF1D4ED8), mapNovelWhitelistColor("#2563eb", false, accent, muted))
        assertEquals(Color(0xFF93C5FD), mapNovelWhitelistColor("#2563eb", true, accent, muted))
        assertEquals(Color(0xFF15803D), mapNovelWhitelistColor("#16a34a", false, accent, muted))
        assertEquals(Color(0xFF7E22CE), mapNovelWhitelistColor("#9333ea", false, accent, muted))
        assertEquals(Color(0xFFD8B4FE), mapNovelWhitelistColor("purple", true, accent, muted))
        assertEquals(Color(0xFF526175), mapNovelWhitelistColor("#64748b", false, accent, muted))
        assertEquals(accent, mapNovelWhitelistColor("accent", false, accent, muted))
        assertEquals(Color.Unspecified, mapNovelWhitelistColor("#000000", false, accent, muted))
    }

    @Test
    fun buildBlockAnnotatedSeparatesIndentBodyAndInlineBadgeCleanly() {
        val block = InkBodyBlockDto(
            id = "blk_002",
            type = "text",
            runs = listOf(
                InkTextRunDto("监测仪已经七年没有响过，直到"),
                InkTextRunDto("今夜零点", InkTextMarksDto(bold = true, color = "#2563eb")),
                InkTextRunDto("。"),
            ),
        )
        val built = buildBlockAnnotated(
            block = block,
            prefs = InkAppPreferences(firstLineIndent = true, showParagraphComments = true),
            readerTheme = InkReaderThemeId.SEPIA,
            inkColor = Color(0xFF33291E),
            mutedColor = Color(0xFF786652),
            accentColor = Color(0xFFA85D2C),
            inlineCommentCount = 5,
        )

        assertEquals(2, built.indentPrefixLen)
        assertEquals(5, built.inlineBadgeCount)
        assertTrue(built.badgeStartInAnnotated > built.selectableEnd)
        assertEquals(
            "监测仪已经七年没有响过，直到今夜零点。",
            built.annotated.text.substring(built.indentPrefixLen, built.selectableEnd),
        )
        assertNotEquals(built.annotated.length, built.selectableEnd)
    }

    @Test
    fun restoreAndValidProgressExtractIntraBlockOffsetAndSkipInvalidBlocks() {
        val divider = NovelPageItem.DividerBlock
        val nonUnitBlock = InkBodyBlockDto(id = "blk_notice", runs = listOf(InkTextRunDto("作者公告")))
        val longBlock = InkBodyBlockDto(id = "blk_body", runs = listOf(InkTextRunDto("0123456789abcdefghij")))
        val pages = listOf(
            NovelPageSlice(
                showChapterHeader = true,
                showChapterFooter = false,
                items = listOf(
                    divider,
                    NovelPageItem.TextChunk(nonUnitBlock, AnnotatedString("作者公告"), true, 0, 4, 0, 4, 0),
                    NovelPageItem.TextChunk(longBlock, AnnotatedString("0123456789"), false, 0, 10, 0, 10, 0),
                ),
            ),
            NovelPageSlice(
                showChapterHeader = false,
                showChapterFooter = true,
                items = listOf(
                    NovelPageItem.TextChunk(longBlock, AnnotatedString("abcdefghij"), true, 10, 20, 0, 10, 0),
                ),
            ),
        )

        val validUnits = setOf("blk_body")
        val (p0Block, p0Offset) = extractValidProgressFromSlice(pages[0], validUnits)
        assertEquals("blk_body", p0Block)
        assertEquals(0.0, p0Offset, 0.001)

        val (p1Block, p1Offset) = extractValidProgressFromSlice(pages[1], validUnits)
        assertEquals("blk_body", p1Block)
        assertEquals(0.5, p1Offset, 0.001)

        // Restore using blockId + intra-block fraction
        assertEquals(0, resolvePageIndexForRestore(pages, "blk_body", 0.15, fallbackPage = 1))
        assertEquals(1, resolvePageIndexForRestore(pages, "blk_body", 0.75, fallbackPage = 0))
        // Fallback ratio when blockId is null
        assertEquals(1, resolvePageIndexForRestore(pages, null, 1.0, fallbackPage = 0))
    }

    @Test
    fun findBookmarksOnNovelPageUsesHalfOpenIntervalsOnSplitParagraphs() {
        val b1 = InkBodyBlockDto(id = "blk_1", runs = listOf(InkTextRunDto("第一段正文内容")))
        val b2 = InkBodyBlockDto(id = "blk_2", runs = listOf(InkTextRunDto("第二段前半部分第二段后半部分")))
        val img = InkBodyBlockDto(id = "blk_img", type = "image", mediaId = "med_1", caption = "夜色石桥")
        val page0 = NovelPageSlice(
            showChapterHeader = true,
            showChapterFooter = false,
            items = listOf(
                NovelPageItem.TextChunk(b1, AnnotatedString("第一段正文内容"), true, 0, 7, 0, 7, 0),
                NovelPageItem.TextChunk(b2, AnnotatedString("第二段前半部分"), false, 0, 7, 0, 7, 0),
            ),
        )
        val page1 = NovelPageSlice(
            showChapterHeader = false,
            showChapterFooter = true,
            items = listOf(
                NovelPageItem.TextChunk(b2, AnnotatedString("第二段后半部分"), true, 7, 14, 0, 7, 0),
                NovelPageItem.ImageBlock(img, NovelImageBoxPx(800, 600, true), 0),
            ),
        )

        val bmStartOfPage1 = InkBookmarkDto(id = 1L, nodeId = "ch_1", blockId = "blk_2", charOffset = 7)
        val bmInsidePage0 = InkBookmarkDto(id = 2L, nodeId = "ch_1", blockId = "blk_2", charOffset = 3)
        val bmOnImage = InkBookmarkDto(id = 3L, nodeId = "ch_1", blockId = "blk_img", charOffset = 0)
        val bmChapterFallback = InkBookmarkDto(id = 4L, nodeId = "ch_1", blockId = null, charOffset = 0)
        val all = listOf(bmStartOfPage1, bmInsidePage0, bmOnImage, bmChapterFallback)

        // Page 0 matches bmInsidePage0 and chapter-level fallback, NOT boundary charOffset=7 belonging to page 1
        assertEquals(listOf(2L, 4L), findBookmarksOnNovelPage(page0, all).map { it.id })
        // Page 1 matches boundary charOffset=7 and image block, NOT page 0's bookmarks
        assertEquals(listOf(1L, 3L), findBookmarksOnNovelPage(page1, all).map { it.id })

        // Excerpt extraction respects charOffset & image captions
        assertEquals("第一段正文内容", extractPageExcerpt(page0))
        assertEquals("第二段后半部分", extractPageExcerpt(page1))
        assertEquals("[插图] 夜色石桥", extractBlockExcerpt(img))
    }

    @Test
    fun restoreAndJumpAnchorsSurviveReflowWhenTargetBlockMovesToNextPage() {
        val leading = InkBodyBlockDto(id = "blk_lead", runs = listOf(InkTextRunDto("前一段落长文本内容")))
        val target = InkBodyBlockDto(id = "blk_end", runs = listOf(InkTextRunDto("章节末尾锚点段落")))

        val compactPages = listOf(
            NovelPageSlice(
                showChapterHeader = false,
                showChapterFooter = true,
                items = listOf(
                    NovelPageItem.TextChunk(leading, AnnotatedString("前一段落长文本内容"), true, 0, 9, 0, 9, 0),
                    NovelPageItem.TextChunk(target, AnnotatedString("章节末尾锚点段落"), true, 0, 8, 0, 8, 0),
                ),
            ),
        )
        val reflowedPages = listOf(
            NovelPageSlice(
                showChapterHeader = false,
                showChapterFooter = false,
                items = listOf(
                    NovelPageItem.TextChunk(leading, AnnotatedString("前一段落长文本内容"), true, 0, 9, 0, 9, 0),
                ),
            ),
            NovelPageSlice(
                showChapterHeader = false,
                showChapterFooter = true,
                items = listOf(
                    NovelPageItem.TextChunk(target, AnnotatedString("章节末尾锚点段落"), true, 0, 8, 0, 8, 0),
                ),
            ),
        )

        val restoredAnchor = resolveRestoreAnchor(compactPages, "blk_end", 0.0)
        assertEquals(ReadingPageAnchor("blk_end", 0), restoredAnchor)
        assertEquals(1, resolvePageIndexForAnchor(reflowedPages, restoredAnchor, fallbackPage = 0))

        val jumpedAnchor = resolveJumpAnchor(compactPages, "blk_end", 4)
        assertEquals(ReadingPageAnchor("blk_end", 4), jumpedAnchor)
        assertEquals(1, resolvePageIndexForAnchor(reflowedPages, jumpedAnchor, fallbackPage = 0))

        assertEquals(null, resolveRestoreAnchor(compactPages, "missing_block", 0.5))
        assertEquals(null, resolveJumpAnchor(compactPages, "missing_block", 0))
    }
}
