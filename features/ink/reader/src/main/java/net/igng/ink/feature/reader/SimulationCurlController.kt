package net.igng.ink.feature.reader

import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Computes the virtual corner X coordinate past the left spine where both the 3D cylinder roll
 * and its trailing drop shadow have completely exited `[0, W]`, guaranteeing a pop-free handoff.
 */
internal fun curlExitTouchX(width: Float): Float {
    val w = width.coerceAtLeast(1f)
    val rEnd = computeCylinderRadius(feedLength = w, width = w, progress = 1f)
    val maxExitAxis = rEnd * 3.2f + 40f
    return -w - 2f * maxExitAxis - 4f
}

/** Computes the fold-axis X coordinate past the left spine where a middle-band roll fully exits. */
internal fun curlExitFoldX(width: Float): Float {
    val w = width.coerceAtLeast(1f)
    val rEnd = computeCylinderRadius(feedLength = w, width = w, progress = 1f)
    val maxExitAxis = rEnd * 3.2f + 40f
    return -maxExitAxis - 2f
}

/**
 * Immutable 2D paper-turn trajectory evaluated over normalized time `t in [0f, 1f]`.
 *
 * Supports both corner-anchored 360° quadratic Bézier arcs (`TOP_CORNER` / `BOTTOM_CORNER`)
 * and smooth middle-band rolling arcs (`MIDDLE_ROLL`).
 */
@Immutable
internal data class SimulationArcTrajectory(
    val width: Float,
    val height: Float,
    val anchorZone: CurlAnchorZone,
    val durationMs: Int,
    val useSettleEase: Boolean,
    val allowExitLeft: Boolean,
    val startPoint: CurlPoint,
    val controlPoint: CurlPoint,
    val endPoint: CurlPoint,
    val startFoldX: Float = 0f,
    val endFoldX: Float = 0f,
    val startDriftY: Float = 0f,
    val midDriftY: Float = 0f,
    val endDriftY: Float = 0f,
) {
    fun evaluate(rawT: Float): SimulationCurlGeometry {
        val eased = if (useSettleEase) paperSettleEase(rawT) else paperTurnEase(rawT)
        val u = eased.coerceIn(0f, 1f)
        val oneMinus = 1f - u

        return if (anchorZone == CurlAnchorZone.MIDDLE_ROLL) {
            val foldX = lerpFloat(startFoldX, endFoldX, u)
            val drift = oneMinus * oneMinus * startDriftY +
                2f * oneMinus * u * midDriftY +
                u * u * endDriftY
            computeMiddleRollGeometry(
                foldX = foldX,
                verticalDriftPx = drift,
                width = width,
                height = height,
                allowExitLeft = allowExitLeft,
            )
        } else {
            val x = oneMinus * oneMinus * startPoint.x +
                2f * oneMinus * u * controlPoint.x +
                u * u * endPoint.x
            val y = oneMinus * oneMinus * startPoint.y +
                2f * oneMinus * u * controlPoint.y +
                u * u * endPoint.y
            computeCornerCurlGeometry(
                rawTouchX = x,
                rawTouchY = y,
                width = width,
                height = height,
                anchorZone = anchorZone,
                allowExitLeft = allowExitLeft,
            )
        }
    }
}

/**
 * Plans an automatic page-curl arc for tap-zone clicks, left-hand bottom-left forward taps,
 * and volume-key turns.
 *
 * Follows the tap's vertical height (softly clamped to `[0.20, 0.82]` of stage height):
 * - Upper taps lift gracefully from the top-right corner.
 * - Middle taps roll smoothly across the center with subtle directional tilt.
 * - Lower taps (and volume keys, defaulting to `0.74`) sweep naturally from the bottom-right.
 */
