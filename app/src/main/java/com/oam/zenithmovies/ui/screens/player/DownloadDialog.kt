package com.oam.zenithmovies.ui.screens.player

import com.oam.zenithmovies.ui.common.ZenithToastManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.streaming.download.DownloadManagerHelper
import com.oam.zenithmovies.streaming.download.DownloadQualityOption
import com.oam.zenithmovies.streaming.download.DownloadTracker
import com.oam.zenithmovies.streaming.download.ProbedHlsAudioTrack
import com.oam.zenithmovies.streaming.download.ProbedHlsMasterResult
import com.oam.zenithmovies.streaming.download.StreamSizeProber
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.player.NativePlayerEngine
import com.oam.zenithmovies.ui.common.LiquidGlassCircleBadge
import com.oam.zenithmovies.ui.common.LiquidGlassDarkCanvas
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
import com.oam.zenithmovies.ui.common.liquidGlassSurface
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import kotlinx.coroutines.launch

private val DialogCardShape = RoundedCornerShape(26.dp)
private val OptionCardShape = RoundedCornerShape(16.dp)

/**
 * Liquid Glass Download Modal presenting stream sources, video quality renditions,
 * clean single-line multi-language audio badges, file size estimations, and in-app / external
 * downloader actions.
 *
 * When [backdrop] is provided from the host screen, renders in-tree so posters and details
 * directly behind the modal blur and optically refract with iOS 26 Liquid Glass.
 */
