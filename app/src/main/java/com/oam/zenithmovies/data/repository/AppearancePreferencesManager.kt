package com.oam.zenithmovies.data.repository

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppearancePreferencesConfig(
    val immersiveStickyScroll: Boolean = false
)

/**
 * Persists Home and navigation scroll behavior preference
 * (Classic stock scrolling by default vs Immersive Sticky Scroll).
 */
class AppearancePreferencesManager private constructor(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _configFlow = MutableStateFlow(loadConfig())
    val configFlow: StateFlow<AppearancePreferencesConfig> = _configFlow.asStateFlow()

    val currentConfig: AppearancePreferencesConfig
        get() = _configFlow.value

    private fun loadConfig(): AppearancePreferencesConfig {
        return parseConfig(
            immersiveStickyScroll = prefs.getBoolean(KEY_IMMERSIVE_SCROLL, false)
        )
    }

    fun setImmersiveStickyScroll(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_IMMERSIVE_SCROLL, enabled).apply()
        _configFlow.value = _configFlow.value.copy(immersiveStickyScroll = enabled)
    }

    companion object {
        private const val PREFS_NAME = "zenith_appearance_prefs"
        private const val KEY_IMMERSIVE_SCROLL = "immersive_sticky_scroll"

        @Volatile
        private var instance: AppearancePreferencesManager? = null

        fun getInstance(context: Context): AppearancePreferencesManager {
            return instance ?: synchronized(this) {
                instance ?: AppearancePreferencesManager(context).also { instance = it }
            }
        }

        fun parseConfig(
            immersiveStickyScroll: Boolean
        ): AppearancePreferencesConfig {
            return AppearancePreferencesConfig(
                immersiveStickyScroll = immersiveStickyScroll
            )
        }
    }
}
