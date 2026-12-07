package net.igng.ink.feature.reader

import android.os.BatteryManager
import androidx.compose.ui.graphics.Color
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkReaderThemeId
import net.igng.ink.core.model.InkWorkDetailDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderBookProgressAndBatteryTest {

    @Test
    fun novelProgressWeightsChaptersByCharsAndMatchesEndBoundaries() {
        val nodes = listOf(
            InkDirectoryNodeDto(id = "ch_1", kind = "CHAPTER", order = 0, chars = 1000),
            InkDirectoryNodeDto(id = "ch_2", kind = "CHAPTER", order = 1, chars = 3000),
        )
        val index = BookProgressIndex.fromNodes(nodes, nodes, isGallery = false)
        assertEquals(4000L, index.totalWeight)

        // Chapter 1 (25% of book), 2 pages: page 1 -> 12.5%, page 2 -> 25.0%
        val ch1p1 = index.computePagedNovel("ch_1", chapterIndex = 0, pageIndex = 0, pageCount = 2, hasNextChapter = true)
        assertTrue(ch1p1.inSequence)
        assertEquals("12.5%", ch1p1.percentText)
        assertEquals("全书 12.5% · 1/2页", formatNovelPagedFooterProgress(ch1p1, pageIndex = 0, pageCount = 2))

        val ch1p2 = index.computePagedNovel("ch_1", chapterIndex = 0, pageIndex = 1, pageCount = 2, hasNextChapter = true)
        assertEquals("25.0%", ch1p2.percentText)

        // Chapter 2 (75% of book), 3 pages: page 1 -> 50.0%, page 2 -> 75.0%, page 3 (book end) -> 100%
        val ch2p1 = index.computePagedNovel("ch_2", chapterIndex = 1, pageIndex = 0, pageCount = 3, hasNextChapter = false)
        assertEquals("50.0%", ch2p1.percentText)
        val ch2p3 = index.computePagedNovel("ch_2", chapterIndex = 1, pageIndex = 2, pageCount = 3, hasNextChapter = false)
        assertEquals("100%", ch2p3.percentText)
        assertEquals(100.0, ch2p3.percent, 1e-6)

        // Slider start percentages
        assertEquals("0.0%", index.chapterStartPercentText(0))
        assertEquals("25.0%", index.chapterStartPercentText(1))
        assertNull(index.chapterStartPercentText(2))
    }

    @Test
    fun novelProgressFallsBackToEqualWeightWhenCharsAbsentAndHandlesZeroCharChapter() {
        val legacyNodes = listOf(
            InkDirectoryNodeDto(id = "ch_1", kind = "CHAPTER", order = 0, chars = null),
            InkDirectoryNodeDto(id = "ch_2", kind = "CHAPTER", order = 1, chars = null),
            InkDirectoryNodeDto(id = "ch_3", kind = "CHAPTER", order = 2, chars = null),
            InkDirectoryNodeDto(id = "ch_4", kind = "CHAPTER", order = 3, chars = null),
        )
        val equalIndex = BookProgressIndex.fromNodes(legacyNodes, legacyNodes, isGallery = false)
        val midCh2 = equalIndex.computePagedNovel("ch_2", chapterIndex = 1, pageIndex = 0, pageCount = 2, hasNextChapter = true)
        assertEquals("37.5%", midCh2.percentText)

        // Partial missing chars (e.g. illustration-only interlude with 0 chars) stays valid and monotonic
        val mixedNodes = listOf(
            InkDirectoryNodeDto(id = "ch_1", kind = "CHAPTER", order = 0, chars = 1000),
            InkDirectoryNodeDto(id = "ch_art", kind = "CHAPTER", order = 1, chars = 0),
            InkDirectoryNodeDto(id = "ch_2", kind = "CHAPTER", order = 2, chars = 999),
        )
        val mixedIndex = BookProgressIndex.fromNodes(mixedNodes, mixedNodes, isGallery = false)
        assertEquals(2000L, mixedIndex.totalWeight)
        val afterCh1 = mixedIndex.computePagedNovel("ch_1", 0, 0, 1, hasNextChapter = true)
        val afterArt = mixedIndex.computePagedNovel("ch_art", 1, 0, 1, hasNextChapter = true)
        assertTrue(afterArt.percent > afterCh1.percent)
    }

    @Test
    fun transientCrossChapterPreviewWithNullPageCountAnchorsAtChapterStartWithoutBlankFooter() {
        val nodes = listOf(
            InkDirectoryNodeDto(id = "ch_1", kind = "CHAPTER", order = 0, chars = 1000),
            InkDirectoryNodeDto(id = "ch_2", kind = "CHAPTER", order = 1, chars = 1000),
        )
        val index = BookProgressIndex.fromNodes(nodes, nodes, isGallery = false)

        val preview = index.computePagedNovel("ch_2", chapterIndex = 1, pageIndex = 0, pageCount = null, hasNextChapter = false)
        assertEquals("50.0%", preview.percentText)
        assertEquals("全书 50.0%", formatNovelPagedFooterProgress(preview, pageIndex = 0, pageCount = null))

        // Once pagination completes, page 1 advances forward monotonically
        val ready = index.computePagedNovel("ch_2", chapterIndex = 1, pageIndex = 0, pageCount = 5, hasNextChapter = false)
        assertEquals("60.0%", ready.percentText)
        assertTrue(ready.percent >= preview.percent)
    }

    @Test
    fun longBookTinyProgressFloorsAtPointOnePercentAndOutOfSequenceFallsBackGracefully() {
        val thousandChapters = (0 until 1000).map { i ->
            InkDirectoryNodeDto(id = "ch_$i", kind = "CHAPTER", order = i, chars = 3000)
        }
        val index = BookProgressIndex.fromNodes(thousandChapters, thousandChapters, isGallery = false)
        val veryFirstPage = index.computePagedNovel("ch_0", chapterIndex = 0, pageIndex = 0, pageCount = 10, hasNextChapter = true)
        // Raw percent is 0.01% (> 0 and < 0.1%), clamped to "0.1%" so page 1 doesn't appear stuck at 0.0%
        assertEquals("0.1%", veryFirstPage.percentText)

        // Standalone node not in sequence
        val orphan = BookProgressIndex.Empty.computePagedNovel("ch_orphan", chapterIndex = 0, pageIndex = 1, pageCount = 4, hasNextChapter = false)
        assertFalse(orphan.inSequence)
        assertEquals("2/4页", formatNovelPagedFooterProgress(orphan, pageIndex = 1, pageCount = 4))
        assertEquals("本章 50%", formatNovelScrollFooterProgress(orphan, chapterIndex = 0, totalChapters = 0, chapterRatio = 0.5))
    }

    @Test
    fun comicProgressUsesImageCountOrChildImageNodes() {
        // Explicit image_count on episode folders
        val explicitEpisodes = listOf(
            InkDirectoryNodeDto(id = "ep_1", kind = "FOLDER", order = 0, imageCount = 10),
            InkDirectoryNodeDto(id = "ep_2", kind = "FOLDER", order = 1, imageCount = 30),
        )
        val explicitIndex = BookProgressIndex.fromNodes(explicitEpisodes, explicitEpisodes, isGallery = true)
        val ep2p15 = explicitIndex.computeComicPage("ep_2", episodeIndex = 1, pageIndex = 14, pageCount = 30, hasNextEpisode = false)
        assertEquals("62.5%", ep2p15.percentText)
        assertEquals("全书 62.5% · 15/30 · 日漫", formatComicFooterProgress(ep2p15, pageIndex = 14, pageCount = 30, rtl = true))

        // Derive counts from child BODY/IMAGE nodes when imageCount is absent
        val allNodes = listOf(
            InkDirectoryNodeDto(id = "ep_1", space = "BODY", kind = "FOLDER", order = 0),
            InkDirectoryNodeDto(id = "pg_1", space = "BODY", kind = "IMAGE", parentId = "ep_1", order = 0),
            InkDirectoryNodeDto(id = "pg_2", space = "BODY", kind = "IMAGE", parentId = "ep_1", order = 1),
            InkDirectoryNodeDto(id = "ep_2", space = "BODY", kind = "FOLDER", order = 1),
            InkDirectoryNodeDto(id = "pg_3", space = "BODY", kind = "IMAGE", parentId = "ep_2", order = 0),
            InkDirectoryNodeDto(id = "pg_4", space = "BODY", kind = "IMAGE", parentId = "ep_2", order = 1),
            InkDirectoryNodeDto(id = "pg_5", space = "BODY", kind = "IMAGE", parentId = "ep_2", order = 2),
            InkDirectoryNodeDto(id = "pg_6", space = "BODY", kind = "IMAGE", parentId = "ep_2", order = 3),
        )
        val work = InkWorkDetailDto(
            id = 42,
            type = "GALLERY",
            nodes = allNodes,
            readingSequence = listOf("ep_1", "ep_2"),
        )
        val derivedIndex = BookProgressIndex.fromWork(work)
        assertEquals(6L, derivedIndex.totalWeight)
        val ep1End = derivedIndex.computeComicPage("ep_1", episodeIndex = 0, pageIndex = 1, pageCount = 2, hasNextEpisode = true)
        assertEquals("33.3%", ep1End.percentText)
        val ep2End = derivedIndex.computeComicPage("ep_2", episodeIndex = 1, pageIndex = 3, pageCount = 4, hasNextEpisode = false)
        assertEquals("100%", ep2End.percentText)
    }

    @Test
    fun scrollFooterFormatsBookPercentAndChapterPosition() {
        val nodes = listOf(
            InkDirectoryNodeDto(id = "ch_1", kind = "CHAPTER", order = 0, chars = 2000),
            InkDirectoryNodeDto(id = "ch_2", kind = "CHAPTER", order = 1, chars = 2000),
        )
        val index = BookProgressIndex.fromNodes(nodes, nodes, isGallery = false)
        val snap = index.compute("ch_2", chapterIndex = 1, chapterRatio = 0.5, atEndOfChapter = false, hasNextChapter = false)
        assertEquals("全书 75.0% · 第 2/2 章", formatNovelScrollFooterProgress(snap, chapterIndex = 1, totalChapters = 2, chapterRatio = 0.5))
    }

    @Test
    fun batteryParserAndVisualModesCoverAllChargingLowCriticalAndPowerSaveStates() {
        // Invalid extras -> null
        assertNull(parseReaderBatteryState(level = -1, scale = 100, status = BatteryManager.BATTERY_STATUS_DISCHARGING, plugged = 0, isPowerSaveMode = false))
        assertNull(parseReaderBatteryState(level = 50, scale = 0, status = BatteryManager.BATTERY_STATUS_DISCHARGING, plugged = 0, isPowerSaveMode = false))

        // Normal discharging with rounding (846/1000 -> 85%)
        val normal = parseReaderBatteryState(846, 1000, BatteryManager.BATTERY_STATUS_DISCHARGING, 0, isPowerSaveMode = false)!!
        assertEquals(85, normal.levelPercent)
        assertEquals(ReaderBatteryVisualMode.NORMAL, normal.visualMode)
        assertEquals("电量 85%", normal.accessibilityDescription())

        // Low battery (11..20%) beats power-save mode so low-battery warning is never hidden
        val low = parseReaderBatteryState(18, 100, BatteryManager.BATTERY_STATUS_DISCHARGING, 0, isPowerSaveMode = true)!!
        assertEquals(ReaderBatteryVisualMode.LOW, low.visualMode)
        assertTrue(low.accessibilityDescription().contains("低电量"))

        // Critical battery (<=10%)
        val critical = parseReaderBatteryState(8, 100, BatteryManager.BATTERY_STATUS_DISCHARGING, 0, isPowerSaveMode = true)!!
        assertEquals(ReaderBatteryVisualMode.CRITICAL, critical.visualMode)
        assertTrue(critical.accessibilityDescription().contains("极低电量"))

        // Power-save mode above 20%
        val powerSave = parseReaderBatteryState(45, 100, BatteryManager.BATTERY_STATUS_DISCHARGING, 0, isPowerSaveMode = true)!!
        assertEquals(ReaderBatteryVisualMode.POWER_SAVE, powerSave.visualMode)
        assertTrue(powerSave.accessibilityDescription().contains("省电模式"))

        // Charging takes priority even at critical level (5%)
        val chargingLow = parseReaderBatteryState(5, 100, BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_PLUGGED_USB, isPowerSaveMode = true)!!
        assertEquals(ReaderBatteryVisualMode.CHARGING, chargingLow.visualMode)
        assertTrue(chargingLow.accessibilityDescription().contains("充电中"))

        // Full while plugged
        val full = parseReaderBatteryState(100, 100, BatteryManager.BATTERY_STATUS_FULL, BatteryManager.BATTERY_PLUGGED_AC, isPowerSaveMode = false)!!
        assertEquals(ReaderBatteryVisualMode.FULL, full.visualMode)
        assertTrue(full.accessibilityDescription().contains("电量已满"))

        // Plugged but NOT charging (e.g. 80% battery health limit) should not falsely claim CHARGING
        val limitPaused = parseReaderBatteryState(80, 100, BatteryManager.BATTERY_STATUS_NOT_CHARGING, BatteryManager.BATTERY_PLUGGED_AC, isPowerSaveMode = false)!!
        assertFalse(limitPaused.isCharging)
        assertFalse(limitPaused.isFull)
        assertEquals(ReaderBatteryVisualMode.NORMAL, limitPaused.visualMode)
    }

    @Test
    fun batteryPaletteProvidesDistinctSemanticColorsAcrossThemes() {
        for (theme in InkReaderThemeId.entries) {
            val muted = Color(theme.mutedHex)
            val normal = resolveReaderBatteryPalette(ReaderBatteryVisualMode.NORMAL, muted, theme.isDark)
            val low = resolveReaderBatteryPalette(ReaderBatteryVisualMode.LOW, muted, theme.isDark)
            val charging = resolveReaderBatteryPalette(ReaderBatteryVisualMode.CHARGING, muted, theme.isDark)
            val powerSave = resolveReaderBatteryPalette(ReaderBatteryVisualMode.POWER_SAVE, muted, theme.isDark)
            assertNotEquals(normal.fillColor, low.fillColor)
            assertNotEquals(normal.fillColor, charging.fillColor)
            assertNotEquals(low.fillColor, charging.fillColor)
            assertNotEquals(low.fillColor, powerSave.fillColor)
            assertNotEquals(Color.Transparent, charging.boltColor)
        }
    }
}
