package com.oam.zenithmovies.ui.screens.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.Rational
import android.view.LayoutInflater
import android.view.WindowManager
import android.net.Uri
import android.provider.OpenableColumns
import com.oam.zenithmovies.ui.common.LiquidGlassToastHost
import com.oam.zenithmovies.ui.common.ZenithToastManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import java.io.File
import java.lang.ref.WeakReference
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.MainActivity
import com.oam.zenithmovies.R
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.core.network.CookieSyncManager
import com.oam.zenithmovies.core.network.RemoteSourceFailures
import com.oam.zenithmovies.data.api.TvEpisodeDto
import com.oam.zenithmovies.data.api.TvSeasonSummaryDto
import com.oam.zenithmovies.data.livetv.LiveChannel
import com.oam.zenithmovies.data.livetv.LiveTvPlaybackSession
import com.oam.zenithmovies.data.livetv.LiveTvRepository
import com.oam.zenithmovies.data.provider.MultiProviderResolver
import com.oam.zenithmovies.data.provider.VegaMoviesProvider
import com.oam.zenithmovies.data.provider.vega.VegaProviderRepository
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.data.repository.MovieRepository
import com.oam.zenithmovies.data.repository.PlaybackServerPreferenceManager
import com.oam.zenithmovies.data.repository.SubtitleRepository
import com.oam.zenithmovies.data.repository.WatchProgressItem
import com.oam.zenithmovies.data.repository.WatchProgressRepository
import com.oam.zenithmovies.ui.screens.livetv.ChannelLogoImage
import com.oam.zenithmovies.streaming.cast.ZenithCastManager
import com.oam.zenithmovies.streaming.engine.HybridStreamingEngine
import com.oam.zenithmovies.streaming.model.PlaybackState
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
import com.oam.zenithmovies.ui.common.liquidGlassSurface
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.player.NativePlayerEngine
import com.oam.zenithmovies.ui.theme.ZenithMoviesTheme
import com.oam.zenithmovies.streaming.subtitles.DualSubtitleManager
import com.oam.zenithmovies.streaming.subtitles.DualSubtitleState
import com.oam.zenithmovies.streaming.subtitles.ParsedSubtitleTrack
import com.oam.zenithmovies.streaming.subtitles.SubtitleMode
import com.oam.zenithmovies.streaming.subtitles.SubtitleParser
import com.oam.zenithmovies.streaming.subtitles.SubtitleTranslationManager
import com.oam.zenithmovies.streaming.subtitles.TranslationLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlayerActivity : ComponentActivity() {

    private var nativePlayerEngine: NativePlayerEngine? = null
    private var streamingEngine: HybridStreamingEngine? = null
    private var castManager: ZenithCastManager? = null
    private var playerViewRef: PlayerView? = null

    // PiP & Lifecycle Session State
    private val isPipModeState = mutableStateOf(false)
    private val isLandscapeModeState = mutableStateOf(false)
    private var enteredPipSession: Boolean = false
    private var isExplicitBackExit: Boolean = false
    private var suppressNextUserLeavePip: Boolean = false

    // Dynamic tracking of current active episode for watch progress
    private var activeSeason: Int = 1
    private var activeEpisode: Int = 1
    private var activeTitle: String = ""
    private var activeEpisodeTitle: String? = null
    @Volatile
    private var activeLockedEpisodeLink: String? = null
    private var onPipPrevChannelAction: (() -> Unit)? = null
    private var onPipNextChannelAction: (() -> Unit)? = null

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_PLAY_PAUSE -> {
                    nativePlayerEngine?.togglePlayPause()
                    updatePipParams()
                }
                ACTION_PIP_REPLAY -> {
                    val livePrev = onPipPrevChannelAction
                    if (livePrev != null) livePrev() else nativePlayerEngine?.seekBy(-10_000L)
                }
                ACTION_PIP_FORWARD -> {
                    val liveNext = onPipNextChannelAction
                    if (liveNext != null) liveNext() else nativePlayerEngine?.seekBy(10_000L)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val startInLandscape = intent.getBooleanExtra(EXTRA_START_IN_LANDSCAPE, false)
        isLandscapeModeState.value = startInLandscape
        requestedOrientation = if (startInLandscape) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        makeImmersive(startInLandscape)
        val prevPlayer = activePlayerRef?.get()
        if (prevPlayer != null && prevPlayer !== this && !prevPlayer.isFinishing && !prevPlayer.isDestroyed) {
            prevPlayer.isExplicitBackExit = true
            prevPlayer.finish()
        }
        activePlayerRef = WeakReference(this)
        enteredPipSession = false
        isExplicitBackExit = false
        wasPipClosedInBackground = false
        PipSessionStore.clearPendingRestore(this)

        CookieSyncManager.initialize()

        // Register broadcast receiver for system PiP controls
        val filter = IntentFilter().apply {
            addAction(ACTION_PIP_PLAY_PAUSE)
            addAction(ACTION_PIP_REPLAY)
            addAction(ACTION_PIP_FORWARD)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(pipReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(pipReceiver, filter)
        }

        val tmdbId = intent.getIntExtra(EXTRA_TMDB_ID, -1)
        val isTrailer = intent.getBooleanExtra(EXTRA_IS_TRAILER, false)
        val isLiveTvMode = intent.getBooleanExtra(EXTRA_IS_LIVE_TV, false)
        val initialLiveSession = if (isLiveTvMode) LiveTvPlaybackSession.getSession() else null
        val lockedProviderId = intent.getStringExtra(EXTRA_LOCKED_PROVIDER_ID)?.takeIf { it.isNotBlank() }
        val providerPostLink = intent.getStringExtra(EXTRA_PROVIDER_POST_LINK)?.takeIf { it.isNotBlank() }
        val vegaStreamLink = intent.getStringExtra(EXTRA_VEGA_STREAM_LINK)?.takeIf { it.isNotBlank() }
        val vegaStreamType = intent.getStringExtra(EXTRA_VEGA_STREAM_TYPE)?.takeIf { it.isNotBlank() } ?: "movie"
        if (isLiveTvMode && initialLiveSession == null) {
            finish()
            return
        }
        if (!isLiveTvMode && tmdbId == -1 && !isTrailer && (lockedProviderId == null || vegaStreamLink == null)) {
            finish()
            return
        }
        activeLockedEpisodeLink = vegaStreamLink
        val initialTitle = intent.getStringExtra(EXTRA_TITLE) ?: "Movie Stream"
        val isTv = intent.getBooleanExtra(EXTRA_IS_TV, false)
        val initialSeason = intent.getIntExtra(EXTRA_SEASON, 1)
        val initialEpisode = intent.getIntExtra(EXTRA_EPISODE, 1)
        val initialEpisodeTitle = intent.getStringExtra(EXTRA_EPISODE_TITLE)
        val totalEpisodes = intent.getIntExtra(EXTRA_TOTAL_EPISODES, 1)

        activeSeason = initialSeason
        activeEpisode = initialEpisode
        activeTitle = initialTitle
        activeEpisodeTitle = initialEpisodeTitle

        val initialEmbedUrl = ""

        val startPositionMs = intent.getLongExtra(EXTRA_START_POSITION_MS, 0L)
        val playerEngine = NativePlayerEngine(this)
        if (startPositionMs > 0L) {
            playerEngine.initialResumePositionMs = startPositionMs
        }
        val pipPlayerListener = object : androidx.media3.common.Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePipParams()
            }
        }
        playerEngine.player?.addListener(pipPlayerListener)
        playerEngine.onActivePlayerChanged = { newPlayer, oldPlayer ->
            oldPlayer?.removeListener(pipPlayerListener)
            newPlayer?.addListener(pipPlayerListener)
            playerViewRef?.let { pv ->
                if (pv.player !== newPlayer) {
                    pv.player = newPlayer
                }
            }
            updatePipParams()
        }
        nativePlayerEngine = playerEngine

        val engine = HybridStreamingEngine(
            context = this,
            coroutineScope = lifecycleScope,
            snifferTimeoutSeconds = 18
        )
        streamingEngine = engine

        val localCastManager = ZenithCastManager(this)
        castManager = localCastManager

        val extraImdbId = intent.getStringExtra(EXTRA_IMDB_ID)
        val extraReleaseYear = intent.getStringExtra(EXTRA_RELEASE_YEAR)
        val extraCleanTitle = intent.getStringExtra(EXTRA_CLEAN_TITLE) ?: initialTitle
        val extraIsUnreleased = intent.getBooleanExtra(EXTRA_IS_UNRELEASED, false)
        val extraReleaseDateLabel = intent.getStringExtra(EXTRA_RELEASE_DATE_LABEL)

        val initialStreamUrl = intent.getStringExtra(EXTRA_STREAM_URL)
        val initialStreamServer = intent.getStringExtra(EXTRA_STREAM_SERVER) ?: "Selected Release"
        val initialStreamQuality = intent.getStringExtra(EXTRA_STREAM_QUALITY) ?: "1080p"
        val initialStreamAudio = intent.getStringExtra(EXTRA_STREAM_AUDIO) ?: "Original"
        val initialStreamTitle = intent.getStringExtra(EXTRA_STREAM_TITLE) ?: initialTitle
        val initialStreamProviderId = intent.getStringExtra(EXTRA_STREAM_PROVIDER_ID) ?: "vegamovies"
        val initialStreamProviderName = intent.getStringExtra(EXTRA_STREAM_PROVIDER_NAME) ?: "VegaMovies"
        val initialStreamMediaTypeStr = intent.getStringExtra(EXTRA_STREAM_MEDIA_TYPE)
        val initialStreamMediaType = when (initialStreamMediaTypeStr) {
            "HLS" -> StreamMediaType.HLS
            "DASH" -> StreamMediaType.DASH
            else -> StreamMediaType.PROGRESSIVE
        }
        @Suppress("UNCHECKED_CAST")
        val initialStreamHeaders: Map<String, String> = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getSerializableExtra(EXTRA_STREAM_HEADERS, HashMap::class.java)
        } else {
            intent.getSerializableExtra(EXTRA_STREAM_HEADERS) as? HashMap<*, *>
        })?.filterKeys { it is String }?.filterValues { it is String }?.map { (k, v) -> k as String to v as String }?.toMap() ?: emptyMap()
        val offlineSubtitlePath = intent.getStringExtra(EXTRA_OFFLINE_SUBTITLE_PATH)?.takeIf { it.isNotBlank() }
        val offlineSubtitleLabel = intent.getStringExtra(EXTRA_OFFLINE_SUBTITLE_LABEL).orEmpty()
        val isLocalOfflinePlayback = !initialStreamUrl.isNullOrBlank() && (
            initialStreamUrl.startsWith("/") ||
                initialStreamUrl.startsWith("file://", ignoreCase = true) ||
                initialStreamUrl.startsWith("content://", ignoreCase = true)
            )

        // Periodic background autosave of watch progress every 6 seconds
        lifecycleScope.launch {
            while (isActive) {
                delay(6000)
                saveWatchProgress()
            }
        }

        setContent {
            ZenithMoviesTheme {
                        val isInPip by isPipModeState
                        val isLandscapeMode by isLandscapeModeState
                val playbackState by engine.playbackState.collectAsState()
                val playerUiState by playerEngine.uiState.collectAsState()
                val castSessionState by localCastManager.state.collectAsState()
                val appearancePrefs by com.oam.zenithmovies.data.repository.AppearancePreferencesManager
                    .getInstance(this@PlayerActivity).configFlow.collectAsState()

                LaunchedEffect(
                    playerUiState.videoFrameRate,
                    appearancePrefs.cinemaFrameRateMatching,
                    appearancePrefs.performanceModeEnabled
                ) {
                    com.oam.zenithmovies.core.display.DisplayRefreshManager.applyVideoFrameRateMode(
                        activity = this@PlayerActivity,
                        videoFps = playerUiState.videoFrameRate,
                        cinemaMatchingEnabled = appearancePrefs.cinemaFrameRateMatching,
                        performanceMode = appearancePrefs.performanceModeEnabled
                    )
                }

                // State tracking for TV episode navigation
                val seriesCleanName = remember(extraCleanTitle) {
                    extraCleanTitle.replace(Regex("""\s*\(S\d+:E\d+\).*"""), "").trim()
                        .ifBlank { initialTitle.replace(Regex("""\s*\(S\d+:E\d+\).*"""), "").trim() }
                }
                var currentEpisode by remember { mutableIntStateOf(initialEpisode) }
                var currentSeason by remember { mutableIntStateOf(initialSeason) }
                var currentTitle by remember { mutableStateOf(initialTitle) }
                var currentEpisodeTitle by remember { mutableStateOf(initialEpisodeTitle) }
                var nextEpisodeCountdown by remember { mutableStateOf<Int?>(null) }
                var isSeasonCompleted by remember { mutableStateOf(false) }
                var isTransitioningToNextEpisode by remember { mutableStateOf(false) }

                // TV Seasons & Episodes repository cache
                val movieRepo = remember { MovieRepository() }
                var resolvedTmdbId by remember { mutableIntStateOf(tmdbId) }
                var currentVegaStreamLink by remember { mutableStateOf(vegaStreamLink) }
                var tvSeasons by remember { mutableStateOf<List<TvSeasonSummaryDto>>(emptyList()) }
                var tmdbSeasonsRaw by remember { mutableStateOf<List<TvSeasonSummaryDto>>(emptyList()) }
                var providerSeasonGroups by remember { mutableStateOf<Map<Int, com.oam.zenithmovies.data.provider.vega.VegaLinkGroup>>(emptyMap()) }
                var providerEpisodesBySeason by remember { mutableStateOf<Map<Int, List<com.oam.zenithmovies.data.provider.vega.VegaEpisode>>>(emptyMap()) }
                var seasonEpisodesMap by remember { mutableStateOf<Map<Int, List<TvEpisodeDto>>>(emptyMap()) }
                var isEpisodesLoading by remember { mutableStateOf(false) }
                var seriesBackdropUrl by remember { mutableStateOf(intent.getStringExtra(EXTRA_BACKDROP_URL)) }
                var artworkPosterUrl by remember { mutableStateOf(intent.getStringExtra(EXTRA_POSTER_URL)) }
                var xrayMovieDetails by remember { mutableStateOf<com.oam.zenithmovies.data.api.MovieDetailsDto?>(null) }
                var xrayTvDetails by remember { mutableStateOf<com.oam.zenithmovies.data.api.TvDetailsDto?>(null) }

                suspend fun loadProviderAndTmdbSeasonEpisodes(
                    seasonNum: Int,
                    groupsSnapshot: Map<Int, com.oam.zenithmovies.data.provider.vega.VegaLinkGroup>,
                    tmdbIdForLookup: Int,
                    tmdbSeasonsSnapshot: List<TvSeasonSummaryDto>
                ) {
                    var providerEps = providerEpisodesBySeason[seasonNum].orEmpty()
                    if (lockedProviderId != null && providerEps.isEmpty()) {
                        val group = groupsSnapshot[seasonNum]
                        if (group != null) {
                            providerEps = when {
                                group.episodesLink.isNotBlank() -> runCatching {
                                    VegaProviderRepository.getEpisodes(lockedProviderId, group.episodesLink)
                                }.getOrDefault(emptyList())
                                group.directLinks.isNotEmpty() -> group.directLinks.mapIndexed { idx, dl ->
                                    com.oam.zenithmovies.data.provider.vega.VegaEpisode(
                                        id = "${seasonNum}_${idx + 1}",
                                        title = dl.title.ifBlank { "Episode ${idx + 1}" },
                                        link = dl.link
                                    )
                                }
                                else -> emptyList()
                            }
                        }
                    }

                    val tmdbEps = if (tmdbIdForLookup > 0) {
                        movieRepo.getTvSeasonDetails(tmdbIdForLookup, seasonNum).getOrNull()?.episodes.orEmpty()
                    } else {
                        emptyList()
                    }

                    val merged = com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper.mergeProviderAndTmdbEpisodes(
                        seasonNum = seasonNum,
                        providerEpisodes = providerEps,
                        tmdbEpisodes = tmdbEps
                    )

                    withContext(Dispatchers.Main) {
                        val updatedProvMap = if (providerEps.isNotEmpty()) {
                            providerEpisodesBySeason + (seasonNum to providerEps)
                        } else {
                            providerEpisodesBySeason
                        }
                        providerEpisodesBySeason = updatedProvMap
                        if (merged.isNotEmpty()) {
                            seasonEpisodesMap = seasonEpisodesMap + (seasonNum to merged)
                        }
                        if (lockedProviderId != null) {
                            tvSeasons = com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper.buildTvSeasons(
                                seasonGroups = groupsSnapshot,
                                episodesBySeason = updatedProvMap,
                                tmdbSeasons = tmdbSeasonsSnapshot,
                                fallbackSeason = currentSeason,
                                fallbackTotalEpisodes = totalEpisodes
                            )
                        }
                    }
                }

                val loadSeasonEpisodes: (Int) -> Unit = { seasonNum ->
                    val needsProvider = lockedProviderId != null && !providerEpisodesBySeason.containsKey(seasonNum)
                    val needsTmdb = !seasonEpisodesMap.containsKey(seasonNum)
                    if (!isTrailer && isTv && (needsProvider || needsTmdb)) {
                        isEpisodesLoading = true
                        lifecycleScope.launch(Dispatchers.IO) {
                            try {
                                loadProviderAndTmdbSeasonEpisodes(
                                    seasonNum = seasonNum,
                                    groupsSnapshot = providerSeasonGroups,
                                    tmdbIdForLookup = resolvedTmdbId,
                                    tmdbSeasonsSnapshot = tmdbSeasonsRaw
                                )
                            } finally {
                                withContext(Dispatchers.Main) {
                                    isEpisodesLoading = false
                                }
                            }
                        }
                    }
                }

                LaunchedEffect(tmdbId, isTv, lockedProviderId, providerPostLink, isTrailer, isLiveTvMode) {
                    if (isLiveTvMode || isTrailer) return@LaunchedEffect
                    if (!isTv) {
                        withContext(Dispatchers.IO) {
                            var effectiveMovieId = resolvedTmdbId
                            if (effectiveMovieId <= 0 && lockedProviderId != null) {
                                effectiveMovieId = runCatching {
                                    val searchRes = com.oam.zenithmovies.data.api.TmdbApiService.instance
                                        .searchMovies(query = seriesCleanName).results
                                    searchRes.firstOrNull {
                                        com.oam.zenithmovies.data.provider.TitleMatcher.isTitleMatch(seriesCleanName, it.title, isTv = false)
                                    }?.id ?: searchRes.firstOrNull()?.id
                                }.getOrNull() ?: -1
                                if (effectiveMovieId > 0) {
                                    withContext(Dispatchers.Main) {
                                        resolvedTmdbId = effectiveMovieId
                                    }
                                }
                            }
                            if (effectiveMovieId > 0) {
                                movieRepo.getMovieDetails(effectiveMovieId).onSuccess { movie ->
                                    withContext(Dispatchers.Main) {
                                        xrayMovieDetails = movie
                                        if (seriesBackdropUrl.isNullOrBlank()) {
                                            seriesBackdropUrl = movie.fullBackdropUrl ?: movie.fullPosterUrl
                                        }
                                        if (artworkPosterUrl.isNullOrBlank()) {
                                            artworkPosterUrl = movie.fullPosterUrl ?: movie.fullBackdropUrl
                                        }
                                    }
                                }
                            }
                        }
                        return@LaunchedEffect
                    }

                    withContext(Dispatchers.IO) {
                        var groups = providerSeasonGroups
                        var effectiveTmdb = resolvedTmdbId

                        if (lockedProviderId != null) {
                            val meta = if (!providerPostLink.isNullOrBlank()) {
                                VegaProviderRepository.getCachedMeta(lockedProviderId, providerPostLink)
                                    ?: runCatching {
                                        kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                                            VegaProviderRepository.getMetaFast(lockedProviderId, providerPostLink)
                                        }
                                    }.getOrNull()
                            } else {
                                null
                            }

                            if (meta != null) {
                                groups = com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper.buildSeasonGroups(meta)
                                withContext(Dispatchers.Main) {
                                    providerSeasonGroups = groups
                                    if (seriesBackdropUrl.isNullOrBlank()) {
                                        seriesBackdropUrl = meta.backdropUrl.ifBlank { meta.posterUrl }
                                    }
                                    if (artworkPosterUrl.isNullOrBlank()) {
                                        artworkPosterUrl = meta.posterUrl.ifBlank { meta.backdropUrl }
                                    }
                                    tvSeasons = com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper.buildTvSeasons(
                                        seasonGroups = groups,
                                        episodesBySeason = providerEpisodesBySeason,
                                        tmdbSeasons = tmdbSeasonsRaw,
                                        fallbackSeason = currentSeason,
                                        fallbackTotalEpisodes = totalEpisodes
                                    )
                                }
                            }

                            if (effectiveTmdb <= 0) {
                                val cachedOtt = com.oam.zenithmovies.data.provider.OttMirrorClient.OttProvider
                                    .fromId(lockedProviderId)
                                    ?.let { ott ->
                                        listOfNotNull(providerPostLink, vegaStreamLink)
                                            .firstNotNullOfOrNull { link ->
                                                com.oam.zenithmovies.data.provider.OttMirrorClient.getCachedTmdbId(ott, link)
                                            }
                                    }
                                effectiveTmdb = meta?.tmdbId ?: cachedOtt ?: runCatching {
                                    val searchRes = com.oam.zenithmovies.data.api.TmdbApiService.instance
                                        .searchTv(query = seriesCleanName).results
                                    searchRes.firstOrNull {
                                        com.oam.zenithmovies.data.provider.TitleMatcher.isTitleMatch(seriesCleanName, it.name, isTv = true)
                                    }?.id ?: searchRes.firstOrNull()?.id
                                }.getOrNull() ?: -1
                                if (effectiveTmdb > 0) {
                                    withContext(Dispatchers.Main) {
                                        resolvedTmdbId = effectiveTmdb
                                    }
                                }
                            }
                        }

                        var loadedTmdbSeasons = tmdbSeasonsRaw
                        if (effectiveTmdb > 0) {
                            movieRepo.getTvDetails(effectiveTmdb).onSuccess { tv ->
                                val filteredSeasons = tv.seasons.orEmpty()
                                    .filter { it.seasonNumber > 0 }
                                    .sortedBy { it.seasonNumber }
                                loadedTmdbSeasons = filteredSeasons
                                withContext(Dispatchers.Main) {
                                    xrayTvDetails = tv
                                    tmdbSeasonsRaw = filteredSeasons
                                    if (seriesBackdropUrl.isNullOrBlank()) {
                                        seriesBackdropUrl = tv.fullBackdropUrl ?: tv.fullPosterUrl
                                    }
                                    if (artworkPosterUrl.isNullOrBlank()) {
                                        artworkPosterUrl = tv.fullPosterUrl ?: tv.fullBackdropUrl
                                    }
                                    tvSeasons = if (lockedProviderId != null) {
                                        com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper.buildTvSeasons(
                                            seasonGroups = groups,
                                            episodesBySeason = providerEpisodesBySeason,
                                            tmdbSeasons = filteredSeasons,
                                            fallbackSeason = currentSeason,
                                            fallbackTotalEpisodes = totalEpisodes
                                        )
                                    } else {
                                        filteredSeasons
                                    }
                                }
                            }
                        }

                        loadProviderAndTmdbSeasonEpisodes(
                            seasonNum = currentSeason,
                            groupsSnapshot = groups,
                            tmdbIdForLookup = effectiveTmdb,
                            tmdbSeasonsSnapshot = loadedTmdbSeasons
                        )
                    }
                }

                LaunchedEffect(currentSeason, isTv, resolvedTmdbId, lockedProviderId, isTrailer) {
                    if (!isTrailer && isTv && (resolvedTmdbId > 0 || lockedProviderId != null)) {
                        loadSeasonEpisodes(currentSeason)
                    }
                }

                val currentSeasonEpisodeCount = remember(seasonEpisodesMap, tvSeasons, currentSeason, totalEpisodes) {
                    seasonEpisodesMap[currentSeason]?.size?.takeIf { it > 0 }
                        ?: tvSeasons.firstOrNull { it.seasonNumber == currentSeason }?.episodeCount?.takeIf { it > 0 }
                        ?: totalEpisodes
                }
                val hasNextSeason = remember(tvSeasons, currentSeason) {
                    tvSeasons.any { it.seasonNumber > currentSeason && (it.episodeCount ?: 1) > 0 }
                }
                val hasNextEpisode = remember(isTrailer, isTv, currentEpisode, currentSeasonEpisodeCount, hasNextSeason) {
                    !isTrailer && isTv && (currentEpisode < currentSeasonEpisodeCount || hasNextSeason)
                }

                // Dialogs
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
                var cachedSubtitles by remember { mutableStateOf<List<com.oam.zenithmovies.streaming.model.SubtitleItem>>(emptyList()) }
                var onlineSubtitlesRevealed by remember(resolvedTmdbId, isTv, currentSeason, currentEpisode) { mutableStateOf(false) }
                var isLoadingOnlineSubtitles by remember(resolvedTmdbId, isTv, currentSeason, currentEpisode) { mutableStateOf(false) }

                // Dual Subtitle Manager
                val dualSubtitleManager = remember { DualSubtitleManager(this@PlayerActivity) }

                LaunchedEffect(playerEngine) {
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

                // Instant In-Memory Cache Check for 10ms Start
                val preCachedStreams = remember(tmdbId, isTv, currentSeason, currentEpisode, lockedProviderId) {
                    if (tmdbId > 0 && lockedProviderId == null) {
                        com.oam.zenithmovies.data.provider.StreamCacheManager.get(tmdbId, isTv, currentSeason, currentEpisode).orEmpty()
                    } else {
                        emptyList()
                    }
                }

                // All resolved multi-provider streams
                var multiProviderStreams by remember { mutableStateOf<List<StreamItem>>(preCachedStreams) }
                var initialResolvedStreams by remember { mutableStateOf<List<StreamItem>>(preCachedStreams) }
                var preservePositionOnSwitch by remember { mutableStateOf(false) }
                val failedStreamUrls = remember { java.util.concurrent.ConcurrentHashMap.newKeySet<String>() }
                val refreshedStreamUrls = remember { java.util.concurrent.ConcurrentHashMap.newKeySet<String>() }
                val refreshedStartupSlots = remember { java.util.concurrent.ConcurrentHashMap.newKeySet<String>() }
                val embedTriedEpisodes = remember { java.util.concurrent.ConcurrentHashMap<Pair<Int, Int>, MutableSet<String>>() }
                var pendingRefreshUrl by remember { mutableStateOf<String?>(null) }

                fun launchStreamRefreshForActivePlayer(
                    targetStream: StreamItem,
                    preservePositionMs: Long,
                    fallbackToNextOnMiss: Boolean
                ) {
                    val targetSeason = currentSeason
                    val targetEpisode = currentEpisode
                    pendingRefreshUrl = targetStream.url
                    playerEngine.setExternalRefreshInProgress(true)

                    ZenithToastManager.show(
                        this@PlayerActivity,
                        "Refreshing ${targetStream.serverName} link..."
                    )

                    lifecycleScope.launch(Dispatchers.IO) {
                        var freshStreams: List<StreamItem> = emptyList()
                        try {
                            RemoteSourceFailures.clearUrl(targetStream.url)
                            com.oam.zenithmovies.data.provider.StreamCacheManager.invalidate(
                                tmdbId = tmdbId,
                                isTv = isTv,
                                season = targetSeason,
                                episode = targetEpisode
                            )
                            val currentEpisodeLink = activeLockedEpisodeLink ?: vegaStreamLink
                            freshStreams = if (lockedProviderId != null && currentEpisodeLink != null) {
                                val ottProvider = com.oam.zenithmovies.data.provider.OttMirrorClient.OttProvider.fromId(lockedProviderId)
                                val fastLocked = kotlinx.coroutines.withTimeoutOrNull(
                                    if (ottProvider != null) 8_000L else 25_000L
                                ) {
                                    VegaProviderRepository.getStreamsFast(
                                        providerId = lockedProviderId,
                                        link = currentEpisodeLink,
                                        type = vegaStreamType,
                                        fallbackTitle = seriesCleanName,
                                        maxHandshakeWaitMs = 4_500L
                                    ).filter { it.url.startsWith("http", ignoreCase = true) }
                                }.orEmpty()
                                if (fastLocked.isNotEmpty() || ottProvider == null) {
                                    fastLocked
                                } else {
                                    val cachedOttTmdbId = com.oam.zenithmovies.data.provider.OttMirrorClient
                                        .getCachedTmdbId(ottProvider, currentEpisodeLink)
                                        ?: providerPostLink?.let {
                                            com.oam.zenithmovies.data.provider.OttMirrorClient.getCachedTmdbId(ottProvider, it)
                                        }
                                        ?: resolvedTmdbId
                                    kotlinx.coroutines.withTimeoutOrNull(18_000L) {
                                        MultiProviderResolver.resolveAllStreams(
                                            tmdbId = cachedOttTmdbId,
                                            initialTitle = seriesCleanName,
                                            isTv = isTv,
                                            season = targetSeason,
                                            episode = targetEpisode,
                                            imdbId = extraImdbId,
                                            releaseYear = extraReleaseYear,
                                            preferredAudio = targetStream.audioInfo.ifBlank { initialStreamAudio },
                                            bypassOttMirrorMode = true,
                                            onFirstStream = {},
                                            onStreamsUpdated = {}
                                        )
                                    }.orEmpty()
                                }
                            } else {
                                kotlinx.coroutines.withTimeoutOrNull(18_000L) {
                                    MultiProviderResolver.resolveAllStreams(
                                        tmdbId = tmdbId,
                                        initialTitle = seriesCleanName,
                                        isTv = isTv,
                                        season = targetSeason,
                                        episode = targetEpisode,
                                        imdbId = extraImdbId,
                                        releaseYear = extraReleaseYear,
                                        preferredServer = com.oam.zenithmovies.data.repository.ServerPreference(
                                            mediaKey = com.oam.zenithmovies.data.provider.StreamCacheManager.makeKey(
                                                tmdbId,
                                                isTv,
                                                targetSeason,
                                                targetEpisode
                                            ),
                                            serverName = targetStream.serverName,
                                            providerId = targetStream.providerId,
                                            qualityBadge = targetStream.qualityBadge
                                        ),
                                        preferredAudio = targetStream.audioInfo.ifBlank { initialStreamAudio },
                                        onFirstStream = {},
                                        onStreamsUpdated = {}
                                    )
                                }.orEmpty()
                            }
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            Log.w("PlayerActivity", "Link refresh failed for ${targetStream.serverName}: ${e.message}")
                        } finally {
                            withContext(Dispatchers.Main + kotlinx.coroutines.NonCancellable) {
                                if (pendingRefreshUrl == targetStream.url) {
                                    pendingRefreshUrl = null
                                }
                                playerEngine.setExternalRefreshInProgress(false)
                            }
                        }

                        runOnUiThread {
                            val sameEpisode = (currentSeason == targetSeason && currentEpisode == targetEpisode)
                            val activeStream = (engine.playbackState.value as? PlaybackState.PlayingNative)?.stream
                            val sameActiveStream = activeStream?.url == targetStream.url
                            if (!sameEpisode || !sameActiveStream || isFinishing || isDestroyed) {
                                return@runOnUiThread
                            }

                            freshStreams.forEach { RemoteSourceFailures.clearUrl(it.url) }
                            val refreshedSlots = freshStreams.map {
                                "${it.providerId.lowercase()}|${it.serverName.lowercase()}"
                            }.toSet()
                            val keptPrevious = multiProviderStreams.filterNot { old ->
                                "${old.providerId.lowercase()}|${old.serverName.lowercase()}" in refreshedSlots
                            }
                            val mergedPool = (freshStreams + keptPrevious).distinctBy { it.url }
                            val cleanPool = mergedPool.filter { it.url !in failedStreamUrls }
                            if (cleanPool.isNotEmpty()) {
                                multiProviderStreams = cleanPool
                            }

                            val refreshedMatch = MultiProviderResolver.findRefreshedMatch(
                                targetStream,
                                freshStreams.filter { it.url !in failedStreamUrls }
                            )
                            val alternateCandidate = if (refreshedMatch == null) {
                                val altUrl = com.oam.zenithmovies.streaming.player.StreamErrorRecoveryPolicy
                                    .selectAlternateUrlForFailedRefresh(
                                        failedUrl = targetStream.url,
                                        candidateUrls = mergedPool.map { it.url to it.serverName },
                                        failedUrls = failedStreamUrls,
                                        urlQualities = mergedPool.associate { it.url to it.qualityBadge },
                                        preferredQualityBadge = targetStream.qualityBadge
                                    )
                                mergedPool.firstOrNull { it.url == altUrl }
                            } else {
                                null
                            }

                            val replacement = when {
                                refreshedMatch != null -> refreshedMatch
                                alternateCandidate != null -> alternateCandidate
                                !fallbackToNextOnMiss -> targetStream
                                else -> null
                            }

                            if (replacement != null) {
                                if (replacement.url != targetStream.url) {
                                    failedStreamUrls.add(targetStream.url)
                                }
                                RemoteSourceFailures.clearUrl(replacement.url)
                                Log.i(
                                    "PlayerActivity",
                                    "Resuming with refreshed/alternate stream [${replacement.serverName}] at ${preservePositionMs}ms"
                                )
                                if (preservePositionMs > 0L) {
                                    playerEngine.initialResumePositionMs = preservePositionMs
                                    preservePositionOnSwitch = true
                                }
                                engine.handleCapturedStream(replacement)
                                if (replacement.url == activeStream?.url) {
                                    playerEngine.playStream(
                                        stream = replacement,
                                        preservePosition = preservePositionMs > 0L,
                                        initialPositionMs = preservePositionMs,
                                        forceReload = true
                                    )
                                }
                            } else if (fallbackToNextOnMiss) {
                                val handled = playerEngine.onStreamPlaybackFailed?.invoke(targetStream) == true
                                if (!handled) {
                                    if (!isInPictureInPictureMode) {
                                        showServerDialog = true
                                    }
                                    playerEngine.showPlaybackError(
                                        "Playback failed on ${targetStream.serverName}. Please select another server."
                                    )
                                }
                            } else {
                                playerEngine.retry()
                            }
                        }
                    }
                }
                val hasInitialRelease = remember {
                    isLocalOfflinePlayback ||
                        (!initialStreamUrl.isNullOrBlank() &&
                            initialStreamUrl.startsWith("http") &&
                            !initialStreamUrl.startsWith("dummy://") &&
                            !initialStreamUrl.startsWith("multi://")) || preCachedStreams.isNotEmpty()
                }
                var isInitialReleaseResolving by remember { mutableStateOf(hasInitialRelease && preCachedStreams.isEmpty() && !isLocalOfflinePlayback) }

                val localVideoPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        try {
                            contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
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
                            mediaType = StreamMediaType.PROGRESSIVE,
                            isDirectFile = true
                        )
                        engine.handleCapturedStream(localStream)
                    }
                }

                val subtitleFilePickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        try {
                            contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        } catch (_: Exception) {}
                        lifecycleScope.launch(Dispatchers.IO) {
                            try {
                                var displayName = "Custom Subtitle"
                                contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                    if (nameIdx != -1 && cursor.moveToFirst()) {
                                        displayName = cursor.getString(nameIdx) ?: displayName
                                    }
                                }
                                val inputStream = contentResolver.openInputStream(uri)
                                if (inputStream != null) {
                                    val dir = File(cacheDir, "subtitles").apply { mkdirs() }
                                    val ext = if (displayName.endsWith(".vtt", ignoreCase = true)) "vtt" else "srt"
                                    val targetFile = File(dir, "local_${System.currentTimeMillis()}.$ext")
                                    targetFile.outputStream().use { out -> inputStream.copyTo(out) }
                                    val subItem = com.oam.zenithmovies.streaming.model.SubtitleItem(
                                        url = Uri.fromFile(targetFile).toString(),
                                        language = "und",
                                        label = displayName,
                                        mimeType = if (ext == "vtt") androidx.media3.common.MimeTypes.TEXT_VTT else androidx.media3.common.MimeTypes.APPLICATION_SUBRIP,
                                        source = com.oam.zenithmovies.streaming.model.SubtitleSource.LOCAL,
                                        releaseName = displayName
                                    )
                                    val cues = SubtitleParser.parse(targetFile)
                                    val parsedTrack = ParsedSubtitleTrack(
                                        id = subItem.url,
                                        label = displayName,
                                        language = "en",
                                        cues = cues
                                    )
                                    withContext(Dispatchers.Main) {
                                        dualSubtitleManager.setPrimaryTrack(parsedTrack)
                                        playerEngine.addCustomSubtitle(subItem, autoSelect = true)
                                        ZenithToastManager.show(this@PlayerActivity, "Added: $displayName")
                                    }
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    ZenithToastManager.show(this@PlayerActivity, "Failed to load subtitle file")
                                }
                            }
                        }
                    }
                }

                // Live TV Session State inside Zenith ExoPlayer
                val liveChannels = remember { initialLiveSession?.channels ?: emptyList() }
                var activeLiveChannel by remember { mutableStateOf(initialLiveSession?.initialChannel) }
                var liveAttemptCount by remember { mutableIntStateOf(1) }
                var liveResolveTrigger by remember { mutableIntStateOf(0) }
                var isLiveLocked by remember { mutableStateOf(false) }
                var showLiveChannelDrawer by remember { mutableStateOf(false) }
                var liveRetryJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

                val currentActiveEpisodeDto = remember(seasonEpisodesMap, currentSeason, currentEpisode) {
                    seasonEpisodesMap[currentSeason]?.firstOrNull { it.episodeNumber == currentEpisode }
                }
                val hasAnyModalDialogForXRay = showServerDialog || showAudioDialog || showSubtitleDialog ||
                    showAutoTranslateDialog || showSearchSubtitlesDialog || showSpeedDialog ||
                    showVideoEnhanceDialog || showEpisodesDialog || showCastDialog || showWatchTogetherDialog
                val xrayController = rememberPlayerXRayController(
                    tmdbId = resolvedTmdbId,
                    isTv = isTv,
                    cleanTitle = seriesCleanName,
                    season = currentSeason,
                    episode = currentEpisode,
                    episodeDto = currentActiveEpisodeDto,
                    episodeTitleFallback = currentEpisodeTitle,
                    lockedProviderId = lockedProviderId,
                    isLandscape = isLandscapeMode,
                    isInPip = isInPip,
                    isLiveTv = isLiveTvMode,
                    isTrailer = isTrailer,
                    isLocked = isLiveLocked,
                    isPlaybackActive = playbackState is PlaybackState.PlayingNative,
                    hasOtherModalOpen = hasAnyModalDialogForXRay,
                    uiState = playerUiState,
                    movieRepository = movieRepo,
                    preloadedMovieDetails = xrayMovieDetails,
                    preloadedTvDetails = xrayTvDetails
                )
                val liveDrawerListState = rememberLazyListState()

                val liveCurrentIndex = remember(activeLiveChannel, liveChannels) {
                    val ch = activeLiveChannel ?: return@remember -1
                    val exact = liveChannels.indexOfFirst { it == ch }
                    if (exact != -1) exact else liveChannels.indexOfFirst { it.id == ch.id && it.name == ch.name }
                }
                val livePrevChannel = remember(liveCurrentIndex, liveChannels) {
                    if (liveChannels.isNotEmpty() && liveCurrentIndex != -1) {
                        liveChannels[if (liveCurrentIndex > 0) liveCurrentIndex - 1 else liveChannels.size - 1]
                    } else null
                }
                val liveNextChannel = remember(liveCurrentIndex, liveChannels) {
                    if (liveChannels.isNotEmpty() && liveCurrentIndex != -1) {
                        liveChannels[if (liveCurrentIndex < liveChannels.size - 1) liveCurrentIndex + 1 else 0]
                    } else null
                }

                val switchToLiveChannel: (LiveChannel, String?) -> Unit = { target, toastPrefix ->
                    ZenithHaptics.tick(this@PlayerActivity)
                    liveRetryJob?.cancel()
                    liveRetryJob = null
                    liveAttemptCount = 1
                    activeLiveChannel = target
                    currentTitle = target.name
                    activeTitle = target.name
                    liveResolveTrigger++
                    if (!toastPrefix.isNullOrBlank()) {
                        ZenithToastManager.show(this@PlayerActivity, "$toastPrefix ${target.name}")
                    }
                }

                if (isLiveTvMode) {
                    DisposableEffect(livePrevChannel, liveNextChannel) {
                        onPipPrevChannelAction = {
                            livePrevChannel?.let { switchToLiveChannel(it, "⏮") }
                        }
                        onPipNextChannelAction = {
                            liveNextChannel?.let { switchToLiveChannel(it, "⏭") }
                        }
                        onDispose {
                            onPipPrevChannelAction = null
                            onPipNextChannelAction = null
                        }
                    }
                    LaunchedEffect(showLiveChannelDrawer, liveCurrentIndex) {
                        if (showLiveChannelDrawer && liveChannels.isNotEmpty()) {
                            liveDrawerListState.scrollToItem((liveCurrentIndex - 1).coerceAtLeast(0))
                        }
                    }
                }

                val serverPrefMgr = remember { PlaybackServerPreferenceManager.getInstance(this@PlayerActivity) }
                val appearanceManager = remember {
                    com.oam.zenithmovies.data.repository.AppearancePreferencesManager.getInstance(this@PlayerActivity)
                }
                val appearanceConfig by appearanceManager.configFlow.collectAsState()

                // Update active properties so periodic saver has latest episode
                LaunchedEffect(currentSeason, currentEpisode, currentTitle) {
                    activeSeason = currentSeason
                    activeEpisode = currentEpisode
                    activeTitle = currentTitle
                    activeEpisodeTitle = currentEpisodeTitle
                }

                // Update PiP actions when playback state changes
                LaunchedEffect(playerUiState.isPlaying) {
                    updatePipParams()
                }

                // When stream playback starts, register as preferred server and record success
                LaunchedEffect(currentSeason, currentEpisode, isTrailer, isLiveTvMode, resolvedTmdbId) {
                    playerEngine.onPlaybackStarted = { stream ->
                        isTransitioningToNextEpisode = false
                        if (isLiveTvMode) {
                            liveAttemptCount = 1
                        } else if (!isTrailer) {
                            if (tmdbId > 0) {
                                serverPrefMgr.savePreferredServer(
                                    tmdbId = tmdbId,
                                    isTv = isTv,
                                    season = currentSeason,
                                    episode = currentEpisode,
                                    stream = stream
                                )
                            }
                            com.oam.zenithmovies.ai.OnDeviceRecommendationEngine.getInstance(this@PlayerActivity)
                                .recordInteraction(
                                    tmdbId = resolvedTmdbId,
                                    title = seriesCleanName,
                                    isTv = isTv,
                                    isWatchAnchored = true,
                                    weightIncrement = 1.35
                                )
                        }
                    }
                }

                // Automatic next episode trigger on playback end
                LaunchedEffect(isTrailer, isLiveTvMode, currentSeason, currentEpisode, currentSeasonEpisodeCount, hasNextSeason) {
                    playerEngine.onPlaybackEnded = {
                        if (!isTrailer && !isLiveTvMode && isTv) {
                            if (currentEpisode < currentSeasonEpisodeCount || hasNextSeason) {
                                // Start 5s countdown overlay for next episode
                                nextEpisodeCountdown = 5
                            } else {
                                // Series/season finale reached!
                                isSeasonCompleted = true
                            }
                        }
                    }
                }

                val switchToEpisode: (Int, Int, String?) -> Unit = { targetSeason, targetEpisode, epTitleOverride ->
                    if (targetSeason != currentSeason || targetEpisode != currentEpisode) {
                        nextEpisodeCountdown = null
                        isSeasonCompleted = false
                        isTransitioningToNextEpisode = true

                        // Autosave progress before switching episodes
                        saveWatchProgress()

                        // Stop old playback cleanly and clear old episode tracks/subtitles
                        playerEngine.player?.stop()
                        playerEngine.initialResumePositionMs = 0L
                        dualSubtitleManager.turnOff()
                        cachedSubtitles = emptyList()
                        initialResolvedStreams = emptyList()
                        multiProviderStreams = emptyList()
                        failedStreamUrls.clear()
                        refreshedStreamUrls.clear()
                        pendingRefreshUrl = null

                        val resolvedEpName = epTitleOverride
                            ?: seasonEpisodesMap[targetSeason]
                                ?.firstOrNull { it.episodeNumber == targetEpisode }
                                ?.name
                                ?.takeIf { it.isNotBlank() }

                        val applyEpisodeSelection: (String?) -> Unit = { targetEpLink ->
                            activeLockedEpisodeLink = targetEpLink
                            currentVegaStreamLink = targetEpLink
                            currentSeason = targetSeason
                            currentEpisode = targetEpisode
                            activeSeason = targetSeason
                            activeEpisode = targetEpisode
                            val suffix = resolvedEpName?.let { " - $it" }.orEmpty()
                            val newTitle = "$seriesCleanName (S${targetSeason}:E${targetEpisode})$suffix"
                            currentTitle = newTitle
                            activeTitle = newTitle
                            val newEpTitle = resolvedEpName ?: "Episode $targetEpisode"
                            currentEpisodeTitle = newEpTitle
                            activeEpisodeTitle = newEpTitle
                            engine.setResolving("Connecting to fastest cloud server...")
                        }

                        if (lockedProviderId != null) {
                            val cachedList = providerEpisodesBySeason[targetSeason].orEmpty()
                            val cachedTargetEp = com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper
                                .findEpisodeForTarget(cachedList, targetEpisode)
                            if (cachedTargetEp != null) {
                                applyEpisodeSelection(cachedTargetEp.link)
                            } else {
                                lifecycleScope.launch(Dispatchers.IO) {
                                    loadProviderAndTmdbSeasonEpisodes(
                                        seasonNum = targetSeason,
                                        groupsSnapshot = providerSeasonGroups,
                                        tmdbIdForLookup = resolvedTmdbId,
                                        tmdbSeasonsSnapshot = tmdbSeasonsRaw
                                    )
                                    val fetchedTargetEp = com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper
                                        .findEpisodeForTarget(providerEpisodesBySeason[targetSeason].orEmpty(), targetEpisode)
                                    withContext(Dispatchers.Main) {
                                        applyEpisodeSelection(fetchedTargetEp?.link)
                                    }
                                }
                            }
                        } else {
                            applyEpisodeSelection(currentVegaStreamLink)
                        }
                    }
                }

                val triggerNextEpisode: () -> Unit = {
                    if (currentEpisode < currentSeasonEpisodeCount) {
                        switchToEpisode(currentSeason, currentEpisode + 1, null)
                    } else {
                        val nextSeasonObj = tvSeasons.firstOrNull { it.seasonNumber > currentSeason && (it.episodeCount ?: 1) > 0 }
                        if (nextSeasonObj != null) {
                            switchToEpisode(nextSeasonObj.seasonNumber, 1, null)
                        }
                    }
                }

                // Countdown timer effect
                LaunchedEffect(nextEpisodeCountdown) {
                    val count = nextEpisodeCountdown ?: return@LaunchedEffect
                    if (count > 0) {
                        delay(1000)
                        nextEpisodeCountdown = count - 1
                    } else {
                        nextEpisodeCountdown = null
                        triggerNextEpisode()
                    }
                }

                val availableStreams = remember(multiProviderStreams, currentSeason, currentEpisode, initialStreamAudio) {
                    val preferred = serverPrefMgr.getPreferredServer(tmdbId, isTv, currentSeason, currentEpisode)
                    val userAudioPref = serverPrefMgr.getPreferredAudioLanguage().takeIf { it != "auto" } ?: initialStreamAudio
                    MultiProviderResolver.sortStreams(multiProviderStreams, preferred, preferredAudio = userAudioPref)
                }

                // Wire automatic link refresh + multi-provider failover into NativePlayerEngine
                LaunchedEffect(availableStreams, currentSeason, currentEpisode, initialStreamAudio, isLiveTvMode) {
                    val liveFailover: (StreamItem) -> Boolean = liveFail@{ _ ->
                        val activeCh = activeLiveChannel ?: return@liveFail false
                        if (liveAttemptCount < 3) {
                            liveAttemptCount++
                            val nextAttempt = liveAttemptCount
                            runOnUiThread {
                                engine.setResolving("Connecting to ${activeCh.name} (Attempt $nextAttempt/3)...")
                            }
                            liveRetryJob?.cancel()
                            liveRetryJob = lifecycleScope.launch {
                                delay(2800)
                                liveResolveTrigger++
                            }
                            true
                        } else {
                            false
                        }
                    }

                    val failoverToNextMirror: (StreamItem) -> Boolean = failover@{ failedStream ->
                        if (isLiveTvMode) {
                            return@failover liveFailover(failedStream)
                        }
                        val activeStream = (engine.playbackState.value as? PlaybackState.PlayingNative)?.stream
                        if (activeStream != null && activeStream.url != failedStream.url) {
                            // Stale failure callback from a stream that was already switched away from
                            return@failover true
                        }
                        if (pendingRefreshUrl == failedStream.url) {
                            return@failover true
                        }
                        playerEngine.setExternalRefreshInProgress(false)
                        failedStreamUrls.add(failedStream.url)
                        if (!isTrailer) {
                            com.oam.zenithmovies.data.provider.StreamCacheManager.removeStream(
                                tmdbId = tmdbId,
                                isTv = isTv,
                                season = currentSeason,
                                episode = currentEpisode,
                                failedUrl = failedStream.url
                            )
                            lifecycleScope.launch(Dispatchers.IO) {
                                serverPrefMgr.recordServerFailure(failedStream.serverName, failedStream.providerId)
                            }
                        }
                        val failoverEligible = availableStreams.filterNot {
                            RemoteSourceFailures.isHostUnreachable(it.url)
                        }
                        val candidatePool = if (failoverEligible.isNotEmpty()) failoverEligible else availableStreams
                        val preferredUrl = com.oam.zenithmovies.streaming.player.StreamErrorRecoveryPolicy
                            .selectNextFailoverCandidateUrl(
                                availableUrls = candidatePool.map { it.url to it.serverName },
                                failedUrls = failedStreamUrls,
                                urlQualities = candidatePool.associate { it.url to it.qualityBadge },
                                preferredQualityBadge = failedStream.qualityBadge
                            )
                        val nextCandidate = availableStreams.firstOrNull { it.url == preferredUrl }
                        val maxFailoverCount = if (playerEngine.hasStartedPlayback) 2 else 4

                        val epKey = currentSeason to currentEpisode
                        val triedForEp = embedTriedEpisodes.getOrPut(epKey) {
                            java.util.Collections.synchronizedSet(mutableSetOf())
                        }
                        val nextEmbedFallbackIds = if (isTrailer) {
                            emptyList()
                        } else {
                            MultiProviderResolver.getEnabledEmbedFallbackIds().filter { embedId ->
                                !failedStream.providerId.equals(embedId, ignoreCase = true) &&
                                    availableStreams.none { it.providerId.equals(embedId, ignoreCase = true) } &&
                                    embedId !in triedForEp
                            }
                        }

                        if (nextCandidate != null && failedStreamUrls.size <= maxFailoverCount) {
                            RemoteSourceFailures.clearUrl(nextCandidate.url)
                            ZenithToastManager.show(
                                this@PlayerActivity,
                                "Switching to mirror: ${nextCandidate.serverName}..."
                            )
                            preservePositionOnSwitch = true
                            engine.handleCapturedStream(nextCandidate)
                            true
                        } else if (nextEmbedFallbackIds.isNotEmpty()) {
                            val targetSeason = currentSeason
                            val targetEpisode = currentEpisode
                            val targetKey = targetSeason to targetEpisode
                            val targetSet = embedTriedEpisodes.getOrPut(targetKey) {
                                java.util.Collections.synchronizedSet(mutableSetOf())
                            }
                            val resumePos = playerEngine.currentPlaybackPositionMs()
                            val firstLabel = MultiProviderResolver.getEmbedDisplayName(nextEmbedFallbackIds.first())
                            ZenithToastManager.show(
                                this@PlayerActivity,
                                "Switching to $firstLabel server..."
                            )
                            lifecycleScope.launch(Dispatchers.IO) {
                                var fallbackStreams: List<StreamItem> = emptyList()
                                for (embedId in nextEmbedFallbackIds) {
                                    if (!targetSet.add(embedId)) continue
                                    val resolved = MultiProviderResolver.resolveEmbedFallbackById(
                                        providerId = embedId,
                                        tmdbId = tmdbId,
                                        title = seriesCleanName,
                                        isTv = isTv,
                                        season = targetSeason,
                                        episode = targetEpisode
                                    ).filter { it.url !in failedStreamUrls }
                                    if (resolved.isNotEmpty()) {
                                        fallbackStreams = resolved
                                        break
                                    }
                                }
                                runOnUiThread {
                                    if (currentSeason != targetSeason || currentEpisode != targetEpisode || isFinishing || isDestroyed) {
                                        return@runOnUiThread
                                    }
                                    val playableFallback = fallbackStreams.firstOrNull()
                                    if (playableFallback != null) {
                                        multiProviderStreams = (multiProviderStreams + fallbackStreams).distinctBy { it.url }
                                        if (resumePos > 0L) {
                                            playerEngine.initialResumePositionMs = resumePos
                                            preservePositionOnSwitch = true
                                        }
                                        engine.handleCapturedStream(playableFallback)
                                    } else {
                                        if (!isInPictureInPictureMode) {
                                            ZenithToastManager.show(
                                                this@PlayerActivity,
                                                "Playback error on server. Please select a server manually.",
                                                isLong = true
                                            )
                                            showServerDialog = true
                                        }
                                        engine.setError("No playable streams found for this title.")
                                    }
                                }
                            }
                            true
                        } else {
                            if (!isInPictureInPictureMode) {
                                ZenithToastManager.show(
                                    this@PlayerActivity,
                                    "Playback error on server. Please select a server manually.",
                                    isLong = true
                                )
                                showServerDialog = true
                            }
                            playerEngine.showPlaybackError(
                                "Playback error on ${failedStream.serverName}. Please select another server."
                            )
                            false
                        }
                    }

                    playerEngine.onRefreshExpiredStream = refresh@{ expiredStream ->
                        if (!expiredStream.url.startsWith("http", ignoreCase = true) ||
                            expiredStream.providerId.equals("local", ignoreCase = true) ||
                            com.oam.zenithmovies.streaming.player.StreamErrorRecoveryPolicy.isStaticWorkerQuotaStream(
                                expiredStream.serverName,
                                expiredStream.url
                            )
                        ) {
                            return@refresh false
                        }
                        if (pendingRefreshUrl == expiredStream.url) {
                            return@refresh true
                        }
                        val refreshSlotKey = "${expiredStream.providerId.lowercase()}|${expiredStream.serverName.lowercase()}"
                        if (!playerEngine.hasStartedPlayback && !refreshedStartupSlots.add(refreshSlotKey)) {
                            return@refresh false
                        }
                        if (!refreshedStreamUrls.add(expiredStream.url)) {
                            return@refresh false
                        }
                        launchStreamRefreshForActivePlayer(
                            targetStream = expiredStream,
                            preservePositionMs = playerEngine.currentPlaybackPositionMs(),
                            fallbackToNextOnMiss = true
                        )
                        true
                    }

                    playerEngine.onStreamPlaybackFailed = failoverToNextMirror
                }

                val currentWatchTogetherMedia = remember(
                    resolvedTmdbId,
                    currentTitle,
                    seriesCleanName,
                    isTv,
                    currentSeason,
                    currentEpisode,
                    currentEpisodeTitle,
                    lockedProviderId,
                    currentVegaStreamLink
                ) {
                    com.oam.zenithmovies.watchtogether.WatchTogetherMediaPayload(
                        tmdbId = resolvedTmdbId,
                        title = currentTitle,
                        cleanTitle = seriesCleanName,
                        isTv = isTv,
                        season = currentSeason,
                        episode = currentEpisode,
                        episodeTitle = currentEpisodeTitle,
                        totalEpisodes = totalEpisodes,
                        posterUrl = artworkPosterUrl ?: seriesBackdropUrl,
                        backdropUrl = seriesBackdropUrl ?: artworkPosterUrl,
                        imdbId = extraImdbId,
                        releaseYear = extraReleaseYear,
                        lockedProviderId = lockedProviderId,
                        providerPostLink = providerPostLink,
                        vegaStreamLink = currentVegaStreamLink,
                        vegaStreamType = vegaStreamType
                    )
                }
                val wtManager = com.oam.zenithmovies.watchtogether.RememberWatchTogetherPlayerSync(
                    playerEngine = playerEngine,
                    currentMedia = currentWatchTogetherMedia,
                    hasPlaybackStarted = playerEngine.hasStartedPlayback || (playbackState is PlaybackState.PlayingNative && playerUiState.durationMs > 0L),
                    isPlaying = playerUiState.isPlaying,
                    currentPositionMs = playerUiState.currentPositionMs,
                    playbackSpeed = playerUiState.playbackSpeed,
                    initialSpecPositionMs = startPositionMs,
                    onRemoteEpisodeSwitch = { sNum, eNum, epName ->
                        if (isTv && (sNum != currentSeason || eNum != currentEpisode)) {
                            switchToEpisode(sNum, eNum, epName)
                        }
                    },
                    onRemoteTitleSwitch = { nextMedia, targetPosMs ->
                        playerEngine.player?.pause()
                        launchWatchTogetherPlayerActivity(
                            context = this@PlayerActivity,
                            media = nextMedia,
                            startPositionMs = targetPosMs,
                            startInLandscape = isLandscapeMode
                        )
                    },
                    onRoomEnded = {
                        playerEngine.player?.pause()
                    }
                )
                val wtRoomState by wtManager.uiState.collectAsState()

                BackHandler {
                    when {
                        showLiveChannelDrawer -> showLiveChannelDrawer = false
                        isLiveLocked -> isLiveLocked = false
                        else -> handleBackPress()
                    }
                }

                val playerRootBackdrop = rememberLayerBackdrop()
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(playerRootBackdrop)
                    ) {
                    // 0. Play pre-cached stream after rapid parallel health check (< 3s)
                    LaunchedEffect(preCachedStreams) {
                        if (preCachedStreams.isNotEmpty() && (initialStreamUrl.isNullOrBlank() || !initialStreamUrl.startsWith("http")) && engine.playbackState.value !is PlaybackState.PlayingNative) {
                            val preferred = serverPrefMgr.getPreferredServer(tmdbId, isTv, initialSeason, initialEpisode)
                            val userAudioPref = serverPrefMgr.getPreferredAudioLanguage().takeIf { it != "auto" } ?: initialStreamAudio
                            val sorted = MultiProviderResolver.sortStreams(preCachedStreams, preferred, userAudioPref)
                            val playableSorted = sorted.filter { it.serverName != "GDrive (download only)" }
                            val probed = kotlinx.coroutines.withContext(Dispatchers.IO) {
                                com.oam.zenithmovies.streaming.engine.StreamFastArbiter.findFastestHealthyStream(
                                    candidates = if (playableSorted.isNotEmpty()) playableSorted else sorted,
                                    preferredAudio = userAudioPref,
                                    failedUrls = failedStreamUrls
                                )
                            }
                            val target = probed
                                ?: playableSorted.firstOrNull { !RemoteSourceFailures.isHostUnreachable(it.url) }
                                ?: playableSorted.firstOrNull()
                                ?: sorted.firstOrNull()
                            if (target != null && (initialStreamUrl.isNullOrBlank() || !initialStreamUrl.startsWith("http")) && engine.playbackState.value !is PlaybackState.PlayingNative) {
                                Log.i("PlayerActivity", "Instant StreamCacheManager launch: [${target.serverName}] ${target.url}")
                                isInitialReleaseResolving = false
                                multiProviderStreams = sorted
                                engine.handleCapturedStream(target)
                            }
                        }
                    }

                    // 0b. Play user-chosen release immediately if provided
                    LaunchedEffect(initialStreamUrl) {
                        val streamUrl = initialStreamUrl
                        if (hasInitialRelease && !streamUrl.isNullOrBlank()) {
                            engine.setResolving("Connecting to $initialStreamAudio release ($initialStreamQuality)...")
                            if (VegaMoviesProvider.isResolvableIntermediateUrl(streamUrl)) {
                                lifecycleScope.launch(Dispatchers.IO) {
                                    try {
                                        val resolved = kotlinx.coroutines.withTimeoutOrNull(7000L) {
                                            runOnUiThread {
                                                engine.updateResolvingStatus("Unwrapping $initialStreamQuality release mirrors...")
                                            }
                                            VegaMoviesProvider.resolveReleaseToStreams(
                                                VegaMoviesProvider.VegaReleaseCandidate(
                                                    fullTitle = initialStreamTitle,
                                                    downloadUrl = streamUrl,
                                                    qualityBadge = initialStreamQuality,
                                                    audioInfo = initialStreamAudio,
                                                    sizeFormatted = ""
                                                ),
                                                isTv = isTv,
                                                targetEpisode = initialEpisode
                                            )
                                        }.orEmpty()

                                        if (resolved.isNotEmpty()) {
                                            runOnUiThread {
                                                engine.updateResolvingStatus("Found ${resolved.size} mirror(s) — testing fastest server...")
                                            }
                                        }
                                        val userAudioPref = serverPrefMgr.getPreferredAudioLanguage().takeIf { it != "auto" } ?: initialStreamAudio
                                        val target = com.oam.zenithmovies.streaming.engine.StreamFastArbiter.findFastestHealthyStream(
                                            candidates = resolved,
                                            preferredAudio = userAudioPref
                                        ) ?: resolved.firstOrNull { it.serverName.equals("CF Storage", true) }
                                        ?: resolved.firstOrNull { it.serverName.equals("Pixeldrain", true) }
                                        ?: resolved.firstOrNull { it.serverName.equals("GDrive (download only)", true) }
                                        ?: resolved.firstOrNull { it.serverName.equals("filepress", true) }
                                        ?: resolved.firstOrNull()

                                        if (target != null) {
                                            runOnUiThread {
                                                isInitialReleaseResolving = false
                                                initialResolvedStreams = resolved
                                                multiProviderStreams = (resolved + multiProviderStreams).distinctBy { it.url }
                                                engine.handleCapturedStream(target)
                                            }
                                        } else {
                                            runOnUiThread {
                                                isInitialReleaseResolving = false
                                                lifecycleScope.launch(Dispatchers.IO) {
                                                    val fallback = com.oam.zenithmovies.streaming.engine.StreamFastArbiter.findFastestHealthyStream(
                                                        candidates = multiProviderStreams,
                                                        preferredAudio = userAudioPref,
                                                        failedUrls = failedStreamUrls
                                                    ) ?: multiProviderStreams.firstOrNull { it.url !in failedStreamUrls }

                                                    runOnUiThread {
                                                        if (fallback != null) {
                                                            engine.handleCapturedStream(fallback)
                                                        } else {
                                                            engine.setResolving("Connecting to fastest cloud server...")
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    } catch (e: Exception) {
                                        Log.w("PlayerActivity", "Notice resolving initial stream: ${e.message}")
                                        runOnUiThread {
                                            isInitialReleaseResolving = false
                                            lifecycleScope.launch(Dispatchers.IO) {
                                                val userAudioPref = serverPrefMgr.getPreferredAudioLanguage().takeIf { it != "auto" } ?: initialStreamAudio
                                                val fallback = com.oam.zenithmovies.streaming.engine.StreamFastArbiter.findFastestHealthyStream(
                                                    candidates = multiProviderStreams,
                                                    preferredAudio = userAudioPref,
                                                    failedUrls = failedStreamUrls
                                                ) ?: multiProviderStreams.firstOrNull { it.url !in failedStreamUrls }

                                                runOnUiThread {
                                                    if (fallback != null) {
                                                        engine.handleCapturedStream(fallback)
                                                    } else {
                                                        engine.setResolving("Connecting to fastest cloud server...")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else if (isLocalOfflinePlayback) {
                                val normalizedUri = if (streamUrl.startsWith("/")) {
                                    Uri.fromFile(File(streamUrl)).toString()
                                } else {
                                    streamUrl
                                }
                                val offlineSubList = if (!offlineSubtitlePath.isNullOrBlank() && File(offlineSubtitlePath).exists()) {
                                    listOf(
                                        com.oam.zenithmovies.streaming.model.SubtitleItem(
                                            url = Uri.fromFile(File(offlineSubtitlePath)).toString(),
                                            language = "und",
                                            label = offlineSubtitleLabel.ifBlank { "Offline Subtitle" },
                                            mimeType = androidx.media3.common.MimeTypes.TEXT_VTT,
                                            source = com.oam.zenithmovies.streaming.model.SubtitleSource.LOCAL
                                        )
                                    )
                                } else emptyList()

                                val localStream = StreamItem(
                                    url = normalizedUri,
                                    title = initialStreamTitle,
                                    serverName = initialStreamServer,
                                    qualityBadge = initialStreamQuality,
                                    audioInfo = initialStreamAudio,
                                    providerId = "local",
                                    providerName = "Offline Download",
                                    mediaType = StreamMediaType.PROGRESSIVE,
                                    subtitles = offlineSubList,
                                    isDirectFile = true
                                )
                                isInitialReleaseResolving = false
                                multiProviderStreams = listOf(localStream)
                                engine.handleCapturedStream(localStream)

                                val subFile = offlineSubtitlePath?.let { File(it) }?.takeIf { it.exists() }
                                val subItem = offlineSubList.firstOrNull()
                                if (subFile != null && subItem != null) {
                                    lifecycleScope.launch(Dispatchers.IO) {
                                        runCatching {
                                            val cues = SubtitleParser.parse(subFile)
                                            val parsedTrack = ParsedSubtitleTrack(
                                                id = subItem.url,
                                                label = subItem.label ?: "Offline Subtitle",
                                                language = "en",
                                                cues = cues
                                            )
                                            withContext(Dispatchers.Main) {
                                                dualSubtitleManager.setPrimaryTrack(parsedTrack)
                                                playerEngine.addCustomSubtitle(subItem, autoSelect = true)
                                            }
                                        }
                                    }
                                }
                            } else if (streamUrl.startsWith("http")) {
                                val detectedLangs = com.oam.zenithmovies.streaming.player.AudioLanguageDetector.detectLanguages(
                                    initialStreamTitle,
                                    initialStreamAudio
                                )
                                val isMulti = com.oam.zenithmovies.streaming.player.AudioLanguageDetector.isMultiAudio(
                                    initialStreamTitle,
                                    initialStreamAudio
                                )
                                val directStream = StreamItem(
                                    url = streamUrl,
                                    title = initialStreamTitle,
                                    serverName = initialStreamServer,
                                    qualityBadge = initialStreamQuality,
                                    audioInfo = initialStreamAudio,
                                    audioLanguages = detectedLangs,
                                    isMultiAudio = isMulti,
                                    providerId = initialStreamProviderId,
                                    providerName = initialStreamProviderName,
                                    mediaType = initialStreamMediaType,
                                    headers = initialStreamHeaders,
                                    isDirectFile = initialStreamMediaType == StreamMediaType.PROGRESSIVE
                                )
                                isInitialReleaseResolving = false
                                multiProviderStreams = (listOf(directStream) + multiProviderStreams).distinctBy { it.url }
                                engine.handleCapturedStream(directStream)
                            } else {
                                isInitialReleaseResolving = false
                            }
                        } else {
                            isInitialReleaseResolving = false
                        }
                    }

                    // 1. Pre-fetch external online subtitles silently in background (Smart Hybrid:
                    // keep hidden from main list unless user taps "Load online subtitles")
                    LaunchedEffect(resolvedTmdbId, isTv, currentSeason, currentEpisode, isLiveTvMode) {
                        if (isLiveTvMode || resolvedTmdbId <= 0) return@LaunchedEffect
                        try {
                            val subs = SubtitleRepository.fetchSubtitles(
                                tmdbId = resolvedTmdbId,
                                isTv = isTv,
                                season = currentSeason,
                                episode = currentEpisode
                            )
                            if (subs.isNotEmpty()) {
                                cachedSubtitles = subs
                                if (onlineSubtitlesRevealed) {
                                    playerEngine.setAvailableSubtitles(subs)
                                }
                            }
                        } catch (e: Exception) {
                            Log.w("PlayerActivity", "Subtitle prefetch error: ${e.message}")
                        }
                    }

                    suspend fun resolveTrailerForPlayer() {
                        val trailerSeason = if (isTv && initialSeason > 0) initialSeason else null
                        val statusMsg = if (trailerSeason != null) {
                            "Fetching Season $trailerSeason official trailer from YouTube..."
                        } else {
                            "Fetching official trailer from YouTube..."
                        }
                        runOnUiThread {
                            engine.updateResolvingStatus(statusMsg)
                        }
                        val resolved = kotlinx.coroutines.withTimeoutOrNull(35_000L) {
                            com.oam.zenithmovies.data.provider.TrailerResolver.resolveTrailerStreams(
                                title = seriesCleanName,
                                releaseYear = extraReleaseYear,
                                isTv = isTv,
                                seasonNumber = trailerSeason
                            )
                        }
                        val playable = resolved?.streams.orEmpty()
                        if (playable.isNotEmpty()) {
                            val sorted = MultiProviderResolver.sortStreams(
                                playable,
                                preferredServer = null,
                                preferredAudio = serverPrefMgr.getPreferredAudioLanguage().takeIf { it != "auto" } ?: initialStreamAudio
                            )
                            val firstTarget = com.oam.zenithmovies.streaming.engine.StreamFastArbiter
                                .findFastestHealthyStream(
                                    candidates = sorted,
                                    preferredAudio = serverPrefMgr.getPreferredAudioLanguage().takeIf { it != "auto" } ?: initialStreamAudio,
                                    failedUrls = failedStreamUrls
                                ) ?: sorted.first()
                            runOnUiThread {
                                multiProviderStreams = sorted
                                if (engine.playbackState.value !is PlaybackState.PlayingNative) {
                                    engine.handleCapturedStream(firstTarget)
                                }
                            }
                        } else {
                            runOnUiThread {
                                if (engine.playbackState.value !is PlaybackState.PlayingNative) {
                                    val errText = if (trailerSeason != null) {
                                        "Official Season $trailerSeason trailer is unavailable on YouTube."
                                    } else {
                                        "Official trailer is unavailable on YouTube for this title."
                                    }
                                    engine.setError(errText)
                                }
                            }
                        }
                    }

                    // 2. Launch Stream Resolution (Live TV if isLiveTvMode, Trailer if isTrailer, locked single-provider if set, else MultiProvider)
                    LaunchedEffect(resolvedTmdbId, isTv, currentSeason, currentEpisode, lockedProviderId, currentVegaStreamLink, isTrailer, isLiveTvMode, isLocalOfflinePlayback) {
                        if (isLiveTvMode || isLocalOfflinePlayback) return@LaunchedEffect
                        val activeProviderLink = currentVegaStreamLink
                        lifecycleScope.launch(Dispatchers.IO) {
                            try {
                                if (isTrailer) {
                                    resolveTrailerForPlayer()
                                    return@launch
                                }
                                if (lockedProviderId != null && activeProviderLink != null) {
                                    val providerTitle = CatalogProviderManager.getProviderInfo(lockedProviderId)?.displayName
                                        ?: lockedProviderId
                                    val ottProvider = com.oam.zenithmovies.data.provider.OttMirrorClient.OttProvider.fromId(lockedProviderId)
                                    val preferredAudioChoice = serverPrefMgr.getPreferredAudioLanguage().takeIf { it != "auto" } ?: initialStreamAudio
                                    val preWarmed = com.oam.zenithmovies.data.provider.StreamCacheManager
                                        .getProviderStreams(lockedProviderId, activeProviderLink)
                                    var usedCloudFallback = false
                                    val rawStreams = if (!preWarmed.isNullOrEmpty()) {
                                        preWarmed
                                    } else {
                                        runOnUiThread {
                                            engine.updateResolvingStatus("Connecting to $providerTitle...")
                                        }
                                        val primaryStreams = kotlinx.coroutines.withTimeoutOrNull(
                                            if (ottProvider != null) 14_000L else 42_000L
                                        ) {
                                            if (ottProvider != null) {
                                                VegaProviderRepository.getStreamsFast(
                                                    providerId = lockedProviderId,
                                                    link = activeProviderLink,
                                                    type = vegaStreamType,
                                                    fallbackTitle = seriesCleanName,
                                                    maxHandshakeWaitMs = 9_500L
                                                )
                                            } else {
                                                VegaProviderRepository.getStreams(
                                                    providerId = lockedProviderId,
                                                    link = activeProviderLink,
                                                    type = vegaStreamType,
                                                    fallbackTitle = seriesCleanName
                                                )
                                            }
                                        }?.also { fetched ->
                                            if (fetched.isNotEmpty()) {
                                                com.oam.zenithmovies.data.provider.StreamCacheManager.putProviderStreams(
                                                    lockedProviderId,
                                                    activeProviderLink,
                                                    fetched
                                                )
                                            }
                                        }
                                        val postSyncStreams = if (
                                            ottProvider != null &&
                                            primaryStreams.orEmpty().none {
                                                it.url.startsWith("http://", ignoreCase = true) ||
                                                    it.url.startsWith("https://", ignoreCase = true)
                                            }
                                        ) {
                                            var syncWaitedMs = 0L
                                            var notified = false
                                            while (
                                                (com.oam.zenithmovies.core.network.WafResolver.activeChallenge.value != null && syncWaitedMs < 35_000L) ||
                                                (com.oam.zenithmovies.data.provider.OttMirrorClient.isSessionRefreshActive() && syncWaitedMs < 14_000L)
                                            ) {
                                                if (!notified) {
                                                    notified = true
                                                    runOnUiThread {
                                                        engine.updateResolvingStatus("Verifying OTT Mirror session...")
                                                    }
                                                }
                                                kotlinx.coroutines.delay(500L)
                                                syncWaitedMs += 500L
                                            }
                                            if (syncWaitedMs > 0L) {
                                                kotlinx.coroutines.withTimeoutOrNull(6_000L) {
                                                    VegaProviderRepository.getStreamsFast(
                                                        providerId = lockedProviderId,
                                                        link = activeProviderLink,
                                                        type = vegaStreamType,
                                                        fallbackTitle = seriesCleanName,
                                                        maxHandshakeWaitMs = 2_000L
                                                    )
                                                }?.also { fetched ->
                                                    if (fetched.isNotEmpty()) {
                                                        com.oam.zenithmovies.data.provider.StreamCacheManager.putProviderStreams(
                                                            lockedProviderId,
                                                            activeProviderLink,
                                                            fetched
                                                        )
                                                    }
                                                }
                                            } else {
                                                primaryStreams
                                            }
                                        } else {
                                            primaryStreams
                                        }
                                        val hasFastPlayable = postSyncStreams.orEmpty().any {
                                            it.url.startsWith("http://", ignoreCase = true) ||
                                                it.url.startsWith("https://", ignoreCase = true)
                                        }
                                        if (hasFastPlayable || ottProvider == null) {
                                            postSyncStreams
                                        } else {
                                            usedCloudFallback = true
                                            val cachedOttTmdbId = com.oam.zenithmovies.data.provider.OttMirrorClient
                                                .getCachedTmdbId(ottProvider, activeProviderLink)
                                                ?: providerPostLink?.let {
                                                    com.oam.zenithmovies.data.provider.OttMirrorClient.getCachedTmdbId(ottProvider, it)
                                                }
                                                ?: resolvedTmdbId
                                            val preferredFallbackServer = if (cachedOttTmdbId > 0) {
                                                serverPrefMgr.getPreferredServer(cachedOttTmdbId, isTv, currentSeason, currentEpisode)
                                            } else {
                                                null
                                            }
                                            runOnUiThread {
                                                engine.updateResolvingStatus("Session syncing — checking fast cloud mirrors...")
                                            }
                                            kotlinx.coroutines.withTimeoutOrNull(25_000L) {
                                                MultiProviderResolver.resolveAllStreams(
                                                    tmdbId = cachedOttTmdbId,
                                                    initialTitle = seriesCleanName,
                                                    isTv = isTv,
                                                    season = currentSeason,
                                                    episode = currentEpisode,
                                                    imdbId = extraImdbId,
                                                    releaseYear = extraReleaseYear,
                                                    preferredServer = preferredFallbackServer,
                                                    preferredAudio = preferredAudioChoice,
                                                    includeBackgroundEmbeds = true,
                                                    bypassOttMirrorMode = true,
                                                    onStatusUpdate = { status ->
                                                        runOnUiThread {
                                                            engine.updateResolvingStatus(status)
                                                        }
                                                    },
                                                    onFirstStream = { firstStream ->
                                                        runOnUiThread {
                                                            val currentState = engine.playbackState.value
                                                            if (!isInitialReleaseResolving &&
                                                                currentState !is PlaybackState.PlayingNative
                                                            ) {
                                                                engine.handleCapturedStream(firstStream)
                                                            }
                                                        }
                                                    },
                                                    onStreamsUpdated = { updatedList ->
                                                        runOnUiThread {
                                                            multiProviderStreams = (multiProviderStreams + updatedList).distinctBy { it.url }
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    val playable = rawStreams.orEmpty().filter {
                                        it.url.startsWith("http://", ignoreCase = true) ||
                                            it.url.startsWith("https://", ignoreCase = true)
                                    }
                                    if (playable.isNotEmpty()) {
                                        val sorted = MultiProviderResolver.sortStreams(
                                            playable,
                                            preferredServer = null,
                                            preferredAudio = preferredAudioChoice
                                        )
                                        val firstTarget = if (!usedCloudFallback && engine.playbackState.value !is PlaybackState.PlayingNative) {
                                            com.oam.zenithmovies.streaming.engine.StreamFastArbiter
                                                .findFastestHealthyStream(
                                                    candidates = sorted,
                                                    preferredAudio = preferredAudioChoice,
                                                    failedUrls = failedStreamUrls
                                                ) ?: sorted.first()
                                        } else {
                                            sorted.first()
                                        }
                                        runOnUiThread {
                                            multiProviderStreams = (multiProviderStreams + sorted).distinctBy { it.url }
                                            if (engine.playbackState.value !is PlaybackState.PlayingNative) {
                                                engine.handleCapturedStream(firstTarget)
                                            }
                                        }
                                    } else {
                                        val hasMagnet = rawStreams.orEmpty().any {
                                            it.url.startsWith("magnet:", ignoreCase = true)
                                        }
                                        runOnUiThread {
                                            if (engine.playbackState.value !is PlaybackState.PlayingNative) {
                                                val msg = when {
                                                    hasMagnet -> "$providerTitle returned magnet/torrent links only (Debrid/HTTP URL needed for player)."
                                                    rawStreams == null -> "$providerTitle timed out. Please try again."
                                                    else -> "No playable streams found on $providerTitle."
                                                }
                                                engine.setError(msg)
                                            }
                                        }
                                    }
                                    return@launch
                                }

                                val preferred = serverPrefMgr.getPreferredServer(tmdbId, isTv, currentSeason, currentEpisode)

                                val finalStreams = kotlinx.coroutines.withTimeoutOrNull(55_000L) {
                                    MultiProviderResolver.resolveAllStreams(
                                        tmdbId = resolvedTmdbId,
                                        initialTitle = seriesCleanName,
                                        isTv = isTv,
                                        season = currentSeason,
                                        episode = currentEpisode,
                                        imdbId = extraImdbId,
                                        releaseYear = extraReleaseYear,
                                        preferredServer = preferred,
                                        preferredAudio = serverPrefMgr.getPreferredAudioLanguage().takeIf { it != "auto" } ?: initialStreamAudio,
                                        includeBackgroundEmbeds = true,
                                        onStatusUpdate = { status ->
                                            runOnUiThread {
                                                engine.updateResolvingStatus(status)
                                            }
                                        },
                                        onFirstStream = { firstStream ->
                                            runOnUiThread {
                                                val currentState = engine.playbackState.value
                                                if (!isInitialReleaseResolving &&
                                                    currentState !is PlaybackState.PlayingNative
                                                ) {
                                                    engine.handleCapturedStream(firstStream)
                                                }
                                            }
                                        },
                                        onStreamsUpdated = { updatedList ->
                                            runOnUiThread {
                                                multiProviderStreams = (initialResolvedStreams + multiProviderStreams + updatedList).distinctBy { it.url }
                                            }
                                        }
                                    )
                                }
                                runOnUiThread {
                                    if (finalStreams.isNullOrEmpty() && engine.playbackState.value !is PlaybackState.PlayingNative) {
                                        val msg = when {
                                            extraIsUnreleased -> extraReleaseDateLabel?.let {
                                                "This title hasn't been released yet (Releases $it). No streams are available."
                                            } ?: "This title has not been released yet. No streams are available."
                                            finalStreams == null -> "Stream search timed out. No streams found for this title."
                                            else -> "No playable streams found for this title."
                                        }
                                        engine.setError(msg)
                                    }
                                }
                            } catch (e: Exception) {
                                Log.w("PlayerActivity", "MultiProvider resolution error: ${e.message}")
                                runOnUiThread {
                                    if (engine.playbackState.value !is PlaybackState.PlayingNative) {
                                        engine.setError("Failed to connect to streaming servers: ${e.message}")
                                    }
                                }
                            }
                        }
                    }

                    // Collect background VidLink/VidFast discoveries so manual Server dialog stays updated
                    LaunchedEffect(tmdbId, isTv, currentSeason, currentEpisode) {
                        MultiProviderResolver.backgroundStreamUpdates.collect { update ->
                            if (update.tmdbId == tmdbId &&
                                update.isTv == isTv &&
                                update.season == currentSeason &&
                                update.episode == currentEpisode &&
                                update.streams.isNotEmpty()
                            ) {
                                val merged = (initialResolvedStreams + multiProviderStreams + update.streams).distinctBy { it.url }
                                if (merged.size != multiProviderStreams.size) {
                                    multiProviderStreams = merged
                                    if (!isInitialReleaseResolving && engine.playbackState.value is PlaybackState.Resolving) {
                                        val candidate = merged.firstOrNull { it.url !in failedStreamUrls }
                                        if (candidate != null) {
                                            engine.handleCapturedStream(candidate)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2b. Live TV Playback Resolver (primary worker / Manish Worker / zio.m3u / cookie & ClearKey fallback)
                    LaunchedEffect(isLiveTvMode, activeLiveChannel, liveResolveTrigger) {
                        if (!isLiveTvMode) return@LaunchedEffect
                        val liveCh = activeLiveChannel ?: return@LaunchedEffect
                        val attemptSnap = liveAttemptCount
                        playerEngine.player?.stop()
                        engine.setResolving(
                            if (attemptSnap > 1) {
                                "Connecting to ${liveCh.name} (Attempt $attemptSnap/3)..."
                            } else {
                                "Connecting to ${liveCh.name}..."
                            }
                        )
                        var resolvedPair: Pair<String, Map<String, String>>? = null
                        var lastErr: Exception? = null
                        try {
                            resolvedPair = withContext(Dispatchers.IO) {
                                LiveTvRepository.resolveChannelPlayback(liveCh, attemptSnap)
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            lastErr = e
                        }

                        if (resolvedPair == null) {
                            if (liveAttemptCount < 3) {
                                liveAttemptCount++
                                delay(2800)
                                liveResolveTrigger++
                            } else {
                                engine.setError(
                                    lastErr?.localizedMessage
                                        ?: "Unable to connect to ${liveCh.name}. Try reloading or switching channels."
                                )
                            }
                            return@LaunchedEffect
                        }

                        val (resolvedUrl, resolvedKeysMap) = resolvedPair
                        val lowerUrl = resolvedUrl.lowercase()
                        val mediaType = when {
                            lowerUrl.contains(".mpd") || lowerUrl.contains("format=mpd") || lowerUrl.contains("/dash/") ->
                                StreamMediaType.DASH
                            lowerUrl.contains(".m3u8") || lowerUrl.contains("m3u") || lowerUrl.contains("/hls/") ->
                                StreamMediaType.HLS
                            else -> StreamMediaType.HLS
                        }
                        val isJioCdn = resolvedUrl.contains("jio.com") || resolvedUrl.contains("bpk-tv")
                        val defaultUa = if (isJioCdn) {
                            "PlayTV/7.1.5 (Linux;Android 8.1.0) ExoPlayerLib/2.11.7"
                        } else {
                            LiveTvRepository.DEFAULT_USER_AGENT
                        }
                        val liveHeaders = LinkedHashMap<String, String>()
                        liveHeaders["User-Agent"] = defaultUa
                        if (resolvedUrl.contains("slivcdn.com", ignoreCase = true) ||
                            liveCh.category.contains("Sony", ignoreCase = true)
                        ) {
                            liveHeaders["Referer"] = "https://www.sonyliv.com/"
                            liveHeaders["Origin"] = "https://www.sonyliv.com"
                            liveHeaders["User-Agent"] =
                                "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                            if (resolvedUrl.contains("hdnea=")) {
                                val sToken = resolvedUrl.substringAfter("hdnea=").substringBefore("&")
                                if (sToken.isNotBlank()) liveHeaders["Cookie"] = "hdnea=$sToken"
                            }
                        }
                        liveCh.headers?.let { custom ->
                            custom.forEach { (k, v) ->
                                if (k.equals("user-agent", ignoreCase = true)) {
                                    liveHeaders["User-Agent"] = v
                                } else {
                                    liveHeaders[k] = v
                                }
                            }
                        }
                        val hdneaToken = if (resolvedUrl.contains("__hdnea__")) {
                            resolvedUrl.substringAfter("__hdnea__=").substringBefore("&").takeIf { it.isNotBlank() }
                        } else {
                            null
                        }
                        val liveStream = StreamItem(
                            url = resolvedUrl,
                            headers = liveHeaders,
                            cookie = hdneaToken?.let { "__hdnea__=$it" },
                            mediaType = mediaType,
                            mimeType = if (mediaType == StreamMediaType.DASH) "application/dash+xml" else "application/vnd.apple.mpegurl",
                            title = liveCh.name,
                            providerId = "livetv",
                            providerName = "Live TV",
                            serverName = liveCh.category,
                            qualityBadge = "Live",
                            audioInfo = "Original",
                            stripDefaultReferer = true,
                            clearKeyMap = resolvedKeysMap,
                            isLiveStream = true
                        )
                        multiProviderStreams = listOf(liveStream)
                        engine.handleCapturedStream(liveStream)
                    }

                    // 3. Initialize resolving on initial start only if no initial release was pre-selected
                    LaunchedEffect(Unit) {
                        if (!hasInitialRelease && !isLiveTvMode) {
                            engine.setResolving(
                                when {
                                    isTrailer && isTv && initialSeason > 0 ->
                                        "Fetching Season $initialSeason official trailer from YouTube..."
                                    isTrailer -> "Fetching official trailer from YouTube..."
                                    else -> "Connecting to fastest cloud server..."
                                }
                            )
                        }
                    }

                    // Layer A: Native ExoPlayer Screen
                    if (playbackState is PlaybackState.PlayingNative) {
                        val nativeState = playbackState as PlaybackState.PlayingNative
                        LaunchedEffect(nativeState.stream) {
                            // Start native video playback immediately!
                            val shouldPreserve = preservePositionOnSwitch
                            preservePositionOnSwitch = false
                            playerEngine.playStream(nativeState.stream, preservePosition = shouldPreserve)
                            val initialVisibleSubs = SubtitleRepository.filterVisibleExternalSubtitles(
                                streamSubtitles = nativeState.stream.subtitles,
                                localSubtitles = emptyList(),
                                onlineSubtitles = cachedSubtitles,
                                includeOnlineSubtitles = onlineSubtitlesRevealed
                            )
                            if (initialVisibleSubs.isNotEmpty()) {
                                playerEngine.setAvailableSubtitles(initialVisibleSubs)
                            }
                        }

                        val displayStreams = remember(availableStreams, nativeState.stream) {
                            if (availableStreams.any { it.url == nativeState.stream.url }) {
                                availableStreams
                            } else {
                                listOf(nativeState.stream) + availableStreams
                            }
                        }

                        val dualSubState by dualSubtitleManager.state.collectAsState()
                        LaunchedEffect(playerUiState.subtitleDelayMs) {
                            dualSubtitleManager.updatePlaybackPosition(
                                playerEngine.uiState.value.currentPositionMs,
                                playerUiState.subtitleDelayMs
                            )
                        }
                        val isSubtitleActive = (playerUiState.selectedSubtitleTrackIndex >= 0) ||
                            (dualSubState.mode != SubtitleMode.OFF)

                        val aspectRatioLabel = PlayerResizeHelper.resizeModeLabel(currentAspectRatioMode)

                        val playerModalBackdrop = rememberLayerBackdrop()
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black)
                                .layerBackdrop(playerModalBackdrop)
                        ) {
                            NativePlayerScreen(
                                title = if (isLiveTvMode) (activeLiveChannel?.name ?: currentTitle) else currentTitle,
                                playerEngine = playerEngine,
                                uiState = playerUiState,
                                dualSubtitleManager = dualSubtitleManager,
                                activeServerName = nativeState.stream.serverName,
                                activeQualityBadge = nativeState.stream.qualityBadge,
                                activeAudioLabel = nativeState.stream.audioInfo,
                                serverCount = displayStreams.size,
                                isTv = isTv && !isTrailer && !isLiveTvMode,
                                hasNextEpisode = hasNextEpisode,
                                isSubtitleActive = isSubtitleActive,
                                isCasting = castSessionState.connectedDevice != null,
                                castDeviceName = castSessionState.connectedDevice?.name,
                                aspectRatioLabel = aspectRatioLabel,
                                resizeMode = currentAspectRatioMode,
                                isInPipMode = isInPip,
                                isLandscape = isLandscapeMode,
                                isLiveTv = isLiveTvMode,
                                liveChannelCategory = activeLiveChannel?.category.orEmpty(),
                                liveChannelLogoUrl = activeLiveChannel?.logo,
                                liveChannelCount = liveChannels.size,
                                isMuted = playerUiState.isMuted,
                                isLocked = isLiveLocked,
                                isChannelDrawerVisible = showLiveChannelDrawer,
                                onToggleLock = {
                                    isLiveLocked = !isLiveLocked
                                    if (isLiveLocked) {
                                        showLiveChannelDrawer = false
                                        showAudioDialog = false
                                        showSpeedDialog = false
                                        showVideoEnhanceDialog = false
                                        showCastDialog = false
                                    }
                                },
                                onToggleMute = { playerEngine.toggleMute() },
                                onReloadLiveStream = {
                                    liveRetryJob?.cancel()
                                    liveAttemptCount = 1
                                    liveResolveTrigger++
                                },
                                onPreviousChannel = {
                                    livePrevChannel?.let { switchToLiveChannel(it, "⏮") }
                                },
                                onNextChannel = {
                                    liveNextChannel?.let { switchToLiveChannel(it, "⏭") }
                                },
                                onToggleChannelDrawer = {
                                    showLiveChannelDrawer = !showLiveChannelDrawer
                                },
                                channelDrawerContent = if (isLiveTvMode && liveChannels.isNotEmpty()) {
                                    {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(Color.Black.copy(alpha = 0.78f))
                                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                        ) {
                                            Text(
                                                text = "Quick Channels (${liveChannels.size})",
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(bottom = 8.dp)
                                            )
                                            LazyRow(
                                                state = liveDrawerListState,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                itemsIndexed(
                                                    liveChannels,
                                                    key = { idx, ch -> "${ch.id}_${ch.streamUrl}_$idx" }
                                                ) { idx, ch ->
                                                    val isCurrent = idx == liveCurrentIndex
                                                    Column(
                                                        modifier = Modifier
                                                            .width(114.dp)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(
                                                                if (isCurrent) {
                                                                    com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent.copy(alpha = 0.24f)
                                                                } else {
                                                                    Color.White.copy(alpha = 0.08f)
                                                                }
                                                            )
                                                            .border(
                                                                width = if (isCurrent) 1.5.dp else 1.dp,
                                                                color = if (isCurrent) {
                                                                    com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent
                                                                } else {
                                                                    Color.White.copy(alpha = 0.12f)
                                                                },
                                                                shape = RoundedCornerShape(10.dp)
                                                            )
                                                            .clickable {
                                                                showLiveChannelDrawer = false
                                                                switchToLiveChannel(ch, null)
                                                            }
                                                            .padding(8.dp),
                                                        horizontalAlignment = Alignment.CenterHorizontally
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(38.dp)
                                                                .clip(RoundedCornerShape(6.dp))
                                                                .background(Color.Black.copy(alpha = 0.45f)),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            if (!ch.logo.isNullOrBlank()) {
                                                                ChannelLogoImage(
                                                                    logoUrl = ch.logo,
                                                                    contentDescription = ch.name,
                                                                    modifier = Modifier
                                                                        .fillMaxSize()
                                                                        .padding(3.dp),
                                                                    placeholderColor = Color.Transparent,
                                                                    contentScale = ContentScale.Fit
                                                                )
                                                            } else {
                                                                Icon(
                                                                    imageVector = Icons.Rounded.Tv,
                                                                    contentDescription = null,
                                                                    tint = Color.LightGray,
                                                                    modifier = Modifier.size(18.dp)
                                                                )
                                                            }
                                                        }
                                                        Spacer(modifier = Modifier.height(5.dp))
                                                        Text(
                                                            text = ch.name,
                                                            color = if (isCurrent) com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent else Color.White,
                                                            fontSize = 10.5.sp,
                                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            textAlign = TextAlign.Center
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else null,
                                onToggleFullscreen = {
                                    applyOrientationMode(!isLandscapeMode)
                                },
                                showXRayPill = xrayController.showPill,
                                isXRayOpen = xrayController.isDrawerVisible,
                                onToggleXRay = { xrayController.toggleFromPill() },
                                isWatchTogetherActive = wtRoomState.isActive,
                                watchTogetherBadgeText = if (wtRoomState.isActive) "${wtRoomState.displayCode} • ${wtRoomState.participantCount}" else "",
                                watchTogetherUnreadCount = wtRoomState.unreadChatCount,
                                showWatchTogetherButton = !isLiveTvMode && !isTrailer,
                                onOpenWatchTogether = {
                                    wtManager.markChatRead()
                                    showWatchTogetherDialog = true
                                },
                                wtRoomState = wtRoomState,
                                onTogglePlayPauseSynced = {
                                    if (wtRoomState.isActive && !wtRoomState.canLocalControl) {
                                        ZenithToastManager.show(this@PlayerActivity, "Only the host can control playback right now")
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
                                onSeekToSynced = { targetMs ->
                                    if (wtRoomState.isActive && !wtRoomState.canLocalControl) {
                                        ZenithToastManager.show(this@PlayerActivity, "Only the host can seek right now")
                                        wtManager.requestResync()
                                    } else {
                                        playerEngine.seekTo(targetMs)
                                        wtManager.notifyLocalSeek(targetMs, playerUiState.isPlaying, playerUiState.playbackSpeed)
                                    }
                                },
                                onSeekBySynced = { offsetMs ->
                                    if (wtRoomState.isActive && !wtRoomState.canLocalControl) {
                                        ZenithToastManager.show(this@PlayerActivity, "Only the host can skip right now")
                                        wtManager.requestResync()
                                    } else {
                                        val targetMs = (playerEngine.currentPlaybackPositionMs() + offsetMs).coerceAtLeast(0L)
                                        playerEngine.seekBy(offsetMs)
                                        wtManager.notifyLocalSeek(targetMs, playerUiState.isPlaying, playerUiState.playbackSpeed)
                                    }
                                },
                                onPlayerViewReady = { pv -> playerViewRef = pv },
                                onBackClick = { handleBackPress() },
                                onEnterPip = { enterPipMode() },
                                onOpenCastDialog = { showCastDialog = true },
                                onOpenServerDialog = { showServerDialog = true },
                                onOpenAudioTracks = { showAudioDialog = true },
                                onOpenSubtitleTracks = { showSubtitleDialog = true },
                                onOpenEpisodes = { showEpisodesDialog = true },
                                onOpenSpeedDialog = { showSpeedDialog = true },
                                onOpenVideoEnhanceDialog = { showVideoEnhanceDialog = true },
                                onNextEpisode = { triggerNextEpisode() },
                                onToggleAspectRatio = {
                                    val nextMode = PlayerResizeHelper.nextResizeMode(currentAspectRatioMode)
                                    currentAspectRatioMode = nextMode
                                    val label = PlayerResizeHelper.resizeModeLabel(nextMode)
                                    playerViewRef?.let { pv ->
                                        PlayerResizeHelper.applyResizeMode(
                                            playerView = pv,
                                            targetMode = nextMode,
                                            fallbackVideoWidth = playerUiState.activeVideoWidth,
                                            fallbackVideoHeight = playerUiState.activeVideoHeight
                                        )
                                    }
                                    ZenithToastManager.show(this@PlayerActivity, "Screen: $label")
                                },
                                onOpenExternalPlayer = {
                                    playerEngine.player?.pause()
                                    com.oam.zenithmovies.streaming.player.ExternalPlayerLauncher.openStreamInExternalPlayer(
                                        context = this@PlayerActivity,
                                        stream = nativeState.stream,
                                        displayTitle = currentTitle
                                    )
                                },
                                onRetry = {
                                    if (isLiveTvMode) {
                                        liveRetryJob?.cancel()
                                        liveAttemptCount = 1
                                        liveResolveTrigger++
                                    } else {
                                        val currentActiveStream = nativeState.stream
                                        val errMsg = playerUiState.errorMessage.orEmpty()
                                        failedStreamUrls.clear()
                                        refreshedStreamUrls.clear()
                                        RemoteSourceFailures.clearUrl(currentActiveStream.url)
                                        val isStaticCfWorker = com.oam.zenithmovies.streaming.player.StreamErrorRecoveryPolicy
                                            .isStaticWorkerQuotaStream(currentActiveStream.serverName, currentActiveStream.url)
                                        val isAuthOrDenied = errMsg.contains("403", ignoreCase = true) ||
                                            errMsg.contains("401", ignoreCase = true) ||
                                            errMsg.contains("429", ignoreCase = true) ||
                                            errMsg.contains("denied access", ignoreCase = true)
                                        if (isStaticCfWorker && isAuthOrDenied) {
                                            if (playerEngine.onStreamPlaybackFailed?.invoke(currentActiveStream) != true) {
                                                playerEngine.retry()
                                            }
                                        } else if (isAuthOrDenied &&
                                            currentActiveStream.url.startsWith("http", ignoreCase = true) &&
                                            !currentActiveStream.providerId.equals("local", ignoreCase = true)
                                        ) {
                                            launchStreamRefreshForActivePlayer(
                                                targetStream = currentActiveStream,
                                                preservePositionMs = playerEngine.currentPlaybackPositionMs(),
                                                fallbackToNextOnMiss = false
                                            )
                                        } else {
                                            playerEngine.retry()
                                        }
                                    }
                                }
                            )
                        }

                        // Next-Episode Countdown Overlay (Shown over ending video if TV)
                        if (!isInPip && nextEpisodeCountdown != null) {
                            val nextEpNumber = if (currentEpisode < currentSeasonEpisodeCount) currentEpisode + 1 else 1
                            val nextSeasonNumber = if (currentEpisode < currentSeasonEpisodeCount) {
                                currentSeason
                            } else {
                                tvSeasons.firstOrNull { it.seasonNumber > currentSeason }?.seasonNumber ?: currentSeason
                            }
                            NextEpisodeCountdownOverlay(
                                season = nextSeasonNumber,
                                episode = nextEpNumber,
                                countdown = nextEpisodeCountdown ?: 5,
                                backdrop = playerModalBackdrop,
                                onPlayNow = { triggerNextEpisode() },
                                onCancel = { nextEpisodeCountdown = null }
                            )
                        }

                        // Season Completed Overlay
                        if (!isInPip && isSeasonCompleted) {
                            SeasonCompletedOverlay(
                                title = currentTitle,
                                season = currentSeason,
                                backdrop = playerModalBackdrop,
                                onReplay = {
                                    isSeasonCompleted = false
                                    playerEngine.seekTo(0L)
                                    playerEngine.togglePlayPause()
                                },
                                onDismiss = { finish() }
                            )
                        }

                        // Transitioning to Next Episode Loading Overlay
                        if (!isInPip && isTransitioningToNextEpisode) {
                            NextEpisodeLoadingOverlay(
                                season = currentSeason,
                                episode = currentEpisode
                            )
                        }

                        if (showServerDialog && !isInPip) {
                            val performStreamSwitch: (StreamItem, List<StreamItem>) -> Unit = { target, fallbacks ->
                                playerEngine.switchStreamSeamlessly(
                                    targetStream = target,
                                    fallbackStreams = fallbacks,
                                    onSwitchCommitted = { committedStream ->
                                        pendingRefreshUrl = null
                                        playerEngine.setExternalRefreshInProgress(false)
                                        failedStreamUrls.remove(committedStream.url)
                                        RemoteSourceFailures.clearUrl(committedStream.url)
                                        preservePositionOnSwitch = true
                                        serverPrefMgr.savePreferredServer(
                                            tmdbId = tmdbId,
                                            isTv = isTv,
                                            season = currentSeason,
                                            episode = currentEpisode,
                                            stream = committedStream
                                        )
                                        engine.handleCapturedStream(committedStream)
                                    },
                                    onAllCandidatesFailed = { failedTarget, reason ->
                                        ZenithToastManager.show(
                                            this@PlayerActivity,
                                            "${failedTarget.qualityBadge} unavailable ($reason). Staying on ${nativeState.stream.qualityBadge}."
                                        )
                                    }
                                )
                            }

                            ServerSelectionDialog(
                                streams = displayStreams,
                                currentStream = nativeState.stream,
                                qualities = playerUiState.videoQualities,
                                selectedQualityIndex = playerUiState.selectedQualityIndex,
                                backdrop = playerModalBackdrop,
                                onSelectStream = { selectedStream ->
                                    if (selectedStream.url != nativeState.stream.url) {
                                        performStreamSwitch(selectedStream, emptyList())
                                    } else {
                                        playerEngine.recoverIfNeeded(autoPlay = true)
                                    }
                                },
                                onSelectQualityStream = { targetQualityStream ->
                                    if (targetQualityStream.url == nativeState.stream.url) {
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
                                    com.oam.zenithmovies.streaming.player.ExternalPlayerLauncher.openStreamInExternalPlayer(
                                        context = this@PlayerActivity,
                                        stream = nativeState.stream,
                                        displayTitle = currentTitle
                                    )
                                },
                                onDismiss = { showServerDialog = false }
                            )
                        }

                        if (showAudioDialog && !isInPip) {
                            AudioTrackDialog(
                                tracks = playerUiState.audioTracks,
                                selectedIndex = playerUiState.selectedAudioTrackIndex,
                                audioDelayMs = playerUiState.audioDelayMs,
                                allStreams = displayStreams,
                                backdrop = playerModalBackdrop,
                                onSelectTrack = { playerEngine.selectAudioTrack(it) },
                                onAdjustAudioDelay = { playerEngine.adjustAudioDelay(it) },
                                onResetAudioDelay = { playerEngine.resetAudioDelay() },
                                onSwitchServer = { showServerDialog = true },
                                onDismiss = { showAudioDialog = false }
                            )
                        }

                        if (showSubtitleDialog && !isInPip) {
                            SubtitleTrackDialog(
                                tracks = playerUiState.subtitleTracks,
                                selectedIndex = playerUiState.selectedSubtitleTrackIndex,
                                subtitleDelayMs = playerUiState.subtitleDelayMs,
                                isAutoTranslateActive = dualSubtitleManager.state.collectAsState().value.mode == SubtitleMode.AUTO_TRANSLATE,
                                autoTranslateLanguage = dualSubtitleManager.state.collectAsState().value.selectedLanguage?.displayName,
                                onlineSubtitlesCount = cachedSubtitles.size,
                                onlineSubtitlesLoaded = onlineSubtitlesRevealed,
                                isLoadingOnlineSubtitles = isLoadingOnlineSubtitles,
                                backdrop = playerModalBackdrop,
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
                                    } else if (resolvedTmdbId > 0 && !isLoadingOnlineSubtitles) {
                                        isLoadingOnlineSubtitles = true
                                        lifecycleScope.launch(Dispatchers.IO) {
                                            val fetched = runCatching {
                                                SubtitleRepository.fetchSubtitles(
                                                    tmdbId = resolvedTmdbId,
                                                    isTv = isTv,
                                                    season = currentSeason,
                                                    episode = currentEpisode
                                                )
                                            }.getOrDefault(emptyList())
                                            withContext(Dispatchers.Main) {
                                                isLoadingOnlineSubtitles = false
                                                if (fetched.isNotEmpty()) {
                                                    cachedSubtitles = fetched
                                                    playerEngine.setAvailableSubtitles(fetched)
                                                } else {
                                                    ZenithToastManager.show(this@PlayerActivity, "No online subtitles found for this title")
                                                }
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

                        if (showAutoTranslateDialog && !isInPip) {
                            DualSubtitleDialog(
                                dualSubtitleManager = dualSubtitleManager,
                                tracks = playerUiState.subtitleTracks,
                                selectedIndex = playerUiState.selectedSubtitleTrackIndex,
                                subtitleDelayMs = playerUiState.subtitleDelayMs,
                                backdrop = playerModalBackdrop,
                                onSelectPrimaryTrack = { trackIdx ->
                                    playerEngine.selectSubtitleTrack(trackIdx)
                                },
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
                                    val detectedSource = if (curPrimary != null && curPrimary.cues.isNotEmpty()) {
                                        SubtitleTranslationManager.detectSourceLanguage(curPrimary.cues, curPrimary.language)
                                    } else null

                                    // If current primary track is valid English, translate directly
                                    if (curPrimary != null && curPrimary.cues.isNotEmpty() && detectedSource != "ar") {
                                        dualSubtitleManager.translateTo(targetLang)
                                    } else {
                                        // Prioritize English external subtitle track
                                        val candidate = playerUiState.subtitleTracks.firstOrNull { track ->
                                            track.externalSubtitle != null && (
                                                    track.language.startsWith("en", ignoreCase = true) ||
                                                            track.label.contains("English", ignoreCase = true) ||
                                                            track.label.contains("eng", ignoreCase = true)
                                                    )
                                        } ?: cachedSubtitles.firstOrNull { sub ->
                                            sub.language?.startsWith("en", ignoreCase = true) == true ||
                                                    sub.label?.contains("English", ignoreCase = true) == true
                                        }?.let { subItem ->
                                            NativePlayerEngine.SubtitleTrackInfo(
                                                index = 0,
                                                label = subItem.label ?: "English",
                                                language = "en",
                                                isSelected = false,
                                                externalSubtitle = subItem
                                            )
                                        } ?: playerUiState.subtitleTracks.firstOrNull { track ->
                                            track.externalSubtitle != null && !track.language.startsWith("ar", ignoreCase = true)
                                        } ?: playerUiState.subtitleTracks.firstOrNull { it.externalSubtitle != null }

                                        if (candidate?.externalSubtitle != null) {
                                            lifecycleScope.launch(Dispatchers.IO) {
                                                val file = SubtitleRepository.downloadSubtitleFile(this@PlayerActivity, candidate.externalSubtitle)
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
                                onSelectOriginal = {
                                    val curPrimary = dualSubtitleManager.state.value.primaryTrack
                                    val detectedSource = if (curPrimary != null && curPrimary.cues.isNotEmpty()) {
                                        SubtitleTranslationManager.detectSourceLanguage(curPrimary.cues, curPrimary.language)
                                    } else null

                                    if (curPrimary != null && curPrimary.cues.isNotEmpty() && detectedSource != "ar") {
                                        dualSubtitleManager.setOriginalOnly()
                                    } else {
                                        val candidate = playerUiState.subtitleTracks.firstOrNull { track ->
                                            track.externalSubtitle != null && (
                                                    track.language.startsWith("en", ignoreCase = true) ||
                                                            track.label.contains("English", ignoreCase = true) ||
                                                            track.label.contains("eng", ignoreCase = true)
                                                    )
                                        } ?: cachedSubtitles.firstOrNull { sub ->
                                            sub.language?.startsWith("en", ignoreCase = true) == true ||
                                                    sub.label?.contains("English", ignoreCase = true) == true
                                        }?.let { subItem ->
                                            NativePlayerEngine.SubtitleTrackInfo(
                                                index = 0,
                                                label = subItem.label ?: "English",
                                                language = "en",
                                                isSelected = false,
                                                externalSubtitle = subItem
                                            )
                                        } ?: playerUiState.subtitleTracks.firstOrNull { track ->
                                            track.externalSubtitle != null && !track.language.startsWith("ar", ignoreCase = true)
                                        } ?: playerUiState.subtitleTracks.firstOrNull { it.externalSubtitle != null }

                                        if (candidate?.externalSubtitle != null) {
                                            playerEngine.selectSubtitleTrack(candidate.index)
                                            lifecycleScope.launch(Dispatchers.IO) {
                                                val file = SubtitleRepository.downloadSubtitleFile(this@PlayerActivity, candidate.externalSubtitle)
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
                                                        dualSubtitleManager.setOriginalOnly()
                                                    }
                                                }
                                            }
                                        } else {
                                            dualSubtitleManager.setOriginalOnly()
                                        }
                                    }
                                },
                                onTurnOff = {
                                    dualSubtitleManager.turnOff()
                                    playerEngine.selectSubtitleTrack(-1)
                                },
                                onDismiss = { showAutoTranslateDialog = false }
                            )
                        }

                        if (showSearchSubtitlesDialog && !isInPip) {
                            SearchSubtitlesDialog(
                                initialTitle = currentTitle,
                                imdbId = null,
                                isTv = isTv,
                                currentSeason = currentSeason,
                                currentEpisode = currentEpisode,
                                backdrop = playerModalBackdrop,
                                onSubtitleSelected = { subItem ->
                                    playerEngine.addCustomSubtitle(subItem, autoSelect = true)
                                    lifecycleScope.launch(Dispatchers.IO) {
                                        val file = SubtitleRepository.downloadSubtitleFile(this@PlayerActivity, subItem)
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

                        if (showSpeedDialog && !isInPip) {
                            PlaybackSpeedDialog(
                                currentSpeed = playerUiState.playbackSpeed,
                                backdrop = playerModalBackdrop,
                                onSelectSpeed = { speed ->
                                    if (wtRoomState.isActive && !wtRoomState.canLocalControl) {
                                        ZenithToastManager.show(this@PlayerActivity, "Only the host can change speed right now")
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

                        if (showWatchTogetherDialog && !isInPip) {
                            WatchTogetherSheetDialog(
                                media = currentWatchTogetherMedia,
                                currentPositionMs = playerEngine.currentPlaybackPositionMs(),
                                isPlaying = playerUiState.isPlaying,
                                playbackSpeed = playerUiState.playbackSpeed,
                                backdrop = playerModalBackdrop,
                                onDismiss = { showWatchTogetherDialog = false }
                            )
                        }

                        if (showVideoEnhanceDialog && !isInPip) {
                            com.oam.zenithmovies.ai.VideoAiEnhancementsDialog(
                                sharpenEnabled = appearanceConfig.videoSharpeningEnabled,
                                sharpenLevel = com.oam.zenithmovies.ai.VideoSharpenLevel.fromId(appearanceConfig.videoSharpeningLevel),
                                ambilightEnabled = appearanceConfig.cinemaAmbilightEnabled,
                                ambilightLevel = com.oam.zenithmovies.ai.CinemaAmbilightLevel.fromId(appearanceConfig.cinemaAmbilightLevel),
                                performanceModeEnabled = appearanceConfig.performanceModeEnabled,
                                backdrop = playerModalBackdrop,
                                onToggleSharpen = { enabled ->
                                    appearanceManager.setVideoSharpeningEnabled(enabled)
                                    ZenithToastManager.show(
                                        this@PlayerActivity,
                                        if (enabled) "GPU Video Sharpening Activated" else "GPU Video Sharpening Off"
                                    )
                                },
                                onSelectSharpenLevel = { lvl ->
                                    appearanceManager.setVideoSharpeningLevel(lvl.id)
                                },
                                onToggleAmbilight = { enabled ->
                                    appearanceManager.setCinemaAmbilightEnabled(enabled)
                                    ZenithToastManager.show(
                                        this@PlayerActivity,
                                        if (enabled) "Cinema Ambilight Glow Activated" else "Cinema Ambilight Glow Off"
                                    )
                                },
                                onSelectAmbilightLevel = { lvl ->
                                    appearanceManager.setCinemaAmbilightLevel(lvl.id)
                                },
                                onDismiss = { showVideoEnhanceDialog = false }
                            )
                        }

                        if (showEpisodesDialog && isTv && !isInPip) {
                            EpisodesSelectionDialog(
                                seriesTitle = seriesCleanName,
                                seasons = tvSeasons,
                                currentSeason = currentSeason,
                                currentEpisode = currentEpisode,
                                seasonEpisodesMap = seasonEpisodesMap,
                                isEpisodesLoading = isEpisodesLoading,
                                fallbackBackdropUrl = seriesBackdropUrl,
                                fallbackTotalEpisodes = currentSeasonEpisodeCount,
                                backdrop = playerModalBackdrop,
                                onLoadSeason = { sNum -> loadSeasonEpisodes(sNum) },
                                onSelectEpisode = { targetS, targetE, epName ->
                                    switchToEpisode(targetS, targetE, epName)
                                },
                                onDismiss = { showEpisodesDialog = false }
                            )
                        }

                        if (showCastDialog && !isInPip) {
                            CastDevicesDialog(
                                castManager = localCastManager,
                                stream = nativeState.stream,
                                title = currentTitle,
                                currentPositionMs = playerUiState.currentPositionMs,
                                backdrop = playerModalBackdrop,
                                onPauseLocalPlayback = {
                                    if (playerEngine.uiState.value.isPlaying) {
                                        playerEngine.togglePlayPause()
                                    }
                                },
                                onDismiss = { showCastDialog = false }
                            )
                        }

                        // Landscape-only Frosted Liquid Glass X-Ray Cast & Scene Drawer
                        if (isLandscapeMode && !isInPip && !isLiveTvMode && !isTrailer) {
                            PlayerXRayDrawer(
                                visible = xrayController.isDrawerVisible,
                                data = xrayController.data,
                                currentPositionMs = playerUiState.currentPositionMs,
                                durationMs = playerUiState.durationMs,
                                playbackSpeed = playerUiState.playbackSpeed,
                                backdrop = playerModalBackdrop,
                                movieRepository = movieRepo,
                                onDismiss = { xrayController.dismissByUser() },
                                onOpenFullPersonFilmography = { person ->
                                    openMainActivityFromXRay {
                                        putExtra(com.oam.zenithmovies.MainActivity.EXTRA_OPEN_PERSON_ID, person.id)
                                        putExtra(com.oam.zenithmovies.MainActivity.EXTRA_OPEN_PERSON_NAME, person.name)
                                        putExtra(com.oam.zenithmovies.MainActivity.EXTRA_OPEN_PERSON_PROFILE, person.profileUrl)
                                        putExtra(com.oam.zenithmovies.MainActivity.EXTRA_OPEN_PERSON_ROLE, person.role)
                                    }
                                },
                                onOpenTitleDetails = { targetTmdbId, targetIsTv ->
                                    openMainActivityFromXRay {
                                        putExtra(com.oam.zenithmovies.MainActivity.EXTRA_OPEN_MEDIA_TMDB_ID, targetTmdbId)
                                        putExtra(com.oam.zenithmovies.MainActivity.EXTRA_OPEN_MEDIA_IS_TV, targetIsTv)
                                    }
                                }
                            )
                        }
                    }

                    // Loading Overlay: User-facing indicator while resolving streams
                    if (playbackState is PlaybackState.Resolving && !isInPip) {
                        val resolvingState = playbackState as PlaybackState.Resolving
                        SniffingLoadingView(
                            title = if (isLiveTvMode) (activeLiveChannel?.name ?: currentTitle) else currentTitle,
                            message = resolvingState.message,
                            posterUrl = if (isLiveTvMode) activeLiveChannel?.logo else (artworkPosterUrl ?: seriesBackdropUrl),
                            backdropUrl = if (isLiveTvMode) activeLiveChannel?.logo else (seriesBackdropUrl ?: artworkPosterUrl),
                            onCancel = { handleBackPress() },
                            providerName = when {
                                isLiveTvMode -> "Live TV • ${activeLiveChannel?.category ?: "Broadcast"}"
                                isTrailer -> "YouTube Trailer"
                                else -> "Zenith Cloud Engine"
                            },
                            applyStatusBarInset = !isLandscapeMode
                        )
                    }

                    // Error Overlay (when playback fails or no streams found)
                    if (playbackState is PlaybackState.Error && !isInPip) {
                        val errorState = playbackState as PlaybackState.Error
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFF0D0D12))
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            IconButton(
                                onClick = { handleBackPress() },
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .background(Color.White.copy(alpha = 0.1f), CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = Color.White
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CloudOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(56.dp)
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = "Unable to Stream",
                                    color = Color.White,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = errorState.message.ifBlank { "No verified streams could be resolved from streaming servers." },
                                    color = Color(0xFFAAAAAA),
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 32.dp)
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(
                                        onClick = {
                                            if (isLiveTvMode) {
                                                liveRetryJob?.cancel()
                                                liveAttemptCount = 1
                                                liveResolveTrigger++
                                                return@Button
                                            }
                                            if (isTrailer) {
                                                val retryMsg = if (isTv && initialSeason > 0) {
                                                    "Fetching Season $initialSeason official trailer from YouTube..."
                                                } else {
                                                    "Fetching official trailer from YouTube..."
                                                }
                                                engine.setResolving(retryMsg)
                                                failedStreamUrls.clear()
                                                lifecycleScope.launch(Dispatchers.IO) {
                                                    resolveTrailerForPlayer()
                                                }
                                                return@Button
                                            }
                                            engine.setResolving("Connecting to fastest streaming server...")
                                            embedTriedEpisodes.remove(currentSeason to currentEpisode)
                                            refreshedStartupSlots.clear()
                                            refreshedStreamUrls.clear()
                                            failedStreamUrls.clear()
                                            lifecycleScope.launch(Dispatchers.IO) {
                                            com.oam.zenithmovies.data.provider.StreamCacheManager.invalidate(
                                                tmdbId = tmdbId,
                                                isTv = isTv,
                                                season = currentSeason,
                                                episode = currentEpisode
                                            )
                                            MultiProviderResolver.clearEmbedProbeState(
                                                tmdbId = tmdbId,
                                                isTv = isTv,
                                                season = currentSeason,
                                                episode = currentEpisode
                                            )
                                            val finalStreams = kotlinx.coroutines.withTimeoutOrNull(55_000L) {
                                                MultiProviderResolver.resolveAllStreams(
                                                    tmdbId = tmdbId,
                                                    initialTitle = seriesCleanName,
                                                    isTv = isTv,
                                                    season = currentSeason,
                                                    episode = currentEpisode,
                                                    imdbId = extraImdbId,
                                                    releaseYear = extraReleaseYear,
                                                    preferredServer = serverPrefMgr.getPreferredServer(tmdbId, isTv, currentSeason, currentEpisode),
                                                    preferredAudio = serverPrefMgr.getPreferredAudioLanguage().takeIf { it != "auto" } ?: initialStreamAudio,
                                                    includeBackgroundEmbeds = true,
                                                    onStatusUpdate = { status ->
                                                        runOnUiThread {
                                                            engine.updateResolvingStatus(status)
                                                        }
                                                    },
                                                    onFirstStream = { firstStream ->
                                                        runOnUiThread {
                                                            engine.handleCapturedStream(firstStream)
                                                        }
                                                    },
                                                    onStreamsUpdated = { updatedList ->
                                                        runOnUiThread {
                                                            multiProviderStreams = (initialResolvedStreams + multiProviderStreams + updatedList).distinctBy { it.url }
                                                        }
                                                    }
                                                )
                                            }
                                            runOnUiThread {
                                                if (finalStreams.isNullOrEmpty() && engine.playbackState.value !is PlaybackState.PlayingNative) {
                                                    val msg = when {
                                                        extraIsUnreleased -> extraReleaseDateLabel?.let {
                                                            "This title hasn't been released yet (Releases $it). No streams are available."
                                                        } ?: "This title has not been released yet. No streams are available."
                                                        finalStreams == null -> "Stream search timed out. No streams found for this title."
                                                        else -> "No playable streams found for this title."
                                                    }
                                                    engine.setError(msg)
                                                }
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(24.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Retry")
                                }
                                if (isLiveTvMode && liveNextChannel != null) {
                                    OutlinedButton(
                                        onClick = { switchToLiveChannel(liveNextChannel, "⏭") },
                                        shape = RoundedCornerShape(24.dp)
                                    ) {
                                        Icon(Icons.Rounded.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Next Channel", color = Color.White)
                                    }
                                }
                                }
                            }
                        }
                    }
                    com.oam.zenithmovies.ui.common.WafSolverDialog()
                    }
                    if (!isInPip) {
                        LiquidGlassToastHost(
                            backdrop = playerRootBackdrop,
                            bottomPadding = 28.dp
                        )
                    }
                }
            }
        }
    }

    private fun saveWatchProgress() {
        if (intent.getBooleanExtra(EXTRA_IS_LIVE_TV, false)) return
        if (intent.getBooleanExtra(EXTRA_IS_TRAILER, false)) return
        val engine = nativePlayerEngine ?: return
        val currentPosition = engine.uiState.value.currentPositionMs
        val duration = engine.uiState.value.durationMs
        val tmdbId = intent.getIntExtra(EXTRA_TMDB_ID, -1)
        val lockedProviderId = intent.getStringExtra(EXTRA_LOCKED_PROVIDER_ID)?.takeIf { it.isNotBlank() }
        val activeStreamLink = (activeLockedEpisodeLink ?: intent.getStringExtra(EXTRA_VEGA_STREAM_LINK))
            ?.takeIf { it.isNotBlank() }
        if (tmdbId == -1 && (lockedProviderId == null || activeStreamLink == null)) return
        val isTv = intent.getBooleanExtra(EXTRA_IS_TV, false)
        val posterUrl = intent.getStringExtra(EXTRA_POSTER_URL)
        val backdropUrl = intent.getStringExtra(EXTRA_BACKDROP_URL)
        val cleanTitle = intent.getStringExtra(EXTRA_CLEAN_TITLE)?.takeIf { it.isNotBlank() }
        val providerPostLink = intent.getStringExtra(EXTRA_PROVIDER_POST_LINK)?.takeIf { it.isNotBlank() }
        val streamType = intent.getStringExtra(EXTRA_VEGA_STREAM_TYPE)?.takeIf { it.isNotBlank() }
        val totalEpisodes = intent.getIntExtra(EXTRA_TOTAL_EPISODES, 1).coerceAtLeast(1)
        val saveTitle = if (lockedProviderId != null && cleanTitle != null) cleanTitle else activeTitle

        if (currentPosition > 5_000L) {
            val savedItem = WatchProgressItem(
                tmdbId = tmdbId,
                title = saveTitle,
                posterUrl = posterUrl,
                backdropUrl = backdropUrl,
                isTv = isTv,
                season = activeSeason,
                episode = activeEpisode,
                episodeTitle = activeEpisodeTitle,
                lastPositionMs = currentPosition,
                durationMs = duration,
                providerId = lockedProviderId,
                providerStreamLink = activeStreamLink,
                providerPostLink = providerPostLink,
                providerStreamType = streamType,
                totalEpisodes = totalEpisodes
            )
            WatchProgressRepository.getInstance(this).saveProgress(savedItem)
            com.oam.zenithmovies.ai.OnDeviceRecommendationEngine.getInstance(this)
                .recordWatchProgressSignal(savedItem)
        }
    }

    fun buildPipRestoreSnapshot(): PipSessionStore.PipRestoreSnapshot {
        val currentPos = nativePlayerEngine?.currentPlaybackPositionMs()?.coerceAtLeast(0L) ?: 0L
        val activeStream = nativePlayerEngine?.currentActiveStream()
        return PipSessionStore.PipRestoreSnapshot(
            tmdbId = intent.getIntExtra(EXTRA_TMDB_ID, -1),
            title = activeTitle.ifBlank { intent.getStringExtra(EXTRA_TITLE) ?: "Movie Stream" },
            isTv = intent.getBooleanExtra(EXTRA_IS_TV, false),
            season = activeSeason,
            episode = activeEpisode,
            positionMs = currentPos,
            posterUrl = intent.getStringExtra(EXTRA_POSTER_URL),
            backdropUrl = intent.getStringExtra(EXTRA_BACKDROP_URL),
            episodeTitle = activeEpisodeTitle ?: intent.getStringExtra(EXTRA_EPISODE_TITLE),
            totalEpisodes = intent.getIntExtra(EXTRA_TOTAL_EPISODES, 1),
            imdbId = intent.getStringExtra(EXTRA_IMDB_ID),
            releaseYear = intent.getStringExtra(EXTRA_RELEASE_YEAR),
            cleanTitle = intent.getStringExtra(EXTRA_CLEAN_TITLE),
            streamUrl = activeStream?.url ?: intent.getStringExtra(EXTRA_STREAM_URL),
            streamTitle = activeStream?.title ?: intent.getStringExtra(EXTRA_STREAM_TITLE),
            streamServer = activeStream?.serverName ?: intent.getStringExtra(EXTRA_STREAM_SERVER),
            streamQuality = activeStream?.qualityBadge ?: intent.getStringExtra(EXTRA_STREAM_QUALITY),
            streamAudio = activeStream?.audioInfo ?: intent.getStringExtra(EXTRA_STREAM_AUDIO),
            streamProviderId = activeStream?.providerId ?: intent.getStringExtra(EXTRA_STREAM_PROVIDER_ID),
            streamProviderName = activeStream?.providerName ?: intent.getStringExtra(EXTRA_STREAM_PROVIDER_NAME),
            streamMediaType = activeStream?.mediaType?.name ?: intent.getStringExtra(EXTRA_STREAM_MEDIA_TYPE),
            streamHeaders = activeStream?.headers ?: emptyMap()
        )
    }

    fun buildLatestResumeIntent(): Intent {
        return buildPipRestoreSnapshot().toPlayerIntent(this)
    }

    private fun updateLastResumeIntent() {
        lastPlayerResumeIntent = buildLatestResumeIntent()
    }

    private fun markPipDismissedInBackground() {
        wasPipClosedInBackground = true
        val snapshot = buildPipRestoreSnapshot()
        lastPlayerResumeIntent = snapshot.toPlayerIntent(this)
        if (snapshot.tmdbId != -1) {
            PipSessionStore.savePendingRestore(this, snapshot)
        }
    }

    fun enterPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                    ZenithToastManager.show(this, "Picture-in-Picture is not supported on this device")
                    return
                }
                if (isInPictureInPictureMode) return
                wasPipClosedInBackground = false
                PipSessionStore.clearPendingRestore(this)
                saveWatchProgress()
                updateLastResumeIntent()
                val params = buildPipParams()
                setPictureInPictureParams(params)
                val entered = enterPictureInPictureMode(params)
                if (!entered) {
                    window.decorView.postDelayed({
                        if (!isFinishing && !isDestroyed && !isInPictureInPictureMode) {
                            try {
                                val retryParams = buildPipParams()
                                setPictureInPictureParams(retryParams)
                                enterPictureInPictureMode(retryParams)
                            } catch (e: Exception) {
                                Log.e(TAG, "PiP retry failed", e)
                            }
                        }
                    }, 120L)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to enter Picture-in-Picture mode", e)
            }
        }
    }

    private fun updatePipParams() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val params = buildPipParams()
                setPictureInPictureParams(params)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to update PiP parameters", e)
            }
        }
    }

    private fun buildPipParams(): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        val player = nativePlayerEngine?.player
        val format = player?.videoFormat
        val width = format?.width ?: 16
        val height = format?.height ?: 9
        if (width > 0 && height > 0) {
            val ratio = width.toFloat() / height.toFloat()
            if (ratio in 0.4184f..2.39f) {
                builder.setAspectRatio(Rational(width, height))
            } else {
                builder.setAspectRatio(Rational(16, 9))
            }
        } else {
            builder.setAspectRatio(Rational(16, 9))
        }

        val isPlaying = player?.isPlaying == true
        val playPauseIcon = if (isPlaying) R.drawable.ic_pip_pause else R.drawable.ic_pip_play
        val playPauseTitle = if (isPlaying) "Pause" else "Play"

        val replayIntent = PendingIntent.getBroadcast(
            this,
            101,
            Intent(ACTION_PIP_REPLAY).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val playPauseIntent = PendingIntent.getBroadcast(
            this,
            102,
            Intent(ACTION_PIP_PLAY_PAUSE).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val forwardIntent = PendingIntent.getBroadcast(
            this,
            103,
            Intent(ACTION_PIP_FORWARD).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val actions = listOf(
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_pip_replay_10),
                "Rewind 10s",
                "Rewind 10 seconds",
                replayIntent
            ),
            RemoteAction(
                Icon.createWithResource(this, playPauseIcon),
                playPauseTitle,
                playPauseTitle,
                playPauseIntent
            ),
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_pip_forward_10),
                "Forward 10s",
                "Forward 10 seconds",
                forwardIntent
            )
        )
        builder.setActions(actions)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(true)
            builder.setSeamlessResizeEnabled(true)
        }

        return builder.build()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (suppressNextUserLeavePip) {
            suppressNextUserLeavePip = false
            return
        }
        val player = nativePlayerEngine?.player
        if (!isFinishing && !isInPictureInPictureMode && player != null &&
            (player.isPlaying || player.playbackState == androidx.media3.common.Player.STATE_READY)
        ) {
            enterPipMode()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isPipModeState.value = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            enteredPipSession = true
            wasPipClosedInBackground = false
            PipSessionStore.clearPendingRestore(this)
            saveWatchProgress()
            updateLastResumeIntent()
        } else {
            saveWatchProgress()
            updateLastResumeIntent()
            val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            isLandscapeModeState.value = isLandscape
            val isAtLeastStarted = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
            if (!isFinishing && isAtLeastStarted) {
                makeImmersive(isLandscape)
                playerViewRef?.onResume()
                nativePlayerEngine?.recoverIfNeeded(autoPlay = false)
                nativePlayerEngine?.refreshCurrentFrameIfPaused()
            } else if (enteredPipSession && !isExplicitBackExit && !isAtLeastStarted) {
                // Handles Android versions where onStop() fires BEFORE onPictureInPictureModeChanged(false)
                nativePlayerEngine?.player?.pause()
                if (!MainActivity.isMainForeground) {
                    markPipDismissedInBackground()
                } else if (!isFinishing) {
                    isExplicitBackExit = true
                    PipSessionStore.clearPendingRestore(this)
                    finish()
                }
            }
        }
    }

    private fun applyOrientationMode(landscape: Boolean) {
        isLandscapeModeState.value = landscape
        requestedOrientation = if (landscape) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        makeImmersive(landscape)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!isInPictureInPictureMode) {
            val isLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
            isLandscapeModeState.value = isLandscape
            makeImmersive(isLandscape)
        }
    }

    private fun handleBackPress() {
        isExplicitBackExit = true
        enteredPipSession = false
        wasPipClosedInBackground = false
        PipSessionStore.clearPendingRestore(this)
        activePlayerRef = null
        lastPlayerResumeIntent = null
        saveWatchProgress()
        publishInlineReturnState()
        nativePlayerEngine?.player?.pause()
        finish()
    }

    private fun publishInlineReturnState() {
        if (intent.getBooleanExtra(EXTRA_IS_LIVE_TV, false)) return
        if (intent.getBooleanExtra(EXTRA_IS_TRAILER, false)) return
        val engine = nativePlayerEngine ?: return
        val currentPos = engine.currentPlaybackPositionMs().coerceAtLeast(0L)
        val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, -1)
        val lockedProvider = intent.getStringExtra(EXTRA_LOCKED_PROVIDER_ID)?.takeIf { it.isNotBlank() }
        val activeLink = (activeLockedEpisodeLink ?: intent.getStringExtra(EXTRA_VEGA_STREAM_LINK))?.takeIf { it.isNotBlank() }
        if (tmdb == -1 && (lockedProvider == null || activeLink == null)) return
        lastInlineReturnState = InlineReturnState(
            tmdbId = tmdb,
            isTv = intent.getBooleanExtra(EXTRA_IS_TV, false),
            season = activeSeason,
            episode = activeEpisode,
            episodeTitle = activeEpisodeTitle,
            positionMs = currentPos,
            stream = engine.currentActiveStream(),
            lockedProviderId = lockedProvider,
            providerStreamLink = activeLink,
            timestampMs = System.currentTimeMillis()
        )
    }

    private fun makeImmersive(landscape: Boolean = isLandscapeModeState.value) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        if (landscape) {
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }
    }

    override fun onStart() {
        super.onStart()
        enteredPipSession = false
        wasPipClosedInBackground = false
        PipSessionStore.clearPendingRestore(this)
        makeImmersive(isLandscapeModeState.value)
        playerViewRef?.onResume()
        nativePlayerEngine?.recoverIfNeeded(autoPlay = false)
        nativePlayerEngine?.refreshCurrentFrameIfPaused()
    }

    private fun openMainActivityFromXRay(configureIntent: Intent.() -> Unit) {
        suppressNextUserLeavePip = true
        saveWatchProgress()
        nativePlayerEngine?.player?.pause()
        val deepLinkIntent = Intent(this, com.oam.zenithmovies.MainActivity::class.java).apply {
            configureIntent()
        }
        startActivity(deepLinkIntent)
    }

    override fun onResume() {
        super.onResume()
        suppressNextUserLeavePip = false
        activePlayerRef = WeakReference(this)
        enteredPipSession = false
        wasPipClosedInBackground = false
        PipSessionStore.clearPendingRestore(this)
        makeImmersive(isLandscapeModeState.value)
        playerViewRef?.onResume()
        nativePlayerEngine?.recoverIfNeeded(autoPlay = false)
        nativePlayerEngine?.refreshCurrentFrameIfPaused()
    }

    override fun onPause() {
        super.onPause()
        saveWatchProgress()
        updateLastResumeIntent()
        if (!isInPictureInPictureMode) {
            nativePlayerEngine?.player?.pause()
        }
    }

    override fun onStop() {
        super.onStop()
        saveWatchProgress()
        updateLastResumeIntent()
        if (!isInPictureInPictureMode) {
            nativePlayerEngine?.player?.pause()
        }
        // Order 1 or 2: onStop() ONLY runs during a PiP session when PiP leaves visibility (dismissed/closed)
        if (enteredPipSession && !isExplicitBackExit) {
            if (!MainActivity.isMainForeground) {
                markPipDismissedInBackground()
            } else if (!isFinishing && !isInPictureInPictureMode) {
                isExplicitBackExit = true
                PipSessionStore.clearPendingRestore(this)
                finish()
            }
        }
        // Only stop ExoPlayer when the Activity is explicitly finishing; never stop on screen lock or minimized pause!
        if (isFinishing) {
            nativePlayerEngine?.player?.stop()
        }
    }

    override fun onDestroy() {
        com.oam.zenithmovies.core.display.DisplayRefreshManager.restoreDefaultDisplayMode(this)
        saveWatchProgress()
        if (isExplicitBackExit) {
            wasPipClosedInBackground = false
            lastPlayerResumeIntent = null
            PipSessionStore.clearPendingRestore(this)
        } else {
            updateLastResumeIntent()
            if (enteredPipSession && !MainActivity.isMainForeground) {
                markPipDismissedInBackground()
            }
        }
        if (activePlayerRef?.get() === this) {
            activePlayerRef = null
        }
        try {
            unregisterReceiver(pipReceiver)
        } catch (_: Exception) {}
        castManager?.release()
        nativePlayerEngine?.player?.pause()
        streamingEngine?.stop()
        nativePlayerEngine?.release()
        if (isFinishing && intent.getBooleanExtra(EXTRA_IS_LIVE_TV, false)) {
            LiveTvPlaybackSession.clear()
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "PlayerActivity"
        internal var activePlayerRef: WeakReference<PlayerActivity>? = null
        @Volatile
        internal var wasPipClosedInBackground: Boolean = false
        @Volatile
        internal var lastPlayerResumeIntent: Intent? = null
        const val ACTION_PIP_PLAY_PAUSE = "com.oam.zenithmovies.PIP_PLAY_PAUSE"
        const val ACTION_PIP_REPLAY = "com.oam.zenithmovies.PIP_REPLAY"
        const val ACTION_PIP_FORWARD = "com.oam.zenithmovies.PIP_FORWARD"

        const val EXTRA_TMDB_ID = "extra_tmdb_id"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_IS_TV = "extra_is_tv"
        const val EXTRA_SEASON = "extra_season"
        const val EXTRA_EPISODE = "extra_episode"
        const val EXTRA_START_POSITION_MS = "extra_start_position_ms"
        const val EXTRA_POSTER_URL = "extra_poster_url"
        const val EXTRA_BACKDROP_URL = "extra_backdrop_url"
        const val EXTRA_EPISODE_TITLE = "extra_episode_title"
        const val EXTRA_TOTAL_EPISODES = "extra_total_episodes"
        const val EXTRA_IMDB_ID = "extra_imdb_id"
        const val EXTRA_RELEASE_YEAR = "extra_release_year"
        const val EXTRA_CLEAN_TITLE = "extra_clean_title"
        const val EXTRA_STREAM_URL = "extra_stream_url"
        const val EXTRA_STREAM_TITLE = "extra_stream_title"
        const val EXTRA_STREAM_SERVER = "extra_stream_server"
        const val EXTRA_STREAM_QUALITY = "extra_stream_quality"
        const val EXTRA_STREAM_AUDIO = "extra_stream_audio"
        const val EXTRA_STREAM_PROVIDER_ID = "extra_stream_provider_id"
        const val EXTRA_STREAM_PROVIDER_NAME = "extra_stream_provider_name"
        const val EXTRA_STREAM_MEDIA_TYPE = "extra_stream_media_type"
        const val EXTRA_STREAM_HEADERS = "extra_stream_headers"
        const val EXTRA_IS_UNRELEASED = "extra_is_unreleased"
        const val EXTRA_RELEASE_DATE_LABEL = "extra_release_date_label"
        const val EXTRA_LOCKED_PROVIDER_ID = "extra_locked_provider_id"
        const val EXTRA_PROVIDER_POST_LINK = "extra_provider_post_link"
        const val EXTRA_VEGA_STREAM_LINK = "extra_vega_stream_link"
        const val EXTRA_VEGA_STREAM_TYPE = "extra_vega_stream_type"
        const val EXTRA_IS_TRAILER = "extra_is_trailer"
        const val EXTRA_OFFLINE_SUBTITLE_PATH = "extra_offline_subtitle_path"
        const val EXTRA_OFFLINE_SUBTITLE_LABEL = "extra_offline_subtitle_label"
        const val EXTRA_START_IN_LANDSCAPE = "extra_start_in_landscape"
        const val EXTRA_IS_LIVE_TV = "extra_is_live_tv"

        fun launchLiveTv(
            context: Context,
            initialChannel: LiveChannel,
            channels: List<LiveChannel>,
            startInLandscape: Boolean = true
        ) {
            LiveTvPlaybackSession.setSession(initialChannel, channels)
            val intent = Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_TMDB_ID, -1)
                putExtra(EXTRA_IS_LIVE_TV, true)
                putExtra(EXTRA_START_IN_LANDSCAPE, startInLandscape)
                putExtra(EXTRA_TITLE, initialChannel.name)
                putExtra(EXTRA_CLEAN_TITLE, initialChannel.name)
            }
            context.startActivity(intent)
        }

        data class InlineReturnState(
            val tmdbId: Int,
            val isTv: Boolean,
            val season: Int,
            val episode: Int,
            val episodeTitle: String?,
            val positionMs: Long,
            val stream: StreamItem?,
            val lockedProviderId: String?,
            val providerStreamLink: String?,
            val timestampMs: Long
        )

        @Volatile
        internal var lastInlineReturnState: InlineReturnState? = null

        fun consumeInlineReturnState(
            tmdbId: Int,
            isTv: Boolean,
            lockedProviderId: String? = null
        ): InlineReturnState? {
            val state = lastInlineReturnState ?: return null
            val matches = if (lockedProviderId != null) {
                state.lockedProviderId == lockedProviderId
            } else {
                state.tmdbId == tmdbId && state.isTv == isTv
            }
            if (!matches) return null
            lastInlineReturnState = null
            return state
        }

        fun launchTrailer(
            context: Context,
            title: String,
            isTv: Boolean = false,
            seasonNumber: Int? = null,
            releaseYear: String? = null,
            posterUrl: String? = null,
            backdropUrl: String? = null,
            startInLandscape: Boolean = false
        ) {
            val cleanTitle = title.trim().ifBlank { "Title" }
            val validSeason = if (isTv && seasonNumber != null && seasonNumber > 0) seasonNumber else null
            val displayTitle = if (validSeason != null) {
                "$cleanTitle • Season $validSeason Official Trailer"
            } else {
                "$cleanTitle • Official Trailer"
            }
            val intent = Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_TMDB_ID, -1)
                putExtra(EXTRA_IS_TRAILER, true)
                putExtra(EXTRA_IS_TV, isTv)
                putExtra(EXTRA_START_IN_LANDSCAPE, startInLandscape)
                if (validSeason != null) putExtra(EXTRA_SEASON, validSeason)
                putExtra(EXTRA_TITLE, displayTitle)
                putExtra(EXTRA_CLEAN_TITLE, cleanTitle)
                if (!releaseYear.isNullOrBlank()) putExtra(EXTRA_RELEASE_YEAR, releaseYear.trim())
                if (!posterUrl.isNullOrBlank()) putExtra(EXTRA_POSTER_URL, posterUrl)
                if (!backdropUrl.isNullOrBlank()) putExtra(EXTRA_BACKDROP_URL, backdropUrl)
            }
            context.startActivity(intent)
        }

        fun launchProviderOnly(
            context: Context,
            providerId: String,
            streamLink: String,
            streamType: String = "movie",
            title: String,
            cleanTitle: String? = null,
            isTv: Boolean = false,
            season: Int = 1,
            episode: Int = 1,
            episodeTitle: String? = null,
            posterUrl: String? = null,
            backdropUrl: String? = null,
            tmdbId: Int = -1,
            postLink: String? = null,
            totalEpisodes: Int = 1,
            startPositionMs: Long = 0L,
            selectedStream: StreamItem? = null,
            startInLandscape: Boolean = false
        ) {
            val intent = Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_TMDB_ID, tmdbId)
                putExtra(EXTRA_LOCKED_PROVIDER_ID, providerId)
                if (!postLink.isNullOrBlank()) putExtra(EXTRA_PROVIDER_POST_LINK, postLink)
                putExtra(EXTRA_VEGA_STREAM_LINK, streamLink)
                putExtra(EXTRA_VEGA_STREAM_TYPE, streamType)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_IS_TV, isTv)
                putExtra(EXTRA_SEASON, season)
                putExtra(EXTRA_EPISODE, episode)
                putExtra(EXTRA_START_POSITION_MS, startPositionMs)
                putExtra(EXTRA_START_IN_LANDSCAPE, startInLandscape)
                putExtra(EXTRA_TOTAL_EPISODES, totalEpisodes.coerceAtLeast(1))
                putExtra(EXTRA_POSTER_URL, posterUrl)
                putExtra(EXTRA_BACKDROP_URL, backdropUrl)
                putExtra(EXTRA_EPISODE_TITLE, episodeTitle)
                if (!cleanTitle.isNullOrBlank()) putExtra(EXTRA_CLEAN_TITLE, cleanTitle)
                if (selectedStream != null && !selectedStream.url.startsWith("dummy://")) {
                    putExtra(EXTRA_STREAM_URL, selectedStream.url)
                    putExtra(EXTRA_STREAM_TITLE, selectedStream.title)
                    putExtra(EXTRA_STREAM_SERVER, selectedStream.serverName)
                    putExtra(EXTRA_STREAM_QUALITY, selectedStream.qualityBadge)
                    putExtra(EXTRA_STREAM_AUDIO, selectedStream.audioInfo)
                    putExtra(EXTRA_STREAM_PROVIDER_ID, selectedStream.providerId)
                    putExtra(EXTRA_STREAM_PROVIDER_NAME, selectedStream.providerName)
                    putExtra(EXTRA_STREAM_MEDIA_TYPE, selectedStream.mediaType.name)
                    if (selectedStream.headers.isNotEmpty()) {
                        putExtra(EXTRA_STREAM_HEADERS, HashMap(selectedStream.headers))
                    }
                }
            }
            context.startActivity(intent)
        }

        fun launch(
            context: Context,
            tmdbId: Int,
            title: String,
            isTv: Boolean = false,
            season: Int = 1,
            episode: Int = 1,
            startPositionMs: Long = 0L,
            posterUrl: String? = null,
            backdropUrl: String? = null,
            episodeTitle: String? = null,
            totalEpisodes: Int = 1,
            selectedStream: StreamItem? = null,
            imdbId: String? = null,
            releaseYear: String? = null,
            cleanTitle: String? = null,
            isUnreleased: Boolean = false,
            releaseDateLabel: String? = null,
            startInLandscape: Boolean = false
        ) {
            val intent = Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_TMDB_ID, tmdbId)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_IS_TV, isTv)
                putExtra(EXTRA_SEASON, season)
                putExtra(EXTRA_EPISODE, episode)
                putExtra(EXTRA_START_POSITION_MS, startPositionMs)
                putExtra(EXTRA_START_IN_LANDSCAPE, startInLandscape)
                putExtra(EXTRA_POSTER_URL, posterUrl)
                putExtra(EXTRA_BACKDROP_URL, backdropUrl)
                putExtra(EXTRA_EPISODE_TITLE, episodeTitle)
                putExtra(EXTRA_TOTAL_EPISODES, totalEpisodes)
                putExtra(EXTRA_IS_UNRELEASED, isUnreleased)
                if (!releaseDateLabel.isNullOrBlank()) putExtra(EXTRA_RELEASE_DATE_LABEL, releaseDateLabel)
                if (!imdbId.isNullOrBlank()) putExtra(EXTRA_IMDB_ID, imdbId)
                if (!releaseYear.isNullOrBlank()) putExtra(EXTRA_RELEASE_YEAR, releaseYear)
                if (!cleanTitle.isNullOrBlank()) putExtra(EXTRA_CLEAN_TITLE, cleanTitle)
                if (selectedStream != null && !selectedStream.url.startsWith("dummy://")) {
                    putExtra(EXTRA_STREAM_URL, selectedStream.url)
                    putExtra(EXTRA_STREAM_TITLE, selectedStream.title)
                    putExtra(EXTRA_STREAM_SERVER, selectedStream.serverName)
                    putExtra(EXTRA_STREAM_QUALITY, selectedStream.qualityBadge)
                    putExtra(EXTRA_STREAM_AUDIO, selectedStream.audioInfo)
                    putExtra(EXTRA_STREAM_PROVIDER_ID, selectedStream.providerId)
                    putExtra(EXTRA_STREAM_PROVIDER_NAME, selectedStream.providerName)
                    putExtra(EXTRA_STREAM_MEDIA_TYPE, selectedStream.mediaType.name)
                    if (selectedStream.headers.isNotEmpty()) {
                        putExtra(EXTRA_STREAM_HEADERS, HashMap(selectedStream.headers))
                    }
                    val firstSub = selectedStream.subtitles.firstOrNull()
                    if (firstSub != null && firstSub.source == com.oam.zenithmovies.streaming.model.SubtitleSource.LOCAL) {
                        putExtra(EXTRA_OFFLINE_SUBTITLE_PATH, firstSub.url)
                        putExtra(EXTRA_OFFLINE_SUBTITLE_LABEL, firstSub.label ?: "Offline Subtitle")
                    }
                }
            }
            context.startActivity(intent)
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun NativePlayerScreen(
    title: String,
    playerEngine: NativePlayerEngine,
    uiState: NativePlayerEngine.PlayerUiState,
    dualSubtitleManager: DualSubtitleManager,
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
    resizeMode: Int,
    isInPipMode: Boolean = false,
    isLandscape: Boolean = true,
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
    showXRayPill: Boolean = false,
    isXRayOpen: Boolean = false,
    onToggleXRay: () -> Unit = {},
    isWatchTogetherActive: Boolean = false,
    watchTogetherBadgeText: String = "",
    watchTogetherUnreadCount: Int = 0,
    showWatchTogetherButton: Boolean = true,
    onOpenWatchTogether: () -> Unit = {},
    wtRoomState: com.oam.zenithmovies.watchtogether.WatchTogetherRoomUiState = com.oam.zenithmovies.watchtogether.WatchTogetherRoomUiState(),
    onTogglePlayPauseSynced: () -> Unit = {},
    onSeekToSynced: (Long) -> Unit = {},
    onSeekBySynced: (Long) -> Unit = {},
    onPlayerViewReady: (PlayerView) -> Unit = {},
    onBackClick: () -> Unit,
    onEnterPip: () -> Unit = {},
    onOpenCastDialog: () -> Unit = {},
    onOpenServerDialog: () -> Unit = {},
    onOpenAudioTracks: () -> Unit,
    onOpenSubtitleTracks: () -> Unit,
    onOpenEpisodes: () -> Unit = {},
    onOpenSpeedDialog: () -> Unit = {},
    onOpenVideoEnhanceDialog: () -> Unit = {},
    onNextEpisode: () -> Unit = {},
    onToggleAspectRatio: () -> Unit = {},
    onOpenExternalPlayer: (() -> Unit)? = null,
    onRetry: () -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val appearanceManager = remember(context) {
        com.oam.zenithmovies.data.repository.AppearancePreferencesManager.getInstance(context)
    }
    val appearanceConfig by appearanceManager.configFlow.collectAsState()
    val sharpenEnabled = appearanceConfig.videoSharpeningEnabled
    val sharpenLevel = com.oam.zenithmovies.ai.VideoSharpenLevel.fromId(appearanceConfig.videoSharpeningLevel)
    val ambilightEnabled = appearanceConfig.cinemaAmbilightEnabled && !isInPipMode
    val ambilightLevel = com.oam.zenithmovies.ai.CinemaAmbilightLevel.fromId(appearanceConfig.cinemaAmbilightLevel)
    var localPlayerView by remember { mutableStateOf<PlayerView?>(null) }
    val ambilightEdgesState = remember { mutableStateOf(com.oam.zenithmovies.ai.AmbilightEdgeColors()) }

    val dualState by dualSubtitleManager.state.collectAsState()
    var controlsVisible by remember { mutableStateOf(true) }
    val videoBackdrop = rememberLayerBackdrop()

    val activePlayer by playerEngine.activePlayerState.collectAsState()

    LaunchedEffect(
        resizeMode,
        localPlayerView,
        activePlayer,
        uiState.activeVideoWidth,
        uiState.activeVideoHeight
    ) {
        val pv = localPlayerView ?: return@LaunchedEffect
        PlayerResizeHelper.applyResizeMode(
            playerView = pv,
            targetMode = resizeMode,
            fallbackVideoWidth = uiState.activeVideoWidth,
            fallbackVideoHeight = uiState.activeVideoHeight
        )
    }

    // Apply GPU Video Sharpening shader (AGSL on TextureView for API 33+, Media3 GlEffect on API 24-32)
    LaunchedEffect(sharpenEnabled, sharpenLevel, localPlayerView, activePlayer) {
        playerEngine.setVideoShaderConfig(sharpenEnabled, sharpenLevel)
        com.oam.zenithmovies.ai.VideoShaderEnhancer.applySurfaceSharpenEffect(
            videoSurfaceView = localPlayerView?.videoSurfaceView,
            enabled = sharpenEnabled,
            level = sharpenLevel
        )
    }

    // Real-Time Cinema Ambilight frame-border color sampling (throttled ~13fps on active TextureView)
    LaunchedEffect(ambilightEnabled, ambilightLevel, uiState.isPlaying, localPlayerView) {
        if (!ambilightEnabled) {
            ambilightEdgesState.value = com.oam.zenithmovies.ai.AmbilightEdgeColors()
            return@LaunchedEffect
        }
        val reusableBitmap = android.graphics.Bitmap.createBitmap(
            com.oam.zenithmovies.ai.VideoShaderEnhancer.SAMPLE_GRID_WIDTH,
            com.oam.zenithmovies.ai.VideoShaderEnhancer.SAMPLE_GRID_HEIGHT,
            android.graphics.Bitmap.Config.ARGB_8888
        )
        val pixelBuf = IntArray(
            com.oam.zenithmovies.ai.VideoShaderEnhancer.SAMPLE_GRID_WIDTH *
                com.oam.zenithmovies.ai.VideoShaderEnhancer.SAMPLE_GRID_HEIGHT
        )
        try {
            while (isActive) {
                if (uiState.isPlaying) {
                    val tv = localPlayerView?.videoSurfaceView as? android.view.TextureView
                    val sampled = com.oam.zenithmovies.ai.VideoShaderEnhancer.sampleTextureViewEdges(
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

    Box(modifier = Modifier.fillMaxSize()) {
        // ExoPlayer Surface View (TextureView backed) + Cinema Ambilight Glow + Liquid Glass capture
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .background(Color.Black)
                .layerBackdrop(videoBackdrop)
        ) {
            com.oam.zenithmovies.ai.CinemaAmbilightGlowBackdrop(
                enabled = ambilightEnabled,
                edgeColorsState = ambilightEdgesState,
                level = ambilightLevel,
                modifier = Modifier.fillMaxSize()
            )

            AndroidView(
                factory = { ctx ->
                    val playerView = LayoutInflater.from(ctx).inflate(R.layout.custom_texture_player_view, null) as PlayerView
                    localPlayerView = playerView
                    onPlayerViewReady(playerView)
                    playerView.apply {
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        setKeepContentOnPlayerReset(true)
                        player = activePlayer ?: playerEngine.player
                        PlayerResizeHelper.applyResizeMode(
                            playerView = this,
                            targetMode = resizeMode,
                            fallbackVideoWidth = uiState.activeVideoWidth,
                            fallbackVideoHeight = uiState.activeVideoHeight
                        )
                        com.oam.zenithmovies.ai.VideoShaderEnhancer.applySurfaceSharpenEffect(
                            videoSurfaceView = videoSurfaceView,
                            enabled = sharpenEnabled,
                            level = sharpenLevel
                        )
                        subtitleView?.apply {
                            setApplyEmbeddedStyles(false)
                            setApplyEmbeddedFontSizes(false)
                            val captionStyle = androidx.media3.ui.CaptionStyleCompat(
                                android.graphics.Color.WHITE,
                                android.graphics.Color.TRANSPARENT,
                                android.graphics.Color.TRANSPARENT,
                                androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                                android.graphics.Color.BLACK,
                                android.graphics.Typeface.DEFAULT_BOLD
                            )
                            setStyle(captionStyle)
                            setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20f)
                            setBottomPaddingFraction(0.08f)
                        }
                    }
                },
                update = { playerView ->
                    if (localPlayerView !== playerView) {
                        localPlayerView = playerView
                        onPlayerViewReady(playerView)
                    }
                    val targetPlayer = activePlayer ?: playerEngine.player
                    if (playerView.player !== targetPlayer) {
                        playerView.player = targetPlayer
                    }
                    if (PlayerResizeHelper.needsResizeSync(playerView, resizeMode)) {
                        PlayerResizeHelper.applyResizeMode(
                            playerView = playerView,
                            targetMode = resizeMode,
                            fallbackVideoWidth = uiState.activeVideoWidth,
                            fallbackVideoHeight = uiState.activeVideoHeight
                        )
                    }
                    // If dual subtitle/auto-translate is off, let ExoPlayer render native subtitles;
                    // when auto-translate is active, DualSubtitleOverlay exclusively renders translated text
                    if (dualState.mode == SubtitleMode.OFF) {
                        playerView.subtitleView?.visibility = android.view.View.VISIBLE
                    } else {
                        playerView.subtitleView?.visibility = android.view.View.GONE
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            com.oam.zenithmovies.ai.CinemaAmbilightEdgeBloomOverlay(
                enabled = ambilightEnabled,
                edgeColorsState = ambilightEdgesState,
                level = ambilightLevel,
                modifier = Modifier.fillMaxSize()
            )

            // Subtle non-blocking background staging pill while seamless hot-swap buffers
            val switchStatusLabel = uiState.pendingSwitchLabel
            if (!isInPipMode && !switchStatusLabel.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ZenithBufferingIndicator(
                            accentColor = Color.White,
                            size = 16.dp,
                            compact = true
                        )
                        Text(
                            text = switchStatusLabel,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Dual Subtitle Jetpack Compose Overlay (supports Stacked or Split mode)
            DualSubtitleOverlay(
                state = dualState,
                controlsVisible = controlsVisible
            )

            if (!isInPipMode) {
                WatchTogetherPlayerHudOverlay(
                    roomState = wtRoomState,
                    isInlinePortrait = !isLandscape,
                    onOpenSheet = onOpenWatchTogether
                )
            }
        }

        // Custom Overlay Controls (Hidden in PiP mode)
        if (!isInPipMode) {
            NativePlayerControls(
                title = title,
                uiState = uiState,
                backdrop = videoBackdrop,
                activeServerName = activeServerName,
                activeQualityBadge = activeQualityBadge,
                activeAudioLabel = activeAudioLabel,
                serverCount = serverCount,
                isTv = isTv,
                hasNextEpisode = hasNextEpisode,
                isSubtitleActive = isSubtitleActive,
                isCasting = isCasting,
                castDeviceName = castDeviceName,
                aspectRatioLabel = aspectRatioLabel,
                isVideoAiActive = sharpenEnabled || ambilightEnabled,
                onControlsVisibilityChanged = { controlsVisible = it },
                onBackClick = onBackClick,
                onTogglePlayPause = onTogglePlayPauseSynced,
                onSeekTo = onSeekToSynced,
                onSeekBy = onSeekBySynced,
                onOpenCastDialog = onOpenCastDialog,
                onOpenServerDialog = onOpenServerDialog,
                onOpenAudioTracks = onOpenAudioTracks,
                onOpenSubtitleTracks = onOpenSubtitleTracks,
                onOpenEpisodes = onOpenEpisodes,
                onOpenSpeedDialog = onOpenSpeedDialog,
                onOpenVideoEnhanceDialog = onOpenVideoEnhanceDialog,
                onNextEpisode = onNextEpisode,
                onToggleAspectRatio = onToggleAspectRatio,
                onEnterPip = onEnterPip,
                isLandscape = isLandscape,
                isInlinePortrait = false,
                showFullscreenToggle = onToggleFullscreen != null,
                showPipButton = true,
                isLiveTv = isLiveTv,
                liveChannelCategory = liveChannelCategory,
                liveChannelLogoUrl = liveChannelLogoUrl,
                liveChannelCount = liveChannelCount,
                isMuted = isMuted,
                isLocked = isLocked,
                isChannelDrawerVisible = isChannelDrawerVisible,
                onToggleLock = onToggleLock,
                onToggleMute = onToggleMute,
                onReloadLiveStream = onReloadLiveStream,
                onPreviousChannel = onPreviousChannel,
                onNextChannel = onNextChannel,
                onToggleChannelDrawer = onToggleChannelDrawer,
                channelDrawerContent = channelDrawerContent,
                onToggleFullscreen = onToggleFullscreen,
                showXRayPill = showXRayPill,
                isXRayOpen = isXRayOpen,
                onToggleXRay = onToggleXRay,
                isWatchTogetherActive = isWatchTogetherActive,
                watchTogetherBadgeText = watchTogetherBadgeText,
                watchTogetherUnreadCount = watchTogetherUnreadCount,
                showWatchTogetherButton = showWatchTogetherButton,
                onOpenWatchTogether = onOpenWatchTogether,
                onOpenExternalPlayer = onOpenExternalPlayer,
                onRetry = onRetry
            )
        }
    }
}

@Composable
private fun NextEpisodeCountdownOverlay(
    season: Int,
    episode: Int,
    countdown: Int,
    backdrop: LayerBackdrop,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit
) {
    val cardShape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .displayCutoutPadding()
            .padding(24.dp),
        contentAlignment = Alignment.BottomEnd
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .liquidGlassSurface(
                    backdrop = backdrop,
                    shape = cardShape,
                    blurRadius = 22.dp,
                    refractionHeight = 12.dp,
                    refractionAmount = 24.dp,
                    surfaceTint = Color(0xFF161622).copy(alpha = 0.58f),
                    fallbackTint = Color(0xEE161622),
                    highlightAlpha = 0.72f,
                    shadowRadius = 20.dp,
                    shadowAlpha = 0.56f,
                    innerShadowColor = Color.White.copy(alpha = 0.14f)
                )
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        progress = { countdown / 5f },
                        color = com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent,
                        trackColor = Color.White.copy(alpha = 0.18f),
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Next Episode in ${countdown}s",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Season $season • Episode $episode",
                    color = Color(0xFFC2C2D4),
                    fontSize = 13.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LiquidGlassPillButton(
                        backdrop = backdrop,
                        onClick = onPlayNow,
                        shape = RoundedCornerShape(10.dp),
                        isPrimaryGlass = true,
                        surfaceTint = Color.White.copy(alpha = 0.86f),
                        fallbackTint = Color.White,
                        contentPadding = PaddingValues(vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Play Now",
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }

                    LiquidGlassPillButton(
                        backdrop = backdrop,
                        onClick = onCancel,
                        shape = RoundedCornerShape(10.dp),
                        isPrimaryGlass = false,
                        surfaceTint = Color(0xFF20222E).copy(alpha = 0.54f),
                        fallbackTint = Color(0xFF242434),
                        contentPadding = PaddingValues(vertical = 10.dp),
                        modifier = Modifier.weight(0.8f)
                    ) {
                        Text(
                            text = "Cancel",
                            color = Color(0xFFE0E0EA),
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SeasonCompletedOverlay(
    title: String,
    season: Int,
    backdrop: LayerBackdrop,
    onReplay: () -> Unit,
    onDismiss: () -> Unit
) {
    val cardShape = RoundedCornerShape(20.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f)),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .padding(24.dp)
                .widthIn(max = 380.dp)
                .liquidGlassSurface(
                    backdrop = backdrop,
                    shape = cardShape,
                    blurRadius = 22.dp,
                    refractionHeight = 12.dp,
                    refractionAmount = 26.dp,
                    surfaceTint = Color(0xFF14141E).copy(alpha = 0.58f),
                    fallbackTint = Color(0xEE14141E),
                    highlightAlpha = 0.70f,
                    shadowRadius = 24.dp,
                    shadowAlpha = 0.60f,
                    innerShadowColor = Color.White.copy(alpha = 0.14f)
                )
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "🎉 Season $season Completed!",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "You've reached the finale of Season $season.",
                    color = Color(0xFFB4B4C6),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LiquidGlassPillButton(
                        backdrop = backdrop,
                        onClick = onReplay,
                        shape = RoundedCornerShape(10.dp),
                        isPrimaryGlass = false,
                        surfaceTint = Color(0xFF20222E).copy(alpha = 0.54f),
                        fallbackTint = Color(0xFF242434),
                        contentPadding = PaddingValues(vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = "Replay", color = Color.White, fontSize = 13.sp)
                    }

                    LiquidGlassPillButton(
                        backdrop = backdrop,
                        onClick = onDismiss,
                        shape = RoundedCornerShape(10.dp),
                        isPrimaryGlass = true,
                        surfaceTint = com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent.copy(alpha = 0.72f),
                        fallbackTint = com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent,
                        contentPadding = PaddingValues(vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = "Back to Details", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun NextEpisodeLoadingOverlay(
    season: Int,
    episode: Int
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ZenithBufferingIndicator(
                accentColor = com.oam.zenithmovies.ui.theme.ZenithTheme.colors.accent,
                size = 68.dp,
                compact = false
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Starting Season $season • Episode $episode...",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Connecting to fastest streaming server...",
                color = Color(0xFF9898A8),
                fontSize = 12.5.sp
            )
        }
    }
}
