package com.example.util

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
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
 * Adds D-pad focus and mouse-hover glow + subtle scale enlargement ONLY on Android TV / TV OS.
 * Strictly returns the original modifier unchanged on mobile devices so phone UI is untouched.
 */
fun Modifier.tvFocusGlow(
    shape: Shape = RoundedCornerShape(12.dp),
    glowColor: Color = Color(0xFFE50914),
    focusedScale: Float = 1.07f,
    borderWidth: Dp = 2.5.dp
): Modifier = composed {
    if (!LocalIsTv.current) return@composed this
    var isFocused by remember { mutableStateOf(false) }
    var isHovered by remember { mutableStateOf(false) }
    val active = isFocused || isHovered
    val scale by animateFloatAsState(
        targetValue = if (active) focusedScale else 1f,
        animationSpec = tween(durationMillis = 160),
        label = "tv_focus_scale"
    )
    this
        .zIndex(if (active) 2f else 0f)
        .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    when (event.type) {
                        PointerEventType.Enter -> isHovered = true
                        PointerEventType.Exit -> isHovered = false
                        else -> Unit
                    }
                }
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(
            if (active) {
                Modifier
                    .shadow(
                        elevation = 16.dp,
                        shape = shape,
                        ambientColor = glowColor,
                        spotColor = glowColor
                    )
                    .border(
                        width = borderWidth,
                        color = glowColor.copy(alpha = 0.95f),
                        shape = shape
                    )
            } else {
                Modifier
            }
        )
}

