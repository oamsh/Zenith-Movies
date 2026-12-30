package com.oam.zenithmovies.ui.screens.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.view.LayoutInflater
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.R
import com.oam.zenithmovies.ai.AmbilightEdgeColors
import com.oam.zenithmovies.ai.CinemaAmbilightEdgeBloomOverlay
import com.oam.zenithmovies.ai.CinemaAmbilightGlowBackdrop
import com.oam.zenithmovies.ai.CinemaAmbilightLevel
import com.oam.zenithmovies.ai.VideoAiEnhancementsDialog
import com.oam.zenithmovies.ai.VideoShaderEnhancer
import com.oam.zenithmovies.ai.VideoSharpenLevel
import com.oam.zenithmovies.core.network.RemoteSourceFailures
import com.oam.zenithmovies.data.api.TvEpisodeDto
import com.oam.zenithmovies.data.api.TvSeasonSummaryDto
import com.oam.zenithmovies.data.provider.MultiProviderResolver
import com.oam.zenithmovies.data.provider.OttMirrorClient
import com.oam.zenithmovies.data.provider.StreamCacheManager
import com.oam.zenithmovies.data.provider.vega.VegaLinkGroup
import com.oam.zenithmovies.data.provider.vega.VegaProviderRepository
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.data.repository.PlaybackServerPreferenceManager
import com.oam.zenithmovies.data.repository.ServerPreference
import com.oam.zenithmovies.data.repository.SubtitleRepository
import com.oam.zenithmovies.data.repository.WatchProgressItem
import com.oam.zenithmovies.data.repository.WatchProgressRepository
import com.oam.zenithmovies.streaming.cast.ZenithCastManager
import com.oam.zenithmovies.streaming.engine.HybridStreamingEngine
import com.oam.zenithmovies.streaming.engine.StreamFastArbiter
import com.oam.zenithmovies.streaming.model.PlaybackState
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.player.ExternalPlayerLauncher
import com.oam.zenithmovies.streaming.player.NativePlayerEngine
import com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper
import com.oam.zenithmovies.streaming.player.StreamErrorRecoveryPolicy
import com.oam.zenithmovies.streaming.subtitles.DualSubtitleManager
import com.oam.zenithmovies.streaming.subtitles.ParsedSubtitleTrack
import com.oam.zenithmovies.streaming.subtitles.SubtitleMode
import com.oam.zenithmovies.streaming.subtitles.SubtitleParser
import com.oam.zenithmovies.streaming.subtitles.SubtitleTranslationManager
import com.oam.zenithmovies.ui.common.ZenithToastManager
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Parameter payload describing media played inside [InlinePortraitPlayer].
 */
data class InlinePlayerSpec(
    val tmdbId: Int,
    val title: String,
    val cleanTitle: String = title,
    val isTv: Boolean = false,
    val season: Int = 1,
    val episode: Int = 1,
    val episodeTitle: String? = null,
    val totalEpisodes: Int = 1,
    val startPositionMs: Long = 0L,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val initialStream: StreamItem? = null,
    val initialStreamsPool: List<StreamItem> = emptyList(),
    val imdbId: String? = null,
    val releaseYear: String? = null,
    val isUnreleased: Boolean = false,
    val releaseDateLabel: String? = null,
    val lockedProviderId: String? = null,
    val providerPostLink: String? = null,
    val vegaStreamLink: String? = null,
    val vegaStreamType: String = "movie",
    val tvSeasons: List<TvSeasonSummaryDto> = emptyList(),
    val seasonEpisodesMap: Map<Int, List<TvEpisodeDto>> = emptyMap(),
    val providerSeasonGroups: Map<Int, VegaLinkGroup> = emptyMap(),
    val requestKey: Long = 0L
)

/**
 * Embedded portrait/landscape video player rendered in-place on Details screens.
 * Switching Portrait <-> Landscape toggles fullscreen layout and orientation around the same live
 * [NativePlayerEngine] and [PlayerView] with zero stream re-resolution or position reload.
 */
