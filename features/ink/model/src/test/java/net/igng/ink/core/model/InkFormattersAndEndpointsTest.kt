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
        assertEquals("全书随笔", InkFormatters.essayScopeLabel("WORK", "MANUSCRIPT"))
        assertEquals("卷随笔", InkFormatters.essayScopeLabel("VOLUME", "MANUSCRIPT"))
        assertEquals("章随笔", InkFormatters.essayScopeLabel("CHAPTER", "MANUSCRIPT"))
        assertEquals("话随笔", InkFormatters.essayScopeLabel("CHAPTER", "GALLERY"))
        assertEquals("全书随笔", InkFormatters.essayScopeCaption("WORK", "MANUSCRIPT", targetName = "忽略目标"))
        assertEquals("卷随笔 · 第一卷 沉船纪", InkFormatters.essayScopeCaption("VOLUME", "MANUSCRIPT", targetName = "第一卷 沉船纪"))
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

    @Test
    fun comicWorkResolvesImagePageToParentEpisodeAndFavoriteProgressNode() {
        val comic = InkWorkDetailDto(
            id = 102,
            type = "GALLERY",
            nodes = listOf(
                InkDirectoryNodeDto(id = "vol_1", kind = "VOLUME", name = "第一卷", order = 0),
                InkDirectoryNodeDto(id = "ep_1", kind = "FOLDER", parentId = "vol_1", name = "第一话", order = 1),
                InkDirectoryNodeDto(id = "pg_1", kind = "IMAGE", parentId = "ep_1", name = "第 1 页", order = 0),
                InkDirectoryNodeDto(id = "pg_2", kind = "IMAGE", parentId = "ep_1", name = "第 2 页", order = 1),
                InkDirectoryNodeDto(id = "ep_2", kind = "FOLDER", parentId = "vol_1", name = "第二话", order = 2),
            ),
            readingSequence = listOf("ep_1", "ep_2"),
        )
        assertEquals(listOf("ep_1", "ep_2"), comic.readableDirectoryNodes().map { it.id })
        assertEquals(listOf("ep_1", "ep_2"), comic.copy(readingSequence = emptyList()).readableDirectoryNodes().map { it.id })
        assertEquals("ep_1", comic.resolveEpisodeNodeId("pg_2"))
        assertEquals("ep_2", comic.resolveEpisodeNodeId("ep_2"))
        assertEquals("pg_2", comic.resolveComicPageId("pg_2"))
        assertNull(comic.resolveComicPageId("ep_1"))

        val unreadFav = InkLibraryFavoriteDto(id = 102, firstNodeId = "ep_1", readNodeId = "ep_1", hasProgress = false)
        assertNull(unreadFav.progressNodeId)
        val readFav = unreadFav.copy(readNodeId = "pg_2", hasProgress = true)
        assertEquals("pg_2", readFav.progressNodeId)
    }
}
