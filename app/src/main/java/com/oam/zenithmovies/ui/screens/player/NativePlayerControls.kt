package com.oam.zenithmovies.ui.screens.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.data.repository.PlayerSeekbarStyle
import com.oam.zenithmovies.streaming.player.NativePlayerEngine
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
import com.oam.zenithmovies.ui.common.liquidGlassSurface
import com.oam.zenithmovies.ui.screens.livetv.ChannelLogoImage
import com.oam.zenithmovies.ui.theme.ZenithTheme
import compose.icons.TablerIcons
import compose.icons.tablericons.AspectRatio
import compose.icons.tablericons.Headphones
import compose.icons.tablericons.PlayerPause
import compose.icons.tablericons.PlayerPlay
import kotlinx.coroutines.delay
import java.util.Locale

private val GlassPillFill = Color(0xFF17171F).copy(alpha = 0.78f)

@Composable
fun NativePlayerControls(
    title: String,
    uiState: NativePlayerEngine.PlayerUiState,
    backdrop: Backdrop,
    activeServerName: String = "",
    activeQualityBadge: String = "",
    activeAudioLabel: String = "",
    serverCount: Int = 1,
    isTv: Boolean = false,
    hasNextEpisode: Boolean = false,
    isSubtitleActive: Boolean = false,
    isCasting: Boolean = false,
    castDeviceName: String? = null,
    aspectRatioLabel: String = "Fit",
    isVideoAiActive: Boolean = false,
    onBackClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onOpenCastDialog: () -> Unit = {},
    onOpenServerDialog: () -> Unit = {},
    onOpenAudioTracks: () -> Unit,
    onOpenSubtitleTracks: () -> Unit,
    onOpenEpisodes: () -> Unit = {},
    onOpenSpeedDialog: () -> Unit = {},
    onOpenVideoEnhanceDialog: () -> Unit = {},
    onNextEpisode: () -> Unit = {},
    onToggleAspectRatio: () -> Unit = {},
    onEnterPip: () -> Unit = {},
    isLandscape: Boolean = true,
    isInlinePortrait: Boolean = false,
    applyStatusBarInsetForInline: Boolean = false,
    showFullscreenToggle: Boolean = false,
    showPipButton: Boolean = true,
    isLiveTv: Boolean = false,
    liveChannelCategory: String = "",
    liveChannelLogoUrl: String? = null,
    liveChannelCount: Int = 0,
    isMuted: Boolean = false,
    isLocked: Boolean = false,
    isChannelDrawerVisible: Boolean = false,
    onToggleLock: () -> Unit = {},
    onToggleMute: () -> Unit = {},
    onReloadLiveStream: () -> Unit = {},
    onPreviousChannel: () -> Unit = {},
    onNextChannel: () -> Unit = {},
    onToggleChannelDrawer: () -> Unit = {},
    channelDrawerContent: (@Composable () -> Unit)? = null,
    onToggleFullscreen: (() -> Unit)? = null,
    onOpenExternalPlayer: (() -> Unit)? = null,
    showXRayPill: Boolean = false,
    isXRayOpen: Boolean = false,
    onToggleXRay: () -> Unit = {},
    isWatchTogetherActive: Boolean = false,
    watchTogetherBadgeText: String = "",
    watchTogetherUnreadCount: Int = 0,
    showWatchTogetherButton: Boolean = true,
    onOpenWatchTogether: () -> Unit = {},
    onRetry: () -> Unit = {},
    onControlsVisibilityChanged: ((Boolean) -> Unit)? = null
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val playerAccent = zenithColors.accent
    val playerAccentLight = remember(playerAccent) { lerp(playerAccent, Color.White, 0.72f) }
    val playerAccentPillTint = remember(playerAccent) { lerp(playerAccent, Color(0xFF14141C), 0.72f) }
    val appearanceManager = remember(context) { AppearancePreferencesManager.getInstance(context) }
    val appearanceConfig by appearanceManager.configFlow.collectAsState()
    var controlsVisible by remember { mutableStateOf(true) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderPosition by remember { mutableFloatStateOf(0f) }
    var lastInteractionTime by remember { mutableLongStateOf(0L) }

    LaunchedEffect(controlsVisible) {
        onControlsVisibilityChanged?.invoke(controlsVisible)
    }

    // Auto-hide controls after 4 seconds of inactivity
    LaunchedEffect(controlsVisible, uiState.isPlaying, isDraggingSlider, isChannelDrawerVisible, isLocked, lastInteractionTime) {
        if (controlsVisible && !isDraggingSlider && !isChannelDrawerVisible && (uiState.isPlaying || isLocked)) {
            delay(4000)
            controlsVisible = false
        }
    }

    val resolvedAudioText = remember(uiState.audioTracks, uiState.selectedAudioTrackIndex, activeAudioLabel) {
        val selectedTrack = uiState.audioTracks.firstOrNull { it.isSelected }
            ?: uiState.audioTracks.getOrNull(uiState.selectedAudioTrackIndex)
        val raw = selectedTrack?.label?.takeIf { it.isNotBlank() && !it.equals("und", true) }
            ?: activeAudioLabel.takeIf { it.isNotBlank() && !it.equals("Original", true) }
            ?: "Original"
        raw.trim()
    }

    val resolvedQualityText = remember(
        uiState.videoQualities,
        uiState.selectedQualityIndex,
        uiState.activeVideoWidth,
        uiState.activeVideoHeight,
        activeQualityBadge
    ) {
        resolvePlayerQualityPill(uiState, activeQualityBadge)
    }

    PlayerGestureOverlay(
        backdrop = backdrop,
        modifier = Modifier.fillMaxSize(),
        isLocked = isLocked,
        isLiveTv = isLiveTv,
        onSingleTap = {
            controlsVisible = !controlsVisible
            lastInteractionTime = System.currentTimeMillis()
        },
        onSeekBy = onSeekBy,
        onPreviousChannel = onPreviousChannel,
        onNextChannel = onNextChannel,
        onTogglePlayPause = onTogglePlayPause,
        onInteracted = {
            lastInteractionTime = System.currentTimeMillis()
        }
    ) {
        val showMinimalPortrait = !isLandscape
        // Standalone cinema orbital prism buffering animation when controls are hidden
        AnimatedVisibility(
            visible = uiState.isBuffering && (!controlsVisible || isLocked),
            enter = fadeIn(animationSpec = spring(stiffness = 450f)) + scaleIn(initialScale = 0.86f),
            exit = fadeOut(animationSpec = spring(stiffness = 500f)) + scaleOut(targetScale = 0.92f),
            modifier = Modifier.align(Alignment.Center)
        ) {
            ZenithBufferingIndicator(
                accentColor = playerAccent,
                size = if (isInlinePortrait) 52.dp else 78.dp,
                compact = false
            )
        }

        // Screen Locked Pill (shown when locked & tapped)
        AnimatedVisibility(
            visible = isLocked && controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 28.dp)
        ) {
            LiquidGlassPillButton(
                backdrop = backdrop,
                onClick = {
                    ZenithHaptics.click(context, isPlayer = true)
                    onToggleLock()
                    controlsVisible = true
                    lastInteractionTime = System.currentTimeMillis()
                },
                shape = RoundedCornerShape(24.dp),
                isPrimaryGlass = true,
                surfaceTint = Color(0xFF14131E).copy(alpha = 0.65f),
                fallbackTint = Color(0xDD14131E),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Unlock Controls",
                        tint = playerAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Screen Locked • Tap to Unlock",
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible && !isLocked && !isXRayOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            val isCompactLayout = isInlinePortrait || !isLandscape
            val topIconBtnSize = if (isCompactLayout) 36.dp else 44.dp
            val topIconSize = if (isCompactLayout) 20.dp else 22.dp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.78f),
                            0.28f to Color.Black.copy(alpha = 0.20f),
                            0.68f to Color.Black.copy(alpha = 0.22f),
                            1.0f to Color.Black.copy(alpha = 0.86f)
                        )
                    )
                    .then(
                        when {
                            isInlinePortrait && applyStatusBarInsetForInline -> Modifier.statusBarsPadding()
                            isInlinePortrait -> Modifier
                            !isLandscape -> Modifier.statusBarsPadding().navigationBarsPadding()
                            else -> Modifier.displayCutoutPadding()
                        }
                    )
            ) {
                // 1. TOP ACTION BAR
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(
                            start = if (isInlinePortrait) 8.dp else 20.dp,
                            end = if (isInlinePortrait) 12.dp else 20.dp,
                            top = if (isInlinePortrait) 4.dp else 18.dp,
                            bottom = if (isInlinePortrait) 2.dp else 10.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            ZenithHaptics.click(context, isPlayer = true)
                            onBackClick()
                        },
                        modifier = Modifier.size(if (isInlinePortrait) 34.dp else 40.dp)
                    ) {
                        Icon(
                            imageVector = if (isInlinePortrait) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = if (isInlinePortrait) "Close Player" else "Back",
                            tint = Color.White,
                            modifier = Modifier.size(if (isInlinePortrait) 20.dp else 24.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(if (isInlinePortrait) 4.dp else 10.dp))

                    if (isLiveTv && !liveChannelLogoUrl.isNullOrBlank()) {
                        ChannelLogoImage(
                            logoUrl = liveChannelLogoUrl,
                            contentDescription = title,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.12f)),
                            placeholderColor = Color.Transparent,
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }

                    // Title (Minimal single line in Portrait; Title + Metadata Row in Landscape)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = if (isInlinePortrait) 14.sp else 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (!showMinimalPortrait) {
                            Spacer(modifier = Modifier.height(3.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                if (isLiveTv) {
                                    Text(
                                        text = if (liveChannelCategory.isNotBlank()) "LIVE • $liveChannelCategory" else "LIVE",
                                        color = playerAccent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                } else {
                                    Text(
                                        text = resolvedAudioText,
                                        color = Color(0xFFC5BFD9),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }

                                if (resolvedQualityText.isNotBlank()) {
                                    Text(
                                        text = "•",
                                        color = Color(0xFF7D7790),
                                        fontSize = 12.sp
                                    )

                                    // Clickable Liquid Glass quality pill opening Server & Quality switcher
                                    LiquidGlassPillButton(
                                        backdrop = backdrop,
                                        onClick = {
                                            ZenithHaptics.tick(context)
                                            lastInteractionTime = System.currentTimeMillis()
                                            onOpenServerDialog()
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        isPrimaryGlass = true,
                                        surfaceTint = playerAccentPillTint.copy(alpha = 0.56f),
                                        fallbackTint = playerAccentPillTint.copy(alpha = 0.88f),
                                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = resolvedQualityText,
                                            color = playerAccentLight,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }

                                if (isLiveTv && resolvedAudioText != "Original") {
                                    Text(
                                        text = "•",
                                        color = Color(0xFF7D7790),
                                        fontSize = 12.sp
                                    )
                                    Text(
                                        text = resolvedAudioText,
                                        color = Color(0xFFC5BFD9),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1
                                    )
                                } else if (!isLiveTv && uiState.durationMs > 0L) {
                                    Text(
                                        text = "•",
                                        color = Color(0xFF7D7790),
                                        fontSize = 12.sp
                                    )
                                    val mins = (uiState.durationMs / 60_000L).coerceAtLeast(1L)
                                    Text(
                                        text = "$mins min",
                                        color = Color(0xFFC5BFD9),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }

                                if (isCasting && !castDeviceName.isNullOrBlank()) {
                                    Text(
                                        text = "•",
                                        color = Color(0xFF7D7790),
                                        fontSize = 12.sp
                                    )
                                    Text(
                                        text = "Casting: $castDeviceName",
                                        color = playerAccent,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Portrait active Watch Together mini-pill (only shown when a Watch Party is active)
                    if (showMinimalPortrait && isWatchTogetherActive && showWatchTogetherButton) {
                        Spacer(modifier = Modifier.width(6.dp))
                        LiquidGlassPillButton(
                            backdrop = backdrop,
                            onClick = {
                                ZenithHaptics.click(context, isPlayer = true)
                                lastInteractionTime = System.currentTimeMillis()
                                onOpenWatchTogether()
                            },
                            shape = RoundedCornerShape(14.dp),
                            isPrimaryGlass = true,
                            surfaceTint = playerAccentPillTint.copy(alpha = 0.62f),
                            fallbackTint = playerAccentPillTint.copy(alpha = 0.90f),
                            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Groups,
                                    contentDescription = "Watch Together",
                                    tint = Color(0xFF34D399),
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (watchTogetherUnreadCount > 0) {
                                        "$watchTogetherBadgeText • $watchTogetherUnreadCount"
                                    } else {
                                        watchTogetherBadgeText.ifBlank { "Party" }
                                    },
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // Top Right Icons: Visible ONLY in Landscape mode (Portrait keeps only [X] + Movie Name)
                    if (!showMinimalPortrait) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            // Cast
                            IconButton(
                                onClick = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    lastInteractionTime = System.currentTimeMillis()
                                    onOpenCastDialog()
                                },
                                modifier = Modifier.size(topIconBtnSize)
                            ) {
                                Icon(
                                    imageVector = if (isCasting) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                                    contentDescription = "Cast",
                                    tint = if (isCasting) playerAccent else Color.White,
                                    modifier = Modifier.size(topIconSize)
                                )
                            }

                            // Reload Live Stream (Live TV mode)
                            if (isLiveTv) {
                                IconButton(
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        lastInteractionTime = System.currentTimeMillis()
                                        onReloadLiveStream()
                                    },
                                    modifier = Modifier.size(topIconBtnSize)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = "Reload Stream",
                                        tint = Color.White,
                                        modifier = Modifier.size(topIconSize)
                                    )
                                }
                            }

                            // Subtitles (VOD, or Live TV when closed captions exist)
                            if (!isLiveTv || uiState.subtitleTracks.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        lastInteractionTime = System.currentTimeMillis()
                                        onOpenSubtitleTracks()
                                    },
                                    modifier = Modifier.size(topIconBtnSize)
                                ) {
                                    Icon(
                                        imageVector = if (isSubtitleActive) Icons.Rounded.Subtitles else Icons.Outlined.Subtitles,
                                        contentDescription = "Subtitles",
                                        tint = if (isSubtitleActive) playerAccent else Color.White,
                                        modifier = Modifier.size(topIconSize)
                                    )
                                }
                            }

                            // Audio Language
                            IconButton(
                                onClick = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    lastInteractionTime = System.currentTimeMillis()
                                    onOpenAudioTracks()
                                },
                                modifier = Modifier.size(topIconBtnSize)
                            ) {
                                Icon(
                                    imageVector = TablerIcons.Headphones,
                                    contentDescription = "Audio Language",
                                    tint = Color.White,
                                    modifier = Modifier.size(topIconSize)
                                )
                            }

                            // Resize / Aspect Ratio
                            IconButton(
                                onClick = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    lastInteractionTime = System.currentTimeMillis()
                                    onToggleAspectRatio()
                                },
                                modifier = Modifier.size(topIconBtnSize)
                            ) {
                                Icon(
                                    imageVector = TablerIcons.AspectRatio,
                                    contentDescription = "Resize ($aspectRatioLabel)",
                                    tint = if (aspectRatioLabel != "Fit") playerAccent else Color.White,
                                    modifier = Modifier.size(topIconSize)
                                )
                            }

                            // Screen Lock (Live TV / Zenith ExoPlayer)
                            if (isLiveTv) {
                                IconButton(
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        lastInteractionTime = System.currentTimeMillis()
                                        onToggleLock()
                                    },
                                    modifier = Modifier.size(topIconBtnSize)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LockOpen,
                                        contentDescription = "Lock Screen",
                                        tint = Color.White,
                                        modifier = Modifier.size(topIconSize)
                                    )
                                }
                            }

                            // Picture-in-Picture (Activity mode only)
                            if (showPipButton) {
                                IconButton(
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        lastInteractionTime = System.currentTimeMillis()
                                        onEnterPip()
                                    },
                                    modifier = Modifier.size(topIconBtnSize)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PictureInPictureAlt,
                                        contentDescription = "Picture-in-Picture",
                                        tint = Color.White,
                                        modifier = Modifier.size(topIconSize)
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. CENTER PLAYBACK CONTROLS (-10s / Prev Channel | Glowing Glass Play/Pause | +10s / Next Channel)
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(if (isInlinePortrait) 20.dp else 32.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Rewind 10s / Previous Channel
                    LiquidGlassIconButton(
                        icon = if (isLiveTv) Icons.Rounded.SkipPrevious else Icons.Rounded.Replay10,
                        contentDescription = if (isLiveTv) "Previous Channel" else "Rewind 10s",
                        backdrop = backdrop,
                        onClick = {
                            ZenithHaptics.click(context, isPlayer = true)
                            lastInteractionTime = System.currentTimeMillis()
                            if (isLiveTv) onPreviousChannel() else onSeekBy(-10_000L)
                        },
                        size = if (isInlinePortrait) 40.dp else 54.dp,
                        iconSize = if (isInlinePortrait) 21.dp else 28.dp,
                        surfaceTint = Color(0xFF14131E).copy(alpha = 0.42f),
                        fallbackTint = Color(0xFF14131E).copy(alpha = 0.82f)
                    )

                    // Center Glowing Accent Liquid Glass Play / Pause
                    PlayerCenterPlayGlassButton(
                        isPlaying = uiState.isPlaying,
                        isBuffering = uiState.isBuffering,
                        accentColor = playerAccent,
                        backdrop = backdrop,
                        compact = isInlinePortrait,
                        onClick = {
                            ZenithHaptics.click(context, isPlayer = true)
                            lastInteractionTime = System.currentTimeMillis()
                            onTogglePlayPause()
                        }
                    )

                    // Forward 10s / Next Channel
                    LiquidGlassIconButton(
                        icon = if (isLiveTv) Icons.Rounded.SkipNext else Icons.Rounded.Forward10,
                        contentDescription = if (isLiveTv) "Next Channel" else "Forward 10s",
                        backdrop = backdrop,
                        onClick = {
                            ZenithHaptics.click(context, isPlayer = true)
                            lastInteractionTime = System.currentTimeMillis()
                            if (isLiveTv) onNextChannel() else onSeekBy(10_000L)
                        },
                        size = if (isInlinePortrait) 40.dp else 54.dp,
                        iconSize = if (isInlinePortrait) 21.dp else 28.dp,
                        surfaceTint = Color(0xFF14131E).copy(alpha = 0.42f),
                        fallbackTint = Color(0xFF14131E).copy(alpha = 0.82f)
                    )
                }

                // 3. BOTTOM TIMELINE / LIVE BROADCAST BAR + LANDSCAPE ACTION PILLS
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(
                            horizontal = if (isInlinePortrait) 10.dp else 20.dp,
                            vertical = if (isInlinePortrait) 6.dp else 10.dp
                        )
                ) {
                    if (isLiveTv) {
                        if (channelDrawerContent != null && isChannelDrawerVisible) {
                            channelDrawerContent()
                            Spacer(modifier = Modifier.height(10.dp))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    modifier = Modifier.padding(end = 2.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(playerAccent)
                                    )
                                    Text(
                                        text = if (showMinimalPortrait) "LIVE" else "LIVE BROADCAST",
                                        color = Color.White,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.8.sp
                                    )
                                }

                                if (liveChannelCount > 0) {
                                    GlassControlPill(
                                        icon = Icons.Rounded.Tv,
                                        text = "Channels ($liveChannelCount)",
                                        isAccent = isChannelDrawerVisible,
                                        compact = showMinimalPortrait,
                                        backdrop = backdrop,
                                        onClick = {
                                            ZenithHaptics.click(context, isPlayer = true)
                                            lastInteractionTime = System.currentTimeMillis()
                                            onToggleChannelDrawer()
                                        }
                                    )
                                }

                                if (!showMinimalPortrait) {
                                    val speedChanged = kotlin.math.abs(uiState.playbackSpeed - 1.0f) > 0.01f
                                    GlassControlPill(
                                        icon = Icons.Rounded.Speed,
                                        text = "Speed (${formatSpeedLabel(uiState.playbackSpeed)})",
                                        isAccent = speedChanged,
                                        compact = false,
                                        backdrop = backdrop,
                                        onClick = {
                                            ZenithHaptics.click(context, isPlayer = true)
                                            lastInteractionTime = System.currentTimeMillis()
                                            onOpenSpeedDialog()
                                        }
                                    )

                                    GlassControlPill(
                                        icon = Icons.Rounded.AutoAwesome,
                                        text = "AI Enhance",
                                        isAccent = isVideoAiActive,
                                        compact = false,
                                        backdrop = backdrop,
                                        onClick = {
                                            ZenithHaptics.click(context, isPlayer = true)
                                            lastInteractionTime = System.currentTimeMillis()
                                            onOpenVideoEnhanceDialog()
                                        }
                                    )

                                    if (onOpenExternalPlayer != null) {
                                        GlassControlPill(
                                            icon = Icons.AutoMirrored.Filled.OpenInNew,
                                            text = "External Player",
                                            isAccent = false,
                                            compact = false,
                                            backdrop = backdrop,
                                            onClick = {
                                                ZenithHaptics.click(context, isPlayer = true)
                                                lastInteractionTime = System.currentTimeMillis()
                                                onOpenExternalPlayer()
                                            }
                                        )
                                    }
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        lastInteractionTime = System.currentTimeMillis()
                                        onToggleMute()
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                        contentDescription = if (isMuted) "Unmute" else "Mute",
                                        tint = if (isMuted) playerAccent else Color.White,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }

                                if (showFullscreenToggle && onToggleFullscreen != null) {
                                    IconButton(
                                        onClick = {
                                            ZenithHaptics.click(context, isPlayer = true)
                                            lastInteractionTime = System.currentTimeMillis()
                                            onToggleFullscreen()
                                        },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isLandscape) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                            contentDescription = if (isLandscape) "Exit Landscape" else "Enter Landscape",
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        val duration = uiState.durationMs.coerceAtLeast(1L).toFloat()
                        val currentPos = if (isDraggingSlider) {
                            sliderPosition
                        } else {
                            uiState.currentPositionMs.toFloat()
                        }.coerceIn(0f, duration)

                        val currentText = formatDuration(currentPos.toLong())
                        val totalText = formatDuration(uiState.durationMs)
                        val progressFraction = (currentPos / duration).coerceIn(0f, 1f)
                        val bufferedFraction = (uiState.bufferedPercentage / 100f).coerceIn(0f, 1f)

                        // Single-line Timeline Row: [05:20] ----(thumb)---- [43:14] [Fullscreen/Landscape Toggle]
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = currentText,
                                color = Color.White,
                                fontSize = if (isInlinePortrait) 11.5.sp else 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )

                            Spacer(modifier = Modifier.width(if (isInlinePortrait) 8.dp else 12.dp))

                            SleekPlayerSeekbar(
                                style = appearanceConfig.seekbarStyle,
                                progressFraction = progressFraction,
                                bufferedFraction = bufferedFraction,
                                isDragging = isDraggingSlider,
                                onDragStart = { fraction ->
                                    isDraggingSlider = true
                                    sliderPosition = fraction * duration
                                    lastInteractionTime = System.currentTimeMillis()
                                },
                                onDragUpdate = { fraction ->
                                    isDraggingSlider = true
                                    sliderPosition = fraction * duration
                                    lastInteractionTime = System.currentTimeMillis()
                                },
                                onDragEnd = { fraction ->
                                    val targetMs = (fraction * duration).toLong()
                                    sliderPosition = targetMs.toFloat()
                                    isDraggingSlider = false
                                    lastInteractionTime = System.currentTimeMillis()
                                    ZenithHaptics.tick(context, isNav = false)
                                    onSeekTo(targetMs)
                                },
                                modifier = Modifier.weight(1f)
                            )

                            Spacer(modifier = Modifier.width(if (isInlinePortrait) 8.dp else 12.dp))

                            Text(
                                text = totalText,
                                color = Color(0xFFC8C8D6),
                                fontSize = if (isInlinePortrait) 11.5.sp else 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )

                            if (showFullscreenToggle && onToggleFullscreen != null) {
                                Spacer(modifier = Modifier.width(4.dp))
                                IconButton(
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        lastInteractionTime = System.currentTimeMillis()
                                        onToggleFullscreen()
                                    },
                                    modifier = Modifier.size(if (isInlinePortrait) 32.dp else 36.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isLandscape) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                        contentDescription = if (isLandscape) "Exit Landscape" else "Enter Landscape",
                                        tint = Color.White,
                                        modifier = Modifier.size(if (isInlinePortrait) 21.dp else 23.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Bottom Action Pills Row for VOD — Shown ONLY in Landscape mode (Live TV has unified bottom row)
                    if (!showMinimalPortrait && !isLiveTv) {
                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (isTv) {
                                GlassControlPill(
                                    icon = Icons.Rounded.Layers,
                                    text = "Episodes",
                                    isAccent = false,
                                    compact = false,
                                    backdrop = backdrop,
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        lastInteractionTime = System.currentTimeMillis()
                                        onOpenEpisodes()
                                    }
                                )
                            }

                            val speedChanged = kotlin.math.abs(uiState.playbackSpeed - 1.0f) > 0.01f
                            GlassControlPill(
                                icon = Icons.Rounded.Speed,
                                text = "Speed (${formatSpeedLabel(uiState.playbackSpeed)})",
                                isAccent = speedChanged,
                                compact = false,
                                backdrop = backdrop,
                                onClick = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    lastInteractionTime = System.currentTimeMillis()
                                    onOpenSpeedDialog()
                                }
                            )

                            GlassControlPill(
                                icon = Icons.Rounded.AutoAwesome,
                                text = "AI Enhance",
                                isAccent = isVideoAiActive,
                                compact = false,
                                backdrop = backdrop,
                                onClick = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    lastInteractionTime = System.currentTimeMillis()
                                    onOpenVideoEnhanceDialog()
                                }
                            )

                            if (showXRayPill) {
                                GlassControlPill(
                                    icon = Icons.Rounded.Insights,
                                    text = "X-Ray",
                                    isAccent = isXRayOpen,
                                    compact = false,
                                    backdrop = backdrop,
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        lastInteractionTime = System.currentTimeMillis()
                                        onToggleXRay()
                                    }
                                )
                            }

                            if (showWatchTogetherButton) {
                                val partyLabel = when {
                                    isWatchTogetherActive && watchTogetherUnreadCount > 0 ->
                                        "Party • $watchTogetherBadgeText ($watchTogetherUnreadCount)"
                                    isWatchTogetherActive ->
                                        "Party • $watchTogetherBadgeText"
                                    else -> "Watch Together"
                                }
                                GlassControlPill(
                                    icon = Icons.Rounded.Groups,
                                    text = partyLabel,
                                    isAccent = isWatchTogetherActive,
                                    compact = false,
                                    backdrop = backdrop,
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        lastInteractionTime = System.currentTimeMillis()
                                        onOpenWatchTogether()
                                    }
                                )
                            }

                            if (isTv && hasNextEpisode) {
                                GlassControlPill(
                                    icon = Icons.Rounded.SkipNext,
                                    text = "Next Episode",
                                    isAccent = true,
                                    compact = false,
                                    backdrop = backdrop,
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        lastInteractionTime = System.currentTimeMillis()
                                        onNextEpisode()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Error Card Overlay when playback fails
        if (uiState.errorMessage != null) {
            val errorInfo = uiState.errorInfo
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.88f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {},
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF161620)),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier
                        .padding(if (isInlinePortrait) 12.dp else 24.dp)
                        .widthIn(max = 480.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .then(if (isInlinePortrait) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                            .padding(if (isInlinePortrait) 16.dp else 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .background(Color(0xFFE53935).copy(alpha = 0.15f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = "Error",
                                tint = Color(0xFFEF5350),
                                modifier = Modifier.size(32.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Text(
                            text = errorInfo?.title ?: "Playback Unavailable",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )

                        val codeLabel = errorInfo?.codeLabel
                        if (!codeLabel.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFFE53935).copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = codeLabel,
                                    color = Color(0xFFFFB4AB),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = errorInfo?.summary ?: uiState.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFB0B0C0),
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(20.dp))

                        if (onOpenExternalPlayer != null) {
                            Button(
                                onClick = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    onOpenExternalPlayer()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = playerAccent,
                                    contentColor = zenithColors.onAccent
                                ),
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Play in External Player (VLC / MX)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                        }

                        if (serverCount > 1) {
                            OutlinedButton(
                                onClick = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    onOpenServerDialog()
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                border = BorderStroke(1.dp, Color(0xFF5A5A70)),
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Dns,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Switch Server ($serverCount Available)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    onRetry()
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                border = BorderStroke(1.dp, Color(0xFF4A4A5A)),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Retry", fontSize = 13.sp)
                            }

                            if (isLiveTv && liveChannelCount > 1) {
                                OutlinedButton(
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        onNextChannel()
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                    border = BorderStroke(1.dp, Color(0xFF4A4A5A)),
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SkipNext,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Next", fontSize = 13.sp)
                                }
                            }

                            val reportText = errorInfo?.copyReportText?.takeIf { it.isNotBlank() } ?: uiState.errorMessage
                            OutlinedButton(
                                onClick = {
                                    ZenithHaptics.tick(context)
                                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Playback Error", reportText))
                                    com.oam.zenithmovies.ui.common.ZenithToastManager.show(context, "Error details copied")
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFD4D4DC)),
                                border = BorderStroke(1.dp, Color(0xFF4A4A5A)),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy Details", fontSize = 13.sp)
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        TextButton(
                            onClick = {
                                ZenithHaptics.click(context, isPlayer = true)
                                onBackClick()
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFF9090A0))
                        ) {
                            Text("Go Back", fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SleekPlayerSeekbar(
    style: PlayerSeekbarStyle,
    progressFraction: Float,
    bufferedFraction: Float,
    isDragging: Boolean,
    onDragStart: (Float) -> Unit,
    onDragUpdate: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeFraction by remember { mutableFloatStateOf(progressFraction) }
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDragUpdate by rememberUpdatedState(onDragUpdate)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)

    LaunchedEffect(progressFraction, isDragging) {
        if (!isDragging) {
            activeFraction = progressFraction
        }
    }

    Box(
        modifier = modifier
            .height(34.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val totalW = size.width.coerceAtLeast(1).toFloat()
                    var latestFrac = (down.position.x / totalW).coerceIn(0f, 1f)
                    activeFraction = latestFrac
                    currentOnDragStart(latestFrac)

                    var pointerDown = true
                    while (pointerDown) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            pointerDown = false
                        } else {
                            change.consume()
                            val liveW = size.width.coerceAtLeast(1).toFloat()
                            latestFrac = (change.position.x / liveW).coerceIn(0f, 1f)
                            activeFraction = latestFrac
                            currentOnDragUpdate(latestFrac)
                        }
                    }
                    currentOnDragEnd(latestFrac)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val displayFraction = if (isDragging) activeFraction else progressFraction
        PlayerSeekbarCanvas(
            style = style,
            progressFraction = displayFraction,
            bufferedFraction = bufferedFraction,
            isDragging = isDragging
        )
    }
}

@Composable
private fun PlayerCenterPlayGlassButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    accentColor: Color,
    backdrop: Backdrop,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val accentSoftHighlight = remember(accentColor) { lerp(accentColor, Color.White, 0.45f) }
    val accentDeepSurface = remember(accentColor) { lerp(accentColor, Color(0xFF101018), 0.78f) }
    val accentBorderEnd = remember(accentColor) { lerp(accentColor, Color.White, 0.25f) }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 480f),
        label = "CenterPlayGlassScale"
    )
    val outerSize = if (compact) 60.dp else 80.dp
    val buttonSize = if (compact) 50.dp else 68.dp

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(outerSize)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
    ) {
        // Subtle outer glow
        Box(
            modifier = Modifier
                .size(outerSize)
                .background(
                    Brush.radialGradient(
                        listOf(
                            accentColor.copy(alpha = 0.30f),
                            Color.Transparent
                        )
                    ),
                    CircleShape
                )
        )

        Box(
            modifier = Modifier
                .size(buttonSize)
                .liquidGlassSurface(
                    backdrop = backdrop,
                    shape = CircleShape,
                    blurRadius = 14.dp,
                    refractionHeight = 11.dp,
                    refractionAmount = 24.dp,
                    surfaceTint = accentDeepSurface.copy(alpha = 0.48f),
                    fallbackTint = accentDeepSurface.copy(alpha = 0.86f),
                    highlightAlpha = 0.82f,
                    shadowRadius = 18.dp,
                    shadowAlpha = 0.50f,
                    innerShadowColor = accentSoftHighlight.copy(alpha = 0.26f)
                )
                .border(
                    width = 1.6.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            accentSoftHighlight.copy(alpha = 0.84f),
                            accentColor.copy(alpha = 0.72f),
                            accentBorderEnd.copy(alpha = 0.78f)
                        )
                    ),
                    shape = CircleShape
                )
                .clip(CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isBuffering) {
                ZenithBufferingIndicator(
                    accentColor = Color.White,
                    size = 38.dp,
                    compact = true
                )
            } else {
                Icon(
                    imageVector = if (isPlaying) TablerIcons.PlayerPause else TablerIcons.PlayerPlay,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}

@Composable
private fun GlassControlPill(
    icon: ImageVector,
    text: String,
    isAccent: Boolean,
    compact: Boolean = false,
    backdrop: Backdrop,
    onClick: () -> Unit
) {
    val activeAccent = ZenithTheme.colors.accent
    val tintedSurface = remember(activeAccent) { lerp(activeAccent, Color(0xFF14151E), 0.72f) }
    LiquidGlassPillButton(
        backdrop = backdrop,
        onClick = onClick,
        shape = CircleShape,
        isPrimaryGlass = isAccent,
        surfaceTint = if (isAccent) {
            tintedSurface.copy(alpha = 0.58f)
        } else {
            Color(0xFF14151E).copy(alpha = 0.44f)
        },
        fallbackTint = if (isAccent) tintedSurface.copy(alpha = 0.88f) else GlassPillFill,
        contentPadding = PaddingValues(
            horizontal = if (compact) 9.dp else 11.dp,
            vertical = if (compact) 4.dp else 5.dp
        )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(if (compact) 12.5.dp else 13.5.dp)
        )
        Spacer(modifier = Modifier.width(if (compact) 4.dp else 5.dp))
        Text(
            text = text,
            color = Color.White,
            fontSize = if (compact) 10.5.sp else 11.sp,
            lineHeight = 14.sp,
            fontWeight = if (isAccent) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

internal fun resolvePlayerQualityPill(
    uiState: NativePlayerEngine.PlayerUiState,
    activeQualityBadge: String
): String {
    val selectedQuality = if (uiState.selectedQualityIndex >= 0) {
        uiState.videoQualities.firstOrNull { it.index == uiState.selectedQualityIndex }
    } else {
        uiState.videoQualities.firstOrNull { it.isSelected && it.index >= 0 }
    }
    val liveDetectedLabel = NativePlayerEngine.formatStandardResolutionLabel(
        width = uiState.activeVideoWidth,
        height = uiState.activeVideoHeight
    )
    val rawQualityLabel = selectedQuality?.label
        ?.takeIf { it.isNotBlank() && !it.equals("Auto (Adaptive)", true) }
        ?: liveDetectedLabel?.takeIf { it.isNotBlank() }
        ?: activeQualityBadge
    return formatQualityPill(rawQualityLabel)
}

internal fun formatQualityPill(raw: String): String {
    val clean = raw.trim()
    if (clean.isBlank()) return ""
    return when {
        clean.equals("Auto (Adaptive)", true) || clean.equals("Auto", true) -> "Auto"
        clean.contains("2160", true) || clean.contains("4K", true) -> "4K UHD"
        clean.contains("1080", true) -> "1080p FHD"
        clean.contains("720", true) -> "720p HD"
        clean.contains("480", true) -> "480p SD"
        clean.contains("360", true) -> "360p"
        else -> clean
    }
}

internal fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val seconds = totalSeconds % 60
    val minutes = (totalSeconds / 60) % 60
    val hours = totalSeconds / 3600

    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
