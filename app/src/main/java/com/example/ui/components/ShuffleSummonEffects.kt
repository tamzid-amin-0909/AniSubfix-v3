package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Monotonic continuous clock in seconds with frame-delta clamping so glow rays, orbital rings,
 * and sparkles never jump, pause, or reset like a looping GIF.
 */
@Composable
fun rememberContinuousTimeSec(paused: Boolean = false): Float {
    var timeSec by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(paused) {
        if (paused) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    timeSec += dt
                }
                lastNanos = frameNanos
            }
        }
    }
    return timeSec
}

private data class SparkleSeed(
    val baseAngle: Float,
    val orbitSpeed: Float,
    val baseRadius: Float,
    val radialAmp: Float,
    val radialFreq: Float,
    val phaseOffset: Float,
    val sizeDp: Float
)

/**
 * Seamless ambient Canvas backdrop for Shuffle and Details rarity glow:
 * continuous rotating starburst rays, smooth orbital energy rings, and breathing sparkles.
 */
@Composable
fun ShuffleEnergyBackdrop(
    rarity: ShuffleRarity,
    timeSec: Float,
    intensity: Float,
    centerYFraction: Float = 0.46f,
    modifier: Modifier = Modifier
) {
    val particles = remember {
        val rng = Random(42)
        List(26) {
            SparkleSeed(
                baseAngle = rng.nextFloat() * (2f * PI.toFloat()),
                orbitSpeed = (if (it % 2 == 0) 1f else -1f) * (0.14f + rng.nextFloat() * 0.16f),
                baseRadius = 0.28f + rng.nextFloat() * 0.36f,
                radialAmp = 0.03f + rng.nextFloat() * 0.05f,
                radialFreq = 0.8f + rng.nextFloat() * 1.1f,
                phaseOffset = rng.nextFloat() * (2f * PI.toFloat()),
                sizeDp = 2.4f + rng.nextFloat() * 4.2f
            )
        }
    }
    val diamondPath = remember { Path() }

    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height * centerYFraction
        val maxR = size.minDimension * 0.76f
        val alphaBoost = intensity.coerceIn(0f, 1f)
        val breathe = 0.92f + 0.08f * sin(timeSec * 1.7f)

        // Deep vivid glowing core aura + wide smooth secondary color wash
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    rarity.primaryColor.copy(alpha = 0.44f * alphaBoost * breathe),
                    rarity.glowColor.copy(alpha = 0.34f * alphaBoost * breathe),
                    rarity.secondaryColor.copy(alpha = 0.16f * alphaBoost),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = maxR * 1.15f
            ),
            radius = maxR * 1.15f,
            center = Offset(cx, cy)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    rarity.glowColor.copy(alpha = 0.56f * alphaBoost * breathe),
                    rarity.primaryColor.copy(alpha = 0.28f * alphaBoost),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = maxR * 0.78f
            ),
            radius = maxR * 0.78f,
            center = Offset(cx, cy)
        )

        // Continuous unbounded ray rotation (never wraps or snaps!) with soft outer color glow
        val rayCount = 18
        val raySpin = timeSec * 13f
        for (i in 0 until rayCount) {
            val deg = (i * (360f / rayCount)) + raySpin
            val rad = deg * (PI / 180.0)
            val isPrimary = i % 2 == 0
            val lenPulse = 0.96f + 0.06f * sin(timeSec * 1.4f + i * 0.7f)
            val len = maxR * (if (isPrimary) 1.12f else 0.84f) * lenPulse
            val ex = cx + (len * cos(rad)).toFloat()
            val ey = cy + (len * sin(rad)).toFloat()
            if (isPrimary) {
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            rarity.glowColor.copy(alpha = 0.26f * alphaBoost),
                            rarity.secondaryColor.copy(alpha = 0.10f * alphaBoost),
                            Color.Transparent
                        ),
                        start = Offset(cx, cy),
                        end = Offset(ex, ey)
                    ),
                    start = Offset(cx, cy),
                    end = Offset(ex, ey),
                    strokeWidth = 11.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            val strokeW = (if (isPrimary) 4.2.dp else 2.2.dp).toPx()
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(
                        rarity.primaryColor.copy(alpha = (if (isPrimary) 0.74f else 0.42f) * alphaBoost),
                        rarity.glowColor.copy(alpha = (if (isPrimary) 0.34f else 0.18f) * alphaBoost),
                        Color.Transparent
                    ),
                    start = Offset(cx, cy),
                    end = Offset(ex, ey)
                ),
                start = Offset(cx, cy),
                end = Offset(ex, ey),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }

        // Smooth continuous orbital energy rings with richer color clarity
        val ringScale = 0.92f + 0.06f * sin(timeSec * 1.9f)
        rotate(degrees = -18f + timeSec * 24f, pivot = Offset(cx, cy)) {
            drawOval(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color.Transparent,
                        rarity.glowColor.copy(alpha = 0.38f * alphaBoost),
                        rarity.primaryColor.copy(alpha = 0.82f * alphaBoost),
                        rarity.secondaryColor.copy(alpha = 0.46f * alphaBoost),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy)
                ),
                topLeft = Offset(cx - maxR * 0.62f * ringScale, cy - maxR * 0.25f * ringScale),
                size = Size(maxR * 1.24f * ringScale, maxR * 0.50f * ringScale),
                style = Stroke(width = 4.dp.toPx())
            )
        }
        rotate(degrees = 24f - timeSec * 19f, pivot = Offset(cx, cy)) {
            drawOval(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color.Transparent,
                        rarity.primaryColor.copy(alpha = 0.62f * alphaBoost),
                        rarity.glowColor.copy(alpha = 0.28f * alphaBoost),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy)
                ),
                topLeft = Offset(cx - maxR * 0.54f * ringScale, cy - maxR * 0.29f * ringScale),
                size = Size(maxR * 1.08f * ringScale, maxR * 0.58f * ringScale),
                style = Stroke(width = 2.4.dp.toPx())
            )
        }

        // Continuously orbiting & twinkling diamond sparkles
        particles.forEachIndexed { idx, p ->
            val radius = maxR * (p.baseRadius + p.radialAmp * sin(timeSec * p.radialFreq + p.phaseOffset))
            val angle = p.baseAngle + timeSec * p.orbitSpeed
            val px = cx + radius * cos(angle)
            val py = cy + radius * sin(angle)
            val twinkle = 0.5f + 0.5f * sin(timeSec * (1.8f + p.radialFreq) + p.phaseOffset)
            val s = p.sizeDp.dp.toPx() * (0.72f + 0.38f * twinkle)
            diamondPath.reset()
            diamondPath.moveTo(px, py - s)
            diamondPath.lineTo(px + s * 0.65f, py)
            diamondPath.lineTo(px, py + s)
            diamondPath.lineTo(px - s * 0.65f, py)
            diamondPath.close()
            val pAlpha = (0.28f + 0.72f * twinkle) * alphaBoost
            drawPath(
                path = diamondPath,
                color = (if (idx % 3 == 0) Color.White else rarity.primaryColor).copy(alpha = pAlpha)
            )
        }
    }
}

