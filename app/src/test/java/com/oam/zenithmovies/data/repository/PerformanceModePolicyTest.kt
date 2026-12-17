package com.oam.zenithmovies.data.repository

import com.oam.zenithmovies.streaming.player.SeamlessSwitchPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceModePolicyTest {

    @Test
    fun exoPlayerProfile_shrinksBuffersAndDisablesHotSwapAndParallelStreamsWhenEnabled() {
        val standard = PerformanceModePolicy.exoPlayerProfile(performanceMode = false)
        assertEquals(20_000, standard.minBufferMs)
        assertEquals(60_000, standard.maxBufferMs)
        assertEquals(15_000, standard.backBufferMs)
        assertTrue(standard.allowDualPlayerHotSwap)
        assertTrue(standard.allowParallelRangeStreams)

        val lowEnd = PerformanceModePolicy.exoPlayerProfile(performanceMode = true)
        assertEquals(10_000, lowEnd.minBufferMs)
        assertEquals(25_000, lowEnd.maxBufferMs)
        assertEquals(1_000, lowEnd.bufferForPlaybackMs)
        assertEquals(2_000, lowEnd.bufferForPlaybackAfterRebufferMs)
        assertEquals(5_000, lowEnd.backBufferMs)
        assertFalse(lowEnd.allowDualPlayerHotSwap)
        assertFalse(lowEnd.allowParallelRangeStreams)
    }

    @Test
    fun imageLoaderProfile_capsCacheUsesRgb565AndDisablesCrossfadeWhenEnabled() {
        val standard = PerformanceModePolicy.imageLoaderProfile(performanceMode = false)
        assertEquals(0.25, standard.memoryCachePercent, 0.0001)
        assertEquals(250L * 1024L * 1024L, standard.diskCacheMaxBytes)
        assertFalse(standard.allowRgb565)
        assertTrue(standard.crossfadeEnabled)

        val lowEnd = PerformanceModePolicy.imageLoaderProfile(performanceMode = true)
        assertEquals(0.12, lowEnd.memoryCachePercent, 0.0001)
        assertEquals(120L * 1024L * 1024L, lowEnd.diskCacheMaxBytes)
        assertTrue(lowEnd.allowRgb565)
        assertFalse(lowEnd.crossfadeEnabled)
    }

    @Test
    fun effectiveToggles_overrideWithoutDestroyingUserPreferences() {
        // When Performance Mode is ON, heavy visual features are suppressed
        assertFalse(PerformanceModePolicy.effectiveLiquidGlassEnabled(userLiquidGlassEnabled = true, performanceMode = true))
        assertFalse(PerformanceModePolicy.effectiveAmbientEnabled(userAmbientEnabled = true, performanceMode = true))
        assertFalse(PerformanceModePolicy.effectiveStickyScrollEnabled(userStickyScrollEnabled = true, performanceMode = true))

        // When Performance Mode is turned back OFF, user preferences take effect again
        assertTrue(PerformanceModePolicy.effectiveLiquidGlassEnabled(userLiquidGlassEnabled = true, performanceMode = false))
        assertTrue(PerformanceModePolicy.effectiveAmbientEnabled(userAmbientEnabled = true, performanceMode = false))
        assertTrue(PerformanceModePolicy.effectiveStickyScrollEnabled(userStickyScrollEnabled = true, performanceMode = false))

        assertFalse(PerformanceModePolicy.effectiveLiquidGlassEnabled(userLiquidGlassEnabled = false, performanceMode = false))
        assertFalse(PerformanceModePolicy.effectiveAmbientEnabled(userAmbientEnabled = false, performanceMode = false))
        assertFalse(PerformanceModePolicy.effectiveStickyScrollEnabled(userStickyScrollEnabled = false, performanceMode = false))
    }

    @Test
    fun isLowEndDeviceRecommended_detectsFourGbOrLessAndLowRamFlag() {
        val threeGb = 3L * 1024L * 1024L * 1024L
        val fourGb = 4L * 1024L * 1024L * 1024L
        val eightGb = 8L * 1024L * 1024L * 1024L

        assertTrue(PerformanceModePolicy.isLowEndDeviceRecommended(threeGb, isLowRamDevice = false))
        assertTrue(PerformanceModePolicy.isLowEndDeviceRecommended(fourGb, isLowRamDevice = false))
        assertFalse(PerformanceModePolicy.isLowEndDeviceRecommended(eightGb, isLowRamDevice = false))
        assertTrue(PerformanceModePolicy.isLowEndDeviceRecommended(eightGb, isLowRamDevice = true))
        assertFalse(PerformanceModePolicy.isLowEndDeviceRecommended(0L, isLowRamDevice = false))
    }

    @Test
    fun seamlessSwitchPolicy_respectsDualPlayerHotSwapDisabledInPerformanceMode() {
        assertTrue(
            SeamlessSwitchPolicy.canUseDualPlayerHotSwap(
                isMainPlayerReady = true,
                currentUrl = "https://cdn.example.com/movie-720.mp4",
                targetUrl = "https://cdn.example.com/movie-1080.mp4",
                isBuffering = false,
                isCurrentErrored = false,
                allowDualPlayerHotSwap = true
            )
        )
        assertFalse(
            SeamlessSwitchPolicy.canUseDualPlayerHotSwap(
                isMainPlayerReady = true,
                currentUrl = "https://cdn.example.com/movie-720.mp4",
                targetUrl = "https://cdn.example.com/movie-1080.mp4",
                isBuffering = false,
                isCurrentErrored = false,
                allowDualPlayerHotSwap = false
            )
        )
    }
}
