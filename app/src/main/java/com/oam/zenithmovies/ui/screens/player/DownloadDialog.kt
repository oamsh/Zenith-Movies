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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.provider.MultiProviderResolver
import com.oam.zenithmovies.data.provider.StreamCacheManager
import com.oam.zenithmovies.streaming.download.DownloadManagerHelper
import com.oam.zenithmovies.streaming.download.DownloadQualityOption
import com.oam.zenithmovies.streaming.download.DownloadTarget
import com.oam.zenithmovies.streaming.download.DownloadTracker
import com.oam.zenithmovies.streaming.download.ProbedHlsAudioTrack
import com.oam.zenithmovies.streaming.download.ProbedHlsMasterResult
import com.oam.zenithmovies.streaming.download.StreamSizeProber
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.player.NativePlayerEngine
import com.oam.zenithmovies.ui.common.LiquidGlassCircleBadge
import com.oam.zenithmovies.ui.theme.ZenithTheme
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
    downloadTarget: DownloadTarget? = null,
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
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 18.dp),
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
                downloadTarget = downloadTarget,
                outerBackdrop = backdrop,
                onDismiss = onDismiss,
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .widthIn(max = 480.dp)
                    .heightIn(max = 690.dp)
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
                color = if (ZenithTheme.colors.isDark) Color(0xFF0E0F16) else ZenithTheme.colors.background,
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
                    downloadTarget = downloadTarget,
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
    downloadTarget: DownloadTarget?,
    outerBackdrop: Backdrop,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isResolvingExternal by remember { mutableStateOf(false) }

    var primaryHdhubStreams by remember(downloadTarget) { mutableStateOf<List<StreamItem>>(emptyList()) }
    var fallbackStreams by remember(downloadTarget) { mutableStateOf<List<StreamItem>>(emptyList()) }
    var isLoadingPrimary by remember(downloadTarget, isUnreleased) {
        mutableStateOf(downloadTarget != null && !isUnreleased)
    }
    var isLoadingFallback by remember(downloadTarget) { mutableStateOf(false) }
    var hasRequestedFallback by remember(downloadTarget) { mutableStateOf(false) }

    LaunchedEffect(downloadTarget, isUnreleased) {
        val target = downloadTarget ?: return@LaunchedEffect
        if (isUnreleased) {
            isLoadingPrimary = false
            return@LaunchedEffect
        }
        val cachedPrimary = if (target.tmdbId > 0) {
            StreamCacheManager.getDownloadPrimary(target.tmdbId, target.isTv, target.season, target.episode)
        } else {
            null
        }
        if (!cachedPrimary.isNullOrEmpty()) {
            primaryHdhubStreams = cachedPrimary
            isLoadingPrimary = false
            return@LaunchedEffect
        }
        val seededHdhub = allStreams.filter { it.providerId.equals("hdhub4u", ignoreCase = true) }
        if (seededHdhub.isNotEmpty()) {
            primaryHdhubStreams = seededHdhub
        }
        isLoadingPrimary = true
        try {
            val resolved = MultiProviderResolver.resolveDownloadPrimaryHdhub4u(
                tmdbId = target.tmdbId,
                initialTitle = target.title,
                isTv = target.isTv,
                season = target.season,
                episode = target.episode,
                imdbId = target.imdbId,
                releaseYear = target.releaseYear,
                preferredAudio = target.preferredAudio,
                onStreamsUpdated = { snapshot ->
                    if (snapshot.isNotEmpty()) {
                        primaryHdhubStreams = snapshot
                    }
                }
            )
            primaryHdhubStreams = resolved
        } finally {
            isLoadingPrimary = false
        }
    }

    val triggerFallbackSearch: () -> Unit = {
        val target = downloadTarget
        if (target != null && !isLoadingFallback) {
            hasRequestedFallback = true
            isLoadingFallback = true
            scope.launch {
                try {
                    val resolved = MultiProviderResolver.resolveDownloadFallback(
                        tmdbId = target.tmdbId,
                        initialTitle = target.title,
                        isTv = target.isTv,
                        season = target.season,
                        episode = target.episode,
                        imdbId = target.imdbId,
                        releaseYear = target.releaseYear,
                        preferredAudio = target.preferredAudio,
                        existingStreams = allStreams,
                        onStreamsUpdated = { snapshot ->
                            if (snapshot.isNotEmpty()) {
                                fallbackStreams = snapshot
                            }
                        }
                    )
                    fallbackStreams = resolved
                } finally {
                    isLoadingFallback = false
                }
            }
        }
    }

    val effectiveAllStreams = remember(downloadTarget, primaryHdhubStreams, fallbackStreams, hasRequestedFallback, allStreams) {
        if (downloadTarget == null) {
            allStreams
        } else if (hasRequestedFallback) {
            (primaryHdhubStreams + fallbackStreams).distinctBy { it.url }
        } else {
            primaryHdhubStreams
        }
    }
    val effectivePrimaryStream = remember(downloadTarget, stream, effectiveAllStreams) {
        if (downloadTarget == null) stream else effectiveAllStreams.firstOrNull()
    }
    val effectiveIsLoading = if (downloadTarget == null) {
        isLoading
    } else {
        isLoadingPrimary || (hasRequestedFallback && isLoadingFallback && effectiveAllStreams.isEmpty())
    }

    val sources = remember(effectivePrimaryStream, durationMs, detectedQualities, effectiveAllStreams) {
        DownloadManagerHelper.resolveDownloadSources(
            effectivePrimaryStream,
            durationMs,
            detectedQualities,
            effectiveAllStreams
        )
    }

    var selectedSourceIndex by remember(sources) { mutableIntStateOf(0) }
    val currentSource = sources.getOrNull(selectedSourceIndex) ?: sources.firstOrNull()

    var selectedQualityIndex by remember(currentSource) { mutableIntStateOf(0) }
    var probedProgressiveSizes by remember(currentSource) { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var probedUnavailableUrls by remember(currentSource) { mutableStateOf<Set<String>>(emptySet()) }
    var probedHlsMaster by remember(currentSource) { mutableStateOf<ProbedHlsMasterResult?>(null) }
    var isProbingSizes by remember(currentSource) { mutableStateOf(false) }
    var selectedHlsAudioIdx by remember(currentSource, probedHlsMaster) { mutableIntStateOf(0) }

    val availableSubtitles = remember(stream, effectiveAllStreams, allStreams) {
        val rawSubs = (listOfNotNull(stream) + effectiveAllStreams + allStreams)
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
        probedUnavailableUrls = emptySet()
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
                val deadSet = HashSet<String>()
                for (q in src.qualities.take(10)) {
                    val res = StreamSizeProber.probeProgressiveSize(q.downloadUrl, q.headers)
                    if (!res.isReachableMedia) {
                        deadSet.add(q.downloadUrl)
                    } else if (res.bytes > 0L) {
                        probedMap[q.downloadUrl] = res.bytes
                    }
                }
                probedProgressiveSizes = probedMap
                probedUnavailableUrls = deadSet
            }
        } finally {
            isProbingSizes = false
        }
    }

    val effectiveQualities = remember(currentSource, probedProgressiveSizes, probedUnavailableUrls, probedHlsMaster) {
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
            val healthyOnly = baseList.filter { it.downloadUrl !in probedUnavailableUrls }
            val activeList = healthyOnly.ifEmpty { baseList }
            activeList.map { opt ->
                val exactBytes = probedProgressiveSizes[opt.downloadUrl]
                val isDead = opt.downloadUrl in probedUnavailableUrls
                when {
                    isDead -> opt.copy(
                        estimatedSizeText = "Unavailable",
                        codecLabel = ""
                    )
                    exactBytes != null && exactBytes > 0L -> opt.copy(
                        estimatedSizeBytes = exactBytes,
                        estimatedSizeText = DownloadTracker.DownloadItemState.formatBytes(exactBytes)
                    )
                    else -> opt
                }
            }
        }
    }

    LaunchedEffect(effectiveQualities) {
        if (effectiveQualities.isNotEmpty() && selectedQualityIndex !in effectiveQualities.indices) {
            selectedQualityIndex = 0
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

    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFF989AB0) else zenithColors.textSecondary
    val modalSubtleText = if (isDark) Color(0xFFB4B6C8) else zenithColors.textSecondary
    val modalDividerBorder = if (isDark) Color.White.copy(alpha = 0.14f) else zenithColors.cardBorder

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
                    surfaceTint = if (isDark) Color(0xFF13141E).copy(alpha = 0.62f) else zenithColors.glassModalTint,
                    fallbackTint = if (isDark) Color(0xEE141520) else zenithColors.glassModalFallbackTint,
                    highlightAlpha = if (isDark) 0.68f else 0.55f,
                    shadowRadius = 28.dp,
                    shadowAlpha = if (isDark) 0.64f else 0.20f,
                    innerShadowColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.65f)
                )
                .then(
                    if (isDark) Modifier
                    else Modifier.border(0.9.dp, modalDividerBorder, DialogCardShape)
                )
        )

        // Sibling 2: Inner controls sampling cardSurfaceBackdrop with zero self-capture cycle
        val innerGlassBackdrop = cardSurfaceBackdrop
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 1. Header: Liquid Glass Download Icon + Title + Active Provider Subtitle + Close Button
                val subtitleText = remember(movieTitle, downloadTarget, hasRequestedFallback, fallbackStreams) {
                    when {
                        downloadTarget == null -> movieTitle
                        hasRequestedFallback && fallbackStreams.isNotEmpty() -> "$movieTitle · HDHub4u + Fallback"
                        else -> "$movieTitle · via HDHub4u"
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isDark) {
                        LiquidGlassCircleBadge(
                            icon = Icons.Default.FileDownload,
                            contentDescription = null,
                            backdrop = innerGlassBackdrop,
                            size = 42.dp,
                            iconSize = 20.dp,
                            tint = Color.White
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(zenithColors.accent.copy(alpha = 0.12f))
                                .border(0.9.dp, zenithColors.accent.copy(alpha = 0.30f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FileDownload,
                                contentDescription = null,
                                tint = zenithColors.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Download Video",
                            fontWeight = FontWeight.Bold,
                            color = modalTextPrimary,
                            fontSize = 17.5.sp
                        )
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = subtitleText,
                            color = modalSubtleText,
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
                        tint = if (isDark) Color(0xFFE0E2EE) else modalTextPrimary,
                        surfaceTint = if (isDark) zenithColors.glassSurfaceTint else Color.White.copy(alpha = 0.88f),
                        fallbackTint = if (isDark) zenithColors.glassFallbackTint else Color(0xFFFAFBFD)
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                // If no sources resolved yet
                if (sources.isEmpty()) {
                    if (effectiveIsLoading) {
                        val loadingTitle = when {
                            isLoadingFallback -> "Searching fallback providers..."
                            downloadTarget != null -> "Searching HDHub4u releases..."
                            else -> "Searching servers & multi-language audio..."
                        }
                        val loadingSubtitle = when {
                            isLoadingFallback -> "Checking cloud mirrors & backup servers"
                            downloadTarget != null -> "Fetching 480p, 720p, 1080p & 4K multi-audio links"
                            else -> "Checking VegaMovies & MovieBox cloud servers"
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(
                                    color = zenithColors.accent,
                                    modifier = Modifier.size(36.dp),
                                    strokeWidth = 3.dp
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = loadingTitle,
                                    color = modalTextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = loadingSubtitle,
                                    color = modalSubtleText,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        val showFallbackCta = downloadTarget != null && !isUnreleased && !hasRequestedFallback
                        val emptyTitle = when {
                            isUnreleased -> "Not Released Yet"
                            showFallbackCta -> "Not Found on HDHub4u"
                            else -> "No Download Sources Available"
                        }
                        val emptyBody = when {
                            isUnreleased -> releaseDateLabel?.let {
                                "This title is scheduled to release on $it. No download streams are available yet."
                            } ?: "This title has not been released yet. No download streams are available."
                            showFallbackCta -> "This title was not found on HDHub4u or has no working mirrors. Use fallback providers to search all other sources."
                            else -> "No working download streams were found across HDHub4u or fallback providers. Please check back later."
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
                                    tint = if (isUnreleased || showFallbackCta) zenithColors.accent else modalTextSecondary,
                                    modifier = Modifier.size(42.dp)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = emptyTitle,
                                    color = modalTextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = emptyBody,
                                    color = modalSubtleText,
                                    fontSize = 12.5.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(20.dp))
                                if (showFallbackCta) {
                                    LiquidGlassPillButton(
                                        backdrop = innerGlassBackdrop,
                                        onClick = {
                                            ZenithHaptics.click(context)
                                            triggerFallbackSearch()
                                        },
                                        isPrimaryGlass = true,
                                        shape = RoundedCornerShape(20.dp),
                                        surfaceTint = if (isDark) zenithColors.accent.copy(alpha = 0.42f) else zenithColors.accent.copy(alpha = 0.94f),
                                        fallbackTint = zenithColors.accent,
                                        modifier = Modifier
                                            .fillMaxWidth(0.78f)
                                            .height(44.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.FlashOn,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Use Fallback Providers",
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                }
                                LiquidGlassPillButton(
                                    backdrop = innerGlassBackdrop,
                                    onClick = onDismiss,
                                    isPrimaryGlass = false,
                                    shape = RoundedCornerShape(20.dp),
                                    modifier = Modifier
                                        .fillMaxWidth(0.5f)
                                        .height(40.dp)
                                ) {
                                    Text(
                                        text = "Close",
                                        color = modalTextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // 2. Server Sources Selector (only when more than 1 source exists)
                    if (sources.size > 1) {
                        Text(
                            text = "SERVER SOURCE",
                            color = modalTextSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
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
                                    shape = RoundedCornerShape(14.dp),
                                    surfaceTint = when {
                                        isSelected && isDark -> zenithColors.accent.copy(alpha = 0.36f)
                                        isSelected -> zenithColors.accent.copy(alpha = 0.94f)
                                        isDark -> Color(0xFF202230).copy(alpha = 0.56f)
                                        else -> Color.White.copy(alpha = 0.88f)
                                    },
                                    fallbackTint = when {
                                        isSelected && isDark -> zenithColors.accent.copy(alpha = 0.46f)
                                        isSelected -> zenithColors.accent
                                        isDark -> Color(0xFF202230).copy(alpha = 0.88f)
                                        else -> Color(0xFFFAFBFD)
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                                    modifier = if (!isDark && !isSelected) {
                                        Modifier.border(0.85.dp, zenithColors.cardBorder, RoundedCornerShape(14.dp))
                                    } else {
                                        Modifier
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (source.isPrimary) Icons.Default.FlashOn else Icons.Default.Speed,
                                        contentDescription = null,
                                        tint = if (isSelected) Color.White else if (isDark) Color(0xFFA8AABF) else modalTextSecondary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = source.name,
                                        color = if (isSelected) Color.White else modalSubtleText,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    // 3. Quality & Multi-Language Audio Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "SELECT QUALITY",
                            color = modalTextSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        if (isProbingSizes) {
                            Text(
                                text = "Verifying mirrors...",
                                color = if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB),
                                fontSize = 11.sp,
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
                                .padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No download options found for this source.",
                                color = modalTextSecondary,
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 264.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                            color = modalTextSecondary,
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
                                    surfaceTint = when {
                                        isSel && isDark -> Color(0xFF34D399).copy(alpha = 0.28f)
                                        isSel -> Color(0xFF059669).copy(alpha = 0.94f)
                                        isDark -> Color(0xFF202230).copy(alpha = 0.56f)
                                        else -> Color.White.copy(alpha = 0.88f)
                                    },
                                    fallbackTint = when {
                                        isSel && isDark -> Color(0xFF10B981).copy(alpha = 0.34f)
                                        isSel -> Color(0xFF059669)
                                        isDark -> Color(0xFF202230).copy(alpha = 0.88f)
                                        else -> Color(0xFFFAFBFD)
                                    },
                                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp),
                                    modifier = if (!isDark && !isSel) {
                                        Modifier.border(0.85.dp, zenithColors.cardBorder, RoundedCornerShape(14.dp))
                                    } else {
                                        Modifier
                                    }
                                ) {
                                    Text(
                                        text = "${audio.label}$audioSizeLabel",
                                        color = when {
                                            isSel && isDark -> Color(0xFF6EE7B7)
                                            isSel -> Color.White
                                            isDark -> Color(0xFFC0C2D4)
                                            else -> modalTextPrimary
                                        },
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
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "OFFLINE SUBTITLE",
                            color = modalTextSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            modifier = Modifier.padding(bottom = 8.dp)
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
                                    shape = RoundedCornerShape(12.dp),
                                    surfaceTint = when {
                                        isSel && isDark -> zenithColors.accent.copy(alpha = 0.34f)
                                        isSel -> zenithColors.accent.copy(alpha = 0.94f)
                                        isDark -> Color(0xFF202230).copy(alpha = 0.56f)
                                        else -> Color.White.copy(alpha = 0.88f)
                                    },
                                    fallbackTint = when {
                                        isSel && isDark -> zenithColors.accent.copy(alpha = 0.44f)
                                        isSel -> zenithColors.accent
                                        isDark -> Color(0xFF202230).copy(alpha = 0.88f)
                                        else -> Color(0xFFFAFBFD)
                                    },
                                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp),
                                    modifier = if (!isDark && !isSel) {
                                        Modifier.border(0.85.dp, zenithColors.cardBorder, RoundedCornerShape(12.dp))
                                    } else {
                                        Modifier
                                    }
                                ) {
                                    Text(
                                        text = label,
                                        color = if (isSel) Color.White else if (isDark) Color(0xFFC0C2D4) else modalTextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Subtle section divider before Actions
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.75.dp)
                            .background(modalDividerBorder.copy(alpha = if (isDark) 0.55f else 0.75f))
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    // 5. Action Buttons: Vibrant Primary CTA + Clean Horizontal Utility Row
                    if (currentQuality != null) {
                        val isHttpUrl = currentQuality.downloadUrl.startsWith("http", ignoreCase = true)
                        val downloadActionLabel =
                            if (movieTitle.contains(Regex("""S\d+.*E\d+""", RegexOption.IGNORE_CASE))) {
                                "Download Episode"
                            } else {
                                "Download Movie"
                            }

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
                            surfaceTint = when {
                                isHttpUrl -> zenithColors.accent.copy(alpha = if (isDark) 0.78f else 0.94f)
                                isDark -> Color(0xFF242636).copy(alpha = 0.50f)
                                else -> zenithColors.surfaceVariant
                            },
                            fallbackTint = when {
                                isHttpUrl -> zenithColors.accent
                                isDark -> Color(0xFF242636).copy(alpha = 0.85f)
                                else -> zenithColors.surfaceVariant
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            val primaryCtaText = when {
                                isHttpUrl -> Color.White
                                isDark -> Color(0xFF7A7C90)
                                else -> zenithColors.textMuted
                            }
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                tint = primaryCtaText,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "$downloadActionLabel · ${currentQuality.label} (${currentQuality.estimatedSizeText})",
                                color = primaryCtaText,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        val showFallbackChip = downloadTarget != null && !hasRequestedFallback && !isUnreleased
                        val utilityTextColor = if (isDark) Color(0xFFD6D8E8) else modalTextPrimary

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Utility 1: External Downloader (1DM / ADM)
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
                                surfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else Color.White.copy(alpha = 0.90f),
                                fallbackTint = if (isDark) Color(0xFF1E202C).copy(alpha = 0.90f) else Color(0xFFFAFBFD),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .border(0.8.dp, modalDividerBorder, RoundedCornerShape(14.dp))
                            ) {
                                if (isResolvingExternal) {
                                    CircularProgressIndicator(
                                        color = zenithColors.accent,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(14.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        tint = utilityTextColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (isResolvingExternal) "Resolving..." else "1DM / ADM",
                                    color = utilityTextColor,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            // Utility 2: Copy Direct Link
                            LiquidGlassPillButton(
                                backdrop = innerGlassBackdrop,
                                onClick = {
                                    if (isHttpUrl) {
                                        ZenithHaptics.click(context)
                                        scope.launch {
                                            val directUrl = DownloadManagerHelper.resolveDirectMediaUrl(
                                                rawUrl = currentQuality.downloadUrl,
                                                title = movieTitle,
                                                quality = currentQuality.label,
                                                audioInfo = currentQuality.audioInfo
                                            )
                                            DownloadManagerHelper.copyDownloadLink(context, currentQuality, directUrl)
                                        }
                                    }
                                },
                                isPrimaryGlass = false,
                                surfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else Color.White.copy(alpha = 0.90f),
                                fallbackTint = if (isDark) Color(0xFF1E202C).copy(alpha = 0.90f) else Color(0xFFFAFBFD),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .border(0.8.dp, modalDividerBorder, RoundedCornerShape(14.dp))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copy Link",
                                    tint = utilityTextColor,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Copy Link",
                                    color = utilityTextColor,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1
                                )
                            }

                            // Utility 3: Load Fallback Providers (when HDHub4u active and fallback not loaded yet)
                            if (showFallbackChip || isLoadingFallback) {
                                LiquidGlassPillButton(
                                    backdrop = innerGlassBackdrop,
                                    onClick = {
                                        if (!isLoadingFallback) {
                                            ZenithHaptics.click(context)
                                            triggerFallbackSearch()
                                        }
                                    },
                                    isPrimaryGlass = false,
                                    surfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else Color.White.copy(alpha = 0.90f),
                                    fallbackTint = if (isDark) Color(0xFF1E202C).copy(alpha = 0.90f) else Color(0xFFFAFBFD),
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .border(0.8.dp, modalDividerBorder, RoundedCornerShape(14.dp))
                                ) {
                                    if (isLoadingFallback) {
                                        CircularProgressIndicator(
                                            color = zenithColors.accent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.FlashOn,
                                            contentDescription = null,
                                            tint = zenithColors.accent,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = if (isLoadingFallback) "Loading..." else "Fallback",
                                        color = utilityTextColor,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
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
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val rowTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val rowTextSecondary = if (isDark) Color(0xFFA0A2B6) else zenithColors.textSecondary
    val activeBorderColor = when {
        isSelected && isDark -> zenithColors.accent.copy(alpha = 0.85f)
        isDark -> Color.White.copy(alpha = 0.13f)
        isSelected -> zenithColors.accent.copy(alpha = 0.90f)
        else -> zenithColors.cardBorder
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassSurface(
                backdrop = backdrop,
                shape = OptionCardShape,
                blurRadius = 10.dp,
                refractionHeight = 7.dp,
                refractionAmount = 14.dp,
                surfaceTint = when {
                    isDark && isSelected -> zenithColors.accent.copy(alpha = 0.18f)
                    isDark -> Color(0xFF1A1C28).copy(alpha = 0.50f)
                    isSelected -> androidx.compose.ui.graphics.lerp(zenithColors.accent, Color.White, 0.86f).copy(alpha = 0.94f)
                    else -> Color.White.copy(alpha = 0.86f)
                },
                fallbackTint = when {
                    isDark && isSelected -> Color(0xFF232538).copy(alpha = 0.92f)
                    isDark -> Color(0xFF1A1C28).copy(alpha = 0.88f)
                    isSelected -> androidx.compose.ui.graphics.lerp(zenithColors.accent, Color(0xFFF6F8FC), 0.88f).copy(alpha = 0.98f)
                    else -> Color(0xFFFDFEFF).copy(alpha = 0.96f)
                },
                highlightAlpha = if (isSelected) 0.72f else if (isDark) 0.34f else 0.52f,
                shadowRadius = 0.dp,
                shadowAlpha = 0f,
                innerShadowColor = when {
                    !isDark -> Color.White.copy(alpha = 0.60f)
                    isSelected -> Color.White.copy(alpha = 0.16f)
                    else -> Color.Transparent
                }
            )
            .border(width = if (isSelected) 1.25.dp else 0.85.dp, color = activeBorderColor, shape = OptionCardShape)
            .clip(OptionCardShape)
            .clickable(onClick = onSelect)
            .padding(horizontal = 14.dp, vertical = 11.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val radioActiveColor = if (isDark) zenithColors.accent else zenithColors.accent
            val radioIdleColor = if (isDark) Color(0xFF6E7086) else zenithColors.textMuted
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(18.dp)
                    .border(
                        width = 1.6.dp,
                        color = if (isSelected) radioActiveColor else radioIdleColor,
                        shape = CircleShape
                    )
            ) {
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .background(radioActiveColor, CircleShape)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                // Row 1: Quality + clean colored Audio summary on Left, Size Badge on Right
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).padding(end = 10.dp)
                    ) {
                        Text(
                            text = option.label,
                            color = rowTextPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        if (option.audioInfo.isNotBlank()) {
                            val isMultiOrHindi = option.audioInfo.contains("Hindi", ignoreCase = true) ||
                                option.audioInfo.contains("Multi", ignoreCase = true) ||
                                option.audioInfo.contains("Dual", ignoreCase = true)
                            val audioColor = when {
                                isMultiOrHindi && isDark -> Color(0xFF34D399)
                                isMultiOrHindi -> Color(0xFF047857)
                                isDark -> Color(0xFF38BDF8)
                                else -> Color(0xFF0369A1)
                            }
                            Text(
                                text = " · ${option.audioInfo}",
                                color = audioColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = when {
                            isSelected && isDark -> zenithColors.accent.copy(alpha = 0.24f)
                            isDark -> Color.White.copy(alpha = 0.08f)
                            isSelected -> zenithColors.accent.copy(alpha = 0.14f)
                            else -> zenithColors.surfaceVariant
                        },
                        border = BorderStroke(
                            width = 0.7.dp,
                            color = when {
                                isSelected -> zenithColors.accent.copy(alpha = 0.50f)
                                isDark -> Color.White.copy(alpha = 0.14f)
                                else -> zenithColors.cardBorder
                            }
                        )
                    ) {
                        Text(
                            text = option.estimatedSizeText,
                            color = when {
                                isDark && isSelected -> Color.White
                                isDark -> Color(0xFFC8CADC)
                                isSelected -> zenithColors.accent
                                else -> rowTextPrimary
                            },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }

                // Row 2: Clean typographic metadata (Host · Codec · Format · Bitrate)
                val codecHighlight = if (isDark) Color(0xFFA78BFA) else Color(0xFF6D28D9)
                val hostHighlight = if (isDark) Color(0xFFD2D4E6) else rowTextPrimary
                val metaParts = buildAnnotatedString {
                    var hasContent = false
                    if (option.hostLabel.isNotBlank()) {
                        withStyle(SpanStyle(color = hostHighlight, fontWeight = FontWeight.Medium)) {
                            append(option.hostLabel)
                        }
                        hasContent = true
                    }
                    if (option.codecLabel.isNotBlank()) {
                        if (hasContent) append(" · ")
                        withStyle(SpanStyle(color = codecHighlight, fontWeight = FontWeight.SemiBold)) {
                            append(option.codecLabel)
                        }
                        hasContent = true
                    }
                    val formatShort = option.format.ifBlank { option.resolution }
                    if (formatShort.isNotBlank()) {
                        if (hasContent) append(" · ")
                        append(formatShort)
                        hasContent = true
                    }
                    if (option.bitrateText.isNotBlank()) {
                        if (hasContent) append(" · ")
                        append(option.bitrateText)
                    }
                }
                if (metaParts.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = metaParts,
                        color = rowTextSecondary,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
