package com.oam.zenithmovies.ui.screens.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.liquidGlassSurface
import kotlinx.coroutines.delay

@Composable
fun SniffingLoadingView(
    title: String,
    message: String = "Connecting to fastest cloud server...",
    posterUrl: String? = null,
    backdropUrl: String? = null,
    onCancel: () -> Unit,
    providerName: String = "Zenith Cloud Engine",
    secondsRemaining: Int = 10,
    onDirectFallbackToWeb: () -> Unit = {},
    compact: Boolean = false,
    applyStatusBarInset: Boolean = false
) {
    val artUrl = remember(backdropUrl, posterUrl) {
        backdropUrl?.takeIf { it.isNotBlank() } ?: posterUrl?.takeIf { it.isNotBlank() }
    }
    val thumbUrl = remember(posterUrl, backdropUrl) {
        posterUrl?.takeIf { it.isNotBlank() } ?: backdropUrl?.takeIf { it.isNotBlank() }
    }
    val artBackdrop = rememberLayerBackdrop()
    val performanceMode = com.oam.zenithmovies.ui.theme.ZenithTheme.colors.performanceMode

    val radarRotation: Float
    val rippleOne: Float
    val rippleTwo: Float
    val liveDotAlpha: Float
    if (performanceMode) {
        radarRotation = 45f
        rippleOne = 0f
        rippleTwo = 0f
        liveDotAlpha = 1f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "liveSearch")
        val animRotation by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "radarRotation"
        )
        val animRippleOne by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "rippleOne"
        )
        val animRippleTwo by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2000, delayMillis = 1000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "rippleTwo"
        )
        val animDotAlpha by infiniteTransition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "liveDotAlpha"
        )
        radarRotation = animRotation
        rippleOne = animRippleOne
        rippleTwo = animRippleTwo
        liveDotAlpha = animDotAlpha
    }

    var elapsedSeconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000L)
            elapsedSeconds++
        }
    }

    val accent = MaterialTheme.colorScheme.primary
    val activeMessage = message.ifBlank { "Connecting to fastest cloud server..." }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0B10))
    ) {
        // Blurred poster / backdrop background captured into Liquid Glass LayerBackdrop
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(artBackdrop)
        ) {
            if (artUrl != null) {
                AsyncImage(
                    model = artUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(1.16f)
                        .then(if (!performanceMode) Modifier.blur(30.dp) else Modifier)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(Color(0xFF222436), Color(0xFF0A0B10)),
                                radius = 1000f
                            )
                        )
                )
            }

            // Atmospheric dark glass vignette so controls & live status remain high contrast
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF090A0F).copy(alpha = 0.56f),
                                Color(0xFF090A0F).copy(alpha = 0.72f),
                                Color(0xFF07080D).copy(alpha = 0.88f)
                            )
                        )
                    )
            )
        }

        // Top Liquid Glass Back Button
        LiquidGlassIconButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Cancel",
            backdrop = artBackdrop,
            onClick = onCancel,
            size = if (compact) 38.dp else 44.dp,
            iconSize = if (compact) 20.dp else 22.dp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .then(
                    if (compact) {
                        if (applyStatusBarInset) Modifier.statusBarsPadding().padding(10.dp)
                        else Modifier.padding(10.dp)
                    } else {
                        Modifier.displayCutoutPadding().padding(20.dp)
                    }
                )
        )

        // Center loading card: compact horizontal layout inside 16:9 Portrait hero slot; rich vertical layout fullscreen
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = if (compact) 14.dp else 24.dp)
                .widthIn(min = if (compact) 240.dp else 300.dp, max = 460.dp)
                .liquidGlassSurface(
                    backdrop = artBackdrop,
                    shape = RoundedCornerShape(if (compact) 18.dp else 26.dp),
                    blurRadius = 20.dp,
                    refractionHeight = 14.dp,
                    refractionAmount = 26.dp,
                    surfaceTint = Color(0xFF131520).copy(alpha = 0.52f),
                    fallbackTint = Color(0xFF141622).copy(alpha = 0.86f),
                    highlightAlpha = 0.65f,
                    shadowRadius = 26.dp,
                    shadowAlpha = 0.58f,
                    innerShadowColor = Color.White.copy(alpha = 0.14f)
                )
                .padding(horizontal = if (compact) 14.dp else 24.dp, vertical = if (compact) 12.dp else 22.dp)
        ) {
            if (compact) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (thumbUrl != null) {
                        AsyncImage(
                            model = thumbUrl,
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(width = 40.dp, height = 58.dp)
                                .shadow(8.dp, RoundedCornerShape(9.dp))
                                .clip(RoundedCornerShape(9.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(9.dp))
                        )
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(46.dp)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val centerRadius = size.minDimension / 2f
                            listOf(rippleOne, rippleTwo).forEach { progress ->
                                val r = centerRadius * (0.58f + 0.42f * progress)
                                drawCircle(
                                    color = accent.copy(alpha = (1f - progress) * 0.42f),
                                    radius = r,
                                    style = Stroke(width = 1.6.dp.toPx())
                                )
                            }
                            rotate(radarRotation) {
                                drawArc(
                                    brush = Brush.sweepGradient(
                                        0.0f to Color.Transparent,
                                        0.45f to accent.copy(alpha = 0.25f),
                                        0.85f to accent,
                                        1.0f to Color.White.copy(alpha = 0.95f)
                                    ),
                                    startAngle = 0f,
                                    sweepAngle = 270f,
                                    useCenter = false,
                                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
                                    topLeft = androidx.compose.ui.geometry.Offset(5.dp.toPx(), 5.dp.toPx()),
                                    size = androidx.compose.ui.geometry.Size(
                                        size.width - 10.dp.toPx(),
                                        size.height - 10.dp.toPx()
                                    )
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Default.Sensors,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = activeMessage,
                            color = Color(0xFFD6D8E4),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Visual Anchor: Crisp Poster Thumbnail (when available) + Real-Time Sonar Search Orb
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (thumbUrl != null) {
                        AsyncImage(
                            model = thumbUrl,
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(width = if (compact) 48.dp else 66.dp, height = if (compact) 70.dp else 96.dp)
                                .shadow(12.dp, RoundedCornerShape(12.dp))
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(12.dp))
                        )
                        Spacer(modifier = Modifier.width(if (compact) 14.dp else 18.dp))
                    }

                    // Live Radar / Sonar Search Animation
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(if (compact) 70.dp else 92.dp)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val centerRadius = size.minDimension / 2f

                            fun drawRipple(progress: Float) {
                                val r = centerRadius * (0.58f + 0.42f * progress)
                                val alpha = (1f - progress) * 0.42f
                                drawCircle(
                                    color = accent.copy(alpha = alpha),
                                    radius = r,
                                    style = Stroke(width = 2.dp.toPx())
                                )
                            }

                            drawRipple(rippleOne)
                            drawRipple(rippleTwo)

                            rotate(radarRotation) {
                                drawArc(
                                    brush = Brush.sweepGradient(
                                        0.0f to Color.Transparent,
                                        0.45f to accent.copy(alpha = 0.25f),
                                        0.85f to accent,
                                        1.0f to Color.White.copy(alpha = 0.95f)
                                    ),
                                    startAngle = 0f,
                                    sweepAngle = 270f,
                                    useCenter = false,
                                    style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round),
                                    topLeft = androidx.compose.ui.geometry.Offset(10.dp.toPx(), 10.dp.toPx()),
                                    size = androidx.compose.ui.geometry.Size(
                                        size.width - 20.dp.toPx(),
                                        size.height - 20.dp.toPx()
                                    )
                                )
                            }
                        }

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(if (compact) 40.dp else 50.dp)
                                .background(
                                    color = Color.White.copy(alpha = 0.12f),
                                    shape = CircleShape
                                )
                                .border(0.8.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Sensors,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(if (compact) 21.dp else 26.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(if (compact) 10.dp else 16.dp))

                Text(
                    text = title,
                    color = Color.White,
                    fontSize = if (compact) 16.sp else 19.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(if (compact) 6.dp else 10.dp))

                // Live Search Status Pill (pulsing dot + elapsed counter)
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.10f),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .alpha(liveDotAlpha)
                                .background(accent, CircleShape)
                        )
                        Text(
                            text = "LIVE SEARCH · ${elapsedSeconds}s",
                            color = Color.White.copy(alpha = 0.90f),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Smoothly Animated Live Resolution Message
                AnimatedContent(
                    targetState = activeMessage,
                    transitionSpec = {
                        (fadeIn(tween(220)) + slideInVertically { it / 3 }) togetherWith
                            (fadeOut(tween(160)) + slideOutVertically { -it / 3 })
                    },
                    label = "liveConnectingStatus"
                ) { currentStatus ->
                    Text(
                        text = currentStatus,
                        color = Color(0xFFE0E2EC),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            }
        }
    }
}
