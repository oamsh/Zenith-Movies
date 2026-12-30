package com.oam.zenithmovies.ui.common

import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.Coil
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.data.repository.AmbientBackdropConfig
import kotlinx.coroutines.delay
import java.util.Collections
import java.util.LinkedHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Primary & secondary RGB accent pair extracted from a movie/show poster and normalized
 * for dark AMOLED UI legibility.
 */
data class AmbientPaletteColors(
    val primaryRgb: Int,
    val secondaryRgb: Int
)

/**
 * Pure Kotlin quantized HSV color extractor with an in-memory LRU cache.
 * Runs cleanly on both Android background threads and standard JVM unit tests.
 */
object PosterPaletteExtractor {

    val DEFAULT_PALETTE = AmbientPaletteColors(
        primaryRgb = 0xFF5C1E26.toInt(),
        secondaryRgb = 0xFF1E2A3F.toInt()
    )

    private const val HUE_BUCKETS = 24
    private const val MAX_CACHE_ENTRIES = 120

    private val memoryCache: MutableMap<String, AmbientPaletteColors> = Collections.synchronizedMap(
        object : LinkedHashMap<String, AmbientPaletteColors>(MAX_CACHE_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, AmbientPaletteColors>?
            ): Boolean = size > MAX_CACHE_ENTRIES
        }
    )

    fun getCached(url: String): AmbientPaletteColors? = memoryCache[url]

    fun putCached(url: String, palette: AmbientPaletteColors) {
        memoryCache[url] = palette
    }

    fun clearCache() {
        memoryCache.clear()
    }

    fun extractAmbientPaletteFromRgb(pixels: IntArray): AmbientPaletteColors {
        if (pixels.isEmpty()) return DEFAULT_PALETTE

        val bucketWeight = FloatArray(HUE_BUCKETS)
        val bucketHueCos = FloatArray(HUE_BUCKETS)
        val bucketHueSin = FloatArray(HUE_BUCKETS)
        val bucketSatSum = FloatArray(HUE_BUCKETS)
        val bucketValSum = FloatArray(HUE_BUCKETS)

        var totalValidWeight = 0f
        var chromaticWeight = 0f
        var avgLumaSum = 0f

        for (argb in pixels) {
            val alpha = (argb ushr 24) and 0xFF
            if (alpha < 128) continue

            val (h, s, v) = rgbToHsv(argb)
            if (v < 0.12f) continue
            if (v > 0.94f && s < 0.14f) continue

            val midToneFactor = (1.0f - abs(v - 0.50f) * 0.65f).coerceIn(0.25f, 1.0f)
            val weight = (0.35f + s * 1.90f) * midToneFactor
            totalValidWeight += weight
            avgLumaSum += v * weight

            if (s >= 0.13f) {
                chromaticWeight += weight
                val bucket = ((h / 360f) * HUE_BUCKETS).toInt().coerceIn(0, HUE_BUCKETS - 1)
                val rad = (h * PI / 180.0).toFloat()
                bucketWeight[bucket] += weight
                bucketHueCos[bucket] += cos(rad) * weight
                bucketHueSin[bucket] += sin(rad) * weight
                bucketSatSum[bucket] += s * weight
                bucketValSum[bucket] += v * weight
            }
        }

        if (totalValidWeight <= 0.001f) return DEFAULT_PALETTE

        // Monochrome / grayscale poster fallback: cinematic cool indigo-slate tint
        if (chromaticWeight / totalValidWeight < 0.08f) {
            val avgLuma = (avgLumaSum / totalValidWeight).coerceIn(0.20f, 0.75f)
            val primaryV = (0.32f + avgLuma * 0.22f).coerceIn(0.36f, 0.50f)
            val secondaryV = (primaryV * 0.68f).coerceIn(0.24f, 0.36f)
            return AmbientPaletteColors(
                primaryRgb = hsvToArgb(218f, 0.34f, primaryV),
                secondaryRgb = hsvToArgb(236f, 0.28f, secondaryV)
            )
        }

        var primaryBucket = 0
        var bestWeight = -1f
        for (i in 0 until HUE_BUCKETS) {
            if (bucketWeight[i] > bestWeight) {
                bestWeight = bucketWeight[i]
                primaryBucket = i
            }
        }

        val primaryHue = bucketMeanHue(primaryBucket, bucketHueCos, bucketHueSin)
        val primaryRawSat = (bucketSatSum[primaryBucket] / bestWeight).coerceIn(0f, 1f)
        val primaryRawVal = (bucketValSum[primaryBucket] / bestWeight).coerceIn(0f, 1f)

        val primaryColor = hsvToArgb(
            h = primaryHue,
            s = primaryRawSat.coerceIn(0.46f, 0.84f),
            v = primaryRawVal.coerceIn(0.46f, 0.66f)
        )

        // Pick a well-separated secondary chromatic bucket if available
        var secondaryBucket = -1
        var secondBestWeight = bestWeight * 0.18f
        for (i in 0 until HUE_BUCKETS) {
            if (bucketWeight[i] <= secondBestWeight) continue
            val candidateHue = bucketMeanHue(i, bucketHueCos, bucketHueSin)
            if (hueDistanceDegrees(primaryHue, candidateHue) >= 34f) {
                secondBestWeight = bucketWeight[i]
                secondaryBucket = i
            }
        }

        val secondaryColor = if (secondaryBucket >= 0) {
            val w = bucketWeight[secondaryBucket]
            val secHue = bucketMeanHue(secondaryBucket, bucketHueCos, bucketHueSin)
            val secSat = (bucketSatSum[secondaryBucket] / w).coerceIn(0.40f, 0.78f)
            val secVal = (bucketValSum[secondaryBucket] / w).coerceIn(0.32f, 0.50f)
            hsvToArgb(secHue, secSat, secVal)
        } else {
            // Analogous darker companion tone for monochromatic posters (e.g., Dune/Clayface)
            val analogousHue = (primaryHue + 26f) % 360f
            hsvToArgb(
                h = analogousHue,
                s = (primaryRawSat * 0.88f).coerceIn(0.36f, 0.74f),
                v = (primaryRawVal * 0.66f).coerceIn(0.28f, 0.44f)
            )
        }

        return AmbientPaletteColors(primaryRgb = primaryColor, secondaryRgb = secondaryColor)
    }

    private fun bucketMeanHue(bucket: Int, cosSum: FloatArray, sinSum: FloatArray): Float {
        val cx = cosSum[bucket]
        val sy = sinSum[bucket]
        if (abs(cx) < 1e-5f && abs(sy) < 1e-5f) {
            return (bucket + 0.5f) * (360f / HUE_BUCKETS)
        }
        val deg = (atan2(sy.toDouble(), cx.toDouble()) * 180.0 / PI).toFloat()
        return if (deg < 0f) deg + 360f else deg % 360f
    }

    private fun hueDistanceDegrees(a: Float, b: Float): Float {
        val diff = abs(a - b) % 360f
        return min(diff, 360f - diff)
    }

    internal fun rgbToHsv(argb: Int): Triple<Float, Float, Float> {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val h = when {
            delta < 1e-5f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val s = if (maxC <= 1e-5f) 0f else delta / maxC
        return Triple(h, s, maxC)
    }

    internal fun hsvToArgb(h: Float, s: Float, v: Float): Int {
        val hue = ((h % 360f) + 360f) % 360f
        val sat = s.coerceIn(0f, 1f)
        val valC = v.coerceIn(0f, 1f)

        val c = valC * sat
        val x = c * (1f - abs((hue / 60f) % 2f - 1f))
        val m = valC - c

        val (rp, gp, bp) = when {
            hue < 60f -> Triple(c, x, 0f)
            hue < 120f -> Triple(x, c, 0f)
            hue < 180f -> Triple(0f, c, x)
            hue < 240f -> Triple(0f, x, c)
            hue < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }

        val r = ((rp + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((gp + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((bp + m) * 255f).roundToInt().coerceIn(0, 255)

        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}

/**
 * Extracts and caches dominant dark-UI ambient colors from [imageUrl] using Coil off the UI thread.
 */
@Composable
fun rememberPosterAmbientPalette(
    imageUrl: String?,
    enabled: Boolean
): AmbientPaletteColors {
    val context = LocalContext.current
    val initial = remember(imageUrl, enabled) {
        if (!enabled || imageUrl.isNullOrBlank()) {
            PosterPaletteExtractor.DEFAULT_PALETTE
        } else {
            PosterPaletteExtractor.getCached(imageUrl) ?: PosterPaletteExtractor.DEFAULT_PALETTE
        }
    }
    var palette by remember(imageUrl, enabled) { mutableStateOf(initial) }

    LaunchedEffect(imageUrl, enabled) {
        if (!enabled || imageUrl.isNullOrBlank()) return@LaunchedEffect
        PosterPaletteExtractor.getCached(imageUrl)?.let { cached ->
            palette = cached
            return@LaunchedEffect
        }

        val extracted = withContext(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(imageUrl)
                    .size(48)
                    .allowHardware(false)
                    .build()
                val result = Coil.imageLoader(context).execute(request)
                val bitmap = ((result as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                    ?: return@withContext null
                val width = bitmap.width
                val height = bitmap.height
                if (width <= 0 || height <= 0) return@withContext null
                val pixels = IntArray(width * height)
                bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                PosterPaletteExtractor.extractAmbientPaletteFromRgb(pixels).also {
                    PosterPaletteExtractor.putCached(imageUrl, it)
                }
            } catch (_: Throwable) {
                null
            }
        }
        if (extracted != null) {
            palette = extracted
        }
    }

    return palette
}

/**
 * Dissolves the bottom edge of a Hero poster seamlessly so there is zero visible cut line
 * where the artwork meets the underlying ambient glow and blurred reflection.
 */
fun Modifier.heroAmbientEdgeFade(enabled: Boolean): Modifier {
    if (!enabled) return this
    return this
        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.White,
                    0.70f to Color.White,
                    0.86f to Color.White.copy(alpha = 0.60f),
                    0.95f to Color.White.copy(alpha = 0.18f),
                    1.0f to Color.Transparent
                ),
                blendMode = BlendMode.DstIn
            )
        }
}

/**
 * Draws the Hero bottom readability scrim. When [ambientEnabled] is true, the scrim shades
 * behind the title and action pill while remaining transparent at the bottom edge so the
 * ambient glow and blurred poster reflection shine right through.
 */
@Composable
fun HeroBottomAmbientScrim(
    ambientEnabled: Boolean,
    modifier: Modifier = Modifier,
    containedCardScrim: Boolean = false
) {
    val zenithColors = com.oam.zenithmovies.ui.theme.ZenithTheme.colors
    val isDark = zenithColors.isDark
    val pageBg = zenithColors.background
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                when {
                    containedCardScrim -> Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.40f to Color.Transparent,
                        0.66f to Color.Black.copy(alpha = 0.48f),
                        0.84f to Color.Black.copy(alpha = 0.72f),
                        1.0f to Color.Black.copy(alpha = 0.88f)
                    )
                    ambientEnabled && isDark -> Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.48f to Color.Transparent,
                        0.72f to Color.Black.copy(alpha = 0.40f),
                        0.87f to Color.Black.copy(alpha = 0.56f),
                        1.0f to Color.Transparent
                    )
                    ambientEnabled && !isDark -> Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.44f to Color.Transparent,
                        0.68f to Color.Black.copy(alpha = 0.44f),
                        0.86f to Color.Black.copy(alpha = 0.62f),
                        0.96f to pageBg.copy(alpha = 0.85f),
                        1.0f to pageBg
                    )
                    !ambientEnabled && isDark -> Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.48f to Color.Transparent,
                        0.72f to Color.Black.copy(alpha = 0.65f),
                        0.90f to Color.Black.copy(alpha = 0.92f),
                        1.0f to Color.Black
                    )
                    else -> Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.44f to Color.Transparent,
                        0.70f to Color.Black.copy(alpha = 0.52f),
                        0.88f to Color.Black.copy(alpha = 0.64f),
                        0.96f to pageBg.copy(alpha = 0.88f),
                        1.0f to pageBg
                    )
                }
            )
    )
}

