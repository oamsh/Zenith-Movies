package com.oam.zenithmovies.core.haptics

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class HapticLevel(val displayName: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    STRONG("Hard")
}

enum class HapticDuration(val displayName: String, val multiplier: Float) {
    SHORT("Short", 0.7f),
    NORMAL("Normal", 1.0f),
    LONG("Extended", 1.4f)
}

data class HapticConfig(
    val isEnabled: Boolean = true,
    val level: HapticLevel = HapticLevel.MEDIUM,
    val duration: HapticDuration = HapticDuration.NORMAL,
    val navigationHaptics: Boolean = true,
    val playerHaptics: Boolean = true,
    val scrollHaptics: Boolean = true
)

class HapticPreferencesManager private constructor(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _configFlow = MutableStateFlow(loadConfig())
    val configFlow: StateFlow<HapticConfig> = _configFlow.asStateFlow()

    val currentConfig: HapticConfig
        get() = _configFlow.value

    private fun loadConfig(): HapticConfig {
        val isEnabled = prefs.getBoolean(KEY_ENABLED, true)
        val levelName = prefs.getString(KEY_LEVEL, HapticLevel.MEDIUM.name) ?: HapticLevel.MEDIUM.name
        val durationName = prefs.getString(KEY_DURATION, HapticDuration.NORMAL.name) ?: HapticDuration.NORMAL.name
        val navHaptics = prefs.getBoolean(KEY_NAV_HAPTICS, true)
        val playerHaptics = prefs.getBoolean(KEY_PLAYER_HAPTICS, true)
        val scrollHaptics = prefs.getBoolean(KEY_SCROLL_HAPTICS, true)

        val level = try {
            HapticLevel.valueOf(levelName)
        } catch (_: Exception) {
            HapticLevel.MEDIUM
        }

        val duration = try {
            HapticDuration.valueOf(durationName)
        } catch (_: Exception) {
            HapticDuration.NORMAL
        }

        return HapticConfig(
            isEnabled = isEnabled,
            level = level,
            duration = duration,
            navigationHaptics = navHaptics,
            playerHaptics = playerHaptics,
            scrollHaptics = scrollHaptics
        )
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        _configFlow.value = _configFlow.value.copy(isEnabled = enabled)
    }

    fun setLevel(level: HapticLevel) {
        prefs.edit().putString(KEY_LEVEL, level.name).apply()
        _configFlow.value = _configFlow.value.copy(level = level)
    }

    fun setDuration(duration: HapticDuration) {
        prefs.edit().putString(KEY_DURATION, duration.name).apply()
        _configFlow.value = _configFlow.value.copy(duration = duration)
    }

    fun setNavigationHaptics(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NAV_HAPTICS, enabled).apply()
        _configFlow.value = _configFlow.value.copy(navigationHaptics = enabled)
    }

    fun setPlayerHaptics(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PLAYER_HAPTICS, enabled).apply()
        _configFlow.value = _configFlow.value.copy(playerHaptics = enabled)
    }

    fun setScrollHaptics(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SCROLL_HAPTICS, enabled).apply()
        _configFlow.value = _configFlow.value.copy(scrollHaptics = enabled)
    }

    companion object {
        private const val PREFS_NAME = "zenith_haptic_preferences"
        private const val KEY_ENABLED = "haptic_enabled"
        private const val KEY_LEVEL = "haptic_level"
        private const val KEY_DURATION = "haptic_duration"
        private const val KEY_NAV_HAPTICS = "haptic_nav"
        private const val KEY_PLAYER_HAPTICS = "haptic_player"
        private const val KEY_SCROLL_HAPTICS = "haptic_scroll"

        @Volatile
        private var INSTANCE: HapticPreferencesManager? = null

        fun getInstance(context: Context): HapticPreferencesManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: HapticPreferencesManager(context).also { INSTANCE = it }
            }
        }
    }
}
