package net.igng.bbs.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BbsFormattersTest {
    @Test
    fun creatorStatusSeparatesReaderVersionFromCandidateReviewAndSchedule() {
        val live = PostSummaryDto(publicationState = "LIVE", reviewState = "PENDING", readerVersion = 2)
        assertEquals("已发布", BbsFormatters.creatorStatus(live))
        assertEquals("读者版 v2 · 后台审核中", BbsFormatters.creatorProgress(live))
        val limited = live.copy(publicationState = "PRIVATE", reviewState = "SKIPPED_SELF", banStatus = 4)
        assertEquals("仅自己可见", BbsFormatters.creatorStatus(limited))
        assertTrue(BbsFormatters.creatorProgress(limited).orEmpty().contains("限制查看"))
        val waiting = live.copy(publicationState = "WAIT_REVIEW", scheduleState = "waiting")
        assertEquals("到点待结论", BbsFormatters.creatorStatus(waiting))
        assertTrue(BbsFormatters.creatorProgress(waiting).orEmpty().contains("15 分钟"))
        val planned = live.copy(publicationState = "SCHEDULED", scheduleState = "ready", reviewState = "LIMITED")
        assertEquals("定时发布", BbsFormatters.creatorStatus(planned))
        assertTrue(BbsFormatters.creatorProgress(planned).orEmpty().contains("限制查看"))
        val missed = planned.copy(scheduleState = "missed")
        assertEquals("已错过", BbsFormatters.creatorStatus(missed))
        assertTrue(BbsFormatters.creatorProgress(missed).orEmpty().contains("重新安排"))
        assertEquals("草稿", BbsFormatters.creatorStatus(PostSummaryDto(status = 1)))
    }


    @Test
    fun essayCategoryAndTagFormattingRemovesHashAndSpaces() {
        val essayCat = CategoryDto(id = "cat_13", numericId = 13, name = "Ink 随笔", slug = "essay")
        val techCat = CategoryDto(id = "cat_1", numericId = 1, name = "技术讨论", slug = "tech")

        assertTrue(BbsFormatters.isEssayCategory(essayCat))
        assertFalse(BbsFormatters.isEssayCategory(techCat))

        assertEquals("Ink随笔", BbsFormatters.categoryDisplayName(essayCat))
        assertEquals("技术讨论", BbsFormatters.categoryDisplayName(techCat))
        assertEquals("Ink随笔", BbsFormatters.categoryDisplayName("essay", "Ink 随笔"))
        assertEquals("Ink随笔", BbsFormatters.categoryDisplayName(null, "ink随笔"))

        assertEquals("Ink随笔", BbsFormatters.tagDisplayLabel("ink随笔"))
        assertEquals("Ink随笔", BbsFormatters.tagDisplayLabel("#Ink 随笔"))
        assertEquals("#compose", BbsFormatters.tagDisplayLabel("compose"))
        assertEquals("#compose", BbsFormatters.tagDisplayLabel("#compose"))
    }

    @Test
    fun visiblePostTagsDeduplicatesEssayTagWhenCategoryIsEssay() {
        val essayCat = CategoryDto(id = "cat_13", numericId = 13, name = "Ink 随笔", slug = "essay")
        val otherCat = CategoryDto(id = "cat_11", numericId = 11, name = "其他", slug = "other")

        assertEquals(
            listOf("创作记录"),
            BbsFormatters.visiblePostTags(listOf("ink随笔", "创作记录"), essayCat),
        )
        assertEquals(
            emptyList<String>(),
            BbsFormatters.visiblePostTags(listOf("ink随笔"), essayCat),
        )
        assertEquals(
            listOf("ink随笔", "杂谈"),
            BbsFormatters.visiblePostTags(listOf("ink随笔", "杂谈"), otherCat),
        )
    }
}