private data class StaticStarPoint(
    val xFraction: Float,
    val yFraction: Float,
    val sizeDp: Float,
    val alpha: Float
)

/**
 * Calm static rarity overlay for Details backdrop: soft low-intensity color glow fading inward
 * from the outer borders toward the transparent middle, paired with stationary diamond stars.
 * Intentionally excludes nucleus/orbital rings, starburst rays, and moving/blinking motion.
 */
@Composable
fun DetailRarityAmbientOverlay(
    rarity: ShuffleRarity,
    modifier: Modifier = Modifier
) {
    val staticStars = remember {
        listOf(
            StaticStarPoint(0.08f, 0.26f, 4.2f, 0.62f),
            StaticStarPoint(0.16f, 0.52f, 3.0f, 0.44f),
            StaticStarPoint(0.09f, 0.74f, 3.6f, 0.52f),
            StaticStarPoint(0.24f, 0.19f, 2.8f, 0.36f),
            StaticStarPoint(0.76f, 0.20f, 2.8f, 0.36f),
            StaticStarPoint(0.91f, 0.29f, 4.4f, 0.64f),
            StaticStarPoint(0.84f, 0.56f, 3.2f, 0.46f),
            StaticStarPoint(0.92f, 0.76f, 3.8f, 0.54f),
            StaticStarPoint(0.29f, 0.86f, 2.6f, 0.34f),
            StaticStarPoint(0.72f, 0.85f, 3.0f, 0.40f)
        )
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Left border fading smoothly inward to transparent middle
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    rarity.glowColor.copy(alpha = 0.24f),
                    rarity.secondaryColor.copy(alpha = 0.08f),
                    Color.Transparent
                ),
                startX = 0f,
                endX = w * 0.42f
            ),
            size = Size(w * 0.42f, h)
        )

        // Right border fading smoothly inward to transparent middle
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    rarity.secondaryColor.copy(alpha = 0.08f),
                    rarity.glowColor.copy(alpha = 0.24f)
                ),
                startX = w * 0.58f,
                endX = w
            ),
            topLeft = Offset(w * 0.58f, 0f),
            size = Size(w * 0.42f, h)
        )

        // Top border fading gently downward to transparent middle
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    rarity.glowColor.copy(alpha = 0.20f),
                    rarity.secondaryColor.copy(alpha = 0.06f),
                    Color.Transparent
                ),
                startY = 0f,
                endY = h * 0.40f
            ),
            size = Size(w, h * 0.40f)
        )

        // Bottom edge gentle glow above the accent bar fading upward to transparent middle
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    rarity.secondaryColor.copy(alpha = 0.10f),
                    rarity.glowColor.copy(alpha = 0.28f)
                ),
                startY = h * 0.60f,
                endY = h
            ),
            topLeft = Offset(0f, h * 0.60f),
            size = Size(w, h * 0.40f)
        )

        // Stationary diamond stars near the outer borders (no movement or blinking)
        staticStars.forEachIndexed { idx, star ->
            val px = w * star.xFraction
            val py = h * star.yFraction
            val s = star.sizeDp.dp.toPx()
            val haloR = s * 2.2f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        rarity.glowColor.copy(alpha = star.alpha * 0.45f),
                        Color.Transparent
                    ),
                    center = Offset(px, py),
                    radius = haloR
                ),
                radius = haloR,
                center = Offset(px, py)
            )
            val diamond = Path().apply {
                moveTo(px, py - s)
                lineTo(px + s * 0.62f, py)
                lineTo(px, py + s)
                lineTo(px - s * 0.62f, py)
                close()
            }
            drawPath(
                path = diamond,
                color = (if (idx % 3 == 0) Color.White.copy(alpha = star.alpha * 0.9f) else rarity.primaryColor.copy(alpha = star.alpha))
            )
        }
    }
}

