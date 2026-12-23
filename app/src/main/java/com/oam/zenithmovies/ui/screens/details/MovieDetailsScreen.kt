package com.oam.zenithmovies.ui.screens.details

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import androidx.compose.material3.CircularProgressIndicator
import android.util.Log
import com.oam.zenithmovies.ui.common.ZenithToastManager
import androidx.compose.material.icons.filled.Schedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxHeight
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.data.repository.AmbientBackdropPreferenceManager
import com.oam.zenithmovies.data.repository.WatchProgressItem
import com.oam.zenithmovies.data.repository.WatchProgressRepository
import com.oam.zenithmovies.ui.common.AmbientPosterBackdropContainer
import com.oam.zenithmovies.ui.common.DetailsPosterSlideshow
import com.oam.zenithmovies.ui.common.DetailsScreenSkeleton
import com.oam.zenithmovies.ui.common.HeroBottomAmbientScrim
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
import com.oam.zenithmovies.ui.common.WatchTrailerPillButton
import com.oam.zenithmovies.ui.common.detailsPosterScrollEffect
import com.oam.zenithmovies.ui.common.heroAmbientEdgeFade
import com.oam.zenithmovies.ui.theme.ZenithTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.oam.zenithmovies.data.api.CastMemberDto
import com.oam.zenithmovies.data.api.MovieDetailsDto
import com.oam.zenithmovies.data.api.MovieDto
import com.oam.zenithmovies.data.api.toHomeMediaItem
import com.oam.zenithmovies.data.provider.MultiProviderResolver
import com.oam.zenithmovies.data.provider.VegaMoviesProvider
import com.oam.zenithmovies.data.repository.MovieRepository
import com.oam.zenithmovies.data.repository.PlaybackServerPreferenceManager
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.ui.screens.player.DownloadDialog
import com.oam.zenithmovies.ui.screens.player.PlayerActivity
import kotlinx.coroutines.joinAll

