package net.igng.ink.feature.reader

import androidx.compose.runtime.Immutable
import net.igng.ink.core.model.InkReaderThemeId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

private const val CURL_EPS = 1e-4f
private const val VERTICAL_NORMAL_Y_THRESHOLD = 0.025f
private const val TOP_ZONE_FRACTION = 0.34f
private const val BOTTOM_ZONE_FRACTION = 0.66f

/**
 * Vertical touch zone where a 360° simulation curl gesture begins.
 *
 * Locking the zone for the lifetime of a single gesture prevents sudden jumps when the user
 * sweeps a grabbed corner across the vertical midline, while allowing middle-band one-handed
 * thumb swipes to begin as a smooth vertical roll that tilts naturally with vertical drift.
 */
internal enum class CurlAnchorZone {
    TOP_CORNER,
    MIDDLE_ROLL,
    BOTTOM_CORNER,
}

/** Pure Kotlin 2D point so geometry calculations have zero Android runtime dependency. */
@Immutable
internal data class CurlPoint(
    val x: Float,
    val y: Float,
) {
    fun isFinite(): Boolean = x.isFinite() && y.isFinite()
}

/**
 * Theme-calibrated optical parameters for the curled paper back-face, cylinder ridge highlight,
 * and drop shadows across all six Ink reader themes (including dark mode).
 */
@Immutable
internal data class SimulationPaperStyle(
    val paperBackArgb: Long,
    val paperBackRed: Float,
    val paperBackGreen: Float,
    val paperBackBlue: Float,
    val bleedAlpha: Float,
    val highlightStrength: Float,
    val shadowStrength: Float,
    val endpaperArgb: Long,
    val isDark: Boolean,
)

internal fun resolveSimulationPaperStyle(theme: InkReaderThemeId): SimulationPaperStyle {
    val backArgb = when (theme) {
        InkReaderThemeId.SEPIA -> 0xFFE9DEC5L
        InkReaderThemeId.PAPER -> 0xFFEEEEEC
        InkReaderThemeId.WARM -> 0xFFDFCEAE
        InkReaderThemeId.GREEN -> 0xFFB8E2BE
        InkReaderThemeId.MIST -> 0xFFD9DFE5
        InkReaderThemeId.NIGHT -> 0xFF1B1F26
    }
    val endpaperArgb = when (theme) {
        InkReaderThemeId.SEPIA -> 0xFFE2D4B7L
        InkReaderThemeId.PAPER -> 0xFFE4E4E0L
        InkReaderThemeId.WARM -> 0xFFD4C09CL
        InkReaderThemeId.GREEN -> 0xFFAAD6B0L
        InkReaderThemeId.MIST -> 0xFFCCD3DBL
        InkReaderThemeId.NIGHT -> 0xFF0C0E12L
    }
    val (bleed, highlight, shadow) = when (theme) {
        InkReaderThemeId.SEPIA -> Triple(0.20f, 0.20f, 0.30f)
        InkReaderThemeId.PAPER -> Triple(0.18f, 0.22f, 0.26f)
        InkReaderThemeId.WARM -> Triple(0.20f, 0.19f, 0.31f)
        InkReaderThemeId.GREEN -> Triple(0.18f, 0.18f, 0.28f)
        InkReaderThemeId.MIST -> Triple(0.18f, 0.20f, 0.27f)
        InkReaderThemeId.NIGHT -> Triple(0.13f, 0.08f, 0.55f)
    }
    return SimulationPaperStyle(
        paperBackArgb = backArgb,
        paperBackRed = ((backArgb ushr 16) and 0xFFL) / 255f,
        paperBackGreen = ((backArgb ushr 8) and 0xFFL) / 255f,
        paperBackBlue = (backArgb and 0xFFL) / 255f,
        bleedAlpha = bleed,
        highlightStrength = highlight,
        shadowStrength = shadow,
        endpaperArgb = endpaperArgb,
        isDark = theme.isDark,
    )
}

/**
 * Exact 2D Householder reflection across a fold line (det = -1).
 * Maps `(x, y)` -> `(a*x + b*y + tx, c*x + d*y + ty)`.
 */
