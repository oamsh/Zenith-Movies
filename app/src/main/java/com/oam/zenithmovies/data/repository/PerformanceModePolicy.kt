package com.oam.zenithmovies.data.repository

import android.app.ActivityManager
import android.content.Context

data class ExoPlayerBufferProfile(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val backBufferMs: Int,
    val allowDualPlayerHotSwap: Boolean,
    val allowParallelRangeStreams: Boolean
)

data class ImageLoaderProfile(
    val memoryCachePercent: Double,
    val diskCacheMaxBytes: Long,
    val allowRgb565: Boolean,
    val crossfadeEnabled: Boolean
)

/**
 * Pure policy defining runtime hardware/memory optimizations applied when Performance Mode
 * is enabled for low-end Android devices.
 */
object PerformanceModePolicy {

    private const val LOW_RAM_RECOMMENDED_BYTES: Long = 4L * 1024L * 1024L * 1024L // 4 GiB

    fun exoPlayerProfile(performanceMode: Boolean): ExoPlayerBufferProfile {
        return if (performanceMode) {
            ExoPlayerBufferProfile(
                minBufferMs = 10_000,
                maxBufferMs = 25_000,
                bufferForPlaybackMs = 1_000,
                bufferForPlaybackAfterRebufferMs = 2_000,
                backBufferMs = 5_000,
                allowDualPlayerHotSwap = false,
                allowParallelRangeStreams = false
            )
        } else {
            ExoPlayerBufferProfile(
                minBufferMs = 20_000,
                maxBufferMs = 60_000,
                bufferForPlaybackMs = 1_500,
                bufferForPlaybackAfterRebufferMs = 3_000,
                backBufferMs = 15_000,
                allowDualPlayerHotSwap = true,
                allowParallelRangeStreams = true
            )
        }
    }

    fun imageLoaderProfile(performanceMode: Boolean): ImageLoaderProfile {
        return if (performanceMode) {
            ImageLoaderProfile(
                memoryCachePercent = 0.12,
                diskCacheMaxBytes = 120L * 1024L * 1024L,
                allowRgb565 = true,
                crossfadeEnabled = false
            )
        } else {
            ImageLoaderProfile(
                memoryCachePercent = 0.25,
                diskCacheMaxBytes = 250L * 1024L * 1024L,
                allowRgb565 = false,
                crossfadeEnabled = true
            )
        }
    }

    fun effectiveLiquidGlassEnabled(
        userLiquidGlassEnabled: Boolean,
        performanceMode: Boolean
    ): Boolean = !performanceMode && userLiquidGlassEnabled

    fun effectiveAmbientEnabled(
        userAmbientEnabled: Boolean,
        performanceMode: Boolean
    ): Boolean = !performanceMode && userAmbientEnabled

    fun effectiveStickyScrollEnabled(
        userStickyScrollEnabled: Boolean,
        performanceMode: Boolean
    ): Boolean = !performanceMode && userStickyScrollEnabled

    fun effectiveModeTransitionEnabled(performanceMode: Boolean): Boolean = !performanceMode

    fun effectiveScrollAnimationsEnabled(
        userScrollAnimationsEnabled: Boolean,
        performanceMode: Boolean
    ): Boolean = !performanceMode && userScrollAnimationsEnabled

    fun isLowEndDeviceRecommended(
        totalRamBytes: Long,
        isLowRamDevice: Boolean
    ): Boolean {
        return isLowRamDevice || (totalRamBytes in 1L..LOW_RAM_RECOMMENDED_BYTES)
    }

    fun detectLowEndDevice(context: Context): Boolean {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            isLowEndDeviceRecommended(
                totalRamBytes = memInfo.totalMem,
                isLowRamDevice = am.isLowRamDevice
            )
        }.getOrDefault(false)
    }
}