@OptIn(UnstableApi::class)
@Composable
fun InlinePortraitPlayer(
    spec: InlinePlayerSpec,
    isFullscreenLandscape: Boolean = false,
    applyStatusBarInset: Boolean,
    onToggleFullscreen: () -> Unit = {},
    onClose: () -> Unit,
    onEpisodeChanged: ((season: Int, episode: Int) -> Unit)? = null,
    onLoadSeasonEpisodes: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val appearanceManager = remember(context) { AppearancePreferencesManager.getInstance(context) }
    val appearanceConfig by appearanceManager.configFlow.collectAsState()
    val serverPrefMgr = remember(context) { PlaybackServerPreferenceManager.getInstance(context) }

    val playerEngine = remember { NativePlayerEngine(context) }
    val streamingEngine = remember {
        HybridStreamingEngine(
            context = context,
            coroutineScope = coroutineScope,
            snifferTimeoutSeconds = 18
        )
    }
    val dualSubtitleManager = remember { DualSubtitleManager(context) }
    val castManager = remember { ZenithCastManager(context) }

    var localPlayerView by remember { mutableStateOf<PlayerView?>(null) }
    var currentTitle by remember { mutableStateOf(spec.title) }
    var currentSeason by remember { mutableIntStateOf(spec.season) }
    var currentEpisode by remember { mutableIntStateOf(spec.episode) }
    var currentEpisodeTitle by remember { mutableStateOf(spec.episodeTitle) }
    var currentVegaStreamLink by remember { mutableStateOf(spec.vegaStreamLink) }
    var retryNonce by remember { mutableIntStateOf(0) }

    var multiProviderStreams by remember { mutableStateOf(spec.initialStreamsPool) }
    var preservePositionOnSwitch by remember { mutableStateOf(false) }
    var pendingResumePositionMs by remember { mutableLongStateOf(0L) }
    val failedStreamUrls = remember { ConcurrentHashMap.newKeySet<String>() }
    val refreshedStreamUrls = remember { ConcurrentHashMap.newKeySet<String>() }
    val refreshedStartupSlots = remember { ConcurrentHashMap.newKeySet<String>() }
    val embedTriedEpisodes = remember { ConcurrentHashMap<Pair<Int, Int>, MutableSet<String>>() }
    var pendingRefreshUrl by remember { mutableStateOf<String?>(null) }

    // Modal state
    var showCastDialog by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showAutoTranslateDialog by remember { mutableStateOf(false) }
    var showSearchSubtitlesDialog by remember { mutableStateOf(false) }
    var showEpisodesDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showVideoEnhanceDialog by remember { mutableStateOf(false) }
    var showWatchTogetherDialog by remember { mutableStateOf(false) }
    var currentAspectRatioMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }

    var cachedSubtitles by remember { mutableStateOf<List<SubtitleItem>>(emptyList()) }
    var onlineSubtitlesRevealed by remember(spec.tmdbId, spec.isTv, currentSeason, currentEpisode) {
        mutableStateOf(false)
    }
    var isLoadingOnlineSubtitles by remember(spec.tmdbId, spec.isTv, currentSeason, currentEpisode) {
        mutableStateOf(false)
    }

    val saveWatchProgress: () -> Unit = remember(spec.tmdbId, spec.isTv, spec.lockedProviderId) {
        {
            val pos = playerEngine.currentPlaybackPositionMs().coerceAtLeast(playerEngine.uiState.value.currentPositionMs)
            val duration = playerEngine.uiState.value.durationMs
            val activeLink = currentVegaStreamLink?.takeIf { it.isNotBlank() }
            if (pos > 5_000L && (spec.tmdbId > 0 || (spec.lockedProviderId != null && activeLink != null))) {
                val saveTitle = if (spec.lockedProviderId != null) spec.cleanTitle else currentTitle
                val item = WatchProgressItem(
                    tmdbId = spec.tmdbId,
                    title = saveTitle,
                    posterUrl = spec.posterUrl,
                    backdropUrl = spec.backdropUrl,
                    isTv = spec.isTv,
                    season = currentSeason,
                    episode = currentEpisode,
                    episodeTitle = currentEpisodeTitle,
                    lastPositionMs = pos,
                    durationMs = duration,
                    providerId = spec.lockedProviderId,
                    providerStreamLink = activeLink,
                    providerPostLink = spec.providerPostLink,
                    providerStreamType = spec.vegaStreamType,
                    totalEpisodes = spec.totalEpisodes.coerceAtLeast(1)
                )
                WatchProgressRepository.getInstance(context).saveProgress(item)
                com.oam.zenithmovies.ai.OnDeviceRecommendationEngine
                    .getInstance(context)
                    .recordWatchProgressSignal(item)
            }
        }
    }

    val closeInlinePlayer: () -> Unit = {
        saveWatchProgress()
        playerEngine.player?.pause()
        streamingEngine.stop()
        onClose()
    }

    val handleBackNavigation: () -> Unit = {
        if (isFullscreenLandscape) {
            onToggleFullscreen()
        } else {
            closeInlinePlayer()
        }
    }

    BackHandler {
        handleBackNavigation()
    }

    // Wire engine callbacks once
    LaunchedEffect(playerEngine) {
        playerEngine.onActivePlayerChanged = { newPlayer, _ ->
            localPlayerView?.let { pv ->
                if (pv.player !== newPlayer) {
                    pv.player = newPlayer
                }
                pv.videoSurfaceView?.requestLayout()
                pv.requestLayout()
            }
        }
        playerEngine.onPositionUpdate = { pos ->
            dualSubtitleManager.updatePlaybackPosition(pos, playerEngine.uiState.value.subtitleDelayMs)
        }
        playerEngine.onEmbeddedCueReceived = { cueText ->
            dualSubtitleManager.updateEmbeddedPrimaryCue(cueText)
        }
        playerEngine.onEmbeddedTrackSelected = {
            dualSubtitleManager.setPrimaryTrack(null)
            dualSubtitleManager.updateEmbeddedPrimaryCue(null)
        }
        playerEngine.onSubtitleTracksCleared = {
            dualSubtitleManager.setPrimaryTrack(null)
            dualSubtitleManager.updateEmbeddedPrimaryCue(null)
        }
        playerEngine.onParsedSubtitleLoaded = { track ->
            if (dualSubtitleManager.state.value.mode == SubtitleMode.OFF) {
                dualSubtitleManager.setOriginalOnly()
            }
            dualSubtitleManager.setPrimaryTrack(track)
            dualSubtitleManager.updatePlaybackPosition(
                playerEngine.uiState.value.currentPositionMs,
                playerEngine.uiState.value.subtitleDelayMs
            )
        }
    }

    // Autosave progress every 6 seconds while active
    LaunchedEffect(playerEngine) {
        while (isActive) {
            delay(6_000L)
            saveWatchProgress()
        }
    }

    // Handle Lifecycle pause/resume (including seamless handback from Landscape PlayerActivity) & disposal
    DisposableEffect(lifecycleOwner, spec.tmdbId, spec.isTv, spec.lockedProviderId) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    saveWatchProgress()
                    playerEngine.player?.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    val returned = PlayerActivity.consumeInlineReturnState(
                        tmdbId = spec.tmdbId,
                        isTv = spec.isTv,
                        lockedProviderId = spec.lockedProviderId
                    )
                    if (returned != null) {
                        if (returned.season != currentSeason || returned.episode != currentEpisode) {
                            currentSeason = returned.season
                            currentEpisode = returned.episode
                            currentEpisodeTitle = returned.episodeTitle
                            returned.providerStreamLink?.let { currentVegaStreamLink = it }
                            val epLabel = if (spec.isTv) " (S${returned.season}:E${returned.episode})" else ""
                            val epSuffix = returned.episodeTitle?.takeIf { it.isNotBlank() }?.let { " - $it" }.orEmpty()
                            currentTitle = "${spec.cleanTitle}$epLabel$epSuffix"
                            onEpisodeChanged?.invoke(returned.season, returned.episode)
                        }
                        if (returned.positionMs > 0L) {
                            playerEngine.initialResumePositionMs = returned.positionMs
                        }
                        val retStream = returned.stream
                        val activeStream = (streamingEngine.playbackState.value as? PlaybackState.PlayingNative)?.stream
                        if (retStream != null && retStream.url != activeStream?.url) {
                            preservePositionOnSwitch = returned.positionMs > 0L
                            streamingEngine.handleCapturedStream(retStream)
                        } else if (returned.positionMs > 0L) {
                            playerEngine.seekTo(returned.positionMs)
                            playerEngine.recoverIfNeeded(autoPlay = false)
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            saveWatchProgress()
            castManager.release()
            playerEngine.player?.pause()
            streamingEngine.stop()
            playerEngine.release()
        }
    }

    // Apply requested spec updates (e.g., tapping Start Over, Resume, or another Episode while open)
    LaunchedEffect(spec.requestKey, spec.season, spec.episode, spec.vegaStreamLink, spec.startPositionMs) {
        currentSeason = spec.season
        currentEpisode = spec.episode
        currentEpisodeTitle = spec.episodeTitle
        currentTitle = spec.title
        currentVegaStreamLink = spec.vegaStreamLink
        failedStreamUrls.clear()
        refreshedStreamUrls.clear()
        refreshedStartupSlots.clear()
        pendingRefreshUrl = null
        dualSubtitleManager.turnOff()
        cachedSubtitles = emptyList()

        playerEngine.player?.stop()
        pendingResumePositionMs = spec.startPositionMs.coerceAtLeast(0L)
        playerEngine.initialResumePositionMs = pendingResumePositionMs
        preservePositionOnSwitch = false

        val initialPool = buildList {
            spec.initialStream?.takeIf { it.url.startsWith("http", ignoreCase = true) }?.let { add(it) }
            addAll(spec.initialStreamsPool.filter { it.url.startsWith("http", ignoreCase = true) })
        }.distinctBy { it.url }
        multiProviderStreams = initialPool

        val instantTarget = spec.initialStream?.takeIf { it.url.startsWith("http", ignoreCase = true) }
            ?: initialPool.firstOrNull()
        if (instantTarget != null) {
            streamingEngine.handleCapturedStream(instantTarget)
        } else {
            streamingEngine.setResolving("Connecting to fastest cloud server...")
        }
    }

    val currentSeasonEpisodeCount = remember(spec.seasonEpisodesMap, spec.tvSeasons, currentSeason, spec.totalEpisodes) {
        spec.seasonEpisodesMap[currentSeason]?.size?.takeIf { it > 0 }
            ?: spec.tvSeasons.firstOrNull { it.seasonNumber == currentSeason }?.episodeCount?.takeIf { it > 0 }
            ?: spec.totalEpisodes
    }
    val hasNextSeason = remember(spec.tvSeasons, currentSeason) {
        spec.tvSeasons.any { it.seasonNumber > currentSeason && (it.episodeCount ?: 1) > 0 }
    }
    val hasNextEpisode = remember(spec.isTv, currentEpisode, currentSeasonEpisodeCount, hasNextSeason) {
        spec.isTv && (currentEpisode < currentSeasonEpisodeCount || hasNextSeason)
    }

    val switchToEpisode: (Int, Int, String?) -> Unit = { targetSeason, targetEpisode, epNameOverride ->
        saveWatchProgress()
        playerEngine.player?.stop()
        playerEngine.initialResumePositionMs = 0L
        dualSubtitleManager.turnOff()
        cachedSubtitles = emptyList()
        multiProviderStreams = emptyList()
        failedStreamUrls.clear()
        refreshedStreamUrls.clear()
        pendingRefreshUrl = null

        val epName = epNameOverride
            ?: spec.seasonEpisodesMap[targetSeason]?.firstOrNull { it.episodeNumber == targetEpisode }?.name
        currentSeason = targetSeason
        currentEpisode = targetEpisode
        currentEpisodeTitle = epName?.takeIf { it.isNotBlank() } ?: "Episode $targetEpisode"
        val epLabel = "S${targetSeason}:E${targetEpisode}"
        val epSuffix = epName?.takeIf { it.isNotBlank() }?.let { " - $it" }.orEmpty()
        currentTitle = "${spec.cleanTitle} ($epLabel)$epSuffix"
        onEpisodeChanged?.invoke(targetSeason, targetEpisode)

        if (spec.lockedProviderId != null) {
            val group = spec.providerSeasonGroups[targetSeason]
            val cachedEp = group?.directLinks?.getOrNull(targetEpisode - 1)
            if (cachedEp != null) {
                currentVegaStreamLink = cachedEp.link
            } else {
                coroutineScope.launch(Dispatchers.IO) {
                    val eps = if (group != null && group.episodesLink.isNotBlank()) {
                        runCatching { VegaProviderRepository.getEpisodes(spec.lockedProviderId, group.episodesLink) }
                            .getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                    val target = ProviderEpisodeMapper.findEpisodeForTarget(eps, targetEpisode)
                    withContext(Dispatchers.Main) {
                        if (target != null) {
                            currentVegaStreamLink = target.link
                        } else {
                            OttMirrorClient.OttProvider.fromId(spec.lockedProviderId)?.let { ott ->
                                val baseId = (spec.providerPostLink ?: currentVegaStreamLink.orEmpty())
                                    .substringBefore("|")
                                    .trim()
                                val encodedTitle = runCatching {
                                    java.net.URLEncoder.encode(spec.cleanTitle, "UTF-8")
                                }.getOrDefault(spec.cleanTitle)
                                currentVegaStreamLink = "$baseId|${ott.prefix}|$encodedTitle|$targetSeason|$targetEpisode"
                            }
                        }
                    }
                }
            }
        }
        streamingEngine.setResolving("Connecting to fastest cloud server...")
    }

    val triggerNextEpisode: () -> Unit = {
        if (currentEpisode < currentSeasonEpisodeCount) {
            switchToEpisode(currentSeason, currentEpisode + 1, null)
        } else {
            val nextSeasonObj = spec.tvSeasons.firstOrNull { it.seasonNumber > currentSeason && (it.episodeCount ?: 1) > 0 }
            if (nextSeasonObj != null) {
                switchToEpisode(nextSeasonObj.seasonNumber, 1, null)
            }
        }
    }

    val playbackState by streamingEngine.playbackState.collectAsState()
    val playerUiState by playerEngine.uiState.collectAsState()
    val castSessionState by castManager.state.collectAsState()
    val activePlayer by playerEngine.activePlayerState.collectAsState()
    val isDarkTheme = ZenithTheme.colors.isDark

    val inlineActiveEpisodeDto = remember(spec.seasonEpisodesMap, currentSeason, currentEpisode) {
        spec.seasonEpisodesMap[currentSeason]?.firstOrNull { it.episodeNumber == currentEpisode }
    }
    val hasInlineModalOpen = showServerDialog || showAudioDialog || showSubtitleDialog ||
        showAutoTranslateDialog || showSearchSubtitlesDialog || showSpeedDialog ||
        showVideoEnhanceDialog || showEpisodesDialog || showCastDialog || showWatchTogetherDialog
    val inlineXRayController = rememberPlayerXRayController(
        tmdbId = spec.tmdbId,
        isTv = spec.isTv,
        cleanTitle = spec.cleanTitle,
        season = currentSeason,
        episode = currentEpisode,
        episodeDto = inlineActiveEpisodeDto,
        episodeTitleFallback = currentEpisodeTitle,
        lockedProviderId = spec.lockedProviderId,
        isLandscape = isFullscreenLandscape,
        isInPip = false,
        isLiveTv = false,
        isTrailer = false,
        isLocked = false,
        isPlaybackActive = playbackState is PlaybackState.PlayingNative,
        hasOtherModalOpen = hasInlineModalOpen,
        uiState = playerUiState
    )

    InlineFullscreenOrientationEffect(
        isFullscreenLandscape = isFullscreenLandscape,
        keepScreenOn = playerUiState.isPlaying || isFullscreenLandscape,
        isDarkTheme = isDarkTheme
    )

    val currentWatchTogetherMedia = remember(
        spec.tmdbId,
        currentTitle,
        spec.cleanTitle,
        spec.isTv,
        currentSeason,
        currentEpisode,
        currentEpisodeTitle,
        spec.lockedProviderId,
        currentVegaStreamLink
    ) {
        com.oam.zenithmovies.watchtogether.WatchTogetherMediaPayload(
            tmdbId = spec.tmdbId,
            title = currentTitle,
            cleanTitle = spec.cleanTitle,
            isTv = spec.isTv,
            season = currentSeason,
            episode = currentEpisode,
            episodeTitle = currentEpisodeTitle,
            totalEpisodes = spec.totalEpisodes,
            posterUrl = spec.posterUrl,
            backdropUrl = spec.backdropUrl,
            imdbId = spec.imdbId,
            releaseYear = spec.releaseYear,
            lockedProviderId = spec.lockedProviderId,
            providerPostLink = spec.providerPostLink,
            vegaStreamLink = currentVegaStreamLink,
            vegaStreamType = spec.vegaStreamType
        )
    }
    val wtManager = com.oam.zenithmovies.watchtogether.RememberWatchTogetherPlayerSync(
        playerEngine = playerEngine,
        currentMedia = currentWatchTogetherMedia,
        hasPlaybackStarted = playerEngine.hasStartedPlayback || (playbackState is PlaybackState.PlayingNative && playerUiState.durationMs > 0L),
        isPlaying = playerUiState.isPlaying,
        currentPositionMs = playerUiState.currentPositionMs,
        playbackSpeed = playerUiState.playbackSpeed,
        initialSpecPositionMs = spec.startPositionMs,
        onRemoteEpisodeSwitch = { sNum, eNum, epName ->
            if (sNum != currentSeason || eNum != currentEpisode) {
                switchToEpisode(sNum, eNum, epName)
            }
        },
        onRemoteTitleSwitch = { nextMedia, targetPosMs ->
            val wasLandscape = isFullscreenLandscape
            closeInlinePlayer()
            launchWatchTogetherPlayerActivity(
                context = context,
                media = nextMedia,
                startPositionMs = targetPosMs,
                startInLandscape = wasLandscape
            )
        },
        onRoomEnded = {
            playerEngine.player?.pause()
        }
    )
    val wtRoomState by wtManager.uiState.collectAsState()

    // Clear initial resume target once playback successfully seeks near it
    LaunchedEffect(playerUiState.currentPositionMs, pendingResumePositionMs) {
        val target = pendingResumePositionMs
        if (target > 0L && playerUiState.currentPositionMs >= (target - 2_000L).coerceAtLeast(1_000L)) {
            pendingResumePositionMs = 0L
        }
    }

    val availableStreams = remember(multiProviderStreams, currentSeason, currentEpisode) {
        val preferred = serverPrefMgr.getPreferredServer(spec.tmdbId, spec.isTv, currentSeason, currentEpisode)
        val userAudioPref = serverPrefMgr.getPreferredAudioLanguage().takeIf { it != "auto" }
        MultiProviderResolver.sortStreams(multiProviderStreams, preferred, preferredAudio = userAudioPref)
    }

    fun performStreamSwitch(targetStream: StreamItem, autoFallbackPool: List<StreamItem>) {
        // Reuse the active bound ExoPlayer & TextureView directly on manual server/quality switch
        // so video surface frames stay synchronized with audio without dual-decoder surface stalls.
        val livePos = playerEngine.currentPlaybackPositionMs().coerceAtLeast(playerEngine.uiState.value.currentPositionMs)
        playerEngine.cancelPendingSeamlessSwitch()
        pendingRefreshUrl = null
        playerEngine.setExternalRefreshInProgress(false)
        failedStreamUrls.remove(targetStream.url)
        RemoteSourceFailures.clearUrl(targetStream.url)
        if (spec.tmdbId > 0) {
            serverPrefMgr.savePreferredServer(
                tmdbId = spec.tmdbId,
                isTv = spec.isTv,
                season = currentSeason,
                episode = currentEpisode,
                stream = targetStream
            )
        }
        pendingResumePositionMs = 0L
        preservePositionOnSwitch = false
        playerEngine.playStream(
            stream = targetStream,
            preservePosition = false,
            initialPositionMs = livePos,
            forceReload = true
        )
        streamingEngine.handleCapturedStream(targetStream)
        ZenithToastManager.show(context, "Switched to ${targetStream.serverName}")
    }

    // Wire mirror failover & stream refresh
    LaunchedEffect(availableStreams, currentSeason, currentEpisode) {
        playerEngine.onStreamPlaybackFailed = failover@{ failedStream ->
            val activeStream = (streamingEngine.playbackState.value as? PlaybackState.PlayingNative)?.stream
            if (activeStream != null && activeStream.url != failedStream.url) {
                return@failover true
            }
            if (pendingRefreshUrl == failedStream.url) {
                return@failover true
            }
            playerEngine.setExternalRefreshInProgress(false)
            failedStreamUrls.add(failedStream.url)
            if (spec.tmdbId > 0) {
                StreamCacheManager.removeStream(spec.tmdbId, spec.isTv, currentSeason, currentEpisode, failedStream.url)
            }
            val eligible = availableStreams.filterNot { RemoteSourceFailures.isHostUnreachable(it.url) }
            val candidatePool = if (eligible.isNotEmpty()) eligible else availableStreams
            val nextUrl = StreamErrorRecoveryPolicy.selectNextFailoverCandidateUrl(
                availableUrls = candidatePool.map { it.url to it.serverName },
                failedUrls = failedStreamUrls,
                urlQualities = candidatePool.associate { it.url to it.qualityBadge },
                preferredQualityBadge = failedStream.qualityBadge
            )
            val nextCandidate = availableStreams.firstOrNull { it.url == nextUrl }
            val maxFailovers = if (playerEngine.hasStartedPlayback) 2 else 4
            if (nextCandidate != null && failedStreamUrls.size <= maxFailovers) {
                RemoteSourceFailures.clearUrl(nextCandidate.url)
                ZenithToastManager.show(context, "Switching to mirror: ${nextCandidate.serverName}...")
                preservePositionOnSwitch = true
                streamingEngine.handleCapturedStream(nextCandidate)
                true
            } else {
                ZenithToastManager.show(context, "Playback error on ${failedStream.serverName}. Try switching servers.")
                playerEngine.showPlaybackError("Playback error on ${failedStream.serverName}. Select another server or retry.")
                false
            }
        }
    }

    // Prefetch external online subtitles
    LaunchedEffect(spec.tmdbId, spec.isTv, currentSeason, currentEpisode) {
        if (spec.tmdbId <= 0) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching {
                val subs = SubtitleRepository.fetchSubtitles(
                    tmdbId = spec.tmdbId,
                    isTv = spec.isTv,
                    season = currentSeason,
                    episode = currentEpisode
                )
                if (subs.isNotEmpty()) {
                    cachedSubtitles = subs
                    if (onlineSubtitlesRevealed) {
                        playerEngine.setAvailableSubtitles(subs)
                    }
                }
            }
        }
    }

    // Resolve streams in background when none pre-warmed or when switching episode / retrying
    LaunchedEffect(spec.tmdbId, spec.isTv, currentSeason, currentEpisode, spec.lockedProviderId, currentVegaStreamLink, retryNonce) {
        val activeLink = currentVegaStreamLink
        withContext(Dispatchers.IO) {
            try {
                if (spec.lockedProviderId != null && !activeLink.isNullOrBlank()) {
                    val cachedProv = StreamCacheManager.getProviderStreams(spec.lockedProviderId, activeLink)
                    val ottProvider = OttMirrorClient.OttProvider.fromId(spec.lockedProviderId)
                    val userAudio = serverPrefMgr.getPreferredAudioLanguage().takeIf { it != "auto" }
                    val rawStreams = if (!cachedProv.isNullOrEmpty()) {
                        cachedProv
                    } else {
                        withTimeoutOrNull(if (ottProvider != null) 14_000L else 42_000L) {
                            if (ottProvider != null) {
                                VegaProviderRepository.getStreamsFast(
                                    providerId = spec.lockedProviderId,
                                    link = activeLink,
                                    type = spec.vegaStreamType,
                                    fallbackTitle = spec.cleanTitle,
                                    maxHandshakeWaitMs = 9_500L
                                )
                            } else {
                                VegaProviderRepository.getStreams(
                                    providerId = spec.lockedProviderId,
                                    link = activeLink,
                                    type = spec.vegaStreamType,
                                    fallbackTitle = spec.cleanTitle
                                )
                            }
                        }?.also { fetched ->
                            if (fetched.isNotEmpty()) {
                                StreamCacheManager.putProviderStreams(spec.lockedProviderId, activeLink, fetched)
                            }
                        }
                    }
                    var usedCloudFallback = false
                    val initialPlayable = rawStreams.orEmpty().filter {
                        it.url.startsWith("http://", ignoreCase = true) ||
                            it.url.startsWith("https://", ignoreCase = true)
                    }
                    val finalStreams = if (initialPlayable.isNotEmpty() || ottProvider == null) {
                        initialPlayable
                    } else {
                        // Give an in-flight OTT session refresh or security verification dialog a fair window to finish before falling back
                        var syncWaitedMs = 0L
                        var showedVerifyStatus = false
                        while ((com.oam.zenithmovies.core.network.WafResolver.activeChallenge.value != null && syncWaitedMs < 35_000L) ||
                            (OttMirrorClient.isSessionRefreshActive() && syncWaitedMs < 14_000L)
                        ) {
                            if (!showedVerifyStatus) {
                                showedVerifyStatus = true
                                withContext(Dispatchers.Main) {
                                    streamingEngine.updateResolvingStatus("Verifying OTT Mirror session...")
                                }
                            }
                            delay(500L)
                            syncWaitedMs += 500L
                        }
                        val postWafOtt = if (syncWaitedMs > 0L) {
                            withTimeoutOrNull(6_000L) {
                                VegaProviderRepository.getStreamsFast(
                                    providerId = spec.lockedProviderId,
                                    link = activeLink,
                                    type = spec.vegaStreamType,
                                    fallbackTitle = spec.cleanTitle,
                                    maxHandshakeWaitMs = 2_000L
                                )
                            }.orEmpty().filter {
                                it.url.startsWith("http://", ignoreCase = true) ||
                                    it.url.startsWith("https://", ignoreCase = true)
                            }.also { fetched ->
                                if (fetched.isNotEmpty()) {
                                    StreamCacheManager.putProviderStreams(spec.lockedProviderId, activeLink, fetched)
                                }
                            }
                        } else {
                            emptyList()
                        }
                        if (postWafOtt.isNotEmpty()) {
                            postWafOtt
                        } else {
                            usedCloudFallback = true
                            val cachedOttTmdbId = OttMirrorClient.getCachedTmdbId(ottProvider, activeLink)
                                ?: OttMirrorClient.getCachedTmdbId(ottProvider, spec.providerPostLink.orEmpty())
                                ?: spec.tmdbId
                            withContext(Dispatchers.Main) {
                                streamingEngine.updateResolvingStatus("Session syncing — checking fast cloud mirrors...")
                            }
                            withTimeoutOrNull(28_000L) {
                                MultiProviderResolver.resolveAllStreams(
                                    tmdbId = cachedOttTmdbId,
                                    initialTitle = spec.cleanTitle,
                                    isTv = spec.isTv,
                                    season = currentSeason,
                                    episode = currentEpisode,
                                    imdbId = spec.imdbId,
                                    releaseYear = spec.releaseYear,
                                    preferredAudio = userAudio,
                                    includeBackgroundEmbeds = true,
                                    bypassOttMirrorMode = true,
                                    onStatusUpdate = { status ->
                                        coroutineScope.launch(Dispatchers.Main) {
                                            streamingEngine.updateResolvingStatus(status)
                                        }
                                    },
                                    onFirstStream = { first ->
                                        coroutineScope.launch(Dispatchers.Main) {
                                            if (streamingEngine.playbackState.value !is PlaybackState.PlayingNative) {
                                                streamingEngine.handleCapturedStream(first)
                                            }
                                        }
                                    },
                                    onStreamsUpdated = { updated ->
                                        coroutineScope.launch(Dispatchers.Main) {
                                            multiProviderStreams = (multiProviderStreams + updated).distinctBy { it.url }
                                        }
                                    }
                                )
                            }.orEmpty().filter {
                                it.url.startsWith("http://", ignoreCase = true) ||
                                    it.url.startsWith("https://", ignoreCase = true)
                            }
                        }
                    }
                    withContext(Dispatchers.Main) {
                        if (finalStreams.isNotEmpty()) {
                            val sorted = MultiProviderResolver.sortStreams(finalStreams, preferredAudio = userAudio)
                            multiProviderStreams = (multiProviderStreams + sorted).distinctBy { it.url }
                            if (streamingEngine.playbackState.value !is PlaybackState.PlayingNative) {
                                val target = if (!usedCloudFallback) {
                                    StreamFastArbiter.findFastestHealthyStream(sorted, userAudio, failedStreamUrls)
                                        ?: sorted.first()
                                } else {
                                    sorted.first()
                                }
                                streamingEngine.handleCapturedStream(target)
                            }
                        } else if (streamingEngine.playbackState.value !is PlaybackState.PlayingNative) {
                            val providerName = CatalogProviderManager.getProviderInfo(spec.lockedProviderId)?.displayName
                                ?: spec.lockedProviderId
                            streamingEngine.setError("No playable streams found on $providerName.")
                        }
                    }
                    return@withContext
                }

                // MultiProvider TMDB resolution
                val cached = if (spec.tmdbId > 0) {
                    StreamCacheManager.get(spec.tmdbId, spec.isTv, currentSeason, currentEpisode).orEmpty()
                } else emptyList()
                if (cached.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        multiProviderStreams = (multiProviderStreams + cached).distinctBy { it.url }
                        if (streamingEngine.playbackState.value !is PlaybackState.PlayingNative) {
                            val userAudio = serverPrefMgr.getPreferredAudioLanguage().takeIf { it != "auto" }
                            val sorted = MultiProviderResolver.sortStreams(
                                cached,
                                serverPrefMgr.getPreferredServer(spec.tmdbId, spec.isTv, currentSeason, currentEpisode),
                                userAudio
                            )
                            val target = StreamFastArbiter.findFastestHealthyStream(sorted, userAudio, failedStreamUrls)
                                ?: sorted.first()
                            streamingEngine.handleCapturedStream(target)
                        }
                    }
                    return@withContext
                }

                val preferred = serverPrefMgr.getPreferredServer(spec.tmdbId, spec.isTv, currentSeason, currentEpisode)
                val userAudio = serverPrefMgr.getPreferredAudioLanguage().takeIf { it != "auto" }
                val finalStreams = withTimeoutOrNull(55_000L) {
                    MultiProviderResolver.resolveAllStreams(
                        tmdbId = spec.tmdbId,
                        initialTitle = spec.cleanTitle,
                        isTv = spec.isTv,
                        season = currentSeason,
                        episode = currentEpisode,
                        imdbId = spec.imdbId,
                        releaseYear = spec.releaseYear,
                        preferredServer = preferred,
                        preferredAudio = userAudio,
                        includeBackgroundEmbeds = true,
                        onStatusUpdate = { status ->
                            coroutineScope.launch(Dispatchers.Main) {
                                streamingEngine.updateResolvingStatus(status)
                            }
                        },
                        onFirstStream = { first ->
                            coroutineScope.launch(Dispatchers.Main) {
                                if (streamingEngine.playbackState.value !is PlaybackState.PlayingNative) {
                                    streamingEngine.handleCapturedStream(first)
                                }
                            }
                        },
                        onStreamsUpdated = { updated ->
                            coroutineScope.launch(Dispatchers.Main) {
                                multiProviderStreams = (multiProviderStreams + updated).distinctBy { it.url }
                            }
                        }
                    )
                }
                withContext(Dispatchers.Main) {
                    if (finalStreams.isNullOrEmpty() && streamingEngine.playbackState.value !is PlaybackState.PlayingNative) {
                        val msg = when {
                            spec.isUnreleased -> spec.releaseDateLabel?.let {
                                "This title hasn't been released yet (Releases $it)."
                            } ?: "This title has not been released yet."
                            finalStreams == null -> "Stream search timed out. Please retry."
                            else -> "No playable streams found for this title."
                        }
                        streamingEngine.setError(msg)
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                withContext(Dispatchers.Main) {
                    if (streamingEngine.playbackState.value !is PlaybackState.PlayingNative) {
                        streamingEngine.setError("Failed to connect to streaming servers: ${e.message}")
                    }
                }
            }
        }
    }

    // Collect late background embed streams
    LaunchedEffect(spec.tmdbId, spec.isTv, currentSeason, currentEpisode) {
        MultiProviderResolver.backgroundStreamUpdates.collect { update ->
            if (update.tmdbId == spec.tmdbId &&
                update.isTv == spec.isTv &&
                update.season == currentSeason &&
                update.episode == currentEpisode &&
                update.streams.isNotEmpty()
            ) {
                val merged = (multiProviderStreams + update.streams).distinctBy { it.url }
                if (merged.size != multiProviderStreams.size) {
                    multiProviderStreams = merged
                }
            }
        }
    }

    val localVideoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
            val fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "Local Video"
            val localStream = StreamItem(
                url = uri.toString(),
                title = fileName,
                serverName = "Local video ($fileName)",
                qualityBadge = "Local",
                audioInfo = "Multi-Audio",
                providerId = "local",
                providerName = "Device Storage",
                mediaType = com.oam.zenithmovies.streaming.model.StreamMediaType.PROGRESSIVE,
                isDirectFile = true
            )
            multiProviderStreams = (listOf(localStream) + multiProviderStreams).distinctBy { it.url }
            streamingEngine.handleCapturedStream(localStream)
        }
    }

    val subtitleFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    var displayName = "Custom Subtitle"
                    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (nameIdx != -1 && cursor.moveToFirst()) {
                            displayName = cursor.getString(nameIdx) ?: displayName
                        }
                    }
                    val inputStream = context.contentResolver.openInputStream(uri)
                    if (inputStream != null) {
                        val dir = java.io.File(context.cacheDir, "subtitles").apply { mkdirs() }
                        val ext = if (displayName.endsWith(".vtt", ignoreCase = true)) "vtt" else "srt"
                        val targetFile = java.io.File(dir, "local_${System.currentTimeMillis()}.$ext")
                        targetFile.outputStream().use { out -> inputStream.copyTo(out) }
                        val subItem = SubtitleItem(
                            url = android.net.Uri.fromFile(targetFile).toString(),
                            language = "und",
                            label = displayName,
                            mimeType = if (ext == "vtt") {
                                androidx.media3.common.MimeTypes.TEXT_VTT
                            } else {
                                androidx.media3.common.MimeTypes.APPLICATION_SUBRIP
                            },
                            source = com.oam.zenithmovies.streaming.model.SubtitleSource.LOCAL,
                            releaseName = displayName
                        )
                        val cues = SubtitleParser.parse(targetFile)
                        val parsed = ParsedSubtitleTrack(
                            id = subItem.url,
                            label = displayName,
                            language = "en",
                            cues = cues
                        )
                        withContext(Dispatchers.Main) {
                            dualSubtitleManager.setPrimaryTrack(parsed)
                            playerEngine.addCustomSubtitle(subItem, autoSelect = true)
                            ZenithToastManager.show(context, "Added: $displayName")
                        }
                    }
                } catch (_: Exception) {
                    withContext(Dispatchers.Main) {
                        ZenithToastManager.show(context, "Failed to load subtitle file")
                    }
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        when (val state = playbackState) {
            is PlaybackState.PlayingNative -> {
                LaunchedEffect(state.stream) {
                    val shouldPreserve = preservePositionOnSwitch && playerEngine.hasStartedPlayback
                    preservePositionOnSwitch = false
                    val initialTargetMs = if (!shouldPreserve && pendingResumePositionMs > 0L) {
                        pendingResumePositionMs
                    } else {
                        0L
                    }
                    playerEngine.playStream(
                        stream = state.stream,
                        preservePosition = shouldPreserve,
                        initialPositionMs = initialTargetMs
                    )
                    if (spec.tmdbId > 0 || spec.cleanTitle.isNotBlank()) {
                        com.oam.zenithmovies.ai.OnDeviceRecommendationEngine.getInstance(context)
                            .recordInteraction(
                                tmdbId = spec.tmdbId,
                                title = spec.cleanTitle,
                                isTv = spec.isTv,
                                isWatchAnchored = true,
                                weightIncrement = 1.35
                            )
                    }
                    val initialSubs = SubtitleRepository.filterVisibleExternalSubtitles(
                        streamSubtitles = state.stream.subtitles,
                        localSubtitles = emptyList(),
                        onlineSubtitles = cachedSubtitles,
                        includeOnlineSubtitles = onlineSubtitlesRevealed
                    )
                    if (initialSubs.isNotEmpty()) {
                        playerEngine.setAvailableSubtitles(initialSubs)
                    }
                }

                val sharpenEnabled = appearanceConfig.videoSharpeningEnabled
                val sharpenLevel = VideoSharpenLevel.fromId(appearanceConfig.videoSharpeningLevel)
                val ambilightEnabled = appearanceConfig.cinemaAmbilightEnabled
                val ambilightLevel = CinemaAmbilightLevel.fromId(appearanceConfig.cinemaAmbilightLevel)
                val ambilightEdgesState = remember { mutableStateOf(AmbilightEdgeColors()) }
                val dualState by dualSubtitleManager.state.collectAsState()
                var controlsVisible by remember { mutableStateOf(true) }
                val videoBackdrop = rememberLayerBackdrop()

                LaunchedEffect(playerUiState.subtitleDelayMs) {
                    dualSubtitleManager.updatePlaybackPosition(
                        playerEngine.uiState.value.currentPositionMs,
                        playerUiState.subtitleDelayMs
                    )
                }

                LaunchedEffect(sharpenEnabled, sharpenLevel, localPlayerView, activePlayer) {
                    playerEngine.setVideoShaderConfig(sharpenEnabled, sharpenLevel)
                    VideoShaderEnhancer.applySurfaceSharpenEffect(
                        videoSurfaceView = localPlayerView?.videoSurfaceView,
                        enabled = sharpenEnabled,
                        level = sharpenLevel
                    )
                }

                LaunchedEffect(ambilightEnabled, ambilightLevel, playerUiState.isPlaying, localPlayerView) {
                    if (!ambilightEnabled) {
                        ambilightEdgesState.value = AmbilightEdgeColors()
                        return@LaunchedEffect
                    }
                    val reusableBitmap = android.graphics.Bitmap.createBitmap(
                        VideoShaderEnhancer.SAMPLE_GRID_WIDTH,
                        VideoShaderEnhancer.SAMPLE_GRID_HEIGHT,
                        android.graphics.Bitmap.Config.ARGB_8888
                    )
                    val pixelBuf = IntArray(
                        VideoShaderEnhancer.SAMPLE_GRID_WIDTH * VideoShaderEnhancer.SAMPLE_GRID_HEIGHT
                    )
                    try {
                        while (isActive) {
                            if (playerUiState.isPlaying) {
                                val tv = localPlayerView?.videoSurfaceView as? TextureView
                                val sampled = VideoShaderEnhancer.sampleTextureViewEdges(
                                    textureView = tv,
                                    reusableBitmap = reusableBitmap,
                                    pixelBuffer = pixelBuf,
                                    previousEdges = ambilightEdgesState.value,
                                    level = ambilightLevel
                                )
                                if (sampled != null) {
                                    ambilightEdgesState.value = sampled
                                }
                            }
                            delay(75L)
                        }
                    } finally {
                        reusableBitmap.recycle()
                    }
                }

                val displayStreams = remember(availableStreams, state.stream) {
                    if (availableStreams.any { it.url == state.stream.url }) availableStreams
                    else listOf(state.stream) + availableStreams
                }

                val isSubtitleActive = (playerUiState.selectedSubtitleTrackIndex >= 0) ||
                    (dualState.mode != SubtitleMode.OFF)

                val aspectRatioLabel = PlayerResizeHelper.resizeModeLabel(currentAspectRatioMode)

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .background(Color.Black)
                        .layerBackdrop(videoBackdrop)
                ) {
                    CinemaAmbilightGlowBackdrop(
                        enabled = ambilightEnabled,
                        edgeColorsState = ambilightEdgesState,
                        level = ambilightLevel,
                        modifier = Modifier.fillMaxSize()
                    )

                    AndroidView(
                        factory = { ctx ->
                            (LayoutInflater.from(ctx).inflate(R.layout.custom_texture_player_view, null) as PlayerView).apply {
                                localPlayerView = this
                                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                                setKeepContentOnPlayerReset(true)
                                player = activePlayer ?: playerEngine.player
                                PlayerResizeHelper.applyResizeMode(
                                    playerView = this,
                                    targetMode = currentAspectRatioMode,
                                    fallbackVideoWidth = playerUiState.activeVideoWidth,
                                    fallbackVideoHeight = playerUiState.activeVideoHeight
                                )
                                VideoShaderEnhancer.applySurfaceSharpenEffect(
                                    videoSurfaceView = videoSurfaceView,
                                    enabled = sharpenEnabled,
                                    level = sharpenLevel
                                )
                                subtitleView?.apply {
                                    setApplyEmbeddedStyles(false)
                                    setApplyEmbeddedFontSizes(false)
                                    setStyle(
                                        androidx.media3.ui.CaptionStyleCompat(
                                            android.graphics.Color.WHITE,
                                            android.graphics.Color.TRANSPARENT,
                                            android.graphics.Color.TRANSPARENT,
                                            androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                                            android.graphics.Color.BLACK,
                                            android.graphics.Typeface.DEFAULT_BOLD
                                        )
                                    )
                                    setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
                                    setBottomPaddingFraction(0.08f)
                                }
                            }
                        },
                        update = { pv ->
                            if (localPlayerView !== pv) {
                                localPlayerView = pv
                            }
                            val targetPlayer = activePlayer ?: playerEngine.player
                            if (pv.player !== targetPlayer) {
                                pv.player = targetPlayer
                            }
                            if (PlayerResizeHelper.needsResizeSync(pv, currentAspectRatioMode)) {
                                PlayerResizeHelper.applyResizeMode(
                                    playerView = pv,
                                    targetMode = currentAspectRatioMode,
                                    fallbackVideoWidth = playerUiState.activeVideoWidth,
                                    fallbackVideoHeight = playerUiState.activeVideoHeight
                                )
                            }
                            pv.subtitleView?.visibility = if (dualState.mode == SubtitleMode.OFF) {
                                android.view.View.VISIBLE
                            } else {
                                android.view.View.GONE
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    CinemaAmbilightEdgeBloomOverlay(
                        enabled = ambilightEnabled,
                        edgeColorsState = ambilightEdgesState,
                        level = ambilightLevel,
                        modifier = Modifier.fillMaxSize()
                    )

                    val switchStatusLabel = playerUiState.pendingSwitchLabel
                    if (isFullscreenLandscape && !switchStatusLabel.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.Black.copy(alpha = 0.65f),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .then(if (applyStatusBarInset) Modifier.statusBarsPadding() else Modifier)
                                .padding(top = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ZenithBufferingIndicator(accentColor = Color.White, size = 14.dp, compact = true)
                                Text(
                                    text = switchStatusLabel,
                                    color = Color.White,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    DualSubtitleOverlay(
                        state = dualState,
                        controlsVisible = controlsVisible
                    )

                    WatchTogetherPlayerHudOverlay(
                        roomState = wtRoomState,
                        isInlinePortrait = !isFullscreenLandscape,
                        onOpenSheet = { showWatchTogetherDialog = true }
                    )
                }

                LaunchedEffect(
                    isFullscreenLandscape,
                    currentAspectRatioMode,
                    localPlayerView,
                    activePlayer,
                    playerUiState.activeVideoWidth,
                    playerUiState.activeVideoHeight
                ) {
                    val pv = localPlayerView ?: return@LaunchedEffect
                    pv.subtitleView?.setFixedTextSize(
                        android.util.TypedValue.COMPLEX_UNIT_SP,
                        if (isFullscreenLandscape) 20f else 16f
                    )
                    PlayerResizeHelper.applyResizeMode(
                        playerView = pv,
                        targetMode = currentAspectRatioMode,
                        fallbackVideoWidth = playerUiState.activeVideoWidth,
                        fallbackVideoHeight = playerUiState.activeVideoHeight
                    )
                }

                NativePlayerControls(
                    title = currentTitle,
                    uiState = playerUiState,
                    backdrop = videoBackdrop,
                    activeServerName = state.stream.serverName,
                    activeQualityBadge = state.stream.qualityBadge,
                    activeAudioLabel = state.stream.audioInfo,
                    serverCount = displayStreams.size,
                    isTv = spec.isTv,
                    hasNextEpisode = hasNextEpisode,
                    isSubtitleActive = isSubtitleActive,
                    isCasting = castSessionState.connectedDevice != null,
                    castDeviceName = castSessionState.connectedDevice?.name,
                    aspectRatioLabel = aspectRatioLabel,
                    isVideoAiActive = sharpenEnabled || ambilightEnabled,
                    isLandscape = isFullscreenLandscape,
                    isInlinePortrait = !isFullscreenLandscape,
                    applyStatusBarInsetForInline = applyStatusBarInset && !isFullscreenLandscape,
                    showFullscreenToggle = true,
                    showPipButton = false,
                    onControlsVisibilityChanged = { controlsVisible = it },
                    onBackClick = handleBackNavigation,
                    onTogglePlayPause = {
                        if (wtRoomState.isActive && !wtRoomState.canLocalControl) {
                            ZenithToastManager.show(context, "Only the host can control playback right now")
                            wtManager.requestResync()
                        } else {
                            val willPlay = !playerUiState.isPlaying
                            val curPos = playerEngine.currentPlaybackPositionMs()
                            playerEngine.togglePlayPause()
                            if (willPlay) {
                                wtManager.notifyLocalPlay(curPos, playerUiState.playbackSpeed)
                            } else {
                                wtManager.notifyLocalPause(curPos, playerUiState.playbackSpeed)
                            }
                        }
                    },
                    onSeekTo = { targetMs ->
                        if (wtRoomState.isActive && !wtRoomState.canLocalControl) {
                            ZenithToastManager.show(context, "Only the host can seek right now")
                            wtManager.requestResync()
                        } else {
                            playerEngine.seekTo(targetMs)
                            wtManager.notifyLocalSeek(targetMs, playerUiState.isPlaying, playerUiState.playbackSpeed)
                        }
                    },
                    onSeekBy = { offsetMs ->
                        if (wtRoomState.isActive && !wtRoomState.canLocalControl) {
                            ZenithToastManager.show(context, "Only the host can skip right now")
                            wtManager.requestResync()
                        } else {
                            val targetMs = (playerEngine.currentPlaybackPositionMs() + offsetMs).coerceAtLeast(0L)
                            playerEngine.seekBy(offsetMs)
                            wtManager.notifyLocalSeek(targetMs, playerUiState.isPlaying, playerUiState.playbackSpeed)
                        }
                    },
                    onOpenCastDialog = { showCastDialog = true },
                    onOpenServerDialog = { showServerDialog = true },
                    onOpenAudioTracks = { showAudioDialog = true },
                    onOpenSubtitleTracks = { showSubtitleDialog = true },
                    onOpenEpisodes = {
                        onLoadSeasonEpisodes?.invoke(currentSeason)
                        showEpisodesDialog = true
                    },
                    onOpenSpeedDialog = { showSpeedDialog = true },
                    onOpenVideoEnhanceDialog = { showVideoEnhanceDialog = true },
                    onNextEpisode = { triggerNextEpisode() },
                    onToggleAspectRatio = {
                        val nextMode = PlayerResizeHelper.nextResizeMode(currentAspectRatioMode)
                        currentAspectRatioMode = nextMode
                        val label = PlayerResizeHelper.resizeModeLabel(nextMode)
                        localPlayerView?.let { pv ->
                            PlayerResizeHelper.applyResizeMode(
                                playerView = pv,
                                targetMode = nextMode,
                                fallbackVideoWidth = playerUiState.activeVideoWidth,
                                fallbackVideoHeight = playerUiState.activeVideoHeight
                            )
                        }
                        ZenithToastManager.show(context, "Screen: $label")
                    },
                    onToggleFullscreen = onToggleFullscreen,
                    showXRayPill = inlineXRayController.showPill,
                    isXRayOpen = inlineXRayController.isDrawerVisible,
                    onToggleXRay = { inlineXRayController.toggleFromPill() },
                    isWatchTogetherActive = wtRoomState.isActive,
                    watchTogetherBadgeText = if (wtRoomState.isActive) "${wtRoomState.displayCode} • ${wtRoomState.participantCount}" else "",
                    watchTogetherUnreadCount = wtRoomState.unreadChatCount,
                    showWatchTogetherButton = true,
                    onOpenWatchTogether = {
                        wtManager.markChatRead()
                        showWatchTogetherDialog = true
                    },
                    onOpenExternalPlayer = {
                        playerEngine.player?.pause()
                        ExternalPlayerLauncher.openStreamInExternalPlayer(context, state.stream, currentTitle)
                    },
                    onRetry = {
                        failedStreamUrls.clear()
                        refreshedStreamUrls.clear()
                        RemoteSourceFailures.clearUrl(state.stream.url)
                        playerEngine.retry()
                    }
                )

                // Modals launched in full-screen Compose Dialog window over Portrait screen
                if (showServerDialog) {
                    InlinePlayerModalDialog(onDismiss = { showServerDialog = false }) { modalBackdrop ->
                        ServerSelectionDialog(
                            streams = displayStreams,
                            currentStream = state.stream,
                            qualities = playerUiState.videoQualities,
                            selectedQualityIndex = playerUiState.selectedQualityIndex,
                            backdrop = modalBackdrop,
                            onSelectStream = { selectedStream ->
                                if (selectedStream.url != state.stream.url) {
                                    performStreamSwitch(selectedStream, emptyList())
                                } else {
                                    playerEngine.recoverIfNeeded(autoPlay = true)
                                }
                            },
                            onSelectQualityStream = { targetQualityStream ->
                                if (targetQualityStream.url == state.stream.url) {
                                    playerEngine.recoverIfNeeded(autoPlay = true)
                                } else {
                                    val sameTier = displayStreams.filter {
                                        it.url != targetQualityStream.url &&
                                            it.url !in failedStreamUrls &&
                                            it.qualityBadge.equals(targetQualityStream.qualityBadge, ignoreCase = true)
                                    }
                                    performStreamSwitch(targetQualityStream, sameTier)
                                }
                            },
                            onSelectQuality = { playerEngine.selectVideoQuality(it) },
                            onPickLocalVideo = {
                                localVideoPickerLauncher.launch(arrayOf("video/*", "application/x-matroska", "application/octet-stream"))
                            },
                            onOpenExternalPlayer = {
                                playerEngine.player?.pause()
                                ExternalPlayerLauncher.openStreamInExternalPlayer(context, state.stream, currentTitle)
                            },
                            onDismiss = { showServerDialog = false }
                        )
                    }
                }

                if (showAudioDialog) {
                    InlinePlayerModalDialog(onDismiss = { showAudioDialog = false }) { modalBackdrop ->
                        AudioTrackDialog(
                            tracks = playerUiState.audioTracks,
                            selectedIndex = playerUiState.selectedAudioTrackIndex,
                            audioDelayMs = playerUiState.audioDelayMs,
                            allStreams = displayStreams,
                            backdrop = modalBackdrop,
                            onSelectTrack = { playerEngine.selectAudioTrack(it) },
                            onAdjustAudioDelay = { playerEngine.adjustAudioDelay(it) },
                            onResetAudioDelay = { playerEngine.resetAudioDelay() },
                            onSwitchServer = { showServerDialog = true },
                            onDismiss = { showAudioDialog = false }
                        )
                    }
                }

                if (showSubtitleDialog) {
                    val dualSubState by dualSubtitleManager.state.collectAsState()
                    InlinePlayerModalDialog(onDismiss = { showSubtitleDialog = false }) { modalBackdrop ->
                        SubtitleTrackDialog(
                            tracks = playerUiState.subtitleTracks,
                            selectedIndex = playerUiState.selectedSubtitleTrackIndex,
                            subtitleDelayMs = playerUiState.subtitleDelayMs,
                            isAutoTranslateActive = dualSubState.mode == SubtitleMode.AUTO_TRANSLATE,
                            autoTranslateLanguage = dualSubState.selectedLanguage?.displayName,
                            onlineSubtitlesCount = cachedSubtitles.size,
                            onlineSubtitlesLoaded = onlineSubtitlesRevealed,
                            isLoadingOnlineSubtitles = isLoadingOnlineSubtitles,
                            backdrop = modalBackdrop,
                            onSelectTrack = { index ->
                                if (index == -1) {
                                    dualSubtitleManager.turnOff()
                                    playerEngine.selectSubtitleTrack(-1)
                                } else {
                                    dualSubtitleManager.setOriginalOnly()
                                    playerEngine.selectSubtitleTrack(index)
                                }
                            },
                            onLoadOnlineSubtitles = {
                                onlineSubtitlesRevealed = true
                                if (cachedSubtitles.isNotEmpty()) {
                                    playerEngine.setAvailableSubtitles(cachedSubtitles)
                                } else if (spec.tmdbId > 0 && !isLoadingOnlineSubtitles) {
                                    isLoadingOnlineSubtitles = true
                                    coroutineScope.launch(Dispatchers.IO) {
                                        val fetched = runCatching {
                                            SubtitleRepository.fetchSubtitles(
                                                tmdbId = spec.tmdbId,
                                                isTv = spec.isTv,
                                                season = currentSeason,
                                                episode = currentEpisode
                                            )
                                        }.getOrDefault(emptyList())
                                        withContext(Dispatchers.Main) {
                                            isLoadingOnlineSubtitles = false
                                            cachedSubtitles = fetched
                                            playerEngine.setAvailableSubtitles(fetched)
                                        }
                                    }
                                }
                            },
                            onAdjustSubtitleDelay = { playerEngine.adjustSubtitleDelay(it) },
                            onResetSubtitleDelay = { playerEngine.resetSubtitleDelay() },
                            onOpenSearchOnline = { showSearchSubtitlesDialog = true },
                            onPickLocalSubtitle = {
                                subtitleFilePickerLauncher.launch(
                                    arrayOf("text/vtt", "application/x-subrip", "text/srt", "text/plain", "*/*")
                                )
                            },
                            onOpenAutoTranslate = { showAutoTranslateDialog = true },
                            onDismiss = { showSubtitleDialog = false }
                        )
                    }
                }

                if (showAutoTranslateDialog) {
                    InlinePlayerModalDialog(onDismiss = { showAutoTranslateDialog = false }) { modalBackdrop ->
                        DualSubtitleDialog(
                            dualSubtitleManager = dualSubtitleManager,
                            tracks = playerUiState.subtitleTracks,
                            selectedIndex = playerUiState.selectedSubtitleTrackIndex,
                            subtitleDelayMs = playerUiState.subtitleDelayMs,
                            backdrop = modalBackdrop,
                            onSelectPrimaryTrack = { trackIdx -> playerEngine.selectSubtitleTrack(trackIdx) },
                            onAdjustSubtitleDelay = { playerEngine.adjustSubtitleDelay(it) },
                            onResetSubtitleDelay = { playerEngine.resetSubtitleDelay() },
                            onOpenSearchOnline = { showSearchSubtitlesDialog = true },
                            onPickLocalSubtitle = {
                                subtitleFilePickerLauncher.launch(
                                    arrayOf("text/vtt", "application/x-subrip", "text/srt", "text/plain", "*/*")
                                )
                            },
                            onSelectLanguage = { targetLang ->
                                val curPrimary = dualSubtitleManager.state.value.primaryTrack
                                if (curPrimary != null && curPrimary.cues.isNotEmpty()) {
                                    val srcLang = SubtitleTranslationManager.detectSourceLanguage(curPrimary.cues, curPrimary.language)
                                    if (srcLang != "ar") {
                                        dualSubtitleManager.translateTo(targetLang, curPrimary.cues)
                                    } else {
                                        dualSubtitleManager.translateTo(targetLang)
                                    }
                                } else {
                                    val candidate = playerUiState.subtitleTracks.firstOrNull { track ->
                                        track.externalSubtitle != null
                                    }
                                    if (candidate?.externalSubtitle != null) {
                                        playerEngine.selectSubtitleTrack(candidate.index)
                                        coroutineScope.launch(Dispatchers.IO) {
                                            val file = SubtitleRepository.downloadSubtitleFile(context, candidate.externalSubtitle)
                                            if (file != null && file.exists()) {
                                                val cues = SubtitleParser.parse(file)
                                                val parsed = ParsedSubtitleTrack(
                                                    id = candidate.externalSubtitle.url,
                                                    label = candidate.label,
                                                    language = "en",
                                                    cues = cues
                                                )
                                                withContext(Dispatchers.Main) {
                                                    dualSubtitleManager.setPrimaryTrack(parsed)
                                                    dualSubtitleManager.translateTo(targetLang, cues)
                                                }
                                            }
                                        }
                                    } else {
                                        dualSubtitleManager.translateTo(targetLang)
                                    }
                                }
                            },
                            onSelectOriginal = { dualSubtitleManager.setOriginalOnly() },
                            onTurnOff = {
                                dualSubtitleManager.turnOff()
                                playerEngine.selectSubtitleTrack(-1)
                            },
                            onDismiss = { showAutoTranslateDialog = false }
                        )
                    }
                }

                if (showSearchSubtitlesDialog) {
                    InlinePlayerModalDialog(onDismiss = { showSearchSubtitlesDialog = false }) { modalBackdrop ->
                        SearchSubtitlesDialog(
                            initialTitle = currentTitle,
                            imdbId = spec.imdbId,
                            isTv = spec.isTv,
                            currentSeason = currentSeason,
                            currentEpisode = currentEpisode,
                            backdrop = modalBackdrop,
                            onSubtitleSelected = { subItem ->
                                playerEngine.addCustomSubtitle(subItem, autoSelect = true)
                                coroutineScope.launch(Dispatchers.IO) {
                                    val file = SubtitleRepository.downloadSubtitleFile(context, subItem)
                                    if (file != null && file.exists()) {
                                        val cues = SubtitleParser.parse(file)
                                        val parsed = ParsedSubtitleTrack(
                                            id = subItem.url,
                                            label = subItem.label ?: "Online Subtitle",
                                            language = subItem.language ?: "en",
                                            cues = cues
                                        )
                                        withContext(Dispatchers.Main) {
                                            dualSubtitleManager.setPrimaryTrack(parsed)
                                        }
                                    }
                                }
                            },
                            onDismiss = { showSearchSubtitlesDialog = false }
                        )
                    }
                }

                if (showSpeedDialog) {
                    InlinePlayerModalDialog(onDismiss = { showSpeedDialog = false }) { modalBackdrop ->
                        PlaybackSpeedDialog(
                            currentSpeed = playerUiState.playbackSpeed,
                            backdrop = modalBackdrop,
                            onSelectSpeed = { speed ->
                                if (wtRoomState.isActive && !wtRoomState.canLocalControl) {
                                    ZenithToastManager.show(context, "Only the host can change speed right now")
                                } else {
                                    playerEngine.setPlaybackSpeed(speed)
                                    wtManager.notifyLocalSpeed(
                                        speed = speed,
                                        positionMs = playerEngine.currentPlaybackPositionMs(),
                                        isPlaying = playerUiState.isPlaying
                                    )
                                }
                            },
                            onDismiss = { showSpeedDialog = false }
                        )
                    }
                }

                if (showWatchTogetherDialog) {
                    InlinePlayerModalDialog(onDismiss = { showWatchTogetherDialog = false }) { modalBackdrop ->
                        WatchTogetherSheetDialog(
                            media = currentWatchTogetherMedia,
                            currentPositionMs = playerEngine.currentPlaybackPositionMs(),
                            isPlaying = playerUiState.isPlaying,
                            playbackSpeed = playerUiState.playbackSpeed,
                            backdrop = modalBackdrop,
                            onDismiss = { showWatchTogetherDialog = false }
                        )
                    }
                }

                if (showVideoEnhanceDialog) {
                    InlinePlayerModalDialog(onDismiss = { showVideoEnhanceDialog = false }) { modalBackdrop ->
                        VideoAiEnhancementsDialog(
                            sharpenEnabled = appearanceConfig.videoSharpeningEnabled,
                            sharpenLevel = VideoSharpenLevel.fromId(appearanceConfig.videoSharpeningLevel),
                            ambilightEnabled = appearanceConfig.cinemaAmbilightEnabled,
                            ambilightLevel = CinemaAmbilightLevel.fromId(appearanceConfig.cinemaAmbilightLevel),
                            performanceModeEnabled = appearanceConfig.performanceModeEnabled,
                            backdrop = modalBackdrop,
                            onToggleSharpen = { enabled ->
                                appearanceManager.setVideoSharpeningEnabled(enabled)
                            },
                            onSelectSharpenLevel = { lvl ->
                                appearanceManager.setVideoSharpeningLevel(lvl.id)
                            },
                            onToggleAmbilight = { enabled ->
                                appearanceManager.setCinemaAmbilightEnabled(enabled)
                            },
                            onSelectAmbilightLevel = { lvl ->
                                appearanceManager.setCinemaAmbilightLevel(lvl.id)
                            },
                            onDismiss = { showVideoEnhanceDialog = false }
                        )
                    }
                }

                if (showEpisodesDialog && spec.isTv) {
                    InlinePlayerModalDialog(onDismiss = { showEpisodesDialog = false }) { modalBackdrop ->
                        EpisodesSelectionDialog(
                            seriesTitle = spec.cleanTitle,
                            seasons = spec.tvSeasons,
                            currentSeason = currentSeason,
                            currentEpisode = currentEpisode,
                            seasonEpisodesMap = spec.seasonEpisodesMap,
                            isEpisodesLoading = false,
                            fallbackBackdropUrl = spec.backdropUrl ?: spec.posterUrl,
                            fallbackTotalEpisodes = currentSeasonEpisodeCount,
                            backdrop = modalBackdrop,
                            onLoadSeason = { sNum -> onLoadSeasonEpisodes?.invoke(sNum) },
                            onSelectEpisode = { targetS, targetE, epName ->
                                switchToEpisode(targetS, targetE, epName)
                            },
                            onDismiss = { showEpisodesDialog = false }
                        )
                    }
                }

                if (showCastDialog) {
                    InlinePlayerModalDialog(onDismiss = { showCastDialog = false }) { modalBackdrop ->
                        CastDevicesDialog(
                            castManager = castManager,
                            stream = state.stream,
                            title = currentTitle,
                            currentPositionMs = playerUiState.currentPositionMs,
                            backdrop = modalBackdrop,
                            onPauseLocalPlayback = {
                                if (playerEngine.uiState.value.isPlaying) {
                                    playerEngine.togglePlayPause()
                                }
                            },
                            onDismiss = { showCastDialog = false }
                        )
                    }
                }

                // Landscape-only Frosted Liquid Glass X-Ray Cast & Scene Drawer
                if (isFullscreenLandscape) {
                    PlayerXRayDrawer(
                        visible = inlineXRayController.isDrawerVisible,
                        data = inlineXRayController.data,
                        currentPositionMs = playerUiState.currentPositionMs,
                        durationMs = playerUiState.durationMs,
                        playbackSpeed = playerUiState.playbackSpeed,
                        backdrop = videoBackdrop,
                        movieRepository = inlineXRayController.movieRepository,
                        onDismiss = { inlineXRayController.dismissByUser() },
                        onOpenFullPersonFilmography = { person ->
                            saveWatchProgress()
                            playerEngine.player?.pause()
                            if (isFullscreenLandscape) onToggleFullscreen()
                            com.oam.zenithmovies.MainActivity.pendingDeepLinkFlow.value =
                                com.oam.zenithmovies.MainActivity.DeepLinkTarget.PersonFilmography(
                                    personId = person.id,
                                    personName = person.name,
                                    profileUrl = person.profileUrl,
                                    roleHint = person.role
                                )
                        },
                        onOpenTitleDetails = { targetTmdbId, targetIsTv ->
                            saveWatchProgress()
                            playerEngine.player?.pause()
                            if (isFullscreenLandscape) onToggleFullscreen()
                            com.oam.zenithmovies.MainActivity.pendingDeepLinkFlow.value =
                                com.oam.zenithmovies.MainActivity.DeepLinkTarget.TitleDetails(
                                    tmdbId = targetTmdbId,
                                    isTv = targetIsTv
                                )
                        }
                    )
                }
            }

            is PlaybackState.Resolving -> {
                SniffingLoadingView(
                    title = currentTitle,
                    message = state.message,
                    posterUrl = spec.posterUrl ?: spec.backdropUrl,
                    backdropUrl = spec.backdropUrl ?: spec.posterUrl,
                    onCancel = handleBackNavigation,
                    providerName = "Zenith Cloud Engine",
                    compact = !isFullscreenLandscape,
                    applyStatusBarInset = applyStatusBarInset && !isFullscreenLandscape
                )
            }

            is PlaybackState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF0D0D12))
                        .then(if (applyStatusBarInset && !isFullscreenLandscape) Modifier.statusBarsPadding() else Modifier)
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = handleBackNavigation,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .background(Color.White.copy(alpha = 0.12f), CircleShape)
                            .size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudOff,
                            contentDescription = null,
                            tint = ZenithTheme.colors.accent,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Unable to Stream",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = state.message.ifBlank { "No verified streams could be resolved from servers." },
                            color = Color(0xFFB4B4C2),
                            fontSize = 12.5.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 3
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    failedStreamUrls.clear()
                                    if (spec.tmdbId > 0) {
                                        StreamCacheManager.invalidate(spec.tmdbId, spec.isTv, currentSeason, currentEpisode)
                                    }
                                    val retryProviderId = spec.lockedProviderId
                                    val retryLink = currentVegaStreamLink
                                    if (retryProviderId != null && !retryLink.isNullOrBlank()) {
                                        StreamCacheManager.invalidateProviderStreams(retryProviderId, retryLink)
                                    }
                                    streamingEngine.setResolving("Connecting to fastest streaming server...")
                                    retryNonce++
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ZenithTheme.colors.accent,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Retry", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = onToggleFullscreen,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White.copy(alpha = 0.14f),
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = if (isFullscreenLandscape) "Exit Fullscreen" else "Full Screen",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            else -> {
                SniffingLoadingView(
                    title = currentTitle,
                    message = "Preparing portrait player...",
                    posterUrl = spec.posterUrl ?: spec.backdropUrl,
                    backdropUrl = spec.backdropUrl ?: spec.posterUrl,
                    onCancel = handleBackNavigation,
                    providerName = "Zenith Cloud Engine",
                    compact = !isFullscreenLandscape,
                    applyStatusBarInset = applyStatusBarInset && !isFullscreenLandscape
                )
            }
        }
    }
}

/**
 * Coordinates the Details screen body, the hero slot for portrait playback, and the fullscreen
 * landscape overlay using a single [movableContentOf] player node so switching Portrait <->
 * Landscape preserves the live ExoPlayer, buffer, timestamp, and controls with zero refresh.
 */
@Composable
fun InlinePlayerDetailsScaffold(
    inlineSpec: InlinePlayerSpec?,
    isFullscreenLandscape: Boolean,
    isDarkDetails: Boolean,
    onToggleFullscreen: () -> Unit,
    onClosePlayer: () -> Unit,
    onEpisodeChanged: ((season: Int, episode: Int) -> Unit)? = null,
    onLoadSeasonEpisodes: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable (heroPlayerSlot: @Composable (InlinePlayerSpec) -> Unit) -> Unit
) {
    val currentOnToggleFullscreen by rememberUpdatedState(onToggleFullscreen)
    val currentOnClosePlayer by rememberUpdatedState(onClosePlayer)
    val currentOnEpisodeChanged by rememberUpdatedState(onEpisodeChanged)
    val currentOnLoadSeasonEpisodes by rememberUpdatedState(onLoadSeasonEpisodes)

    val movablePlayer = remember {
        movableContentOf<InlinePlayerSpec, Boolean, Boolean> { playerSpec, fullscreen, darkDetails ->
            InlinePortraitPlayer(
                spec = playerSpec,
                isFullscreenLandscape = fullscreen,
                applyStatusBarInset = false,
                onToggleFullscreen = { currentOnToggleFullscreen() },
                onClose = { currentOnClosePlayer() },
                onEpisodeChanged = { s, e -> currentOnEpisodeChanged?.invoke(s, e) },
                onLoadSeasonEpisodes = { s -> currentOnLoadSeasonEpisodes?.invoke(s) },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        content { specForHero ->
            if (!isFullscreenLandscape) {
                movablePlayer(specForHero, false, isDarkDetails)
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                )
            }
        }

        if (inlineSpec != null && isFullscreenLandscape) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                movablePlayer(inlineSpec, true, isDarkDetails)
            }
        }
    }
}

/**
 * Smooth animated morph between the Details hero poster artwork and [heroPlayerSlot].
 * Uses `contentKey = { it != null }` so opening & closing animate smoothly while switching episodes
 * or toggling fullscreen does not replay the hero entrance animation.
 */
@Composable
fun InlineHeroTransitionBox(
    inlineSpec: InlinePlayerSpec?,
    modifier: Modifier = Modifier,
    heroPlayerSlot: @Composable (InlinePlayerSpec) -> Unit,
    posterContent: @Composable () -> Unit
) {
    AnimatedContent(
        targetState = inlineSpec,
        contentKey = { it != null },
        transitionSpec = {
            if (targetState != null) {
                // Opening portrait player over the hero poster
                (fadeIn(animationSpec = tween(durationMillis = 340, easing = FastOutSlowInEasing)) +
                    scaleIn(
                        initialScale = 0.94f,
                        animationSpec = spring(dampingRatio = 0.84f, stiffness = 360f)
                    )) togetherWith
                    (fadeOut(animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)) +
                        scaleOut(targetScale = 1.03f, animationSpec = tween(durationMillis = 240)))
            } else {
                // Closing portrait player smoothly back into the hero poster
                (fadeIn(animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)) +
                    scaleIn(
                        initialScale = 1.03f,
                        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
                    )) togetherWith
                    (fadeOut(animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)) +
                        scaleOut(targetScale = 0.94f, animationSpec = tween(durationMillis = 260)))
            }
        },
        label = "HeroPosterToPortraitPlayer",
        modifier = modifier
    ) { targetSpec ->
        if (targetSpec != null) {
            heroPlayerSlot(targetSpec)
        } else {
            posterContent()
        }
    }
}

