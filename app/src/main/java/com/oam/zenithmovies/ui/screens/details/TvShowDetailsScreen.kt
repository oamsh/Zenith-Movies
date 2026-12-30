package com.oam.zenithmovies.ui.screens.details

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import compose.icons.TablerIcons
import compose.icons.tablericons.ArrowLeft
import compose.icons.tablericons.ChevronRight
import compose.icons.tablericons.Download
import compose.icons.tablericons.PlayerPlay
import compose.icons.tablericons.Refresh
import androidx.compose.foundation.layout.fillMaxHeight
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.ui.common.LiquidGlassDarkCanvas
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
import com.oam.zenithmovies.ui.common.WatchTrailerPillButton
import android.util.Log
import com.oam.zenithmovies.ui.common.ZenithToastManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.filled.Schedule
import com.oam.zenithmovies.data.api.TmdbReleaseHelper
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.provider.MultiProviderResolver
import com.oam.zenithmovies.data.provider.VegaMoviesProvider
import com.oam.zenithmovies.data.repository.AmbientBackdropPreferenceManager
import com.oam.zenithmovies.data.repository.PlaybackServerPreferenceManager
import com.oam.zenithmovies.data.repository.WatchProgressItem
import com.oam.zenithmovies.data.repository.WatchProgressRepository
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.ui.common.AmbientPosterBackdropContainer
import com.oam.zenithmovies.ui.common.DetailsPosterSlideshow
import com.oam.zenithmovies.ui.common.DetailsScreenSkeleton
import com.oam.zenithmovies.ui.common.HeroBottomAmbientScrim
import com.oam.zenithmovies.ui.common.heroAmbientEdgeFade
import com.oam.zenithmovies.ui.screens.player.DownloadDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.oam.zenithmovies.data.api.CastMemberDto
import com.oam.zenithmovies.data.api.TvDetailsDto
import com.oam.zenithmovies.data.api.TvDto
import com.oam.zenithmovies.data.api.TvEpisodeDto
import com.oam.zenithmovies.data.api.TvSeasonSummaryDto
import com.oam.zenithmovies.data.api.toHomeMediaItem
import com.oam.zenithmovies.data.repository.MovieRepository
import com.oam.zenithmovies.ui.common.detailsPosterScrollEffect
import com.oam.zenithmovies.ui.screens.player.InlineActionButtonsVisibility
import com.oam.zenithmovies.ui.screens.player.InlineHeroTransitionBox
import com.oam.zenithmovies.ui.screens.player.InlinePlayerDetailsScaffold
import com.oam.zenithmovies.ui.screens.player.InlinePlayerSpec
import com.oam.zenithmovies.ui.screens.player.InlinePortraitStatusBarSpacer
import com.oam.zenithmovies.ui.screens.player.PlayerActivity
import com.oam.zenithmovies.ui.screens.player.inlineHeroFrameModifier
import com.oam.zenithmovies.ui.screens.player.rememberInlineHeroHeight
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.launch

