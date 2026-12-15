package com.oam.zenithmovies.data.repository

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Visual rendering mode for adaptive poster ambient lighting behind Home & Details screens.
 */
enum class AmbientGlowStyle(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val subtitle: String
) {
    BLUR_REFLECTION(
        id = "blur_reflection",
        displayName = "Blur Reflection Only",
        shortLabel = "Reflection",
        subtitle = "Frosted upside-down artwork bleed gently fading into black"
    ),
    CINEMATIC_BLEND(
        id = "cinematic_blend",
        displayName = "Cinematic Blend",
        shortLabel = "Blend",
        subtitle = "Soft blurred poster reflection merged with adaptive color aura"
    ),
    COLOR_GLOW(
        id = "color_glow",
        displayName = "Color Glow Only",
        shortLabel = "Color",
        subtitle = "Smooth multi-tone accent halo sampled from poster colors"
    );

    companion object {
        fun fromId(id: String?): AmbientGlowStyle =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: BLUR_REFLECTION
    }
}

/**
 * Intensity preset controlling how bright the extracted glow & blurred reflection appear.
 */
enum class AmbientGlowIntensity(
    val id: String,
    val displayName: String,
    val alphaMultiplier: Float
) {
    VIVID("vivid", "Vivid", 1.40f),
    BALANCED("balanced", "Balanced", 1.0f),
    SUBTLE("subtle", "Subtle", 0.65f);

    companion object {
        fun fromId(id: String?): AmbientGlowIntensity =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: VIVID
    }
}

data class AmbientBackdropConfig(
    val enabled: Boolean = true,
    val style: AmbientGlowStyle = AmbientGlowStyle.BLUR_REFLECTION,
    val intensity: AmbientGlowIntensity = AmbientGlowIntensity.VIVID
) {
    val showsColorGlow: Boolean
        get() = enabled && (style == AmbientGlowStyle.CINEMATIC_BLEND || style == AmbientGlowStyle.COLOR_GLOW)

    val showsBlurReflection: Boolean
        get() = enabled && (style == AmbientGlowStyle.CINEMATIC_BLEND || style == AmbientGlowStyle.BLUR_REFLECTION)
}

/**
 * Persists user preferences for the adaptive poster ambient glow and blurred reflection backdrop.
 */
class AmbientBackdropPreferenceManager private constructor(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _configFlow = MutableStateFlow(loadConfig())
    val configFlow: StateFlow<AmbientBackdropConfig> = _configFlow.asStateFlow()

    val currentConfig: AmbientBackdropConfig
        get() = _configFlow.value

    private fun loadConfig(): AmbientBackdropConfig {
        return parseConfig(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            styleId = prefs.getString(KEY_STYLE, AmbientGlowStyle.BLUR_REFLECTION.id),
            intensityId = prefs.getString(KEY_INTENSITY, AmbientGlowIntensity.VIVID.id)
        )
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        _configFlow.value = _configFlow.value.copy(enabled = enabled)
    }

    fun setStyle(style: AmbientGlowStyle) {
        prefs.edit().putString(KEY_STYLE, style.id).apply()
        _configFlow.value = _configFlow.value.copy(style = style)
    }

    fun setIntensity(intensity: AmbientGlowIntensity) {
        prefs.edit().putString(KEY_INTENSITY, intensity.id).apply()
        _configFlow.value = _configFlow.value.copy(intensity = intensity)
    }

    companion object {
        private const val PREFS_NAME = "zenith_ambient_backdrop_prefs"
        private const val KEY_ENABLED = "ambient_enabled"
        private const val KEY_STYLE = "ambient_style"
        private const val KEY_INTENSITY = "ambient_intensity"

        @Volatile
        private var instance: AmbientBackdropPreferenceManager? = null

        fun getInstance(context: Context): AmbientBackdropPreferenceManager {
            return instance ?: synchronized(this) {
                instance ?: AmbientBackdropPreferenceManager(context).also { instance = it }
            }
        }

        fun parseConfig(
            enabled: Boolean,
            styleId: String?,
            intensityId: String?
        ): AmbientBackdropConfig {
            return AmbientBackdropConfig(
                enabled = enabled,
                style = AmbientGlowStyle.fromId(styleId),
                intensity = AmbientGlowIntensity.fromId(intensityId)
            )
        }
    }
}
