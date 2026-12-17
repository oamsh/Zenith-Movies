package com.oam.zenithmovies.ui.screens.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.unit.dp
import com.oam.zenithmovies.data.repository.PlayerSeekbarStyle
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlin.math.abs
import kotlin.math.sin

/**
 * Shared visual renderer for all 6 stylish player seekbars, dynamically tinted
 * by [accentColor] (Default Red, Material You wallpaper color, or Custom Color)
 * and used identically in both player controls and live Settings previews.
 */
@Composable
fun PlayerSeekbarCanvas(
    style: PlayerSeekbarStyle,
    progressFraction: Float,
    bufferedFraction: Float,
    isDragging: Boolean,
    accentColor: Color = ZenithTheme.colors.accent,
    modifier: Modifier = Modifier
) {
    val dragProgress by animateFloatAsState(
        targetValue = if (isDragging) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 500f),
        label = "seekbarDragExpand"
    )
    val clampedProgress = progressFraction.coerceIn(0f, 1f)
    val clampedBuffer = bufferedFraction.coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(24.dp)
    ) {
        when (style) {
            PlayerSeekbarStyle.ZENITH_GLOW -> drawZenithGlow(
                progress = clampedProgress,
                buffered = clampedBuffer,
                dragProgress = dragProgress,
                accent = accentColor
            )
            PlayerSeekbarStyle.CINEMA_CRIMSON -> drawCinemaBar(
                progress = clampedProgress,
                buffered = clampedBuffer,
                dragProgress = dragProgress,
                accent = accentColor
            )
            PlayerSeekbarStyle.LIQUID_CAPSULE -> drawLiquidCapsule(
                progress = clampedProgress,
                buffered = clampedBuffer,
                dragProgress = dragProgress,
                accent = accentColor
            )
            PlayerSeekbarStyle.WAVEFORM_BARS -> drawWaveformBars(
                progress = clampedProgress,
                buffered = clampedBuffer,
                dragProgress = dragProgress,
                accent = accentColor
            )
            PlayerSeekbarStyle.MINIMAL_PILL -> drawMinimalPill(
                progress = clampedProgress,
                buffered = clampedBuffer,
                dragProgress = dragProgress,
                accent = accentColor
            )
            PlayerSeekbarStyle.LASER_COMET -> drawLaserComet(
                progress = clampedProgress,
                buffered = clampedBuffer,
                dragProgress = dragProgress,
                accent = accentColor
            )
        }
    }
}

private fun DrawScope.drawZenithGlow(
    progress: Float,
    buffered: Float,
    dragProgress: Float,
    accent: Color
) {
    val trackHeight = lerp(3.5.dp.toPx(), 5.5.dp.toPx(), dragProgress)
    val centerY = size.height / 2f
    val topY = centerY - trackHeight / 2f
    val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
    val glowHighlight = colorLerp(accent, Color.White, 0.34f)
    val deepTone = colorLerp(accent, Color.Black, 0.14f)

    drawRoundRect(
        color = Color.White.copy(alpha = 0.22f),
        topLeft = Offset(0f, topY),
        size = Size(size.width, trackHeight),
        cornerRadius = corner
    )

    val bufferedW = (size.width * buffered).coerceIn(0f, size.width)
    if (bufferedW > 0f) {
        drawRoundRect(
            color = Color.White.copy(alpha = 0.34f),
            topLeft = Offset(0f, topY),
            size = Size(bufferedW, trackHeight),
            cornerRadius = corner
        )
    }

    val activeW = (size.width * progress).coerceIn(0f, size.width)
    if (activeW > 0f) {
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(deepTone, accent, glowHighlight),
                startX = 0f,
                endX = activeW.coerceAtLeast(1f)
            ),
            topLeft = Offset(0f, topY),
            size = Size(activeW, trackHeight),
            cornerRadius = corner
        )
    }

    val thumbX = activeW.coerceIn(0f, size.width)
    drawCircle(
        color = accent.copy(alpha = lerp(0.42f, 0.58f, dragProgress)),
        radius = lerp(11.dp.toPx(), 14.dp.toPx(), dragProgress),
        center = Offset(thumbX, centerY)
    )
    drawCircle(
        color = Color.White,
        radius = lerp(6.dp.toPx(), 7.8.dp.toPx(), dragProgress),
        center = Offset(thumbX, centerY)
    )
}

