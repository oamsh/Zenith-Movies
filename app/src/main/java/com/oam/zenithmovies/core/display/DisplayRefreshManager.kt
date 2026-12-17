package com.oam.zenithmovies.core.display

import android.app.Activity
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.WindowManager

/**
 * Hardware Display.Mode controller applying UI 60Hz Performance Mode caps
 * and Cinema Frame-Rate cadence matching on Android 6.0+ (API 23+).
 */
object DisplayRefreshManager {

    private const val TAG = "DisplayRefreshManager"

    fun applyUiRefreshCap(activity: Activity, performanceMode: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        runCatching {
            val (modes, active) = readDisplayModes(activity) ?: return
            val target = DisplayRefreshPolicy.selectUiRefreshMode(
                modes = modes,
                activeWidth = active.physicalWidth,
                activeHeight = active.physicalHeight,
                performanceMode = performanceMode
            )
            setPreferredModeId(activity, target?.modeId ?: 0, target?.refreshHz)
        }.onFailure { e ->
            Log.d(TAG, "applyUiRefreshCap skipped: ${e.message}")
        }
    }

    fun applyVideoFrameRateMode(
        activity: Activity,
        videoFps: Float,
        cinemaMatchingEnabled: Boolean,
        performanceMode: Boolean
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        runCatching {
            val (modes, active) = readDisplayModes(activity) ?: return
            val target = DisplayRefreshPolicy.selectCinemaVideoMode(
                modes = modes,
                activeWidth = active.physicalWidth,
                activeHeight = active.physicalHeight,
                videoFps = videoFps,
                performanceMode = performanceMode,
                cinemaMatchingEnabled = cinemaMatchingEnabled
            )
            setPreferredModeId(activity, target?.modeId ?: 0, target?.refreshHz, videoFps)
        }.onFailure { e ->
            Log.d(TAG, "applyVideoFrameRateMode skipped: ${e.message}")
        }
    }

    fun restoreDefaultDisplayMode(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        runCatching {
            setPreferredModeId(activity, 0, null)
        }
    }

    @Suppress("DEPRECATION")
    private fun readDisplayModes(activity: Activity): Pair<List<DisplayModeCandidate>, Display.Mode>? {
        val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display ?: (activity.getSystemService(Activity.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
        } else {
            activity.windowManager?.defaultDisplay
        } ?: return null

        val active = display.mode ?: return null
        val supported = display.supportedModes.orEmpty().map {
            DisplayModeCandidate(
                modeId = it.modeId,
                width = it.physicalWidth,
                height = it.physicalHeight,
                refreshHz = it.refreshRate
            )
        }
        return supported to active
    }

    private fun setPreferredModeId(
        activity: Activity,
        modeId: Int,
        targetHz: Float?,
        videoFps: Float? = null
    ) {
        val window = activity.window ?: return
        val params = window.attributes
        if (params.preferredDisplayModeId == modeId) return
        params.preferredDisplayModeId = modeId
        window.attributes = params
        if (modeId == 0) {
            Log.i(TAG, "Restored default system display refresh rate")
        } else {
            val fpsInfo = videoFps?.takeIf { it > 0f }?.let { " for ${String.format(java.util.Locale.US, "%.3f", it)}fps" }.orEmpty()
            Log.i(TAG, "Switched display modeId=$modeId (${targetHz ?: 0f}Hz)$fpsInfo")
        }
    }
}