@Composable
fun MovieDetailsScreen(
    movieId: Int,
    onBackClick: () -> Unit,
    onMovieClick: (Int) -> Unit,
    onOpenCastScreen: (title: String, cast: List<CastMemberDto>) -> Unit,
    repository: MovieRepository = remember { MovieRepository() }
) {
    val context = LocalContext.current
    val ambientPrefManager = remember(context) { AmbientBackdropPreferenceManager.getInstance(context) }
    val ambientConfig by ambientPrefManager.configFlow.collectAsState()
    val scrollState = rememberScrollState()
    val watchProgressRepo = remember { WatchProgressRepository.getInstance(context) }
    val continueWatchingList by watchProgressRepo.continueWatchingList.collectAsState()
    val watchProgress = remember(continueWatchingList, movieId) {
        continueWatchingList.firstOrNull { it.tmdbId == movieId && !it.isTv }
            ?: watchProgressRepo.getProgress(movieId, isTv = false)
    }

    var movieDetails by remember(movieId) { mutableStateOf<MovieDetailsDto?>(null) }
    var moreLikeThisMovies by remember(movieId) { mutableStateOf<List<MovieDto>>(emptyList()) }
    var availableReleases by remember(movieId) { mutableStateOf<List<StreamItem>>(emptyList()) }
    var selectedReleaseIndex by remember(movieId) { mutableIntStateOf(0) }
    var showDownloadDialog by remember(movieId) { mutableStateOf(false) }
    var isReleasesLoading by remember(movieId) { mutableStateOf(true) }
    var isLoading by remember(movieId) { mutableStateOf(true) }
    var errorMessage by remember(movieId) { mutableStateOf<String?>(null) }

    LaunchedEffect(movieId) {
        isLoading = true
        errorMessage = null
        scrollState.scrollTo(0)

        repository.getMovieDetails(movieId)
            .onSuccess { details ->
                movieDetails = details
                val recEngine = com.oam.zenithmovies.ai.OnDeviceRecommendationEngine.getInstance(context)
                recEngine.recordMovieDetailsInteraction(
                    details = details,
                    isWatchAnchored = false,
                    weightIncrement = 0.40
                )
                launch(Dispatchers.IO) {
                    val smartSeeds = repository.findSmartSimilarSeeds(
                        anchorId = details.id,
                        isTv = false,
                        genreIds = details.genres.orEmpty().map { it.id },
                        originalLanguage = details.originalLanguage,
                        originCountries = emptyList(),
                        releaseDate = details.releaseDate,
                        tmdbRecommendations = details.recommendations?.results.orEmpty().map { it.toHomeMediaItem() },
                        tmdbSimilar = details.similar?.results.orEmpty().map { it.toHomeMediaItem() }
                    )
                    if (smartSeeds.isNotEmpty()) {
                        recEngine.recordMovieDetailsInteraction(
                            details = details,
                            smartSeedsOverride = smartSeeds,
                            isWatchAnchored = false,
                            weightIncrement = 0.05
                        )
                    }
                }
                val combinedSimilar = (
                    details.recommendations?.results.orEmpty() +
                        details.similar?.results.orEmpty()
                    )
                    .distinctBy { it.id }
                    .filter { it.id != movieId && !it.posterPath.isNullOrBlank() }

                if (combinedSimilar.size >= 20) {
                    moreLikeThisMovies = combinedSimilar.take(20)
                } else {
                    val primaryGenreId = details.genres?.firstOrNull()?.id
                    val fallbackList = if (primaryGenreId != null) {
                        repository.getMoviesByGenre(primaryGenreId, limit = 30).getOrDefault(emptyList())
                    } else {
                        repository.getPopularMovies(limit = 30).getOrDefault(emptyList())
                    }
                    moreLikeThisMovies = (combinedSimilar + fallbackList)
                        .distinctBy { it.id }
                        .filter { it.id != movieId }
                        .take(20)
                }

                // Real release and audio language scraping
                val yearStr = details.releaseDate?.take(4).orEmpty()
                val yearLabel = if (yearStr.isNotBlank()) " ($yearStr)" else ""
                val imdbId = details.imdbId
                val prefersHindi = details.originalLanguage?.equals("hi", ignoreCase = true) == true
                val isEarlyProduction = details.isEarlyProduction

                if (isEarlyProduction) {
                    availableReleases = emptyList()
                    isReleasesLoading = false
                } else {
                    isReleasesLoading = true
                    availableReleases = emptyList()

                    launch(Dispatchers.IO) {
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

                        // 1. Resolution via Smart Multi-Provider Fallback (VegaMovies primary -> MovieBox Web fallback)
                        val multiJob = launch {
                            try {
                                MultiProviderResolver.resolveAllStreams(
                                    tmdbId = movieId,
                                    initialTitle = details.title,
                                    isTv = false,
                                    season = 1,
                                    episode = 1,
                                    imdbId = details.imdbId,
                                    releaseYear = details.releaseDate?.take(4),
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
                                Log.w("MovieDetailsScreen", "MultiProviderResolver failed: ${e.message}")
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

                isLoading = false
            }
            .onFailure { err ->
                errorMessage = err.localizedMessage ?: "Failed to load movie details"
                isLoading = false
            }
    }

    if (isLoading) {
        DetailsScreenSkeleton()
        return
    }

    val details = movieDetails
    if (details == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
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
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = errorMessage ?: "Movie details unavailable",
                color = Color(0xFFA0A0B0),
                fontSize = 14.sp
            )
        }
        return
    }

    val castList = details.credits?.cast.orEmpty()
    val crewList = details.credits?.crew.orEmpty()

    val directors = crewList
        .filter { it.job.equals("Director", ignoreCase = true) }
        .map { it.name }
        .distinct()
        .joinToString(", ")

    val writers = crewList
        .filter {
            it.job.equals("Writer", ignoreCase = true) ||
                it.job.equals("Screenplay", ignoreCase = true) ||
                it.job.equals("Story", ignoreCase = true) ||
                it.department.equals("Writing", ignoreCase = true)
        }
        .map { it.name }
        .distinct()
        .take(4)
        .joinToString(", ")

    val stars = castList
        .take(3)
        .map { it.name }
        .joinToString(", ")

    val producers = crewList
        .filter {
            it.job.equals("Producer", ignoreCase = true) ||
                it.job.equals("Executive Producer", ignoreCase = true)
        }
        .map { it.name }
        .distinct()
        .take(3)
        .joinToString(", ")

    val studios = details.productionCompanies
        .orEmpty()
        .take(2)
        .joinToString(", ") { it.name }

    val isMovieUnreleased = remember(details.status, details.releaseDate) { details.isUnreleased() }
    val releaseDateLabel = remember(details.releaseDate) { details.formattedReleaseDate }
    val hasPlayableStreams = remember(availableReleases) {
        availableReleases.any { it.url.startsWith("http", ignoreCase = true) }
    }
    val currentRelease = availableReleases.getOrNull(selectedReleaseIndex) ?: availableReleases.firstOrNull()

    val galleryPosterUrls = remember(details) { details.galleryPosterUrls }
    var activePosterUrl by remember(details.id, galleryPosterUrls) {
        mutableStateOf(galleryPosterUrls.firstOrNull() ?: details.fullPosterUrl ?: details.fullBackdropUrl)
    }

    val modalBackdrop = rememberLayerBackdrop()
    Box(modifier = Modifier.fillMaxSize()) {
        AmbientPosterBackdropContainer(
            imageUrl = activePosterUrl ?: details.fullPosterUrl ?: details.fullBackdropUrl,
            config = ambientConfig,
            heroHeight = 450.dp,
            scrollOffsetPx = { scrollState.value },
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
        // 1. Hero Section — Large Cinematic Movie Poster + Floating Liquid Glass Buttons
        val posterBackdrop = rememberLayerBackdrop()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(450.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(posterBackdrop)
            ) {
                DetailsPosterSlideshow(
                    posterUrls = galleryPosterUrls,
                    contentDescription = details.title,
                    scrollState = scrollState,
                    heroHeight = 450.dp,
                    ambientEnabled = ambientConfig.enabled,
                    performanceMode = ZenithTheme.colors.performanceMode,
                    onActivePosterChanged = { nextUrl ->
                        if (!nextUrl.isNullOrBlank()) {
                            activePosterUrl = nextUrl
                        }
                    }
                )

                // Top status bar gradient scrim for clear Back button visibility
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

                // Deep bottom fade-to-black / ambient melt gradient blending seamlessly into details section
                HeroBottomAmbientScrim(ambientEnabled = ambientConfig.enabled)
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
                    .statusBarsPadding()
                    .padding(start = 12.dp, top = 8.dp)
            )

            // Floating Liquid Glass Download Button (Top-Right of Movie Poster)
            LiquidGlassIconButton(
                icon = TablerIcons.Download,
                contentDescription = "Download Movie",
                backdrop = posterBackdrop,
                onClick = {
                    ZenithHaptics.click(context)
                    showDownloadDialog = true
                },
                size = 42.dp,
                iconSize = 22.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(end = 12.dp, top = 8.dp)
            )

            // Real Official Movie Title Logo & Metadata at the bottom of the Hero Section
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp)
            ) {
                com.oam.zenithmovies.ui.common.OfficialMovieLogoTitle(
                    title = details.title,
                    logoUrl = details.fullLogoUrl,
                    maxLogoHeight = 92.dp,
                    maxLogoWidth = 295.dp
                )

                Spacer(modifier = Modifier.height(10.dp))

                // 2. Movie Information: Genre(s) • Release Date • Runtime + Rating/HD Badges
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val genresStr = details.genres
                        ?.take(2)
                        ?.joinToString(" • ") { it.name }
                        ?.takeIf { it.isNotBlank() }
                        ?: "Movie"

                    val releaseDateStr = details.releaseDate?.takeIf { it.isNotBlank() } ?: "N/A"
                    val hasKnownRuntime = (details.runtime ?: 0) > 0
                    val metaText = if (!isMovieUnreleased || hasKnownRuntime) {
                        "$genresStr • $releaseDateStr • ${formatMovieRuntime(details.runtime)}"
                    } else {
                        "$genresStr • $releaseDateStr"
                    }

                    Text(
                        text = metaText,
                        color = Color(0xFFB8B8C0),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    Spacer(modifier = Modifier.width(4.dp))

                    // Certification Badge (e.g. R, PG-13)
                    MetadataBadge(text = details.certification)

                    // Status / Quality Badge
                    MetadataBadge(text = if (isMovieUnreleased && !hasPlayableStreams) "SOON" else "HD")
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        val progress = watchProgress
        if (progress != null && progress.lastPositionMs > 5_000L) {
            // Watched Progress Bar & Timestamp Indicator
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
                        text = "${progress.formattedPosition} of ${formatMovieRuntime(details.runtime)}",
                        color = ZenithTheme.colors.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium
                    )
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
                            ?: com.oam.zenithmovies.data.provider.StreamCacheManager.get(details.id, false, 1, 1)?.firstOrNull()
                        if (playStream != null) {
                            PlaybackServerPreferenceManager.getInstance(context).savePreferredServer(
                                tmdbId = details.id,
                                isTv = false,
                                season = 1,
                                episode = 1,
                                stream = playStream
                            )
                        }
                        PlayerActivity.launch(
                            context = context,
                            tmdbId = details.id,
                            title = details.title,
                            isTv = false,
                            startPositionMs = progress.lastPositionMs,
                            posterUrl = details.fullPosterUrl,
                            backdropUrl = details.fullBackdropUrl,
                            selectedStream = playStream,
                            imdbId = details.imdbId,
                            releaseYear = details.releaseDate?.take(4),
                            cleanTitle = details.title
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
                        text = "Resume",
                        color = Color.White,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                LiquidGlassPillButton(
                    backdrop = detailsBackdrop,
                    onClick = {
                        ZenithHaptics.click(context)
                        val playStream = (if (currentRelease?.url?.startsWith("http") == true) currentRelease else null)
                            ?: availableReleases.firstOrNull { it.url.startsWith("http") }
                            ?: com.oam.zenithmovies.data.provider.StreamCacheManager.get(details.id, false, 1, 1)?.firstOrNull()
                        if (playStream != null) {
                            PlaybackServerPreferenceManager.getInstance(context).savePreferredServer(
                                tmdbId = details.id,
                                isTv = false,
                                season = 1,
                                episode = 1,
                                stream = playStream
                            )
                        }
                        PlayerActivity.launch(
                            context = context,
                            tmdbId = details.id,
                            title = details.title,
                            isTv = false,
                            startPositionMs = 0L,
                            posterUrl = details.fullPosterUrl,
                            backdropUrl = details.fullBackdropUrl,
                            selectedStream = playStream,
                            imdbId = details.imdbId,
                            releaseYear = details.releaseDate?.take(4),
                            cleanTitle = details.title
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
        } else if (isMovieUnreleased && !hasPlayableStreams) {
            val isCheckingEarly = !details.isEarlyProduction && isReleasesLoading
            val buttonLabel = when {
                isCheckingEarly -> "Checking Availability..."
                releaseDateLabel != null -> "Coming Soon • $releaseDateLabel"
                else -> "Not Released Yet"
            }
            val noticeText = when {
                isCheckingEarly -> "Checking if early streams are available..."
                releaseDateLabel != null -> "${details.title} has not been released yet (Releases $releaseDateLabel)."
                else -> "${details.title} has not been released yet."
            }

            LiquidGlassPillButton(
                backdrop = detailsBackdrop,
                onClick = {
                    ZenithHaptics.tick(context)
                    ZenithToastManager.show(context, noticeText)
                },
                isPrimaryGlass = false,
                shape = RoundedCornerShape(24.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .height(50.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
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
            }
        } else {
            // Standard Full-width Liquid Glass Play Button ("Play")
            LiquidGlassPillButton(
                backdrop = detailsBackdrop,
                onClick = {
                    ZenithHaptics.click(context)
                    val playStream = (if (currentRelease?.url?.startsWith("http") == true) currentRelease else null)
                        ?: availableReleases.firstOrNull { it.url.startsWith("http") }
                        ?: com.oam.zenithmovies.data.provider.StreamCacheManager.get(details.id, false, 1, 1)?.firstOrNull()
                    if (playStream != null) {
                        PlaybackServerPreferenceManager.getInstance(context).savePreferredServer(
                            tmdbId = details.id,
                            isTv = false,
                            season = 1,
                            episode = 1,
                            stream = playStream
                        )
                    }
                    PlayerActivity.launch(
                        context = context,
                        tmdbId = details.id,
                        title = details.title,
                        isTv = false,
                        startPositionMs = 0L,
                        posterUrl = details.fullPosterUrl,
                        backdropUrl = details.fullBackdropUrl,
                        selectedStream = playStream,
                        imdbId = details.imdbId,
                        releaseYear = details.releaseDate?.take(4),
                        cleanTitle = details.title,
                        isUnreleased = isMovieUnreleased,
                        releaseDateLabel = releaseDateLabel
                    )
                },
                isPrimaryGlass = true,
                shape = RoundedCornerShape(24.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .height(50.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = TablerIcons.PlayerPlay,
                        contentDescription = "Play",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Play",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        WatchTrailerPillButton(
            backdrop = detailsBackdrop,
            onClick = {
                ZenithHaptics.click(context)
                PlayerActivity.launchTrailer(
                    context = context,
                    title = details.title,
                    isTv = false,
                    releaseYear = details.releaseDate?.take(4),
                    posterUrl = details.fullPosterUrl,
                    backdropUrl = details.fullBackdropUrl
                )
            }
        )

        Spacer(modifier = Modifier.height(20.dp))

        // 5. Movie Details and Credits (Synopsis + Director, Writers, Stars, Other Credits)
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

            if (producers.isNotBlank()) {
                CreditInfoRow(label = "Producers", value = producers)
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (studios.isNotBlank()) {
                CreditInfoRow(label = "Studio", value = studios)
            }
        }

        // 6. Cast Section — Horizontally Scrollable + Right-Arrow Button to Separate Cast Screen
        if (castList.isNotEmpty()) {
            Spacer(modifier = Modifier.height(26.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        ZenithHaptics.click(context)
                        onOpenCastScreen(details.title, castList)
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
                        onClick = { onOpenCastScreen(details.title, castList) }
                    )
                }
            }
        }

        // 7. More Like This — Top 20 Similar Movies, Horizontally Scrollable, NO Right-Arrow Button
        if (moreLikeThisMovies.isNotEmpty()) {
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
                items(moreLikeThisMovies.take(20), key = { it.id }) { item ->
                    SimilarMoviePosterCard(
                        movie = item,
                        onClick = { onMovieClick(item.id) }
                    )
                }
            }
        }
        }
        }

        if (showDownloadDialog) {
            val activeStream = currentRelease ?: availableReleases.firstOrNull()
            DownloadDialog(
                movieTitle = details.title,
                stream = activeStream,
                durationMs = (details.runtime ?: 120).toLong() * 60 * 1000L,
                detectedQualities = emptyList(),
                allStreams = availableReleases,
                isLoading = !details.isEarlyProduction && isReleasesLoading && availableReleases.isEmpty(),
                isUnreleased = isMovieUnreleased,
                releaseDateLabel = releaseDateLabel,
                backdrop = modalBackdrop,
                onDismiss = { showDownloadDialog = false }
            )
        }
    }
}

@Composable
internal fun StylishHeroTitle(title: String) {
    val upper = title.uppercase()
    val words = upper.split(" ")
    val lastWord = words.lastOrNull().orEmpty()
    val hasNumericOrRomanSuffix = lastWord.any { it.isDigit() } ||
        lastWord in listOf("II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X")

    val annotated = buildAnnotatedString {
        if (words.size > 1 && hasNumericOrRomanSuffix) {
            val prefix = words.dropLast(1).joinToString(" ") + " "
            withStyle(SpanStyle(color = Color.White)) {
                append(prefix)
            }
            withStyle(SpanStyle(color = ZenithTheme.colors.accent)) {
                append(lastWord)
            }
        } else {
            withStyle(SpanStyle(color = Color.White)) {
                append(upper)
            }
        }
    }

    Text(
        text = annotated,
        style = TextStyle(
            fontSize = 32.sp,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            letterSpacing = 1.sp,
            lineHeight = 36.sp,
            shadow = Shadow(
                color = Color.Black.copy(alpha = 0.9f),
                offset = Offset(0f, 4f),
                blurRadius = 10f
            )
        ),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
internal fun MetadataBadge(text: String) {
    Surface(
        color = Color(0xFF181822).copy(alpha = 0.78f),
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
internal fun CreditInfoRow(
    label: String,
    value: String
) {
    val zenithColors = ZenithTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = zenithColors.textSecondary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(96.dp)
        )
        Text(
            text = value,
            color = zenithColors.textPrimary,
            fontSize = 13.5.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
internal fun CastCircularAvatarCard(
    member: CastMemberDto,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(82.dp)
            .clickable {
                ZenithHaptics.click(context)
                onClick()
            }
    ) {
        Box(
            modifier = Modifier
                .size(74.dp)
                .clip(CircleShape)
                .background(zenithColors.surfaceElevated)
                .border(1.dp, zenithColors.cardBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (!member.fullProfileUrl.isNullOrBlank()) {
                AsyncImage(
                    model = member.fullProfileUrl,
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = member.name,
                    tint = zenithColors.textSecondary,
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = member.name,
            color = zenithColors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            lineHeight = 15.sp,
            overflow = TextOverflow.Ellipsis
        )

        if (!member.character.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = member.character,
                color = zenithColors.textSecondary,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SimilarMoviePosterCard(
    movie: MovieDto,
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
            model = movie.fullPosterUrl ?: movie.fullBackdropUrl,
            contentDescription = movie.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(166.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(zenithColors.surface)
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = movie.title,
            color = zenithColors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        val year = movie.releaseDate?.take(4)?.takeIf { it.isNotBlank() } ?: "2024"
        Text(
            text = "($year)",
            color = zenithColors.textSecondary,
            fontSize = 11.5.sp
        )
    }
}

internal fun formatMovieRuntime(minutes: Int?): String {
    if (minutes == null || minutes <= 0) return "2h 10m"
    val hours = minutes / 60
    val remMinutes = minutes % 60
    return if (hours > 0) "${hours}h ${remMinutes}m" else "${remMinutes}m"
}
