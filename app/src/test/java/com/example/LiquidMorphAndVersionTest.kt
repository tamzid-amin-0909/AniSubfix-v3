package com.example

import com.example.data.local.MorphPage
import com.example.data.local.MorphStyle
import com.example.data.local.ScreenTransitionStyle
import com.example.data.local.UserPreferences
import com.example.ui.components.LiquidMorphMath
import com.example.util.AniLabPerfConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidMorphAndVersionTest {

    @Test
    fun `morph style defaults to off and has twenty distinct active styles`() {
        assertEquals(MorphStyle.OFF, UserPreferences().morphStyle)
        assertEquals(MorphStyle.OFF, AniLabPerfConfig.morphStyle)
        assertEquals(ScreenTransitionStyle.SLIDE_AND_FADE, UserPreferences().screenTransitionStyle)

        val active = MorphStyle.activeStyles
        assertEquals(20, active.size)
        assertEquals(21, MorphStyle.entries.size)

        // All mode indices 0..20 and tags are unique
        assertEquals((0..20).toList(), MorphStyle.entries.map { it.modeIndex })
        assertEquals(MorphStyle.entries.size, MorphStyle.entries.map { it.tag }.toSet().size)
        assertEquals(MorphStyle.entries.size, MorphStyle.entries.map { it.label }.toSet().size)

        // Includes requested Love Heart, Liquid Wave, and Lava Flow styles
        assertTrue(active.contains(MorphStyle.LOVE_HEART))
        assertTrue(active.contains(MorphStyle.LIQUID_WAVE))
        assertTrue(active.contains(MorphStyle.LAVA_FLOW))

        // Zero default intensity and low default duration for minimal GPU usage
        assertEquals(0f, UserPreferences().morphIntensity, 1e-4f)
        assertEquals(0f, MorphStyle.MIN_INTENSITY, 1e-4f)
        assertEquals(320, UserPreferences().morphDurationMs)
        assertEquals(0f, AniLabPerfConfig.morphIntensity, 1e-4f)
        assertEquals(320, AniLabPerfConfig.morphDurationMs)
        assertFalse(UserPreferences().morphEdgeGlowEnabled)
        assertFalse(AniLabPerfConfig.morphEdgeGlowEnabled)
        assertTrue(MorphStyle.DEFAULT_INTENSITY in MorphStyle.MIN_INTENSITY..MorphStyle.MAX_INTENSITY)
        assertTrue(MorphStyle.DEFAULT_DURATION_MS in MorphStyle.MIN_DURATION_MS..MorphStyle.MAX_DURATION_MS)
        assertTrue(MorphStyle.DEFAULT_INTENSITY == 0f)
        assertTrue(MorphStyle.DEFAULT_DURATION_MS <= 400)
    }

    @Test
    fun `wave envelope peaks smoothly at midpoint and returns to zero at edges`() {
        assertEquals(0f, LiquidMorphMath.waveEnvelope(0f), 1e-4f)
        assertEquals(1f, LiquidMorphMath.waveEnvelope(0.5f), 1e-4f)
        assertEquals(0f, LiquidMorphMath.waveEnvelope(1f), 1e-4f)
        assertEquals(0f, LiquidMorphMath.waveEnvelope(-0.5f), 1e-4f)
        assertEquals(0f, LiquidMorphMath.waveEnvelope(1.5f), 1e-4f)
        assertTrue(LiquidMorphMath.waveEnvelope(0.25f) > 0.7f)
    }

    @Test
    fun `cubic ease curve is monotonic and bounded`() {
        assertEquals(0f, LiquidMorphMath.easeInOutCubic(0f), 1e-4f)
        assertEquals(0.5f, LiquidMorphMath.easeInOutCubic(0.5f), 1e-4f)
        assertEquals(1f, LiquidMorphMath.easeInOutCubic(1f), 1e-4f)
        assertTrue(LiquidMorphMath.easeInOutCubic(0.25f) < 0.25f)
        assertTrue(LiquidMorphMath.easeInOutCubic(0.75f) > 0.75f)
    }

    @Test
    fun `image morph triggers only when url genuinely changes`() {
        assertFalse(LiquidMorphMath.shouldMorphImageChange(null, "https://example.com/a.jpg"))
        assertFalse(LiquidMorphMath.shouldMorphImageChange("", "https://example.com/a.jpg"))
        assertFalse(LiquidMorphMath.shouldMorphImageChange("https://example.com/a.jpg", ""))
        assertFalse(LiquidMorphMath.shouldMorphImageChange("https://example.com/a.jpg", "https://example.com/a.jpg"))
        assertFalse(LiquidMorphMath.shouldMorphImageChange(" https://example.com/a.jpg ", "https://example.com/a.jpg"))
        assertTrue(LiquidMorphMath.shouldMorphImageChange("https://example.com/a.jpg", "https://example.com/b.jpg"))
    }

    @Test
    fun `all morph pages default to enabled and transition check respects disabled pages`() {
        assertTrue(UserPreferences().morphDisabledPages.isEmpty())
        assertTrue(AniLabPerfConfig.morphDisabledPages.isEmpty())
        // Details -> Home is always normal (no morph animation)
        assertFalse(MorphPage.isEnabledForTransition("detail/123", "home", emptySet()))
        assertTrue(MorphPage.isEnabledForTransition("home", "detail/123", emptySet()))
        assertFalse(MorphPage.isEnabledForTransition("home", "detail/123", setOf(MorphPage.DETAILS.tag)))
        assertFalse(MorphPage.isEnabledForTransition("home", "detail/123", setOf(MorphPage.HOME.tag)))
        assertTrue(MorphPage.isEnabledForTransition("schedule", "my_list", setOf(MorphPage.DETAILS.tag)))
        assertEquals(MorphPage.EXPLORE, MorphPage.fromRoute("explore?genre=Action"))
        assertEquals(MorphPage.EXPLORE, MorphPage.fromRoute("category/Trending/trending"))
        assertEquals(MorphPage.DETAILS, MorphPage.fromRoute("detail/{animeId}"))
    }
}
