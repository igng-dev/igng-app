package net.igng.ink.feature.reader

import androidx.compose.runtime.Immutable
import kotlin.math.abs

/**
 * Outcome of releasing a locked horizontal page-turn drag on the paginated novel stage.
 */
internal enum class NovelDragCommitResult {
    NONE,
    NEXT,
    PREV,
}

/**
 * Decides whether pointer displacement from touch-down should lock into a horizontal page-turn drag.
 *
 * Unlike a strict one-shot `|dx| > |dy| * 1.1` check on the first `touchSlop` crossing (which drops
 * natural one-handed thumb arcs), this accepts curved swipes up to ~57° off horizontal once the
 * horizontal component itself clears 85% of system `touchSlop`, while still rejecting mostly-vertical drags.
 */
internal fun shouldLockHorizontalDrag(
    dxPx: Float,
    dyPx: Float,
    touchSlopPx: Float,
): Boolean {
    val absX = abs(dxPx)
    val absY = abs(dyPx)
    val minHorizontalPx = (touchSlopPx * 0.85f).coerceAtLeast(1f)
    return absX >= minHorizontalPx && absX >= absY * 0.65f
}

/**
 * Wider directional lock for 360° SIMULATION page curls: grabbing a bottom-right or top-right
 * corner on a tall 20:9 phone and peeling diagonally toward the opposite corner naturally runs
 * ~58°–65° off horizontal (`|dx| / |dy| ≈ 0.48–0.62`), while still rejecting mostly-vertical pulls.
 */
internal fun shouldLockSimulationCurlDrag(
    dxPx: Float,
    dyPx: Float,
    touchSlopPx: Float,
): Boolean {
    val absX = abs(dxPx)
    val absY = abs(dyPx)
    val minHorizontalPx = (touchSlopPx * 0.85f).coerceAtLeast(1f)
    return absX >= minHorizontalPx && absX >= absY * 0.45f
}

/**
 * Maps raw horizontal drag displacement into the rendered page offset:
 * - 1:1 direct tracking when another page or adjacent chapter exists in that direction.
 * - Soft rubber-band resistance (capped at ~28dp) when pulling past the very first or very last page,
 *   providing clear tactile feedback instead of appearing frozen.
 */
internal fun computeVisualDragOffsetPx(
    rawDragXPx: Float,
    fullWidthPx: Float,
    density: Float,
    hasTargetInDirection: Boolean,
): Float {
    val safeWidth = fullWidthPx.coerceAtLeast(1f)
    if (hasTargetInDirection) {
        return rawDragXPx.coerceIn(-safeWidth, safeWidth)
    }
    val safeDensity = density.coerceAtLeast(1f)
    val maxPullPx = minOf(28f * safeDensity, safeWidth * 0.16f)
    val damped = (abs(rawDragXPx) * 0.22f).coerceAtMost(maxPullPx)
    return if (rawDragXPx < 0f) -damped else damped
}

// A normal page/chapter turn commits at ~10% of the stage width (48dp cap) or a short 12dp flick
// faster than 300dp/s. These used to be 15% / 72dp and 20dp / 360dp/s, which forced a long drag
// before the page would commit and made one-handed reading feel heavy.
private const val TURN_DISTANCE_FRACTION = 0.10f
private const val TURN_DISTANCE_MAX_DP = 48f
private const val TURN_FLICK_MIN_DRAG_DP = 12f
private const val TURN_FLICK_MIN_VELOCITY_DP_PER_S = 300f

// Dead boundaries (first page of the work / last page of the last chapter) keep the stricter
// thresholds so a micro-nudge cannot spam the "already at the first/last chapter" banners.
private const val BOUNDARY_DISTANCE_FRACTION = 0.18f
private const val BOUNDARY_DISTANCE_MAX_DP = 84f
private const val BOUNDARY_FLICK_MIN_DRAG_DP = 48f
private const val BOUNDARY_FLICK_MIN_VELOCITY_DP_PER_S = 520f

/**
 * Resolves whether a completed horizontal drag commits a page/chapter turn or snaps back.
 *
 * All distance and velocity thresholds are density-scaled (`dp` / `dp/s`) so flicks feel consistent
 * across 2x–4x screens, and pulling past a dead boundary (Chapter 1 Page 1 or last page of last chapter)
 * requires an intentional pull rather than a tiny micro-nudge to avoid spamming boundary banners.
 */