/**
 * Animated status-bar spacer above the hero when the Dark-mode inline 16:9 portrait player is active,
 * matching Light Mode's floating rounded card clearance cleanly below the system status bar.
 */
@Composable
fun InlinePortraitStatusBarSpacer(
    isInlineActive: Boolean,
    isDarkDetails: Boolean
) {
    if (!isDarkDetails) {
        Spacer(
            modifier = Modifier
                .statusBarsPadding()
                .height(6.dp)
        )
        return
    }
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val animatedTopInset by animateDpAsState(
        targetValue = if (isInlineActive) statusBarTop + 6.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 360f),
        label = "DarkInlinePlayerStatusSpacer"
    )
    if (animatedTopInset > 0.dp) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(animatedTopInset)
        )
    }
}

/**
 * Computes smoothly animated hero height: full poster height when idle, and an exact 16:9
 * video frame height inside the rounded floating card when the inline portrait player is active.
 */
@Composable
fun rememberInlineHeroHeight(
    isInlineActive: Boolean,
    isDarkDetails: Boolean,
    posterHeightDark: Dp = 450.dp,
    posterHeightLight: Dp = 420.dp
): Dp {
    val configuration = LocalConfiguration.current
    val horizontalChromeDp = if (isDarkDetails && !isInlineActive) 0 else 32
    val inline16by9Height = (((configuration.screenWidthDp - horizontalChromeDp).coerceAtLeast(280) * 9f) / 16f).dp
    val animatedHeight by animateDpAsState(
        targetValue = when {
            isInlineActive -> inline16by9Height
            isDarkDetails -> posterHeightDark
            else -> posterHeightLight
        },
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 360f),
        label = "InlineHero16by9Height"
    )
    return animatedHeight
}