@Immutable
internal data class ReflectionMatrix2D(
    val a: Float,
    val b: Float,
    val c: Float,
    val d: Float,
    val tx: Float,
    val ty: Float,
) {
    fun map(point: CurlPoint): CurlPoint = CurlPoint(
        x = a * point.x + b * point.y + tx,
        y = c * point.x + d * point.y + ty,
    )

    fun determinant(): Float = a * d - b * c

    fun isFinite(): Boolean =
        a.isFinite() && b.isFinite() && c.isFinite() && d.isFinite() && tx.isFinite() && ty.isFinite()

    companion object {
        val Identity = ReflectionMatrix2D(1f, 0f, 0f, 1f, 0f, 0f)

        fun acrossLine(axisPoint: CurlPoint, unitNormal: CurlPoint): ReflectionMatrix2D {
            val nx = unitNormal.x
            val ny = unitNormal.y
            val dot = axisPoint.x * nx + axisPoint.y * ny
            val a = 1f - 2f * nx * nx
            val b = -2f * nx * ny
            val c = b
            val d = 1f - 2f * ny * ny
            val tx = 2f * dot * nx
            val ty = 2f * dot * ny
            return ReflectionMatrix2D(a, b, c, d, tx, ty)
        }
    }
}

/**
 * Complete single-frame geometry shared by both the API 33+ AGSL 3D cylinder renderer and the
 * API 26–32 hardware-accelerated dual-Bézier renderer.
 *
 * Conventions:
 * - `progress == 0f`: top page lies 100% flat covering the stage.
 * - `progress == 1f`: top page has completely curled past the left spine (`x = 0`), revealing 100%
 *   of the underneath page.
 * - Forward turn (`direction = +1`): top = current page, under = next page; `progress` goes `0 -> 1`.
 * - Backward turn (`direction = -1`): top = previous page, under = current page; `progress` goes `1 -> 0`.
 */
@Immutable
internal data class SimulationCurlGeometry(
    val isActive: Boolean,
    val isFullyTurnedOff: Boolean,
    val isVerticalRoll: Boolean,
    val width: Float,
    val height: Float,
    val progress: Float,
    val anchorZone: CurlAnchorZone,
    val corner: CurlPoint,
    val touch: CurlPoint,
    val axisPoint: CurlPoint,
    val normal: CurlPoint,
    val cylinderRadius: Float,
    val bezierStart1: CurlPoint,
    val bezierControl1: CurlPoint,
    val bezierVertex1: CurlPoint,
    val bezierEnd1: CurlPoint,
    val bezierStart2: CurlPoint,
    val bezierControl2: CurlPoint,
    val bezierVertex2: CurlPoint,
    val bezierEnd2: CurlPoint,
    val reflection: ReflectionMatrix2D,
) {
    fun allPointsFinite(): Boolean =
        progress.isFinite() &&
            cylinderRadius.isFinite() &&
            corner.isFinite() &&
            touch.isFinite() &&
            axisPoint.isFinite() &&
            normal.isFinite() &&
            bezierStart1.isFinite() &&
            bezierControl1.isFinite() &&
            bezierVertex1.isFinite() &&
            bezierEnd1.isFinite() &&
            bezierStart2.isFinite() &&
            bezierControl2.isFinite() &&
            bezierVertex2.isFinite() &&
            bezierEnd2.isFinite() &&
            reflection.isFinite()

    companion object {
        fun idle(width: Float, height: Float): SimulationCurlGeometry {
            val w = width.coerceAtLeast(1f)
            val h = height.coerceAtLeast(1f)
            val corner = CurlPoint(w, h)
            return SimulationCurlGeometry(
                isActive = false,
                isFullyTurnedOff = false,
                isVerticalRoll = true,
                width = w,
                height = h,
                progress = 0f,
                anchorZone = CurlAnchorZone.BOTTOM_CORNER,
                corner = corner,
                touch = corner,
                axisPoint = CurlPoint(w, h * 0.5f),
                normal = CurlPoint(1f, 0f),
                cylinderRadius = 4f,
                bezierStart1 = corner,
                bezierControl1 = corner,
                bezierVertex1 = corner,
                bezierEnd1 = corner,
                bezierStart2 = corner,
                bezierControl2 = corner,
                bezierVertex2 = corner,
                bezierEnd2 = corner,
                reflection = ReflectionMatrix2D.Identity,
            )
        }

        fun fullyTurnedOff(
            width: Float,
            height: Float,
            anchorZone: CurlAnchorZone = CurlAnchorZone.BOTTOM_CORNER,
        ): SimulationCurlGeometry {
            val w = width.coerceAtLeast(1f)
            val h = height.coerceAtLeast(1f)
            val fy = if (anchorZone == CurlAnchorZone.TOP_CORNER) 0f else h
            val rEnd = (w * 0.055f).coerceAtLeast(12f)
            val axisX = -(rEnd * 3.5f + 48f)
            val offPoint = CurlPoint(-w, fy)
            return SimulationCurlGeometry(
                isActive = true,
                isFullyTurnedOff = true,
                isVerticalRoll = true,
                width = w,
                height = h,
                progress = 1f,
                anchorZone = anchorZone,
                corner = CurlPoint(w, fy),
                touch = offPoint,
                axisPoint = CurlPoint(axisX, h * 0.5f),
                normal = CurlPoint(1f, 0f),
                cylinderRadius = rEnd,
                bezierStart1 = CurlPoint(0f, fy),
                bezierControl1 = CurlPoint(0f, fy),
                bezierVertex1 = CurlPoint(0f, fy),
                bezierEnd1 = CurlPoint(0f, fy),
                bezierStart2 = CurlPoint(0f, h - fy),
                bezierControl2 = CurlPoint(0f, h - fy),
                bezierVertex2 = CurlPoint(0f, h - fy),
                bezierEnd2 = CurlPoint(0f, h - fy),
                reflection = ReflectionMatrix2D.acrossLine(CurlPoint(axisX, h * 0.5f), CurlPoint(1f, 0f)),
            )
        }
    }
}