/**
 * Renders pure `#000000` canvas layered with extracted poster radial accent glow and/or
 * softly blurred inverted artwork reflection beneath [heroHeight].
 */
@Composable
fun AmbientPosterBackdropLayer(
    imageUrl: String?,
    config: AmbientBackdropConfig,
    heroHeight: Dp,
    scrollOffsetPx: () -> Int = { 0 },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val heroHeightPx = remember(heroHeight, density) { with(density) { heroHeight.toPx() } }

    val zenithColors = com.oam.zenithmovies.ui.theme.ZenithTheme.colors
    val performanceMode = zenithColors.performanceMode
    val isDark = zenithColors.isDark
    val effectiveConfig = if (performanceMode) config.copy(enabled = false) else config

    val palette = rememberPosterAmbientPalette(
        imageUrl = imageUrl,
        enabled = effectiveConfig.showsColorGlow
    )

    val animatedPrimary by animateColorAsState(
        targetValue = if (effectiveConfig.showsColorGlow) Color(palette.primaryRgb) else zenithColors.background,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "ambientPrimaryColor"
    )
    val animatedSecondary by animateColorAsState(
        targetValue = if (effectiveConfig.showsColorGlow) Color(palette.secondaryRgb) else zenithColors.background,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "ambientSecondaryColor"
    )
    val glowAlphaMultiplier by animateFloatAsState(
        targetValue = if (effectiveConfig.enabled) effectiveConfig.intensity.alphaMultiplier else 0f,
        animationSpec = tween(durationMillis = 420),
        label = "ambientGlowAlpha"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(zenithColors.background)
    ) {
        if (!effectiveConfig.enabled || glowAlphaMultiplier <= 0.01f) return@Box

        // Layer 1: Softly Blurred Inverted Poster Reflection bleeding below hero artwork
        if (effectiveConfig.showsBlurReflection && !imageUrl.isNullOrBlank()) {
            val reflectionModel = remember(imageUrl, context) {
                ImageRequest.Builder(context)
                    .data(imageUrl)
                    .size(44)
                    .crossfade(450)
                    .build()
            }
            val reflectionAlpha = ((if (isDark) 0.42f else 0.14f) * glowAlphaMultiplier).coerceIn(0f, 0.72f)
            val reflectionHeight = 360.dp

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(reflectionHeight)
                    .offset {
                        val scrollShift = (scrollOffsetPx() * 0.60f).roundToInt()
                        IntOffset(x = 0, y = (heroHeightPx * 0.78f).roundToInt() - scrollShift)
                    }
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        // Smooth vertical & side vignette dissolve into pure black
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.14f to Color.White.copy(alpha = 0.92f),
                                0.45f to Color.White.copy(alpha = 0.52f),
                                0.78f to Color.White.copy(alpha = 0.14f),
                                1.0f to Color.Transparent
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
            ) {
                AsyncImage(
                    model = reflectionModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(reflectionAlpha)
                        .graphicsLayer {
                            scaleX = 1.18f
                            scaleY = -1.12f
                        }
                        .then(
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                Modifier.blur(
                                    radius = 52.dp,
                                    edgeTreatment = BlurredEdgeTreatment.Unbounded
                                )
                            } else {
                                Modifier
                            }
                        )
                )
            }
        }

        // Layer 2: Adaptive Multi-Tone Radial Accent Glow (follows scroll smoothly & fades out)
        if (effectiveConfig.showsColorGlow) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val width = size.width
                val scrollShift = scrollOffsetPx() * 0.55f
                val seamY = (heroHeightPx * 0.90f) - scrollShift

                // Subtle top status glow so top Liquid Glass Back / Download pills refract poster tone
                val topAlpha = (0.14f * glowAlphaMultiplier).coerceIn(0f, 0.28f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            animatedPrimary.copy(alpha = topAlpha),
                            Color.Transparent
                        ),
                        center = Offset(width * 0.5f, heroHeightPx * 0.14f - scrollShift * 0.4f),
                        radius = width * 0.95f
                    ),
                    center = Offset(width * 0.5f, heroHeightPx * 0.14f - scrollShift * 0.4f),
                    radius = width * 0.95f
                )

                // Main warm/vibrant halo right behind hero bottom & action buttons / Trending Now
                val primaryAlphaCenter = ((if (isDark) 0.40f else 0.24f) * glowAlphaMultiplier).coerceIn(0f, 0.62f)
                val primaryAlphaMid = ((if (isDark) 0.16f else 0.10f) * glowAlphaMultiplier).coerceIn(0f, 0.30f)
                val primaryCenter = Offset(width * 0.36f, seamY)
                val primaryRadius = width * 1.18f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            animatedPrimary.copy(alpha = primaryAlphaCenter),
                            animatedPrimary.copy(alpha = primaryAlphaMid),
                            Color.Transparent
                        ),
                        center = primaryCenter,
                        radius = primaryRadius
                    ),
                    center = primaryCenter,
                    radius = primaryRadius
                )

                // Complementary secondary aura offset right & slightly lower for depth
                val secondaryAlphaCenter = ((if (isDark) 0.30f else 0.18f) * glowAlphaMultiplier).coerceIn(0f, 0.48f)
                val secondaryAlphaMid = ((if (isDark) 0.10f else 0.06f) * glowAlphaMultiplier).coerceIn(0f, 0.20f)
                val secondaryCenter = Offset(width * 0.74f, seamY + heroHeightPx * 0.22f)
                val secondaryRadius = width * 1.02f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            animatedSecondary.copy(alpha = secondaryAlphaCenter),
                            animatedSecondary.copy(alpha = secondaryAlphaMid),
                            Color.Transparent
                        ),
                        center = secondaryCenter,
                        radius = secondaryRadius
                    ),
                    center = secondaryCenter,
                    radius = secondaryRadius
                )
            }
        }
    }
}

