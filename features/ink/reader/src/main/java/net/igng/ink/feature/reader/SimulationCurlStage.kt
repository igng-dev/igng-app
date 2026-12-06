package net.igng.ink.feature.reader

import android.content.pm.ApplicationInfo
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import java.util.concurrent.atomic.AtomicBoolean
import net.igng.ink.core.model.InkReaderThemeId
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Android 13+ (API 33+) AGSL fragment shader that maps the curling page onto a true 3D cylinder
 * whose axis rotates freely in 360° with the user's touch vector:
 * - Text & illustrations bend naturally around the 3D rolling cylinder with perspective foreshortening.
 * - Back-face displays mirrored, theme-calibrated paper bleed-through with cylinder ridge lighting.
 * - Both the curled-back flap (onto the flat front page) and the rolling cylinder (onto the revealed
 *   underneath page) cast soft, premultiplied anti-aliased shadows.
 */
private const val PAGE_CURL_CYLINDER_AGSL = """
uniform shader content;
uniform float2 uResolution;
uniform float2 uAxisPoint;
uniform float2 uNormal;
uniform float uRadius;
uniform float uProgress;
uniform float3 uPaperBackRgb;
uniform float uBleedAlpha;
uniform float uHighlightStrength;
uniform float uShadowStrength;

const float PI = 3.14159265359;

float inRectAA(float2 q, float2 res) {
    float2 lo = smoothstep(-0.75, 0.75, q);
    float2 hi = smoothstep(-0.75, 0.75, res - q);
    return lo.x * lo.y * hi.x * hi.y;
}

float outsideRectDist(float2 q, float2 res) {
    float2 d = max(max(-q, q - res), float2(0.0));
    return length(d);
}

half3 evalPaperBack(float2 q, float shade, float highlight) {
    float2 cq = clamp(q, float2(0.5), uResolution - float2(0.5));
    half4 src = content.eval(cq);
    half3 inked = mix(half3(uPaperBackRgb), src.rgb, half(uBleedAlpha));
    half3 lit = inked * half(shade) + half3(highlight);
    return clamp(lit, half3(0.0), half3(1.0));
}

half4 main(float2 fragCoord) {
    float R = max(uRadius, 1.5);
    float d = dot(fragCoord - uAxisPoint, uNormal);

    float shadowEnvelope = smoothstep(0.0, 0.04, uProgress) * (1.0 - smoothstep(0.92, 1.0, uProgress));
    float underShadowSpan = max(R * 1.55, 22.0);

    // Zone 1: Outside the cylinder outer silhouette -> transparent + soft drop shadow on under-page
    if (d > R) {
        float distFromEdge = d - R;
        float2 ridgeSample = fragCoord + (0.5 * PI * R - d) * uNormal;
        float casterFootprint = exp(-outsideRectDist(ridgeSample, uResolution) / max(R * 0.45, 8.0));
        float falloff = exp(-distFromEdge / (underShadowSpan * 0.48)) *
            (1.0 - smoothstep(underShadowSpan * 0.75, underShadowSpan * 1.45, distFromEdge));
        float shadowA = clamp(uShadowStrength * 1.15 * shadowEnvelope * casterFootprint * falloff, 0.0, 0.85);
        return half4(0.0, 0.0, 0.0, half(shadowA));
    }

    // Zone 2: Directly on the 3D rolling cylinder (0 <= d <= R)
    if (d >= 0.0) {
        float ratio = clamp(d / R, 0.0, 0.99999);
        float thetaFront = asin(ratio);
        float thetaBack = PI - thetaFront;

        float2 ridgeSample = fragCoord + (0.5 * PI * R - d) * uNormal;
        float casterFootprint = exp(-outsideRectDist(ridgeSample, uResolution) / max(R * 0.45, 8.0));
        float baseShadowA = clamp(uShadowStrength * 1.15 * shadowEnvelope * casterFootprint, 0.0, 0.85);
        half4 outCol = half4(0.0, 0.0, 0.0, half(baseShadowA));

        // Lower cylinder arc: front page bending smoothly around the cylinder
        float2 qFront = fragCoord + (R * thetaFront - d) * uNormal;
        float frontCov = inRectAA(qFront, uResolution);
        if (frontCov > 0.001) {
            float2 cqf = clamp(qFront, float2(0.5), uResolution - float2(0.5));
            half4 frontSample = content.eval(cqf);
            float cosT = sqrt(max(0.0001, 1.0 - ratio * ratio));
            float frontShade = mix(0.70, 1.0, pow(cosT, 0.55));
            frontShade *= mix(
                1.0,
                0.90,
                smoothstep(0.0, 0.35, ratio) * (1.0 - smoothstep(0.75, 1.0, ratio)) * shadowEnvelope
            );
            half3 frontRgb = frontSample.rgb * half(frontShade);
            half fa = half(frontCov);
            half4 frontPremul = half4(frontRgb * fa, fa);
            outCol = frontPremul + outCol * (half(1.0) - fa);
        }

        // Upper cylinder arc: mirrored back-face wrapping over the cylinder crest
        float2 qBack = fragCoord + (R * thetaBack - d) * uNormal;
        float backCov = inRectAA(qBack, uResolution);
        if (backCov > 0.001) {
            float ridgeDot = max(0.0001, cos(thetaBack - 0.70 * PI));
            float rimDark = mix(0.78, 1.0, smoothstep(0.5 * PI, 0.68 * PI, thetaBack));
            float creaseDark = mix(1.0, 0.91, smoothstep(0.84 * PI, PI, thetaBack));
            float backShade = rimDark * creaseDark;
            float highlight = pow(ridgeDot, 3.0) * uHighlightStrength * shadowEnvelope;
            half3 backRgb = evalPaperBack(qBack, backShade, highlight);
            half ba = half(backCov);
            half4 backPremul = half4(backRgb * ba, ba);
            outCol = backPremul + outCol * (half(1.0) - ba);
        }

        return outCol;
    }

    // Zone 3: Flat left side of the cylinder tangent line (d < 0)
    half4 flatFront = content.eval(clamp(fragCoord, float2(0.5), uResolution - float2(0.5)));

    float2 qFlap = fragCoord + (PI * R - 2.0 * d) * uNormal;
    float flapCov = inRectAA(qFlap, uResolution);
    float outDist = outsideRectDist(qFlap, uResolution);

    float flapShadowSpan = max(R * 0.95, 14.0);
    float flapShadow = 0.0;
    if (outDist < flapShadowSpan * 1.4 && flapCov < 0.999) {
        flapShadow = uShadowStrength * 0.62 * shadowEnvelope * exp(-outDist / (flapShadowSpan * 0.42));
    }
    float creaseSpan = max(R * 0.35, 6.0);
    float casterNear = exp(-outDist / max(R * 0.85, 14.0));
    float innerCreaseShadow = uShadowStrength * 0.28 * shadowEnvelope * casterNear * exp(d / creaseSpan);
    float totalFrontShadow = clamp(max(flapShadow, innerCreaseShadow), 0.0, 0.55);

    half4 outCol = half4(flatFront.rgb * half(1.0 - totalFrontShadow), half(1.0));

    if (flapCov > 0.001) {
        float distPastCrease = -d;
        float flapShade = mix(0.91, 0.99, smoothstep(0.0, R * 0.85, distPastCrease));
        float tailHighlight = uHighlightStrength * 0.22 * shadowEnvelope * exp(-distPastCrease / max(R * 0.65, 10.0));
        half3 flapRgb = evalPaperBack(qFlap, flapShade, tailHighlight);
        half fa = half(flapCov);
        half4 flapPremul = half4(flapRgb * fa, fa);
        outCol = flapPremul + outCol * (half(1.0) - fa);
    }

    return outCol;
}
"""