internal fun planAutoTurnArc(
    direction: Int,
    tapYFraction: Float?,
    width: Float,
    height: Float,
    reducedMotion: Boolean = false,
): SimulationArcTrajectory {
    val w = width.coerceAtLeast(1f)
    val h = height.coerceAtLeast(1f)
    val clampedRy = (tapYFraction ?: 0.74f).coerceIn(0.20f, 0.82f)
    val zone = resolveAnchorZone(clampedRy * h, h)
    val durationMs = if (reducedMotion) 140 else 310

    return if (direction >= 0) {
        // Forward turn: current page peels from right edge to off-spine left.
        when (zone) {
            CurlAnchorZone.TOP_CORNER -> {
                val ctrlY = (h * (clampedRy + 0.11f).coerceIn(0.20f, 0.44f))
                SimulationArcTrajectory(
                    width = w,
                    height = h,
                    anchorZone = CurlAnchorZone.TOP_CORNER,
                    durationMs = durationMs,
                    useSettleEase = false,
                    allowExitLeft = true,
                    startPoint = CurlPoint(w - 2f, 2f),
                    controlPoint = CurlPoint(w * 0.14f, ctrlY),
                    endPoint = CurlPoint(curlExitTouchX(w), 2f),
                )
            }
            CurlAnchorZone.BOTTOM_CORNER -> {
                val ctrlY = (h * (clampedRy - 0.12f).coerceIn(0.54f, 0.80f))
                SimulationArcTrajectory(
                    width = w,
                    height = h,
                    anchorZone = CurlAnchorZone.BOTTOM_CORNER,
                    durationMs = durationMs,
                    useSettleEase = false,
                    allowExitLeft = true,
                    startPoint = CurlPoint(w - 2f, h - 2f),
                    controlPoint = CurlPoint(w * 0.14f, ctrlY),
                    endPoint = CurlPoint(curlExitTouchX(w), h - 2f),
                )
            }
            CurlAnchorZone.MIDDLE_ROLL -> {
                // Slight natural tilt biased toward whichever vertical half the user tapped.
                val midDrift = -(clampedRy - 0.50f) * h * 0.48f
                SimulationArcTrajectory(
                    width = w,
                    height = h,
                    anchorZone = CurlAnchorZone.MIDDLE_ROLL,
                    durationMs = durationMs,
                    useSettleEase = false,
                    allowExitLeft = true,
                    startPoint = CurlPoint(w, h * 0.5f),
                    controlPoint = CurlPoint(w * 0.5f, h * 0.5f),
                    endPoint = CurlPoint(curlExitTouchX(w), h * 0.5f),
                    startFoldX = w - 2f,
                    endFoldX = curlExitFoldX(w),
                    startDriftY = 0f,
                    midDriftY = midDrift,
                    endDriftY = 0f,
                )
            }
        }
    } else {
        // Backward turn: previous page smoothly unfolds from the left spine to lie flat.
        when (zone) {
            CurlAnchorZone.TOP_CORNER -> {
                val ctrlY = (h * (clampedRy + 0.10f).coerceIn(0.20f, 0.42f))
                SimulationArcTrajectory(
                    width = w,
                    height = h,
                    anchorZone = CurlAnchorZone.TOP_CORNER,
                    durationMs = durationMs,
                    useSettleEase = false,
                    allowExitLeft = true,
                    startPoint = CurlPoint(curlExitTouchX(w), 2f),
                    controlPoint = CurlPoint(w * 0.22f, ctrlY),
                    endPoint = CurlPoint(w, 1f),
                )
            }
            CurlAnchorZone.BOTTOM_CORNER -> {
                val ctrlY = (h * (clampedRy - 0.10f).coerceIn(0.56f, 0.80f))
                SimulationArcTrajectory(
                    width = w,
                    height = h,
                    anchorZone = CurlAnchorZone.BOTTOM_CORNER,
                    durationMs = durationMs,
                    useSettleEase = false,
                    allowExitLeft = true,
                    startPoint = CurlPoint(curlExitTouchX(w), h - 2f),
                    controlPoint = CurlPoint(w * 0.22f, ctrlY),
                    endPoint = CurlPoint(w, h - 1f),
                )
            }
            CurlAnchorZone.MIDDLE_ROLL -> {
                val midDrift = -(clampedRy - 0.50f) * h * 0.45f
                SimulationArcTrajectory(
                    width = w,
                    height = h,
                    anchorZone = CurlAnchorZone.MIDDLE_ROLL,
                    durationMs = durationMs,
                    useSettleEase = false,
                    allowExitLeft = true,
                    startPoint = CurlPoint(curlExitTouchX(w), h * 0.5f),
                    controlPoint = CurlPoint(w * 0.5f, h * 0.5f),
                    endPoint = CurlPoint(w, h * 0.5f),
                    startFoldX = curlExitFoldX(w),
                    endFoldX = w,
                    startDriftY = 0f,
                    midDriftY = midDrift,
                    endDriftY = 0f,
                )
            }
        }
    }
}

/**
 * Plans a continuous velocity-aware release arc starting from the exact [currentGeometry] frame
 * when the user lifts their finger after a manual 2D drag.
 *
 * - `commit == true, direction > 0`: finishes peeling the current page off the left spine (`progress -> 1`).
 * - `commit == false, direction > 0`: cancels forward drag, laying current page back flat (`progress -> 0`).
 * - `commit == true, direction < 0`: finishes unfolding the previous page flat (`progress -> 0`).
 * - `commit == false, direction < 0`: cancels backward drag, rolling previous page off left (`progress -> 1`).
 */