private fun DrawScope.drawCinemaBar(
    progress: Float,
    buffered: Float,
    dragProgress: Float,
    accent: Color
) {
    val trackHeight = lerp(4.dp.toPx(), 6.dp.toPx(), dragProgress)
    val centerY = size.height / 2f
    val topY = centerY - trackHeight / 2f
    val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
    val richDark = colorLerp(accent, Color.Black, 0.30f)
    val brightTip = colorLerp(accent, Color.White, 0.16f)

    drawRoundRect(
        color = Color.White.copy(alpha = 0.20f),
        topLeft = Offset(0f, topY),
        size = Size(size.width, trackHeight),
        cornerRadius = corner
    )

    val bufferedW = (size.width * buffered).coerceIn(0f, size.width)
    if (bufferedW > 0f) {
        drawRoundRect(
            color = Color.White.copy(alpha = 0.38f),
            topLeft = Offset(0f, topY),
            size = Size(bufferedW, trackHeight),
            cornerRadius = corner
        )
    }

    val activeW = (size.width * progress).coerceIn(0f, size.width)
    if (activeW > 0f) {
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(richDark, brightTip),
                startX = 0f,
                endX = activeW.coerceAtLeast(1f)
            ),
            topLeft = Offset(0f, topY),
            size = Size(activeW, trackHeight),
            cornerRadius = corner
        )
    }

    val thumbX = activeW.coerceIn(0f, size.width)
    drawCircle(
        color = accent.copy(alpha = lerp(0.32f, 0.52f, dragProgress)),
        radius = lerp(12.dp.toPx(), 15.dp.toPx(), dragProgress),
        center = Offset(thumbX, centerY)
    )
    drawCircle(
        color = Color.White,
        radius = lerp(7.dp.toPx(), 9.dp.toPx(), dragProgress),
        center = Offset(thumbX, centerY)
    )
    drawCircle(
        color = accent,
        radius = lerp(4.2.dp.toPx(), 5.5.dp.toPx(), dragProgress),
        center = Offset(thumbX, centerY)
    )
}

private fun DrawScope.drawLiquidCapsule(
    progress: Float,
    buffered: Float,
    dragProgress: Float,
    accent: Color
) {
    val capsuleHeight = lerp(8.dp.toPx(), 10.5.dp.toPx(), dragProgress)
    val centerY = size.height / 2f
    val topY = centerY - capsuleHeight / 2f
    val corner = CornerRadius(capsuleHeight / 2f, capsuleHeight / 2f)
    val luminousEdge = colorLerp(accent, Color.White, 0.44f)
    val deepFill = colorLerp(accent, Color.Black, 0.18f)

    // Frosted outer shell
    drawRoundRect(
        color = Color.White.copy(alpha = 0.14f),
        topLeft = Offset(0f, topY),
        size = Size(size.width, capsuleHeight),
        cornerRadius = corner
    )

    // Buffered inner gloss
    val bufferedW = (size.width * buffered).coerceIn(0f, size.width)
    if (bufferedW > 0f) {
        drawRoundRect(
            color = Color.White.copy(alpha = 0.24f),
            topLeft = Offset(0f, topY),
            size = Size(bufferedW, capsuleHeight),
            cornerRadius = corner
        )
    }

    // Active neon liquid gradient tinted cleanly by active accent
    val activeW = (size.width * progress).coerceIn(0f, size.width)
    if (activeW > 0f) {
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(deepFill, accent, luminousEdge),
                startX = 0f,
                endX = activeW.coerceAtLeast(1f)
            ),
            topLeft = Offset(0f, topY),
            size = Size(activeW, capsuleHeight),
            cornerRadius = corner
        )
    }

    // Specular glass border
    drawRoundRect(
        color = Color.White.copy(alpha = lerp(0.28f, 0.48f, dragProgress)),
        topLeft = Offset(0f, topY),
        size = Size(size.width, capsuleHeight),
        cornerRadius = corner,
        style = Stroke(width = 1.dp.toPx())
    )

    // Vertical luminous needle scrubber
    val needleX = activeW.coerceIn(0f, size.width)
    val needleH = lerp(15.dp.toPx(), 19.5.dp.toPx(), dragProgress)
    val needleW = lerp(3.dp.toPx(), 4.dp.toPx(), dragProgress)
    val glowW = lerp(8.dp.toPx(), 11.dp.toPx(), dragProgress)

    drawRoundRect(
        color = luminousEdge.copy(alpha = 0.46f),
        topLeft = Offset(needleX - glowW / 2f, centerY - (needleH + 4.dp.toPx()) / 2f),
        size = Size(glowW, needleH + 4.dp.toPx()),
        cornerRadius = CornerRadius(glowW / 2f, glowW / 2f)
    )
    drawRoundRect(
        color = Color.White,
        topLeft = Offset(needleX - needleW / 2f, centerY - needleH / 2f),
        size = Size(needleW, needleH),
        cornerRadius = CornerRadius(needleW / 2f, needleW / 2f)
    )
}

