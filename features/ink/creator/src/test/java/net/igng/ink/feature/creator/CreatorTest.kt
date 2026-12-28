package net.igng.ink.feature.creator

import org.junit.Assert.*
import org.junit.Test

class CreatorTest {
    @Test fun selectedLabelsPreserveOmittedItemsAndOverrideBatch() {
        val retained = obj().submissionLabels(true, "KEEP", mapOf("a" to "KEEP"), emptyMap())
        assertEquals(obj("authorLimited" to true), retained)
        val mixed = obj().submissionLabels(false, "YES", mapOf("a" to "NO"), mapOf("7" to "YES"))
            .withIntent(obj("intentRevision" to 19))
        assertEquals("true", mixed.str("selectedAuthorLimited"))
        assertEquals("false", mixed.sub("nodeAuthorLimited").str("a"))
        assertEquals("true", mixed.sub("essayAuthorLimited").str("7"))
        assertEquals(19, mixed.num("intentRevision"))
        assertEquals(mapOf("visibility" to "PRIVATE", "authorLimited" to "1"), ImageOptions(true, true).fields)
    }

    @Test fun receiptsDistinguishLivePendingPrivateAndRights() {
        assertEquals("已发布 · 审核进行中", obj("publicationState" to "LIVE", "reviewState" to "QUEUED").releaseLabel())
        assertEquals("需补充转载依据", obj("publicationState" to "WAIT_RIGHTS").releaseLabel())
        assertTrue(obj("publicationState" to "WAIT_REVIEW").releaseLabel().contains("等待"))
        assertTrue(obj("publicationState" to "WAIT_STRUCTURE", "reviewState" to "SKIPPED_PRIVATE")
            .releaseLabel().contains("仅自己可见"))
    }

    @Test fun composingChinesePreservesSurroundingFormatting() {
        val source = paragraph("甲乙丙丁").format(0, 1, "bold", true).format(3, 4, "italic", true)
        val edited = source.typed("甲小河丁", 3)
        assertEquals(source.id, edited.id)
        assertEquals("甲小河丁", edited.text())
        assertEquals("true", edited.rows("runs").first().sub("marks").str("bold"))
        assertEquals("true", edited.rows("runs").last().sub("marks").str("italic"))
        assertEquals("", edited.rows("runs")[1].sub("marks").str("italic"))
    }

    @Test fun styleAppliesToSelectionAndTogglesOff() {
        val plain = paragraph("雨后的街道")
        val styled = plain.format(1, 4, "underline", true)
        assertEquals(listOf("雨", "后的街", "道"), styled.rows("runs").map { it.str("text") })
        assertEquals(plain, styled.format(1, 4, "underline", true))
    }

    @Test fun paragraphBreakKeepsStableIdAndRuns() {
        val first = paragraph("雪🌨落").format(0, 4, "bold", true)
        val lines = first.typed("雪🌨\n\n落", 5).splitLines()
        assertEquals(listOf("雪🌨", "", "落"), lines.map { it.text() })
        assertEquals(first.id, lines.first().id)
        assertEquals(3, lines.map { it.id }.distinct().size)
        assertEquals("true", lines.last().rows("runs").single().sub("marks").str("bold"))
    }

    @Test fun repeatedCharactersRespectInsertionPoint() {
        val source = paragraph("哈哈").format(1, 2, "bold", true)
        val result = source.typed("哈哈哈", 1)
        assertEquals("哈哈", result.rows("runs").first().str("text"))
    }

    @Test fun reorderOnlySendsPositions() {
        val rows = (0..3).map { obj("id" to it.toString(), "order" to it, "blocks" to listOf(paragraph())) }
        val changed = reorder(rows, 1, 3)
        assertEquals(listOf("2", "3", "1"), changed.map { it.id })
        assertEquals(listOf(1, 2, 3), changed.map { it.num("order") })
        assertTrue(changed.none { "blocks" in it })
    }

    @Test fun retryAfterLostResponseDoesNotDuplicatePages() {
        val parent = obj("id" to "episode", "kind" to "FOLDER")
        val old = obj("id" to "old", "parentId" to parent.id, "order" to 3)
        val job = obj("parent" to parent.id, "pages" to listOf(obj("id" to "page1", "mediaId" to "asset")))
        val draft = obj("nodes" to listOf(parent, old))
        val added = pendingPages(draft, job)
        assertEquals(4, added.single().num("order"))
        assertTrue(pendingPages(draft.change("nodes" to (draft.rows("nodes") + added)), job).isEmpty())
    }

    @Test(expected = IllegalStateException::class)
    fun deletedEpisodeNeverReceivesStagedPages() {
        pendingPages(obj(), obj("parent" to "episode"))
    }

    @Test fun splitKeepsMarksAndRenumbersFollowingSiblings() {
        val first = paragraph("清晨落雨").format(1, 4, "bold", true)
        val node = obj("id" to "chapter", "blocks" to listOf(first), "order" to 0, "name" to "晨")
        val next = obj("id" to "next", "order" to 1)
        val changes = splitChapter(node, listOf(node, next), 0, 2, "second")
        assertEquals("清晨", changes.first().rows("blocks").single().text())
        assertEquals("true", changes.first().str("checkpoint"))
        val tail = changes[1].rows("blocks").single()
        assertEquals("落雨", tail.text())
        assertNotEquals(first.id, tail.id)
        assertEquals("true", tail.rows("runs").single().sub("marks").str("bold"))
        assertEquals(2, changes.last().num("order"))
    }
}
