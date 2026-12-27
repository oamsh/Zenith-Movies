package com.oam.zenithmovies.ui.theme

import android.app.WallpaperManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.oam.zenithmovies.data.repository.AppAccentMode
import com.oam.zenithmovies.data.repository.AppThemeMode
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.data.repository.GlassStylePreset
import com.oam.zenithmovies.data.repository.PerformanceModePolicy

@Immutable
data class ZenithColors(
    val isDark: Boolean = true,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceVariant: Color,
    val cardBorder: Color,
    val chipUnselected: Color,
    val chipBorder: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val glassSurfaceTint: Color,
    val glassFallbackTint: Color,
    val glassModalTint: Color,
    val glassModalFallbackTint: Color,
    val glassDropletTint: Color,
    val glassTextTint: Color,
    val glassBorderHighlight: Color,
    val navActive: Color,
    val navInactive: Color,
    val headerScrim: Color,
    val shimmerBase: Color,
    val shimmerHighlight: Color,
    val dialogScrim: Color,
    val accent: Color = Color(0xFFE50914),
    val onAccent: Color = Color.White,
    val accentSoft: Color = Color(0xFFE50914).copy(alpha = 0.16f),
    val accentBorder: Color = Color(0xFFE50914).copy(alpha = 0.50f),
    val accentMode: AppAccentMode = AppAccentMode.DEFAULT_RED,
    val liquidGlassEnabled: Boolean = true,
    val performanceMode: Boolean = false,
    val glassPreset: GlassStylePreset = GlassStylePreset.FROSTED_SILK,
    val blurAmount: Float = GlassStylePreset.FROSTED_SILK.blurAmount,
    val glassEffectAmount: Float = GlassStylePreset.FROSTED_SILK.glassEffectAmount
)

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction.coerceIn(0f, 1f)

fun buildDarkZenithColors(
    accent: Color = Color(0xFFE50914),
    onAccent: Color = Color(MaterialYouAccentResolver.computeOnAccentArgb(
        android.graphics.Color.argb(
            255,
            (accent.red * 255).toInt(),
            (accent.green * 255).toInt(),
            (accent.blue * 255).toInt()
        )
    )),
    accentMode: AppAccentMode = AppAccentMode.DEFAULT_RED,
    liquidGlassEnabled: Boolean = true,
    performanceMode: Boolean = false,
    glassPreset: GlassStylePreset = GlassStylePreset.FROSTED_SILK,
    blurAmount: Float = GlassStylePreset.FROSTED_SILK.blurAmount,
    glassEffectAmount: Float = GlassStylePreset.FROSTED_SILK.glassEffectAmount
): ZenithColors {
    val g = glassEffectAmount.coerceIn(0f, 1f)
    return DarkZenithColors.copy(
        glassSurfaceTint = Color(0xFF14151E).copy(alpha = lerpFloat(0.76f, 0.34f, g)),
        glassModalTint = Color(0xFF13141E).copy(alpha = lerpFloat(0.84f, 0.44f, g)),
        glassDropletTint = Color.White.copy(alpha = lerpFloat(0.10f, 0.22f, g)),
        accent = accent,
        onAccent = onAccent,
        accentSoft = accent.copy(alpha = 0.16f),
        accentBorder = accent.copy(alpha = 0.50f),
        accentMode = accentMode,
        liquidGlassEnabled = liquidGlassEnabled,
        performanceMode = performanceMode,
        glassPreset = glassPreset,
        blurAmount = blurAmount.coerceIn(0f, 1f),
        glassEffectAmount = g
    )
}

val DarkZenithColors = ZenithColors(
    isDark = true,
    background = Color.Black,
    surface = Color(0xFF14141A),
    surfaceElevated = Color(0xFF20202A),
    surfaceVariant = Color(0xFF1A1B24),
    cardBorder = Color(0xFF2C2C38),
    chipUnselected = Color(0xFF20202A),
    chipBorder = Color(0xFF323242),
    divider = Color(0xFF22222E),
    textPrimary = Color.White,
    textSecondary = Color(0xFFA2A4B4),
    textMuted = Color(0xFF747686),
    glassSurfaceTint = Color(0xFF14151E).copy(alpha = 0.50f),
    glassFallbackTint = Color(0xFF14151C).copy(alpha = 0.88f),
    glassModalTint = Color(0xFF13141E).copy(alpha = 0.60f),
    glassModalFallbackTint = Color(0xEE141520),
    glassDropletTint = Color.White.copy(alpha = 0.16f),
    glassTextTint = Color.White,
    glassBorderHighlight = Color.White,
    navActive = Color.White,
    navInactive = Color(0xBAE5E7F0),
    headerScrim = Color.Black,
    shimmerBase = Color(0xFF13131A),
    shimmerHighlight = Color(0xFF282836),
    dialogScrim = Color.Black.copy(alpha = 0.56f),
    accent = Color(0xFFE50914),
    onAccent = Color.White,
    accentSoft = Color(0xFFE50914).copy(alpha = 0.16f),
    accentBorder = Color(0xFFE50914).copy(alpha = 0.50f),
    accentMode = AppAccentMode.DEFAULT_RED
)