internal fun resolveAnchorZone(startY: Float, height: Float): CurlAnchorZone {
    val safeH = height.coerceAtLeast(1f)
    val ry = (startY / safeH).coerceIn(0f, 1f)
    return when {
        ry < TOP_ZONE_FRACTION -> CurlAnchorZone.TOP_CORNER
        ry > BOTTOM_ZONE_FRACTION -> CurlAnchorZone.BOTTOM_CORNER
        else -> CurlAnchorZone.MIDDLE_ROLL
    }
}

internal fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    if (abs(edge1 - edge0) < CURL_EPS) return if (x >= edge1) 1f else 0f
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * Paper inertia easing: crisp lift-off, supple mid-flight glide, cushioned settle.
 */
internal fun paperTurnEase(t: Float): Float {
    val u = t.coerceIn(0f, 1f)
    if (u <= 0f) return 0f
    if (u >= 1f) return 1f
    val inOutCubic = if (u < 0.5f) {
        4f * u * u * u
    } else {
        val k = -2f * u + 2f
        1f - (k * k * k) * 0.5f
    }
    val oneMinus = 1f - u
    val outQuart = 1f - oneMinus * oneMinus * oneMinus * oneMinus
    return 0.36f * inOutCubic + 0.64f * outQuart
}

/**
 * Soft deceleration easing for release cancel / rubber-band settle.
 */
internal fun paperSettleEase(t: Float): Float {
    val u = t.coerceIn(0f, 1f)
    val inv = 1f - u
    return 1f - inv * inv * inv
}

/**
 * Enforces the exact two-circle book-spine invariant for a page of size `[0, W] x [0, H]` bound
 * along the spine `x = 0` with active corner `(W, cornerY)`:
 * 1. `||A - (0, cornerY)|| <= W` (keeps near spine endpoint attached; equivalent to `e_x >= 0`).
 * 2. `||A - (0, H - cornerY)|| <= hypot(W, H)` (keeps far spine endpoint on the flat side).
 *
 * When `allowExitLeft` is true (used only during the final exit phase of a committed turn so the
 * 3D cylinder and drop shadow glide smoothly past `x = 0`), `A.x` is permitted to continue past `-W`
 * along `y = cornerY` while straightening parallel to the spine.
 */
