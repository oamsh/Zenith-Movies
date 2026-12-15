package com.oam.zenithmovies.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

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
    val dialogScrim: Color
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
    dialogScrim = Color.Black.copy(alpha = 0.56f)
)

val LocalZenithColors = staticCompositionLocalOf { DarkZenithColors }

object ZenithTheme {
    val colors: ZenithColors
        @Composable
        get() = LocalZenithColors.current
}

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFE50914),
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
    val colorScheme = if (accentColorOverride != null) {
        DarkColorScheme.copy(primary = accentColorOverride)
    } else {
        DarkColorScheme
    }

    CompositionLocalProvider(LocalZenithColors provides DarkZenithColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
