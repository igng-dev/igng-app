package net.igng.ink.feature.reader

import net.igng.ink.core.model.InkReaderThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class SimulationCurlGeometryTest {

    @Test
    fun bruteForce360DegreeGridProducesFiniteSpineSafeGeometryAcrossAspectRatios() {
        val stages = listOf(
            1080f to 2400f, // standard phone
            1080f to 2640f, // tall narrow phone
            1800f to 2200f, // unfolded tablet / foldable
        )
        var evaluated = 0

        for ((w, h) in stages) {
            for (zone in listOf(CurlAnchorZone.TOP_CORNER, CurlAnchorZone.BOTTOM_CORNER)) {
                val fy = if (zone == CurlAnchorZone.TOP_CORNER) 0f else h
                val farCy = h - fy
                for (ix in -14..10) {
                    val rawX = w * (ix / 10f)
                    for (iy in -2..12) {
                        val rawY = h * (iy / 10f)
                        val geo = computeCornerCurlGeometry(
                            rawTouchX = rawX,
                            rawTouchY = rawY,
                            width = w,
                            height = h,
                            anchorZone = zone,
                            allowExitLeft = false,
                        )
                        evaluated++
                        assertTrue("All fields must be finite for ($rawX,$rawY) zone=$zone", geo.allPointsFinite())
                        assertTrue("Progress out of [0,1]: ${geo.progress}", geo.progress in 0f..1f)
                        assertTrue("Cylinder radius must be >= 4f", geo.cylinderRadius >= 4f)

                        if (geo.isActive) {
                            val normLen = hypot(geo.normal.x, geo.normal.y)
                            assertEquals("Normal must be unit length", 1f, normLen, 1e-3f)
                            assertTrue("Normal X must point toward right/peeled side", geo.normal.x > 0f)
                            assertTrue("Bezier control1 must not tear across x=0: ${geo.bezierControl1.x}", geo.bezierControl1.x >= -1e-2f)
                            assertTrue("Bezier start1 must not tear across x=0: ${geo.bezierStart1.x}", geo.bezierStart1.x >= -1e-2f)

                            // Both spine corners (0, fy) and (0, farCy) must stay on the flat side (d <= 0).
                            val dNearSpine = (0f - geo.axisPoint.x) * geo.normal.x + (fy - geo.axisPoint.y) * geo.normal.y
                            val dFarSpine = (0f - geo.axisPoint.x) * geo.normal.x + (farCy - geo.axisPoint.y) * geo.normal.y
                            assertTrue("Near spine crossed fold line ($dNearSpine)", dNearSpine <= 1.5f)
                            assertTrue("Far spine crossed fold line ($dFarSpine)", dFarSpine <= 1.5f)
                        }
                    }
                }
            }

            // Middle-roll sweep across fold positions and vertical drifts
            for (ix in 0..20) {
                val foldX = w * (ix / 20f)
                for (iy in -10..10) {
                    val drift = h * (iy / 10f)
                    val geo = computeMiddleRollGeometry(
                        foldX = foldX,
                        verticalDriftPx = drift,
                        width = w,
                        height = h,
                        allowExitLeft = false,
                    )
                    evaluated++
                    assertTrue("Middle roll fields must be finite", geo.allPointsFinite())
                    assertTrue("Progress out of [0,1]", geo.progress in 0f..1f)
                    if (geo.isActive) {
                        val dTopSpine = (0f - geo.axisPoint.x) * geo.normal.x + (0f - geo.axisPoint.y) * geo.normal.y
                        val dBotSpine = (0f - geo.axisPoint.x) * geo.normal.x + (h - geo.axisPoint.y) * geo.normal.y
                        assertTrue("Middle roll tore top spine ($dTopSpine)", dTopSpine <= 1.5f)
                        assertTrue("Middle roll tore bottom spine ($dBotSpine)", dBotSpine <= 1.5f)
                    }
                }
            }
        }

        assertTrue("Expected > 2000 grid evaluations, got $evaluated", evaluated > 2000)
    }

    @Test
    fun householderReflectionIsExactInvolutionAndMapsCornerToTouch() {
        val w = 1080f
        val h = 2400f
        for (zone in listOf(CurlAnchorZone.TOP_CORNER, CurlAnchorZone.BOTTOM_CORNER)) {
            val touchY = if (zone == CurlAnchorZone.TOP_CORNER) 420f else 1920f
            val geo = computeCornerCurlGeometry(
                rawTouchX = 480f,
                rawTouchY = touchY,
                width = w,
                height = h,
                anchorZone = zone,
            )
            assertTrue(geo.isActive)
            assertEquals(-1f, geo.reflection.determinant(), 1e-4f)

            val mappedAxis = geo.reflection.map(geo.axisPoint)
            assertEquals(geo.axisPoint.x, mappedAxis.x, 1e-2f)
            assertEquals(geo.axisPoint.y, mappedAxis.y, 1e-2f)

            val mappedCorner = geo.reflection.map(geo.corner)
            assertEquals(geo.touch.x, mappedCorner.x, 0.2f)
            assertEquals(geo.touch.y, mappedCorner.y, 0.2f)

            val sample = CurlPoint(730f, 1110f)
            val twice = geo.reflection.map(geo.reflection.map(sample))
            assertEquals(sample.x, twice.x, 0.2f)
            assertEquals(sample.y, twice.y, 0.2f)
        }
    }

    @Test
    fun autoTurnArcsRespectTapHeightZonesAndStayContinuousThroughSpineExit() {
        val w = 1080f
        val h = 2400f

        assertEquals(CurlAnchorZone.TOP_CORNER, planAutoTurnArc(+1, 0.10f, w, h).anchorZone)
        assertEquals(CurlAnchorZone.TOP_CORNER, planAutoTurnArc(+1, 0.28f, w, h).anchorZone)
        assertEquals(CurlAnchorZone.MIDDLE_ROLL, planAutoTurnArc(+1, 0.50f, w, h).anchorZone)
        assertEquals(CurlAnchorZone.BOTTOM_CORNER, planAutoTurnArc(+1, 0.78f, w, h).anchorZone)
        assertEquals(CurlAnchorZone.BOTTOM_CORNER, planAutoTurnArc(+1, 0.96f, w, h).anchorZone)
        assertEquals(CurlAnchorZone.BOTTOM_CORNER, planAutoTurnArc(+1, null, w, h).anchorZone)

        for (tapRy in listOf(0.24f, 0.50f, 0.76f)) {
            // Forward arc: progress 0 -> 1, fully turned off at t = 1, no discontinuous jumps
            val fwd = planAutoTurnArc(+1, tapRy, w, h)
            val fwdEnd = fwd.evaluate(1f)
            assertTrue("Forward auto-turn must exit completely at t=1 (tapRy=$tapRy)", fwdEnd.isFullyTurnedOff)
            assertEquals(1f, fwdEnd.progress, 1e-4f)

            var prevGeo = fwd.evaluate(0.02f)
            for (step in 3..100) {
                val cur = fwd.evaluate(step / 100f)
                assertTrue(cur.allPointsFinite())
                assertTrue(
                    "Forward progress must be non-decreasing at step=$step tapRy=$tapRy (${prevGeo.progress} -> ${cur.progress})",
                    cur.progress >= prevGeo.progress - 1e-3f,
                )
                if (!cur.isFullyTurnedOff && !prevGeo.isFullyTurnedOff) {
                    val radiusJump = abs(cur.cylinderRadius - prevGeo.cylinderRadius)
                    assertTrue(
                        "Cylinder radius jumped by $radiusJump at step=$step tapRy=$tapRy",
                        radiusJump < 28f,
                    )
                    // Check fold line X intercept at both top (y=0) and bottom (y=H) stays continuous
                    val prevTopX = foldInterceptX(prevGeo, 0f)
                    val curTopX = foldInterceptX(cur, 0f)
                    val prevBotX = foldInterceptX(prevGeo, h)
                    val curBotX = foldInterceptX(cur, h)
                    assertTrue(
                        "Top fold intercept jumped (${prevTopX} -> ${curTopX}) at step=$step tapRy=$tapRy",
                        abs(curTopX - prevTopX) < w * 0.20f,
                    )
                    assertTrue(
                        "Bottom fold intercept jumped (${prevBotX} -> ${curBotX}) at step=$step tapRy=$tapRy",
                        abs(curBotX - prevBotX) < w * 0.20f,
                    )
                }
                prevGeo = cur
            }

            // Backward arc: starts off-spine (progress=1), finishes completely flat (isActive=false)
            val bwd = planAutoTurnArc(-1, tapRy, w, h)
            assertTrue("Backward auto-turn must start fully off-spine", bwd.evaluate(0f).isFullyTurnedOff)
            assertFalse("Backward auto-turn must settle flat at t=1", bwd.evaluate(1f).isActive)
        }
    }

    @Test
    fun dragMappingHasZeroTeleportJumpAndSupportsMidDragDirectionReversal() {
        val w = 1080f
        val h = 2400f
        val density = 3f
        val startX = w * 0.55f
        val startY = h * 0.78f
        val zone = resolveAnchorZone(startY, h)

        // First tiny 2px drag from center must start gently at the right edge (no 45% teleport jump)
        val tinyForward = computeDragCurlGeometry(
            startX = startX,
            startY = startY,
            touchX = startX - 2f,
            touchY = startY - 1f,
            width = w,
            height = h,
            density = density,
            direction = +1,
            anchorZone = zone,
            isBoundaryDrag = false,
        )
        assertTrue(tinyForward.allPointsFinite())
        assertTrue("Tiny drag must have small progress, got ${tinyForward.progress}", tinyForward.progress < 0.02f)

        // Pulling far left exposes substantial peel progress
        val deepForward = computeDragCurlGeometry(
            startX = startX,
            startY = startY,
            touchX = startX - 500f,
            touchY = h * 0.35f,
            width = w,
            height = h,
            density = density,
            direction = +1,
            anchorZone = zone,
            isBoundaryDrag = false,
        )
        assertTrue(deepForward.isActive)
        assertTrue("Deep drag should have progress > 0.35, got ${deepForward.progress}", deepForward.progress > 0.35f)

        // Reversing past startX into backward turn smoothly begins unfolding previous page from spine
        val tinyBackward = computeDragCurlGeometry(
            startX = startX,
            startY = startY,
            touchX = startX + 3f,
            touchY = startY,
            width = w,
            height = h,
            density = density,
            direction = -1,
            anchorZone = zone,
            isBoundaryDrag = false,
        )
        assertTrue(tinyBackward.isActive)
        assertTrue("Tiny backward drag should start near spine (progress > 0.95)", tinyBackward.progress > 0.95f)

        // Dead boundary forward drag stays softly damped even on huge drag
        val deadBoundaryForward = computeDragCurlGeometry(
            startX = startX,
            startY = startY,
            touchX = startX - 900f,
            touchY = startY - 300f,
            width = w,
            height = h,
            density = density,
            direction = +1,
            anchorZone = zone,
            isBoundaryDrag = true,
        )
        assertTrue(deadBoundaryForward.isActive)
        assertTrue("Dead boundary lift must stay tightly damped", deadBoundaryForward.progress < 0.12f)

        // Dead boundary backward drag returns idle (handled by horizontal rubber-band nudge)
        val deadBoundaryBackward = computeDragCurlGeometry(
            startX = startX,
            startY = startY,
            touchX = startX + 400f,
            touchY = startY,
            width = w,
            height = h,
            density = density,
            direction = -1,
            anchorZone = zone,
            isBoundaryDrag = true,
        )
        assertFalse(deadBoundaryBackward.isActive)
    }

    @Test
    fun releaseAndCrossChapterRevertArcsRespectVelocityAndMotionIntensity() {
        val w = 1080f
        val h = 2400f
        val density = 3f
        val midDrag = computeDragCurlGeometry(
            startX = 820f,
            startY = 1880f,
            touchX = 480f,
            touchY = 1650f,
            width = w,
            height = h,
            density = density,
            direction = +1,
            anchorZone = CurlAnchorZone.BOTTOM_CORNER,
            isBoundaryDrag = false,
        )

        val slowCommit = planReleaseArc(midDrag, +1, commit = true, velocityXPxPerSec = -200f, velocityYPxPerSec = 0f, density = density)
        val fastCommit = planReleaseArc(midDrag, +1, commit = true, velocityXPxPerSec = -3200f, velocityYPxPerSec = -400f, density = density)
        val reducedCommit = planReleaseArc(midDrag, +1, commit = true, velocityXPxPerSec = -200f, velocityYPxPerSec = 0f, density = density, reducedMotion = true)
        val cancelArc = planReleaseArc(midDrag, +1, commit = false, velocityXPxPerSec = 400f, velocityYPxPerSec = 0f, density = density)

        assertTrue("Fast flick should finish quicker than slow release", fastCommit.durationMs < slowCommit.durationMs)
        assertTrue("Reduced motion should compress duration", reducedCommit.durationMs < slowCommit.durationMs)
        assertTrue("Commit forward release must exit fully", slowCommit.evaluate(1f).isFullyTurnedOff)
        assertFalse("Cancel forward release must lay back flat", cancelArc.evaluate(1f).isActive)

        // Cross-chapter reverts roll smoothly back to origin
        val fwdRevert = planCrossChapterRevertArc(+1, CurlAnchorZone.BOTTOM_CORNER, w, h)
        assertTrue(fwdRevert.evaluate(0f).isFullyTurnedOff)
        assertFalse(fwdRevert.evaluate(1f).isActive)

        val bwdRevert = planCrossChapterRevertArc(-1, CurlAnchorZone.TOP_CORNER, w, h)
        assertTrue(bwdRevert.evaluate(1f).isFullyTurnedOff)
    }

    @Test
    fun paperOpticalStylesAdaptToAllSixInkReaderThemes() {
        for (theme in InkReaderThemeId.entries) {
            val style = resolveSimulationPaperStyle(theme)
            assertTrue(style.paperBackRed in 0f..1f)
            assertTrue(style.paperBackGreen in 0f..1f)
            assertTrue(style.paperBackBlue in 0f..1f)
            assertTrue(style.bleedAlpha in 0.08f..0.30f)
            assertTrue(style.highlightStrength in 0.04f..0.30f)
            assertTrue(style.shadowStrength in 0.15f..0.70f)
            assertEquals(theme.isDark, style.isDark)
        }
        val night = resolveSimulationPaperStyle(InkReaderThemeId.NIGHT)
        val sepia = resolveSimulationPaperStyle(InkReaderThemeId.SEPIA)
        assertTrue("Dark theme highlight must stay restrained", night.highlightStrength < sepia.highlightStrength)
        assertTrue("Dark theme bleed must stay softer than day themes", night.bleedAlpha < sepia.bleedAlpha)
    }

    private fun foldInterceptX(geo: SimulationCurlGeometry, y: Float): Float {
        // Line equation: (x - mx) * nx + (y - my) * ny = 0  =>  x = mx - (y - my) * ny / nx
        return geo.axisPoint.x - (y - geo.axisPoint.y) * (geo.normal.y / geo.normal.x.coerceAtLeast(1e-4f))
    }
}
