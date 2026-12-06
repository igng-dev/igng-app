package net.igng.ink.feature.reader

import androidx.compose.runtime.Immutable
import net.igng.core.model.MotionIntensity
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Outcome of releasing a locked horizontal page-turn drag on the paginated novel stage.
 */
internal enum class NovelDragCommitResult {
    NONE,
    NEXT,
    PREV,
}

internal enum class NovelTapRegion { PREVIOUS, MENU, NEXT }

internal fun novelTapRegion(x: Float, y: Float, leftHand: Boolean): NovelTapRegion = when {
    leftHand && x < 0.33f && y > 0.55f -> NovelTapRegion.NEXT
    x < 0.30f -> NovelTapRegion.PREVIOUS
    x > 0.70f -> NovelTapRegion.NEXT
    else -> NovelTapRegion.MENU
}

internal fun isNovelTap(
    maxDisplacementPx: Float,
    touchSlopPx: Float,
    durationMs: Long,
    longPress: Boolean,
    dragDecision: NovelDragCommitResult = NovelDragCommitResult.NONE,
): Boolean = !longPress && dragDecision == NovelDragCommitResult.NONE &&
    (maxDisplacementPx <= touchSlopPx ||
        (durationMs <= 200 && maxDisplacementPx <= touchSlopPx * 1.5f))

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

/**
 * Evaluates whether an in-progress horizontal drag in `INSTANT` flip mode has crossed the
 * intentional turn threshold so the page flips immediately mid-gesture instead of stalling until
 * finger-up. Shares the same density-scaled thresholds and dead-boundary protection as
 * [resolveNovelDragCommit].
 */
internal fun resolveInstantDragTrigger(
    rawDragXPx: Float,
    velocityXPxPerSec: Float,
    fullWidthPx: Float,
    density: Float,
    hasPrevTarget: Boolean,
    hasNextTarget: Boolean,
): NovelDragCommitResult = resolveNovelDragCommit(
    rawDragXPx = rawDragXPx,
    velocityXPxPerSec = velocityXPxPerSec,
    fullWidthPx = fullWidthPx,
    density = density,
    hasPrevTarget = hasPrevTarget,
    hasNextTarget = hasNextTarget,
)

/**
 * Strictly bounded horizontal shadow strip rendered along a page-turn seam.
 *
 * Drawing with explicit `topLeft = Offset(leftPx, 0f)` and `size = Size(widthPx, height)` prevents
 * Compose `Brush.horizontalGradient`'s default `TileMode.Clamp` from flooding the rest of the page
 * with the leading edge shadow color.
 */
@Immutable
internal data class NovelPageEdgeShadow(
    val leftPx: Float,
    val widthPx: Float,
    val startAlpha: Float,
    val endAlpha: Float,
)

private const val COVER_SHADOW_WIDTH_DP = 14f
private const val SHADOW_EDGE_FADE_FRACTION = 0.08f
private const val SHADOW_MIN_WIDTH_PX = 0.5f
private const val SHADOW_MIN_ALPHA = 0.002f

/**
 * Computes the cast drop-shadow strip painted onto the **stationary underlying page** immediately
 * to the right of the moving top page's right edge (`seamXPx`).
 *
 * Returns `null` near the left/right viewport edges so the shadow smoothly fades in/out without
 * hard pops and never covers the reading body of the moving top page.
 */
internal fun computeCoverDropShadow(
    seamXPx: Float,
    stageWidthPx: Float,
    density: Float,
    isDark: Boolean,
): NovelPageEdgeShadow? {
    if (!seamXPx.isFinite() || !stageWidthPx.isFinite() || stageWidthPx <= 1f) return null
    if (seamXPx <= SHADOW_MIN_WIDTH_PX || seamXPx >= stageWidthPx - SHADOW_MIN_WIDTH_PX) return null
    val progress = (seamXPx / stageWidthPx).coerceIn(0f, 1f)
    val edgeEnvelope = minOf(
        progress / SHADOW_EDGE_FADE_FRACTION,
        (1f - progress) / SHADOW_EDGE_FADE_FRACTION,
    ).coerceIn(0f, 1f)
    val safeDensity = density.takeIf { it.isFinite() && it > 0.1f } ?: 1f
    val widthPx = minOf(COVER_SHADOW_WIDTH_DP * safeDensity, (stageWidthPx - seamXPx).coerceAtLeast(0f))
    val maxAlpha = if (isDark) 0.30f else 0.16f
    val startAlpha = maxAlpha * edgeEnvelope
    if (widthPx <= SHADOW_MIN_WIDTH_PX || startAlpha <= SHADOW_MIN_ALPHA) return null
    return NovelPageEdgeShadow(
        leftPx = seamXPx,
        widthPx = widthPx,
        startAlpha = startAlpha,
        endAlpha = 0f,
    )
}

/**
 * Critically-damped (`dampingRatio = 1f`) spring stiffness for physics-driven page turns.
 *
 * Returns `null` for [MotionIntensity.REDUCED] so callers snap immediately instead of animating.
 */
internal fun computeFlipSpringStiffness(
    isCancelOrSnapBack: Boolean,
    intensity: MotionIntensity,
): Float? = when (intensity) {
    MotionIntensity.REDUCED -> null
    MotionIntensity.CALM -> if (isCancelOrSnapBack) 1_500f else 1_200f
    MotionIntensity.FULL -> if (isCancelOrSnapBack) 2_000f else 1_600f
}

/**
 * Sanitizes and clamps a gesture release velocity for a critically-damped page-turn spring:
 * - Drops velocity opposing the target travel direction (prevents visible kick-back on release).
 * - Caps magnitude relative to viewport width so noisy tracker spikes remain physically stable.
 */
internal fun clampFlipInitialVelocity(
    rawVelocityPxPerSec: Float,
    startOffsetX: Float,
    targetOffsetX: Float,
    stageWidthPx: Float,
): Float {
    val delta = targetOffsetX - startOffsetX
    if (!rawVelocityPxPerSec.isFinite() || !delta.isFinite() || abs(delta) <= 0.5f) return 0f
    if (rawVelocityPxPerSec * delta <= 0f) return 0f
    val safeWidth = stageWidthPx.takeIf { it.isFinite() && it > 1f } ?: 1080f
    val maxSpeed = max(safeWidth * 6f, 2_400f)
    return rawVelocityPxPerSec.coerceIn(-maxSpeed, maxSpeed)
}

/**
 * Keeps rendered page-turn offset strictly inside `[min(start, target), max(start, target)]`
 * so critically-damped or high-velocity springs never overshoot past page bounds.
 */
internal fun clampFlipOffsetToBounds(
    valuePx: Float,
    startOffsetX: Float,
    targetOffsetX: Float,
): Float {
    val low = min(startOffsetX, targetOffsetX)
    val high = max(startOffsetX, targetOffsetX)
    return valuePx.coerceIn(low, high)
}

internal fun computeFlipVisibilityThresholdPx(stageWidthPx: Float): Float {
    val safeWidth = stageWidthPx.takeIf { it.isFinite() && it > 1f } ?: 1080f
    return max(1.5f, safeWidth * 0.002f)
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
