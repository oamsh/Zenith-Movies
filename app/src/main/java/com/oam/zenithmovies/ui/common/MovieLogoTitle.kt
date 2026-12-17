package com.oam.zenithmovies.ui.common

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest

/**
 * Renders the real official TMDB transparent movie/TV title logo image (`images.logos`).
 * Automatically detects dark monochrome PNG logos and brightens them so they pop on dark hero banners.
 * Falls back to a theatrical metallic-and-crimson graphic logo emblem if TMDB has no PNG logo for the title.
 */
@Composable
fun OfficialMovieLogoTitle(
    title: String,
    logoUrl: String?,
    modifier: Modifier = Modifier,
    maxLogoHeight: Dp = 88.dp,
    maxLogoWidth: Dp = 290.dp
) {
    val context = LocalContext.current
    var logoLoadFailed by remember(logoUrl) { mutableStateOf(false) }
    var invertDarkLogo by remember(logoUrl) { mutableStateOf(false) }

    if (!logoUrl.isNullOrBlank() && !logoLoadFailed) {
        val imageRequest = remember(logoUrl) {
            ImageRequest.Builder(context)
                .data(logoUrl)
                .allowHardware(false) // Needed to sample pixel luminance for dark-logo detection
                .crossfade(true)
                .build()
        }

        val darkLogoColorFilter = remember(invertDarkLogo) {
            if (invertDarkLogo) {
                // Brightens very dark/black monochrome logos into crisp metallic silver-white
                ColorFilter.colorMatrix(
                    ColorMatrix(
                        floatArrayOf(
                            -0.85f, 0f, 0f, 0f, 255f,
                            0f, -0.85f, 0f, 0f, 255f,
                            0f, 0f, -0.85f, 0f, 255f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            } else {
                null
            }
        }

        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.BottomStart
        ) {
            AsyncImage(
                model = imageRequest,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomStart,
                colorFilter = darkLogoColorFilter,
                onSuccess = { state ->
                    val bmp = (state.result.drawable as? BitmapDrawable)?.bitmap
                    if (bmp != null) {
                        invertDarkLogo = isBitmapPredominantlyDark(bmp)
                    }
                },
                onError = {
                    logoLoadFailed = true
                },
                modifier = Modifier
                    .widthIn(max = maxLogoWidth)
                    .heightIn(min = 50.dp, max = maxLogoHeight)
            )
        }
    } else {
        TheatricalEmblemTitleFallback(
            title = title,
            modifier = modifier
        )
    }
}

/**
 * Samples visible (non-transparent) pixels of a loaded TMDB logo bitmap.
 * Returns true if the logo is predominantly black/very dark so it can be brightened on dark backgrounds.
 */
private fun isBitmapPredominantlyDark(bitmap: Bitmap): Boolean {
    return try {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return false

        val stepX = (width / 24).coerceAtLeast(1)
        val stepY = (height / 24).coerceAtLeast(1)

        var visibleCount = 0
        var luminanceSum = 0.0
        var brightPixelCount = 0

        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                val pixel = bitmap.getPixel(x, y)
                val alpha = (pixel ushr 24) and 0xFF
                if (alpha > 70) {
                    val r = (pixel ushr 16) and 0xFF
                    val g = (pixel ushr 8) and 0xFF
                    val b = pixel and 0xFF
                    val lum = 0.299 * r + 0.587 * g + 0.114 * b
                    val maxChannel = maxOf(r, g, b)
                    visibleCount++
                    luminanceSum += lum
                    if (maxChannel > 135) {
                        brightPixelCount++
                    }
                }
                x += stepX
            }
            y += stepY
        }

        if (visibleCount == 0) return false
        val avgLum = luminanceSum / visibleCount
        val brightRatio = brightPixelCount.toDouble() / visibleCount.toDouble()
        avgLum < 52.0 && brightRatio < 0.12
    } catch (_: Exception) {
        false
    }
}

/**
 * Theatrical graphic logo treatment for unreleased/obscure titles that do not yet have a PNG logo on TMDB.
 * Renders brushed-metallic gradient display typography with crimson-red sequel/subtitle accents.
 */
@Composable
private fun TheatricalEmblemTitleFallback(
    title: String,
    modifier: Modifier = Modifier
) {
    val metallicBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFFFFFFFF),
                Color(0xFFE6E6EE),
                Color(0xFFA8A8B8)
            )
        )
    }
    val activeAccent = com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent
    val crimsonBrush = remember(activeAccent) {
        Brush.verticalGradient(
            colors = listOf(
                androidx.compose.ui.graphics.lerp(activeAccent, Color.White, 0.25f),
                activeAccent,
                androidx.compose.ui.graphics.lerp(activeAccent, Color.Black, 0.35f)
            )
        )
    }

    val upper = title.trim().uppercase()
    val hasColon = upper.contains(":")

    Column(modifier = modifier.fillMaxWidth()) {
        if (hasColon) {
            val mainPart = upper.substringBefore(":").trim()
            val subPart = upper.substringAfter(":").trim()

            Text(
                text = mainPart,
                style = TextStyle(
                    brush = metallicBrush,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontFamily = FontFamily.SansSerif,
                    letterSpacing = (-0.5).sp,
                    lineHeight = 38.sp,
                    shadow = Shadow(
                        color = Color.Black,
                        offset = Offset(0f, 6f),
                        blurRadius = 14f
                    )
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (subPart.isNotEmpty()) {
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start
                ) {
                    Box(
                        modifier = Modifier
                            .width(18.dp)
                            .height(2.dp)
                            .background(activeAccent)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = subPart,
                        style = TextStyle(
                            brush = crimsonBrush,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 3.5.sp,
                            shadow = Shadow(
                                color = Color.Black,
                                offset = Offset(0f, 3f),
                                blurRadius = 8f
                            )
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            val words = upper.split(" ").filter { it.isNotBlank() }
            val lastWord = words.lastOrNull().orEmpty()
            val hasNumeralSuffix = lastWord.any { it.isDigit() } ||
                lastWord in listOf("II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X")

            val annotated = buildAnnotatedString {
                if (words.size > 1 && hasNumeralSuffix) {
                    val prefix = words.dropLast(1).joinToString(" ") + " "
                    withStyle(
                        SpanStyle(
                            brush = metallicBrush,
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic
                        )
                    ) {
                        append(prefix)
                    }
                    withStyle(
                        SpanStyle(
                            brush = crimsonBrush,
                            fontSize = 42.sp,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic
                        )
                    ) {
                        append(lastWord)
                    }
                } else {
                    withStyle(
                        SpanStyle(
                            brush = metallicBrush,
                            fontSize = 35.sp,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic
                        )
                    ) {
                        append(upper)
                    }
                }
            }

            Text(
                text = annotated,
                style = TextStyle(
                    fontFamily = FontFamily.SansSerif,
                    letterSpacing = (-0.5).sp,
                    lineHeight = 38.sp,
                    shadow = Shadow(
                        color = Color.Black,
                        offset = Offset(0f, 6f),
                        blurRadius = 14f
                    )
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 2.dp)
            )
        }
    }
}