fun buildLightZenithColors(
    accent: Color = Color(0xFFD90F1E),
    onAccent: Color = Color.White,
    accentMode: AppAccentMode = AppAccentMode.DEFAULT_RED,
    liquidGlassEnabled: Boolean = true,
    performanceMode: Boolean = false,
    glassPreset: GlassStylePreset = GlassStylePreset.FROSTED_SILK,
    blurAmount: Float = GlassStylePreset.FROSTED_SILK.blurAmount,
    glassEffectAmount: Float = GlassStylePreset.FROSTED_SILK.glassEffectAmount
): ZenithColors {
    val g = glassEffectAmount.coerceIn(0f, 1f)
    return LightZenithColors.copy(
        glassSurfaceTint = Color.White.copy(alpha = lerpFloat(0.86f, 0.42f, g)),
        glassModalTint = Color.White.copy(alpha = lerpFloat(0.90f, 0.50f, g)),
        glassDropletTint = Color(0xFF0E111A).copy(alpha = lerpFloat(0.06f, 0.12f, g)),
        accent = accent,
        onAccent = onAccent,
        accentSoft = accent.copy(alpha = 0.12f),
        accentBorder = accent.copy(alpha = 0.36f),
        accentMode = accentMode,
        liquidGlassEnabled = liquidGlassEnabled,
        performanceMode = performanceMode,
        glassPreset = glassPreset,
        blurAmount = blurAmount.coerceIn(0f, 1f),
        glassEffectAmount = g
    )
}

val LightZenithColors = ZenithColors(
    isDark = false,
    background = Color(0xFFF3F5FA),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFFAFBFD),
    surfaceVariant = Color(0xFFE9EDF6),
    cardBorder = Color(0xFFD9DFEE),
    chipUnselected = Color(0xFFE9EDF6),
    chipBorder = Color(0xFFCBD3E6),
    divider = Color(0xFFE5EAF3),
    textPrimary = Color(0xFF0E111A),
    textSecondary = Color(0xFF4F566B),
    textMuted = Color(0xFF7B839A),
    glassSurfaceTint = Color.White.copy(alpha = 0.57f),
    glassFallbackTint = Color(0xFFFCFDFF).copy(alpha = 0.94f),
    glassModalTint = Color.White.copy(alpha = 0.64f),
    glassModalFallbackTint = Color(0xF6F8FAFE),
    glassDropletTint = Color(0xFF0E111A).copy(alpha = 0.08f),
    glassTextTint = Color(0xFF0E111A),
    glassBorderHighlight = Color.White,
    navActive = Color(0xFF0E111A),
    navInactive = Color(0xFF646C84),
    headerScrim = Color(0xFFF3F5FA),
    shimmerBase = Color(0xFFE3E8F3),
    shimmerHighlight = Color(0xFFF6F8FD),
    dialogScrim = Color(0xFF0B0E18).copy(alpha = 0.36f),
    accent = Color(0xFFD90F1E),
    onAccent = Color.White,
    accentSoft = Color(0xFFD90F1E).copy(alpha = 0.12f),
    accentBorder = Color(0xFFD90F1E).copy(alpha = 0.36f),
    accentMode = AppAccentMode.DEFAULT_RED
)

val LocalZenithColors = staticCompositionLocalOf { DarkZenithColors }

object ZenithTheme {
    val colors: ZenithColors
        @Composable
        get() = LocalZenithColors.current
}

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFE50914),
    onPrimary = Color.White,
    secondary = PurpleGrey80,
    tertiary = Pink80,
    background = Color.Black,
    surface = Color(0xFF14141A),
    onBackground = Color.White,
    onSurface = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFFD90F1E),
    onPrimary = Color.White,
    secondary = PurpleGrey40,
    tertiary = Pink40,
    background = Color(0xFFF3F5FA),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF0E111A),
    onSurface = Color(0xFF0E111A)
)