@Composable
fun DownloadDialog(
    movieTitle: String,
    stream: StreamItem? = null,
    durationMs: Long,
    detectedQualities: List<NativePlayerEngine.VideoQualityInfo> = emptyList(),
    allStreams: List<StreamItem> = emptyList(),
    isLoading: Boolean = false,
    isUnreleased: Boolean = false,
    releaseDateLabel: String? = null,
    backdrop: LayerBackdrop? = null,
    onDismiss: () -> Unit
) {
    if (backdrop != null) {
        BackHandler(enabled = true, onBack = onDismiss)

        val enterAlpha = remember { Animatable(0f) }
        val enterScale = remember { Animatable(0.93f) }
        LaunchedEffect(Unit) {
            launch {
                enterAlpha.animateTo(1f, animationSpec = tween(durationMillis = 220))
            }
            launch {
                enterScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f * enterAlpha.value))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .statusBarsPadding()
                .padding(
                    top = 12.dp,
                    bottom = floatingBottomBarClearance() * 0.72f
                ),
            contentAlignment = Alignment.Center
        ) {
            DownloadDialogCard(
                movieTitle = movieTitle,
                stream = stream,
                durationMs = durationMs,
                detectedQualities = detectedQualities,
                allStreams = allStreams,
                isLoading = isLoading,
                isUnreleased = isUnreleased,
                releaseDateLabel = releaseDateLabel,
                outerBackdrop = backdrop,
                onDismiss = onDismiss,
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 480.dp)
                    .wrapContentHeight()
                    .graphicsLayer {
                        alpha = enterAlpha.value
                        scaleX = enterScale.value
                        scaleY = enterScale.value
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            )
        }
    } else {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            LiquidGlassDarkCanvas(
                color = Color(0xFF0E0F16),
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 480.dp)
                    .wrapContentHeight()
                    .clip(DialogCardShape)
            ) { fallbackBackdrop ->
                DownloadDialogCard(
                    movieTitle = movieTitle,
                    stream = stream,
                    durationMs = durationMs,
                    detectedQualities = detectedQualities,
                    allStreams = allStreams,
                    isLoading = isLoading,
                    isUnreleased = isUnreleased,
                    releaseDateLabel = releaseDateLabel,
                    outerBackdrop = fallbackBackdrop,
                    onDismiss = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun DownloadDialogCard(
    movieTitle: String,
    stream: StreamItem?,
    durationMs: Long,
    detectedQualities: List<NativePlayerEngine.VideoQualityInfo>,
    allStreams: List<StreamItem>,
    isLoading: Boolean,
    isUnreleased: Boolean,
    releaseDateLabel: String?,
    outerBackdrop: Backdrop,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isResolvingExternal by remember { mutableStateOf(false) }

    val sources = remember(stream, durationMs, detectedQualities, allStreams) {
        DownloadManagerHelper.resolveDownloadSources(stream, durationMs, detectedQualities, allStreams)
    }

    var selectedSourceIndex by remember { mutableIntStateOf(0) }
    val currentSource = sources.getOrNull(selectedSourceIndex) ?: sources.firstOrNull()

    var selectedQualityIndex by remember(currentSource) { mutableIntStateOf(0) }
    var probedProgressiveSizes by remember(currentSource) { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var probedHlsMaster by remember(currentSource) { mutableStateOf<ProbedHlsMasterResult?>(null) }
    var isProbingSizes by remember(currentSource) { mutableStateOf(false) }
    var selectedHlsAudioIdx by remember(currentSource, probedHlsMaster) { mutableIntStateOf(0) }

    val availableSubtitles = remember(stream, allStreams) {
        val rawSubs = (listOfNotNull(stream) + allStreams)
            .flatMap { it.subtitles }
            .filter { it.url.startsWith("http", ignoreCase = true) }
            .distinctBy { it.label?.lowercase() ?: it.url }
        listOf<SubtitleItem?>(null) + rawSubs
    }
    var selectedSubtitleIdx by remember { mutableIntStateOf(0) }

    LaunchedEffect(currentSource) {
        val src = currentSource ?: return@LaunchedEffect
        isProbingSizes = true
        probedHlsMaster = null
        probedProgressiveSizes = emptyMap()
        try {
            val firstOpt = src.qualities.firstOrNull()
            val isHlsSource = firstOpt != null && (
                firstOpt.format.contains("HLS", ignoreCase = true) ||
                    firstOpt.downloadUrl.contains(".m3u8", ignoreCase = true)
                )
            if (isHlsSource) {
                val hlsRes = StreamSizeProber.probeHlsMaster(
                    manifestUrl = firstOpt!!.downloadUrl,
                    headers = firstOpt.headers,
                    fallbackDurationMs = durationMs
                )
                if (hlsRes != null) {
                    probedHlsMaster = hlsRes
                    val defIdx = hlsRes.audioTracks.indexOfFirst { it.isDefault }.takeIf { it >= 0 } ?: 0
                    selectedHlsAudioIdx = defIdx
                }
            } else {
                val probedMap = HashMap<String, Long>()
                for (q in src.qualities.take(6)) {
                    val res = StreamSizeProber.probeProgressiveSize(q.downloadUrl, q.headers)
                    if (res.bytes > 0L) {
                        probedMap[q.downloadUrl] = res.bytes
                    }
                }
                probedProgressiveSizes = probedMap
            }
        } finally {
            isProbingSizes = false
        }
    }

    val effectiveQualities = remember(currentSource, probedProgressiveSizes, probedHlsMaster) {
        val baseList = currentSource?.qualities.orEmpty()
        val hls = probedHlsMaster
        if (hls != null && hls.variants.isNotEmpty() && baseList.isNotEmpty()) {
            val template = baseList.first()
            hls.variants.map { variant ->
                val szBytes = variant.estimatedBytes.takeIf { it > 0L } ?: template.estimatedSizeBytes
                DownloadQualityOption(
                    label = variant.label,
                    resolution = "${variant.resolution} · HLS (.m3u8)",
                    bitrateText = if (variant.bandwidth > 0L) {
                        String.format(java.util.Locale.US, "%.1f Mbps", variant.bandwidth / 1_000_000.0)
                    } else template.bitrateText,
                    estimatedSizeText = DownloadTracker.DownloadItemState.formatBytes(szBytes),
                    estimatedSizeBytes = szBytes,
                    downloadUrl = hls.masterUrl,
                    headers = template.headers,
                    format = "HLS (.m3u8)",
                    audioInfo = template.audioInfo,
                    providerName = template.providerName
                )
            }
        } else {
            baseList.map { opt ->
                val exactBytes = probedProgressiveSizes[opt.downloadUrl]
                if (exactBytes != null && exactBytes > 0L) {
                    opt.copy(
                        estimatedSizeBytes = exactBytes,
                        estimatedSizeText = DownloadTracker.DownloadItemState.formatBytes(exactBytes)
                    )
                } else {
                    opt
                }
            }
        }
    }

    val selectedHlsAudio: ProbedHlsAudioTrack? = probedHlsMaster?.audioTracks?.getOrNull(selectedHlsAudioIdx)
    val selectedSubtitle: SubtitleItem? = availableSubtitles.getOrNull(selectedSubtitleIdx)
    val baseQuality = effectiveQualities.getOrNull(selectedQualityIndex) ?: effectiveQualities.firstOrNull()
    val currentQuality = remember(baseQuality, selectedHlsAudio, selectedSubtitle) {
        baseQuality?.let { q ->
            val combinedBytes = q.estimatedSizeBytes + (selectedHlsAudio?.estimatedBytes ?: 0L)
            val resolvedAudio = selectedHlsAudio?.let { track ->
                if (track.language.isNotBlank() && !track.label.contains(track.language, true)) {
                    "${track.label} (${track.language.uppercase()})"
                } else {
                    track.label
                }
            } ?: q.audioInfo
            q.copy(
                estimatedSizeBytes = combinedBytes,
                estimatedSizeText = if (combinedBytes > 0L) {
                    DownloadTracker.DownloadItemState.formatBytes(combinedBytes)
                } else q.estimatedSizeText,
                audioInfo = resolvedAudio,
                audioTrackUri = selectedHlsAudio?.uri,
                subtitleUrl = selectedSubtitle?.url,
                subtitleLabel = selectedSubtitle?.label.orEmpty()
            )
        }
    }

    val cardSurfaceBackdrop = rememberLayerBackdrop()

    Box(modifier = modifier) {
        // Sibling 1: Full-card blurred & refracted Liquid Glass panel captured for inner glass controls
        Box(
            modifier = Modifier
                .matchParentSize()
                .layerBackdrop(cardSurfaceBackdrop)
                .liquidGlassSurface(
                    backdrop = outerBackdrop,
                    shape = DialogCardShape,
                    blurRadius = 24.dp,
                    refractionHeight = 14.dp,
                    refractionAmount = 28.dp,
                    surfaceTint = Color(0xFF13141E).copy(alpha = 0.62f),
                    fallbackTint = Color(0xEE141520),
                    highlightAlpha = 0.68f,
                    shadowRadius = 28.dp,
                    shadowAlpha = 0.64f,
                    innerShadowColor = Color.White.copy(alpha = 0.14f)
                )
        )

        // Sibling 2: Inner controls sampling cardSurfaceBackdrop with zero self-capture cycle
        val innerGlassBackdrop = cardSurfaceBackdrop
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 1. Header: Liquid Glass Download Icon + Title + Close Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiquidGlassCircleBadge(
                        icon = Icons.Default.FileDownload,
                        contentDescription = null,
                        backdrop = innerGlassBackdrop,
                        size = 40.dp,
                        iconSize = 20.dp,
                        tint = Color.White
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Download Video",
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            fontSize = 17.sp
                        )
                        Text(
                            text = movieTitle,
                            color = Color(0xFFB4B6C8),
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    LiquidGlassIconButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Close",
                        backdrop = innerGlassBackdrop,
                        onClick = {
                            ZenithHaptics.click(context)
                            onDismiss()
                        },
                        size = 34.dp,
                        iconSize = 17.dp,
                        tint = Color(0xFFE0E2EE)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // If no sources resolved yet
                if (sources.isEmpty()) {
                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(
                                    color = com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent,
                                    modifier = Modifier.size(36.dp),
                                    strokeWidth = 3.dp
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = "Searching servers & multi-language audio...",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Checking VegaMovies & MovieBox cloud servers",
                                    color = Color(0xFFB0B2C4),
                                    fontSize = 12.sp
                                )
                            }
                        }
                    } else {
                        val emptyTitle = if (isUnreleased) "Not Released Yet" else "No Download Sources Available"
                        val emptyBody = if (isUnreleased) {
                            releaseDateLabel?.let {
                                "This title is scheduled to release on $it. No download streams are available yet."
                            } ?: "This title has not been released yet. No download streams are available."
                        } else {
                            "This title has not been released yet or no working download streams were found. Please check back later."
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) {
                                Icon(
                                    imageVector = if (isUnreleased) Icons.Default.Schedule else Icons.Default.Info,
                                    contentDescription = null,
                                    tint = if (isUnreleased) com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent else Color(0xFF989AB0),
                                    modifier = Modifier.size(42.dp)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = emptyTitle,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = emptyBody,
                                    color = Color(0xFFB0B2C4),
                                    fontSize = 12.5.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(20.dp))
                                LiquidGlassPillButton(
                                    backdrop = innerGlassBackdrop,
                                    onClick = onDismiss,
                                    isPrimaryGlass = false,
                                    shape = RoundedCornerShape(20.dp),
                                    modifier = Modifier
                                        .fillMaxWidth(0.5f)
                                        .height(42.dp)
                                ) {
                                    Text(
                                        text = "Close",
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // 2. Server Sources Selector (if more than 1 source exists)
                    if (sources.size > 1) {
                        Text(
                            text = "SELECT SERVER SOURCE",
                            color = Color(0xFF989AB0),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )

                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(sources) { idx, source ->
                                val isSelected = idx == selectedSourceIndex
                                LiquidGlassPillButton(
                                    backdrop = innerGlassBackdrop,
                                    onClick = {
                                        ZenithHaptics.tick(context)
                                        selectedSourceIndex = idx
                                        selectedQualityIndex = 0
                                    },
                                    isPrimaryGlass = isSelected,
                                    shape = RoundedCornerShape(16.dp),
                                    surfaceTint = if (isSelected) {
                                        com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent.copy(alpha = 0.34f)
                                    } else {
                                        Color(0xFF202230).copy(alpha = 0.56f)
                                    },
                                    fallbackTint = if (isSelected) {
                                        com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent.copy(alpha = 0.44f)
                                    } else {
                                        Color(0xFF202230).copy(alpha = 0.88f)
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
                                ) {
                                    Icon(
                                        imageVector = if (source.isPrimary) Icons.Default.FlashOn else Icons.Default.Speed,
                                        contentDescription = null,
                                        tint = if (isSelected) Color.White else Color(0xFFA8AABF),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = source.name,
                                        color = if (isSelected) Color.White else Color(0xFFB4B6C8),
                                        fontSize = 11.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                    }

                    // 3. Quality & Multi-Language Audio Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "AVAILABLE QUALITIES & AUDIO",
                            color = Color(0xFF989AB0),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp
                        )
                        if (isProbingSizes) {
                            Text(
                                text = "Probing exact sizes...",
                                color = Color(0xFF60A5FA),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // 4. Quality Options List
                    val qualities = effectiveQualities
                    if (qualities.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No download options found for this source.",
                                color = Color(0xFFA0A0B0),
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(qualities) { idx, option ->
                                DownloadQualityGlassRow(
                                    option = option,
                                    isSelected = idx == selectedQualityIndex,
                                    backdrop = innerGlassBackdrop,
                                    onSelect = {
                                        ZenithHaptics.tick(context)
                                        selectedQualityIndex = idx
                                    }
                                )
                            }
                        }
                    }

                    // 4b. Demuxed HLS Multi-Audio Selector (when #EXT-X-MEDIA audio tracks exist)
                    val hlsAudioList = probedHlsMaster?.audioTracks.orEmpty()
                    if (hlsAudioList.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "AUDIO TRACK (${hlsAudioList.size})",
                            color = Color(0xFF989AB0),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(hlsAudioList) { idx, audio ->
                                val isSel = idx == selectedHlsAudioIdx
                                val audioSizeLabel = if (audio.estimatedBytes > 0L) {
                                    " (${DownloadTracker.DownloadItemState.formatBytes(audio.estimatedBytes)})"
                                } else ""
                                LiquidGlassPillButton(
                                    backdrop = innerGlassBackdrop,
                                    onClick = {
                                        ZenithHaptics.tick(context)
                                        selectedHlsAudioIdx = idx
                                    },
                                    isPrimaryGlass = isSel,
                                    shape = RoundedCornerShape(14.dp),
                                    surfaceTint = if (isSel) {
                                        Color(0xFF34D399).copy(alpha = 0.28f)
                                    } else {
                                        Color(0xFF202230).copy(alpha = 0.56f)
                                    },
                                    fallbackTint = if (isSel) {
                                        Color(0xFF10B981).copy(alpha = 0.34f)
                                    } else {
                                        Color(0xFF202230).copy(alpha = 0.88f)
                                    },
                                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "${audio.label}$audioSizeLabel",
                                        color = if (isSel) Color(0xFF6EE7B7) else Color(0xFFC0C2D4),
                                        fontSize = 11.5.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    // 4c. Optional Offline Subtitle Selector
                    if (availableSubtitles.size > 1) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "OFFLINE SUBTITLE",
                            color = Color(0xFF989AB0),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(availableSubtitles) { idx, sub ->
                                val isSel = idx == selectedSubtitleIdx
                                val label = sub?.label?.takeIf { it.isNotBlank() } ?: "None"
                                LiquidGlassPillButton(
                                    backdrop = innerGlassBackdrop,
                                    onClick = {
                                        ZenithHaptics.tick(context)
                                        selectedSubtitleIdx = idx
                                    },
                                    isPrimaryGlass = isSel,
                                    shape = RoundedCornerShape(14.dp),
                                    surfaceTint = if (isSel) {
                                        com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent.copy(alpha = 0.32f)
                                    } else {
                                        Color(0xFF202230).copy(alpha = 0.56f)
                                    },
                                    fallbackTint = if (isSel) {
                                        com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent.copy(alpha = 0.40f)
                                    } else {
                                        Color(0xFF202230).copy(alpha = 0.88f)
                                    },
                                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = label,
                                        color = if (isSel) Color.White else Color(0xFFC0C2D4),
                                        fontSize = 11.5.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // 5. Action Buttons
                    if (currentQuality != null) {
                        val isHttpUrl = currentQuality.downloadUrl.startsWith("http", ignoreCase = true)
                        val downloadActionLabel =
                            if (movieTitle.contains(Regex("""S\d+.*E\d+""", RegexOption.IGNORE_CASE))) {
                                "Download Episode"
                            } else {
                                "Download Full Movie"
                            }

                        // Primary Liquid Glass Download CTA (clean single-line summary without audio cutoff)
                        LiquidGlassPillButton(
                            backdrop = innerGlassBackdrop,
                            onClick = {
                                if (isHttpUrl) {
                                    ZenithHaptics.success(context)
                                    DownloadManagerHelper.startInAppDownload(context, movieTitle, currentQuality)
                                    onDismiss()
                                }
                            },
                            isPrimaryGlass = isHttpUrl,
                            shape = RoundedCornerShape(16.dp),
                            surfaceTint = if (isHttpUrl) {
                                Color.White.copy(alpha = 0.26f)
                            } else {
                                Color(0xFF242636).copy(alpha = 0.50f)
                            },
                            fallbackTint = if (isHttpUrl) {
                                Color.White.copy(alpha = 0.28f)
                            } else {
                                Color(0xFF242636).copy(alpha = 0.85f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                tint = if (isHttpUrl) Color.White else Color(0xFF7A7C90),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "$downloadActionLabel · ${currentQuality.label} (${currentQuality.estimatedSizeText})",
                                color = if (isHttpUrl) Color.White else Color(0xFF7A7C90),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Secondary External Downloader Pill (1DM / ADM / Browser)
                        LiquidGlassPillButton(
                            backdrop = innerGlassBackdrop,
                            onClick = {
                                ZenithHaptics.click(context)
                                if (!isResolvingExternal && isHttpUrl) {
                                    isResolvingExternal = true
                                    scope.launch {
                                        try {
                                            val directUrl = DownloadManagerHelper.resolveDirectMediaUrl(
                                                rawUrl = currentQuality.downloadUrl,
                                                title = movieTitle,
                                                quality = currentQuality.label,
                                                audioInfo = currentQuality.audioInfo
                                            )
                                            DownloadManagerHelper.openInExternalDownloader(
                                                context = context,
                                                movieTitle = movieTitle,
                                                option = currentQuality,
                                                directUrl = directUrl
                                            )
                                            onDismiss()
                                        } catch (e: Exception) {
                                            ZenithToastManager.show(context, "Could not launch external app: ${e.message}")
                                        } finally {
                                            isResolvingExternal = false
                                        }
                                    }
                                }
                            },
                            isPrimaryGlass = false,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                        ) {
                            if (isResolvingExternal) {
                                CircularProgressIndicator(
                                    color = com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Resolving Direct Link...",
                                    color = Color(0xFFD0D2E2),
                                    fontSize = 13.sp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    tint = Color(0xFFD0D2E2),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "External Downloader (1DM / ADM)",
                                    color = Color(0xFFD0D2E2),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Bottom Row: Copy Direct Link + Cancel
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        val directUrl = DownloadManagerHelper.resolveDirectMediaUrl(
                                            rawUrl = currentQuality.downloadUrl,
                                            title = movieTitle,
                                            quality = currentQuality.label,
                                            audioInfo = currentQuality.audioInfo
                                        )
                                        DownloadManagerHelper.copyDownloadLink(context, currentQuality, directUrl)
                                    }
                                },
                                enabled = isHttpUrl
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copy Link",
                                    tint = Color(0xFFB4B6C8),
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Copy Direct Link",
                                    color = Color(0xFFB4B6C8),
                                    fontSize = 12.sp
                                )
                            }

                            TextButton(onClick = onDismiss) {
                                Text(
                                    text = "Cancel",
                                    color = Color(0xFFFF4D57),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadQualityGlassRow(
    option: DownloadQualityOption,
    isSelected: Boolean,
    backdrop: Backdrop,
    onSelect: () -> Unit
) {
    val activeBorderColor = if (isSelected) Color.White.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.14f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassSurface(
                backdrop = backdrop,
                shape = OptionCardShape,
                blurRadius = 10.dp,
                refractionHeight = 7.dp,
                refractionAmount = 14.dp,
                surfaceTint = if (isSelected) Color.White.copy(alpha = 0.18f) else Color(0xFF1A1C28).copy(alpha = 0.52f),
                fallbackTint = if (isSelected) Color(0xFF282B3D).copy(alpha = 0.92f) else Color(0xFF1A1C28).copy(alpha = 0.88f),
                highlightAlpha = if (isSelected) 0.72f else 0.36f,
                shadowRadius = 0.dp,
                shadowAlpha = 0f,
                innerShadowColor = if (isSelected) Color.White.copy(alpha = 0.18f) else Color.Transparent
            )
            .border(width = 0.9.dp, color = activeBorderColor, shape = OptionCardShape)
            .clip(OptionCardShape)
            .clickable(onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Custom crisp glass radio dot
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(18.dp)
                    .border(
                        width = 1.6.dp,
                        color = if (isSelected) Color.White else Color(0xFF6E7086),
                        shape = CircleShape
                    )
            ) {
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .background(Color.White, CircleShape)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                // Row 1: Quality label on Left, File Size pill on Right
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = option.label,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.10f),
                        border = BorderStroke(
                            width = 0.7.dp,
                            color = if (isSelected) Color.White.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.16f)
                        )
                    ) {
                        Text(
                            text = option.estimatedSizeText,
                            color = if (isSelected) Color.White else Color(0xFFC4C6D6),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.5.dp)
                        )
                    }
                }

                // Row 2: Dedicated full-width single-line Audio Pill (never wraps onto 2 awkward lines!)
                if (option.audioInfo.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    val isMultiOrHindi = option.audioInfo.contains("Hindi", ignoreCase = true) ||
                        option.audioInfo.contains("Multi", ignoreCase = true) ||
                        option.audioInfo.contains("Dual", ignoreCase = true)
                    val badgeColor = if (isMultiOrHindi) Color(0xFF34D399) else Color(0xFF38BDF8)

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        badgeColor.copy(alpha = 0.22f),
                                        badgeColor.copy(alpha = 0.12f)
                                    )
                                )
                            )
                            .border(0.8.dp, badgeColor.copy(alpha = 0.50f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Audio",
                                tint = badgeColor,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = option.audioInfo,
                                color = badgeColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Row 3: Crisp single-line technical metadata
                val details = listOf(option.resolution, option.bitrateText)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                if (details.isNotBlank()) {
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        text = details,
                        color = Color(0xFFA0A2B6),
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