internal fun clampToSpineConstraints(
    rawX: Float,
    rawY: Float,
    width: Float,
    height: Float,
    cornerY: Float,
    allowExitLeft: Boolean = false,
): CurlPoint {
    val w = width.coerceAtLeast(1f)
    val h = height.coerceAtLeast(1f)
    val cy = if (cornerY < h * 0.5f) 0f else h
    val farCy = h - cy

    if (allowExitLeft && rawX < -w) {
        val over = (-w - rawX).coerceAtLeast(0f)
        val straighten = smoothstep(0f, w * 0.12f, over)
        val y = lerpFloat(rawY.coerceIn(0f, h), cy, straighten)
        return CurlPoint(rawX.coerceAtLeast(-w * 1.8f), y)
    }

    var x = rawX.coerceIn(-w, w)
    var y = if (cy == 0f) {
        rawY.coerceIn(0.5f, h * 1.06f)
    } else {
        rawY.coerceIn(-h * 0.06f, h - 0.5f)
    }

    val nearRadius = w
    val farRadius = hypot(w, h)

    // Two projection passes guarantee both circle constraints hold simultaneously.
    repeat(2) {
        val dNearX = x
        val dNearY = y - cy
        val dNear = hypot(dNearX, dNearY)
        if (dNear > nearRadius && dNear > CURL_EPS) {
            val scale = nearRadius / dNear
            x = dNearX * scale
            y = cy + dNearY * scale
        }

        val dFarX = x
        val dFarY = y - farCy
        val dFar = hypot(dFarX, dFarY)
        if (dFar > farRadius && dFar > CURL_EPS) {
            val scale = farRadius / dFar
            x = dFarX * scale
            y = farCy + dFarY * scale
        }
    }

    x = x.coerceIn(-w, w)
    y = if (cy == 0f) {
        y.coerceIn(0.5f, h)
    } else {
        y.coerceIn(0f, h - 0.5f)
    }
    return CurlPoint(x, y)
}

/**
 * Solves complete 360° curl geometry from a virtual corner touch point `(rawTouchX, rawTouchY)`
 * for `TOP_CORNER` or `BOTTOM_CORNER` anchors.
 */
