package net.igng.ink.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderGestureAndBannerPhysicsTest {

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
}
