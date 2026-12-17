package com.oam.zenithmovies.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MaterialYouAccentResolverTest {

    @Test
    fun workingSystemMonet_isRespectedDirectlyWhenChromatic() {
        val result = MaterialYouAccentResolver.selectDynamicAccentFromInputs(
            monetPrimaryArgb = 0xFF4DD0E1.toInt(),
            overlaySeedArgb = null,
            wallpaperSeedCandidates = listOf(0xFF0097A7.toInt()),
            oemUiLabel = "Pixel Material You",
            isSystemWallpaperSupported = true
        )

        assertEquals("System Monet", result.sourceLabel)
        val hsv = MaterialYouAccentResolver.rgbToHsv(result.accentArgb)
        assertTrue("Expected cyan hue around 175..200, got ${hsv[0]}", hsv[0] in 175f..200f)
    }

    @Test
    fun oemUntouchedBaselineLilac_fallsBackToOverlayOrWallpaperColors() {
        // Simulates HyperOS / OriginOS leaving dynamicDarkColorScheme at untouched #D0BCFF
        val overlayResult = MaterialYouAccentResolver.selectDynamicAccentFromInputs(
            monetPrimaryArgb = 0xFFD0BCFF.toInt(),
            overlaySeedArgb = 0xFF00C853.toInt(), // Emerald seed from Settings.Secure
            wallpaperSeedCandidates = listOf(0xFF1B5E20.toInt()),
            oemUiLabel = "HyperOS / MIUI",
            isSystemWallpaperSupported = true
        )
        assertEquals("System Theme Palette", overlayResult.sourceLabel)
        val overlayHue = MaterialYouAccentResolver.rgbToHsv(overlayResult.accentArgb)[0]
        assertTrue("Expected green hue 115..160, got $overlayHue", overlayHue in 115f..160f)

        val wallpaperFallback = MaterialYouAccentResolver.selectDynamicAccentFromInputs(
            monetPrimaryArgb = 0xFFD0BCFF.toInt(),
            overlaySeedArgb = null,
            wallpaperSeedCandidates = listOf(0xFF101014.toInt(), 0xFFFF6D00.toInt()), // Dark AMOLED + Vivid Orange
            oemUiLabel = "OriginOS / FuntouchOS",
            isSystemWallpaperSupported = true
        )
        assertEquals("Wallpaper Colors", wallpaperFallback.sourceLabel)
        val orangeHue = MaterialYouAccentResolver.rgbToHsv(wallpaperFallback.accentArgb)[0]
        assertTrue("Expected orange hue 15..40, got $orangeHue", orangeHue in 15f..40f)
    }

    @Test
    fun genuinePurpleWallpaper_keepsPurpleMonetWithoutFalseRejection() {
        val result = MaterialYouAccentResolver.selectDynamicAccentFromInputs(
            monetPrimaryArgb = 0xFFD0BCFF.toInt(),
            overlaySeedArgb = null,
            wallpaperSeedCandidates = listOf(0xFF6A1B9A.toInt()),
            oemUiLabel = "OxygenOS",
            isSystemWallpaperSupported = true
        )

        assertEquals("System Monet", result.sourceLabel)
        val hue = MaterialYouAccentResolver.rgbToHsv(result.accentArgb)[0]
        assertTrue("Expected purple hue 245..295, got $hue", hue in 245f..295f)
    }

    @Test
    fun extractsThemeOverlaySeedJsonAcrossOemKeyFormats() {
        val standardJson = """
            {
              "android.theme.customization.system_palette": "2979FF",
              "android.theme.customization.color_source": "preset"
            }
        """.trimIndent()
        assertEquals(
            0xFF2979FF.toInt(),
            MaterialYouAccentResolver.extractSeedFromThemeOverlayJson(standardJson)
        )

        val accentJson = """
            {
              "android.theme.customization.accent_color": "#FF00E5FF"
            }
        """.trimIndent()
        assertEquals(
            0xFF00E5FF.toInt(),
            MaterialYouAccentResolver.extractSeedFromThemeOverlayJson(accentJson)
        )

        assertNull(MaterialYouAccentResolver.extractSeedFromThemeOverlayJson("not-json"))
        assertNull(MaterialYouAccentResolver.extractSeedFromThemeOverlayJson("{}"))
    }

    @Test
    fun contrastAndDarkSafety_computeReadableOnAccentColors() {
        // Bright yellow/mint wallpaper accent -> dark ink foreground
        val brightYellow = 0xFFFFEB3B.toInt()
        assertEquals(0xFF0B0C10.toInt(), MaterialYouAccentResolver.computeOnAccentArgb(brightYellow))

        // Deep red / indigo -> crisp white foreground
        val deepRed = 0xFFE50914.toInt()
        assertEquals(0xFFFFFFFF.toInt(), MaterialYouAccentResolver.computeOnAccentArgb(deepRed))

        // Very dark wallpaper seed is lifted to dark-UI readable luminance
        val lifted = MaterialYouAccentResolver.harmonizeAccentForDarkUi(0xFF0D2B45.toInt())
        val hsv = MaterialYouAccentResolver.rgbToHsv(lifted)
        assertTrue("Expected lifted value >= 0.70, got ${hsv[2]}", hsv[2] >= 0.70f)
        assertNotEquals(0xFF000000.toInt(), MaterialYouAccentResolver.sanitizeCustomAccentForDarkUi(0xFF020202.toInt()))
    }

    @Test
    fun oemSkinLabels_detectMajorCustomAndroidUis() {
        assertEquals("HyperOS / MIUI", MaterialYouAccentResolver.detectOemUiLabel("Xiaomi", "Redmi", "OS1.0"))
        assertEquals("HyperOS / MIUI", MaterialYouAccentResolver.detectOemUiLabel("Xiaomi", "POCO", "HyperOS"))
        assertEquals("OxygenOS", MaterialYouAccentResolver.detectOemUiLabel("OnePlus", "OnePlus", "CPH2581"))
        assertEquals("ColorOS / Realme UI", MaterialYouAccentResolver.detectOemUiLabel("OPPO", "realme", "RMX"))
        assertEquals("OriginOS / FuntouchOS", MaterialYouAccentResolver.detectOemUiLabel("vivo", "iQOO", "PD2307"))
        assertEquals("One UI", MaterialYouAccentResolver.detectOemUiLabel("samsung", "samsung", "UP1A"))
        assertEquals("Nothing OS", MaterialYouAccentResolver.detectOemUiLabel("Nothing", "Nothing", "Pacman"))
        assertEquals("Pixel Material You", MaterialYouAccentResolver.detectOemUiLabel("Google", "google", "AP2A"))
    }

    @Test
    fun hexParseAndFormatHelpers_validateInputsCleanly() {
        assertEquals(0xFFE50914.toInt(), MaterialYouAccentResolver.parseHexColorArgb("#E50914"))
        assertEquals(0xFFE50914.toInt(), MaterialYouAccentResolver.parseHexColorArgb("e50914"))
        assertNull(MaterialYouAccentResolver.parseHexColorArgb("ZZZZZZ"))
        assertNull(MaterialYouAccentResolver.parseHexColorArgb("#12"))
        assertEquals("#00E5FF", MaterialYouAccentResolver.formatHexRgb(0xFF00E5FF.toInt()))
    }
}
