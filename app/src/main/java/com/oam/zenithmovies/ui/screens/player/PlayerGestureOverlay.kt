package com.oam.zenithmovies.ui.screens.player

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.ui.common.liquidGlassSurface
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun PlayerGestureOverlay(
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    isLocked: Boolean = false,
    isLiveTv: Boolean = false,
    onSingleTap: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onPreviousChannel: (() -> Unit)? = null,
    onNextChannel: (() -> Unit)? = null,
    onTogglePlayPause: (() -> Unit)? = null,
    onInteracted: () -> Unit = {},
    content: @Composable BoxScope.() -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context as? Activity }
    val scope = rememberCoroutineScope()

    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val maxVolume = remember(audioManager) {
        audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15
    }

    // Gesture indicator states
    var brightnessLevel by remember {
        val initial = activity?.window?.attributes?.screenBrightness ?: -1f
        mutableFloatStateOf(
            if (initial >= 0.01f) initial else {
                try {
                    val sys = Settings.System.getInt(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS,
                        128
                    )
                    (sys / 255f).coerceIn(0.01f, 1f)
                } catch (_: Exception) {
                    0.5f
                }
            }
        )
    }
    var showBrightnessHud by remember { mutableStateOf(false) }
    var brightnessDismissJob by remember { mutableStateOf<Job?>(null) }

    var volumeLevel by remember {
        val cur = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        mutableFloatStateOf((cur.toFloat() / maxVolume.toFloat()).coerceIn(0f, 1f))
    }
    var showVolumeHud by remember { mutableStateOf(false) }
    var volumeDismissJob by remember { mutableStateOf<Job?>(null) }

    // Double tap seek state
    var showSeekBadge by remember { mutableStateOf(false) }
    var isSeekForward by remember { mutableStateOf(true) }
    var accumulatedSeekSeconds by remember { mutableIntStateOf(10) }
    var seekDismissJob by remember { mutableStateOf<Job?>(null) }

    // Keep volumeLevel synced when physical volume hardware buttons are clicked
    DisposableEffect(context, audioManager, maxVolume) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent?.action == "android.media.VOLUME_CHANGED_ACTION") {
                    val currentVol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: return
                    volumeLevel = (currentVol.toFloat() / maxVolume.toFloat()).coerceIn(0f, 1f)
                }
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        try {
            context.registerReceiver(receiver, filter)
        } catch (_: Exception) {}
        onDispose {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: Exception) {}
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(isLocked, isLiveTv, onPreviousChannel, onNextChannel, onTogglePlayPause) {
                val touchSlop = viewConfiguration.touchSlop
                var lastTapTime = 0L
                var lastTapPos = Offset.Zero
                var pendingSingleTapJob: Job? = null

                coroutineScope {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (down.isConsumed) return@awaitEachGesture

                        val startPos = down.position
                        val screenWidth = size.width
                        val screenHeight = size.height
                        val isLeftHalf = startPos.x < screenWidth / 2f
                        val isLeftZone = startPos.x < screenWidth * 0.28f
                        val isRightZone = startPos.x > screenWidth * 0.72f
                        val isSafeVerticalY = startPos.y > (screenHeight * 0.08f) && startPos.y < (screenHeight * 0.88f)
                        val allowVerticalSwipe = !isLocked && (isLeftZone || isRightZone) && isSafeVerticalY
                        val swipeRange = (screenHeight * 0.75f).coerceAtLeast(300f)

                        var isDragging = false
                        var isVerticalDrag = false
                        var lastPos = startPos

                        var initialBrightness = brightnessLevel
                        var initialVolumeRatio = volumeLevel

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                break
                            }

                            val currentPos = change.position
                            val totalDx = currentPos.x - startPos.x
                            val totalDy = currentPos.y - startPos.y

                            if (!isDragging) {
                                if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx)) {
                                    isDragging = true
                                    isVerticalDrag = allowVerticalSwipe
                                    pendingSingleTapJob?.cancel()
                                    pendingSingleTapJob = null
                                    lastTapTime = 0L

                                    if (allowVerticalSwipe) {
                                        change.consume()
                                        onInteracted()
                                        if (isLeftZone) {
                                            brightnessDismissJob?.cancel()
                                            showBrightnessHud = true
                                            showVolumeHud = false
                                            initialBrightness = brightnessLevel
                                        } else {
                                            volumeDismissJob?.cancel()
                                            showVolumeHud = true
                                            showBrightnessHud = false
                                            val cur = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                                            initialVolumeRatio = (cur.toFloat() / maxVolume.toFloat()).coerceIn(0f, 1f)
                                            volumeLevel = initialVolumeRatio
                                        }
                                    }
                                } else if (abs(totalDx) > touchSlop) {
                                    isDragging = true
                                    isVerticalDrag = false
                                    pendingSingleTapJob?.cancel()
                                    pendingSingleTapJob = null
                                    lastTapTime = 0L
                                }
                            }

                            if (isDragging && isVerticalDrag) {
                                change.consume()
                                val dy = currentPos.y - lastPos.y
                                val deltaFraction = -dy / swipeRange

                                if (isLeftZone) {
                                    val newBrightness = (brightnessLevel + deltaFraction).coerceIn(0.01f, 1.0f)
                                    if ((newBrightness >= 1.0f && brightnessLevel < 1.0f) || (newBrightness <= 0.01f && brightnessLevel > 0.01f)) {
                                        ZenithHaptics.gestureBound(context)
                                    }
                                    brightnessLevel = newBrightness
                                    activity?.window?.let { window ->
                                        val lp = window.attributes
                                        lp.screenBrightness = newBrightness
                                        window.attributes = lp
                                    }
                                } else {
                                    val newVolumeRatio = (volumeLevel + deltaFraction).coerceIn(0f, 1f)
                                    if ((newVolumeRatio >= 1.0f && volumeLevel < 1.0f) || (newVolumeRatio <= 0.0f && volumeLevel > 0.0f)) {
                                        ZenithHaptics.gestureBound(context)
                                    }
                                    volumeLevel = newVolumeRatio
                                    val targetVol = (newVolumeRatio * maxVolume).roundToInt().coerceIn(0, maxVolume)
                                    audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                }
                            }
                            lastPos = currentPos
                        }

                        // Finger released or cancelled
                        if (isDragging) {
                            if (isVerticalDrag) {
                                if (isLeftZone) {
                                    brightnessDismissJob?.cancel()
                                    brightnessDismissJob = launch {
                                        delay(1200L)
                                        showBrightnessHud = false
                                    }
                                } else {
                                    volumeDismissJob?.cancel()
                                    volumeDismissJob = launch {
                                        delay(1200L)
                                        showVolumeHud = false
                                    }
                                }
                            }
                            lastTapTime = 0L
                        } else {
                            // Tap detection
                            val now = SystemClock.uptimeMillis()
                            val dist = (lastPos - lastTapPos).getDistance()

                            if (!isLocked && now - lastTapTime < 350L && dist < 120.dp.toPx()) {
                                // Double Tap!
                                pendingSingleTapJob?.cancel()
                                pendingSingleTapJob = null
                                lastTapTime = 0L

                                ZenithHaptics.doubleClick(context, isPlayer = true)
                                onInteracted()
                                if (isLiveTv) {
                                    when {
                                        lastPos.x < screenWidth * 0.32f -> onPreviousChannel?.invoke()
                                        lastPos.x > screenWidth * 0.68f -> onNextChannel?.invoke()
                                        else -> onTogglePlayPause?.invoke()
                                    }
                                } else {
                                    val forward = !isLeftHalf
                                    onSeekBy(if (forward) 10_000L else -10_000L)

                                    if (showSeekBadge && isSeekForward == forward) {
                                        accumulatedSeekSeconds += 10
                                    } else {
                                        accumulatedSeekSeconds = 10
                                        isSeekForward = forward
                                    }
                                    showSeekBadge = true
                                    seekDismissJob?.cancel()
                                    seekDismissJob = launch {
                                        delay(700L)
                                        showSeekBadge = false
                                    }
                                }
                            } else {
                                // Potential single tap
                                pendingSingleTapJob?.cancel()
                                lastTapTime = now
                                lastTapPos = lastPos
                                pendingSingleTapJob = launch {
                                    delay(260L)
                                    lastTapTime = 0L
                                    onSingleTap()
                                }
                            }
                        }
                    }
                }
            }
    ) {
        // Child player controls & overlays
        content()

        // Brightness HUD (Left side)
        AnimatedVisibility(
            visible = showBrightnessHud,
            enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.9f, animationSpec = tween(120)),
            exit = fadeOut(tween(250)) + scaleOut(targetScale = 0.9f, animationSpec = tween(250)),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 48.dp)
        ) {
            GestureIndicatorPill(
                value = brightnessLevel,
                isVolume = false,
                backdrop = backdrop
            )
        }

        // Volume HUD (Right side)
        AnimatedVisibility(
            visible = showVolumeHud,
            enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.9f, animationSpec = tween(120)),
            exit = fadeOut(tween(250)) + scaleOut(targetScale = 0.9f, animationSpec = tween(250)),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 48.dp)
        ) {
            GestureIndicatorPill(
                value = volumeLevel,
                isVolume = true,
                backdrop = backdrop
            )
        }

        // Double-Tap Seek Badge (Left or Right side)
        AnimatedVisibility(
            visible = showSeekBadge,
            enter = fadeIn(tween(100)) + scaleIn(initialScale = 0.8f, animationSpec = tween(120)),
            exit = fadeOut(tween(200)),
            modifier = Modifier
                .align(if (isSeekForward) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(
                    start = if (isSeekForward) 0.dp else 80.dp,
                    end = if (isSeekForward) 80.dp else 0.dp
                )
        ) {
            DoubleTapSeekBadge(
                isForward = isSeekForward,
                seconds = accumulatedSeekSeconds,
                backdrop = backdrop
            )
        }
    }
}

