package com.oam.zenithmovies.ui.screens.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Cinema-grade orbital prism and harmonic wave buffering animation for the Zenith player.
 *
 * Uses integer-harmonic cycles over [0f, 1f] so every orbital comet, counter-rotating inner ring,
 * and center equalizer bar loops seamlessly with zero stutter.
 */
@Composable
fun ZenithBufferingIndicator(
    accentColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 76.dp,
    compact: Boolean = false
) {
    val transition = rememberInfiniteTransition(label = "ZenithBuffering")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ZenithBufferingCycle"
    )

    val luminousTip = remember(accentColor) { lerp(accentColor, Color.White, 0.72f) }
    val coolAurora = remember(accentColor) { lerp(accentColor, Color(0xFF38BDF8), 0.58f) }
    val coolAuroraTip = remember(coolAurora) { lerp(coolAurora, Color.White, 0.65f) }

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val minDim = minOf(w, h)
        val center = Offset(w / 2f, h / 2f)
        val twoPi = (2.0 * PI).toFloat()

        // Seam-free harmonics (strictly integer cycles over progress 0f..1f)
        val outerDeg = progress * 360f
        val innerDeg = -progress * 720f
        val breath = 0.5f + 0.5f * sin(progress * twoPi * 2f)
        val wavePhase = progress * twoPi * 3f

        if (!compact) {
            // Soft breathing nebula aura + frosted disc
            val haloRadius = minDim * (0.48f + 0.04f * breath)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.24f + 0.14f * breath),
                        coolAurora.copy(alpha = 0.10f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = haloRadius
                ),
                radius = haloRadius,
                center = center
            )

            val coreBgRadius = minDim * 0.34f
            drawCircle(
                color = Color(0xFF0A0B12).copy(alpha = 0.64f),
                radius = coreBgRadius,
                center = center
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.12f),
                radius = coreBgRadius,
                center = center,
                style = Stroke(width = (minDim * 0.015f).coerceAtLeast(1f))
            )
        }

        // Outer orbital dual-comet ring
        val outerRadius = if (compact) minDim * 0.42f else minDim * 0.38f
        val outerStroke = (minDim * (if (compact) 0.075f else 0.046f)).coerceAtLeast(1.6f)
        val outerArcSize = Size(outerRadius * 2f, outerRadius * 2f)
        val outerTopLeft = Offset(center.x - outerRadius, center.y - outerRadius)
        val primarySweep = 78f + 42f * breath

        // Subtle orbital track guide
        drawCircle(
            color = Color.White.copy(alpha = if (compact) 0.14f else 0.10f),
            radius = outerRadius,
            center = center,
            style = Stroke(width = outerStroke * 0.55f)
        )

        rotate(degrees = outerDeg, pivot = center) {
            // Primary accent comet
            drawArc(
                brush = Brush.sweepGradient(
                    0.0f to Color.Transparent,
                    0.22f to accentColor.copy(alpha = 0.88f),
                    0.38f to luminousTip,
                    0.45f to Color.Transparent,
                    center = center
                ),
                startAngle = 0f,
                sweepAngle = primarySweep,
                useCenter = false,
                topLeft = outerTopLeft,
                size = outerArcSize,
                style = Stroke(width = outerStroke, cap = StrokeCap.Round)
            )
            // Glowing head dot for primary comet
            val head1Rad = Math.toRadians(primarySweep.toDouble())
            val head1 = Offset(
                center.x + (outerRadius * cos(head1Rad)).toFloat(),
                center.y + (outerRadius * sin(head1Rad)).toFloat()
            )
            drawCircle(
                color = luminousTip,
                radius = outerStroke * 0.72f,
                center = head1
            )

            // Twin opposite cool-aurora comet
            if (!compact) {
                val secondarySweep = 66f + 30f * (1f - breath)
                drawArc(
                    brush = Brush.sweepGradient(
                        0.48f to Color.Transparent,
                        0.68f to coolAurora.copy(alpha = 0.80f),
                        0.84f to coolAuroraTip,
                        0.92f to Color.Transparent,
                        center = center
                    ),
                    startAngle = 180f,
                    sweepAngle = secondarySweep,
                    useCenter = false,
                    topLeft = outerTopLeft,
                    size = outerArcSize,
                    style = Stroke(width = outerStroke * 0.85f, cap = StrokeCap.Round)
                )
                val head2Rad = Math.toRadians((180f + secondarySweep).toDouble())
                val head2 = Offset(
                    center.x + (outerRadius * cos(head2Rad)).toFloat(),
                    center.y + (outerRadius * sin(head2Rad)).toFloat()
                )
                drawCircle(
                    color = coolAuroraTip,
                    radius = outerStroke * 0.56f,
                    center = head2
                )
            }
        }

        // Counter-rotating inner gyroscope ring
        if (minDim >= 24f) {
            val innerRadius = if (compact) minDim * 0.28f else minDim * 0.28f
            val innerStroke = (outerStroke * 0.68f).coerceAtLeast(1.2f)
            val innerArcSize = Size(innerRadius * 2f, innerRadius * 2f)
            val innerTopLeft = Offset(center.x - innerRadius, center.y - innerRadius)

            rotate(degrees = innerDeg, pivot = center) {
                drawArc(
                    color = Color.White.copy(alpha = if (compact) 0.55f else 0.45f),
                    startAngle = 18f,
                    sweepAngle = 72f,
                    useCenter = false,
                    topLeft = innerTopLeft,
                    size = innerArcSize,
                    style = Stroke(width = innerStroke, cap = StrokeCap.Round)
                )
                drawArc(
                    color = accentColor.copy(alpha = 0.65f),
                    startAngle = 198f,
                    sweepAngle = 72f,
                    useCenter = false,
                    topLeft = innerTopLeft,
                    size = innerArcSize,
                    style = Stroke(width = innerStroke, cap = StrokeCap.Round)
                )
            }
        }

        // Center harmonic cinema equalizer bars
        if (minDim >= 36f) {
            val barCount = if (compact) 3 else 5
            val barWidth = (minDim * (if (compact) 0.075f else 0.044f)).coerceAtLeast(2f)
            val gap = barWidth * 0.85f
            val totalSpan = barCount * barWidth + (barCount - 1) * gap
            val startX = center.x - totalSpan / 2f
            val maxBarHeight = minDim * (if (compact) 0.28f else 0.25f)
            val minBarHeight = maxBarHeight * 0.28f
            val corner = CornerRadius(barWidth / 2f, barWidth / 2f)

            for (i in 0 until barCount) {
                val distFromCenter = kotlin.math.abs(i - (barCount - 1) / 2f)
                val envelope = 1f - distFromCenter * 0.18f
                val osc = 0.5f + 0.5f * sin(wavePhase - i * 0.85f)
                val barH = (minBarHeight + (maxBarHeight - minBarHeight) * osc * envelope)
                    .coerceAtLeast(barWidth)
                val x = startX + i * (barWidth + gap)
                val topY = center.y - barH / 2f

                val barColor = if (compact) {
                    Color.White.copy(alpha = 0.85f + 0.15f * osc)
                } else {
                    lerp(coolAuroraTip, Color.White, 0.35f + 0.55f * osc)
                }
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(x, topY),
                    size = Size(barWidth, barH),
                    cornerRadius = corner
                )
            }
        }
    }
}