@Composable
fun TvShowDetailsScreen(
    tvId: Int,
    onBackClick: () -> Unit,
    onTvClick: (Int) -> Unit,
    onOpenCastScreen: (title: String, cast: List<CastMemberDto>) -> Unit,
    repository: MovieRepository = remember { MovieRepository() }
) {
    val context = LocalContext.current
    val ambientPrefManager = remember(context) { AmbientBackdropPreferenceManager.getInstance(context) }
    val ambientConfig by ambientPrefManager.configFlow.collectAsState()
    val scrollState = rememberScrollState()
    val watchProgressRepo = remember { WatchProgressRepository.getInstance(context) }
    val continueWatchingList by watchProgressRepo.continueWatchingList.collectAsState()
    val latestProgress = remember(continueWatchingList, tvId) {
        continueWatchingList.filter { it.tmdbId == tvId && it.isTv }.maxByOrNull { it.updatedAt }
            ?: watchProgressRepo.getLatestProgress(tvId, isTv = true)
    }

    val initialSeed = remember(tvId) { repository.getInstantTvDetailsSeed(tvId) }
    var tvDetails by remember(tvId) { mutableStateOf<TvDetailsDto?>(initialSeed) }
    var moreLikeThisTv by remember(tvId) {
        val seedList = initialSeed?.let { d ->
            (d.recommendations?.results.orEmpty() + d.similar?.results.orEmpty())
                .distinctBy { it.id }
                .filter { it.id != tvId && !it.posterPath.isNullOrBlank() }
                .take(20)
        }.orEmpty()
        mutableStateOf(seedList)
    }
    var isLoading by remember(tvId) { mutableStateOf(initialSeed == null) }
    var errorMessage by remember(tvId) { mutableStateOf<String?>(null) }

    var selectedSeasonNumber by remember(tvId) { mutableIntStateOf(1) }
    var selectedEpisodeNumber by remember(tvId) { mutableIntStateOf(1) }
    var episodes by remember(tvId) { mutableStateOf<List<TvEpisodeDto>>(emptyList()) }
    var seasonEpisodesMap by remember(tvId) { mutableStateOf<Map<Int, List<TvEpisodeDto>>>(emptyMap()) }
    var isEpisodesLoading by remember(tvId) { mutableStateOf(false) }

    var availableReleases by remember(tvId) { mutableStateOf<List<StreamItem>>(emptyList()) }
    var selectedReleaseIndex by remember(tvId) { mutableIntStateOf(0) }
    var showDownloadDialog by remember(tvId) { mutableStateOf(false) }
    var showWatchTogetherCreateDialog by remember(tvId) { mutableStateOf(false) }
    val moreMenuState = com.oam.zenithmovies.ui.common.rememberDetailsMoreMenuState(tvId)
    var isReleasesLoading by remember(tvId) { mutableStateOf(false) }

    LaunchedEffect(tvId) {
        if (tvDetails == null) {
            isLoading = true
        }
        errorMessage = null
        scrollState.scrollTo(0)

        repository.getTvDetails(tvId)
            .onSuccess { details ->
                tvDetails = details
                isLoading = false
                com.oam.zenithmovies.ui.common.ZenithImagePrefetcher.prefetchUrls(
                    context = context,
                    urls = details.galleryPosterUrls +
                        details.credits?.cast.orEmpty().take(10).map { it.fullProfileUrl },
                    maxCount = 14
                )
                val recEngine = com.oam.zenithmovies.ai.OnDeviceRecommendationEngine.getInstance(context)
                recEngine.recordTvDetailsInteraction(
                    details = details,
                    isWatchAnchored = false,
                    weightIncrement = 0.40
                )
                launch(Dispatchers.IO) {
                    val smartSeeds = repository.findSmartSimilarSeeds(
                        anchorId = details.id,
                        isTv = true,
                        genreIds = details.genres.orEmpty().map { it.id },
                        originalLanguage = details.originalLanguage,
                        originCountries = details.originCountry.orEmpty(),
                        releaseDate = details.firstAirDate,
                        tmdbRecommendations = details.recommendations?.results.orEmpty().map { it.toHomeMediaItem() },
                        tmdbSimilar = details.similar?.results.orEmpty().map { it.toHomeMediaItem() }
                    )
                    if (smartSeeds.isNotEmpty()) {
                        recEngine.recordTvDetailsInteraction(
                            details = details,
                            smartSeedsOverride = smartSeeds,
                            isWatchAnchored = false,
                            weightIncrement = 0.05
                        )
                    }
                }
                val validSeasons = details.seasons
                    ?.filter { it.seasonNumber > 0 }
                    ?.takeIf { it.isNotEmpty() }
                    ?: details.seasons.orEmpty()

                val initialSeason = validSeasons.firstOrNull()?.seasonNumber ?: 1
                selectedSeasonNumber = initialSeason
                selectedEpisodeNumber = 1

                val combinedSimilar = (
                    details.recommendations?.results.orEmpty() +
                        details.similar?.results.orEmpty()
                    )
                    .distinctBy { it.id }
                    .filter { it.id != tvId && !it.posterPath.isNullOrBlank() }

                if (combinedSimilar.size >= 20) {
                    val topSimilar = combinedSimilar.take(20)
                    moreLikeThisTv = topSimilar
                    com.oam.zenithmovies.ui.common.ZenithImagePrefetcher.prefetchUrls(
                        context = context,
                        urls = topSimilar.map { it.fullPosterUrl },
                        maxCount = 10
                    )
                } else {
                    moreLikeThisTv = combinedSimilar
                    launch(Dispatchers.IO) {
                        val primaryGenreId = details.genres?.firstOrNull()?.id
                        val fallbackList = if (primaryGenreId != null) {
                            repository.getTvByGenre(primaryGenreId, limit = 30).getOrDefault(emptyList())
                        } else {
                            repository.getPopularTv(limit = 30).getOrDefault(emptyList())
                        }
                        val merged = (combinedSimilar + fallbackList)
                            .distinctBy { it.id }
                            .filter { it.id != tvId }
                            .take(20)
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            moreLikeThisTv = merged
                        }
                        com.oam.zenithmovies.ui.common.ZenithImagePrefetcher.prefetchUrls(
                            context = context,
                            urls = merged.map { it.fullPosterUrl },
                            maxCount = 10
                        )
                    }
                }
            }
            .onFailure { err ->
                if (tvDetails == null) {
                    errorMessage = err.localizedMessage ?: "Failed to load TV show details"
                }
                isLoading = false
            }
    }

    // Dynamically fetch episodes whenever selectedSeasonNumber changes
    LaunchedEffect(tvId, selectedSeasonNumber, tvDetails != null) {
        if (tvDetails == null) return@LaunchedEffect
        isEpisodesLoading = true
        repository.getTvSeasonDetails(tvId = tvId, seasonNumber = selectedSeasonNumber)
            .onSuccess { seasonDetails ->
                val epList = seasonDetails.episodes.orEmpty()
                episodes = epList
                seasonEpisodesMap = seasonEpisodesMap + (selectedSeasonNumber to epList)
                selectedEpisodeNumber = epList.firstOrNull()?.episodeNumber ?: 1
                isEpisodesLoading = false
            }
            .onFailure {
                episodes = emptyList()
                selectedEpisodeNumber = 1
                isEpisodesLoading = false
            }
    }

    // Dynamically fetch multi-language dub releases from MultiProvider & Vega for this TV episode
    LaunchedEffect(tvId, selectedSeasonNumber, selectedEpisodeNumber, tvDetails != null, isEpisodesLoading) {
        val curDetails = tvDetails ?: return@LaunchedEffect
        if (isEpisodesLoading) return@LaunchedEffect

        val selectedEp = episodes.firstOrNull { it.episodeNumber == selectedEpisodeNumber }
        val selectedSeasonObj = curDetails.seasons?.firstOrNull { it.seasonNumber == selectedSeasonNumber }
        val isEpisodeEarlyUnaired = curDetails.isEarlyProduction ||
            (selectedEp?.isUnaired() == true) ||
            (episodes.isEmpty() && (TmdbReleaseHelper.isFutureDate(selectedSeasonObj?.airDate) || curDetails.isUnreleased()))

        if (isEpisodeEarlyUnaired) {
            availableReleases = emptyList()
            isReleasesLoading = false
            return@LaunchedEffect
        }

        val prefersHindi = curDetails.originalLanguage?.equals("hi", ignoreCase = true) == true
        isReleasesLoading = true
        availableReleases = emptyList()

        val collected = mutableListOf<StreamItem>()
        val lock = Any()

        val updateState: () -> Unit = {
            val sorted = synchronized(lock) {
                MultiProviderResolver.sortStreams(
                    streams = collected.filter { it.url.startsWith("http", ignoreCase = true) }.distinctBy { it.url },
                    preferredAudio = if (prefersHindi) "Hindi" else "English"
                )
            }
            launch(Dispatchers.Main) {
                availableReleases = sorted
                if (sorted.isNotEmpty()) {
                    if (selectedReleaseIndex !in sorted.indices) {
                        val defaultIdx = if (prefersHindi) {
                            sorted.indexOfFirst {
                                it.audioInfo.contains("Hindi", ignoreCase = true) &&
                                    (it.qualityBadge.equals("4K", ignoreCase = true) ||
                                        it.qualityBadge.contains("2160", ignoreCase = true) ||
                                        it.qualityBadge == "1080p")
                            }.takeIf { it >= 0 }
                                ?: sorted.indexOfFirst { it.audioInfo.contains("Hindi", ignoreCase = true) }.takeIf { it >= 0 }
                                ?: sorted.indexOfFirst {
                                    it.qualityBadge.equals("4K", ignoreCase = true) ||
                                        it.qualityBadge.contains("2160", ignoreCase = true) ||
                                        it.qualityBadge == "1080p"
                                }.takeIf { it >= 0 }
                                ?: 0
                        } else {
                            sorted.indexOfFirst {
                                (it.audioInfo.contains("English", ignoreCase = true) || it.audioInfo.contains("Multi", ignoreCase = true)) &&
                                    (it.qualityBadge.equals("4K", ignoreCase = true) ||
                                        it.qualityBadge.contains("2160", ignoreCase = true) ||
                                        it.qualityBadge == "1080p")
                            }.takeIf { it >= 0 }
                                ?: sorted.indexOfFirst {
                                    it.qualityBadge.equals("4K", ignoreCase = true) ||
                                        it.qualityBadge.contains("2160", ignoreCase = true) ||
                                        it.qualityBadge == "1080p"
                                }.takeIf { it >= 0 }
                                ?: 0
                        }
                        selectedReleaseIndex = defaultIdx
                    }
                }
            }
        }

        launch(Dispatchers.IO) {
            // 1. Resolution via Smart Multi-Provider Fallback (VegaMovies primary -> MovieBox Web fallback)
            val multiJob = launch {
                try {
                    MultiProviderResolver.resolveAllStreams(
                        tmdbId = tvId,
                        initialTitle = curDetails.name,
                        isTv = true,
                        season = selectedSeasonNumber,
                        episode = selectedEpisodeNumber,
                        imdbId = curDetails.imdbId,
                        releaseYear = curDetails.firstAirDate?.take(4),
                        preferredAudio = if (prefersHindi) "Hindi" else "English",
                        allowWafPrompt = false,
                        onFirstStream = { first ->
                            synchronized(lock) {
                                if (first.url.startsWith("http", ignoreCase = true) && collected.none { it.url == first.url }) {
                                    collected.add(first)
                                }
                            }
                            updateState()
                        },
                        onStreamsUpdated = { updatedList ->
                            synchronized(lock) {
                                for (item in updatedList) {
                                    if (item.url.startsWith("http", ignoreCase = true) && collected.none { it.url == item.url }) {
                                        collected.add(item)
                                    }
                                }
                            }
                            updateState()
                        }
                    )
                } catch (e: Exception) {
                    Log.w("TvShowDetailsScreen", "MultiProviderResolver failed: ${e.message}")
                }
            }

            multiJob.join()
            val finalSnapshot = synchronized(lock) { collected.toList() }
            if (finalSnapshot.isNotEmpty() && !com.oam.zenithmovies.data.repository.AppearancePreferencesManager.getInstance(context).currentConfig.performanceModeEnabled) {
                runCatching {
                    com.oam.zenithmovies.streaming.engine.StreamFastArbiter.preWarmCandidates(
                        candidates = MultiProviderResolver.sortStreams(
                            streams = finalSnapshot,
                            preferredAudio = if (prefersHindi) "Hindi" else "English"
                        ),
                        preferredAudio = if (prefersHindi) "Hindi" else "English",
                        maxProbes = 4
                    )
                }
            }
            withContext(Dispatchers.Main) {
                isReleasesLoading = false
            }
        }
    }

    if (isLoading) {
        DetailsScreenSkeleton()
        return
    }

    val details = tvDetails
    if (details == null) {
        val zenithColors = ZenithTheme.colors
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(zenithColors.background)
                .statusBarsPadding(),
            contentAlignment = Alignment.Center
        ) {
            IconButton(
                onClick = onBackClick,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(16.dp)
            ) {
                Icon(
                    imageVector = TablerIcons.ArrowLeft,
                    contentDescription = "Back",
                    tint = zenithColors.textPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = errorMessage ?: "TV show details unavailable",
                color = zenithColors.textSecondary,
                fontSize = 14.sp
            )
        }
        return
    }

    val availableSeasons: List<TvSeasonSummaryDto> = remember(details) {
        val nonSpecials = details.seasons?.filter { it.seasonNumber > 0 }.orEmpty()
        if (nonSpecials.isNotEmpty()) nonSpecials
        else details.seasons.orEmpty().ifEmpty {
            listOf(TvSeasonSummaryDto(id = 1, seasonNumber = 1, name = "Season 1", episodeCount = 10))
        }
    }

    val castList = details.credits?.cast.orEmpty()
    val allCrew = details.credits?.crew.orEmpty() + episodes.flatMap { it.crew.orEmpty() }

    val creators = details.createdBy.orEmpty().map { it.name }.distinct().joinToString(", ")

    val directors = allCrew
        .filter { it.job.equals("Director", ignoreCase = true) || it.job.equals("Series Director", ignoreCase = true) }
        .map { it.name }
        .distinct()
        .take(3)
        .joinToString(", ")
        .ifBlank { creators }

    val writers = allCrew
        .filter {
            it.job.equals("Writer", ignoreCase = true) ||
                it.job.equals("Screenplay", ignoreCase = true) ||
                it.job.equals("Teleplay", ignoreCase = true) ||
                it.department.equals("Writing", ignoreCase = true)
        }
        .map { it.name }
        .distinct()
        .take(4)
        .joinToString(", ")
        .ifBlank { creators }

    val stars = castList
        .take(3)
        .map { it.name }
        .joinToString(", ")

    val studios = details.productionCompanies
        .orEmpty()
        .take(2)
        .joinToString(", ") { it.name }

    val selectedEpisodeObj = episodes.firstOrNull { it.episodeNumber == selectedEpisodeNumber }
    val selectedSeasonObj = remember(availableSeasons, selectedSeasonNumber) {
        availableSeasons.firstOrNull { it.seasonNumber == selectedSeasonNumber }
    }
    val currentRelease = availableReleases.getOrNull(selectedReleaseIndex) ?: availableReleases.firstOrNull()
    val hasPlayableStreams = remember(availableReleases) {
        availableReleases.any { it.url.startsWith("http", ignoreCase = true) }
    }
    val isCurrentEpisodeUnreleased = remember(details, selectedSeasonObj, selectedEpisodeObj, isEpisodesLoading) {
        details.isEarlyProduction ||
            (selectedEpisodeObj?.isUnaired() == true) ||
            (!isEpisodesLoading && selectedEpisodeObj == null &&
                (TmdbReleaseHelper.isFutureDate(selectedSeasonObj?.airDate) || details.isUnreleased())) ||
            (details.isUnreleased() && selectedEpisodeObj?.airDate.isNullOrBlank())
    }
    val currentReleaseDateLabel = remember(details, selectedSeasonObj, selectedEpisodeObj) {
        selectedEpisodeObj?.formattedAirDate
            ?: TmdbReleaseHelper.formatDisplayDate(selectedSeasonObj?.airDate)
            ?: details.formattedReleaseDate
    }

    val galleryPosterUrls = remember(details) { details.galleryPosterUrls }
    var activePosterUrl by remember(details.id, galleryPosterUrls) {
        mutableStateOf(galleryPosterUrls.firstOrNull() ?: details.fullPosterUrl ?: details.fullBackdropUrl)
    }

    val modalBackdrop = rememberLayerBackdrop()
    val uiScope = rememberCoroutineScope()
    var inlinePlayerSpec by remember(tvId) { mutableStateOf<InlinePlayerSpec?>(null) }
    var isInlineFullscreen by remember(tvId) { mutableStateOf(false) }
    var inlineRequestSeq by remember(tvId) { mutableLongStateOf(0L) }
    val launchInlineTvPlayer: (Int, Int, String?, Int, Long, StreamItem?, String?, Boolean, String?) -> Unit =
        { targetSeason, targetEpisode, epTitle, totalEps, startPosMs, chosenStream, customBackdrop, unreleasedFlag, relDateLabel ->
            if (chosenStream != null) {
                PlaybackServerPreferenceManager.getInstance(context).savePreferredServer(
                    tmdbId = details.id,
                    isTv = true,
                    season = targetSeason,
                    episode = targetEpisode,
                    stream = chosenStream
                )
            }
            val epLabel = "S${targetSeason}:E${targetEpisode}"
            val epNameSuffix = epTitle?.takeIf { it.isNotBlank() }?.let { " - $it" }.orEmpty()
            val pool = buildList {
                if (chosenStream != null) add(chosenStream)
                if (targetSeason == selectedSeasonNumber && targetEpisode == selectedEpisodeNumber) {
                    addAll(availableReleases.filter { it.url.startsWith("http", ignoreCase = true) })
                }
            }.distinctBy { it.url }
            inlineRequestSeq += 1L
            isInlineFullscreen = false
            inlinePlayerSpec = InlinePlayerSpec(
                tmdbId = details.id,
                title = "${details.name} ($epLabel)$epNameSuffix",
                cleanTitle = details.name,
                isTv = true,
                season = targetSeason,
                episode = targetEpisode,
                episodeTitle = epTitle,
                totalEpisodes = totalEps.coerceAtLeast(1),
                startPositionMs = startPosMs,
                posterUrl = details.fullPosterUrl,
                backdropUrl = customBackdrop ?: details.fullBackdropUrl,
                initialStream = chosenStream,
                initialStreamsPool = pool,
                imdbId = details.imdbId,
                releaseYear = details.firstAirDate?.take(4),
                isUnreleased = unreleasedFlag,
                releaseDateLabel = relDateLabel,
                tvSeasons = availableSeasons,
                seasonEpisodesMap = seasonEpisodesMap,
                requestKey = inlineRequestSeq
            )
            uiScope.launch {
                scrollState.animateScrollTo(0)
            }
        }

    // Keep season map synchronized if user loads a new season while InlinePortraitPlayer is open
    LaunchedEffect(seasonEpisodesMap, availableSeasons) {
        val cur = inlinePlayerSpec
        if (cur != null) {
            inlinePlayerSpec = cur.copy(
                tvSeasons = availableSeasons,
                seasonEpisodesMap = seasonEpisodesMap
            )
        }
    }

    val isDarkDetails = ZenithTheme.colors.isDark
    InlinePlayerDetailsScaffold(
        inlineSpec = inlinePlayerSpec,
        isFullscreenLandscape = isInlineFullscreen,
        isDarkDetails = isDarkDetails,
        onToggleFullscreen = { isInlineFullscreen = !isInlineFullscreen },
        onClosePlayer = {
            isInlineFullscreen = false
            inlinePlayerSpec = null
        },
        onEpisodeChanged = { sNum, eNum ->
            selectedSeasonNumber = sNum
            selectedEpisodeNumber = eNum
        },
        onLoadSeasonEpisodes = { sNum ->
            selectedSeasonNumber = sNum
        }
    ) { heroPlayerSlot ->
        AmbientPosterBackdropContainer(
            imageUrl = activePosterUrl ?: details.fullPosterUrl ?: details.fullBackdropUrl,
            config = ambientConfig,
            heroHeight = 450.dp,
            scrollOffsetPx = { scrollState.value },
            ambientVisible = inlinePlayerSpec == null,
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(modalBackdrop)
        ) { detailsBackdrop ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
        val detailsCardShape = RoundedCornerShape(26.dp)
        val activeInlineSpec = inlinePlayerSpec
        val heroHeight = rememberInlineHeroHeight(
            isInlineActive = activeInlineSpec != null,
            isDarkDetails = isDarkDetails,
            posterHeightDark = 450.dp,
            posterHeightLight = 420.dp
        )
        // 1. Hero Section — Morphs smoothly between Poster and 16:9 Inline Portrait Player
        val posterBackdrop = rememberLayerBackdrop()
        InlinePortraitStatusBarSpacer(
            isInlineActive = activeInlineSpec != null,
            isDarkDetails = isDarkDetails
        )
        Box(
            modifier = inlineHeroFrameModifier(
                heroHeight = heroHeight,
                isInlineActive = activeInlineSpec != null,
                isDarkDetails = isDarkDetails,
                cardShape = detailsCardShape
            )
        ) {
            InlineHeroTransitionBox(
                inlineSpec = activeInlineSpec,
                heroPlayerSlot = heroPlayerSlot,
                modifier = Modifier.fillMaxSize()
            ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .layerBackdrop(posterBackdrop)
                        ) {
                            DetailsPosterSlideshow(
                                posterUrls = galleryPosterUrls,
                                contentDescription = details.name,
                                scrollState = scrollState,
                                heroHeight = if (isDarkDetails) 450.dp else 420.dp,
                                ambientEnabled = ambientConfig.enabled,
                                performanceMode = ZenithTheme.colors.performanceMode,
                                onActivePosterChanged = { nextUrl ->
                                    if (!nextUrl.isNullOrBlank()) {
                                        activePosterUrl = nextUrl
                                    }
                                }
                            )

                            // Top status bar gradient scrim (Dark edge-to-edge only)
                            if (isDarkDetails) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(115.dp)
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    Color.Black.copy(alpha = 0.75f),
                                                    Color.Black.copy(alpha = 0.35f),
                                                    Color.Transparent
                                                )
                                            )
                                        )
                                )
                            }

                            // Bottom fade-to-black / Contained dark card scrim
                            HeroBottomAmbientScrim(
                                ambientEnabled = ambientConfig.enabled,
                                containedCardScrim = !isDarkDetails
                            )
                        }

                        // Floating Liquid Glass Back Button (Top-Left)
                        LiquidGlassIconButton(
                            icon = TablerIcons.ArrowLeft,
                            contentDescription = "Back",
                            backdrop = posterBackdrop,
                            onClick = {
                                ZenithHaptics.tick(context, isNav = true)
                                onBackClick()
                            },
                            size = 42.dp,
                            iconSize = 22.dp,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .then(if (isDarkDetails) Modifier.statusBarsPadding() else Modifier)
                                .padding(start = 12.dp, top = if (isDarkDetails) 8.dp else 12.dp)
                        )

                        // Floating Liquid Glass 3-Dot More Actions Button (Top-Right)
                        com.oam.zenithmovies.ui.common.DetailsMoreMenuButton(
                            state = moreMenuState,
                            backdrop = posterBackdrop,
                            onToggle = {
                                ZenithHaptics.click(context)
                                moreMenuState.toggle()
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .then(if (isDarkDetails) Modifier.statusBarsPadding() else Modifier)
                                .padding(end = 12.dp, top = if (isDarkDetails) 8.dp else 12.dp)
                        )

                        // Real Official TV Show Title Logo (& Metadata inside Dark Hero; below card in Light Mode)
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = if (isDarkDetails) 6.dp else 16.dp)
                        ) {
                            com.oam.zenithmovies.ui.common.OfficialMovieLogoTitle(
                                title = details.name,
                                logoUrl = details.fullLogoUrl,
                                maxLogoHeight = 92.dp,
                                maxLogoWidth = 295.dp
                            )

                            if (isDarkDetails) {
                                Spacer(modifier = Modifier.height(10.dp))

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    val genresStr = details.genres
                                        ?.take(2)
                                        ?.joinToString(" • ") { it.name }
                                        ?.takeIf { it.isNotBlank() }
                                        ?: "TV Series"

                                    val airDateStr = details.firstAirDate?.takeIf { it.isNotBlank() } ?: "N/A"
                                    val epRuntime = details.episodeRunTime?.firstOrNull()
                                        ?: selectedEpisodeObj?.runtime
                                    val runtimeOrSeasonsStr = when {
                                        epRuntime != null && epRuntime > 0 -> "${epRuntime}m"
                                        (details.numberOfSeasons ?: 0) > 0 -> "${details.numberOfSeasons} Seasons"
                                        else -> "Series"
                                    }

                                    Text(
                                        text = "$genresStr • $airDateStr • $runtimeOrSeasonsStr",
                                        color = Color(0xFFB8B8C0),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )

                                    Spacer(modifier = Modifier.width(4.dp))

                                    MetadataBadge(text = details.certification)
                                    MetadataBadge(text = if (isCurrentEpisodeUnreleased && !hasPlayableStreams) "SOON" else "HD")
                                    if (currentRelease != null && currentRelease.audioInfo.isNotBlank() && !currentRelease.audioInfo.equals("Original", ignoreCase = true)) {
                                        MetadataBadge(text = currentRelease.audioInfo)
                                    }
                                }
                            }
                        }
                    }
            }
        }

        if (!isDarkDetails) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
            ) {
                val genresStr = details.genres
                    ?.take(2)
                    ?.joinToString(" • ") { it.name }
                    ?.takeIf { it.isNotBlank() }
                    ?: "TV Series"

                val airDateStr = details.firstAirDate?.takeIf { it.isNotBlank() } ?: "N/A"
                val epRuntime = details.episodeRunTime?.firstOrNull()
                    ?: selectedEpisodeObj?.runtime
                val runtimeOrSeasonsStr = when {
                    epRuntime != null && epRuntime > 0 -> "${epRuntime}m"
                    (details.numberOfSeasons ?: 0) > 0 -> "${details.numberOfSeasons} Seasons"
                    else -> "Series"
                }

                Text(
                    text = "$genresStr • $airDateStr • $runtimeOrSeasonsStr",
                    color = ZenithTheme.colors.textSecondary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                Spacer(modifier = Modifier.width(4.dp))

                MetadataBadge(text = details.certification)
                MetadataBadge(text = if (isCurrentEpisodeUnreleased && !hasPlayableStreams) "SOON" else "HD")
                if (currentRelease != null && currentRelease.audioInfo.isNotBlank() && !currentRelease.audioInfo.equals("Original", ignoreCase = true)) {
                    MetadataBadge(text = currentRelease.audioInfo)
                }
            }
        }

        InlineActionButtonsVisibility(visible = activeInlineSpec == null) {
            Spacer(modifier = Modifier.height(14.dp))

            val progress = latestProgress
            if (progress != null && progress.lastPositionMs > 5_000L) {
            // Watched Episode Progress Bar & Info
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Season ${progress.season}, Episode ${progress.episode}${progress.episodeTitle?.let { " • $it" } ?: ""}",
                        color = ZenithTheme.colors.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = progress.formattedRemainingTime,
                        color = ZenithTheme.colors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(ZenithTheme.colors.divider)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.progressFraction)
                            .fillMaxHeight()
                            .background(ZenithTheme.colors.accent)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Dual Buttons: Primary Liquid Glass Resume + Secondary Dark Glass Start Over
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiquidGlassPillButton(
                    backdrop = detailsBackdrop,
                    onClick = {
                        ZenithHaptics.click(context)
                        val playStream = (if (currentRelease?.url?.startsWith("http") == true) currentRelease else null)
                            ?: availableReleases.firstOrNull { it.url.startsWith("http") }
                            ?: com.oam.zenithmovies.data.provider.StreamCacheManager.get(details.id, true, progress.season, progress.episode)?.firstOrNull()
                        launchInlineTvPlayer(
                            progress.season,
                            progress.episode,
                            progress.episodeTitle,
                            if (episodes.isNotEmpty()) episodes.size else 10,
                            progress.lastPositionMs,
                            playStream,
                            null,
                            false,
                            null
                        )
                    },
                    isPrimaryGlass = true,
                    shape = RoundedCornerShape(24.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(
                        imageVector = TablerIcons.PlayerPlay,
                        contentDescription = "Resume",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Resume S${progress.season}:E${progress.episode}",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                LiquidGlassPillButton(
                    backdrop = detailsBackdrop,
                    onClick = {
                        ZenithHaptics.click(context)
                        val playStream = (if (currentRelease?.url?.startsWith("http") == true) currentRelease else null)
                            ?: availableReleases.firstOrNull { it.url.startsWith("http") }
                            ?: com.oam.zenithmovies.data.provider.StreamCacheManager.get(details.id, true, progress.season, progress.episode)?.firstOrNull()
                        launchInlineTvPlayer(
                            progress.season,
                            progress.episode,
                            progress.episodeTitle,
                            if (episodes.isNotEmpty()) episodes.size else 10,
                            0L,
                            playStream,
                            null,
                            false,
                            null
                        )
                    },
                    isPrimaryGlass = false,
                    shape = RoundedCornerShape(24.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier
                        .weight(0.9f)
                        .height(48.dp)
                ) {
                    Icon(
                        imageVector = TablerIcons.Refresh,
                        contentDescription = "Start Over",
                        tint = ZenithTheme.colors.textPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Start Over",
                        color = ZenithTheme.colors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        } else if (isCurrentEpisodeUnreleased && !hasPlayableStreams) {
            val isCheckingEarly = !details.isEarlyProduction && isReleasesLoading
            val buttonLabel = when {
                isCheckingEarly -> "Checking Availability..."
                currentReleaseDateLabel != null -> "Coming Soon • $currentReleaseDateLabel"
                else -> "Not Released Yet"
            }
            val noticeText = when {
                isCheckingEarly -> "Checking if early streams are available..."
                currentReleaseDateLabel != null -> "${details.name} (S${selectedSeasonNumber}:E${selectedEpisodeNumber}) hasn't aired yet (Releases $currentReleaseDateLabel)."
                else -> "${details.name} has not been released yet."
            }

            LiquidGlassPillButton(
                backdrop = detailsBackdrop,
                onClick = {
                    ZenithHaptics.tick(context)
                    ZenithToastManager.show(context, noticeText)
                },
                isPrimaryGlass = false,
                shape = RoundedCornerShape(24.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .height(48.dp)
            ) {
                if (isCheckingEarly) {
                    CircularProgressIndicator(
                        color = ZenithTheme.colors.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = "Coming Soon",
                        tint = ZenithTheme.colors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = buttonLabel,
                    color = ZenithTheme.colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            // Prominent Liquid Glass Play Button — Plays the selected Season & Episode
            LiquidGlassPillButton(
                backdrop = detailsBackdrop,
                onClick = {
                    ZenithHaptics.click(context)
                    val playStream = (if (currentRelease?.url?.startsWith("http") == true) currentRelease else null)
                        ?: availableReleases.firstOrNull { it.url.startsWith("http") }
                        ?: com.oam.zenithmovies.data.provider.StreamCacheManager.get(details.id, true, selectedSeasonNumber, selectedEpisodeNumber)?.firstOrNull()
                    launchInlineTvPlayer(
                        selectedSeasonNumber,
                        selectedEpisodeNumber,
                        selectedEpisodeObj?.name,
                        if (episodes.isNotEmpty()) episodes.size else 10,
                        0L,
                        playStream,
                        null,
                        isCurrentEpisodeUnreleased,
                        currentReleaseDateLabel
                    )
                },
                isPrimaryGlass = true,
                shape = RoundedCornerShape(24.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .height(48.dp)
            ) {
                Icon(
                    imageVector = TablerIcons.PlayerPlay,
                    contentDescription = "Play",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Play S${selectedSeasonNumber}:E${selectedEpisodeNumber}",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        val selectedSeasonAirYear = selectedSeasonObj?.airDate?.take(4)?.takeIf { it.length == 4 }
            ?: details.firstAirDate?.take(4)
        val trailerButtonLabel = if (availableSeasons.size > 1) {
            "Watch Season $selectedSeasonNumber Trailer"
        } else {
            "Watch Trailer"
        }

        WatchTrailerPillButton(
            backdrop = detailsBackdrop,
            label = trailerButtonLabel,
            onClick = {
                ZenithHaptics.click(context)
                PlayerActivity.launchTrailer(
                    context = context,
                    title = details.name,
                    isTv = true,
                    seasonNumber = selectedSeasonNumber,
                    releaseYear = selectedSeasonAirYear,
                    posterUrl = details.fullPosterUrl,
                    backdropUrl = details.fullBackdropUrl
                )
            }
        )
        }

        Spacer(modifier = Modifier.height(if (activeInlineSpec != null) 16.dp else 20.dp))

        // Synopsis & Credits (Director, Writers, Stars, Created By, Studio)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
        ) {
            if (!details.overview.isNullOrBlank()) {
                Text(
                    text = details.overview,
                    color = ZenithTheme.colors.textPrimary.copy(alpha = 0.90f),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Normal
                )
                Spacer(modifier = Modifier.height(18.dp))
            }

            if (directors.isNotBlank()) {
                CreditInfoRow(label = "Director", value = directors)
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (writers.isNotBlank()) {
                CreditInfoRow(label = "Writers", value = writers)
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (stars.isNotBlank()) {
                CreditInfoRow(label = "Stars", value = stars)
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (creators.isNotBlank() && creators != directors) {
                CreditInfoRow(label = "Created By", value = creators)
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (studios.isNotBlank()) {
                CreditInfoRow(label = "Studio", value = studios)
            }
        }

        Spacer(modifier = Modifier.height(26.dp))

        // Season Selector
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Seasons",
                    color = ZenithTheme.colors.textPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${availableSeasons.size} ${if (availableSeasons.size == 1) "Season" else "Seasons"}",
                    color = ZenithTheme.colors.textSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(availableSeasons, key = { it.seasonNumber }) { season ->
                    val isSelected = season.seasonNumber == selectedSeasonNumber
                    Surface(
                        color = if (isSelected) ZenithTheme.colors.accent else ZenithTheme.colors.chipUnselected,
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            width = 1.dp,
                            color = if (isSelected) ZenithTheme.colors.accent else ZenithTheme.colors.chipBorder
                        ),
                        modifier = Modifier.clickable {
                            if (selectedSeasonNumber != season.seasonNumber) {
                                ZenithHaptics.tick(context)
                                selectedSeasonNumber = season.seasonNumber
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Season ${season.seasonNumber}",
                                color = if (isSelected) ZenithTheme.colors.onAccent else ZenithTheme.colors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                            if ((season.episodeCount ?: 0) > 0) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "(${season.episodeCount})",
                                    color = if (isSelected) ZenithTheme.colors.onAccent.copy(alpha = 0.85f) else ZenithTheme.colors.textSecondary,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        // Episode Selector (Dynamically updates based on selectedSeasonNumber)
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Episodes • Season $selectedSeasonNumber",
                    color = ZenithTheme.colors.textPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Selected: E$selectedEpisodeNumber",
                    color = ZenithTheme.colors.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (isEpisodesLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = ZenithTheme.colors.accent,
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.5.dp
                    )
                }
            } else if (episodes.isEmpty()) {
                // Fallback numeric episode selector if TMDB season episodes list is empty
                val fallbackCount = availableSeasons
                    .firstOrNull { it.seasonNumber == selectedSeasonNumber }
                    ?.episodeCount
                    ?.coerceAtLeast(1)
                    ?: 10

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items((1..fallbackCount).toList()) { epNum ->
                        val isSelected = epNum == selectedEpisodeNumber
                        Surface(
                            color = if (isSelected) ZenithTheme.colors.accent else ZenithTheme.colors.chipUnselected,
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (isSelected) ZenithTheme.colors.accent else ZenithTheme.colors.chipBorder
                            ),
                            modifier = Modifier.clickable {
                                ZenithHaptics.click(context)
                                selectedEpisodeNumber = epNum
                                val playStream = if (epNum == selectedEpisodeNumber && currentRelease?.url?.startsWith("http") == true) {
                                    currentRelease
                                } else {
                                    com.oam.zenithmovies.data.provider.StreamCacheManager.get(details.id, true, selectedSeasonNumber, epNum)?.firstOrNull()
                                        ?: if (epNum == selectedEpisodeNumber) availableReleases.firstOrNull { it.url.startsWith("http") } else null
                                }
                                val seasonUnreleased = details.isEarlyProduction ||
                                    TmdbReleaseHelper.isFutureDate(selectedSeasonObj?.airDate) ||
                                    (details.isUnreleased() && selectedSeasonObj?.airDate.isNullOrBlank())

                                if (seasonUnreleased && playStream == null) {
                                    val seasonDate = TmdbReleaseHelper.formatDisplayDate(selectedSeasonObj?.airDate) ?: details.formattedReleaseDate
                                    val msg = if (seasonDate != null) {
                                        "${details.name} (S${selectedSeasonNumber}:E$epNum) hasn't been released yet (Releases $seasonDate)."
                                    } else {
                                        "${details.name} has not been released yet."
                                    }
                                    ZenithToastManager.show(context, msg)
                                    return@clickable
                                }

                                launchInlineTvPlayer(
                                    selectedSeasonNumber,
                                    epNum,
                                    "Episode $epNum",
                                    fallbackCount,
                                    0L,
                                    playStream,
                                    null,
                                    seasonUnreleased,
                                    TmdbReleaseHelper.formatDisplayDate(selectedSeasonObj?.airDate) ?: details.formattedReleaseDate
                                )
                            }
                        ) {
                            Text(
                                text = "Episode $epNum",
                                color = if (isSelected) Color.White else ZenithTheme.colors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(episodes, key = { it.id }) { ep ->
                        val isSelected = ep.episodeNumber == selectedEpisodeNumber
                        EpisodeSelectorCard(
                            episode = ep,
                            fallbackBackdropUrl = details.fullBackdropUrl ?: details.fullPosterUrl,
                            isSelected = isSelected,
                            onSelect = {
                                ZenithHaptics.click(context)
                                val wasSameEpisode = ep.episodeNumber == selectedEpisodeNumber
                                selectedEpisodeNumber = ep.episodeNumber
                                val playStream = com.oam.zenithmovies.data.provider.StreamCacheManager.get(details.id, true, selectedSeasonNumber, ep.episodeNumber)?.firstOrNull()
                                    ?: if (wasSameEpisode) {
                                        (if (currentRelease?.url?.startsWith("http") == true) currentRelease else null)
                                            ?: availableReleases.firstOrNull { it.url.startsWith("http") }
                                    } else null
                                val epUnreleased = details.isEarlyProduction ||
                                    ep.isUnaired() ||
                                    (details.isUnreleased() && ep.airDate.isNullOrBlank())

                                if (epUnreleased && playStream == null) {
                                    val airLabel = ep.formattedAirDate ?: details.formattedReleaseDate
                                    val msg = if (airLabel != null) {
                                        "${details.name} (S${selectedSeasonNumber}:E${ep.episodeNumber}) hasn't aired yet (Releases $airLabel)."
                                    } else {
                                        "${details.name} (S${selectedSeasonNumber}:E${ep.episodeNumber}) has not aired yet."
                                    }
                                    ZenithToastManager.show(context, msg)
                                    return@EpisodeSelectorCard
                                }

                                launchInlineTvPlayer(
                                    selectedSeasonNumber,
                                    ep.episodeNumber,
                                    ep.name,
                                    episodes.size,
                                    0L,
                                    playStream,
                                    ep.fullStillUrl ?: details.fullBackdropUrl,
                                    epUnreleased,
                                    ep.formattedAirDate ?: details.formattedReleaseDate
                                )
                            }
                        )
                    }
                }
            }
        }

        // Cast Section — Horizontally Scrollable + Right-Arrow Button to Separate Cast Screen
        if (castList.isNotEmpty()) {
            Spacer(modifier = Modifier.height(26.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        ZenithHaptics.click(context)
                        onOpenCastScreen(details.name, castList)
                    }
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Cast",
                    color = ZenithTheme.colors.textPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = TablerIcons.ChevronRight,
                    contentDescription = "Open Cast Screen",
                    tint = ZenithTheme.colors.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(castList.take(20), key = { it.id }) { member ->
                    CastCircularAvatarCard(
                        member = member,
                        onClick = { onOpenCastScreen(details.name, castList) }
                    )
                }
            }
        }

        // More Like This — Up to 20 Similar TV Shows, Horizontally Scrollable, NO Right-Arrow Button
        if (moreLikeThisTv.isNotEmpty()) {
            Spacer(modifier = Modifier.height(28.dp))

            Text(
                text = "More Like This",
                color = ZenithTheme.colors.textPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 18.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(moreLikeThisTv.take(20), key = { it.id }) { item ->
                    SimilarTvPosterCard(
                        tvShow = item,
                        onClick = { onTvClick(item.id) }
                    )
                }
            }
        }
        }
        }

        if (inlinePlayerSpec == null) {
            val wtState by com.oam.zenithmovies.watchtogether.WatchTogetherManager
                .getInstance(context)
                .uiState
                .collectAsState()
            com.oam.zenithmovies.ui.common.LiquidGlassBounceDropdownOverlay(
                state = moreMenuState,
                backdrop = modalBackdrop,
                items = listOf(
                    com.oam.zenithmovies.ui.common.DetailsMoreActionItem(
                        id = "download",
                        title = "Download",
                        icon = TablerIcons.Download,
                        onClick = {
                            moreMenuState.dismiss()
                            showDownloadDialog = true
                        }
                    ),
                    com.oam.zenithmovies.ui.common.DetailsMoreActionItem(
                        id = "watch_together",
                        title = "Watch Together",
                        icon = Icons.Rounded.Groups,
                        badgeText = if (wtState.isActive) wtState.displayCode else null,
                        onClick = {
                            moreMenuState.dismiss()
                            showWatchTogetherCreateDialog = true
                        }
                    )
                )
            )
        }

        if (showWatchTogetherCreateDialog) {
            val epLabel = "S${selectedSeasonNumber}:E${selectedEpisodeNumber}"
            val epNameSuffix = selectedEpisodeObj?.name?.takeIf { it.isNotBlank() }?.let { " - $it" }.orEmpty()
            val wtStartPos = latestProgress
                ?.takeIf { it.season == selectedSeasonNumber && it.episode == selectedEpisodeNumber && it.lastPositionMs > 5_000L }
                ?.lastPositionMs ?: 0L
            val wtMedia = com.oam.zenithmovies.watchtogether.WatchTogetherMediaPayload(
                tmdbId = details.id,
                title = "${details.name} ($epLabel)$epNameSuffix",
                cleanTitle = details.name,
                isTv = true,
                season = selectedSeasonNumber,
                episode = selectedEpisodeNumber,
                episodeTitle = selectedEpisodeObj?.name,
                totalEpisodes = episodes.size.coerceAtLeast(1),
                posterUrl = details.fullPosterUrl,
                backdropUrl = details.fullBackdropUrl,
                imdbId = details.imdbId,
                releaseYear = details.firstAirDate?.take(4)
            )
            com.oam.zenithmovies.ui.screens.player.WatchTogetherCreateRoomDialog(
                media = wtMedia,
                initialPositionMs = wtStartPos,
                isPlaying = true,
                backdrop = modalBackdrop,
                onStartWatchingRoom = {
                    val playStream = (if (currentRelease?.url?.startsWith("http") == true) currentRelease else null)
                        ?: availableReleases.firstOrNull { it.url.startsWith("http") }
                        ?: com.oam.zenithmovies.data.provider.StreamCacheManager.get(
                            details.id,
                            true,
                            selectedSeasonNumber,
                            selectedEpisodeNumber
                        )?.firstOrNull()
                    launchInlineTvPlayer(
                        selectedSeasonNumber,
                        selectedEpisodeNumber,
                        selectedEpisodeObj?.name,
                        if (episodes.isNotEmpty()) episodes.size else 10,
                        wtStartPos,
                        playStream,
                        null,
                        isCurrentEpisodeUnreleased,
                        currentReleaseDateLabel
                    )
                },
                onDismiss = { showWatchTogetherCreateDialog = false }
            )
        }

        if (showDownloadDialog) {
            val activeStream = currentRelease ?: availableReleases.firstOrNull()
            val epRuntimeMinutes = details.episodeRunTime?.firstOrNull() ?: selectedEpisodeObj?.runtime ?: 45
            val prefersHindi = details.originalLanguage?.equals("hi", ignoreCase = true) == true
            DownloadDialog(
                movieTitle = "${details.name} (S${selectedSeasonNumber}:E${selectedEpisodeNumber})",
                stream = activeStream,
                durationMs = epRuntimeMinutes.toLong() * 60 * 1000L,
                detectedQualities = emptyList(),
                allStreams = availableReleases,
                isLoading = !details.isEarlyProduction && isReleasesLoading && availableReleases.isEmpty(),
                isUnreleased = isCurrentEpisodeUnreleased,
                releaseDateLabel = currentReleaseDateLabel,
                downloadTarget = com.oam.zenithmovies.streaming.download.DownloadTarget(
                    tmdbId = tvId,
                    title = details.name,
                    isTv = true,
                    season = selectedSeasonNumber,
                    episode = selectedEpisodeNumber,
                    imdbId = details.imdbId,
                    releaseYear = details.firstAirDate?.take(4),
                    preferredAudio = if (prefersHindi) "Hindi" else "English"
                ),
                backdrop = modalBackdrop,
                onDismiss = { showDownloadDialog = false }
            )
        }
    }
}

@Composable
private fun EpisodeSelectorCard(
    episode: TvEpisodeDto,
    fallbackBackdropUrl: String?,
    isSelected: Boolean,
    onSelect: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
    Surface(
        color = if (isSelected) {
            ZenithTheme.colors.accent.copy(alpha = if (zenithColors.isDark) 0.14f else 0.08f)
        } else {
            zenithColors.surface
        },
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) ZenithTheme.colors.accent else zenithColors.cardBorder
        ),
        modifier = Modifier
            .width(230.dp)
            .clickable { onSelect() }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(122.dp)
                    .background(zenithColors.surfaceElevated)
            ) {
                AsyncImage(
                    model = episode.fullStillUrl ?: fallbackBackdropUrl,
                    contentDescription = episode.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.75f)
                                )
                            )
                        )
                )

                // Episode Number Badge
                Surface(
                    color = if (isSelected) ZenithTheme.colors.accent else Color.Black.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = "EP ${episode.episodeNumber}",
                        color = Color.White,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }

                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Selected Episode",
                        tint = ZenithTheme.colors.accent,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(20.dp)
                            .background(Color.White, CircleShape)
                    )
                }

                if ((episode.runtime ?: 0) > 0) {
                    Text(
                        text = "${episode.runtime}m",
                        color = Color(0xFFD8D8E0),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                    )
                } else if (episode.isUnaired()) {
                    val upcomingText = episode.formattedAirDate?.let { "Airs $it" } ?: "Upcoming"
                    Text(
                        text = upcomingText,
                        color = ZenithTheme.colors.accent,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "${episode.episodeNumber}. ${episode.name}",
                    color = zenithColors.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = episode.overview?.takeIf { it.isNotBlank() }
                        ?: "Episode ${episode.episodeNumber} of Season ${episode.seasonNumber}.",
                    color = zenithColors.textSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SimilarTvPosterCard(
    tvShow: TvDto,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    Column(
        modifier = Modifier
            .width(114.dp)
            .clickable {
                ZenithHaptics.click(context)
                onClick()
            }
    ) {
        AsyncImage(
            model = tvShow.fullPosterUrl ?: tvShow.fullBackdropUrl,
            contentDescription = tvShow.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(166.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(zenithColors.surface)
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = tvShow.name,
            color = zenithColors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        val year = tvShow.firstAirDate?.take(4)?.takeIf { it.isNotBlank() } ?: "2024"
        Text(
            text = "($year)",
            color = zenithColors.textSecondary,
            fontSize = 11.5.sp
        )
    }
}