/**
 * Drop-in replacement for [LiquidGlassDarkCanvas] that captures [AmbientPosterBackdropLayer]
 * into the provided [LayerBackdrop] so floating Liquid Glass buttons naturally refract the
 * extracted poster glow and blurred reflection beneath them.
 */
@Composable
fun AmbientPosterBackdropContainer(
    imageUrl: String?,
    config: AmbientBackdropConfig,
    heroHeight: Dp,
    scrollOffsetPx: () -> Int = { 0 },
    ambientVisible: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable (backdrop: LayerBackdrop) -> Unit
) {
    val backdrop = rememberLayerBackdrop()
    val effectiveLayerConfig = if (ambientVisible) config else config.copy(enabled = false)
    Box(modifier = modifier) {
        AmbientPosterBackdropLayer(
            imageUrl = imageUrl,
            config = effectiveLayerConfig,
            heroHeight = heroHeight,
            scrollOffsetPx = scrollOffsetPx,
            modifier = Modifier
                .matchParentSize()
                .layerBackdrop(backdrop)
        )
        content(backdrop)
    }
}

private fun detailsPosterTransition(performanceMode: Boolean): ContentTransform {
    if (performanceMode) {
        return EnterTransition.None togetherWith ExitTransition.None
    }
    val enter = scaleIn(
        initialScale = 1.06f,
        animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing)
    ) + fadeIn(animationSpec = tween(durationMillis = 780, easing = FastOutSlowInEasing))
    val exit = scaleOut(
        targetScale = 1.015f,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing)
    ) + fadeOut(animationSpec = tween(durationMillis = 580))
    return enter.togetherWith(exit)
}

