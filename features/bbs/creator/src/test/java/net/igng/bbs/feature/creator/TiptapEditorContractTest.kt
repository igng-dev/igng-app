package net.igng.bbs.feature.creator

import net.igng.bbs.core.model.CreatorPostDetailDto
import net.igng.bbs.core.model.PostDraftDto
import net.igng.core.designsystem.IgngDarkColors
import net.igng.core.designsystem.IgngLightColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TiptapEditorContractTest {

    @Test
    fun normalizeEditorCompareTextIgnoresCrlfAndTrailingNewlines() {
        assertEquals(
            normalizeEditorCompareText("# Title\n\nBody"),
            normalizeEditorCompareText("# Title\r\n\r\nBody\n\n  "),
        )
    }

    @Test
    fun computeArticleMetaLineFormatsFieldsCleanly() {
        val line = computeArticleMetaLine(
            categoryName = "技术交流",
            columnName = "开发日志",
            visibility = "followers",
            format = "html",
        )
        assertEquals("技术交流 · 仅粉丝 · 专栏: 开发日志 · HTML", line)

        val minimal = computeArticleMetaLine(
            categoryName = null,
            columnName = null,
            visibility = "public",
            format = "markdown",
        )
        assertEquals("公开 · Markdown", minimal)
    }

    @Test
    fun sanitizeHttpUrlOrNullAcceptsOnlyValidHttpAndHttps() {
        assertEquals("https://www.igngbbs.net/post/1", sanitizeHttpUrlOrNull("  https://www.igngbbs.net/post/1  "))
        assertEquals("http://example.com", sanitizeHttpUrlOrNull("http://example.com"))
        assertNull(sanitizeHttpUrlOrNull("javascript:alert(1)"))
        assertNull(sanitizeHttpUrlOrNull("file:///etc/passwd"))
        assertNull(sanitizeHttpUrlOrNull("not-a-url"))
        assertNull(sanitizeHttpUrlOrNull(""))
    }

    @Test
    fun parseTagsCsvDeduplicatesAndStripsHashes() {
        assertEquals(
            listOf("Kotlin", "Compose", "Android"),
            parseTagsCsv("#Kotlin, Compose，#Android、Kotlin , "),
        )
    }

    @Test
    fun themePayloadSerializesCleanlyForLightAndDark() {
        val light = IgngLightColors.toEditorThemePayload()
        val dark = IgngDarkColors.toEditorThemePayload()
        assertFalse(light.isDark)
        assertTrue(dark.isDark)
        assertTrue(light.canvas.startsWith("#"))
        assertTrue(dark.accent.startsWith("#"))
    }

    @Test
    fun selectionAndDocumentJsonDeserializeSafelyWithDefaults() {
        val sel = EditorJson.decodeFromString(
            EditorSelectionState.serializer(),
            """{"focusTarget":"body","isBold":true,"headingLevel":2,"isTable":true}""",
        )
        assertEquals("body", sel.focusTarget)
        assertTrue(sel.isBold)
        assertEquals(2, sel.headingLevel)
        assertTrue(sel.isTable)
        assertFalse(sel.canUndo)

        val snap = EditorJson.decodeFromString(
            EditorDocumentSnapshot.serializer(),
            """{"title":"Hello","content":"# Hello","contentLength":7,"plainLength":5,"seq":3}""",
        )
        assertEquals("Hello", snap.title)
        assertEquals(5, snap.plainLength)
        assertEquals(3L, snap.seq)
    }

    @Test
    fun effectiveDraftCoverAndCopyrightPreferDraftWhenDraftCategorySet() {
        val post = CreatorPostDetailDto(
            coverMediaId = "live_cover",
            copyright = "live_copy",
            draft = PostDraftDto(
                categoryId = "cat_1",
                coverMediaId = "draft_cover",
                copyright = "draft_copy",
            ),
        )
        assertEquals("draft_cover", post.effectiveCoverMediaId())
        assertEquals("draft_copy", post.effectiveCopyright())

        val noDraftMeta = CreatorPostDetailDto(
            coverMediaId = "live_cover",
            copyright = "live_copy",
            draft = PostDraftDto(categoryId = null, coverMediaId = "ignored"),
        )
        assertEquals("live_cover", noDraftMeta.effectiveCoverMediaId())
        assertEquals("live_copy", noDraftMeta.effectiveCopyright())
    }
}