internal fun computeCornerCurlGeometry(
    rawTouchX: Float,
    rawTouchY: Float,
    width: Float,
    height: Float,
    anchorZone: CurlAnchorZone,
    allowExitLeft: Boolean = false,
): SimulationCurlGeometry {
    val w = width.coerceAtLeast(1f)
    val h = height.coerceAtLeast(1f)
    val zone = if (anchorZone == CurlAnchorZone.TOP_CORNER) {
        CurlAnchorZone.TOP_CORNER
    } else {
        CurlAnchorZone.BOTTOM_CORNER
    }
    val fy = if (zone == CurlAnchorZone.TOP_CORNER) 0f else h
    val corner = CurlPoint(w, fy)

    // Exit tail past the left spine: smoothly glides cylinder + drop shadow past x = 0.
    if (allowExitLeft && rawTouchX <= -w) {
        val exitOffset = (-w - rawTouchX).coerceAtLeast(0f)
        val rEnd = computeCylinderRadius(feedLength = w, width = w, progress = 1f)
        val maxExitAxis = rEnd * 3.2f + 40f
        val axisX = -(exitOffset * 0.5f)
        if (axisX <= -maxExitAxis) {
            return SimulationCurlGeometry.fullyTurnedOff(w, h, zone)
        }
        val extraFrac = (-axisX / maxExitAxis).coerceIn(0f, 1f)
        val progress = (0.93f + 0.07f * extraFrac).coerceIn(0f, 1f)
        return buildVerticalRollGeometry(
            width = w,
            height = h,
            axisX = axisX,
            progress = progress,
            anchorZone = zone,
        )
    }

    // When exiting across the left spine, smoothly straighten Y toward cornerY before rawTouchX
    // reaches -W so axis angle and position stay C1-continuous across the spine boundary.
    val preClampedY = if (allowExitLeft && rawTouchX < -w * 0.55f) {
        val straighten = smoothstep(w * 0.55f, w * 0.97f, -rawTouchX)
        lerpFloat(rawTouchY, fy, straighten)
    } else {
        rawTouchY
    }

    val clamped = clampToSpineConstraints(
        rawX = rawTouchX,
        rawY = preClampedY,
        width = w,
        height = h,
        cornerY = fy,
        allowExitLeft = false,
    )

    val dxFA = w - clamped.x
    if (dxFA <= 0.35f) {
        return SimulationCurlGeometry.idle(w, h)
    }

    val dyFA = fy - clamped.y
    val distFA = hypot(dxFA, dyFA).coerceAtLeast(CURL_EPS)
    val nx = dxFA / distFA
    val ny = dyFA / distFA
    val midX = (clamped.x + w) * 0.5f
    val midY = (clamped.y + fy) * 0.5f

    // Normalized peel progress: 0 when touch is at right edge (W), ~0.93 when touch hits (-W).
    val rawProgress = ((w - clamped.x) / (2f * w)).coerceIn(0f, 1f)
    val progress = if (allowExitLeft) rawProgress * 0.93f else rawProgress

    // Near-vertical roll fast path avoids huge off-screen control point y when |ny| -> 0.
    if (abs(ny) < VERTICAL_NORMAL_Y_THRESHOLD) {
        return buildVerticalRollGeometry(
            width = w,
            height = h,
            axisX = midX.coerceIn(0f, w),
            progress = progress,
            anchorZone = zone,
        )
    }

    // Solve fold-line intersections on horizontal edge y = fy (control1 = E) and right edge x = W (control2 = H).
    val eX = (midX - (fy - midY) * (fy - midY) / (w - midX).coerceAtLeast(CURL_EPS))
        .coerceIn(0f, w - 0.1f)
    val control1 = CurlPoint(eX, fy)

    val hDenom = fy - midY
    val rawHY = if (abs(hDenom) > CURL_EPS) {
        midY - (w - midX) * (w - midX) / hDenom
    } else {
        if (zone == CurlAnchorZone.TOP_CORNER) h * 24f else -h * 24f
    }
    val control2 = CurlPoint(w, rawHY.coerceIn(-h * 24f, h * 25f))

    // Smoothly cap flare1 near the spine (eX -> 0) so the curved Bézier start C stays >= 0
    // all the way to the book binding instead of tearing across the left edge at 2/3 screen width.
    val idealFlare1 = (w - eX) * 0.5f
    val flare1 = min(idealFlare1, eX * 0.92f).coerceAtLeast(0f)
    val start1 = CurlPoint((eX - flare1).coerceAtLeast(0f), fy)

    val flare2 = (fy - control2.y) * 0.5f
    val start2 = CurlPoint(w, (control2.y - flare2).coerceIn(-h * 36f, h * 37f))

    val end1 = intersectLines(clamped, control1, start1, start2) ?: control1
    val end2 = intersectLines(clamped, control2, start1, start2) ?: control2

    val vertex1 = CurlPoint(
        x = (start1.x + 2f * control1.x + end1.x) * 0.25f,
        y = (start1.y + 2f * control1.y + end1.y) * 0.25f,
    )
    val vertex2 = CurlPoint(
        x = (start2.x + 2f * control2.x + end2.x) * 0.25f,
        y = (start2.y + 2f * control2.y + end2.y) * 0.25f,
    )

    val axisPoint = CurlPoint(midX, midY)
    val unitNormal = CurlPoint(nx, ny)
    val feedLength = distFA * 0.5f
    val radius = computeCylinderRadius(feedLength = feedLength, width = w, progress = progress)

    return SimulationCurlGeometry(
        isActive = true,
        isFullyTurnedOff = false,
        isVerticalRoll = false,
        width = w,
        height = h,
        progress = progress,
        anchorZone = zone,
        corner = corner,
        touch = clamped,
        axisPoint = axisPoint,
        normal = unitNormal,
        cylinderRadius = radius,
        bezierStart1 = start1,
        bezierControl1 = control1,
        bezierVertex1 = vertex1,
        bezierEnd1 = end1,
        bezierStart2 = start2,
        bezierControl2 = control2,
        bezierVertex2 = vertex2,
        bezierEnd2 = end2,
        reflection = ReflectionMatrix2D.acrossLine(axisPoint, unitNormal),
    )
}

/**
 * Solves smooth middle-band horizontal roll geometry (for one-handed thumb swipes in the middle
 * third of the screen). Starts as a clean vertical cylinder parallel to the spine and smoothly
 * tilts up to ±34° when the user curves their thumb upward or downward, automatically straightening
 * as the fold approaches the left spine.
 */
