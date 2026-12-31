package com.oam.zenithmovies.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.oam.zenithmovies.ui.theme.MaterialYouAccentResolver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppThemeMode(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val description: String
) {
    AUTO(
        id = "auto",
        displayName = "Auto (System)",
        shortLabel = "Auto",
        description = "Follows your device system dark/light appearance"
    ),
    DARK(
        id = "dark",
        displayName = "Dark (Obsidian)",
        shortLabel = "Dark",
        description = "True black cinema canvas with luminous glass surfaces"
    ),
    LIGHT(
        id = "light",
        displayName = "Light (Porcelain)",
        shortLabel = "Light",
        description = "Airy pearl canvas, crisp ink typography & frosted glass"
    );

    companion object {
        fun fromId(id: String?): AppThemeMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: DARK
    }
}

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

enum class BottomNavStyle(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val tagline: String
) {
    LIQUID_GLASS_DOCK(
        id = "liquid_glass_dock",
        displayName = "Liquid Glass Dock",
        shortLabel = "Liquid Glass",
        tagline = "Refractive floating dock with draggable optical glass droplet"
    ),
    AURORA_CAPSULE(
        id = "aurora_capsule",
        displayName = "Aurora Capsule",
        shortLabel = "Capsule",
        tagline = "Selected tab expands into a glowing gradient pill revealing its label"
    ),
    SPATIAL_TILES(
        id = "spatial_tiles",
        displayName = "Spatial Glass Tiles",
        shortLabel = "Spatial Tiles",
        tagline = "Detached frosted tiles lift, tilt & glow independently per tab"
    ),
    CYBER_BEAM(
        id = "cyber_beam",
        displayName = "Spotlight Beam",
        shortLabel = "Spotlight",
        tagline = "Cinema dock with a gliding laser rail and downward spotlight glow"
    ),
    ORBIT_BAR(
        id = "orbit_bar",
        displayName = "Orbital Halo",
        shortLabel = "Orbit",
        tagline = "Floating glass strip with rotating orbital rings & magnetic scaling"
    ),
    MATERIAL_CLASSIC(
        id = "material_classic",
        displayName = "Classic Material",
        shortLabel = "Material",
        tagline = "Clean full-width Android Material 3 bar with active indicator pill"
    );

    companion object {
        fun fromId(id: String?): BottomNavStyle =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: LIQUID_GLASS_DOCK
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

enum class GlassStylePreset(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val blurAmount: Float,
    val glassEffectAmount: Float,
    val description: String,
    val isSelectablePreset: Boolean = true
) {
    FROSTED_SILK(
        id = "frosted_silk",
        displayName = "Frosted Silk",
        shortLabel = "Silk",
        blurAmount = 0.65f,
        glassEffectAmount = 0.65f,
        description = "Balanced optical blur and crisp Apple-style frosted refraction"
    ),
    CRYSTAL_CLEAR(
        id = "crystal_clear",
        displayName = "Crystal Clear",
        shortLabel = "Crystal",
        blurAmount = 0.42f,
        glassEffectAmount = 0.90f,
        description = "Airy ultra-translucent glass letting rich poster colors shine through"
    ),
    VELVET_MIST(
        id = "velvet_mist",
        displayName = "Velvet Mist",
        shortLabel = "Velvet",
        blurAmount = 0.95f,
        glassEffectAmount = 0.50f,
        description = "Deep creamy blur with calm contrast and soft edge highlights"
    ),
    PRISM_LIQUID(
        id = "prism_liquid",
        displayName = "Prism Liquid",
        shortLabel = "Prism",
        blurAmount = 0.72f,
        glassEffectAmount = 1.00f,
        description = "Maximum lens refraction, vivid specular rims & chromatic sheen"
    ),
    MINIMAL_FROST(
        id = "minimal_frost",
        displayName = "Minimal Frost",
        shortLabel = "Minimal",
        blurAmount = 0.30f,
        glassEffectAmount = 0.28f,
        description = "Subtle lightweight blur with denser readability surfaces"
    ),
    CUSTOM(
        id = "custom",
        displayName = "Custom",
        shortLabel = "Custom",
        blurAmount = 0.65f,
        glassEffectAmount = 0.65f,
        description = "Hand-tuned blur radius and optical glass effect sliders",
        isSelectablePreset = false
    );

    companion object {
        val selectablePresets: List<GlassStylePreset>
            get() = entries.filter { it.isSelectablePreset }

        fun fromId(id: String?): GlassStylePreset =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: FROSTED_SILK

        fun matchingPresetOrCustom(blur: Float, glassEffect: Float): GlassStylePreset {
            val clampedBlur = blur.coerceIn(0f, 1f)
            val clampedGlass = glassEffect.coerceIn(0f, 1f)
            return selectablePresets.firstOrNull { preset ->
                kotlin.math.abs(preset.blurAmount - clampedBlur) <= 0.02f &&
                    kotlin.math.abs(preset.glassEffectAmount - clampedGlass) <= 0.02f
            } ?: CUSTOM
        }
    }
}

data class AppearancePreferencesConfig(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val immersiveStickyScroll: Boolean = false,
    val seekbarStyle: PlayerSeekbarStyle = PlayerSeekbarStyle.ZENITH_GLOW,
    val navBarStyle: BottomNavStyle = BottomNavStyle.LIQUID_GLASS_DOCK,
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
    val cinemaAmbilightLevel: String = "cinema",
    val glassPreset: GlassStylePreset = GlassStylePreset.FROSTED_SILK,
    val blurAmount: Float = GlassStylePreset.FROSTED_SILK.blurAmount,
    val glassEffectAmount: Float = GlassStylePreset.FROSTED_SILK.glassEffectAmount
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
            themeModeId = prefs.getString(KEY_THEME_MODE, AppThemeMode.DARK.id),
            immersiveStickyScroll = prefs.getBoolean(KEY_IMMERSIVE_SCROLL, false),
            seekbarStyleId = prefs.getString(KEY_SEEKBAR_STYLE, PlayerSeekbarStyle.ZENITH_GLOW.id),
            navBarStyleId = prefs.getString(KEY_NAV_BAR_STYLE, BottomNavStyle.LIQUID_GLASS_DOCK.id),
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
            cinemaAmbilightLevel = prefs.getString(KEY_CINEMA_AMBILIGHT_LEVEL, "cinema"),
            glassPresetId = prefs.getString(KEY_GLASS_PRESET, GlassStylePreset.FROSTED_SILK.id),
            blurAmount = prefs.getFloat(KEY_BLUR_AMOUNT, GlassStylePreset.FROSTED_SILK.blurAmount),
            glassEffectAmount = prefs.getFloat(KEY_GLASS_EFFECT_AMOUNT, GlassStylePreset.FROSTED_SILK.glassEffectAmount)
        )
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.id).apply()
        _configFlow.value = _configFlow.value.copy(themeMode = mode)
    }

    fun setImmersiveStickyScroll(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_IMMERSIVE_SCROLL, enabled).apply()
        _configFlow.value = _configFlow.value.copy(immersiveStickyScroll = enabled)
    }

    fun setSeekbarStyle(style: PlayerSeekbarStyle) {
        prefs.edit().putString(KEY_SEEKBAR_STYLE, style.id).apply()
        _configFlow.value = _configFlow.value.copy(seekbarStyle = style)
    }

    fun setNavBarStyle(style: BottomNavStyle) {
        prefs.edit().putString(KEY_NAV_BAR_STYLE, style.id).apply()
        _configFlow.value = _configFlow.value.copy(navBarStyle = style)
    }

    fun setAccentMode(mode: AppAccentMode) {
        prefs.edit().putString(KEY_ACCENT_MODE, mode.id).apply()
        _configFlow.value = _configFlow.value.copy(accentMode = mode)
    }

    fun setCustomAccentArgb(argb: Int) {
        val cleanArgb = argb or (0xFF shl 24)
        prefs.edit()
            .putString(KEY_ACCENT_MODE, AppAccentMode.CUSTOM.id)
            .putInt(KEY_CUSTOM_ACCENT_ARGB, cleanArgb)
            .apply()
        _configFlow.value = _configFlow.value.copy(
            accentMode = AppAccentMode.CUSTOM,
            customAccentArgb = cleanArgb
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

    fun applyGlassPreset(preset: GlassStylePreset) {
        val target = if (preset.isSelectablePreset) preset else GlassStylePreset.FROSTED_SILK
        prefs.edit()
            .putString(KEY_GLASS_PRESET, target.id)
            .putFloat(KEY_BLUR_AMOUNT, target.blurAmount)
            .putFloat(KEY_GLASS_EFFECT_AMOUNT, target.glassEffectAmount)
            .apply()
        _configFlow.value = _configFlow.value.copy(
            glassPreset = target,
            blurAmount = target.blurAmount,
            glassEffectAmount = target.glassEffectAmount
        )
    }

    fun setBlurAmount(amount: Float) {
        val clamped = amount.coerceIn(0f, 1f)
        val matched = GlassStylePreset.matchingPresetOrCustom(clamped, _configFlow.value.glassEffectAmount)
        prefs.edit()
            .putFloat(KEY_BLUR_AMOUNT, clamped)
            .putString(KEY_GLASS_PRESET, matched.id)
            .apply()
        _configFlow.value = _configFlow.value.copy(
            blurAmount = clamped,
            glassPreset = matched
        )
    }

    fun setGlassEffectAmount(amount: Float) {
        val clamped = amount.coerceIn(0f, 1f)
        val matched = GlassStylePreset.matchingPresetOrCustom(_configFlow.value.blurAmount, clamped)
        prefs.edit()
            .putFloat(KEY_GLASS_EFFECT_AMOUNT, clamped)
            .putString(KEY_GLASS_PRESET, matched.id)
            .apply()
        _configFlow.value = _configFlow.value.copy(
            glassEffectAmount = clamped,
            glassPreset = matched
        )
    }

    fun resetGlassSettings() {
        applyGlassPreset(GlassStylePreset.FROSTED_SILK)
    }

    companion object {
        private const val PREFS_NAME = "zenith_appearance_prefs"
        private const val KEY_THEME_MODE = "app_theme_mode"
        private const val KEY_IMMERSIVE_SCROLL = "immersive_sticky_scroll"
        private const val KEY_SEEKBAR_STYLE = "player_seekbar_style"
        private const val KEY_NAV_BAR_STYLE = "bottom_nav_bar_style"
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
        private const val KEY_GLASS_PRESET = "glass_style_preset"
        private const val KEY_BLUR_AMOUNT = "glass_blur_amount"
        private const val KEY_GLASS_EFFECT_AMOUNT = "glass_effect_amount"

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
            navBarStyleId: String? = null,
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
            cinemaAmbilightLevel: String? = null,
            themeModeId: String? = null,
            glassPresetId: String? = null,
            blurAmount: Float = GlassStylePreset.FROSTED_SILK.blurAmount,
            glassEffectAmount: Float = GlassStylePreset.FROSTED_SILK.glassEffectAmount
        ): AppearancePreferencesConfig {
            val clampedBlur = blurAmount.coerceIn(0f, 1f)
            val clampedGlass = glassEffectAmount.coerceIn(0f, 1f)
            val parsedPreset = glassPresetId?.let { GlassStylePreset.fromId(it) }
                ?: GlassStylePreset.matchingPresetOrCustom(clampedBlur, clampedGlass)
            return AppearancePreferencesConfig(
                themeMode = AppThemeMode.fromId(themeModeId),
                immersiveStickyScroll = immersiveStickyScroll,
                seekbarStyle = PlayerSeekbarStyle.fromId(seekbarStyleId),
                navBarStyle = BottomNavStyle.fromId(navBarStyleId),
                accentMode = AppAccentMode.fromId(accentModeId),
                customAccentArgb = customAccentArgb or (0xFF shl 24),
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
                cinemaAmbilightLevel = cinemaAmbilightLevel?.trim()?.lowercase()?.ifBlank { "cinema" } ?: "cinema",
                glassPreset = parsedPreset,
                blurAmount = clampedBlur,
                glassEffectAmount = clampedGlass
            )
        }
    }
}