/**
 * Render-phase state pairing the active curl direction (`+1` forward curls the current page,
 * `-1` backward unfolds the incoming previous page, `0` idle) with its frame geometry.
 *
 * Read strictly inside `graphicsLayer` / `drawWithContent` lambdas so neither the forward nor
 * backward slot ever recomposes per frame or accidentally curls simultaneously.
 */
@Immutable
internal data class SimulationCurlRenderState(
    val activeDirection: Int,
    val geometry: SimulationCurlGeometry,
) {
    companion object {
        fun idle(width: Float, height: Float): SimulationCurlRenderState = SimulationCurlRenderState(
            activeDirection = 0,
            geometry = SimulationCurlGeometry.idle(width, height),
        )
    }
}

/**
 * Renders the curling page slot matching [targetDirection] (`+1` for forward current-page curl,
 * `-1` for backward previous-page unroll) using a dual-engine progressive architecture:
 * - **Android 13+ (API 33+)**: GPU AGSL 3D cylinder [RuntimeShader] via [RenderEffect], bending
 *   text and illustrations along a physical 3D cylinder with pixel-level AA and dynamic shadows.
 * - **Android 8–12 (API 26–32)** (or defensive fallback if shader compilation fails): hardware
 *   [GraphicsLayer] dual-Bézier curved paper curl with mirrored back-face bleed-through and
 *   multi-stage directional shadows, using strictly API 28+ compliant `ClipOp.Intersect` /
 *   `ClipOp.Difference` operations.
 *
 * When idle or when another direction is active, both renderers short-circuit with zero offscreen
 * overhead so the live Compose tree handles text selection, comments, images, and accessibility.
 */
