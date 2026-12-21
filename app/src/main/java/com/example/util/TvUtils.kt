package com.example.util

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Density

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
