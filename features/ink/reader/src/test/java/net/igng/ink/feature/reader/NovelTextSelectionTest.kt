package net.igng.ink.feature.reader

import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkCharacterDto
import net.igng.ink.core.model.InkLoreEntryDto
import net.igng.ink.core.model.InkTextRunDto
import net.igng.ink.core.model.InkWorkDetailDto
import net.igng.ink.core.model.InkWorkMetadataDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelTextSelectionTest {

    @Test
    fun findInitialWordRangeGrabsNaturalWordInsteadOfWholeParagraph() {
        val sentence = "监测仪已经七年没有响过，直到今夜零点。"
        val range = findInitialWordRange(sentence, charIndex = 1)
        assertFalse(range.isEmpty())
        val grabbed = sentence.substring(range.first, range.last + 1)
        assertTrue("Expected short word grab, got: $grabbed", grabbed.length in 1..6)
        assertTrue(sentence.contains(grabbed))

        // Long-pressing punctuation should snap to adjacent word rather than selecting lone comma
        val commaIdx = sentence.indexOf('，')
        val commaRange = findInitialWordRange(sentence, commaIdx)
        val commaGrabbed = sentence.substring(commaRange.first, commaRange.last + 1)
        assertTrue(commaGrabbed.any { Character.isLetterOrDigit(it) })
        assertTrue("Expected short adjacent CJK grab, got: $commaGrabbed", commaGrabbed.length in 1..6)

        // English/Latin words longer than 6 chars should remain intact
        val latin = "Welcome to Constellation station"
        val latinRange = findInitialWordRange(latin, charIndex = 15)
        assertEquals("Constellation", latin.substring(latinRange.first, latinRange.last + 1))
    }

    @Test
    fun extractCleanSelectedTextStripsIndentAndInlineCommentBadgeAcrossParagraphs() {
        val chunks = listOf(
            PureSelectableChunk(
                key = "c0",
                orderIndex = 0,
                blockId = "blk_1",
                text = "\u3000\u3000第一段正文内容。 \uFFFC",
                indentPrefixLen = 2,
                selectableEnd = 10,
            ),
            PureSelectableChunk(
                key = "c1",
                orderIndex = 1,
                blockId = "blk_2",
                text = "\u3000\u3000第二段紧随其后。 \uFFFC",
                indentPrefixLen = 2,
                selectableEnd = 10,
            ),
        )

        // Reverse drag (focus before anchor) across two paragraphs
        val range = TextSelectionRange(
            anchor = TextSelectionPoint("c1", 1, 6),
            focus = TextSelectionPoint("c0", 0, 0), // even offset 0 must clamp past indentPrefixLen=2
        )
        val extracted = extractCleanSelectedText(chunks, range)
        assertEquals("第一段正文内容。\n第二段紧", extracted)
        assertFalse(extracted.contains('\u3000'))
        assertFalse(extracted.contains('\uFFFC'))
    }

    @Test
    fun formatShareExcerptIncludesWorkAndChapterAttribution() {
        assertEquals(
            "「不要回应未经校验的深空回声。」\n—— 《星海残卷》 · 第 5 章 熄灭的信标",
            formatShareExcerpt("  不要回应未经校验的深空回声。 ", "星海残卷", "第 5 章 熄灭的信标"),
        )
        assertEquals(
            "「孤句」",
            formatShareExcerpt("孤句", "", ""),
        )
    }

    @Test
    fun findMatchingSupplementalMatchesUnlockedCharacterAliasAndLoreWithoutLeakingLocked() {
        val work = InkWorkDetailDto(
            metadata = InkWorkMetadataDto(
                title = "星海残卷",
                characters = listOf(
                    InkCharacterDto(
                        id = "char_1",
                        name = "林深",
                        aliases = listOf("守塔人", "零号观测员"),
                    ),
                ),
                lore = listOf(
                    InkLoreEntryDto(id = "lore_1", locked = false, name = "静默频率"),
                    InkLoreEntryDto(id = "lore_2", locked = true, name = "终局真相"),
                ),
            ),
        )

        val byName = findMatchingSupplemental("林深", work)
        assertNotNull(byName)
        assertEquals("CHARACTER", byName?.kind)
        assertEquals("char_1", byName?.id)

        val byAlias = findMatchingSupplemental("守塔人", work)
        assertNotNull(byAlias)
        assertEquals("CHARACTER", byAlias?.kind)
        assertEquals("林深", byAlias?.displayName)

        val byLore = findMatchingSupplemental("静默频率", work)
        assertNotNull(byLore)
        assertEquals("LORE", byLore?.kind)
        assertEquals("lore_1", byLore?.id)

        // Locked lore entry must never be matched or leaked
        assertNull(findMatchingSupplemental("终局真相", work))
        // Long multi-sentence selection should not trigger entity lookup
        assertNull(findMatchingSupplemental("这是一段很长很长超过二十四个字的正文摘录林深不应该被误判", work))
    }

    @Test
    fun blockCommentAlwaysQuotesTheWholeParagraphAndImageFallbacks() {
        val longParagraph = "监测仪已经七年没有响过，".repeat(40)
        val textBlock = InkBodyBlockDto(
            id = "blk_1",
            type = "text",
            runs = listOf(InkTextRunDto(text = "  $longParagraph  ")),
        )
        assertEquals(longParagraph, blockCommentQuote(textBlock))
        assertEquals("段落想法", blockCommentTitle(textBlock))

        val captioned = InkBodyBlockDto(
            id = "img_1",
            type = "image",
            mediaId = "med_1",
            caption = " 熄灭的信标 ",
            alt = "插图替代文本",
        )
        assertEquals("熄灭的信标", blockCommentQuote(captioned))
        assertEquals("插图讨论", blockCommentTitle(captioned))
        assertEquals("插图替代文本", blockCommentQuote(captioned.copy(caption = "   ")))
        assertEquals("正文插图", blockCommentQuote(captioned.copy(caption = null, alt = null)))
    }

    @Test
    fun blockCommentAnchorsToTheParagraphWhereTheSelectionStarted() {
        val chunks = listOf(
            PureSelectableChunk(
                key = "c0",
                orderIndex = 0,
                blockId = "blk_1",
                text = "\u3000\u3000第一段正文。",
                indentPrefixLen = 2,
                selectableEnd = 8,
            ),
            PureSelectableChunk(
                key = "c1",
                orderIndex = 1,
                blockId = "blk_2",
                text = "\u3000\u3000第二段正文。",
                indentPrefixLen = 2,
                selectableEnd = 8,
            ),
        )

        // Forward selection that starts in the first paragraph anchors to the first block.
        val forward = TextSelectionRange(
            anchor = TextSelectionPoint("c0", 0, 2),
            focus = TextSelectionPoint("c1", 1, 5),
            originChunkKey = "c0",
        )
        assertEquals("blk_1", resolveBlockCommentBlockId(chunks, forward))

        // A backwards drag that started in the second paragraph keeps anchoring to that paragraph,
        // matching the web reader instead of collapsing to the earliest selected paragraph.
        val backwards = TextSelectionRange(
            anchor = TextSelectionPoint("c1", 1, 5),
            focus = TextSelectionPoint("c0", 0, 2),
            originChunkKey = "c1",
        )
        assertEquals("blk_2", resolveBlockCommentBlockId(chunks, backwards))

        // Without a recorded origin the earliest touched paragraph is the deterministic fallback.
        assertEquals("blk_1", resolveBlockCommentBlockId(chunks, backwards.copy(originChunkKey = null)))
    }
}