internal fun planReleaseArc(
    currentGeometry: SimulationCurlGeometry,
    direction: Int,
    commit: Boolean,
    velocityXPxPerSec: Float,
    velocityYPxPerSec: Float,
    density: Float,
    lastVerticalDriftPx: Float = 0f,
    reducedMotion: Boolean = false,
): SimulationArcTrajectory {
    val w = currentGeometry.width.coerceAtLeast(1f)
    val h = currentGeometry.height.coerceAtLeast(1f)
    val safeDensity = density.coerceAtLeast(1f)
    val zone = currentGeometry.anchorZone

    // Determine whether the top curling sheet is exiting off the left spine or laying back flat.
    val targetExitLeft = (direction > 0 && commit) || (direction < 0 && !commit)
    val targetProgress = if (targetExitLeft) 1f else 0f
    val remaining = abs(targetProgress - currentGeometry.progress).coerceIn(0.05f, 1f)

    // Speed along the intended release travel direction reduces settle duration for brisk flicks.
    val directionalSpeedDp = if (targetExitLeft) {
        (-velocityXPxPerSec / safeDensity).coerceAtLeast(0f)
    } else {
        (velocityXPxPerSec / safeDensity).coerceAtLeast(0f)
    }
    val speedFactor = (1f - (directionalSpeedDp / 1_600f).coerceIn(0f, 0.36f))
    val baseDurationMs = if (commit) {
        (165f + 135f * remaining) * speedFactor
    } else {
        (140f + 95f * remaining) * speedFactor
    }
    val durationMs = if (reducedMotion) {
        (baseDurationMs * 0.5f).roundToInt().coerceIn(85, 145)
    } else {
        baseDurationMs.roundToInt().coerceIn(140, 300)
    }

    if (zone == CurlAnchorZone.MIDDLE_ROLL) {
        val startFoldX = currentGeometry.axisPoint.x
        val endFoldX = if (targetExitLeft) curlExitFoldX(w) else w
        val clampedVyBoost = (velocityYPxPerSec * 0.045f).coerceIn(-h * 0.14f, h * 0.14f)
        val midDrift = (lastVerticalDriftPx * 0.55f + clampedVyBoost).coerceIn(-h * 0.35f, h * 0.35f)
        return SimulationArcTrajectory(
            width = w,
            height = h,
            anchorZone = CurlAnchorZone.MIDDLE_ROLL,
            durationMs = durationMs,
            useSettleEase = !commit,
            allowExitLeft = targetExitLeft || currentGeometry.progress > 0.85f,
            startPoint = currentGeometry.touch,
            controlPoint = currentGeometry.touch,
            endPoint = if (targetExitLeft) CurlPoint(curlExitTouchX(w), h * 0.5f) else CurlPoint(w, h * 0.5f),
            startFoldX = startFoldX,
            endFoldX = endFoldX,
            startDriftY = lastVerticalDriftPx,
            midDriftY = midDrift,
            endDriftY = 0f,
        )
    }

    val fy = if (zone == CurlAnchorZone.TOP_CORNER) 0f else h
    val startPt = currentGeometry.touch
    val endPt = if (targetExitLeft) {
        CurlPoint(curlExitTouchX(w), if (fy == 0f) 2f else h - 2f)
    } else {
        CurlPoint(w, if (fy == 0f) 1f else h - 1f)
    }

    // Soft momentum carry on Y so a brisk diagonal flick sweeps gracefully instead of kinking.
    val impulseY = (velocityYPxPerSec * 0.05f).coerceIn(-h * 0.16f, h * 0.16f)
    val midX = lerpFloat(startPt.x, endPt.x, 0.45f)
    val rawMidY = lerpFloat(startPt.y, endPt.y, 0.38f) + impulseY
    val minArchLift = if (commit && remaining > 0.35f) h * 0.07f else 0f
    val archedY = if (zone == CurlAnchorZone.TOP_CORNER) {
        rawMidY.coerceAtLeast(minArchLift).coerceIn(2f, h * 0.72f)
    } else {
        rawMidY.coerceAtMost(h - minArchLift).coerceIn(h * 0.28f, h - 2f)
    }

    return SimulationArcTrajectory(
        width = w,
        height = h,
        anchorZone = zone,
        durationMs = durationMs,
        useSettleEase = !commit,
        allowExitLeft = targetExitLeft || startPt.x < -w * 0.9f,
        startPoint = startPt,
        controlPoint = CurlPoint(midX, archedY),
        endPoint = endPt,
    )
}

/**
 * Plans the smooth rollback arc when a settled cross-chapter preview turn fails to load or is
 * cancelled (e.g., network error, back press, or opposite-side tap).
 */
internal fun planCrossChapterRevertArc(
    direction: Int,
    anchorZone: CurlAnchorZone,
    width: Float,
    height: Float,
    reducedMotion: Boolean = false,
): SimulationArcTrajectory {
    val w = width.coerceAtLeast(1f)
    val h = height.coerceAtLeast(1f)
    val durationMs = if (reducedMotion) 120 else 230
    // Reversing a settled forward turn (progress 1 -> 0) lays current page flat again;
    // reversing a settled backward turn (progress 0 -> 1) rolls previous page back off left.
    val reverseDirection = if (direction >= 0) -1 else +1
    val tapYHint = when (anchorZone) {
        CurlAnchorZone.TOP_CORNER -> 0.26f
        CurlAnchorZone.MIDDLE_ROLL -> 0.50f
        CurlAnchorZone.BOTTOM_CORNER -> 0.74f
    }
    return planAutoTurnArc(
        direction = reverseDirection,
        tapYFraction = tapYHint,
        width = w,
        height = h,
        reducedMotion = reducedMotion,
    ).copy(durationMs = durationMs, useSettleEase = true)
}