/**
 * Glowing "?" mystery card displayed during the Shuffle card-opening animation.
 */
@Composable
fun MysterySummonCard(
    rarity: ShuffleRarity,
    showMysteryRarity: Boolean,
    timeSec: Float,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(20.dp)
    val borderBrush = Brush.linearGradient(
        colors = listOf(rarity.primaryColor, Color.White.copy(alpha = 0.85f), rarity.secondaryColor)
    )
    Box(
        modifier = modifier
            .clip(cardShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        rarity.secondaryColor.copy(alpha = 0.28f),
                        Color(0xFF0E0B18),
                        rarity.primaryColor.copy(alpha = 0.22f)
                    )
                )
            )
            .border(width = 2.5.dp, brush = borderBrush, shape = cardShape)
    ) {
        // Subtle inner neon frame + smooth continuous diagonal sheen pass
        Canvas(modifier = Modifier.fillMaxSize()) {
            val inset = 9.dp.toPx()
            drawRoundRect(
                color = rarity.primaryColor.copy(alpha = 0.45f),
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2f, size.height - inset * 2f),
                cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                style = Stroke(width = 1.2.dp.toPx())
            )
            // Continuous sine sheen oscillating smoothly without jumping
            val sweepNorm = 0.5f - 0.5f * cos(timeSec * 1.9f)
            val sweepX = size.width * (-0.35f + sweepNorm * 1.7f)
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.17f),
                        Color.Transparent
                    ),
                    start = Offset(sweepX - 50f, 0f),
                    end = Offset(sweepX + 50f, 0f)
                ),
                start = Offset(sweepX - 40f, 0f),
                end = Offset(sweepX + 60f, size.height),
                strokeWidth = 64.dp.toPx()
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "?",
                fontSize = 86.sp,
                fontWeight = FontWeight.Black,
                color = rarity.primaryColor.copy(alpha = 0.96f)
            )
            if (showMysteryRarity) {
                Spacer(modifier = Modifier.height(10.dp))
                RarityBadgePill(rarity = rarity, compact = false)
            }
        }
    }
}

@Composable
fun OpeningStatusPill(
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(100.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(Color(0xD9101218))
            .border(1.dp, accentColor.copy(alpha = 0.55f), shape)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        RarityStarIcon(
            color = accentColor,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
