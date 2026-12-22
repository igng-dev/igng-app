package net.igng.core.designsystem

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IgngAdaptiveMediaTest {
    @Test
    fun chartUsesCardWidthAndPreservesBothEndsAtLargeFontSizes() {
        val compact = lineChartLayout(320.dp, 1f, 31, 160.dp)
        val wide = lineChartLayout(720.dp, 1f, 31, 160.dp)
        val largeText = lineChartLayout(480.dp, 2f, 31, 160.dp)
        assertEquals(160.dp, compact.height)
        assertEquals(280.dp, wide.height)
        assertEquals(192.dp, largeText.height)
        assertEquals(listOf(0, 15, 30), compact.ticks)
        assertEquals(listOf(0, 5, 10, 15, 20, 25, 30), wide.ticks)
        assertEquals(listOf(0, 30), largeText.ticks)
        assertFalse(wide.stackDetails)
        assertTrue(largeText.stackDetails)
    }

    @Test
    fun chartDoesNotDuplicateTicksOnSparseSeries() {
        assertTrue(lineChartLayout(500.dp, 1f, 0, 160.dp).ticks.isEmpty())
        assertTrue(lineChartLayout(800.dp, 1f, 1, 160.dp).ticks.isEmpty())
        assertEquals(listOf(0, 1), lineChartLayout(1280.dp, 1f, 2, 160.dp).ticks)
        assertEquals(172.dp, lineChartLayout(300.dp, 1f, 4, 172.dp).height)
    }

    @Test
    fun imageFocusTracksTapAndSurvivesResizeEvenWhenOneAxisCannotPan() {
        val square = Size(400f, 400f)
        val zoom = LightboxZoom().transform(square, 1f, Offset(300f, 100f), Offset.Zero, 2f)
        assertEquals(Offset(0.625f, 0.375f), zoom.focus)
        assertEquals(Offset(-100f, 100f), zoom.translation(square, 1f))
        assertEquals(Offset(-200f, 200f), zoom.translation(Size(800f, 800f), 1f))
        val wide = zoom.translation(Size(1024f, 400f), 1f)
        assertEquals(0f, wide.x, 0.001f)
        assertEquals(100f, wide.y, 0.001f)
        assertEquals(Offset(-100f, 100f), zoom.translation(square, 1f))
    }

    @Test
    fun panClampsToImageBoundsAndZoomingOutResetsFocus() {
        val viewport = Size(600f, 900f)
        val pan = Offset(-10000f, 10000f)
        val zoom = LightboxZoom().transform(viewport, 2f, Offset.Zero, pan, 12f)
        assertEquals(5f, zoom.scale, 0.001f)
        val offset = zoom.translation(viewport, 2f)
        assertEquals(-1200f, offset.x, 0.001f)
        assertEquals(300f, offset.y, 0.001f)
        assertEquals(LightboxZoom(), zoom.transform(viewport, 2f, Offset.Zero, pan, 0.1f))
        assertEquals(zoom, zoom.transform(Size.Zero, 2f, Offset.Zero, pan, 1f))
    }
}