internal fun computeMiddleRollGeometry(
    foldX: Float,
    verticalDriftPx: Float,
    width: Float,
    height: Float,
    allowExitLeft: Boolean = false,
): SimulationCurlGeometry {
    val w = width.coerceAtLeast(1f)
    val h = height.coerceAtLeast(1f)

    if (foldX >= w - 0.35f) {
        return SimulationCurlGeometry.idle(w, h)
    }

    val rEnd = computeCylinderRadius(feedLength = w, width = w, progress = 1f)
    val maxExitAxis = rEnd * 3.2f + 40f

    if (allowExitLeft && foldX <= 0f) {
        if (foldX <= -maxExitAxis) {
            return SimulationCurlGeometry.fullyTurnedOff(w, h, CurlAnchorZone.MIDDLE_ROLL)
        }
        val extraFrac = (-foldX / maxExitAxis).coerceIn(0f, 1f)
        val progress = (0.93f + 0.07f * extraFrac).coerceIn(0f, 1f)
        return buildVerticalRollGeometry(
            width = w,
            height = h,
            axisX = foldX,
            progress = progress,
            anchorZone = CurlAnchorZone.MIDDLE_ROLL,
        )
    }

    val clampedFoldX = foldX.coerceIn(0f, w)
    val rawProgress = ((w - clampedFoldX) / w).coerceIn(0f, 1f)
    val progress = if (allowExitLeft) rawProgress * 0.93f else rawProgress

    // Smooth vertical-drift tilt, strictly bounded by spine safety so neither (0, 0) nor (0, H)
    // can ever cross the fold line.
    val peelDepth = (w - clampedFoldX).coerceAtLeast(0f)
    val tiltEngage = smoothstep(0f, w * 0.10f, peelDepth)
    val rawTilt = ((-verticalDriftPx / h) * 0.92f).coerceIn(-0.58f, 0.58f) * tiltEngage
    val maxTan = (2f * clampedFoldX / h).coerceAtLeast(0f)
    val clampedTan = tan(rawTilt).coerceIn(-maxTan, maxTan)
    val tiltAngle = atan(clampedTan)

    if (abs(sin(tiltAngle)) < VERTICAL_NORMAL_Y_THRESHOLD) {
        return buildVerticalRollGeometry(
            width = w,
            height = h,
            axisX = clampedFoldX,
            progress = progress,
            anchorZone = CurlAnchorZone.MIDDLE_ROLL,
        )
    }

    val nx = cos(tiltAngle)
    val ny = sin(tiltAngle)
    val axisPoint = CurlPoint(clampedFoldX, h * 0.5f)
    val zone = if (ny > 0f) CurlAnchorZone.BOTTOM_CORNER else CurlAnchorZone.TOP_CORNER
    val fy = if (zone == CurlAnchorZone.TOP_CORNER) 0f else h
    val corner = CurlPoint(w, fy)
    val reflection = ReflectionMatrix2D.acrossLine(axisPoint, CurlPoint(nx, ny))
    val virtualTouch = reflection.map(corner)

    return computeCornerCurlGeometry(
        rawTouchX = virtualTouch.x,
        rawTouchY = virtualTouch.y,
        width = w,
        height = h,
        anchorZone = zone,
        allowExitLeft = false,
    ).copy(anchorZone = CurlAnchorZone.MIDDLE_ROLL, progress = progress)
}

/**
 * Maps a live 2D drag gesture into a smooth, singularity-free [SimulationCurlGeometry].
 *
 * - Forward drags (`direction > 0`): start cleanly from the right edge (`progress = 0`) with zero
 *   teleport jump regardless of `startX`, then track the finger smoothly in 360°.
 * - Backward drags (`direction < 0`): smoothly unfold the previous page from the left spine
 *   (`progress = 1 -> 0`) with full 360° angle control and curled paper back.
 * - Dead-boundary forward drags (`isBoundaryDrag && direction > 0`): damped micro-lift of the right
 *   corner/edge capped at ~28dp, preserving physical resistance without exposing a blank void.
 */
