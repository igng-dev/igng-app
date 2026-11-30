package net.igng.ink.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InkFormattersAndEndpointsTest {

    @Test
    fun endpointsResolveLegacyAndV1MediaUrls() {
        val ep = InkSiteEndpoints()
        assertEquals(
            "https://www.igng.net/api/v1/ink/works/101/media/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            ep.resolveMediaUrl("/api/ink/works/101/media/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
        )
        assertEquals(
            "https://www.igng.net/api/v1/ink/works/101/media/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            ep.workMediaUrl(101, "med_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
        )
        assertEquals(
            "https://www.igng.net/api/v1/media/med_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb/content",
            ep.resolveMediaUrl("/api/v1/media/med_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb/content"),
        )
        assertNull(ep.resolveMediaUrl("   "))
    }

    @Test
    fun formattersRenderTitlesUnitsAndDurations() {
        assertEquals("第 5 章 熄灭的信标", InkFormatters.displayNodeTitle("熄灭的信标", "第 5 章"))
        assertEquals("第 5 章 熄灭的信标", InkFormatters.displayNodeTitle("第 5 章 熄灭的信标", "第 5 章"))
        assertEquals("章", InkFormatters.episodeUnitLabel("MANUSCRIPT"))
        assertEquals("话", InkFormatters.episodeUnitLabel("GALLERY", "COMIC"))
        assertEquals("组", InkFormatters.episodeUnitLabel("GALLERY", "COLLECTION"))
        assertEquals("45 秒", InkFormatters.formatDuration(45))
        assertEquals("25 分钟", InkFormatters.formatDuration(1520))
        assertEquals("1 小时 20 分钟", InkFormatters.formatDuration(4800))
    }

    @Test
    fun readerThemeScheduleResolvesCorrectly() {
        val prefs = InkAppPreferences(
            readerThemeMode = InkReaderThemeMode.AUTO,
            lastDayThemeId = InkReaderThemeId.GREEN,
        )
        assertEquals(InkReaderThemeId.NIGHT, prefs.resolveReaderTheme(systemDark = true))
        assertEquals(InkReaderThemeId.GREEN, prefs.resolveReaderTheme(systemDark = false))
    }
}
