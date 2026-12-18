package com.oam.zenithmovies.ui.theme

import androidx.compose.ui.graphics.Color
import com.oam.zenithmovies.core.haptics.HapticConfig
import com.oam.zenithmovies.data.repository.AppAccentMode
import com.oam.zenithmovies.data.repository.AppearancePreferencesConfig
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.data.repository.PerformanceModePolicy
import com.oam.zenithmovies.data.repository.PlayerSeekbarStyle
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
}
