package com.oam.zenithmovies.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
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
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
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
    val performanceMode: Boolean = false
)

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
    performanceMode: Boolean = false
): ZenithColors = DarkZenithColors.copy(
    accent = accent,
    onAccent = onAccent,
    accentSoft = accent.copy(alpha = 0.16f),
    accentBorder = accent.copy(alpha = 0.50f),
    accentMode = accentMode,
    liquidGlassEnabled = liquidGlassEnabled,
    performanceMode = performanceMode
)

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

@Composable
fun ZenithMoviesTheme(
    accentColorOverride: Color? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }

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

    val resolvedDynamic = remember(appearanceConfig.accentMode, resumeTick, configuration) {
        if (appearanceConfig.accentMode == AppAccentMode.MATERIAL_YOU) {
            MaterialYouAccentResolver.resolveDynamicAccent(context)
        } else {
            null
        }
    }

    val (activeAccent, activeOnAccent) = remember(
        appearanceConfig.accentMode,
        appearanceConfig.customAccentArgb,
        resolvedDynamic,
        accentColorOverride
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
                base to Color(MaterialYouAccentResolver.computeOnAccentArgb(argb))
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
                val safeArgb = MaterialYouAccentResolver.sanitizeCustomAccentForDarkUi(
                    appearanceConfig.customAccentArgb
                )
                Color(safeArgb) to Color(MaterialYouAccentResolver.computeOnAccentArgb(safeArgb))
            }
        }
    }

    val baseScheme = if (appearanceConfig.accentMode == AppAccentMode.MATERIAL_YOU &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    ) {
        runCatching { dynamicDarkColorScheme(context) }.getOrDefault(DarkColorScheme)
    } else {
        DarkColorScheme
    }

    val colorScheme = baseScheme.copy(
        primary = activeAccent,
        onPrimary = activeOnAccent,
        background = Color.Black,
        surface = Color(0xFF14141A),
        onBackground = Color.White,
        onSurface = Color.White
    )

    val effectiveLiquidGlass = PerformanceModePolicy.effectiveLiquidGlassEnabled(
        userLiquidGlassEnabled = appearanceConfig.liquidGlassEnabled,
        performanceMode = appearanceConfig.performanceModeEnabled
    )
    val zenithColors = remember(
        activeAccent,
        activeOnAccent,
        appearanceConfig.accentMode,
        effectiveLiquidGlass,
        appearanceConfig.performanceModeEnabled
    ) {
        buildDarkZenithColors(
            accent = activeAccent,
            onAccent = activeOnAccent,
            accentMode = appearanceConfig.accentMode,
            liquidGlassEnabled = effectiveLiquidGlass,
            performanceMode = appearanceConfig.performanceModeEnabled
        )
    }

    CompositionLocalProvider(LocalZenithColors provides zenithColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
