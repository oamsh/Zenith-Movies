package com.oam.zenithmovies.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.oam.zenithmovies.ui.theme.MaterialYouAccentResolver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppAccentMode(
    val id: String,
    val displayName: String,
    val description: String
) {
    DEFAULT_RED(
        id = "default_red",
        displayName = "Zenith Red (Default)",
        description = "Classic signature crimson theme"
    ),
    MATERIAL_YOU(
        id = "material_you",
        displayName = "Material You (Wallpaper)",
        description = "Matches your phone wallpaper across HyperOS, OxygenOS, OriginOS, One UI & Pixel"
    ),
    CUSTOM(
        id = "custom",
        displayName = "Custom Color",
        description = "Pick any accent color from presets or the color picker"
    );

    companion object {
        fun fromId(id: String?): AppAccentMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: DEFAULT_RED
    }
}

enum class PlayerSeekbarStyle(
    val id: String,
    val displayName: String,
    val description: String
) {
    ZENITH_GLOW(
        id = "zenith_glow",
        displayName = "Zenith Glow",
        description = "Sleek purple gradient rail with a glowing white thumb"
    ),
    CINEMA_CRIMSON(
        id = "cinema_crimson",
        displayName = "Cinema Crimson",
        description = "Bold crimson theater track with a haloed red-white handle"
    ),
    LIQUID_CAPSULE(
        id = "liquid_capsule",
        displayName = "Liquid Capsule",
        description = "Frosted capsule rail with cyan-to-violet neon fill & needle"
    ),
    WAVEFORM_BARS(
        id = "waveform_bars",
        displayName = "Waveform Bars",
        description = "Dynamic equalizer bars that illuminate as playback advances"
    ),
    MINIMAL_PILL(
        id = "minimal_pill",
        displayName = "Minimal Pill",
        description = "Borderless frosted glass rail that expands smoothly on scrub"
    ),
    LASER_COMET(
        id = "laser_comet",
        displayName = "Laser Comet",
        description = "Ultra-thin neon beam with a luminous comet head at playhead"
    );

    companion object {
        fun fromId(id: String?): PlayerSeekbarStyle =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ZENITH_GLOW
    }
}

enum class ScrollAnimationStyle(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val description: String
) {
    SILK_SCALE(
        id = "silk_scale",
        displayName = "Silk Scale",
        shortLabel = "Silk",
        description = "Centered cards stay sharp while scrolling edges shrink & lift gently"
    ),
    DEPTH_PERSPECTIVE(
        id = "depth_perspective",
        displayName = "3D Cinema Tilt",
        shortLabel = "3D Tilt",
        description = "Perspective 3D depth tilt along horizontal carousels & page edges"
    ),
    CAROUSEL_DECK(
        id = "carousel_deck",
        displayName = "Card Stack Fan",
        shortLabel = "Deck",
        description = "Dynamic fanned deck rotation & arched lift while swiping cards"
    ),
    FLUID_GLIDE(
        id = "fluid_glide",
        displayName = "Fluid Glide",
        shortLabel = "Glide",
        description = "Parallax edge slide & silky opacity reveal with zero rotation"
    );

    companion object {
        fun fromId(id: String?): ScrollAnimationStyle =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SILK_SCALE
    }
}

data class AppearancePreferencesConfig(
    val immersiveStickyScroll: Boolean = false,
    val seekbarStyle: PlayerSeekbarStyle = PlayerSeekbarStyle.ZENITH_GLOW,
    val accentMode: AppAccentMode = AppAccentMode.DEFAULT_RED,
    val customAccentArgb: Int = MaterialYouAccentResolver.DEFAULT_RED_ARGB,
    val liquidGlassEnabled: Boolean = true,
    val performanceModeEnabled: Boolean = false,
    val cinemaFrameRateMatching: Boolean = true,
    val wifiOnlyDownloads: Boolean = false,
    val showHomeModeSwitch: Boolean = true,
    val scrollAnimationsEnabled: Boolean = true,
    val scrollAnimationStyle: ScrollAnimationStyle = ScrollAnimationStyle.SILK_SCALE,
    val onDeviceRecommendationsEnabled: Boolean = true,
    val videoSharpeningEnabled: Boolean = false,
    val videoSharpeningLevel: String = "balanced",
    val cinemaAmbilightEnabled: Boolean = false,
    val cinemaAmbilightLevel: String = "cinema"
)

