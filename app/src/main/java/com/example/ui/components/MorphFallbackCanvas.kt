package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.example.data.local.MorphStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val BUBBLE_X_FRACTIONS = floatArrayOf(0.20f, 0.50f, 0.80f, 0.35f, 0.70f, 0.50f)
private val BUBBLE_Y_FRACTIONS = floatArrayOf(0.80f, 0.65f, 0.78f, 0.35f, 0.32f, 0.50f)

/**
 * Unified, minimum-GPU Canvas renderer used identically on ALL Android versions (API 24–37+).
 *
 * Eliminates AGSL RuntimeShader divergence and heavy per-pixel fragment shader passes by using
 * a single reused [Path] and lightweight clipped `drawImage` calls.
 * At `intensity = 0f`, transitions run as clean, zero-wobble geometric morphs with minimal GPU work;
 * higher intensity values progressively amplify wave amplitude, drip depth, swirl, and zoom.
 */
@Composable
internal fun UnifiedMorphCanvas(
    prevImage: ImageBitmap,
    nextImage: ImageBitmap,
    progress: Float,
    morphStyle: MorphStyle,
    modifier: Modifier = Modifier,
    intensity: Float = MorphStyle.DEFAULT_INTENSITY,
    showEdgeGlow: Boolean = false
) {
    val clipPath = remember { Path() }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val p = progress.coerceIn(0f, 1f)

        if (p <= 0.001f || morphStyle == MorphStyle.OFF) {
            drawCoverBitmap(prevImage, w, h, alpha = 1f)
            return@Canvas
        }
        if (p >= 0.995f) {
            drawCoverBitmap(nextImage, w, h, alpha = 1f)
            return@Canvas
        }

        val cx = w * 0.5f
        val cy = h * 0.5f
        val halfDiag = hypot(cx, cy)
        val maxR = halfDiag * 1.06f
        val env = LiquidMorphMath.waveEnvelope(p)
        val inten = intensity.coerceIn(MorphStyle.MIN_INTENSITY, MorphStyle.MAX_INTENSITY)

        drawCoverBitmap(prevImage, w, h, alpha = 1f)
        clipPath.reset()

        var tintColor = Color.White
        var tintAlpha = 0.12f * env

        when (morphStyle) {
            MorphStyle.OFF -> Unit
            MorphStyle.LOVE_HEART -> {
                val pulse = 1f + sin(p * 4f * PI).toFloat() * 0.06f * env * inten
                val s = ((p * w * 0.42f) + (p * p * p * halfDiag * 1.95f)) * pulse
                buildHeartPath(clipPath, cx, cy, s)
                tintColor = Color(0xFFF2407A)
                tintAlpha = 0.18f * env
            }
            MorphStyle.LIQUID_WAVE -> {
                buildWaveFrontPath(
                    path = clipPath,
                    w = w,
                    h = h,
                    p = p,
                    env = env,
                    ampRatio = 0.09f * inten,
                    freq = 4.5f,
                    tilt = -0.26f
                )
            }
            MorphStyle.LAVA_FLOW -> {
                val baseY = h * (1f - p * 1.18f)
                val amp = h * 0.12f * env * inten
                clipPath.moveTo(0f, h)
                val steps = 16
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val x = t * w
                    val blob = if (amp > 0.01f) sin((t * 3.5 + p * 1.8) * PI).toFloat() * amp else 0f
                    clipPath.lineTo(x, (baseY + blob).coerceIn(0f, h))
                }
                clipPath.lineTo(w, h)
                clipPath.close()
                tintColor = Color(0xFFFF6B1A)
                tintAlpha = 0.22f * env
            }
            MorphStyle.WATER_RIPPLE -> {
                val rippleBoost = 1f + sin(p * 5f * PI).toFloat() * 0.04f * env * inten
                val r = maxR * p * rippleBoost
                clipPath.addOval(Rect(cx - r, cy - r, cx + r, cy + r))
                tintColor = Color(0xFF73CCFF)
                tintAlpha = 0.16f * env
            }
            MorphStyle.VORTEX_SWIRL -> {
                val r = maxR * p * 1.04f
                clipPath.addOval(Rect(cx - r, cy - r, cx + r, cy + r))
                val angle = (1f - p) * (20f * inten) * env
                clipPath(clipPath) {
                    if (angle > 0.05f) {
                        rotate(degrees = angle, pivot = Offset(cx, cy)) {
                            drawCoverBitmap(nextImage, w, h, alpha = 1f)
                        }
                    } else {
                        drawCoverBitmap(nextImage, w, h, alpha = 1f)
                    }
                }
                if (showEdgeGlow && tintAlpha > 0.01f) {
                    drawEdgeGlowSweep(w, p, Color(0xFFA673FF), tintAlpha)
                }
                return@Canvas
            }
            MorphStyle.LIQUID_GLASS -> {
                buildWaveFrontPath(
                    path = clipPath,
                    w = w,
                    h = h,
                    p = p,
                    env = env,
                    ampRatio = 0.05f * inten,
                    freq = 8f,
                    tilt = 0.35f
                )
                tintColor = Color(0xFFD8F3FF)
                tintAlpha = 0.20f * env
            }
            MorphStyle.INK_BLEED -> {
                val spread = 0.85f + 0.18f * inten
                val r1 = maxR * p * 1.15f
                val r2 = maxR * (p - 0.08f).coerceAtLeast(0f) * spread
                clipPath.addOval(Rect(cx - r1, cy - r1, cx + r1, cy + r1))
                clipPath.addOval(Rect(w * 0.2f - r2, h * 0.3f - r2, w * 0.2f + r2, h * 0.3f + r2))
                clipPath.addOval(Rect(w * 0.8f - r2, h * 0.7f - r2, w * 0.8f + r2, h * 0.7f + r2))
                tintAlpha = 0f
            }
            MorphStyle.PIXEL_MELT, MorphStyle.CHECKER_MELT -> {
                val cols = if (morphStyle == MorphStyle.PIXEL_MELT) 8 else 5
                val rows = if (morphStyle == MorphStyle.PIXEL_MELT) 6 else 4
                val cw = w / cols
                val ch = h / rows
                val stagger = 0.35f + 0.2f * inten.coerceAtMost(1f)
                val span = (1f - stagger).coerceAtLeast(0.35f)
                for (r in 0 until rows) {
                    for (c in 0 until cols) {
                        val delay = ((r + c).toFloat() / (cols + rows)) * stagger
                        val lp = ((p - delay) / span).coerceIn(0f, 1f)
                        if (lp > 0.02f) {
                            val halfW = cw * 0.5f * lp + 1f
                            val halfH = ch * 0.5f * lp + 1f
                            val tx = (c + 0.5f) * cw
                            val ty = (r + 0.5f) * ch
                            clipPath.addRect(Rect(tx - halfW, ty - halfH, tx + halfW, ty + halfH))
                        }
                    }
                }
            }
            MorphStyle.WAVE_CURTAIN -> {
                val halfSpan = (w * 0.52f) * p
                val sway = w * 0.04f * env * inten
                val left = (cx - halfSpan - sway).coerceAtLeast(0f)
                val right = (cx + halfSpan + sway).coerceAtMost(w)
                clipPath.addRect(Rect(left, 0f, right, h))
            }
            MorphStyle.RADIAL_BLOOM -> {
                val depth = 0.14f + 0.14f * inten.coerceAtMost(1.2f)
                val radiusScale = 1f / (1f - 2f * depth).coerceAtLeast(0.35f)
                buildStarPolygonPath(
                    path = clipPath,
                    cx = cx,
                    cy = cy,
                    radius = maxR * p * radiusScale,
                    lobes = 7,
                    depth = depth,
                    phase = p * (1.2f + 1.8f * inten)
                )
                tintColor = Color(0xFFFF9EC7)
            }
            MorphStyle.HEAT_HAZE -> {
                val baseY = h * (1f - p * 1.12f)
                val amp = w * 0.04f * env * inten
                clipPath.moveTo(0f, h)
                val steps = 12
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val x = t * w
                    val haze = if (amp > 0.01f) sin((t * 6.0 + p * 3.0) * PI).toFloat() * amp else 0f
                    clipPath.lineTo(x, (baseY + haze).coerceIn(0f, h))
                }
                clipPath.lineTo(w, h)
                clipPath.close()
                tintColor = Color(0xFFFFAD47)
                tintAlpha = 0.16f * env
            }
            MorphStyle.GLITCH_WAVE -> {
                val bands = 10
                val bh = h / bands
                val jitter = (0.04f + 0.08f * inten) * env
                for (i in 0 until bands) {
                    val sign = if (i % 2 == 0) 1f else -0.6f
                    val xEnd = ((p + sign * jitter) * w).coerceIn(0f, w)
                    clipPath.addRect(Rect(0f, i * bh, xEnd, (i + 1) * bh + 1f))
                }
            }
            MorphStyle.DIAMOND_MORPH -> {
                val rx = w * 1.08f * p
                val ry = h * 1.08f * p
                clipPath.moveTo(cx, cy - ry)
                clipPath.lineTo(cx + rx, cy)
                clipPath.lineTo(cx, cy + ry)
                clipPath.lineTo(cx - rx, cy)
                clipPath.close()
                tintColor = Color(0xFF8CE6FF)
            }
            MorphStyle.SPIRAL_WIPE -> {
                val depth = 0.12f + 0.10f * inten.coerceAtMost(1.2f)
                val radiusScale = 1f / (1f - 2f * depth).coerceAtLeast(0.4f)
                buildStarPolygonPath(
                    path = clipPath,
                    cx = cx,
                    cy = cy,
                    radius = maxR * p * radiusScale,
                    lobes = 3,
                    depth = depth,
                    phase = p * (2.5f + 3.0f * inten)
                )
                tintColor = Color(0xFFBF8CFF)
            }
            MorphStyle.BUBBLE_RISE -> {
                for (idx in BUBBLE_X_FRACTIONS.indices) {
                    val fx = BUBBLE_X_FRACTIONS[idx]
                    val fy = BUBBLE_Y_FRACTIONS[idx]
                    val delay = idx * 0.045f
                    val lp = ((p - delay) / 0.72f).coerceIn(0f, 1f)
                    val r = maxR * 1.15f * lp
                    val lift = p * (0.12f + 0.16f * inten)
                    val y = (fy - lift) * h
                    clipPath.addOval(Rect(fx * w - r, y - r, fx * w + r, y + r))
                }
                tintColor = Color(0xFF99EBFF)
            }
            MorphStyle.WIND_DRIFT -> {
                buildWaveFrontPath(
                    path = clipPath,
                    w = w,
                    h = h,
                    p = p,
                    env = env,
                    ampRatio = 0.10f * inten,
                    freq = 9f,
                    tilt = 0f
                )
            }
            MorphStyle.STARBURST -> {
                val depth = 0.24f + 0.18f * inten.coerceAtMost(1.0f)
                val radiusScale = 1f / (1f - 2f * depth).coerceAtLeast(0.28f)
                buildStarPolygonPath(
                    path = clipPath,
                    cx = cx,
                    cy = cy,
                    radius = maxR * p * radiusScale,
                    lobes = 5,
                    depth = depth,
                    phase = p * (0.8f + 1.4f * inten)
                )
                tintColor = Color(0xFFFFD959)
                tintAlpha = 0.18f * env
            }
            MorphStyle.MELTING_DRIP -> {
                val steps = 16
                val dripAmp = h * 0.26f * env * inten
                clipPath.moveTo(0f, 0f)
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val x = t * w
                    val drip = if (dripAmp > 0.01f) {
                        (sin(t * 14.0) * 0.5 + 0.5).toFloat() * dripAmp
                    } else {
                        0f
                    }
                    val y = (p * h * 1.12f + drip).coerceIn(0f, h)
                    clipPath.lineTo(x, y)
                }
                clipPath.lineTo(w, 0f)
                clipPath.close()
            }
            MorphStyle.PORTAL_ZOOM -> {
                val r = maxR * p
                clipPath.addOval(Rect(cx - r, cy - r, cx + r, cy + r))
                val zoom = 1f + (1f - p) * (0.14f * inten)
                clipPath(clipPath) {
                    if (zoom > 1.005f) {
                        scale(scale = zoom, pivot = Offset(cx, cy)) {
                            drawCoverBitmap(nextImage, w, h, alpha = 1f)
                        }
                    } else {
                        drawCoverBitmap(nextImage, w, h, alpha = 1f)
                    }
                }
                if (showEdgeGlow && tintAlpha > 0.01f) {
                    drawEdgeGlowSweep(w, p, Color(0xFF73A6FF), tintAlpha)
                }
                return@Canvas
            }
        }

        clipPath(clipPath) {
            drawCoverBitmap(nextImage, w, h, alpha = 1f)
        }

        if (showEdgeGlow && tintAlpha > 0.01f) {
            drawEdgeGlowSweep(w, p, tintColor, tintAlpha)
        }
    }
}