/**
 * Displays a movie or TV show detail poster that cycles automatically every [intervalMs] (default 5s)
 * with a smooth cross-zoom/fade transition whenever multiple distinct posters exist.
 * Renders statically with no page indicators/dots when only a single poster is available.
 */
@Composable
fun DetailsPosterSlideshow(
    posterUrls: List<String>,
    contentDescription: String,
    scrollState: ScrollState,
    heroHeight: Dp,
    ambientEnabled: Boolean,
    performanceMode: Boolean,
    intervalMs: Long = 5_000L,
    onActivePosterChanged: (String?) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val safeUrls = remember(posterUrls) { posterUrls.filter { it.isNotBlank() }.distinct() }
    var activeIndex by remember(safeUrls) { mutableIntStateOf(0) }
    val safeIndex = if (safeUrls.isNotEmpty()) activeIndex.coerceIn(0, safeUrls.lastIndex) else 0
    val activeUrl = safeUrls.getOrNull(safeIndex)

    LaunchedEffect(activeUrl) {
        onActivePosterChanged(activeUrl)
    }

    LaunchedEffect(safeUrls, safeIndex) {
        if (safeUrls.size > 1) {
            val nextUrl = safeUrls[(safeIndex + 1) % safeUrls.size]
            context.imageLoader.enqueue(
                ImageRequest.Builder(context)
                    .data(nextUrl)
                    .allowHardware(true)
                    .build()
            )
        }
    }

    LaunchedEffect(safeUrls, intervalMs) {
        if (safeUrls.size > 1) {
            while (true) {
                delay(intervalMs)
                activeIndex = (activeIndex + 1) % safeUrls.size
            }
        }
    }

    val buildPosterRequest: (String?) -> ImageRequest? = { url ->
        url?.takeIf { it.isNotBlank() }?.let { raw ->
            val thumbPlaceholderKey = when {
                raw.contains("/t/p/w780/") -> raw.replace("/t/p/w780/", "/t/p/w342/")
                raw.contains("/t/p/w500/") -> raw.replace("/t/p/w500/", "/t/p/w342/")
                else -> null
            }
            ImageRequest.Builder(context)
                .data(raw)
                .memoryCacheKey(raw)
                .diskCacheKey(raw)
                .apply {
                    if (thumbPlaceholderKey != null) {
                        placeholderMemoryCacheKey(thumbPlaceholderKey)
                    }
                }
                .crossfade(false)
                .allowHardware(true)
                .build()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .detailsPosterScrollEffect(
                scrollState = scrollState,
                heroHeight = heroHeight,
                performanceMode = performanceMode
            )
            .heroAmbientEdgeFade(ambientEnabled && com.oam.zenithmovies.ui.theme.ZenithTheme.colors.isDark)
    ) {
        if (safeUrls.size <= 1) {
            val singleRequest = remember(activeUrl) { buildPosterRequest(activeUrl) }
            AsyncImage(
                model = singleRequest,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            AnimatedContent(
                targetState = safeIndex,
                transitionSpec = { detailsPosterTransition(performanceMode) },
                label = "DetailsPosterSlideshow",
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val pageUrl = safeUrls[page]
                val pageRequest = remember(pageUrl) { buildPosterRequest(pageUrl) }
                AsyncImage(
                    model = pageRequest,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