@Composable
private fun GestureIndicatorPill(
    value: Float,
    isVolume: Boolean,
    backdrop: Backdrop,
    modifier: Modifier = Modifier
) {
    val pillShape = RoundedCornerShape(24.dp)
    val activeAccent = ZenithTheme.colors.accent
    val trackFillBrush = if (isVolume) {
        Brush.verticalGradient(
            colors = listOf(lerp(activeAccent, Color.White, 0.32f), activeAccent)
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(Color(0xFFFFE57F), Color(0xFFFFB300))
        )
    }

    Box(
        modifier = modifier
            .width(60.dp)
            .liquidGlassSurface(
                backdrop = backdrop,
                shape = pillShape,
                blurRadius = 16.dp,
                refractionHeight = 11.dp,
                refractionAmount = 24.dp,
                surfaceTint = Color(0xFF14151E).copy(alpha = 0.44f),
                fallbackTint = Color(0xDD121217),
                highlightAlpha = 0.74f,
                shadowRadius = 16.dp,
                shadowAlpha = 0.48f,
                innerShadowColor = Color.White.copy(alpha = 0.16f)
            )
            .clip(pillShape)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Percentage Text
            Text(
                text = "${(value * 100).roundToInt()}%",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            // Vertical Track Bar
            Box(
                modifier = Modifier
                    .width(7.dp)
                    .height(112.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = 0.20f)),
                contentAlignment = Alignment.BottomCenter
            ) {
                val fillFraction = value.coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((112 * fillFraction).dp)
                        .background(
                            brush = trackFillBrush,
                            shape = RoundedCornerShape(4.dp)
                        )
                )
            }

            // Dynamic Icon
            val icon = if (isVolume) {
                when {
                    value <= 0.01f -> Icons.AutoMirrored.Filled.VolumeMute
                    value < 0.5f -> Icons.AutoMirrored.Filled.VolumeDown
                    else -> Icons.AutoMirrored.Filled.VolumeUp
                }
            } else {
                when {
                    value < 0.35f -> Icons.Default.BrightnessLow
                    value < 0.7f -> Icons.Default.BrightnessMedium
                    else -> Icons.Default.BrightnessHigh
                }
            }

            Icon(
                imageVector = icon,
                contentDescription = if (isVolume) "Volume" else "Brightness",
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun DoubleTapSeekBadge(
    isForward: Boolean,
    seconds: Int,
    backdrop: Backdrop,
    modifier: Modifier = Modifier
) {
    val accentPurple = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .size(90.dp)
            .liquidGlassSurface(
                backdrop = backdrop,
                shape = CircleShape,
                blurRadius = 14.dp,
                refractionHeight = 11.dp,
                refractionAmount = 24.dp,
                surfaceTint = Color(0xFF17132A).copy(alpha = 0.44f),
                fallbackTint = Color(0xDD111116),
                highlightAlpha = 0.76f,
                shadowRadius = 16.dp,
                shadowAlpha = 0.48f,
                innerShadowColor = accentPurple.copy(alpha = 0.24f)
            )
            .clip(CircleShape)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (isForward) Icons.Default.Forward10 else Icons.Default.Replay10,
                contentDescription = if (isForward) "Forward" else "Rewind",
                tint = Color.White,
                modifier = Modifier.size(34.dp)
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = if (isForward) "+${seconds}s" else "-${seconds}s",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