/**
 * Unified hero container modifier for Details screens: keeps Dark Mode's edge-to-edge poster when idle,
 * and presents the exact same floating rounded card framing in both Dark and Light Mode while the inline
 * portrait player is active.
 */
fun inlineHeroFrameModifier(
    heroHeight: Dp,
    isInlineActive: Boolean,
    isDarkDetails: Boolean,
    cardShape: Shape = RoundedCornerShape(26.dp)
): Modifier {
    if (isDarkDetails && !isInlineActive) {
        return Modifier
            .fillMaxWidth()
            .height(heroHeight)
    }
    val shadowColor = if (isDarkDetails) {
        Color.Black.copy(alpha = 0.65f)
    } else {
        Color(0xFF0E1428).copy(alpha = 0.22f)
    }
    val borderColor = if (isDarkDetails) {
        Color.White.copy(alpha = 0.16f)
    } else {
        Color.White.copy(alpha = 0.72f)
    }
    return Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp)
        .height(heroHeight)
        .shadow(
            elevation = 16.dp,
            shape = cardShape,
            ambientColor = shadowColor,
            spotColor = shadowColor
        )
        .clip(cardShape)
        .border(1.dp, borderColor, cardShape)
}

/**
 * Smoothly hides Details primary action buttons (Play / Resume / Start Over / Watch Trailer) while
 * portrait playback is active and unhides them in lockstep when the user closes the player.
 */