private fun DrawScope.drawEdgeGlowSweep(w: Float, p: Float, color: Color, alpha: Float) {
    val sweepX = w * (p * 1.4f - 0.2f)
    drawRect(
        brush = Brush.horizontalGradient(
            colors = listOf(Color.Transparent, color.copy(alpha = alpha), Color.Transparent),
            startX = (sweepX - w * 0.2f).coerceAtLeast(0f),
            endX = (sweepX + w * 0.2f).coerceAtMost(w)
        )
    )
}

private fun buildWaveFrontPath(
    path: Path,
    w: Float,
    h: Float,
    p: Float,
    env: Float,
    ampRatio: Float,
    freq: Float,
    tilt: Float
) {
    val tiltSpan = h * kotlin.math.abs(tilt)
    val amp = w * ampRatio * env
    val frontBaseX = (w + tiltSpan + amp * 2f) * p - (tiltSpan * 0.5f + amp)
    val steps = 16
    path.moveTo(0f, 0f)
    for (i in 0..steps) {
        val t = i.toFloat() / steps
        val y = t * h
        val ripple = if (amp > 0.01f) sin((t * freq + p * 2.2f) * PI).toFloat() * amp else 0f
        val diag = (t - 0.5f) * (h * tilt)
        path.lineTo((frontBaseX + diag + ripple).coerceIn(0f, w), y)
    }
    path.lineTo(0f, h)
    path.close()
}