internal val LocalForceBezierPageCurl = staticCompositionLocalOf { false }
private val reportedShaderFailure = AtomicBoolean()

@Composable
internal fun rememberSimulationCurlModifier(
    renderState: State<SimulationCurlRenderState>,
    targetDirection: Int,
    readerTheme: InkReaderThemeId,
): Modifier {
    val paperStyle = remember(readerTheme) { resolveSimulationPaperStyle(readerTheme) }
    val debug = LocalContext.current.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    val forceBezier = LocalForceBezierPageCurl.current
    val agslShader = remember(forceBezier, debug) {
        if (!forceBezier && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { createAgslCylinderShader() }.onFailure { failure ->
                if (debug && reportedShaderFailure.compareAndSet(false, true)) {
                    Log.d("InkPageCurl", "AGSL initialization failed; using Bézier curl", failure)
                }
            }.getOrNull()
        } else {
            null
        }
    }
    return if (agslShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        rememberAgslCylinderModifier(
            shader = agslShader,
            renderState = renderState,
            targetDirection = targetDirection,
            paperStyle = paperStyle,
        )
    } else {
        rememberBezierCurlModifier(
            renderState = renderState,
            targetDirection = targetDirection,
            paperStyle = paperStyle,
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createAgslCylinderShader(): RuntimeShader = RuntimeShader(PAGE_CURL_CYLINDER_AGSL)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun rememberAgslCylinderModifier(
    shader: RuntimeShader,
    renderState: State<SimulationCurlRenderState>,
    targetDirection: Int,
    paperStyle: SimulationPaperStyle,
): Modifier {
    return remember(shader, renderState, targetDirection, paperStyle) {
        Modifier.graphicsLayer {
            val state = renderState.value
            val geo = state.geometry
            if (state.activeDirection != targetDirection || !geo.isActive || size.width < 2f || size.height < 2f) {
                alpha = 1f
                renderEffect = null
                return@graphicsLayer
            }
            if (geo.isFullyTurnedOff) {
                alpha = 0f
                renderEffect = null
                return@graphicsLayer
            }
            alpha = 1f
            shader.setFloatUniform("uResolution", size.width, size.height)
            shader.setFloatUniform("uAxisPoint", geo.axisPoint.x, geo.axisPoint.y)
            shader.setFloatUniform("uNormal", geo.normal.x, geo.normal.y)
            shader.setFloatUniform("uRadius", geo.cylinderRadius.coerceAtLeast(1.5f))
            shader.setFloatUniform("uProgress", geo.progress.coerceIn(0f, 1f))
            shader.setFloatUniform(
                "uPaperBackRgb",
                paperStyle.paperBackRed,
                paperStyle.paperBackGreen,
                paperStyle.paperBackBlue,
            )
            shader.setFloatUniform("uBleedAlpha", paperStyle.bleedAlpha)
            shader.setFloatUniform("uHighlightStrength", paperStyle.highlightStrength)
            shader.setFloatUniform("uShadowStrength", paperStyle.shadowStrength)
            renderEffect = RenderEffect
                .createRuntimeShaderEffect(shader, "content")
                .asComposeRenderEffect()
        }
    }
}

@Composable
private fun rememberBezierCurlModifier(
    renderState: State<SimulationCurlRenderState>,
    targetDirection: Int,
    paperStyle: SimulationPaperStyle,
): Modifier {
    val topLayer = rememberGraphicsLayer()
    val path0 = remember { Path() }
    val path1 = remember { Path() }
    val reflectionMatrix = remember { Matrix() }

    return remember(topLayer, renderState, targetDirection, paperStyle) {
        Modifier.drawWithContent {
            val state = renderState.value
            val geo = state.geometry
            if (state.activeDirection != targetDirection || !geo.isActive || size.width < 2f || size.height < 2f) {
                drawContent()
                return@drawWithContent
            }
            if (geo.isFullyTurnedOff) {
                // Top page has completely exited off the left spine; reveal the under-page cleanly.
                return@drawWithContent
            }

            topLayer.record {
                this@drawWithContent.drawContent()
            }

            if (geo.isVerticalRoll) {
                drawVerticalRollCurl(
                    geo = geo,
                    topLayer = topLayer,
                    paperStyle = paperStyle,
                    reflectionMatrix = reflectionMatrix,
                )
            } else {
                drawDualBezierCurl(
                    geo = geo,
                    topLayer = topLayer,
                    paperStyle = paperStyle,
                    path0 = path0,
                    path1 = path1,
                    reflectionMatrix = reflectionMatrix,
                )
            }
        }
    }
}

private fun DrawScope.drawVerticalRollCurl(
    geo: SimulationCurlGeometry,
    topLayer: GraphicsLayer,
    paperStyle: SimulationPaperStyle,
    reflectionMatrix: Matrix,
) {
    val w = size.width
    val h = size.height
    val axisX = geo.axisPoint.x
    val clampedAxis = axisX.coerceIn(0f, w)
    val shadowEnvelope = smoothstep(0f, 0.04f, geo.progress) * (1f - smoothstep(0.92f, 1f, geo.progress))
    val shadowSpan = max(geo.cylinderRadius * 1.45f, 24f)
    val paperBackColor = Color(paperStyle.paperBackArgb)

    // Region A: uncurled flat front page [0, clampedAxis]
    if (clampedAxis > 0.5f) {
        clipRect(left = 0f, top = 0f, right = clampedAxis, bottom = h) {
            drawLayer(topLayer)
        }
    }

    // Region B: cast shadow onto revealed under-page to the right of the roll
    val shadowStart = max(0f, axisX)
    val shadowEnd = min(w, axisX + shadowSpan)
    if (shadowEnd > shadowStart + 0.5f && shadowEnvelope > 0.01f) {
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Black.copy(alpha = (paperStyle.shadowStrength * 1.05f * shadowEnvelope).coerceIn(0f, 0.78f)),
                    Color.Black.copy(alpha = (paperStyle.shadowStrength * 0.35f * shadowEnvelope).coerceIn(0f, 0.45f)),
                    Color.Transparent,
                ),
                startX = shadowStart,
                endX = shadowEnd,
            ),
            topLeft = Offset(shadowStart, 0f),
            size = androidx.compose.ui.geometry.Size(shadowEnd - shadowStart, h),
        )
    }

    // Region C: curled-back vertical flap with mirrored ink bleed-through and cylinder highlight
    val flapWidth = min(clampedAxis, (w - clampedAxis).coerceAtLeast(0f))
    if (flapWidth > 1f) {
        val flapLeft = (clampedAxis - flapWidth).coerceAtLeast(0f)

        // Subtle shadow cast by the back flap's trailing edge onto Region A
        val backDropSpan = min(flapLeft, max(geo.cylinderRadius * 0.65f, 14f))
        if (backDropSpan > 1f && shadowEnvelope > 0.01f) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.Black.copy(alpha = (paperStyle.shadowStrength * 0.45f * shadowEnvelope).coerceIn(0f, 0.40f)),
                    ),
                    startX = flapLeft - backDropSpan,
                    endX = flapLeft,
                ),
                topLeft = Offset(flapLeft - backDropSpan, 0f),
                size = androidx.compose.ui.geometry.Size(backDropSpan, h),
            )
        }

        clipRect(left = flapLeft, top = 0f, right = clampedAxis, bottom = h) {
            drawRect(
                color = paperBackColor,
                topLeft = Offset(flapLeft, 0f),
                size = androidx.compose.ui.geometry.Size(flapWidth, h),
            )
            populateComposeMatrix(reflectionMatrix, geo.reflection)
            withTransform({ transform(reflectionMatrix) }) {
                drawLayer(topLayer)
            }
            // Wash with paper-back color so `SrcOver` yields exact `mix(paperBack, src, bleedAlpha)`
            drawRect(
                color = paperBackColor.copy(alpha = (1f - paperStyle.bleedAlpha).coerceIn(0f, 1f)),
                topLeft = Offset(flapLeft, 0f),
                size = androidx.compose.ui.geometry.Size(flapWidth, h),
            )
            // Cylinder ridge highlight + crease shading
            val ridgeHighlight = Color.White.copy(
                alpha = (paperStyle.highlightStrength * shadowEnvelope).coerceIn(0f, 0.32f),
            )
            val creaseShade = Color.Black.copy(
                alpha = (paperStyle.shadowStrength * 0.42f * shadowEnvelope).coerceIn(0f, 0.35f),
            )
            drawRect(
                brush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Black.copy(alpha = (paperStyle.shadowStrength * 0.14f * shadowEnvelope).coerceIn(0f, 0.2f)),
                        0.68f to Color.Transparent,
                        0.86f to ridgeHighlight,
                        1.0f to creaseShade,
                    ),
                    startX = flapLeft,
                    endX = clampedAxis,
                ),
                topLeft = Offset(flapLeft, 0f),
                size = androidx.compose.ui.geometry.Size(flapWidth, h),
            )
        }
    }
}

