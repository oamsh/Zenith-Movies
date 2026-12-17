package com.oam.zenithmovies.ui.theme

import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.google.gson.JsonParser
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class ResolvedDynamicAccent(
    val accentArgb: Int,
    val onAccentArgb: Int,
    val sourceLabel: String,
    val oemUiLabel: String,
    val isSystemWallpaperSupported: Boolean
)

/**
 * Resolves Material You / wallpaper-driven accent colors across stock Android and
 * custom OEM skins (Xiaomi HyperOS/MIUI, OnePlus OxygenOS, Oppo/Realme ColorOS,
 * Vivo/iQOO OriginOS/FuntouchOS, Samsung One UI, Nothing OS, etc.) using
 * documented public platform APIs.
 */
object MaterialYouAccentResolver {

    const val DEFAULT_RED_ARGB: Int = 0xFFE50914.toInt()
    private const val AOSP_PURPLE_BASELINE_ARGB: Int = 0xFFD0BCFF.toInt()
    private const val AOSP_PURPLE_ALT_ARGB: Int = 0xFFBBC3FF.toInt()

    fun isWallpaperDynamicSupported(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1

    fun detectOemUiLabel(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty(),
        display: String = Build.DISPLAY.orEmpty()
    ): String {
        val m = "$manufacturer $brand $display".lowercase()
        return when {
            "xiaomi" in m || "redmi" in m || "poco" in m || "hyperos" in m || "miui" in m ->
                "HyperOS / MIUI"
            "oneplus" in m || "oxygen" in m ->
                "OxygenOS"
            "oppo" in m || "realme" in m || "coloros" in m ->
                "ColorOS / Realme UI"
            "vivo" in m || "iqoo" in m || "originos" in m || "funtouch" in m ->
                "OriginOS / FuntouchOS"
            "samsung" in m ->
                "One UI"
            "nothing" in m ->
                "Nothing OS"
            "google" in m ->
                "Pixel Material You"
            else ->
                "Android Dynamic Theme"
        }
    }

    fun resolveDynamicAccent(context: Context): ResolvedDynamicAccent {
        val appContext = context.applicationContext
        val oemLabel = detectOemUiLabel()
        val supported = isWallpaperDynamicSupported()

        val monetPrimaryArgb: Int? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { dynamicDarkColorScheme(appContext).primary.toArgb() }.getOrNull()
        } else {
            null
        }

        val overlaySeedArgb: Int? = runCatching {
            val rawJson = Settings.Secure.getString(
                appContext.contentResolver,
                "theme_customization_overlay_packages"
            )
            extractSeedFromThemeOverlayJson(rawJson)
        }.getOrNull()

        val wallpaperSeedCandidates: List<Int> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching {
                val wm = WallpaperManager.getInstance(appContext)
                val sysColors = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                    ?: wm.getWallpaperColors(WallpaperManager.FLAG_LOCK)
                if (sysColors != null) {
                    listOfNotNull(
                        sysColors.primaryColor.toArgb(),
                        sysColors.secondaryColor?.toArgb(),
                        sysColors.tertiaryColor?.toArgb()
                    )
                } else {
                    emptyList()
                }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        return selectDynamicAccentFromInputs(
            monetPrimaryArgb = monetPrimaryArgb,
            overlaySeedArgb = overlaySeedArgb,
            wallpaperSeedCandidates = wallpaperSeedCandidates,
            oemUiLabel = oemLabel,
            isSystemWallpaperSupported = supported
        )
    }

    /**
     * Pure Kotlin selection pipeline so OEM fallback priority and contrast rules
     * can be verified deterministically in JVM unit tests.
     */
    internal fun selectDynamicAccentFromInputs(
        monetPrimaryArgb: Int?,
        overlaySeedArgb: Int?,
        wallpaperSeedCandidates: List<Int>,
        oemUiLabel: String,
        isSystemWallpaperSupported: Boolean
    ): ResolvedDynamicAccent {
        val bestWallpaperSeed = selectBestWallpaperSeedColor(wallpaperSeedCandidates)
        val monetIsBaselineOrGray = monetPrimaryArgb == null ||
            isUntouchedAospBaseline(monetPrimaryArgb, bestWallpaperSeed)

        val (rawAccent, source) = when {
            monetPrimaryArgb != null && !monetIsBaselineOrGray ->
                monetPrimaryArgb to "System Monet"
            overlaySeedArgb != null ->
                overlaySeedArgb to "System Theme Palette"
            bestWallpaperSeed != null ->
                bestWallpaperSeed to "Wallpaper Colors"
            monetPrimaryArgb != null ->
                monetPrimaryArgb to "System Monet"
            else ->
                DEFAULT_RED_ARGB to "Fallback Red"
        }

        val harmonized = harmonizeAccentForDarkUi(rawAccent)
        val onAccent = computeOnAccentArgb(harmonized)
        return ResolvedDynamicAccent(
            accentArgb = harmonized,
            onAccentArgb = onAccent,
            sourceLabel = source,
            oemUiLabel = oemUiLabel,
            isSystemWallpaperSupported = isSystemWallpaperSupported
        )
    }

    fun extractSeedFromThemeOverlayJson(rawJson: String?): Int? {
        if (rawJson.isNullOrBlank()) return null
        val obj = runCatching {
            val el = JsonParser.parseString(rawJson)
            if (el.isJsonObject) el.asJsonObject else null
        }.getOrNull() ?: return null

        val candidateKeys = listOf(
            "android.theme.customization.accent_color",
            "android.theme.customization.system_palette",
            "accent_color",
            "system_palette"
        )
        for (key in candidateKeys) {
            val valStr = obj.get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim()
            val parsed = parseHexColorArgb(valStr)
            if (parsed != null) return parsed
        }
        return null
    }

    fun selectBestWallpaperSeedColor(candidates: List<Int>): Int? {
        if (candidates.isEmpty()) return null
        var bestColor: Int? = null
        var bestScore = Float.NEGATIVE_INFINITY
        for ((idx, argb) in candidates.withIndex()) {
            val (h, s, v) = rgbToHsv(argb)
            // Favor chromatic colors over pure black/white, slight priority for earlier entries
            val positionBonus = (3 - idx).coerceAtLeast(0) * 0.08f
            val chromaticScore = if (s >= 0.14f) s * 1.6f + 0.5f else s * 0.3f
            val brightnessPenalty = if (v < 0.12f) -0.8f else 0f
            val score = chromaticScore + positionBonus + brightnessPenalty + (if (h >= 0f) 0f else 0f)
            if (score > bestScore) {
                bestScore = score
                bestColor = argb
            }
        }
        return bestColor
    }

    internal fun isUntouchedAospBaseline(monetPrimaryArgb: Int, bestWallpaperSeed: Int?): Boolean {
        val (_, monetSat, _) = rgbToHsv(monetPrimaryArgb)
        if (monetSat < 0.14f && bestWallpaperSeed != null && rgbToHsv(bestWallpaperSeed)[1] >= 0.18f) {
            return true
        }
        val matchesDefaultLilac = colorDistanceRgb(monetPrimaryArgb, AOSP_PURPLE_BASELINE_ARGB) < 16 ||
            colorDistanceRgb(monetPrimaryArgb, AOSP_PURPLE_ALT_ARGB) < 16
        if (matchesDefaultLilac && bestWallpaperSeed != null) {
            val (wpHue, wpSat, _) = rgbToHsv(bestWallpaperSeed)
            // If wallpaper itself is purple/violet (hue ~245..305), lilac Monet is genuinely from the wallpaper
            val wallpaperIsPurple = wpSat >= 0.16f && wpHue in 245f..305f
            if (!wallpaperIsPurple) {
                return true
            }
        }
        return false
    }

    /**
     * Adjusts extracted wallpaper/Monet colors so they remain vivid and legible
     * on Zenith's dark AMOLED surfaces without becoming dim or neon-washed.
     */
    fun harmonizeAccentForDarkUi(argb: Int): Int {
        val hsv = rgbToHsv(argb)
        val hue = hsv[0]
        val sat = hsv[1]
        val value = hsv[2]

        return if (sat < 0.08f) {
            // Neutral / monochrome wallpaper -> clean luminous platinum/silver
            hsvToRgb(hue, sat.coerceAtMost(0.06f), value.coerceIn(0.76f, 0.90f))
        } else {
            val targetSat = max(sat, 0.48f).coerceAtMost(0.92f)
            val targetVal = value.coerceIn(0.72f, 0.96f)
            hsvToRgb(hue, targetSat, targetVal)
        }
    }

    /**
     * Guards user-selected custom colors against pitch-black values invisible on dark backgrounds.
     */
    fun sanitizeCustomAccentForDarkUi(argb: Int): Int {
        val hsv = rgbToHsv(argb)
        return if (hsv[2] < 0.35f) {
            hsvToRgb(hsv[0], hsv[1], 0.55f)
        } else {
            argb or (0xFF shl 24)
        }
    }

    /**
     * Picks black or white text/icon foreground using WCAG relative luminance for high contrast.
     */
    fun computeOnAccentArgb(accentArgb: Int): Int {
        val lum = relativeLuminance(accentArgb)
        return if (lum > 0.44f) 0xFF0B0C10.toInt() else 0xFFFFFFFF.toInt()
    }

    fun relativeLuminance(argb: Int): Float {
        fun linearize(channel8: Int): Float {
            val c = channel8 / 255f
            return if (c <= 0.03928f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        }
        val r = linearize((argb ushr 16) and 0xFF)
        val g = linearize((argb ushr 8) and 0xFF)
        val b = linearize(argb and 0xFF)
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    fun parseHexColorArgb(hex: String?): Int? {
        if (hex.isNullOrBlank()) return null
        val cleaned = hex.trim().removePrefix("#").removePrefix("0x").removePrefix("0X")
        if (cleaned.length != 6 && cleaned.length != 8) return null
        val parsed = cleaned.toLongOrNull(16) ?: return null
        return if (cleaned.length == 6) {
            (0xFF000000L or parsed).toInt()
        } else {
            parsed.toInt()
        }
    }

    fun formatHexRgb(argb: Int): String {
        return String.format("#%06X", argb and 0xFFFFFF)
    }

    fun colorFromArgb(argb: Int): Color = Color(argb)

    fun rgbToHsv(argb: Int): FloatArray {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val hue = when {
            delta < 1e-5f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val sat = if (maxC <= 1e-5f) 0f else delta / maxC
        return floatArrayOf(hue, sat, maxC)
    }

    fun hsvToRgb(hue: Float, sat: Float, value: Float): Int {
        val h = ((hue % 360f) + 360f) % 360f
        val s = sat.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val c = v * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = v - c
        val (rf, gf, bf) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((rf + m) * 255f).toInt().coerceIn(0, 255)
        val g = ((gf + m) * 255f).toInt().coerceIn(0, 255)
        val b = ((bf + m) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun colorDistanceRgb(a: Int, b: Int): Int {
        val dr = abs(((a ushr 16) and 0xFF) - ((b ushr 16) and 0xFF))
        val dg = abs(((a ushr 8) and 0xFF) - ((b ushr 8) and 0xFF))
        val db = abs((a and 0xFF) - (b and 0xFF))
        return dr + dg + db
    }
}