private fun DrawScope.drawWaveformBars(
    progress: Float,
    buffered: Float,
    dragProgress: Float,
    accent: Color
) {
    val barCount = 40
    val slotW = size.width / barCount
    val barW = (slotW * 0.56f).coerceIn(2.dp.toPx(), 4.dp.toPx())
    val maxBarH = lerp(15.dp.toPx(), 19.dp.toPx(), dragProgress)
    val minBarH = 4.5.dp.toPx()
    val centerY = size.height / 2f
    val barStart = colorLerp(accent, Color.Black, 0.22f)
    val barEnd = colorLerp(accent, Color.White, 0.34f)

    for (i in 0 until barCount) {
        val normX = (i + 0.5f) / barCount.toFloat()
        val baseAmp = waveformAmplitudeAt(i, barCount)
        val distToHead = abs(normX - progress)
        val playheadBoost = if (distToHead < 0.08f) {
            (1f - distToHead / 0.08f) * lerp(0.18f, 0.34f, dragProgress)
        } else 0f
        val barH = (minBarH + (maxBarH - minBarH) * (baseAmp + playheadBoost).coerceIn(0.15f, 1.0f))
        val barX = i * slotW + (slotW - barW) / 2f
        val topY = centerY - barH / 2f

        val barColor = when {
            normX <= progress -> colorLerp(barStart, barEnd, normX)
            normX <= buffered -> Color.White.copy(alpha = 0.44f)
            else -> Color.White.copy(alpha = 0.22f)
        }

        drawRoundRect(
            color = barColor,
            topLeft = Offset(barX, topY),
            size = Size(barW, barH),
            cornerRadius = CornerRadius(barW / 2f, barW / 2f)
        )
    }

    // Playhead indicator halo + dot
    val headX = (size.width * progress).coerceIn(0f, size.width)
    drawCircle(
        color = accent.copy(alpha = 0.48f),
        radius = lerp(8.5.dp.toPx(), 11.5.dp.toPx(), dragProgress),
        center = Offset(headX, centerY)
    )
    drawCircle(
        color = Color.White,
        radius = lerp(4.8.dp.toPx(), 6.5.dp.toPx(), dragProgress),
        center = Offset(headX, centerY)
    )
}

private fun DrawScope.drawMinimalPill(
    progress: Float,
    buffered: Float,
    dragProgress: Float,
    accent: Color
) {
    val trackHeight = lerp(4.5.dp.toPx(), 8.5.dp.toPx(), dragProgress)
    val centerY = size.height / 2f
    val topY = centerY - trackHeight / 2f
    val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
    val tintedRail = colorLerp(accent, Color.White, 0.52f)

    // Translucent glass rail
    drawRoundRect(
        color = Color.White.copy(alpha = 0.20f),
        topLeft = Offset(0f, topY),
        size = Size(size.width, trackHeight),
        cornerRadius = corner
    )

    val bufferedW = (size.width * buffered).coerceIn(0f, size.width)
    if (bufferedW > 0f) {
        drawRoundRect(
            color = Color.White.copy(alpha = 0.35f),
            topLeft = Offset(0f, topY),
            size = Size(bufferedW, trackHeight),
            cornerRadius = corner
        )
    }

    val activeW = (size.width * progress).coerceIn(0f, size.width)
    if (activeW > 0f) {
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(tintedRail, Color.White),
                startX = 0f,
                endX = activeW.coerceAtLeast(1f)
            ),
            topLeft = Offset(0f, topY),
            size = Size(activeW, trackHeight),
            cornerRadius = corner
        )
    }

    // Minimalist pill scrubber expanding cleanly during drag
    if (dragProgress > 0.05f) {
        val pillX = activeW.coerceIn(0f, size.width)
        val pillW = lerp(3.dp.toPx(), 5.5.dp.toPx(), dragProgress)
        val pillH = lerp(trackHeight, 18.dp.toPx(), dragProgress)
        drawRoundRect(
            color = accent.copy(alpha = 0.38f * dragProgress),
            topLeft = Offset(pillX - (pillW + 4.dp.toPx()) / 2f, centerY - (pillH + 4.dp.toPx()) / 2f),
            size = Size(pillW + 4.dp.toPx(), pillH + 4.dp.toPx()),
            cornerRadius = CornerRadius((pillW + 4.dp.toPx()) / 2f, (pillW + 4.dp.toPx()) / 2f)
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(pillX - pillW / 2f, centerY - pillH / 2f),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(pillW / 2f, pillW / 2f)
        )
    }
}

