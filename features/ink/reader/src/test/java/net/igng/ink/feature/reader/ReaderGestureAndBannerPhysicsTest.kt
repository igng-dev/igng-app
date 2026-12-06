package net.igng.ink.feature.reader

import net.igng.core.model.MotionIntensity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderGestureAndBannerPhysicsTest {

    @Test
    fun shortTapSurvivesTentativeDragButNeverConsumesACommittedFlickOrFoldback() {
        val slop = 24f
        for (displacement in listOf(0f, 19.2f, 28.8f, 36f)) {
            assertTrue(isNovelTap(displacement, slop, 50, longPress = false))
        }
        assertFalse(isNovelTap(36f, slop, 50, longPress = false, NovelDragCommitResult.NEXT))
        assertFalse(isNovelTap(70f, slop, 80, longPress = false))
        assertFalse(isNovelTap(36f, slop, 201, longPress = false))
        assertFalse(isNovelTap(0f, slop, 600, longPress = true))
    }

    @Test
    fun theLeftHandCornerTakesPrecedenceOverTheNormalRegions() {
        assertEquals(NovelTapRegion.PREVIOUS, novelTapRegion(0.299f, 0.6f, leftHand = false))
        assertEquals(NovelTapRegion.MENU, novelTapRegion(0.3f, 0.6f, leftHand = false))
        assertEquals(NovelTapRegion.MENU, novelTapRegion(0.7f, 0.6f, leftHand = false))
        assertEquals(NovelTapRegion.NEXT, novelTapRegion(0.701f, 0.6f, leftHand = false))
        assertEquals(NovelTapRegion.NEXT, novelTapRegion(0.329f, 0.551f, leftHand = true))
        assertEquals(NovelTapRegion.MENU, novelTapRegion(0.33f, 0.551f, leftHand = true))
        assertEquals(NovelTapRegion.PREVIOUS, novelTapRegion(0.25f, 0.55f, leftHand = true))
    }

    @Test
    fun horizontalLockAcceptsOneHandedCurvedThumbArcsAndRejectsVerticalScrolls() {
        val touchSlopPx = 24f // 8dp at 3x density

        // Straight horizontal swipe past slop
        assertTrue(shouldLockHorizontalDrag(dxPx = -24f, dyPx = 0f, touchSlopPx = touchSlopPx))
        assertTrue(shouldLockHorizontalDrag(dxPx = 26f, dyPx = 4f, touchSlopPx = touchSlopPx))

        // Natural 45-degree and 52-degree curved one-handed thumb arcs (previously dropped by 1.1x slope check)
        assertTrue(shouldLockHorizontalDrag(dxPx = -26f, dyPx = -26f, touchSlopPx = touchSlopPx))
        assertTrue(shouldLockHorizontalDrag(dxPx = -28f, dyPx = -36f, touchSlopPx = touchSlopPx))

        // Mostly vertical drag must not lock horizontal page turn
        assertFalse(shouldLockHorizontalDrag(dxPx = -22f, dyPx = -65f, touchSlopPx = touchSlopPx))
        assertFalse(shouldLockHorizontalDrag(dxPx = 8f, dyPx = 40f, touchSlopPx = touchSlopPx))

        // Micro tap jitter below horizontal slop must remain a tap
        assertFalse(shouldLockHorizontalDrag(dxPx = -12f, dyPx = -2f, touchSlopPx = touchSlopPx))
    }

    @Test
    fun simulationCurlLockAcceptsTallPhoneCornerDiagonalsAndRejectsVerticalSwipes() {
        val touchSlopPx = 24f

        // Bottom-right to upper-left diagonal on a 9:20 phone (~59 deg off horizontal, |dx|/|dy| = 0.59)
        assertTrue(shouldLockSimulationCurlDrag(dxPx = -41.7f, dyPx = -70.4f, touchSlopPx = touchSlopPx))
        // Upper-left to bottom-right diagonal backward unroll
        assertTrue(shouldLockSimulationCurlDrag(dxPx = 36f, dyPx = 64f, touchSlopPx = touchSlopPx))

        // Mostly vertical pulls must still be rejected
        assertFalse(shouldLockSimulationCurlDrag(dxPx = -22f, dyPx = -65f, touchSlopPx = touchSlopPx))
        assertFalse(shouldLockSimulationCurlDrag(dxPx = 8f, dyPx = 40f, touchSlopPx = touchSlopPx))

        // Micro tap jitter below horizontal slop must remain a tap
        assertFalse(shouldLockSimulationCurlDrag(dxPx = -12f, dyPx = -2f, touchSlopPx = touchSlopPx))
    }

    @Test
    fun visualDragOffsetFollows1To1WithTargetAndAppliesRubberBandAtDeadBoundary() {
        val widthPx = 1080f
        val density = 3f

        // Normal adjacent page -> 1:1 tracking clamped to stage width
        assertEquals(-240f, computeVisualDragOffsetPx(-240f, widthPx, density, hasTargetInDirection = true), 0.01f)
        assertEquals(1080f, computeVisualDragOffsetPx(1400f, widthPx, density, hasTargetInDirection = true), 0.01f)

        // Dead boundary -> damped rubber-band capped at 28dp (84px at 3x)
        val slightPull = computeVisualDragOffsetPx(100f, widthPx, density, hasTargetInDirection = false)
        assertEquals(22f, slightPull, 0.01f)

        val hardRightPull = computeVisualDragOffsetPx(600f, widthPx, density, hasTargetInDirection = false)
        assertEquals(84f, hardRightPull, 0.01f)

        val hardLeftPull = computeVisualDragOffsetPx(-600f, widthPx, density, hasTargetInDirection = false)
        assertEquals(-84f, hardLeftPull, 0.01f)
    }

    @Test
    fun normalPageTurnCommitsOnShortFlickOr10PercentDragAndCancelsOnReversal() {
        val widthPx = 1080f // 360dp at 3x
        val density = 3f

        // Quick short flick right-to-left: 24dp (72px) at -450dp/s (-1350px/s) -> NEXT
        assertEquals(
            NovelDragCommitResult.NEXT,
            resolveNovelDragCommit(
                rawDragXPx = -72f,
                velocityXPxPerSec = -1350f,
                fullWidthPx = widthPx,
                density = density,
                hasPrevTarget = true,
                hasNextTarget = true,
            ),
        )

        // Slow drag past 10% (108px = 36dp) even with zero release velocity -> NEXT
        assertEquals(
            NovelDragCommitResult.NEXT,
            resolveNovelDragCommit(
                rawDragXPx = -115f,
                velocityXPxPerSec = 0f,
                fullWidthPx = widthPx,
                density = density,
                hasPrevTarget = true,
                hasNextTarget = true,
            ),
        )

        // A 30dp (90px) slow drag stays below the new 10% threshold and snaps back
        assertEquals(
            NovelDragCommitResult.NONE,
            resolveNovelDragCommit(
                rawDragXPx = -90f,
                velocityXPxPerSec = 0f,
                fullWidthPx = widthPx,
                density = density,
                hasPrevTarget = true,
                hasNextTarget = true,
            ),
        )

        // Minimal 12dp (36px) flick at 300dp/s (900px/s) is enough for a deliberate page turn
        assertEquals(
            NovelDragCommitResult.NEXT,
            resolveNovelDragCommit(
                rawDragXPx = -36f,
                velocityXPxPerSec = -900f,
                fullWidthPx = widthPx,
                density = density,
                hasPrevTarget = true,
                hasNextTarget = true,
            ),
        )

        // The same flick just below the 12dp floor still snaps back
        assertEquals(
            NovelDragCommitResult.NONE,
            resolveNovelDragCommit(
                rawDragXPx = -33f,
                velocityXPxPerSec = -900f,
                fullWidthPx = widthPx,
                density = density,
                hasPrevTarget = true,
                hasNextTarget = true,
            ),
        )

        // Dragged left slightly then flicked back right to cancel -> NONE
        assertEquals(
            NovelDragCommitResult.NONE,
            resolveNovelDragCommit(
                rawDragXPx = -90f,
                velocityXPxPerSec = 1400f,
                fullWidthPx = widthPx,
                density = density,
                hasPrevTarget = true,
                hasNextTarget = true,
            ),
        )

        // Tiny 10dp (30px) nudge even if noisy velocity spikes -> NONE
        assertEquals(
            NovelDragCommitResult.NONE,
            resolveNovelDragCommit(
                rawDragXPx = 30f,
                velocityXPxPerSec = 2000f,
                fullWidthPx = widthPx,
                density = density,
                hasPrevTarget = true,
                hasNextTarget = true,
            ),
        )
    }

    @Test
    fun chapterOneBoundaryRejectsAccidentalMicroPullsAndAcceptsDeliberatePull() {
        val widthPx = 1080f
        val density = 3f

        // Accidental 25dp (75px) nudge right at Chapter 1 Page 1 must NOT spam "已是第一章"
        assertEquals(
            NovelDragCommitResult.NONE,
            resolveNovelDragCommit(
                rawDragXPx = 75f,
                velocityXPxPerSec = 1500f,
                fullWidthPx = widthPx,
                density = density,
                hasPrevTarget = false,
                hasNextTarget = true,
            ),
        )

        // Deliberate 55dp (165px) brisk pull right at Chapter 1 Page 1 -> PREV (boundary banner)
        assertEquals(
            NovelDragCommitResult.PREV,
            resolveNovelDragCommit(
                rawDragXPx = 165f,
                velocityXPxPerSec = 1700f,
                fullWidthPx = widthPx,
                density = density,
                hasPrevTarget = false,
                hasNextTarget = true,
            ),
        )

        // Deliberate slow drag past 18% (195px+) at Chapter 1 Page 1 -> PREV
        assertEquals(
            NovelDragCommitResult.PREV,
            resolveNovelDragCommit(
                rawDragXPx = 210f,
                velocityXPxPerSec = 0f,
                fullWidthPx = widthPx,
                density = density,
                hasPrevTarget = false,
                hasNextTarget = true,
            ),
        )
    }

    @Test
    fun bannerControllerDeduplicatesBoundarySpamAndReplacesImmediately() {
        val controller = ReaderBannerController(boundaryCooldownMs = 1_200L)

        val first = controller.createMessage("已是第一章", ReaderBannerTone.BOUNDARY, nowMs = 1_000L)
        assertNotNull(first)
        assertEquals(1L, first!!.id)
        assertEquals(1_300L, first.durationMs)

        // Repeated trigger inside cooldown window is suppressed (no queue pile-up)
        assertNull(controller.createMessage("已是第一章", ReaderBannerTone.BOUNDARY, nowMs = 1_400L))
        assertNull(controller.createMessage("已是第一章", ReaderBannerTone.BOUNDARY, nowMs = 2_199L))

        // Neutral action message bypasses boundary cooldown and gets a fresh monotonic ID
        val copyNotice = controller.createMessage("已复制 12 字", ReaderBannerTone.NEUTRAL, nowMs = 1_500L)
        assertNotNull(copyNotice)
        assertEquals(2L, copyNotice!!.id)
        assertEquals(1_600L, copyNotice.durationMs)

        // Boundary notice allowed again once cooldown expires
        val afterCooldown = controller.createMessage("已是第一章", ReaderBannerTone.BOUNDARY, nowMs = 2_200L)
        assertNotNull(afterCooldown)
        assertEquals(3L, afterCooldown!!.id)

        // Different boundary message immediately passes through
        val latestEnd = controller.createMessage("已读到最新一章", ReaderBannerTone.BOUNDARY, nowMs = 2_300L)
        assertNotNull(latestEnd)
        assertEquals(4L, latestEnd!!.id)

        // Error gets longer visibility and blank messages are dropped
        val err = controller.createMessage("网络请求失败", ReaderBannerTone.ERROR, nowMs = 2_400L)
        assertNotNull(err)
        assertEquals(2_400L, err!!.durationMs)
        assertNull(controller.createMessage("   ", ReaderBannerTone.NEUTRAL, nowMs = 2_500L))
    }

    @Test
    fun coverDropShadowIsStrictlyBoundedToExposedStripAndFadesAtEdges() {
        val stageWidth = 1080f
        val density = 3f

        // Mid-turn seam: strictly 14dp wide starting at seamX, never covering [0, seamX)
        val midLight = computeCoverDropShadow(seamXPx = 540f, stageWidthPx = stageWidth, density = density, isDark = false)
        assertNotNull(midLight)
        assertEquals(540f, midLight!!.leftPx, 0.01f)
        assertEquals(42f, midLight.widthPx, 0.01f)
        assertTrue(midLight.leftPx + midLight.widthPx <= stageWidth)
        assertEquals(0.16f, midLight.startAlpha, 0.001f)
        assertEquals(0f, midLight.endAlpha, 0.0001f)

        val midDark = computeCoverDropShadow(seamXPx = 540f, stageWidthPx = stageWidth, density = density, isDark = true)
        assertNotNull(midDark)
        assertEquals(0.30f, midDark!!.startAlpha, 0.001f)

        // Near right edge (progress > 0.92): width clips to remaining exposed strip and alpha fades smoothly
        val nearRight = computeCoverDropShadow(seamXPx = 1060f, stageWidthPx = stageWidth, density = density, isDark = false)
        assertNotNull(nearRight)
        assertEquals(1060f, nearRight!!.leftPx, 0.01f)
        assertEquals(20f, nearRight.widthPx, 0.01f)
        assertTrue("Shadow alpha must fade smoothly near viewport edge", nearRight.startAlpha < 0.16f)

        // Near left edge (progress < 0.08): alpha fades smoothly
        val nearLeft = computeCoverDropShadow(seamXPx = 27f, stageWidthPx = stageWidth, density = density, isDark = false)
        assertNotNull(nearLeft)
        assertTrue("Shadow alpha must fade smoothly near left viewport edge", nearLeft!!.startAlpha < 0.16f)

        // At viewport boundaries or non-finite inputs: no shadow drawn
        assertNull(computeCoverDropShadow(seamXPx = 0f, stageWidthPx = stageWidth, density = density, isDark = false))
        assertNull(computeCoverDropShadow(seamXPx = stageWidth, stageWidthPx = stageWidth, density = density, isDark = false))
        assertNull(computeCoverDropShadow(seamXPx = -10f, stageWidthPx = stageWidth, density = density, isDark = false))
        assertNull(computeCoverDropShadow(seamXPx = Float.NaN, stageWidthPx = stageWidth, density = density, isDark = false))
    }

    @Test
    fun instantDragTriggerMatchesCommitThresholdsAndBoundaryProtection() {
        val widthPx = 1080f
        val density = 3f

        // Mid-drag crossing 10% (108px) flips immediately even before lift (zero velocity)
        assertEquals(
            NovelDragCommitResult.NEXT,
            resolveInstantDragTrigger(
                rawDragXPx = -112f,
                velocityXPxPerSec = 0f,
                fullWidthPx = widthPx,
                density = density,
                hasPrevTarget = true,
                hasNextTarget = true,
            ),
        )

        // Brisk 12dp (36px) flick triggers immediately mid-drag
        assertEquals(
            NovelDragCommitResult.PREV,
            resolveInstantDragTrigger(
                rawDragXPx = 38f,
                velocityXPxPerSec = 1050f,
                fullWidthPx = widthPx,
                density = density,
                hasPrevTarget = true,
                hasNextTarget = true,
            ),
        )

        // Dead boundary still rejects tiny pulls so instant drag won't spam boundary banners
        assertEquals(
            NovelDragCommitResult.NONE,
            resolveInstantDragTrigger(
                rawDragXPx = 75f,
                velocityXPxPerSec = 1400f,
                fullWidthPx = widthPx,
                density = density,
                hasPrevTarget = false,
                hasNextTarget = true,
            ),
        )
    }

    @Test
    fun flipSpringPhysicsEnforcesNoOvershootAndRespectsMotionIntensity() {
        assertNull(computeFlipSpringStiffness(isCancelOrSnapBack = false, intensity = MotionIntensity.REDUCED))
        val fullTurn = computeFlipSpringStiffness(isCancelOrSnapBack = false, intensity = MotionIntensity.FULL)!!
        val fullCancel = computeFlipSpringStiffness(isCancelOrSnapBack = true, intensity = MotionIntensity.FULL)!!
        val calmTurn = computeFlipSpringStiffness(isCancelOrSnapBack = false, intensity = MotionIntensity.CALM)!!
        assertTrue(fullTurn > calmTurn)
        assertTrue(fullCancel > fullTurn)

        // Opposing release velocity is dropped so the page never kicks backward before turning
        assertEquals(
            0f,
            clampFlipInitialVelocity(
                rawVelocityPxPerSec = 900f,
                startOffsetX = -150f,
                targetOffsetX = -1080f,
                stageWidthPx = 1080f,
            ),
            0.001f,
        )

        // Same-direction flick velocity is preserved and extreme spikes are bounded
        assertEquals(
            -1800f,
            clampFlipInitialVelocity(
                rawVelocityPxPerSec = -1800f,
                startOffsetX = -150f,
                targetOffsetX = -1080f,
                stageWidthPx = 1080f,
            ),
            0.001f,
        )
        assertEquals(
            -6480f,
            clampFlipInitialVelocity(
                rawVelocityPxPerSec = -50_000f,
                startOffsetX = -150f,
                targetOffsetX = -1080f,
                stageWidthPx = 1080f,
            ),
            0.001f,
        )

        // Offset bounds strictly clamp any overshoot beyond start or target
        assertEquals(-1080f, clampFlipOffsetToBounds(-1140f, startOffsetX = -100f, targetOffsetX = -1080f), 0.001f)
        assertEquals(-100f, clampFlipOffsetToBounds(40f, startOffsetX = -100f, targetOffsetX = -1080f), 0.001f)
    }
}