private fun DrawScope.drawDualBezierCurl(
    geo: SimulationCurlGeometry,
    topLayer: GraphicsLayer,
    paperStyle: SimulationPaperStyle,
    path0: Path,
    path1: Path,
    reflectionMatrix: Matrix,
) {
    val shadowEnvelope = smoothstep(0f, 0.04f, geo.progress) * (1f - smoothstep(0.92f, 1f, geo.progress))
    val paperBackColor = Color(paperStyle.paperBackArgb)

    // Path 0: entire peeled + curled-back region (Region B U Region C)
    path0.reset()
    path0.moveTo(geo.bezierStart2.x, geo.bezierStart2.y)
    path0.quadraticTo(
        geo.bezierControl2.x,
        geo.bezierControl2.y,
        geo.bezierEnd2.x,
        geo.bezierEnd2.y,
    )
    path0.lineTo(geo.touch.x, geo.touch.y)
    path0.lineTo(geo.bezierEnd1.x, geo.bezierEnd1.y)
    path0.quadraticTo(
        geo.bezierControl1.x,
        geo.bezierControl1.y,
        geo.bezierStart1.x,
        geo.bezierStart1.y,
    )
    path0.lineTo(geo.corner.x, geo.corner.y)
    path0.close()

    // Path 1: revealed under-page corner inside Path 0 (Region B)
    path1.reset()
    path1.moveTo(geo.bezierStart2.x, geo.bezierStart2.y)
    path1.lineTo(geo.bezierVertex2.x, geo.bezierVertex2.y)
    path1.lineTo(geo.bezierVertex1.x, geo.bezierVertex1.y)
    path1.lineTo(geo.bezierStart1.x, geo.bezierStart1.y)
    path1.lineTo(geo.corner.x, geo.corner.y)
    path1.close()

    val nx = geo.normal.x
    val ny = geo.normal.y
    val foldMidX = (geo.bezierVertex1.x + geo.bezierVertex2.x) * 0.5f
    val foldMidY = (geo.bezierVertex1.y + geo.bezierVertex2.y) * 0.5f

    // Pass 1 — Region A: uncurled flat front page (outside Path 0) + subtle overhang shadow
    clipPath(path0, ClipOp.Difference) {
        drawLayer(topLayer)
        if (shadowEnvelope > 0.01f) {
            val frontShadowSpan = max(geo.cylinderRadius * 0.85f, 18f)
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.Black.copy(alpha = (paperStyle.shadowStrength * 0.38f * shadowEnvelope).coerceIn(0f, 0.32f)),
                    ),
                    start = Offset(
                        x = geo.axisPoint.x - nx * frontShadowSpan,
                        y = geo.axisPoint.y - ny * frontShadowSpan,
                    ),
                    end = Offset(x = geo.axisPoint.x, y = geo.axisPoint.y),
                ),
            )
        }
    }

    // Pass 2 — Region B: cast drop shadow onto the live underneath page (Path 0 ∩ Path 1)
    if (shadowEnvelope > 0.01f) {
        val underShadowSpan = max(geo.cylinderRadius * 1.55f, 26f)
        clipPath(path0, ClipOp.Intersect) {
            clipPath(path1, ClipOp.Intersect) {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = (paperStyle.shadowStrength * 1.10f * shadowEnvelope).coerceIn(0f, 0.78f)),
                            Color.Black.copy(alpha = (paperStyle.shadowStrength * 0.34f * shadowEnvelope).coerceIn(0f, 0.42f)),
                            Color.Transparent,
                        ),
                        start = Offset(x = foldMidX, y = foldMidY),
                        end = Offset(
                            x = foldMidX + nx * underShadowSpan,
                            y = foldMidY + ny * underShadowSpan,
                        ),
                    ),
                )
            }
        }
    }

    // Pass 3 — Region C: curled-back paper leaf with mirrored bleed-through & 3D roll lighting
    clipPath(path0, ClipOp.Intersect) {
        clipPath(path1, ClipOp.Difference) {
            drawRect(color = paperBackColor)
            populateComposeMatrix(reflectionMatrix, geo.reflection)
            withTransform({ transform(reflectionMatrix) }) {
                drawLayer(topLayer)
            }
            drawRect(color = paperBackColor.copy(alpha = (1f - paperStyle.bleedAlpha).coerceIn(0f, 1f)))

            // Directional cylinder lighting across the back leaf from the fold crest toward the tip
            val leafSpan = max(
                hypot(geo.touch.x - foldMidX, geo.touch.y - foldMidY),
                max(geo.cylinderRadius * 1.2f, 20f),
            )
            val ridgeHighlight = Color.White.copy(
                alpha = (paperStyle.highlightStrength * shadowEnvelope).coerceIn(0f, 0.30f),
            )
            val creaseShade = Color.Black.copy(
                alpha = (paperStyle.shadowStrength * 0.44f * shadowEnvelope).coerceIn(0f, 0.36f),
            )
            val tipShade = Color.Black.copy(
                alpha = (paperStyle.shadowStrength * 0.14f * shadowEnvelope).coerceIn(0f, 0.18f),
            )
            drawRect(
                brush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to creaseShade,
                        0.16f to ridgeHighlight,
                        0.42f to Color.Transparent,
                        1.0f to tipShade,
                    ),
                    start = Offset(x = foldMidX, y = foldMidY),
                    end = Offset(
                        x = foldMidX - nx * leafSpan,
                        y = foldMidY - ny * leafSpan,
                    ),
                ),
            )
        }
    }
}

/**
 * Subtle book-endpaper backdrop revealed only during a dead-boundary forward micro-peel
 * (attempting to peel past the final page of the last chapter).
 */
@Composable
internal fun SimulationEndpaperBackdrop(
    readerTheme: InkReaderThemeId,
    modifier: Modifier = Modifier,
) {
    val style = remember(readerTheme) { resolveSimulationPaperStyle(readerTheme) }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(style.endpaperArgb)),
    )
}

private fun populateComposeMatrix(target: Matrix, ref: ReflectionMatrix2D) {
    target.reset()
    val v = target.values
    // Compose Matrix is 4x4 column-major: values[col * 4 + row]
    v[0] = ref.a
    v[1] = ref.c
    v[4] = ref.b
    v[5] = ref.d
    v[12] = ref.tx
    v[13] = ref.ty
}
