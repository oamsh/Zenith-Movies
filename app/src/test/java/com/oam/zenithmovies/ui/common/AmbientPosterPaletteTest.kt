package com.oam.zenithmovies.ui.common

import com.oam.zenithmovies.data.repository.AmbientBackdropConfig
import com.oam.zenithmovies.data.repository.AmbientBackdropPreferenceManager
import com.oam.zenithmovies.data.repository.AmbientGlowIntensity
import com.oam.zenithmovies.data.repository.AmbientGlowStyle
import kotlin.math.abs
import kotlin.math.min
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientPosterPaletteTest {

    @After
    fun tearDown() {
        PosterPaletteExtractor.clearCache()
    }

    @Test
    fun emptyPixels_returnsDefaultPalette() {
        val result = PosterPaletteExtractor.extractAmbientPaletteFromRgb(IntArray(0))
        assertEquals(PosterPaletteExtractor.DEFAULT_PALETTE, result)
    }

    @Test
    fun warmAmberPoster_extractsWarmClampedPrimaryColor() {
        // Simulates a warm amber/gold poster with bright highlights and dark shadows
        val pixels = IntArray(400) { idx ->
            when {
                idx % 5 == 0 -> 0xFF100B08.toInt() // shadow
                idx % 7 == 0 -> 0xFFFFFFFF.toInt() // glare
                else -> 0xFFD99A3B.toInt() // desert amber
            }
        }

        val result = PosterPaletteExtractor.extractAmbientPaletteFromRgb(pixels)
        val (h, s, v) = PosterPaletteExtractor.rgbToHsv(result.primaryRgb)

        assertTrue("Expected warm amber/orange hue (15..60), got $h", h in 15f..60f)
        assertTrue("Expected rich dark-UI saturation (0.45..0.85), got $s", s in 0.45f..0.85f)
        assertTrue("Expected safe dark-UI value clamp (0.45..0.67), got $v", v in 0.45f..0.67f)
    }

    @Test
    fun dualTonePoster_extractsDistinctPrimaryAndSecondaryColors() {
        // 65% crimson red + 35% deep cyan/blue (e.g. Spider-Man / Odyssey contrast)
        val pixels = IntArray(200) { idx ->
            if (idx < 130) 0xFFD41E2A.toInt() else 0xFF1D6FB8.toInt()
        }

        val result = PosterPaletteExtractor.extractAmbientPaletteFromRgb(pixels)
        val (primaryH, _, _) = PosterPaletteExtractor.rgbToHsv(result.primaryRgb)
        val (secondaryH, _, _) = PosterPaletteExtractor.rgbToHsv(result.secondaryRgb)

        val diff = abs(primaryH - secondaryH) % 360f
        val shortestHueDistance = min(diff, 360f - diff)

        assertTrue("Primary hue should stay crimson (<= 20 or >= 340), got $primaryH", primaryH <= 20f || primaryH >= 340f)
        assertTrue("Secondary hue should be distinct (>= 34 deg away), got $shortestHueDistance", shortestHueDistance >= 34f)
    }

    @Test
    fun monochromeGrayscalePoster_fallsBackToCoolSafeSlateTint() {
        val pixels = IntArray(200) { idx ->
            when {
                idx % 3 == 0 -> 0xFF222222.toInt()
                idx % 3 == 1 -> 0xFF777777.toInt()
                else -> 0xFFDDDDDD.toInt()
            }
        }

        val result = PosterPaletteExtractor.extractAmbientPaletteFromRgb(pixels)
        val (h, s, v) = PosterPaletteExtractor.rgbToHsv(result.primaryRgb)

        assertTrue("Expected cool slate/indigo hue around 200..245, got $h", h in 200f..245f)
        assertTrue("Expected gentle slate saturation <= 0.40, got $s", s <= 0.40f)
        assertTrue("Expected safe non-blinding value <= 0.55, got $v", v <= 0.55f)
    }

    @Test
    fun paletteCache_storesRetrievesAndClears() {
        val url = "https://image.tmdb.org/t/p/w780/sample.jpg"
        assertNull(PosterPaletteExtractor.getCached(url))

        val palette = AmbientPaletteColors(primaryRgb = 0xFF6A2C32.toInt(), secondaryRgb = 0xFF24344D.toInt())
        PosterPaletteExtractor.putCached(url, palette)

        assertNotNull(PosterPaletteExtractor.getCached(url))
        assertEquals(palette, PosterPaletteExtractor.getCached(url))

        PosterPaletteExtractor.clearCache()
        assertNull(PosterPaletteExtractor.getCached(url))
    }

    @Test
    fun ambientBackdropConfig_styleAndIntensityBehaveCorrectly() {
        val blend = AmbientBackdropConfig(enabled = true, style = AmbientGlowStyle.CINEMATIC_BLEND)
        assertTrue(blend.showsColorGlow)
        assertTrue(blend.showsBlurReflection)

        val colorOnly = AmbientBackdropConfig(enabled = true, style = AmbientGlowStyle.COLOR_GLOW)
        assertTrue(colorOnly.showsColorGlow)
        assertFalse(colorOnly.showsBlurReflection)

        val blurOnly = AmbientBackdropConfig(enabled = true, style = AmbientGlowStyle.BLUR_REFLECTION)
        assertFalse(blurOnly.showsColorGlow)
        assertTrue(blurOnly.showsBlurReflection)

        val disabled = AmbientBackdropConfig(enabled = false, style = AmbientGlowStyle.CINEMATIC_BLEND)
        assertFalse(disabled.showsColorGlow)
        assertFalse(disabled.showsBlurReflection)

        assertTrue(AmbientGlowIntensity.SUBTLE.alphaMultiplier < AmbientGlowIntensity.BALANCED.alphaMultiplier)
        assertTrue(AmbientGlowIntensity.BALANCED.alphaMultiplier < AmbientGlowIntensity.VIVID.alphaMultiplier)

        val defaults = AmbientBackdropConfig()
        assertTrue(defaults.enabled)
        assertEquals(AmbientGlowStyle.BLUR_REFLECTION, defaults.style)
        assertEquals(AmbientGlowIntensity.VIVID, defaults.intensity)
        assertEquals(AmbientGlowStyle.BLUR_REFLECTION, AmbientGlowStyle.entries.first())
        assertEquals(AmbientGlowIntensity.VIVID, AmbientGlowIntensity.entries.first())

        val parsedFallback = AmbientBackdropPreferenceManager.parseConfig(
            enabled = true,
            styleId = "unknown_mode",
            intensityId = "invalid_preset"
        )
        assertEquals(AmbientGlowStyle.BLUR_REFLECTION, parsedFallback.style)
        assertEquals(AmbientGlowIntensity.VIVID, parsedFallback.intensity)
    }
}