internal fun computeDragCurlGeometry(
    startX: Float,
    startY: Float,
    touchX: Float,
    touchY: Float,
    width: Float,
    height: Float,
    density: Float,
    direction: Int,
    anchorZone: CurlAnchorZone,
    isBoundaryDrag: Boolean,
): SimulationCurlGeometry {
    val w = width.coerceAtLeast(1f)
    val h = height.coerceAtLeast(1f)
    val safeDensity = density.coerceAtLeast(1f)
    val dx = touchX - startX
    val dy = touchY - startY

    if (direction == 0) return SimulationCurlGeometry.idle(w, h)

    if (isBoundaryDrag) {
        if (direction < 0) {
            // Chapter 1 Page 1 pulling right: no previous page exists to unfold.
            return SimulationCurlGeometry.idle(w, h)
        }
        // Final page of last chapter pulling left: subtle damped micro-peel over endpaper.
        val maxLiftPx = min(28f * safeDensity, w * 0.14f)
        val damped = (abs(dx.coerceAtMost(0f)) * 0.24f).coerceAtMost(maxLiftPx)
        if (damped <= 0.5f) return SimulationCurlGeometry.idle(w, h)
        return when (anchorZone) {
            CurlAnchorZone.MIDDLE_ROLL -> computeMiddleRollGeometry(
                foldX = w - damped * 0.55f,
                verticalDriftPx = dy * 0.35f,
                width = w,
                height = h,
                allowExitLeft = false,
            )
            CurlAnchorZone.TOP_CORNER -> computeCornerCurlGeometry(
                rawTouchX = w - damped * 1.15f,
                rawTouchY = (damped * 0.55f).coerceIn(1f, h * 0.22f),
                width = w,
                height = h,
                anchorZone = CurlAnchorZone.TOP_CORNER,
                allowExitLeft = false,
            )
            CurlAnchorZone.BOTTOM_CORNER -> computeCornerCurlGeometry(
                rawTouchX = w - damped * 1.15f,
                rawTouchY = (h - damped * 0.55f).coerceIn(h * 0.78f, h - 1f),
                width = w,
                height = h,
                anchorZone = CurlAnchorZone.BOTTOM_CORNER,
                allowExitLeft = false,
            )
        }
    }

    return if (direction > 0) {
        // Forward turn: Current page peels from right edge toward left spine.
        val gainX = (w / max(startX, 0.52f * w)).coerceIn(1.0f, 1.75f)
        val peelX = ((-dx) * gainX).coerceAtLeast(0f)
        if (peelX <= 0.4f) return SimulationCurlGeometry.idle(w, h)

        val ax = (w - peelX).coerceIn(-w, w)
        when (anchorZone) {
            CurlAnchorZone.MIDDLE_ROLL -> {
                val foldX = ((w + ax) * 0.5f).coerceIn(0f, w)
                computeMiddleRollGeometry(
                    foldX = foldX,
                    verticalDriftPx = dy,
                    width = w,
                    height = h,
                    allowExitLeft = false,
                )
            }
            CurlAnchorZone.TOP_CORNER, CurlAnchorZone.BOTTOM_CORNER -> {
                val fy = if (anchorZone == CurlAnchorZone.TOP_CORNER) 0f else h
                val engage = smoothstep(0f, w * 0.14f, peelX)
                val targetY = lerpFloat(fy, touchY.coerceIn(0f, h), engage)
                val maxDy = min(h * 0.96f, peelX * 2.35f + h * 0.03f * engage)
                val ay = (fy + (targetY - fy).coerceIn(-maxDy, maxDy))
                    .let { if (fy == 0f) it.coerceAtLeast(0.5f) else it.coerceAtMost(h - 0.5f) }
                computeCornerCurlGeometry(
                    rawTouchX = ax,
                    rawTouchY = ay,
                    width = w,
                    height = h,
                    anchorZone = anchorZone,
                    allowExitLeft = false,
                )
            }
        }
    } else {
        // Backward turn: Previous page unfolds from left spine rightward over current page.
        val gainX = (w / max(w - startX, 0.52f * w)).coerceIn(1.0f, 1.75f)
        val unrollX = (dx * gainX * 1.55f).coerceAtLeast(0f)
        if (unrollX <= 0.4f) {
            return SimulationCurlGeometry.fullyTurnedOff(w, h, anchorZone)
        }

        val ax = (-w + unrollX).coerceIn(-w, w)
        when (anchorZone) {
            CurlAnchorZone.MIDDLE_ROLL -> {
                val foldX = ((w + ax) * 0.5f).coerceIn(0f, w)
                computeMiddleRollGeometry(
                    foldX = foldX,
                    verticalDriftPx = dy,
                    width = w,
                    height = h,
                    allowExitLeft = false,
                )
            }
            CurlAnchorZone.TOP_CORNER, CurlAnchorZone.BOTTOM_CORNER -> {
                val fy = if (anchorZone == CurlAnchorZone.TOP_CORNER) 0f else h
                // Smoothly blend vertical position as the unfolded leaf clears the spine.
                val unrollFrac = ((ax + w) / (2f * w)).coerceIn(0f, 1f)
                val openEnvelope = smoothstep(0f, 0.16f, unrollFrac) * (1f - smoothstep(0.84f, 1f, unrollFrac))
                val targetY = lerpFloat(fy, touchY.coerceIn(0f, h), openEnvelope)
                val ay = if (fy == 0f) targetY.coerceAtLeast(0.5f) else targetY.coerceAtMost(h - 0.5f)
                computeCornerCurlGeometry(
                    rawTouchX = ax,
                    rawTouchY = ay,
                    width = w,
                    height = h,
                    anchorZone = anchorZone,
                    allowExitLeft = false,
                )
            }
        }
    }
}