private fun DrawScope.drawLaserComet(
    progress: Float,
    buffered: Float,
    dragProgress: Float,
    accent: Color
) {
    val trackHeight = lerp(2.2.dp.toPx(), 3.8.dp.toPx(), dragProgress)
    val centerY = size.height / 2f
    val topY = centerY - trackHeight / 2f
    val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
    val laserCore = colorLerp(accent, Color.White, 0.48f)
    val laserTail = colorLerp(accent, Color.Black, 0.16f)

    drawRoundRect(
        color = Color.White.copy(alpha = 0.18f),
        topLeft = Offset(0f, topY),
        size = Size(size.width, trackHeight),
        cornerRadius = corner
    )

    val bufferedW = (size.width * buffered).coerceIn(0f, size.width)
    if (bufferedW > 0f) {
        drawRoundRect(
            color = Color.White.copy(alpha = 0.30f),
            topLeft = Offset(0f, topY),
            size = Size(bufferedW, trackHeight),
            cornerRadius = corner
        )
    }

    val activeW = (size.width * progress).coerceIn(0f, size.width)
    if (activeW > 0f) {
        // Soft outer laser bloom
        val bloomH = trackHeight + 3.5.dp.toPx()
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(laserTail.copy(alpha = 0.25f), laserCore.copy(alpha = 0.55f)),
                startX = 0f,
                endX = activeW.coerceAtLeast(1f)
            ),
            topLeft = Offset(0f, centerY - bloomH / 2f),
            size = Size(activeW, bloomH),
            cornerRadius = CornerRadius(bloomH / 2f, bloomH / 2f)
        )

        // Sharp laser core
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(laserTail, accent, laserCore),
                startX = 0f,
                endX = activeW.coerceAtLeast(1f)
            ),
            topLeft = Offset(0f, topY),
            size = Size(activeW, trackHeight),
            cornerRadius = corner
        )
    }

    // Comet head at playhead
    val headX = activeW.coerceIn(0f, size.width)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                laserCore.copy(alpha = lerp(0.68f, 0.88f, dragProgress)),
                accent.copy(alpha = 0.28f),
                Color.Transparent
            ),
            center = Offset(headX, centerY),
            radius = lerp(13.dp.toPx(), 17.dp.toPx(), dragProgress)
        ),
        radius = lerp(13.dp.toPx(), 17.dp.toPx(), dragProgress),
        center = Offset(headX, centerY)
    )
    drawCircle(
        color = Color.White,
        radius = lerp(5.dp.toPx(), 6.8.dp.toPx(), dragProgress),
        center = Offset(headX, centerY)
    )
}

internal fun waveformAmplitudeAt(index: Int, totalBars: Int): Float {
    if (totalBars <= 0) return 0.5f
    val t = index.toFloat() / totalBars.toFloat()
    val wave = 0.5f + 0.28f * sin(t * 18.0).toFloat() + 0.16f * sin(t * 41.0 + 1.1).toFloat()
    return wave.coerceIn(0.24f, 0.96f)
}

private fun lerp(start: Float, stop: Float, fraction: Float): Float {
    return start + (stop - start) * fraction
}
