package com.oam.zenithmovies.ui.theme

import androidx.compose.ui.graphics.Color
import com.oam.zenithmovies.core.haptics.HapticConfig
import com.oam.zenithmovies.data.repository.AppearancePreferencesConfig
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.ui.screens.main.SmartScrollBehaviorTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearancePreferencesAndThemeTest {

    @Test
    fun defaults_haveImmersiveScrollDisabledAndDarkThemeOnly() {
        val defaults = AppearancePreferencesConfig()
        assertFalse("Immersive Sticky Scroll must be disabled by default", defaults.immersiveStickyScroll)

        val enabledConfig = AppearancePreferencesManager.parseConfig(immersiveStickyScroll = true)
        assertTrue(enabledConfig.immersiveStickyScroll)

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
}