@Composable
fun ZenithMoviesTheme(
    accentColorOverride: Color? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }
    var wallpaperChangeTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val appearanceManager = remember(context) { AppearancePreferencesManager.getInstance(context) }
    val appearanceConfig by appearanceManager.configFlow.collectAsState()

    DisposableEffect(context, appearanceConfig.accentMode) {
        if (appearanceConfig.accentMode != AppAccentMode.MATERIAL_YOU) {
            onDispose { }
        } else {
            val mainHandler = Handler(Looper.getMainLooper())
            val wm = runCatching { WallpaperManager.getInstance(context) }.getOrNull()
            val colorsListener = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && wm != null) {
                WallpaperManager.OnColorsChangedListener { _, _ ->
                    wallpaperChangeTick++
                }.also { listener ->
                    runCatching { wm.addOnColorsChangedListener(listener, mainHandler) }
                }
            } else {
                null
            }
            val overlayUri = runCatching {
                Settings.Secure.getUriFor("theme_customization_overlay_packages")
            }.getOrNull()
            val overlayObserver = if (overlayUri != null) {
                object : ContentObserver(mainHandler) {
                    override fun onChange(selfChange: Boolean) {
                        wallpaperChangeTick++
                    }
                }.also { obs ->
                    runCatching {
                        context.contentResolver.registerContentObserver(overlayUri, false, obs)
                    }
                }
            } else {
                null
            }
            onDispose {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && wm != null && colorsListener != null) {
                    runCatching { wm.removeOnColorsChangedListener(colorsListener) }
                }
                if (overlayObserver != null) {
                    runCatching { context.contentResolver.unregisterContentObserver(overlayObserver) }
                }
            }
        }
    }

    val systemDark = isSystemInDarkTheme()
    val isDarkTheme = when (appearanceConfig.themeMode) {
        AppThemeMode.AUTO -> systemDark
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }

    val resolvedDynamic = remember(
        appearanceConfig.accentMode,
        isDarkTheme,
        resumeTick,
        wallpaperChangeTick,
        configuration
    ) {
        if (appearanceConfig.accentMode == AppAccentMode.MATERIAL_YOU) {
            MaterialYouAccentResolver.resolveDynamicAccent(context, isDark = isDarkTheme)
        } else {
            null
        }
    }

    val (activeAccent, activeOnAccent) = remember(
        appearanceConfig.accentMode,
        appearanceConfig.customAccentArgb,
        resolvedDynamic,
        accentColorOverride,
        isDarkTheme
    ) {
        when (appearanceConfig.accentMode) {
            AppAccentMode.DEFAULT_RED -> {
                val base = accentColorOverride ?: Color(MaterialYouAccentResolver.DEFAULT_RED_ARGB)
                val argb = android.graphics.Color.argb(
                    255,
                    (base.red * 255).toInt(),
                    (base.green * 255).toInt(),
                    (base.blue * 255).toInt()
                )
                val resolvedArgb = if (isDarkTheme) argb else MaterialYouAccentResolver.harmonizeAccentForLightUi(argb)
                Color(resolvedArgb) to Color(MaterialYouAccentResolver.computeOnAccentArgb(resolvedArgb))
            }
            AppAccentMode.MATERIAL_YOU -> {
                val dyn = resolvedDynamic
                if (dyn != null) {
                    Color(dyn.accentArgb) to Color(dyn.onAccentArgb)
                } else {
                    Color(MaterialYouAccentResolver.DEFAULT_RED_ARGB) to Color.White
                }
            }
            AppAccentMode.CUSTOM -> {
                val safeArgb = MaterialYouAccentResolver.sanitizeCustomAccentForUi(
                    appearanceConfig.customAccentArgb,
                    isDark = isDarkTheme
                )
                Color(safeArgb) to Color(MaterialYouAccentResolver.computeOnAccentArgb(safeArgb))
            }
        }
    }

    val baseScheme = when {
        appearanceConfig.accentMode == AppAccentMode.MATERIAL_YOU &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            runCatching {
                if (isDarkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }.getOrDefault(if (isDarkTheme) DarkColorScheme else LightColorScheme)
        }
        isDarkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val colorScheme = if (isDarkTheme) {
        baseScheme.copy(
            primary = activeAccent,
            onPrimary = activeOnAccent,
            background = Color.Black,
            surface = Color(0xFF14141A),
            onBackground = Color.White,
            onSurface = Color.White
        )
    } else {
        baseScheme.copy(
            primary = activeAccent,
            onPrimary = activeOnAccent,
            background = LightZenithColors.background,
            surface = LightZenithColors.surface,
            onBackground = LightZenithColors.textPrimary,
            onSurface = LightZenithColors.textPrimary
        )
    }

    val effectiveLiquidGlass = PerformanceModePolicy.effectiveLiquidGlassEnabled(
        userLiquidGlassEnabled = appearanceConfig.liquidGlassEnabled,
        performanceMode = appearanceConfig.performanceModeEnabled
    )
    val zenithColors = remember(
        isDarkTheme,
        activeAccent,
        activeOnAccent,
        appearanceConfig.accentMode,
        effectiveLiquidGlass,
        appearanceConfig.performanceModeEnabled,
        appearanceConfig.glassPreset,
        appearanceConfig.blurAmount,
        appearanceConfig.glassEffectAmount
    ) {
        if (isDarkTheme) {
            buildDarkZenithColors(
                accent = activeAccent,
                onAccent = activeOnAccent,
                accentMode = appearanceConfig.accentMode,
                liquidGlassEnabled = effectiveLiquidGlass,
                performanceMode = appearanceConfig.performanceModeEnabled,
                glassPreset = appearanceConfig.glassPreset,
                blurAmount = appearanceConfig.blurAmount,
                glassEffectAmount = appearanceConfig.glassEffectAmount
            )
        } else {
            buildLightZenithColors(
                accent = activeAccent,
                onAccent = activeOnAccent,
                accentMode = appearanceConfig.accentMode,
                liquidGlassEnabled = effectiveLiquidGlass,
                performanceMode = appearanceConfig.performanceModeEnabled,
                glassPreset = appearanceConfig.glassPreset,
                blurAmount = appearanceConfig.blurAmount,
                glassEffectAmount = appearanceConfig.glassEffectAmount
            )
        }
    }

    CompositionLocalProvider(LocalZenithColors provides zenithColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
