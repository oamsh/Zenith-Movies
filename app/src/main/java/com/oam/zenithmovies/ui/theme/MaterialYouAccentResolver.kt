package com.oam.zenithmovies.ui.theme

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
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

data class ThemeOverlaySeedInfo(
    val seedArgb: Int? = null,
    val colorSource: String? = null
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
    private const val AOSP_PURPLE_LIGHT_ARGB: Int = 0xFF6750A4.toInt()

    // Known static default Monet / RRO primaries left untouched by Xiaomi HyperOS / MIUI & OEM skins
    private val KNOWN_OEM_STATIC_BASELINES = intArrayOf(
        AOSP_PURPLE_BASELINE_ARGB,
        AOSP_PURPLE_ALT_ARGB,
        AOSP_PURPLE_LIGHT_ARGB,
        0xFFADC6FF.toInt(),
        0xFFACC7FF.toInt(),
        0xFFA8C7FA.toInt(),
        0xFFB0C6FF.toInt(),
        0xFFB4C5FF.toInt(),
        0xFF8AB4F8.toInt(),
        0xFF0B57D0.toInt(),
        0xFF005AC1.toInt(),
        0xFF1A73E8.toInt(),
        0xFF355CA8.toInt()
    )

    private const val SAMPLE_SIZE_PX = 48
    private const val MAX_MONET_WALLPAPER_HUE_DIFF_DEG = 36f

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

    fun resolveDynamicAccent(context: Context, isDark: Boolean = true): ResolvedDynamicAccent {
        val appContext = context.applicationContext
        val oemLabel = detectOemUiLabel()
        val supported = isWallpaperDynamicSupported()

        val monetPrimaryArgb: Int? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val scheme = if (isDark) dynamicDarkColorScheme(appContext) else dynamicLightColorScheme(appContext)
                scheme.primary.toArgb()
            }.getOrNull()
        } else {
            null
        }

        val overlayInfo = runCatching {
            val rawJson = Settings.Secure.getString(
                appContext.contentResolver,
                "theme_customization_overlay_packages"
            )
            extractThemeOverlayInfo(rawJson)
        }.getOrDefault(ThemeOverlaySeedInfo())

        val wallpaperSeedCandidates = collectWallpaperSeedCandidates(
            appContext = appContext,
            preferredColorSource = overlayInfo.colorSource
        )

        return selectDynamicAccentFromInputs(
            monetPrimaryArgb = monetPrimaryArgb,
            overlaySeedArgb = overlayInfo.seedArgb,
            wallpaperSeedCandidates = wallpaperSeedCandidates,
            oemUiLabel = oemLabel,
            isSystemWallpaperSupported = supported,
            isDark = isDark,
            overlayColorSource = overlayInfo.colorSource
        )
    }

    private fun collectWallpaperSeedCandidates(
        appContext: Context,
        preferredColorSource: String?
    ): List<Int> {
        val ordered = LinkedHashSet<Int>()
        val wm = runCatching { WallpaperManager.getInstance(appContext) }.getOrNull() ?: return emptyList()

        val (primaryFlag, secondaryFlag) = if (
            preferredColorSource.equals("lock_wallpaper", ignoreCase = true)
        ) {
            WallpaperManager.FLAG_LOCK to WallpaperManager.FLAG_SYSTEM
        } else {
            WallpaperManager.FLAG_SYSTEM to WallpaperManager.FLAG_LOCK
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            fun appendWallpaperColors(colors: WallpaperColors?) {
                if (colors == null) return
                ordered.add(colors.primaryColor.toArgb())
                colors.secondaryColor?.toArgb()?.let { ordered.add(it) }
                colors.tertiaryColor?.toArgb()?.let { ordered.add(it) }
            }

            appendWallpaperColors(runCatching { wm.getWallpaperColors(primaryFlag) }.getOrNull())
            // On HyperOS/MIUI, FLAG_SYSTEM may return null or empty when Themes/Carousel is used,
            // while FLAG_LOCK still holds valid WallpaperColors (or vice-versa).
            if (ordered.isEmpty() || ordered.none { rgbToHsv(it)[1] >= 0.14f }) {
                appendWallpaperColors(runCatching { wm.getWallpaperColors(secondaryFlag) }.getOrNull())
            }
        }

        // Fallback 2: Live / Super Wallpaper preview thumbnail (accessible without storage permissions)
        val hasChromatic = ordered.any { rgbToHsv(it)[1] >= 0.14f }
        if (!hasChromatic) {
            val liveThumb = runCatching {
                wm.wallpaperInfo?.loadThumbnail(appContext.packageManager)
            }.getOrNull()
            extractCandidatesFromDrawable(liveThumb).forEach { ordered.add(it) }
        }

        // Fallback 3: Direct wallpaper drawable / descriptor (succeeds on Android < 13 or permitted ROMs;
        // SecurityException on Android 13+ without permission is caught safely).
        if (ordered.none { rgbToHsv(it)[1] >= 0.14f }) {
            val directDrawable = runCatching {
                wm.peekDrawable() ?: wm.drawable
            }.getOrNull()
            extractCandidatesFromDrawable(directDrawable).forEach { ordered.add(it) }
        }

        if (ordered.none { rgbToHsv(it)[1] >= 0.14f }) {
            val decodedBitmap = decodeWallpaperFileThumbnail(wm, primaryFlag)
                ?: decodeWallpaperFileThumbnail(wm, secondaryFlag)
            if (decodedBitmap != null) {
                try {
                    extractCandidatesFromBitmap(decodedBitmap).forEach { ordered.add(it) }
                } finally {
                    decodedBitmap.recycle()
                }
            }
        }

        return ordered.toList()
    }

    private fun extractCandidatesFromDrawable(drawable: Drawable?): List<Int> {
        if (drawable == null) return emptyList()
        var workingBitmap: Bitmap? = null
        var ownsBitmap = false
        try {
            val sourceBmp = (drawable as? BitmapDrawable)?.bitmap
            workingBitmap = if (sourceBmp != null && !sourceBmp.isRecycled) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && sourceBmp.config == Bitmap.Config.HARDWARE) {
                    ownsBitmap = true
                    sourceBmp.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    sourceBmp
                }
            } else {
                ownsBitmap = true
                Bitmap.createBitmap(SAMPLE_SIZE_PX, SAMPLE_SIZE_PX, Bitmap.Config.ARGB_8888).also { bmp ->
                    val canvas = Canvas(bmp)
                    drawable.setBounds(0, 0, canvas.width, canvas.height)
                    drawable.draw(canvas)
                }
            }
            return if (workingBitmap != null) extractCandidatesFromBitmap(workingBitmap) else emptyList()
        } catch (_: Throwable) {
            return emptyList()
        } finally {
            if (ownsBitmap && workingBitmap != null && !workingBitmap.isRecycled) {
                workingBitmap.recycle()
            }
        }
    }

    private fun decodeWallpaperFileThumbnail(wm: WallpaperManager, flag: Int): Bitmap? {
        return runCatching {
            wm.getWallpaperFile(flag)?.use { pfd ->
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFileDescriptor(pfd.fileDescriptor, null, boundsOpts)
                val maxDim = max(boundsOpts.outWidth, boundsOpts.outHeight)
                val sampleSize = if (maxDim > SAMPLE_SIZE_PX) {
                    (maxDim / SAMPLE_SIZE_PX).coerceAtLeast(1)
                } else {
                    1
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeFileDescriptor(pfd.fileDescriptor, null, decodeOpts)
            }
        }.getOrNull()
    }

    private fun extractCandidatesFromBitmap(bitmap: Bitmap): List<Int> {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return emptyList()
        val scaled = Bitmap.createScaledBitmap(bitmap, SAMPLE_SIZE_PX, SAMPLE_SIZE_PX, true)
        return try {
            val out = LinkedHashSet<Int>()
            val pixels = IntArray(SAMPLE_SIZE_PX * SAMPLE_SIZE_PX)
            scaled.getPixels(pixels, 0, SAMPLE_SIZE_PX, 0, 0, SAMPLE_SIZE_PX, SAMPLE_SIZE_PX)
            extractSeedColorsFromPixels(pixels).forEach { out.add(it) }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                runCatching {
                    val wc = WallpaperColors.fromBitmap(scaled)
                    out.add(wc.primaryColor.toArgb())
                    wc.secondaryColor?.toArgb()?.let { out.add(it) }
                    wc.tertiaryColor?.toArgb()?.let { out.add(it) }
                }
            }
            out.toList()
        } finally {
            if (scaled !== bitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    /**
     * Pure Kotlin quantized dominant-color extractor from an ARGB pixel grid.
     * Buckets hues across 24 sectors weighted by saturation & readable luminance so vivid
     * wallpaper accents stand out cleanly even when most of the background is dark AMOLED black.
     */
    internal fun extractSeedColorsFromPixels(pixels: IntArray): List<Int> {
        if (pixels.isEmpty()) return emptyList()
        val binCount = 24
        val weights = FloatArray(binCount)
        val rSums = DoubleArray(binCount)
        val gSums = DoubleArray(binCount)
        val bSums = DoubleArray(binCount)
        var neutralWeight = 0.0
        var nR = 0.0
        var nG = 0.0
        var nB = 0.0

        for (argb in pixels) {
            val alpha = (argb ushr 24) and 0xFF
            if (alpha < 128) continue
            val (h, s, v) = rgbToHsv(argb)
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            if (v < 0.08f) continue

            if (s < 0.14f) {
                val w = v.toDouble()
                neutralWeight += w
                nR += r * w
                nG += g * w
                nB += b * w
                continue
            }

            val bin = ((h / 15f).toInt()).coerceIn(0, binCount - 1)
            val lumFactor = if (v > 0.85f) 0.9f else (0.35f + 0.65f * v)
            val w = (0.30f + s * 2.1f) * lumFactor
            weights[bin] += w
            rSums[bin] += r * w
            gSums[bin] += g * w
            bSums[bin] += b * w
        }

        val rankedBins = (0 until binCount)
            .filter { weights[it] > 0f }
            .sortedByDescending { weights[it] }

        val out = ArrayList<Int>(3)
        for (bin in rankedBins) {
            val w = weights[bin].toDouble()
            val avgR = (rSums[bin] / w).toInt().coerceIn(0, 255)
            val avgG = (gSums[bin] / w).toInt().coerceIn(0, 255)
            val avgB = (bSums[bin] / w).toInt().coerceIn(0, 255)
            val cand = (0xFF shl 24) or (avgR shl 16) or (avgG shl 8) or avgB
            val candHue = rgbToHsv(cand)[0]
            if (out.none { hueDistanceDeg(rgbToHsv(it)[0], candHue) < 28f }) {
                out.add(cand)
                if (out.size >= 3) break
            }
        }

        if (out.isEmpty() && neutralWeight > 0.0) {
            val avgR = (nR / neutralWeight).toInt().coerceIn(0, 255)
            val avgG = (nG / neutralWeight).toInt().coerceIn(0, 255)
            val avgB = (nB / neutralWeight).toInt().coerceIn(0, 255)
            out.add((0xFF shl 24) or (avgR shl 16) or (avgG shl 8) or avgB)
        }
        return out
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
        isSystemWallpaperSupported: Boolean,
        isDark: Boolean = true,
        overlayColorSource: String? = null
    ): ResolvedDynamicAccent {
        val bestWallpaperSeed = selectBestWallpaperSeedColor(wallpaperSeedCandidates)
        val isCustomOem = oemUiLabel != "Pixel Material You"
        val isExplicitPreset = overlaySeedArgb != null &&
            overlayColorSource.equals("preset", ignoreCase = true)

        val monetMatchesWallpaper = monetPrimaryArgb != null && doesMonetMatchCandidates(
            monetPrimaryArgb = monetPrimaryArgb,
            candidates = wallpaperSeedCandidates
        )
        val monetMatchesPreset = monetPrimaryArgb != null && overlaySeedArgb != null &&
            colorsShareHueOrNeutral(monetPrimaryArgb, overlaySeedArgb)

        val monetIsBaselineOrMismatched = when {
            monetPrimaryArgb == null -> true
            isExplicitPreset && !monetMatchesPreset -> true
            isUntouchedAospBaseline(monetPrimaryArgb, bestWallpaperSeed) -> true
            isCustomOem && !isExplicitPreset && bestWallpaperSeed != null && !monetMatchesWallpaper &&
                rgbToHsv(bestWallpaperSeed)[1] >= 0.14f -> true
            else -> false
        }

        val (rawAccent, source) = when {
            isExplicitPreset && monetMatchesPreset ->
                monetPrimaryArgb!! to "System Monet"
            isExplicitPreset ->
                overlaySeedArgb!! to "System Theme Palette"
            monetPrimaryArgb != null && !monetIsBaselineOrMismatched ->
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

        val harmonized = if (isDark) harmonizeAccentForDarkUi(rawAccent) else harmonizeAccentForLightUi(rawAccent)
        val onAccent = computeOnAccentArgb(harmonized)
        return ResolvedDynamicAccent(
            accentArgb = harmonized,
            onAccentArgb = onAccent,
            sourceLabel = source,
            oemUiLabel = oemUiLabel,
            isSystemWallpaperSupported = isSystemWallpaperSupported
        )
    }

    fun extractSeedFromThemeOverlayJson(rawJson: String?): Int? =
        extractThemeOverlayInfo(rawJson).seedArgb

    fun extractThemeOverlayInfo(rawJson: String?): ThemeOverlaySeedInfo {
        if (rawJson.isNullOrBlank()) return ThemeOverlaySeedInfo()
        val obj = runCatching {
            val el = JsonParser.parseString(rawJson)
            if (el.isJsonObject) el.asJsonObject else null
        }.getOrNull() ?: return ThemeOverlaySeedInfo()

        val colorSourceKeys = listOf(
            "android.theme.customization.color_source",
            "color_source"
        )
        val colorSource = colorSourceKeys.firstNotNullOfOrNull { key ->
            obj.get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
        }

        val candidateKeys = listOf(
            "android.theme.customization.accent_color",
            "android.theme.customization.system_palette",
            "accent_color",
            "system_palette"
        )
        var parsedSeed: Int? = null
        for (key in candidateKeys) {
            val prim = obj.get(key)?.takeIf { it.isJsonPrimitive } ?: continue
            val parsed = parseHexColorArgb(prim.asString)
                ?: prim.asString.trim().toLongOrNull()?.toInt()
            if (parsed != null) {
                parsedSeed = parsed
                break
            }
        }
        return ThemeOverlaySeedInfo(seedArgb = parsedSeed, colorSource = colorSource)
    }

    fun selectBestWallpaperSeedColor(candidates: List<Int>): Int? {
        if (candidates.isEmpty()) return null
        var bestColor: Int? = null
        var bestScore = Float.NEGATIVE_INFINITY
        for ((idx, argb) in candidates.withIndex()) {
            val (h, s, v) = rgbToHsv(argb)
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

    private fun doesMonetMatchCandidates(monetPrimaryArgb: Int, candidates: List<Int>): Boolean {
        val (monetHue, monetSat, _) = rgbToHsv(monetPrimaryArgb)
        val chromaticCandidates = candidates.filter { rgbToHsv(it)[1] >= 0.14f }
        if (chromaticCandidates.isEmpty()) {
            return monetSat < 0.25f
        }
        if (monetSat < 0.12f) return false
        return chromaticCandidates.any { cand ->
            hueDistanceDeg(monetHue, rgbToHsv(cand)[0]) <= MAX_MONET_WALLPAPER_HUE_DIFF_DEG
        }
    }

    private fun colorsShareHueOrNeutral(a: Int, b: Int): Boolean {
        val (ha, sa, _) = rgbToHsv(a)
        val (hb, sb, _) = rgbToHsv(b)
        if (sa < 0.12f && sb < 0.12f) return true
        if (sa < 0.12f || sb < 0.12f) return false
        return hueDistanceDeg(ha, hb) <= MAX_MONET_WALLPAPER_HUE_DIFF_DEG
    }

    internal fun isUntouchedAospBaseline(monetPrimaryArgb: Int, bestWallpaperSeed: Int?): Boolean {
        val (_, monetSat, _) = rgbToHsv(monetPrimaryArgb)
        if (monetSat < 0.14f && bestWallpaperSeed != null && rgbToHsv(bestWallpaperSeed)[1] >= 0.18f) {
            return true
        }
        val matchesBaseline = KNOWN_OEM_STATIC_BASELINES.any { baseline ->
            colorDistanceRgb(monetPrimaryArgb, baseline) < 18
        }
        if (matchesBaseline && bestWallpaperSeed != null) {
            val (_, wpSat, _) = rgbToHsv(bestWallpaperSeed)
            if (wpSat >= 0.14f && !colorsShareHueOrNeutral(monetPrimaryArgb, bestWallpaperSeed)) {
                return true
            }
        }
        return false
    }

    private fun hueDistanceDeg(h1: Float, h2: Float): Float {
        val diff = abs(h1 - h2) % 360f
        return if (diff > 180f) 360f - diff else diff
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
            hsvToRgb(hue, sat.coerceAtMost(0.06f), value.coerceIn(0.76f, 0.90f))
        } else {
            val targetSat = max(sat, 0.48f).coerceAtMost(0.92f)
            val targetVal = value.coerceIn(0.72f, 0.96f)
            hsvToRgb(hue, targetSat, targetVal)
        }
    }

    /**
     * Adjusts extracted wallpaper/Monet colors so they remain crisp and legible
     * against Zenith's light porcelain surfaces without washing out on white.
     */
    fun harmonizeAccentForLightUi(argb: Int): Int {
        val hsv = rgbToHsv(argb)
        val hue = hsv[0]
        val sat = hsv[1]
        val value = hsv[2]

        return if (sat < 0.08f) {
            hsvToRgb(hue, sat.coerceAtMost(0.10f), value.coerceIn(0.22f, 0.38f))
        } else {
            val targetSat = max(sat, 0.56f).coerceAtMost(0.94f)
            val targetVal = value.coerceIn(0.46f, 0.78f)
            hsvToRgb(hue, targetSat, targetVal)
        }
    }

    /**
     * Guards user-selected custom colors against pitch-black values invisible on dark backgrounds
     * or overly bright pastels on light backgrounds.
     */
    fun sanitizeCustomAccentForUi(argb: Int, isDark: Boolean): Int {
        return if (isDark) {
            sanitizeCustomAccentForDarkUi(argb)
        } else {
            val hsv = rgbToHsv(argb)
            if (hsv[2] > 0.84f && hsv[1] < 0.45f) {
                hsvToRgb(hsv[0], hsv[1].coerceAtLeast(0.45f), 0.72f)
            } else {
                argb or (0xFF shl 24)
            }
        }
    }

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
