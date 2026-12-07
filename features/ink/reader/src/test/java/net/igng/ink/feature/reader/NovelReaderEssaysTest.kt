package net.igng.ink.feature.reader

import androidx.compose.ui.text.AnnotatedString
import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkBookmarkDto
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkEssaySummaryDto
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNodePayloadDto
import net.igng.ink.core.model.InkNodePublicationDto
import net.igng.ink.core.model.InkTextRunDto
import net.igng.ink.core.model.InkWorkDetailDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelReaderEssaysTest {

    private fun multiVolumeWork(): InkWorkDetailDto = InkWorkDetailDto(
        id = 101,
        type = "MANUSCRIPT",
        nodes = listOf(
            InkDirectoryNodeDto(id = "vol_1", space = "BODY", kind = "FOLDER", name = "第一卷 沉船纪", order = 0),
            InkDirectoryNodeDto(id = "ch_1", space = "BODY", kind = "CHAPTER", parentId = "vol_1", name = "尘封星图", order = 0, chars = 2000),
            InkDirectoryNodeDto(id = "ch_2", space = "BODY", kind = "CHAPTER", parentId = "vol_1", name = "熄灭的信标", order = 1, chars = 3000),
            InkDirectoryNodeDto(
                id = "vol_2",
                space = "BODY",
                kind = "FOLDER",
                name = "群星回声",
                order = 1,
                publication = InkNodePublicationDto(number = "第二卷"),
            ),
            InkDirectoryNodeDto(id = "ch_3", space = "BODY", kind = "CHAPTER", parentId = "vol_2", name = "余烬航线", order = 0, chars = 2500),
            InkDirectoryNodeDto(id = "ch_4", space = "BODY", kind = "CHAPTER", parentId = "vol_2", name = "彼岸灯塔", order = 1, chars = 2500),
        ),
        readingSequence = listOf("ch_1", "ch_2", "ch_3", "ch_4"),
    )

    @Test
    fun workEssaysIndexResolvesChapterVolumeAndBookBoundariesAcrossMultiVolumeNovel() {
        val work = multiVolumeWork()
        val readable = work.readableDirectoryNodes()
        val essays = listOf(
            InkEssaySummaryDto(id = 1, workId = 101, title = "全书创作谈（上）", excerpt = "全书构思", scope = "WORK", nodeId = null),
            InkEssaySummaryDto(id = 2, workId = 101, title = "全书创作谈（下）", excerpt = "收束说明", scope = "WORK", nodeId = null),
            InkEssaySummaryDto(id = 10, workId = 101, title = "第一卷后记 A", scope = "VOLUME", nodeId = "vol_1"),
            InkEssaySummaryDto(id = 11, workId = 101, title = "第一卷后记 B", scope = "VOLUME", nodeId = "vol_1"),
            InkEssaySummaryDto(id = 20, workId = 101, title = "第二卷后记", scope = "VOLUME", nodeId = "vol_2"),
            InkEssaySummaryDto(id = 30, workId = 101, title = "第一章注解", scope = "CHAPTER", nodeId = "ch_1"),
            InkEssaySummaryDto(id = 31, workId = 101, title = "第四章尾声随笔", scope = "CHAPTER", nodeId = "ch_4"),
        )

        val index = NovelWorkEssaysIndex.build(work, readable, essays)

        // ch_1: mid-volume chapter -> only chapter essays
        val b1 = index.resolveForChapter("ch_1", chapterParentId = "vol_1", hasNextChapter = true)
        assertEquals(listOf(30), b1.chapterEssays.map { it.id })
        assertFalse(b1.hasVolumeEssays)
        assertFalse(b1.hasBookEssays)

        // ch_2: ends vol_1 -> volume essays for vol_1, preserving order, no book essays
        val b2 = index.resolveForChapter("ch_2", chapterParentId = "vol_1", hasNextChapter = true)
        assertFalse(b2.hasChapterEssays)
        assertTrue(b2.hasVolumeEssays)
        assertEquals("vol_1", b2.volumeId)
        assertEquals("第一卷 沉船纪", b2.volumeTitle)
        assertEquals(listOf(10, 11), b2.volumeEssays.map { it.id })
        assertFalse(b2.hasBookEssays)

        // ch_3: no chapter essays, does not end vol_2
        val b3 = index.resolveForChapter("ch_3", chapterParentId = "vol_2", hasNextChapter = true)
        assertEquals(NovelChapterEssaysBundle.Empty, b3)

        // ch_4: ends vol_2 AND ends book -> chapter + vol_2 + all book essays in order
        val b4 = index.resolveForChapter("ch_4", chapterParentId = "vol_2", hasNextChapter = false)
        assertEquals(listOf(31), b4.chapterEssays.map { it.id })
        assertEquals("vol_2", b4.volumeId)
        assertEquals("第二卷 群星回声", b4.volumeTitle)
        assertEquals(listOf(20), b4.volumeEssays.map { it.id })
        assertEquals(listOf(1, 2), b4.bookEssays.map { it.id })
        assertTrue(b4.hasTrailingEssayPages)
    }

    @Test
    fun workEssaysIndexHandlesFlatNovelWithoutVolumesAndSingleChapterNovel() {
        val flatWork = InkWorkDetailDto(
            id = 202,
            type = "MANUSCRIPT",
            nodes = listOf(
                InkDirectoryNodeDto(id = "ch_a", kind = "CHAPTER", order = 0),
                InkDirectoryNodeDto(id = "ch_b", kind = "CHAPTER", order = 1),
            ),
            readingSequence = listOf("ch_a", "ch_b"),
        )
        val flatEssays = listOf(
            InkEssaySummaryDto(id = 101, scope = "CHAPTER", nodeId = "ch_a", title = "A 随笔"),
            InkEssaySummaryDto(id = 102, scope = "WORK", nodeId = null, title = "全书随笔"),
        )
        val flatIndex = NovelWorkEssaysIndex.build(flatWork, flatWork.readableDirectoryNodes(), flatEssays)
        val aBundle = flatIndex.resolveForChapter("ch_a", hasNextChapter = true)
        assertEquals(listOf(101), aBundle.chapterEssays.map { it.id })
        assertFalse(aBundle.hasVolumeEssays)
        assertFalse(aBundle.hasBookEssays)

        val bBundle = flatIndex.resolveForChapter("ch_b", hasNextChapter = false)
        assertFalse(bBundle.hasChapterEssays)
        assertFalse(bBundle.hasVolumeEssays)
        assertEquals(listOf(102), bBundle.bookEssays.map { it.id })

        // Single-chapter work inside a volume attaches all 3 scopes on that chapter
        val singleWork = InkWorkDetailDto(
            id = 203,
            type = "MANUSCRIPT",
            nodes = listOf(
                InkDirectoryNodeDto(id = "vol_only", kind = "FOLDER", name = "唯一卷", order = 0),
                InkDirectoryNodeDto(id = "ch_only", kind = "CHAPTER", parentId = "vol_only", name = "唯一章", order = 0),
            ),
            readingSequence = listOf("ch_only"),
        )
        val singleEssays = listOf(
            InkEssaySummaryDto(id = 1, scope = "CHAPTER", nodeId = "ch_only", title = "章随笔"),
            InkEssaySummaryDto(id = 2, scope = "VOLUME", nodeId = "vol_only", title = "卷随笔"),
            InkEssaySummaryDto(id = 3, scope = "WORK", nodeId = null, title = "书随笔"),
        )
        val singleIndex = NovelWorkEssaysIndex.build(singleWork, singleWork.readableDirectoryNodes(), singleEssays)
        val onlyBundle = singleIndex.resolveForChapter("ch_only", chapterParentId = "vol_only", hasNextChapter = false)
        assertEquals(listOf(1), onlyBundle.chapterEssays.map { it.id })
        assertEquals(listOf(2), onlyBundle.volumeEssays.map { it.id })
        assertEquals(listOf(3), onlyBundle.bookEssays.map { it.id })
    }

    @Test
    fun workEssaysIndexReturnsEmptyForComicsAndIgnoresMalformedEssays() {
        val comic = InkWorkDetailDto(
            id = 303,
            type = "GALLERY",
            nodes = listOf(InkDirectoryNodeDto(id = "ep_1", kind = "FOLDER", name = "第 1 话", order = 0)),
            readingSequence = listOf("ep_1"),
        )
        val essays = listOf(
            InkEssaySummaryDto(id = 1, scope = "WORK", title = "漫画全书随笔"),
            InkEssaySummaryDto(id = 2, scope = "CHAPTER", nodeId = "ep_1", title = "第1话随笔"),
        )
        val comicIndex = NovelWorkEssaysIndex.build(comic, comic.readableDirectoryNodes(), essays)
        assertEquals(NovelChapterEssaysBundle.Empty, comicIndex.resolveForChapter("ep_1", hasNextChapter = false))

        val novel = multiVolumeWork()
        val malformed = listOf(
            InkEssaySummaryDto(id = 0, scope = "WORK", title = "无效 ID"),
            InkEssaySummaryDto(id = 5, scope = "WORK", nodeId = "ch_1", title = "WORK 不应带 nodeId"),
            InkEssaySummaryDto(id = 6, scope = "UNKNOWN", title = "未知 scope"),
        )
        val malformedIndex = NovelWorkEssaysIndex.build(novel, novel.readableDirectoryNodes(), malformed)
        assertEquals(NovelChapterEssaysBundle.Empty, malformedIndex.resolveForChapter("ch_4", hasNextChapter = false))
    }

    @Test
    fun specialEssayPageAnchorsSurviveRepaginationAndBookmarksIgnoreSpecialPages() {
        val b1 = InkBodyBlockDto(id = "blk_1", runs = listOf(InkTextRunDto("正文第一段")))
        val b2 = InkBodyBlockDto(id = "blk_2", runs = listOf(InkTextRunDto("正文第二段")))
        val volEssay = InkEssaySummaryDto(id = 10, scope = "VOLUME", nodeId = "vol_1", title = "卷随笔")
        val bookEssay = InkEssaySummaryDto(id = 20, scope = "WORK", title = "全书随笔")

        val beforeRepagination = listOf(
            NovelPageSlice(
                showChapterHeader = true,
                showChapterFooter = true,
                items = listOf(
                    NovelPageItem.TextChunk(b1, AnnotatedString("正文第一段"), true, 0, 5, 0, 5, 0),
                    NovelPageItem.TextChunk(b2, AnnotatedString("正文第二段"), true, 0, 5, 0, 5, 0),
                ),
            ),
            NovelPageSlice(
                showChapterHeader = false,
                showChapterFooter = false,
                items = emptyList(),
                kind = NovelPageKind.VolumeEssays("vol_1", "第一卷", listOf(volEssay)),
            ),
            NovelPageSlice(
                showChapterHeader = false,
                showChapterFooter = false,
                items = emptyList(),
                kind = NovelPageKind.BookEssays(listOf(bookEssay)),
            ),
        )

        val volAnchor = extractPageAnchor(beforeRepagination[1])
        val bookAnchor = extractPageAnchor(beforeRepagination[2])
        assertEquals("volume_essays:vol_1", volAnchor?.specialPageKey)
        assertEquals("book_essays", bookAnchor?.specialPageKey)

        // Repagination with larger font adds an extra prose page before the trailing essay pages
        val afterRepagination = listOf(
            NovelPageSlice(
                showChapterHeader = true,
                showChapterFooter = false,
                items = listOf(NovelPageItem.TextChunk(b1, AnnotatedString("正文第一段"), true, 0, 5, 0, 5, 0)),
            ),
            NovelPageSlice(
                showChapterHeader = false,
                showChapterFooter = true,
                items = listOf(NovelPageItem.TextChunk(b2, AnnotatedString("正文第二段"), true, 0, 5, 0, 5, 0)),
            ),
            beforeRepagination[1],
            beforeRepagination[2],
        )

        assertEquals(2, resolvePageIndexForAnchor(afterRepagination, volAnchor, fallbackPage = 1))
        assertEquals(3, resolvePageIndexForAnchor(afterRepagination, bookAnchor, fallbackPage = 2))

        // Bookmarks never match special essay pages
        val bookmarks = listOf(
            InkBookmarkDto(id = 1L, nodeId = "ch_4", blockId = null),
            InkBookmarkDto(id = 2L, nodeId = "ch_4", blockId = "blk_2", charOffset = 0),
        )
        assertTrue(findBookmarksOnNovelPage(afterRepagination[2], bookmarks).isEmpty())
        assertTrue(findBookmarksOnNovelPage(afterRepagination[3], bookmarks).isEmpty())
    }

    @Test
    fun extractLastValidChapterProgressAnchorsToFinalValidUnitAndSkipsDividers() {
        val detail = InkNodeDetailDto(
            node = InkNodePayloadDto(
                id = "ch_4",
                blocks = listOf(
                    InkBodyBlockDto(id = "blk_1", type = "text", runs = listOf(InkTextRunDto("第一段"))),
                    InkBodyBlockDto(id = "blk_2", type = "text", runs = listOf(InkTextRunDto("最后有效段"))),
                    InkBodyBlockDto(id = "blk_div", type = "divider"),
                ),
            ),
        )
        val (bid, offset) = extractLastValidChapterProgress(detail, setOf("blk_1", "blk_2"))
        assertEquals("blk_2", bid)
        assertEquals(0.999, offset, 0.0001)

        val (emptyBid, emptyOffset) = extractLastValidChapterProgress(detail, emptySet())
        assertNull(emptyBid)
        assertEquals(0.0, emptyOffset, 0.0001)
    }

    @Test
    fun essayFooterProgressFormatsBookPercentAndScopeLabelCleanly() {
        val work = multiVolumeWork()
        val index = BookProgressIndex.fromWork(work)

        val volEndSnap = index.compute("ch_2", chapterIndex = 1, chapterRatio = 1.0, atEndOfChapter = true, hasNextChapter = true)
        assertEquals("全书 50.0% · 本卷随笔", formatNovelEssayFooterProgress(volEndSnap, "本卷随笔"))

        val bookEndSnap = index.compute("ch_4", chapterIndex = 3, chapterRatio = 1.0, atEndOfChapter = true, hasNextChapter = false)
        assertEquals("全书 100% · 全书随笔", formatNovelEssayFooterProgress(bookEndSnap, "全书随笔"))

        val outOfSeq = BookProgressIndex.Empty.compute("ch_x", chapterIndex = 0, chapterRatio = 1.0, atEndOfChapter = true, hasNextChapter = false)
        assertEquals("本卷随笔", formatNovelEssayFooterProgress(outOfSeq, "本卷随笔"))
    }

    @Test
    fun chapterEndingSlicesInlineChapterEssaysWhenFittingAndOverflowWhenFull() {
        val sampleChunk = NovelPageItem.TextChunk(
            block = InkBodyBlockDto(id = "blk_1", runs = listOf(InkTextRunDto("正文"))),
            text = AnnotatedString("正文"),
            isLastSliceOfBlock = true,
            blockPlainStart = 0,
            blockPlainEnd = 2,
            indentPrefixLen = 0,
            selectableEndInChunk = 2,
            inlineBadgeCount = 0,
        )
        val chEssay = InkEssaySummaryDto(id = 30, scope = "CHAPTER", nodeId = "ch_1", title = "章后感")
        val volEssay = InkEssaySummaryDto(id = 10, scope = "VOLUME", nodeId = "vol_1", title = "卷后感")
        val bookEssay = InkEssaySummaryDto(id = 1, scope = "WORK", title = "全书感")

        fun runEnding(
            curHeight: Int,
            chapterEssaysHeightPx: Int,
            hasNextChapter: Boolean,
            bundle: NovelChapterEssaysBundle,
        ): List<NovelPageSlice> {
            val pages = mutableListOf<NovelPageSlice>()
            var first = true
            appendNovelChapterEndingSlices(
                pages = pages,
                curItems = listOf(sampleChunk),
                curHeight = curHeight,
                isFirstPage = first,
                maxHeightPx = 1000,
                paraGapPx = 20,
                chapterEndMarkHeightPx = 100,
                bookEndCardHeightPx = 260,
                chapterEssaysHeightPx = chapterEssaysHeightPx,
                chapterId = "ch_1",
                chapterParentId = "vol_1",
                hasNextChapter = hasNextChapter,
                essays = bundle,
                commitProsePage = { withFooter, inlineEssays ->
                    pages.add(
                        NovelPageSlice(
                            showChapterHeader = first,
                            showChapterFooter = withFooter,
                            items = listOf(sampleChunk),
                            inlineChapterEssays = inlineEssays,
                        ),
                    )
                    first = false
                },
            )
            return pages
        }

        // 1. Fits on last prose page -> stays inline, no extra ChapterEssays page
        val inlineResult = runEnding(
            curHeight = 500,
            chapterEssaysHeightPx = 240,
            hasNextChapter = true,
            bundle = NovelChapterEssaysBundle(chapterEssays = listOf(chEssay)),
        )
        assertEquals(1, inlineResult.size)
        assertEquals(NovelPageKind.Prose, inlineResult[0].kind)
        assertTrue(inlineResult[0].showChapterFooter)
        assertEquals(listOf(30), inlineResult[0].inlineChapterEssays.map { it.id })

        // 2. Full prose page -> chapter essays overflow to dedicated ChapterEssays page (never dropped)
        val overflowResult = runEnding(
            curHeight = 880,
            chapterEssaysHeightPx = 240,
            hasNextChapter = true,
            bundle = NovelChapterEssaysBundle(chapterEssays = listOf(chEssay)),
        )
        assertEquals(2, overflowResult.size)
        assertFalse(overflowResult[0].showChapterFooter)
        assertTrue(overflowResult[0].inlineChapterEssays.isEmpty())
        val chEssayKind = overflowResult[1].kind as NovelPageKind.ChapterEssays
        assertEquals("ch_1", chEssayKind.chapterId)
        assertEquals(listOf(30), chEssayKind.essays.map { it.id })
        assertFalse(chEssayKind.showBookEndFooter)

        // 3. Final chapter with chapter + volume + book essays -> strict order: Prose(+inline) -> VolumeEssays -> BookEssays
        val allThree = runEnding(
            curHeight = 400,
            chapterEssaysHeightPx = 200,
            hasNextChapter = false,
            bundle = NovelChapterEssaysBundle(
                chapterEssays = listOf(chEssay),
                volumeId = "vol_1",
                volumeTitle = "第一卷",
                volumeEssays = listOf(volEssay),
                bookEssays = listOf(bookEssay),
            ),
        )
        assertEquals(3, allThree.size)
        assertEquals(NovelPageKind.Prose, allThree[0].kind)
        assertEquals(listOf(30), allThree[0].inlineChapterEssays.map { it.id })
        val volKind = allThree[1].kind as NovelPageKind.VolumeEssays
        assertEquals("vol_1", volKind.volumeId)
        assertEquals("第一卷", volKind.volumeTitle)
        assertFalse(volKind.showBookEndActions)
        val bookKind = allThree[2].kind as NovelPageKind.BookEssays
        assertEquals(listOf(1), bookKind.essays.map { it.id })

        // 4. Final chapter with volume essays only (no book essays) -> VolumeEssays carries book-end actions
        val volOnlyFinal = runEnding(
            curHeight = 920,
            chapterEssaysHeightPx = 0,
            hasNextChapter = false,
            bundle = NovelChapterEssaysBundle(
                volumeId = "vol_1",
                volumeTitle = "第一卷",
                volumeEssays = listOf(volEssay),
            ),
        )
        assertEquals(2, volOnlyFinal.size)
        val volFinalKind = volOnlyFinal[1].kind as NovelPageKind.VolumeEssays
        assertTrue(volFinalKind.showBookEndActions)
    }
}
