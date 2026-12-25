package com.example.util

import android.os.Build
import com.example.data.local.BitmapMode
import com.example.data.local.BottomChromeAnimStyle
import com.example.data.local.CardLayerMode
import com.example.data.local.MorphStyle
import com.example.data.local.PosterQualityPreset
import com.example.data.local.ScreenTransitionStyle
import com.example.data.local.UserPreferences

/**
 * Lock-free volatile mirror of live animation & rendering settings so Coil interceptors,
 * image builders, poster cards, and stutter diagnostics read active configuration immediately.
 */
object AniLabPerfConfig {
    @Volatile var bitmapMode: BitmapMode = BitmapMode.AUTO_HARDWARE
    @Volatile var posterQualityPreset: PosterQualityPreset = PosterQualityPreset.ORIGINAL
    @Volatile var cardLayerMode: CardLayerMode = CardLayerMode.AUTO
    @Volatile var screenTransitionStyle: ScreenTransitionStyle = ScreenTransitionStyle.SLIDE_AND_FADE
    @Volatile var morphStyle: MorphStyle = MorphStyle.OFF
    @Volatile var morphIntensity: Float = MorphStyle.DEFAULT_INTENSITY
    @Volatile var morphDurationMs: Int = MorphStyle.DEFAULT_DURATION_MS
    @Volatile var morphEdgeGlowEnabled: Boolean = false
    @Volatile var morphDisabledPages: Set<String> = emptySet()
    @Volatile var bottomChromeAnimStyle: BottomChromeAnimStyle = BottomChromeAnimStyle.SLIDE_AND_FADE
    @Volatile var heroAutoSlideEnabled: Boolean = true
    @Volatile var paceImagesDuringScroll: Boolean = true
    @Volatile var imageCrossfadeEnabled: Boolean = true
    @Volatile var imageDecodeConcurrency: Int = 2
    @Volatile var reduceAnimations: Boolean = false

    fun update(prefs: UserPreferences) {
        bitmapMode = prefs.bitmapMode
        posterQualityPreset = prefs.posterQualityPreset
        cardLayerMode = prefs.cardLayerMode
        screenTransitionStyle = prefs.screenTransitionStyle
        morphStyle = prefs.morphStyle
        morphIntensity = prefs.morphIntensity
        morphDurationMs = prefs.morphDurationMs
        morphEdgeGlowEnabled = prefs.morphEdgeGlowEnabled
        morphDisabledPages = prefs.morphDisabledPages
        bottomChromeAnimStyle = prefs.bottomChromeAnimStyle
        heroAutoSlideEnabled = prefs.heroAutoSlideEnabled
        paceImagesDuringScroll = prefs.paceImagesDuringScroll
        imageCrossfadeEnabled = prefs.imageCrossfadeEnabled
        imageDecodeConcurrency = prefs.imageDecodeConcurrency.coerceIn(1, 3)
        reduceAnimations = prefs.reduceAnimations
    }

    fun shouldUseHardwareBitmaps(): Boolean = when (bitmapMode) {
        BitmapMode.AUTO_HARDWARE -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        BitmapMode.RGB_565, BitmapMode.ARGB_8888 -> false
    }

    fun shouldUseRgb565(): Boolean = when (bitmapMode) {
        BitmapMode.AUTO_HARDWARE -> Build.VERSION.SDK_INT < Build.VERSION_CODES.O
        BitmapMode.RGB_565 -> true
        BitmapMode.ARGB_8888 -> false
    }

    fun isOriginalPosterQuality(): Boolean =
        posterQualityPreset == PosterQualityPreset.ORIGINAL

    fun scaledPx(basePx: Int): Int {
        if (posterQualityPreset == PosterQualityPreset.ORIGINAL) return basePx
        return (basePx * posterQualityPreset.scaleFactor).toInt().coerceAtLeast(64)
    }

    fun summaryTag(): String =
        "bmp=${bitmapMode.tag}|res=${posterQualityPreset.tag}|layer=${cardLayerMode.tag}|nav=${screenTransitionStyle.tag}|morph=${morphStyle.tag}(${(morphIntensity * 100).toInt()}%/${morphDurationMs}ms/glow=$morphEdgeGlowEnabled)|bar=${bottomChromeAnimStyle.tag}|pace=$paceImagesDuringScroll|conc=$imageDecodeConcurrency|xfade=$imageCrossfadeEnabled|reduce=$reduceAnimations"
}