@Composable
fun InlineActionButtonsVisibility(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(durationMillis = 340, easing = FastOutSlowInEasing)) +
            expandVertically(animationSpec = spring(dampingRatio = 0.88f, stiffness = 360f)),
        exit = fadeOut(animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)) +
            shrinkVertically(animationSpec = spring(dampingRatio = 0.88f, stiffness = 360f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun InlineFullscreenOrientationEffect(
    isFullscreenLandscape: Boolean,
    keepScreenOn: Boolean,
    isDarkTheme: Boolean
) {
    val context = LocalContext.current
    val view = LocalView.current

    DisposableEffect(isFullscreenLandscape, keepScreenOn, isDarkTheme, context) {
        val activity = context.findActivity()
        val window = activity?.window
        if (activity != null && window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            if (keepScreenOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            if (isFullscreenLandscape) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                controller.show(WindowInsetsCompat.Type.systemBars())
                controller.isAppearanceLightStatusBars = !isDarkTheme
                controller.isAppearanceLightNavigationBars = !isDarkTheme
            }
        }
        onDispose { }
    }

    // Ensure portrait orientation & system bars are cleanly restored if user leaves Details directly
    DisposableEffect(context) {
        onDispose {
            val activity = context.findActivity()
            val window = activity?.window
            if (activity != null && window != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val controller = WindowCompat.getInsetsController(window, view)
                controller.show(WindowInsetsCompat.Type.systemBars())
                controller.isAppearanceLightStatusBars = !isDarkTheme
                controller.isAppearanceLightNavigationBars = !isDarkTheme
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun InlinePlayerModalDialog(
    onDismiss: () -> Unit,
    content: @Composable (LayerBackdrop) -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val modalBackdrop = rememberLayerBackdrop()
        val scrimColor = if (ZenithTheme.colors.isDark) {
            Color(0xFF0A0B12).copy(alpha = 0.56f)
        } else {
            ZenithTheme.colors.dialogScrim.copy(alpha = 0.42f)
        }
        Box(modifier = Modifier.fillMaxSize()) {
            // Sibling layer capturing the dialog scrim so LiquidGlassModalOverlay never self-captures its own ancestor.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .layerBackdrop(modalBackdrop)
                    .background(scrimColor)
            )
            content(modalBackdrop)
        }
    }
}
