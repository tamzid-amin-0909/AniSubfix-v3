package com.example.util

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

val LocalIsTv = staticCompositionLocalOf { false }

object TvUtils {
    const val TV_DENSITY_SCALE = 0.84f
    const val TV_FONT_SCALE = 0.90f

    fun isTelevisionMode(
        uiModeType: Int,
        hasLeanback: Boolean,
        hasTelevisionFeature: Boolean
    ): Boolean {
        return uiModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            hasLeanback ||
            hasTelevisionFeature
    }

    @Suppress("DEPRECATION")
    fun isAndroidTv(context: Context): Boolean {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val uiModeType = uiModeManager?.currentModeType ?: Configuration.UI_MODE_TYPE_NORMAL
        val pm = context.packageManager
        val hasLeanback = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        val hasTelevisionFeature = pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION)
        return isTelevisionMode(
            uiModeType = uiModeType,
            hasLeanback = hasLeanback,
            hasTelevisionFeature = hasTelevisionFeature
        )
    }

    fun tvScaleDensity(base: Density): Density {
        return Density(
            density = (base.density * TV_DENSITY_SCALE).coerceAtLeast(1f),
            fontScale = (base.fontScale * TV_FONT_SCALE).coerceAtLeast(0.75f)
        )
    }
}

/**
 * Adds D-pad focus and mouse/air-mouse hover glowing border + subtle scale enlargement ONLY on
 * Android TV / TV OS. Draws the glow halo, vivid outer border, and crisp white inner core ON TOP
 * of child content so it is never hidden behind images, opaque backgrounds, or clip modifiers.
 * Strictly returns the original modifier unchanged on mobile devices so phone UI is untouched.
 */
fun Modifier.tvFocusGlow(
    shape: Shape = RoundedCornerShape(12.dp),
    glowColor: Color = Color(0xFFE50914),
    focusedScale: Float = 1.07f,
    borderWidth: Dp = 3.dp
): Modifier = composed {
    if (!LocalIsTv.current) return@composed this
    var isFocused by remember { mutableStateOf(false) }
    var isHovered by remember { mutableStateOf(false) }
    val active = isFocused || isHovered
    val scale by animateFloatAsState(
        targetValue = if (active) focusedScale else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "tv_focus_scale"
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "tv_focus_glow_alpha"
    )
    this
        .zIndex(if (active) 4f else 0f)
        .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                    when (event.type) {
                        PointerEventType.Enter,
                        PointerEventType.Move -> if (!isHovered) isHovered = true
                        PointerEventType.Exit -> if (isHovered) isHovered = false
                        else -> Unit
                    }
                }
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            drawContent()
            val alpha = glowAlpha
            if (alpha > 0.01f) {
                val outline = shape.createOutline(size, layoutDirection, this)
                val baseStrokePx = borderWidth.toPx()
                // Subtle luminous fill wash so focused item pops immediately
                drawOutline(
                    outline = outline,
                    color = glowColor.copy(alpha = 0.09f * alpha)
                )
                // Soft layered outer glow halo (works reliably on all Android API levels / TV GPUs)
                drawOutline(
                    outline = outline,
                    color = glowColor.copy(alpha = 0.20f * alpha),
                    style = Stroke(width = baseStrokePx + 10.dp.toPx())
                )
                drawOutline(
                    outline = outline,
                    color = glowColor.copy(alpha = 0.40f * alpha),
                    style = Stroke(width = baseStrokePx + 5.dp.toPx())
                )
                // Crisp vivid main glowing border
                drawOutline(
                    outline = outline,
                    color = glowColor.copy(alpha = alpha),
                    style = Stroke(width = baseStrokePx)
                )
                // Bright high-contrast inner white hairline so even AniLabRed buttons glow crisply
                drawOutline(
                    outline = outline,
                    color = Color.White.copy(alpha = 0.90f * alpha),
                    style = Stroke(width = 1.25.dp.toPx())
                )
            }
        }
}