/**
 * Persists Home/navigation scroll behavior, player seekbar, and app accent/Material You preferences.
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
            immersiveStickyScroll = prefs.getBoolean(KEY_IMMERSIVE_SCROLL, false),
            seekbarStyleId = prefs.getString(KEY_SEEKBAR_STYLE, PlayerSeekbarStyle.ZENITH_GLOW.id),
            accentModeId = prefs.getString(KEY_ACCENT_MODE, AppAccentMode.DEFAULT_RED.id),
            customAccentArgb = prefs.getInt(KEY_CUSTOM_ACCENT_ARGB, MaterialYouAccentResolver.DEFAULT_RED_ARGB),
            liquidGlassEnabled = prefs.getBoolean(KEY_LIQUID_GLASS_ENABLED, true),
            performanceModeEnabled = prefs.getBoolean(KEY_PERFORMANCE_MODE, false),
            cinemaFrameRateMatching = prefs.getBoolean(KEY_CINEMA_FRAMERATE_MATCHING, true),
            wifiOnlyDownloads = prefs.getBoolean(KEY_WIFI_ONLY_DOWNLOADS, false),
            showHomeModeSwitch = prefs.getBoolean(KEY_SHOW_HOME_MODE_SWITCH, true),
            scrollAnimationsEnabled = prefs.getBoolean(KEY_SCROLL_ANIMATIONS_ENABLED, true),
            scrollAnimationStyleId = prefs.getString(KEY_SCROLL_ANIMATION_STYLE, ScrollAnimationStyle.SILK_SCALE.id),
            onDeviceRecommendationsEnabled = prefs.getBoolean(KEY_ON_DEVICE_RECOMMENDATIONS_ENABLED, true),
            videoSharpeningEnabled = prefs.getBoolean(KEY_VIDEO_SHARPENING_ENABLED, false),
            videoSharpeningLevel = prefs.getString(KEY_VIDEO_SHARPENING_LEVEL, "balanced"),
            cinemaAmbilightEnabled = prefs.getBoolean(KEY_CINEMA_AMBILIGHT_ENABLED, false),
            cinemaAmbilightLevel = prefs.getString(KEY_CINEMA_AMBILIGHT_LEVEL, "cinema")
        )
    }

    fun setImmersiveStickyScroll(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_IMMERSIVE_SCROLL, enabled).apply()
        _configFlow.value = _configFlow.value.copy(immersiveStickyScroll = enabled)
    }

    fun setSeekbarStyle(style: PlayerSeekbarStyle) {
        prefs.edit().putString(KEY_SEEKBAR_STYLE, style.id).apply()
        _configFlow.value = _configFlow.value.copy(seekbarStyle = style)
    }

    fun setAccentMode(mode: AppAccentMode) {
        prefs.edit().putString(KEY_ACCENT_MODE, mode.id).apply()
        _configFlow.value = _configFlow.value.copy(accentMode = mode)
    }

    fun setCustomAccentArgb(argb: Int) {
        val safeArgb = MaterialYouAccentResolver.sanitizeCustomAccentForDarkUi(argb)
        prefs.edit()
            .putString(KEY_ACCENT_MODE, AppAccentMode.CUSTOM.id)
            .putInt(KEY_CUSTOM_ACCENT_ARGB, safeArgb)
            .apply()
        _configFlow.value = _configFlow.value.copy(
            accentMode = AppAccentMode.CUSTOM,
            customAccentArgb = safeArgb
        )
    }

    fun setLiquidGlassEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LIQUID_GLASS_ENABLED, enabled).apply()
        _configFlow.value = _configFlow.value.copy(liquidGlassEnabled = enabled)
    }

    fun setPerformanceModeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PERFORMANCE_MODE, enabled).apply()
        _configFlow.value = _configFlow.value.copy(performanceModeEnabled = enabled)
    }

    fun setCinemaFrameRateMatching(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CINEMA_FRAMERATE_MATCHING, enabled).apply()
        _configFlow.value = _configFlow.value.copy(cinemaFrameRateMatching = enabled)
    }

    fun setWifiOnlyDownloads(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY_DOWNLOADS, enabled).apply()
        _configFlow.value = _configFlow.value.copy(wifiOnlyDownloads = enabled)
    }

    fun setShowHomeModeSwitch(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_HOME_MODE_SWITCH, enabled).apply()
        _configFlow.value = _configFlow.value.copy(showHomeModeSwitch = enabled)
    }

    fun setScrollAnimationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SCROLL_ANIMATIONS_ENABLED, enabled).apply()
        _configFlow.value = _configFlow.value.copy(scrollAnimationsEnabled = enabled)
    }

    fun setScrollAnimationStyle(style: ScrollAnimationStyle) {
        prefs.edit().putString(KEY_SCROLL_ANIMATION_STYLE, style.id).apply()
        _configFlow.value = _configFlow.value.copy(scrollAnimationStyle = style)
    }

    fun setOnDeviceRecommendationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ON_DEVICE_RECOMMENDATIONS_ENABLED, enabled).apply()
        _configFlow.value = _configFlow.value.copy(onDeviceRecommendationsEnabled = enabled)
    }

    fun setVideoSharpeningEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VIDEO_SHARPENING_ENABLED, enabled).apply()
        _configFlow.value = _configFlow.value.copy(videoSharpeningEnabled = enabled)
    }

    fun setVideoSharpeningLevel(levelId: String) {
        val clean = levelId.trim().lowercase().ifBlank { "balanced" }
        prefs.edit().putString(KEY_VIDEO_SHARPENING_LEVEL, clean).apply()
        _configFlow.value = _configFlow.value.copy(videoSharpeningLevel = clean)
    }

    fun setCinemaAmbilightEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CINEMA_AMBILIGHT_ENABLED, enabled).apply()
        _configFlow.value = _configFlow.value.copy(cinemaAmbilightEnabled = enabled)
    }

    fun setCinemaAmbilightLevel(levelId: String) {
        val clean = levelId.trim().lowercase().ifBlank { "cinema" }
        prefs.edit().putString(KEY_CINEMA_AMBILIGHT_LEVEL, clean).apply()
        _configFlow.value = _configFlow.value.copy(cinemaAmbilightLevel = clean)
    }

    companion object {
        private const val PREFS_NAME = "zenith_appearance_prefs"
        private const val KEY_IMMERSIVE_SCROLL = "immersive_sticky_scroll"
        private const val KEY_SEEKBAR_STYLE = "player_seekbar_style"
        private const val KEY_ACCENT_MODE = "app_accent_mode"
        private const val KEY_CUSTOM_ACCENT_ARGB = "app_custom_accent_argb"
        private const val KEY_LIQUID_GLASS_ENABLED = "liquid_glass_enabled"
        private const val KEY_PERFORMANCE_MODE = "performance_mode_enabled"
        private const val KEY_CINEMA_FRAMERATE_MATCHING = "cinema_framerate_matching"
        private const val KEY_WIFI_ONLY_DOWNLOADS = "wifi_only_downloads"
        private const val KEY_SHOW_HOME_MODE_SWITCH = "show_home_mode_switch"
        private const val KEY_SCROLL_ANIMATIONS_ENABLED = "scroll_animations_enabled"
        private const val KEY_SCROLL_ANIMATION_STYLE = "scroll_animation_style"
        private const val KEY_ON_DEVICE_RECOMMENDATIONS_ENABLED = "on_device_recommendations_enabled"
        private const val KEY_VIDEO_SHARPENING_ENABLED = "video_sharpening_enabled"
        private const val KEY_VIDEO_SHARPENING_LEVEL = "video_sharpening_level"
        private const val KEY_CINEMA_AMBILIGHT_ENABLED = "cinema_ambilight_enabled"
        private const val KEY_CINEMA_AMBILIGHT_LEVEL = "cinema_ambilight_level"

        @Volatile
        private var instance: AppearancePreferencesManager? = null

        fun getInstance(context: Context): AppearancePreferencesManager {
            return instance ?: synchronized(this) {
                instance ?: AppearancePreferencesManager(context).also { instance = it }
            }
        }

        fun parseConfig(
            immersiveStickyScroll: Boolean,
            seekbarStyleId: String? = null,
            accentModeId: String? = null,
            customAccentArgb: Int = MaterialYouAccentResolver.DEFAULT_RED_ARGB,
            liquidGlassEnabled: Boolean = true,
            performanceModeEnabled: Boolean = false,
            cinemaFrameRateMatching: Boolean = true,
            wifiOnlyDownloads: Boolean = false,
            showHomeModeSwitch: Boolean = true,
            scrollAnimationsEnabled: Boolean = true,
            scrollAnimationStyleId: String? = null,
            onDeviceRecommendationsEnabled: Boolean = true,
            videoSharpeningEnabled: Boolean = false,
            videoSharpeningLevel: String? = null,
            cinemaAmbilightEnabled: Boolean = false,
            cinemaAmbilightLevel: String? = null
        ): AppearancePreferencesConfig {
            return AppearancePreferencesConfig(
                immersiveStickyScroll = immersiveStickyScroll,
                seekbarStyle = PlayerSeekbarStyle.fromId(seekbarStyleId),
                accentMode = AppAccentMode.fromId(accentModeId),
                customAccentArgb = MaterialYouAccentResolver.sanitizeCustomAccentForDarkUi(customAccentArgb),
                liquidGlassEnabled = liquidGlassEnabled,
                performanceModeEnabled = performanceModeEnabled,
                cinemaFrameRateMatching = cinemaFrameRateMatching,
                wifiOnlyDownloads = wifiOnlyDownloads,
                showHomeModeSwitch = showHomeModeSwitch,
                scrollAnimationsEnabled = scrollAnimationsEnabled,
                scrollAnimationStyle = ScrollAnimationStyle.fromId(scrollAnimationStyleId),
                onDeviceRecommendationsEnabled = onDeviceRecommendationsEnabled,
                videoSharpeningEnabled = videoSharpeningEnabled,
                videoSharpeningLevel = videoSharpeningLevel?.trim()?.lowercase()?.ifBlank { "balanced" } ?: "balanced",
                cinemaAmbilightEnabled = cinemaAmbilightEnabled,
                cinemaAmbilightLevel = cinemaAmbilightLevel?.trim()?.lowercase()?.ifBlank { "cinema" } ?: "cinema"
            )
        }
    }
}
