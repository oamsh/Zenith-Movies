package com.oam.zenithmovies.ui.theme

import androidx.compose.ui.graphics.Color
import com.oam.zenithmovies.core.haptics.HapticConfig
import com.oam.zenithmovies.data.repository.AppAccentMode
import com.oam.zenithmovies.data.repository.AppThemeMode
import com.oam.zenithmovies.data.repository.AppearancePreferencesConfig
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.data.repository.BottomNavStyle
import com.oam.zenithmovies.data.repository.GlassStylePreset
import com.oam.zenithmovies.data.repository.PerformanceModePolicy
import com.oam.zenithmovies.data.repository.PlayerSeekbarStyle
import com.oam.zenithmovies.data.repository.ScrollAnimationStyle
import com.oam.zenithmovies.ui.common.ScrollAnimationMath
import com.oam.zenithmovies.ui.screens.main.NavBarStyleMath
import com.oam.zenithmovies.ui.screens.main.SmartScrollBehaviorTracker
import com.oam.zenithmovies.ui.screens.player.waveformAmplitudeAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearancePreferencesAndThemeTest {

    @Test
    fun defaults_haveImmersiveScrollDisabledAndDarkThemeOnly() {
        val defaults = AppearancePreferencesConfig()
        assertFalse("Immersive Sticky Scroll must be disabled by default", defaults.immersiveStickyScroll)
        assertEquals(AppAccentMode.DEFAULT_RED, defaults.accentMode)
        assertEquals(MaterialYouAccentResolver.DEFAULT_RED_ARGB, defaults.customAccentArgb)
        assertTrue("Liquid Glass must be enabled by default", defaults.liquidGlassEnabled)
        assertFalse("Performance Mode must be disabled by default", defaults.performanceModeEnabled)
        assertTrue("Cinema Frame-Rate Matching should be enabled by default", defaults.cinemaFrameRateMatching)
        assertFalse("Wi-Fi Only Downloads should default to false", defaults.wifiOnlyDownloads)

        val enabledConfig = AppearancePreferencesManager.parseConfig(
            immersiveStickyScroll = true,
            accentModeId = AppAccentMode.MATERIAL_YOU.id,
            customAccentArgb = 0xFF00E5FF.toInt(),
            liquidGlassEnabled = false,
            performanceModeEnabled = true,
            cinemaFrameRateMatching = false,
            wifiOnlyDownloads = true
        )
        assertTrue(enabledConfig.immersiveStickyScroll)
        assertEquals(PlayerSeekbarStyle.ZENITH_GLOW, enabledConfig.seekbarStyle)
        assertEquals(AppAccentMode.MATERIAL_YOU, enabledConfig.accentMode)
        assertEquals(0xFF00E5FF.toInt(), enabledConfig.customAccentArgb)
        assertFalse(enabledConfig.liquidGlassEnabled)
        assertTrue(enabledConfig.performanceModeEnabled)
        assertFalse(enabledConfig.cinemaFrameRateMatching)
        assertTrue(enabledConfig.wifiOnlyDownloads)
        assertTrue(DarkZenithColors.liquidGlassEnabled)
        assertFalse(DarkZenithColors.performanceMode)

        val perfColors = buildDarkZenithColors(
            accent = Color(0xFFE50914),
            onAccent = Color.White,
            liquidGlassEnabled = false,
            performanceMode = true
        )
        assertFalse(perfColors.liquidGlassEnabled)
        assertTrue(perfColors.performanceMode)
        assertEquals(Color(0xFFE50914), DarkZenithColors.accent)

        assertTrue(DarkZenithColors.isDark)
        assertEquals(Color.Black, DarkZenithColors.background)
        assertEquals(Color.White, DarkZenithColors.textPrimary)

        val defaultHaptics = HapticConfig()
        assertTrue("Scroll haptics should be enabled by default", defaultHaptics.scrollHaptics)
    }

    @Test
    fun smartScrollTracker_ignoresTouchesAndTriggersOnlyOnGenuineScroll() {
        val tracker = SmartScrollBehaviorTracker(hideThresholdPx = 72f, hapticStepPx = 150f)

        // Sub-threshold touch / micro-wobble should neither hide bar nor vibrate
        val touchJitter = tracker.onScrollConsumed(
            consumedX = 0f,
            consumedY = 8f,
            isUserInput = true,
            isAlreadyHidden = false
        )
        assertFalse(touchJitter.shouldHideBar)
        assertFalse(touchJitter.shouldTriggerHaptic)

        // Automated horizontal pager advance (isUserInput = false) must not hide or buzz
        val autoCarousel = tracker.onScrollConsumed(
            consumedX = 400f,
            consumedY = 0f,
            isUserInput = false,
            isAlreadyHidden = false
        )
        assertFalse(autoCarousel.shouldHideBar)
        assertFalse(autoCarousel.shouldTriggerHaptic)

        // User horizontal swipe triggers haptic past threshold without hiding bottom bar
        val userHorizontal = tracker.onScrollConsumed(
            consumedX = 160f,
            consumedY = 0f,
            isUserInput = true,
            isAlreadyHidden = false
        )
        assertFalse(userHorizontal.shouldHideBar)
        assertTrue(userHorizontal.shouldTriggerHaptic)

        // Genuine vertical scroll past hideThresholdPx hides bottom bar and ticks haptic
        val realVerticalScroll = tracker.onScrollConsumed(
            consumedX = 0f,
            consumedY = 160f,
            isUserInput = true,
            isAlreadyHidden = false
        )
        assertTrue(realVerticalScroll.shouldHideBar)
        assertTrue(realVerticalScroll.shouldTriggerHaptic)
        assertTrue(realVerticalScroll.hasVerticalMovement)

        // After stopping scroll, accumulation resets cleanly so a small touch doesn't hide
        tracker.onScrollStopped()
        val afterStopSmallTouch = tracker.onScrollConsumed(
            consumedX = 0f,
            consumedY = 10f,
            isUserInput = true,
            isAlreadyHidden = false
        )
        assertFalse(afterStopSmallTouch.shouldHideBar)
    }

    @Test
    fun playerSeekbarStyles_provideAllSixDistinctOptionsAndWaveformBounds() {
        assertEquals(6, PlayerSeekbarStyle.entries.size)
        val ids = PlayerSeekbarStyle.entries.map { it.id }.toSet()
        assertEquals(6, ids.size)

        for (style in PlayerSeekbarStyle.entries) {
            assertEquals(style, PlayerSeekbarStyle.fromId(style.id))
            assertTrue(style.displayName.isNotBlank())
            assertTrue(style.description.isNotBlank())
        }

        assertEquals(PlayerSeekbarStyle.ZENITH_GLOW, PlayerSeekbarStyle.fromId(null))
        assertEquals(PlayerSeekbarStyle.ZENITH_GLOW, PlayerSeekbarStyle.fromId("unknown_style"))

        val parsed = AppearancePreferencesManager.parseConfig(
            immersiveStickyScroll = false,
            seekbarStyleId = PlayerSeekbarStyle.LASER_COMET.id
        )
        assertEquals(PlayerSeekbarStyle.LASER_COMET, parsed.seekbarStyle)

        for (i in 0 until 40) {
            val amp = waveformAmplitudeAt(i, 40)
            assertTrue("Expected waveform amp in 0.24..0.96, got $amp", amp in 0.24f..0.96f)
        }
    }

    @Test
    fun homeModeSwitch_isEnabledByDefaultAndParsesExplicitToggle() {
        val defaults = AppearancePreferencesConfig()
        assertTrue("Home OTT / Default Quick Switch must default to enabled", defaults.showHomeModeSwitch)

        val disabled = AppearancePreferencesManager.parseConfig(
            immersiveStickyScroll = false,
            showHomeModeSwitch = false
        )
        assertFalse(disabled.showHomeModeSwitch)

        assertTrue(
            "OTT/Default transition must be enabled when Performance Mode is off",
            PerformanceModePolicy.effectiveModeTransitionEnabled(performanceMode = false)
        )
        assertFalse(
            "OTT/Default transition must be disabled when Performance Mode is enabled",
            PerformanceModePolicy.effectiveModeTransitionEnabled(performanceMode = true)
        )
    }

    @Test
    fun scrollAnimations_stylesPrefsAndPerformanceModeMathWorkCleanly() {
        val defaults = AppearancePreferencesConfig()
        assertTrue(defaults.scrollAnimationsEnabled)
        assertEquals(ScrollAnimationStyle.SILK_SCALE, defaults.scrollAnimationStyle)

        assertEquals(4, ScrollAnimationStyle.entries.size)
        ScrollAnimationStyle.entries.forEach { style ->
            assertEquals(style, ScrollAnimationStyle.fromId(style.id))
            assertTrue(style.displayName.isNotBlank())
            assertTrue(style.shortLabel.isNotBlank())
        }
        assertEquals(ScrollAnimationStyle.SILK_SCALE, ScrollAnimationStyle.fromId("unknown"))

        val parsed = AppearancePreferencesManager.parseConfig(
            immersiveStickyScroll = false,
            scrollAnimationsEnabled = false,
            scrollAnimationStyleId = ScrollAnimationStyle.DEPTH_PERSPECTIVE.id
        )
        assertFalse(parsed.scrollAnimationsEnabled)
        assertEquals(ScrollAnimationStyle.DEPTH_PERSPECTIVE, parsed.scrollAnimationStyle)

        assertTrue(PerformanceModePolicy.effectiveScrollAnimationsEnabled(true, performanceMode = false))
        assertFalse(PerformanceModePolicy.effectiveScrollAnimationsEnabled(true, performanceMode = true))
        assertFalse(PerformanceModePolicy.effectiveScrollAnimationsEnabled(false, performanceMode = false))

        // At rest (motionFactor = 0f), all transforms must stay neutral
        val resting = ScrollAnimationMath.computeHorizontalTransform(
            itemCenterPx = 0f,
            viewportStartPx = 0f,
            viewportEndPx = 1000f,
            motionFactor = 0f,
            style = ScrollAnimationStyle.CAROUSEL_DECK
        )
        assertEquals(1f, resting.scale, 0.0001f)
        assertEquals(1f, resting.alpha, 0.0001f)
        assertEquals(0f, resting.rotationZ, 0.0001f)

        // During horizontal scroll near edge (motionFactor = 1f), center is crisp and edge transforms cleanly
        val centerCard = ScrollAnimationMath.computeHorizontalTransform(
            itemCenterPx = 500f,
            viewportStartPx = 0f,
            viewportEndPx = 1000f,
            motionFactor = 1f,
            style = ScrollAnimationStyle.DEPTH_PERSPECTIVE
        )
        val edgeCard = ScrollAnimationMath.computeHorizontalTransform(
            itemCenterPx = 950f,
            viewportStartPx = 0f,
            viewportEndPx = 1000f,
            motionFactor = 1f,
            style = ScrollAnimationStyle.DEPTH_PERSPECTIVE
        )
        assertEquals(1f, centerCard.scale, 0.0001f)
        assertTrue(edgeCard.scale < 0.95f)
        assertTrue(edgeCard.rotationY < 0f)

        // Vertical scroll leaves center flat and animates items exiting top/bottom edge
        val verticalMiddle = ScrollAnimationMath.computeVerticalTransform(
            itemTopPx = 450f,
            itemBottomPx = 650f,
            viewportStartPx = 0f,
            viewportEndPx = 1200f,
            motionFactor = 1f,
            style = ScrollAnimationStyle.SILK_SCALE
        )
        val verticalTopEdge = ScrollAnimationMath.computeVerticalTransform(
            itemTopPx = -40f,
            itemBottomPx = 120f,
            viewportStartPx = 0f,
            viewportEndPx = 1200f,
            motionFactor = 1f,
            style = ScrollAnimationStyle.SILK_SCALE
        )
        assertEquals(1f, verticalMiddle.scale, 0.0001f)
        assertTrue(verticalTopEdge.scale < verticalMiddle.scale)
        assertTrue(verticalTopEdge.alpha < 1f)

        // Details hero poster scroll fade-out / fade-in math
        val posterTop = ScrollAnimationMath.computeDetailsPosterTransform(
            scrollOffsetPx = 0f,
            heroHeightPx = 1000f
        )
        assertEquals(1f, posterTop.alpha, 0.0001f)
        assertEquals(1f, posterTop.scale, 0.0001f)
        assertEquals(0f, posterTop.blurRadiusPx, 0.0001f)

        val posterMidScroll = ScrollAnimationMath.computeDetailsPosterTransform(
            scrollOffsetPx = 425f,
            heroHeightPx = 1000f
        )
        assertTrue(posterMidScroll.alpha in 0.4f..0.6f)
        assertTrue(posterMidScroll.scale > 1.03f)
        assertTrue(posterMidScroll.translationY > 100f)
        assertTrue(posterMidScroll.blurRadiusPx > 5f)

        val posterScrolledPast = ScrollAnimationMath.computeDetailsPosterTransform(
            scrollOffsetPx = 950f,
            heroHeightPx = 1000f
        )
        assertEquals(0f, posterScrolledPast.alpha, 0.0001f)
    }

    @Test
    fun themeMode_autoDarkLightAndPorcelainColorsWorkProperly() {
        val defaults = AppearancePreferencesConfig()
        assertEquals(AppThemeMode.DARK, defaults.themeMode)

        assertEquals(AppThemeMode.AUTO, AppThemeMode.fromId("auto"))
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromId("dark"))
        assertEquals(AppThemeMode.LIGHT, AppThemeMode.fromId("light"))
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromId("invalid_mode"))

        val lightParsed = AppearancePreferencesManager.parseConfig(
            immersiveStickyScroll = false,
            themeModeId = AppThemeMode.LIGHT.id
        )
        assertEquals(AppThemeMode.LIGHT, lightParsed.themeMode)

        val autoParsed = AppearancePreferencesManager.parseConfig(
            immersiveStickyScroll = false,
            themeModeId = AppThemeMode.AUTO.id
        )
        assertEquals(AppThemeMode.AUTO, autoParsed.themeMode)

        assertFalse(LightZenithColors.isDark)
        assertEquals(Color(0xFFF3F5FA), LightZenithColors.background)
        assertEquals(Color.White, LightZenithColors.surface)
        assertEquals(Color(0xFF0E111A), LightZenithColors.textPrimary)

        val builtLight = buildLightZenithColors(
            accent = Color(0xFF2979FF),
            onAccent = Color.White,
            accentMode = AppAccentMode.CUSTOM,
            liquidGlassEnabled = true,
            performanceMode = false
        )
        assertFalse(builtLight.isDark)
        assertEquals(Color(0xFF2979FF), builtLight.accent)
        assertTrue(builtLight.liquidGlassEnabled)

        // Very pale yellow/white custom accents must remain crisp and visible on Light surfaces
        val harmonizedLight = MaterialYouAccentResolver.harmonizeAccentForLightUi(0xFFFFFFCC.toInt())
        assertTrue(MaterialYouAccentResolver.rgbToHsv(harmonizedLight)[2] <= 0.80f)
    }

    @Test
    fun glassPresetsAndSliders_clampAndModulateLightAndDarkGlass() {
        val defaults = AppearancePreferencesConfig()
        assertEquals(GlassStylePreset.FROSTED_SILK, defaults.glassPreset)
        assertEquals(5, GlassStylePreset.selectablePresets.size)

        for (preset in GlassStylePreset.selectablePresets) {
            assertEquals(preset, GlassStylePreset.fromId(preset.id))
            assertEquals(preset, GlassStylePreset.matchingPresetOrCustom(preset.blurAmount, preset.glassEffectAmount))
        }
        assertEquals(GlassStylePreset.CUSTOM, GlassStylePreset.matchingPresetOrCustom(0.11f, 0.77f))

        val clamped = AppearancePreferencesManager.parseConfig(
            immersiveStickyScroll = false,
            blurAmount = 1.6f,
            glassEffectAmount = -0.4f
        )
        assertEquals(1f, clamped.blurAmount, 0.0001f)
        assertEquals(0f, clamped.glassEffectAmount, 0.0001f)
        assertEquals(GlassStylePreset.CUSTOM, clamped.glassPreset)

        // Higher glassEffectAmount produces more translucent modal & surface tints in both Light & Dark Mode
        val lightMinimal = buildLightZenithColors(
            glassPreset = GlassStylePreset.MINIMAL_FROST,
            blurAmount = GlassStylePreset.MINIMAL_FROST.blurAmount,
            glassEffectAmount = GlassStylePreset.MINIMAL_FROST.glassEffectAmount
        )
        val lightPrism = buildLightZenithColors(
            glassPreset = GlassStylePreset.PRISM_LIQUID,
            blurAmount = GlassStylePreset.PRISM_LIQUID.blurAmount,
            glassEffectAmount = GlassStylePreset.PRISM_LIQUID.glassEffectAmount
        )
        assertTrue(lightPrism.glassModalTint.alpha < lightMinimal.glassModalTint.alpha)
        assertTrue(lightPrism.glassSurfaceTint.alpha < lightMinimal.glassSurfaceTint.alpha)

        val darkMinimal = buildDarkZenithColors(
            glassPreset = GlassStylePreset.MINIMAL_FROST,
            blurAmount = GlassStylePreset.MINIMAL_FROST.blurAmount,
            glassEffectAmount = GlassStylePreset.MINIMAL_FROST.glassEffectAmount
        )
        val darkPrism = buildDarkZenithColors(
            glassPreset = GlassStylePreset.PRISM_LIQUID,
            blurAmount = GlassStylePreset.PRISM_LIQUID.blurAmount,
            glassEffectAmount = GlassStylePreset.PRISM_LIQUID.glassEffectAmount
        )
        assertTrue(darkPrism.glassModalTint.alpha < darkMinimal.glassModalTint.alpha)
        assertTrue(darkPrism.glassSurfaceTint.alpha < darkMinimal.glassSurfaceTint.alpha)
    }

    @Test
    fun bottomNavStyles_defaultIsLiquidGlassAndMathScalesSmoothly() {
        val defaults = AppearancePreferencesConfig()
        assertEquals(BottomNavStyle.LIQUID_GLASS_DOCK, defaults.navBarStyle)
        assertEquals(BottomNavStyle.LIQUID_GLASS_DOCK, BottomNavStyle.fromId(null))
        assertEquals(BottomNavStyle.LIQUID_GLASS_DOCK, BottomNavStyle.fromId("unknown_style"))
        assertEquals(6, BottomNavStyle.entries.size)

        BottomNavStyle.entries.forEach { style ->
            assertEquals(style, BottomNavStyle.fromId(style.id))
            val parsed = AppearancePreferencesManager.parseConfig(
                immersiveStickyScroll = false,
                navBarStyleId = style.id
            )
            assertEquals(style, parsed.navBarStyle)
        }

        // Orbital Halo focus & ripple magnification curve
        assertEquals(1.0f, NavBarStyleMath.orbitFocusWeight(2.0f, 2), 0.0001f)
        assertEquals(0.5f, NavBarStyleMath.orbitFocusWeight(1.5f, 2), 0.0001f)
        assertEquals(0.0f, NavBarStyleMath.orbitFocusWeight(0.8f, 2), 0.0001f)
        assertEquals(1.15f, NavBarStyleMath.orbitRippleScale(2.0f, 2), 0.0001f)
        assertEquals(0.90f, NavBarStyleMath.orbitRippleScale(0.0f, 2), 0.0001f)

        // Aurora Capsule weight expansion leaves comfortable room for labels in 5-tab & 6-tab docks
        assertTrue(NavBarStyleMath.auroraCapsuleWeight(isSelected = true, tabCount = 6) > 2.0f)
        assertTrue(NavBarStyleMath.auroraCapsuleWeight(isSelected = true, tabCount = 5) > 2.0f)
        assertEquals(1.0f, NavBarStyleMath.auroraCapsuleWeight(isSelected = false, tabCount = 6), 0.0001f)
    }
}