internal fun resolveNovelDragCommit(
    rawDragXPx: Float,
    velocityXPxPerSec: Float,
    fullWidthPx: Float,
    density: Float,
    hasPrevTarget: Boolean,
    hasNextTarget: Boolean,
): NovelDragCommitResult {
    val safeWidth = fullWidthPx.coerceAtLeast(1f)
    val safeDensity = density.coerceAtLeast(1f)

    if (rawDragXPx < 0f) {
        val distancePx = -rawDragXPx
        val sameDirectionFlick = velocityXPxPerSec < 0f
        val speed = -velocityXPxPerSec
        return if (hasNextTarget) {
            val distanceThreshold = minOf(safeWidth * TURN_DISTANCE_FRACTION, TURN_DISTANCE_MAX_DP * safeDensity)
            val flickMinDrag = TURN_FLICK_MIN_DRAG_DP * safeDensity
            val flickMinVelocity = TURN_FLICK_MIN_VELOCITY_DP_PER_S * safeDensity
            if (distancePx >= distanceThreshold || (sameDirectionFlick && distancePx >= flickMinDrag && speed >= flickMinVelocity)) {
                NovelDragCommitResult.NEXT
            } else {
                NovelDragCommitResult.NONE
            }
        } else {
            val boundaryDistanceThreshold = minOf(safeWidth * BOUNDARY_DISTANCE_FRACTION, BOUNDARY_DISTANCE_MAX_DP * safeDensity)
            val boundaryFlickMinDrag = BOUNDARY_FLICK_MIN_DRAG_DP * safeDensity
            val boundaryFlickMinVelocity = BOUNDARY_FLICK_MIN_VELOCITY_DP_PER_S * safeDensity
            if (distancePx >= boundaryDistanceThreshold ||
                (sameDirectionFlick && distancePx >= boundaryFlickMinDrag && speed >= boundaryFlickMinVelocity)
            ) {
                NovelDragCommitResult.NEXT
            } else {
                NovelDragCommitResult.NONE
            }
        }
    }

    if (rawDragXPx > 0f) {
        val distancePx = rawDragXPx
        val sameDirectionFlick = velocityXPxPerSec > 0f
        val speed = velocityXPxPerSec
        return if (hasPrevTarget) {
            val distanceThreshold = minOf(safeWidth * TURN_DISTANCE_FRACTION, TURN_DISTANCE_MAX_DP * safeDensity)
            val flickMinDrag = TURN_FLICK_MIN_DRAG_DP * safeDensity
            val flickMinVelocity = TURN_FLICK_MIN_VELOCITY_DP_PER_S * safeDensity
            if (distancePx >= distanceThreshold || (sameDirectionFlick && distancePx >= flickMinDrag && speed >= flickMinVelocity)) {
                NovelDragCommitResult.PREV
            } else {
                NovelDragCommitResult.NONE
            }
        } else {
            val boundaryDistanceThreshold = minOf(safeWidth * BOUNDARY_DISTANCE_FRACTION, BOUNDARY_DISTANCE_MAX_DP * safeDensity)
            val boundaryFlickMinDrag = BOUNDARY_FLICK_MIN_DRAG_DP * safeDensity
            val boundaryFlickMinVelocity = BOUNDARY_FLICK_MIN_VELOCITY_DP_PER_S * safeDensity
            if (distancePx >= boundaryDistanceThreshold ||
                (sameDirectionFlick && distancePx >= boundaryFlickMinDrag && speed >= boundaryFlickMinVelocity)
            ) {
                NovelDragCommitResult.PREV
            } else {
                NovelDragCommitResult.NONE
            }
        }
    }

    return NovelDragCommitResult.NONE
}

internal enum class ReaderBannerTone {
    NEUTRAL,
    BOUNDARY,
    ERROR,
}

@Immutable
internal data class ReaderBannerMessage(
    val id: Long,
    val text: String,
    val tone: ReaderBannerTone = ReaderBannerTone.NEUTRAL,
    val durationMs: Long = 1_600L,
)

/**
 * Throttles repeated reader boundary notices (e.g. "已是第一章") and assigns monotonic IDs
 * so newer banners always replace the active banner immediately instead of queueing in a FIFO backlog.
 */
internal class ReaderBannerController(
    private val boundaryCooldownMs: Long = 1_200L,
) {
    private var nextId: Long = 1L
    private var lastBoundaryText: String? = null
    private var lastBoundaryAtMs: Long = Long.MIN_VALUE

    fun createMessage(
        text: String,
        tone: ReaderBannerTone = ReaderBannerTone.NEUTRAL,
        nowMs: Long = System.currentTimeMillis(),
    ): ReaderBannerMessage? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        if (tone == ReaderBannerTone.BOUNDARY) {
            if (clean == lastBoundaryText &&
                lastBoundaryAtMs != Long.MIN_VALUE &&
                (nowMs - lastBoundaryAtMs) < boundaryCooldownMs
            ) {
                return null
            }
            lastBoundaryText = clean
            lastBoundaryAtMs = nowMs
        }
        val durationMs = when (tone) {
            ReaderBannerTone.BOUNDARY -> 1_300L
            ReaderBannerTone.NEUTRAL -> 1_600L
            ReaderBannerTone.ERROR -> 2_400L
        }
        return ReaderBannerMessage(
            id = nextId++,
            text = clean,
            tone = tone,
            durationMs = durationMs,
        )
    }
}
