package com.oam.zenithmovies.core.display

import kotlin.math.abs
import kotlin.math.roundToInt

data class DisplayModeCandidate(
    val modeId: Int,
    val width: Int,
    val height: Int,
    val refreshHz: Float
)

/**
 * Pure display refresh-rate policy powering:
 * 1. Performance Mode 60Hz cap across app UI on 90Hz/120Hz/144Hz panels.
 * 2. Cinema Frame-Rate Matching in PlayerActivity (eliminating 3:2 pulldown judder
 *    on 23.976/24fps, 25fps, 29.97/30fps, 50fps, and 60fps content).
 */
object DisplayRefreshPolicy {

    private const val PERFORMANCE_MAX_HZ = 65.0f
    private const val RELATIVE_CADENCE_TOLERANCE = 0.012f // ~1.2% handles 23.976 vs 24 / 59.94 vs 60 cleanly

    fun selectUiRefreshMode(
        modes: List<DisplayModeCandidate>,
        activeWidth: Int,
        activeHeight: Int,
        performanceMode: Boolean
    ): DisplayModeCandidate? {
        if (!performanceMode) return null
        val sameRes = modes.filter { it.width == activeWidth && it.height == activeHeight && it.refreshHz > 0f }
        if (sameRes.isEmpty()) return null

        val capped = sameRes.filter { it.refreshHz <= PERFORMANCE_MAX_HZ }
        return if (capped.isNotEmpty()) {
            // Pick closest to 60Hz without exceeding 65Hz
            capped.minByOrNull { abs(it.refreshHz - 60f) }
        } else {
            sameRes.minByOrNull { it.refreshHz }
        }
    }

    fun selectCinemaVideoMode(
        modes: List<DisplayModeCandidate>,
        activeWidth: Int,
        activeHeight: Int,
        videoFps: Float,
        performanceMode: Boolean,
        cinemaMatchingEnabled: Boolean
    ): DisplayModeCandidate? {
        if (!cinemaMatchingEnabled || videoFps <= 1f || videoFps > 240f) {
            return selectUiRefreshMode(modes, activeWidth, activeHeight, performanceMode)
        }

        val sameRes = modes.filter { it.width == activeWidth && it.height == activeHeight && it.refreshHz > 0f }
        if (sameRes.isEmpty()) return null

        val pool = if (performanceMode) {
            sameRes.filter { it.refreshHz <= PERFORMANCE_MAX_HZ }.ifEmpty { sameRes }
        } else {
            sameRes
        }

        val harmonicMatches = pool.mapNotNull { mode ->
            val k = (mode.refreshHz / videoFps).roundToInt().coerceAtLeast(1)
            val idealHz = k * videoFps
            val relErr = abs(mode.refreshHz - idealHz) / idealHz
            if (relErr <= RELATIVE_CADENCE_TOLERANCE) {
                Triple(mode, relErr, k)
            } else {
                null
            }
        }

        if (harmonicMatches.isEmpty()) {
            return if (performanceMode) selectUiRefreshMode(modes, activeWidth, activeHeight, true) else null
        }

        return harmonicMatches.sortedWith(
            compareByDescending<Triple<DisplayModeCandidate, Float, Int>> { (mode, _, _) ->
                // Prefer >= 47Hz (e.g. 48Hz/50Hz/60Hz/120Hz) over 24Hz so seekbar/overlays stay responsive
                if (mode.refreshHz >= 47f) 1 else 0
            }.thenBy { (mode, _, _) ->
                if (performanceMode) mode.refreshHz else -mode.refreshHz
            }.thenBy { (_, relErr, _) ->
                relErr
            }
        ).first().first
    }
}