private fun buildHeartPath(path: Path, cx: Float, cy: Float, scale: Float) {
    if (scale <= 0.01f) return
    val steps = 36
    val factor = scale * 0.1f
    for (i in 0..steps) {
        val t = (i.toFloat() / steps) * (2.0 * PI)
        val sinT = sin(t)
        val x = 16.0 * sinT * sinT * sinT
        val y = -(13.0 * cos(t) - 5.0 * cos(2.0 * t) - 2.0 * cos(3.0 * t) - cos(4.0 * t))
        val px = cx + (x * factor).toFloat()
        val py = cy + (y * factor).toFloat()
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
}

private fun buildStarPolygonPath(
    path: Path,
    cx: Float,
    cy: Float,
    radius: Float,
    lobes: Int,
    depth: Float,
    phase: Float
) {
    if (radius <= 0.5f) return
    val steps = 40
    for (i in 0..steps) {
        val a = (i.toFloat() / steps) * (2.0 * PI).toFloat()
        val r = radius * (1f - depth + depth * cos((a + phase) * lobes))
        val px = cx + cos(a) * r
        val py = cy + sin(a) * r
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
}

internal fun DrawScope.drawCoverBitmap(
    image: ImageBitmap,
    targetW: Float,
    targetH: Float,
    alpha: Float
) {
    val srcW = image.width.toFloat().coerceAtLeast(1f)
    val srcH = image.height.toFloat().coerceAtLeast(1f)
    val targetAspect = targetW.coerceAtLeast(1f) / targetH.coerceAtLeast(1f)
    val srcAspect = srcW / srcH
    val srcOffset: IntOffset
    val srcSize: IntSize
    if (srcAspect > targetAspect) {
        val cropW = (srcH * targetAspect).roundToInt().coerceIn(1, image.width)
        val x = ((image.width - cropW) / 2).coerceAtLeast(0)
        srcOffset = IntOffset(x, 0)
        srcSize = IntSize(cropW, image.height)
    } else {
        val cropH = (srcW / targetAspect).roundToInt().coerceIn(1, image.height)
        val y = ((image.height - cropH) / 2).coerceAtLeast(0)
        srcOffset = IntOffset(0, y)
        srcSize = IntSize(image.width, cropH)
    }
    drawImage(
        image = image,
        srcOffset = srcOffset,
        srcSize = srcSize,
        dstOffset = IntOffset.Zero,
        dstSize = IntSize(targetW.roundToInt().coerceAtLeast(1), targetH.roundToInt().coerceAtLeast(1)),
        alpha = alpha
    )
}
