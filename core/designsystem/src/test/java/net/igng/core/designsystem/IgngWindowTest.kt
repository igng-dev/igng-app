package net.igng.core.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IgngWindowTest {
    private fun window(
        width: Int,
        height: Int = 800,
        safe: Int = 0,
        visible: Boolean = true,
        scale: Float = 1f,
    ) = IgngWindow(width.dp, height.dp, windowClass(width), safe.dp, visible, scale)

    @Test
    fun navigationAndClearanceTrackEveryWidthBoundary() {
        val widths = mapOf(
            IgngNavigation.Dock to listOf(320, 360, 599),
            IgngNavigation.Pill to listOf(600, 601, 839),
            IgngNavigation.Rail to listOf(840, 841, 1199),
            IgngNavigation.Sidebar to listOf(1200, 1201, 1600, 1920),
        )
        widths.forEach { (navigation, samples) ->
            samples.forEach { width ->
                val w = window(width)
                assertEquals(navigation, w.navigation)
                assertEquals(if (width < 840) 86.dp else 24.dp, w.bottomPadding(24.dp))
                val hidden = window(width, visible = false)
                assertEquals(IgngNavigation.None, hidden.navigation)
                assertEquals(24.dp, hidden.bottomPadding(24.dp))
                assertEquals(w.contentWidth + navigation.startWidth, hidden.contentWidth)
            }
        }
        assertEquals(80.dp, IgngNavigation.Rail.startWidth)
        assertEquals(240.dp, IgngNavigation.Sidebar.startWidth)
    }

    @Test
    fun systemInsetsDeductedOnceAndBothPaneMinimaAreEnforced() {
        assertEquals(712.dp, window(840).contentWidth)
        assertNull(window(840).listWidth)
        assertEquals(896.dp, window(1024).contentWidth)
        assertEquals(896.dp, window(1200).contentWidth)
        assertEquals(760.dp, window(1024, safe = 136).contentWidth)
        assertEquals(300.dp, window(1024, safe = 136).listWidth)
        assertNull(window(1024, safe = 137).listWidth)
        assertNull(window(1024, height = 479).listWidth)
        assertNull(window(1024, scale = 2f).listWidth)
        assertEquals(0.dp, window(24).contentWidth)
        for (width in 320..2000) {
            val w = window(width, height = 480, scale = 1.3f)
            w.listWidth?.let { list ->
                assertTrue(list in 300.dp..400.dp)
                assertTrue(w.contentWidth - w.gap - list >= 440.dp)
            }
        }
    }

    @Test
    fun onlyBottomNavigationPeeksAndLargeTypeGetsClearance() {
        assertEquals(78.dp, window(600, visible = false).bottomPadding(16.dp, revealingDock = true))
        assertEquals(16.dp, window(840, visible = false).bottomPadding(16.dp, revealingDock = true))
        val largeText = window(360, scale = 2f)
        assertTrue(largeText.dockHeight > 58.dp)
        assertEquals(largeText.dockHeight + 20.dp, largeText.bottomPadding(16.dp))
    }

    @Test
    fun shortAndMediumWindowsKeepBottomSheets() {
        assertTrue(!window(839).useWideSheet())
        assertTrue(!window(1200, height = 479).useWideSheet())
        assertTrue(window(840, height = 480).useWideSheet())
    }

    @Test
    fun asymmetricFoldsUseLargerUninterruptedRegion() {
        assertEquals(380.dp to 0.dp, foldInsets(1100.dp, 360.dp, 380.dp))
        assertEquals(0.dp to 240.dp, foldInsets(800.dp, 560.dp, 580.dp))
        assertEquals(0.dp to 400.dp, foldInsets(800.dp, 400.dp, 400.dp))
    }
}
