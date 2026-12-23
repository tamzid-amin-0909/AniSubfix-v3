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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.example.data.local.MorphStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Smooth Canvas-based fallback for Android 7–12 (API 24–32) implementing visually distinct
 * clips, sweeps, and shimmer accents for every [MorphStyle] when AGSL RuntimeShader is unavailable.
 */
@Composable
internal fun LegacyMorphCanvas(
    prevImage: ImageBitmap,
    nextImage: ImageBitmap,
    progress: Float,
    morphStyle: MorphStyle,
    modifier: Modifier = Modifier
) {
    val clipPath = remember { Path() }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val maxR = hypot(w, h) * 0.65f
        val p = progress.coerceIn(0f, 1f)
        val env = LiquidMorphMath.waveEnvelope(p)

        drawCoverBitmap(prevImage, w, h, alpha = (1f - p * 0.15f).coerceIn(0f, 1f))
        clipPath.reset()

        var tintColor = Color.White
        var tintAlpha = 0.12f * env

        when (morphStyle) {
            MorphStyle.OFF -> Unit
            MorphStyle.LOVE_HEART -> {
                val pulse = 1f + sin(p * 4f * PI).toFloat() * 0.06f * env
                val s = (min(w, h) * 0.085f) * (p * 1.45f) * pulse
                buildHeartPath(clipPath, cx, cy, s)
                tintColor = Color(0xFFF2407A)
                tintAlpha = 0.18f * env
            }
            MorphStyle.LIQUID_WAVE -> {
                buildWaveFrontPath(clipPath, w, h, p, env, ampRatio = 0.09f, freq = 4.5f, tilt = -0.26f)
            }
            MorphStyle.LAVA_FLOW -> {
                val baseY = h * (1f - p * 1.2f)
                clipPath.moveTo(0f, h)
                val steps = 20
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val x = t * w
                    val blob = sin((t * 3.5 + p * 1.8) * PI).toFloat() * h * 0.12f * env
                    clipPath.lineTo(x, (baseY + blob).coerceIn(0f, h))
                }
                clipPath.lineTo(w, h)
                clipPath.close()
                tintColor = Color(0xFFFF6B1A)
                tintAlpha = 0.22f * env
            }
            MorphStyle.WATER_RIPPLE -> {
                val r = maxR * p
                clipPath.addOval(Rect(cx - r, cy - r, cx + r, cy + r))
                tintColor = Color(0xFF73CCFF)
                tintAlpha = 0.16f * env
            }
            MorphStyle.VORTEX_SWIRL -> {
                val r = maxR * p * 1.05f
                clipPath.addOval(Rect(cx - r, cy - r, cx + r, cy + r))
                clipPath(clipPath) {
                    rotate(degrees = (1f - p) * 24f * env, pivot = Offset(cx, cy)) {
                        drawCoverBitmap(nextImage, w, h, alpha = (0.3f + p * 0.7f).coerceIn(0f, 1f))
                    }
                }
                return@Canvas
            }
            MorphStyle.LIQUID_GLASS -> {
                buildWaveFrontPath(clipPath, w, h, p, env, ampRatio = 0.04f, freq = 8f, tilt = 0.35f)
                tintColor = Color(0xFFD8F3FF)
                tintAlpha = 0.20f * env
            }
            MorphStyle.INK_BLEED -> {
                val r1 = maxR * p * 0.85f
                val r2 = maxR * (p - 0.1f).coerceAtLeast(0f) * 0.75f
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
                for (r in 0 until rows) {
                    for (c in 0 until cols) {
                        val delay = ((r + c).toFloat() / (cols + rows)) * 0.55f
                        val lp = ((p - delay) / 0.45f).coerceIn(0f, 1f)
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
                clipPath.addRect(Rect(cx - halfSpan, 0f, cx + halfSpan, h))
            }
            MorphStyle.RADIAL_BLOOM -> {
                buildStarPolygonPath(clipPath, cx, cy, maxR * p, lobes = 7, depth = 0.24f, phase = p * 2.5f)
                tintColor = Color(0xFFFF9EC7)
            }
            MorphStyle.HEAT_HAZE -> {
                val baseY = h * (1f - p * 1.15f)
                clipPath.addRect(Rect(0f, baseY.coerceIn(0f, h), w, h))
                tintColor = Color(0xFFFFAD47)
                tintAlpha = 0.16f * env
            }
            MorphStyle.GLITCH_WAVE -> {
                val bands = 12
                val bh = h / bands
                for (i in 0 until bands) {
                    val off = (if (i % 2 == 0) 0.12f else -0.06f) * sin(p * PI).toFloat()
                    val xEnd = ((p + off) * w).coerceIn(0f, w)
                    clipPath.addRect(Rect(0f, i * bh, xEnd, (i + 1) * bh + 1f))
                }
            }
            MorphStyle.DIAMOND_MORPH -> {
                val rx = w * 0.95f * p
                val ry = h * 0.95f * p
                clipPath.moveTo(cx, cy - ry)
                clipPath.lineTo(cx + rx, cy)
                clipPath.lineTo(cx, cy + ry)
                clipPath.lineTo(cx - rx, cy)
                clipPath.close()
                tintColor = Color(0xFF8CE6FF)
            }
            MorphStyle.SPIRAL_WIPE -> {
                val r = maxR * p
                buildStarPolygonPath(clipPath, cx, cy, r, lobes = 3, depth = 0.18f, phase = p * 5f)
                tintColor = Color(0xFFBF8CFF)
            }
            MorphStyle.BUBBLE_RISE -> {
                val centers = listOf(
                    0.2f to 0.8f, 0.5f to 0.65f, 0.8f to 0.78f,
                    0.35f to 0.35f, 0.7f to 0.32f, 0.5f to 0.5f
                )
                centers.forEachIndexed { idx, (fx, fy) ->
                    val delay = idx * 0.06f
                    val lp = ((p - delay) / 0.65f).coerceIn(0f, 1f)
                    val r = maxR * 0.85f * lp
                    val y = (fy - p * 0.25f) * h
                    clipPath.addOval(Rect(fx * w - r, y - r, fx * w + r, y + r))
                }
                tintColor = Color(0xFF99EBFF)
            }
            MorphStyle.WIND_DRIFT -> {
                buildWaveFrontPath(clipPath, w, h, p, env, ampRatio = 0.12f, freq = 9f, tilt = 0f)
            }
            MorphStyle.STARBURST -> {
                buildStarPolygonPath(clipPath, cx, cy, maxR * p * 1.15f, lobes = 5, depth = 0.45f, phase = p * 1.8f)
                tintColor = Color(0xFFFFD959)
                tintAlpha = 0.18f * env
            }
            MorphStyle.MELTING_DRIP -> {
                val steps = 20
                clipPath.moveTo(0f, 0f)
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val x = t * w
                    val drip = (sin(t * 14.0) * 0.5 + 0.5).toFloat() * h * 0.28f * env
                    val y = (p * h * 1.18f + drip).coerceIn(0f, h)
                    clipPath.lineTo(x, y)
                }
                clipPath.lineTo(w, 0f)
                clipPath.close()
            }
            MorphStyle.PORTAL_ZOOM -> {
                val r = maxR * p
                clipPath.addOval(Rect(cx - r, cy - r, cx + r, cy + r))
                tintColor = Color(0xFF73A6FF)
            }
        }

        clipPath(clipPath) {
            drawCoverBitmap(nextImage, w, h, alpha = (0.35f + p * 0.65f).coerceIn(0f, 1f))
        }

        if (tintAlpha > 0.01f) {
            val sweepX = w * (p * 1.4f - 0.2f)
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, tintColor.copy(alpha = tintAlpha), Color.Transparent),
                    startX = (sweepX - w * 0.2f).coerceAtLeast(0f),
                    endX = (sweepX + w * 0.2f).coerceAtMost(w)
                )
            )
        }
    }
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
    val frontBaseX = (w + h * 0.35f) * p - h * 0.175f
    val amp = w * ampRatio * env
    val steps = 18
    path.moveTo(0f, 0f)
    for (i in 0..steps) {
        val t = i.toFloat() / steps
        val y = t * h
        val ripple = sin((t * freq + p * 2.2f) * PI).toFloat() * amp
        val diag = (t - 0.5f) * (h * tilt)
        path.lineTo((frontBaseX + diag + ripple).coerceIn(0f, w), y)
    }
    path.lineTo(0f, h)
    path.close()
}

private fun buildHeartPath(path: Path, cx: Float, cy: Float, scale: Float) {
    if (scale <= 0.01f) return
    val steps = 40
    for (i in 0..steps) {
        val t = (i.toFloat() / steps) * (2.0 * PI)
        val x = 16.0 * sin(t) * sin(t) * sin(t)
        val y = -(13.0 * cos(t) - 5.0 * cos(2.0 * t) - 2.0 * cos(3.0 * t) - cos(4.0 * t))
        val px = cx + (x * scale * 0.1f).toFloat()
        val py = cy + (y * scale * 0.1f).toFloat()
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
    val steps = 48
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