internal fun computeCylinderRadius(feedLength: Float, width: Float, progress: Float): Float {
    val rMax = (width * 0.108f).coerceAtLeast(24f)
    val dynamicR = min(rMax, max(4f, feedLength * 0.25f))
    val exitTaper = lerpFloat(1f, 0.55f, smoothstep(0.82f, 1f, progress))
    return (dynamicR * exitTaper).coerceAtLeast(4f)
}

private fun buildVerticalRollGeometry(
    width: Float,
    height: Float,
    axisX: Float,
    progress: Float,
    anchorZone: CurlAnchorZone,
    radiusOverride: Float? = null,
): SimulationCurlGeometry {
    val fy = if (anchorZone == CurlAnchorZone.TOP_CORNER) 0f else height
    val touchX = (2f * axisX - width).coerceAtLeast(-width * 1.8f)
    val axisPoint = CurlPoint(axisX, height * 0.5f)
    val normal = CurlPoint(1f, 0f)
    val feedLength = (width - axisX).coerceAtLeast(0f)
    val radius = radiusOverride ?: computeCylinderRadius(feedLength = feedLength, width = width, progress = progress)

    // For Bezier renderer in vertical roll mode, represent the curved roll spine cleanly along x = axisX.
    val clampedAxis = axisX.coerceIn(0f, width)
    val flapWidth = min(clampedAxis, (width - clampedAxis).coerceAtLeast(0f))
    val flapLeft = (clampedAxis - flapWidth).coerceAtLeast(0f)
    return SimulationCurlGeometry(
        isActive = true,
        isFullyTurnedOff = false,
        isVerticalRoll = true,
        width = width,
        height = height,
        progress = progress.coerceIn(0f, 1f),
        anchorZone = anchorZone,
        corner = CurlPoint(width, fy),
        touch = CurlPoint(touchX, fy),
        axisPoint = axisPoint,
        normal = normal,
        cylinderRadius = radius,
        bezierStart1 = CurlPoint(clampedAxis, height),
        bezierControl1 = CurlPoint(clampedAxis, height),
        bezierVertex1 = CurlPoint(flapLeft, height),
        bezierEnd1 = CurlPoint(flapLeft, height),
        bezierStart2 = CurlPoint(clampedAxis, 0f),
        bezierControl2 = CurlPoint(clampedAxis, 0f),
        bezierVertex2 = CurlPoint(flapLeft, 0f),
        bezierEnd2 = CurlPoint(flapLeft, 0f),
        reflection = ReflectionMatrix2D.acrossLine(axisPoint, normal),
    )
}

/**
 * Robust 2D line-line intersection using cross products (`P1 -> P2` intersected with `P3 -> P4`).
 * Returns `null` when lines are parallel or degenerate.
 */
internal fun intersectLines(
    p1: CurlPoint,
    p2: CurlPoint,
    p3: CurlPoint,
    p4: CurlPoint,
): CurlPoint? {
    val dx1 = p2.x - p1.x
    val dy1 = p2.y - p1.y
    val dx2 = p4.x - p3.x
    val dy2 = p4.y - p3.y
    val denom = dx1 * dy2 - dy1 * dx2
    if (abs(denom) < CURL_EPS) return null
    val rx = p3.x - p1.x
    val ry = p3.y - p1.y
    val t = (rx * dy2 - ry * dx2) / denom
    val ix = p1.x + t * dx1
    val iy = p1.y + t * dy1
    if (!ix.isFinite() || !iy.isFinite()) return null
    return CurlPoint(ix, iy)
}
