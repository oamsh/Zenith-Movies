package com.oam.zenithmovies.core.haptics

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.roundToLong

object ZenithHaptics {

    @Volatile
    private var lastScrollTickAtMs: Long = 0L
    private const val SCROLL_TICK_COOLDOWN_MS = 38L

    private fun getVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vibratorManager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun getAmplitude(level: HapticLevel): Int {
        return when (level) {
            HapticLevel.LOW -> 85
            HapticLevel.MEDIUM -> 175
            HapticLevel.STRONG -> 255
        }
    }

    private fun scaleDuration(baseMs: Long, duration: HapticDuration): Long {
        return (baseMs * duration.multiplier).roundToLong().coerceAtLeast(3L)
    }

    private fun vibrateOneShot(
        context: Context,
        baseDurationMs: Long,
        amplitudeScale: Float = 1.0f,
        overrideLevel: HapticLevel? = null,
        overrideDuration: HapticDuration? = null
    ) {
        val vibrator = getVibrator(context) ?: return
        if (!vibrator.hasVibrator()) return

        val prefs = HapticPreferencesManager.getInstance(context)
        val config = prefs.currentConfig
        if (overrideLevel == null && !config.isEnabled) return

        val level = overrideLevel ?: config.level
        val duration = overrideDuration ?: config.duration

        val durationMs = scaleDuration(baseDurationMs, duration)
        val amplitude = (getAmplitude(level) * amplitudeScale).toInt().coerceIn(1, 255)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = if (vibrator.hasAmplitudeControl()) {
                    VibrationEffect.createOneShot(durationMs, amplitude)
                } else {
                    VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        } catch (_: Exception) {}
    }

    private fun vibrateWaveform(
        context: Context,
        timings: LongArray,
        baseAmplitudes: IntArray,
        overrideLevel: HapticLevel? = null,
        overrideDuration: HapticDuration? = null
    ) {
        val vibrator = getVibrator(context) ?: return
        if (!vibrator.hasVibrator()) return

        val prefs = HapticPreferencesManager.getInstance(context)
        val config = prefs.currentConfig
        if (overrideLevel == null && !config.isEnabled) return

        val level = overrideLevel ?: config.level
        val duration = overrideDuration ?: config.duration

        val levelFactor = when (level) {
            HapticLevel.LOW -> 0.45f
            HapticLevel.MEDIUM -> 0.75f
            HapticLevel.STRONG -> 1.0f
        }

        val scaledTimings = timings.mapIndexed { index, t ->
            if (index == 0) t else scaleDuration(t, duration)
        }.toLongArray()

        val scaledAmplitudes = baseAmplitudes.map { amp ->
            if (amp == 0) 0 else (amp * levelFactor).toInt().coerceIn(1, 255)
        }.toIntArray()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = if (vibrator.hasAmplitudeControl()) {
                    VibrationEffect.createWaveform(scaledTimings, scaledAmplitudes, -1)
                } else {
                    VibrationEffect.createWaveform(scaledTimings, -1)
                }
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(scaledTimings, -1)
            }
        } catch (_: Exception) {}
    }

    /**
     * Crisp micro-detent tick while scrolling lists and carousels, rate-limited to avoid buzz.
     */
    fun scrollTick(context: Context) {
        val prefs = HapticPreferencesManager.getInstance(context)
        val config = prefs.currentConfig
        if (!config.isEnabled || !config.scrollHaptics) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastScrollTickAtMs < SCROLL_TICK_COOLDOWN_MS) return
        lastScrollTickAtMs = now

        vibrateOneShot(context, baseDurationMs = 5L, amplitudeScale = 0.60f)
    }

    /**
     * Subtle tick for bottom nav items, category/filter chips, slider steps.
     */
    fun tick(context: Context, isNav: Boolean = false) {
        val prefs = HapticPreferencesManager.getInstance(context)
        val config = prefs.currentConfig
        if (!config.isEnabled) return
        if (isNav && !config.navigationHaptics) return
        vibrateOneShot(context, baseDurationMs = 8L)
    }

    /**
     * Crisp tactile click for primary buttons, movie cards, play/pause.
     */
    fun click(context: Context, isPlayer: Boolean = false) {
        val prefs = HapticPreferencesManager.getInstance(context)
        val config = prefs.currentConfig
        if (!config.isEnabled) return
        if (isPlayer && !config.playerHaptics) return
        vibrateOneShot(context, baseDurationMs = 20L)
    }

    /**
     * Firm, pronounced click for long-presses, delete operations, or clear data.
     */
    fun heavyClick(context: Context) {
        val prefs = HapticPreferencesManager.getInstance(context)
        if (!prefs.currentConfig.isEnabled) return
        vibrateOneShot(context, baseDurationMs = 45L)
    }

    /**
     * Rapid double pulse for double-tap seek (+10s / -10s).
     */
    fun doubleClick(context: Context, isPlayer: Boolean = true) {
        val prefs = HapticPreferencesManager.getInstance(context)
        val config = prefs.currentConfig
        if (!config.isEnabled) return
        if (isPlayer && !config.playerHaptics) return

        val timings = longArrayOf(0, 15, 35, 20)
        val amplitudes = intArrayOf(0, 180, 0, 220)
        vibrateWaveform(context, timings, amplitudes)
    }

    /**
     * Boundary bump when swipe gesture reaches 0% (minimum) or 100% (maximum).
     */
    fun gestureBound(context: Context) {
        val prefs = HapticPreferencesManager.getInstance(context)
        val config = prefs.currentConfig
        if (!config.isEnabled || !config.playerHaptics) return

        val timings = longArrayOf(0, 10, 25, 12)
        val amplitudes = intArrayOf(0, 150, 0, 255)
        vibrateWaveform(context, timings, amplitudes)
    }

    /**
     * Ascending positive feedback for completed backups, downloads started.
     */
    fun success(context: Context) {
        val prefs = HapticPreferencesManager.getInstance(context)
        if (!prefs.currentConfig.isEnabled) return

        val timings = longArrayOf(0, 16, 40, 28)
        val amplitudes = intArrayOf(0, 140, 0, 240)
        vibrateWaveform(context, timings, amplitudes)
    }

    /**
     * Alert vibration for failures or invalid actions.
     */
    fun error(context: Context) {
        val prefs = HapticPreferencesManager.getInstance(context)
        if (!prefs.currentConfig.isEnabled) return

        val timings = longArrayOf(0, 45, 40, 45)
        val amplitudes = intArrayOf(0, 230, 0, 255)
        vibrateWaveform(context, timings, amplitudes)
    }

    /**
     * Preview pulse used in Settings when selecting Level or Duration.
     */
    fun testPulse(context: Context, level: HapticLevel, duration: HapticDuration) {
        vibrateOneShot(context, baseDurationMs = 24L, overrideLevel = level, overrideDuration = duration)
    }
}
