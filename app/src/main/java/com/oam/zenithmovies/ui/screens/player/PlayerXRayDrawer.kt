package com.oam.zenithmovies.ui.screens.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LocalMovies
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.api.CastMemberDto
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.data.api.MovieDetailsDto
import com.oam.zenithmovies.data.api.TmdbApiService
import com.oam.zenithmovies.data.api.TvDetailsDto
import com.oam.zenithmovies.data.api.TvEpisodeDto
import com.oam.zenithmovies.data.provider.TitleMatcher
import com.oam.zenithmovies.data.repository.MovieRepository
import com.oam.zenithmovies.streaming.player.NativePlayerEngine
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
import com.oam.zenithmovies.ui.common.liquidGlassSurface
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class XRayPersonRef(
    val id: Int,
    val name: String,
    val role: String,
    val profileUrl: String?
)

data class PlayerXRayData(
    val tmdbId: Int,
    val isTv: Boolean,
    val title: String,
    val year: String,
    val releaseDateLabel: String?,
    val certification: String,
    val rating: Double,
    val voteCount: Int,
    val genres: List<String>,
    val tagline: String,
    val overview: String,
    val episodeLabel: String? = null,
    val episodeTitle: String? = null,
    val episodeOverview: String? = null,
    val seasonEpisodeSummary: String? = null,
    val tmdbRuntimeMinutes: Int = 0,
    val directors: List<XRayPersonRef> = emptyList(),
    val writers: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    val countries: List<String> = emptyList(),
    val originalLanguage: String? = null,
    val cast: List<CastMemberDto> = emptyList()
)

data class RuntimeFinishSummary(
    val remainingLabel: String,
    val finishClockLabel: String,
    val totalMinutes: Int
)

fun computeRuntimeFinishSummary(
    positionMs: Long,
    durationMs: Long,
    playbackSpeed: Float,
    nowEpochMs: Long = System.currentTimeMillis(),
    locale: Locale = Locale.getDefault()
): RuntimeFinishSummary? {
    if (durationMs <= 0L) return null
    val safeSpeed = playbackSpeed.coerceIn(0.25f, 4.0f)
    val clampedPos = positionMs.coerceIn(0L, durationMs)
    val remainingStreamMs = (durationMs - clampedPos).coerceAtLeast(0L)
    val wallRemainingMs = (remainingStreamMs / safeSpeed).toLong()
    val totalMins = ((durationMs + 30_000L) / 60_000L).toInt().coerceAtLeast(1)
    val remainingMins = ((wallRemainingMs + 30_000L) / 60_000L).toInt().coerceAtLeast(0)
    val remainingLabel = when {
        remainingMins <= 0 -> "< 1m left"
        remainingMins < 60 -> "${remainingMins}m left"
        else -> {
            val h = remainingMins / 60
            val m = remainingMins % 60
            if (m == 0) "${h}h left" else "${h}h ${m}m left"
        }
    }
    val finishEpoch = nowEpochMs + wallRemainingMs
    val finishClockLabel = "Ends at ${SimpleDateFormat("h:mm a", locale).format(Date(finishEpoch))}"
    return RuntimeFinishSummary(
        remainingLabel = remainingLabel,
        finishClockLabel = finishClockLabel,
        totalMinutes = totalMins
    )
}

fun formatVoteCountCompact(voteCount: Int): String {
    return when {
        voteCount >= 1_000_000 -> String.format(Locale.US, "%.1fM", voteCount / 1_000_000.0)
        voteCount >= 1_000 -> String.format(Locale.US, "%.1fK", voteCount / 1_000.0)
        else -> voteCount.toString()
    }
}

fun buildMovieXRayData(movie: MovieDetailsDto): PlayerXRayData {
    val crew = movie.credits?.crew.orEmpty()
    val directors = crew
        .filter { it.job.equals("Director", ignoreCase = true) && it.name.isNotBlank() }
        .distinctBy { it.id }
        .take(4)
        .map { XRayPersonRef(id = it.id, name = it.name, role = "Director", profileUrl = it.fullProfileUrl) }
    val writers = crew
        .filter {
            (it.job.equals("Writer", ignoreCase = true) ||
                it.job.equals("Screenplay", ignoreCase = true) ||
                it.job.equals("Story", ignoreCase = true)) && it.name.isNotBlank()
        }
        .map { it.name.trim() }
        .distinct()
        .take(3)
    val cast = movie.credits?.cast.orEmpty()
        .filter { it.name.isNotBlank() }
        .sortedBy { it.order ?: Int.MAX_VALUE }
        .distinctBy { it.id }
        .take(24)

    return PlayerXRayData(
        tmdbId = movie.id,
        isTv = false,
        title = movie.title,
        year = movie.releaseDate?.take(4).orEmpty(),
        releaseDateLabel = movie.formattedReleaseDate,
        certification = movie.certification,
        rating = movie.voteAverage,
        voteCount = movie.voteCount,
        genres = movie.genres.orEmpty().map { it.name }.filter { it.isNotBlank() }.take(4),
        tagline = movie.tagline.orEmpty().trim(),
        overview = movie.overview.orEmpty().trim(),
        tmdbRuntimeMinutes = movie.runtime ?: 0,
        directors = directors,
        writers = writers,
        studios = movie.productionCompanies.orEmpty().map { it.name }.filter { it.isNotBlank() }.take(2),
        countries = movie.productionCountries.orEmpty().mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } }.take(2),
        originalLanguage = movie.originalLanguage?.uppercase(Locale.US),
        cast = cast
    )
}

fun buildTvXRayData(
    tv: TvDetailsDto,
    season: Int,
    episode: Int,
    episodeDto: TvEpisodeDto?,
    episodeTitleFallback: String?
): PlayerXRayData {
    val crew = tv.credits?.crew.orEmpty()
    val createdByRefs = tv.createdBy.orEmpty()
        .filter { it.name.isNotBlank() }
        .distinctBy { it.id }
        .map {
            XRayPersonRef(
                id = it.id,
                name = it.name,
                role = "Creator",
                profileUrl = it.profilePath?.let { p -> "https://image.tmdb.org/t/p/w342$p" }
            )
        }
    val crewDirectors = crew
        .filter {
            (it.job.equals("Director", ignoreCase = true) ||
                it.job.equals("Series Director", ignoreCase = true) ||
                it.job.equals("Showrunner", ignoreCase = true)) && it.name.isNotBlank()
        }
        .distinctBy { it.id }
        .map { XRayPersonRef(id = it.id, name = it.name, role = it.job ?: "Director", profileUrl = it.fullProfileUrl) }
    val directors = (createdByRefs + crewDirectors).distinctBy { it.id }.take(4)

    val writers = crew
        .filter {
            (it.job.equals("Writer", ignoreCase = true) ||
                it.job.equals("Screenplay", ignoreCase = true) ||
                it.job.equals("Creator", ignoreCase = true)) && it.name.isNotBlank()
        }
        .map { it.name.trim() }
        .distinct()
        .take(3)

    val cast = tv.credits?.cast.orEmpty()
        .filter { it.name.isNotBlank() }
        .sortedBy { it.order ?: Int.MAX_VALUE }
        .distinctBy { it.id }
        .take(24)

    val seasonsCount = tv.numberOfSeasons ?: 0
    val episodesCount = tv.numberOfEpisodes ?: 0
    val seasonEpSummary = buildList {
        if (seasonsCount > 0) add(if (seasonsCount == 1) "1 Season" else "$seasonsCount Seasons")
        if (episodesCount > 0) add("$episodesCount Episodes")
    }.joinToString(" • ").ifBlank { null }

    val resolvedEpTitle = episodeDto?.name?.takeIf { it.isNotBlank() }
        ?: episodeTitleFallback?.takeIf { it.isNotBlank() }

    return PlayerXRayData(
        tmdbId = tv.id,
        isTv = true,
        title = tv.name,
        year = tv.firstAirDate?.take(4).orEmpty(),
        releaseDateLabel = tv.formattedReleaseDate,
        certification = tv.certification,
        rating = tv.voteAverage,
        voteCount = tv.voteCount,
        genres = tv.genres.orEmpty().map { it.name }.filter { it.isNotBlank() }.take(4),
        tagline = tv.tagline.orEmpty().trim(),
        overview = tv.overview.orEmpty().trim(),
        episodeLabel = "S${season}:E${episode}",
        episodeTitle = resolvedEpTitle,
        episodeOverview = episodeDto?.overview?.takeIf { it.isNotBlank() },
        seasonEpisodeSummary = seasonEpSummary,
        tmdbRuntimeMinutes = episodeDto?.runtime ?: tv.episodeRunTime?.firstOrNull() ?: 0,
        directors = directors,
        writers = writers,
        studios = tv.productionCompanies.orEmpty().map { it.name }.filter { it.isNotBlank() }.take(2),
        countries = tv.productionCountries.orEmpty().mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } }.take(2),
        originalLanguage = tv.originalLanguage?.uppercase(Locale.US),
        cast = cast
    )
}

@Stable
class PlayerXRayController(
    val movieRepository: MovieRepository
) {
    var data by mutableStateOf<PlayerXRayData?>(null)
        internal set
    var isDrawerVisible by mutableStateOf(false)
        internal set
    var showPill by mutableStateOf(false)
        internal set

    internal var wasAutoOpenedByPause by mutableStateOf(false)
    internal var userDismissedForCurrentPause by mutableStateOf(false)

    fun toggleFromPill() {
        val next = !isDrawerVisible
        isDrawerVisible = next
        wasAutoOpenedByPause = false
        userDismissedForCurrentPause = !next
    }

    fun dismissByUser() {
        isDrawerVisible = false
        wasAutoOpenedByPause = false
        userDismissedForCurrentPause = true
    }
}

/**
 * Shared landscape-only X-Ray controller used by both [PlayerActivity] and [InlinePortraitPlayer].
 * Handles TMDB credits loading, portrait->landscape visibility gating, and debounced pause overlay.
 */
@Composable
fun rememberPlayerXRayController(
    tmdbId: Int,
    isTv: Boolean,
    cleanTitle: String,
    season: Int,
    episode: Int,
    episodeDto: TvEpisodeDto?,
    episodeTitleFallback: String?,
    lockedProviderId: String?,
    isLandscape: Boolean,
    isInPip: Boolean,
    isLiveTv: Boolean,
    isTrailer: Boolean,
    isLocked: Boolean,
    isPlaybackActive: Boolean,
    hasOtherModalOpen: Boolean,
    uiState: NativePlayerEngine.PlayerUiState,
    movieRepository: MovieRepository = remember { MovieRepository() },
    preloadedMovieDetails: MovieDetailsDto? = null,
    preloadedTvDetails: TvDetailsDto? = null
): PlayerXRayController {
    val controller = remember(movieRepository) { PlayerXRayController(movieRepository) }
    var resolvedTmdbId by remember(tmdbId, isTv, cleanTitle) { mutableIntStateOf(tmdbId) }
    var fetchedMovie by remember(tmdbId, cleanTitle) { mutableStateOf(preloadedMovieDetails) }
    var fetchedTv by remember(tmdbId, cleanTitle) { mutableStateOf(preloadedTvDetails) }
    var hasPlaybackStartedOnce by remember(tmdbId, isTv, season, episode, cleanTitle) { mutableStateOf(false) }

    LaunchedEffect(preloadedMovieDetails) {
        if (preloadedMovieDetails != null) fetchedMovie = preloadedMovieDetails
    }
    LaunchedEffect(preloadedTvDetails) {
        if (preloadedTvDetails != null) fetchedTv = preloadedTvDetails
    }

    LaunchedEffect(tmdbId, isTv, cleanTitle, lockedProviderId, isLiveTv, isTrailer) {
        if (isLiveTv || isTrailer) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            var effectiveId = resolvedTmdbId
            if (effectiveId <= 0 && lockedProviderId != null && cleanTitle.isNotBlank()) {
                effectiveId = runCatching {
                    if (isTv) {
                        val res = TmdbApiService.instance.searchTv(query = cleanTitle).results
                        res.firstOrNull { TitleMatcher.isTitleMatch(cleanTitle, it.name, isTv = true) }?.id
                            ?: res.firstOrNull()?.id
                    } else {
                        val res = TmdbApiService.instance.searchMovies(query = cleanTitle).results
                        res.firstOrNull { TitleMatcher.isTitleMatch(cleanTitle, it.title, isTv = false) }?.id
                            ?: res.firstOrNull()?.id
                    }
                }.getOrNull() ?: -1
                if (effectiveId > 0) {
                    withContext(Dispatchers.Main) { resolvedTmdbId = effectiveId }
                }
            }
            if (effectiveId > 0) {
                if (isTv && fetchedTv == null) {
                    movieRepository.getTvDetails(effectiveId).onSuccess { tv ->
                        withContext(Dispatchers.Main) { fetchedTv = tv }
                    }
                } else if (!isTv && fetchedMovie == null) {
                    movieRepository.getMovieDetails(effectiveId).onSuccess { movie ->
                        withContext(Dispatchers.Main) { fetchedMovie = movie }
                    }
                }
            }
        }
    }

    val xrayData = remember(fetchedMovie, fetchedTv, isTv, season, episode, episodeDto, episodeTitleFallback) {
        if (isTv) {
            fetchedTv?.let { tv ->
                buildTvXRayData(
                    tv = tv,
                    season = season,
                    episode = episode,
                    episodeDto = episodeDto,
                    episodeTitleFallback = episodeTitleFallback
                )
            }
        } else {
            fetchedMovie?.let { movie -> buildMovieXRayData(movie) }
        }
    }
    controller.data = xrayData
    controller.showPill = isLandscape && !isInPip && !isLiveTv && !isTrailer && xrayData != null

    val latestLandscape by rememberUpdatedState(isLandscape)
    val latestPip by rememberUpdatedState(isInPip)
    val latestPlaying by rememberUpdatedState(uiState.isPlaying)
    val latestBuffering by rememberUpdatedState(uiState.isBuffering)
    val latestError by rememberUpdatedState(uiState.errorMessage)

    LaunchedEffect(uiState.isPlaying, uiState.currentPositionMs) {
        if (uiState.isPlaying || uiState.currentPositionMs > 500L) {
            hasPlaybackStartedOnce = true
        }
        if (uiState.isPlaying) {
            controller.userDismissedForCurrentPause = false
            if (controller.wasAutoOpenedByPause && controller.isDrawerVisible) {
                controller.isDrawerVisible = false
                controller.wasAutoOpenedByPause = false
            }
        }
    }

    LaunchedEffect(isLandscape, isInPip, isLiveTv, isTrailer, isLocked, hasOtherModalOpen) {
        if (!isLandscape || isInPip || isLiveTv || isTrailer || isLocked || hasOtherModalOpen) {
            controller.isDrawerVisible = false
            controller.wasAutoOpenedByPause = false
        }
    }

    LaunchedEffect(
        hasPlaybackStartedOnce,
        uiState.isPlaying,
        uiState.isBuffering,
        uiState.errorMessage,
        isPlaybackActive,
        isLandscape,
        isInPip,
        isLiveTv,
        isTrailer,
        isLocked,
        hasOtherModalOpen,
        controller.userDismissedForCurrentPause,
        xrayData
    ) {
        val eligible = hasPlaybackStartedOnce &&
            !uiState.isPlaying &&
            !uiState.isBuffering &&
            uiState.errorMessage == null &&
            isPlaybackActive &&
            isLandscape &&
            !isInPip &&
            !isLiveTv &&
            !isTrailer &&
            !isLocked &&
            !hasOtherModalOpen &&
            !controller.userDismissedForCurrentPause &&
            xrayData != null
        if (eligible && !controller.isDrawerVisible) {
            delay(380L)
            if (!latestPlaying &&
                !latestBuffering &&
                latestError == null &&
                latestLandscape &&
                !latestPip &&
                !controller.userDismissedForCurrentPause
            ) {
                controller.isDrawerVisible = true
                controller.wasAutoOpenedByPause = true
            }
        }
    }

    return controller
}

/**
 * Landscape-only frosted Liquid Glass X-Ray Cast & Scene Drawer.
 * Lists runtime finish time, active scene/episode context, director(s), trivia pills, and cast
 * with 1-tap transition to the artist's TMDB filmography and 1-tap title opening in Zenith.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerXRayDrawer(
    visible: Boolean,
    data: PlayerXRayData?,
    currentPositionMs: Long,
    durationMs: Long,
    playbackSpeed: Float,
    backdrop: LayerBackdrop,
    movieRepository: MovieRepository,
    onDismiss: () -> Unit,
    onOpenFullPersonFilmography: (XRayPersonRef) -> Unit,
    onOpenTitleDetails: (tmdbId: Int, isTv: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val accentColor = ZenithTheme.colors.accent
    val accentLight = remember(accentColor) { lerp(accentColor, Color.White, 0.72f) }
    val accentChipBg = remember(accentColor) { lerp(accentColor, Color(0xFF14151F), 0.74f) }

    var selectedPerson by remember(data?.tmdbId, data?.isTv) { mutableStateOf<XRayPersonRef?>(null) }
    val filmographyCache = remember { mutableStateMapOf<Int, List<HomeMediaItem>>() }
    var filmographyLoading by remember { mutableStateOf(false) }
    var filmographyError by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = visible && data != null) {
        if (selectedPerson != null) {
            selectedPerson = null
        } else {
            onDismiss()
        }
    }

    LaunchedEffect(visible) {
        if (!visible) {
            selectedPerson = null
            filmographyError = null
        }
    }

    LaunchedEffect(selectedPerson) {
        val person = selectedPerson ?: return@LaunchedEffect
        filmographyError = null
        if (filmographyCache.containsKey(person.id)) {
            filmographyLoading = false
            return@LaunchedEffect
        }
        filmographyLoading = true
        val res = movieRepository.getArtistFilmography(person.id)
        filmographyLoading = false
        res.onSuccess { items ->
            filmographyCache[person.id] = items
            if (items.isEmpty()) {
                filmographyError = "No titles available for ${person.name}."
            }
        }.onFailure { err ->
            filmographyError = err.localizedMessage ?: "Couldn't load filmography right now."
        }
    }

    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        nowEpochMs = System.currentTimeMillis()
        while (isActive) {
            delay(15_000L)
            nowEpochMs = System.currentTimeMillis()
        }
    }

    val effectiveDurationMs = when {
        durationMs > 0L -> durationMs
        data != null && data.tmdbRuntimeMinutes > 0 -> data.tmdbRuntimeMinutes * 60_000L
        else -> 0L
    }
    val finishSummary = remember(currentPositionMs, effectiveDurationMs, playbackSpeed, nowEpochMs) {
        computeRuntimeFinishSummary(
            positionMs = currentPositionMs,
            durationMs = effectiveDurationMs,
            playbackSpeed = playbackSpeed,
            nowEpochMs = nowEpochMs
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Transparent scrim tap-outside target on the left so user can dismiss cleanly without obscuring video
        if (visible && data != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            ZenithHaptics.tick(context)
                            onDismiss()
                        }
                    )
            )
        }

        AnimatedVisibility(
            visible = visible && data != null,
            enter = slideInHorizontally(initialOffsetX = { fullWidth -> fullWidth + 48 }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { fullWidth -> fullWidth + 48 }) + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            if (data == null) return@AnimatedVisibility
            val drawerShape = RoundedCornerShape(24.dp)

            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .displayCutoutPadding()
                    .padding(top = 12.dp, end = 14.dp, bottom = 12.dp)
                    .fillMaxWidth(0.39f)
                    .widthIn(min = 292.dp, max = 388.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {} // Consume taps inside panel so video isn't paused/tapped
                    )
                    .liquidGlassSurface(
                        backdrop = backdrop,
                        shape = drawerShape,
                        blurRadius = 26.dp,
                        refractionHeight = 12.dp,
                        refractionAmount = 26.dp,
                        surfaceTint = Color(0xFF101119).copy(alpha = 0.64f),
                        fallbackTint = Color(0xEE101119),
                        highlightAlpha = 0.72f,
                        shadowRadius = 24.dp,
                        shadowAlpha = 0.60f,
                        innerShadowColor = Color.White.copy(alpha = 0.14f)
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.28f),
                                Color.White.copy(alpha = 0.09f),
                                accentColor.copy(alpha = 0.22f)
                            )
                        ),
                        shape = drawerShape
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    // Drawer Header: X-Ray Cast & Scene OR Selected Actor Filmography Header
                    AnimatedContent(
                        targetState = selectedPerson,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "XRayHeaderSwap"
                    ) { activePerson ->
                        if (activePerson == null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(9.dp),
                                    color = accentChipBg.copy(alpha = 0.90f),
                                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Insights,
                                            contentDescription = null,
                                            tint = accentLight,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = "X-RAY",
                                            color = accentLight,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = 0.9.sp
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = data.title,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sub = buildList {
                                        data.episodeLabel?.let { add(it) }
                                        if (data.year.isNotBlank()) add(data.year)
                                        if (data.certification.isNotBlank()) add(data.certification)
                                    }.joinToString(" • ")
                                    if (sub.isNotBlank()) {
                                        Text(
                                            text = sub,
                                            color = Color(0xFFB7B6C8),
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                LiquidGlassIconButton(
                                    icon = Icons.Rounded.Close,
                                    contentDescription = "Close X-Ray",
                                    backdrop = backdrop,
                                    onClick = {
                                        ZenithHaptics.tick(context)
                                        onDismiss()
                                    },
                                    size = 32.dp,
                                    iconSize = 17.dp,
                                    surfaceTint = Color.White.copy(alpha = 0.14f),
                                    fallbackTint = Color(0xFF262736)
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LiquidGlassIconButton(
                                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back to X-Ray Cast",
                                    backdrop = backdrop,
                                    onClick = {
                                        ZenithHaptics.tick(context, isNav = true)
                                        selectedPerson = null
                                    },
                                    size = 32.dp,
                                    iconSize = 17.dp,
                                    surfaceTint = Color.White.copy(alpha = 0.14f),
                                    fallbackTint = Color(0xFF262736)
                                )

                                Spacer(modifier = Modifier.width(8.dp))

                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.10f))
                                        .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (!activePerson.profileUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = activePerson.profileUrl,
                                            contentDescription = activePerson.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Person,
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.72f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = activePerson.name,
                                        color = Color.White,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val count = filmographyCache[activePerson.id]?.size
                                    Text(
                                        text = if (count != null) {
                                            "Filmography • $count Titles"
                                        } else {
                                            activePerson.role.ifBlank { "Filmography" }
                                        },
                                        color = accentLight,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                LiquidGlassIconButton(
                                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = "Open Full Filmography",
                                    backdrop = backdrop,
                                    onClick = {
                                        ZenithHaptics.click(context)
                                        onOpenFullPersonFilmography(activePerson)
                                    },
                                    size = 32.dp,
                                    iconSize = 16.dp,
                                    surfaceTint = Color.White.copy(alpha = 0.14f),
                                    fallbackTint = Color(0xFF262736)
                                )

                                Spacer(modifier = Modifier.width(6.dp))

                                LiquidGlassIconButton(
                                    icon = Icons.Rounded.Close,
                                    contentDescription = "Close X-Ray",
                                    backdrop = backdrop,
                                    onClick = {
                                        ZenithHaptics.tick(context)
                                        onDismiss()
                                    },
                                    size = 32.dp,
                                    iconSize = 17.dp,
                                    surfaceTint = Color.White.copy(alpha = 0.14f),
                                    fallbackTint = Color(0xFF262736)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Body Content: Main X-Ray Overview & Cast vs Actor Filmography
                    AnimatedContent(
                        targetState = selectedPerson,
                        transitionSpec = {
                            if (targetState != null) {
                                (slideInHorizontally { it / 3 } + fadeIn()) togetherWith
                                    (slideOutHorizontally { -it / 4 } + fadeOut())
                            } else {
                                (slideInHorizontally { -it / 3 } + fadeIn()) togetherWith
                                    (slideOutHorizontally { it / 4 } + fadeOut())
                            }
                        },
                        modifier = Modifier.weight(1f),
                        label = "XRayBodyTransition"
                    ) { activePerson ->
                        if (activePerson == null) {
                            XRayMainContent(
                                data = data,
                                finishSummary = finishSummary,
                                accentColor = accentColor,
                                accentLight = accentLight,
                                backdrop = backdrop,
                                onSelectPerson = { person ->
                                    ZenithHaptics.click(context)
                                    selectedPerson = person
                                }
                            )
                        } else {
                            XRayPersonFilmographyContent(
                                person = activePerson,
                                items = filmographyCache[activePerson.id].orEmpty(),
                                isLoading = filmographyLoading,
                                errorMessage = filmographyError,
                                accentColor = accentColor,
                                accentLight = accentLight,
                                onOpenFullPage = { onOpenFullPersonFilmography(activePerson) },
                                onSelectTitle = { item ->
                                    ZenithHaptics.click(context)
                                    onOpenTitleDetails(item.id, item.isTv)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun XRayMainContent(
    data: PlayerXRayData,
    finishSummary: RuntimeFinishSummary?,
    accentColor: Color,
    accentLight: Color,
    backdrop: LayerBackdrop,
    onSelectPerson: (XRayPersonRef) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 8.dp)
    ) {
        // 1. Live Finish Time & Telemetry Strip
        if (finishSummary != null || data.rating > 0.0 || data.tmdbRuntimeMinutes > 0) {
            item(key = "telemetry") {
                Surface(
                    color = Color.White.copy(alpha = 0.07f),
                    shape = RoundedCornerShape(15.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.13f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        if (finishSummary != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AccessTime,
                                        contentDescription = null,
                                        tint = accentLight,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = finishSummary.finishClockLabel,
                                        color = Color.White,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Surface(
                                    color = accentColor.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = finishSummary.remainingLabel,
                                        color = accentLight,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (data.rating > 0.0) {
                                val voteText = if (data.voteCount > 0) {
                                    " (${formatVoteCountCompact(data.voteCount)})"
                                } else ""
                                XRayMetaBadge(
                                    icon = Icons.Rounded.Star,
                                    iconTint = Color(0xFFFFC107),
                                    text = "${String.format(Locale.US, "%.1f", data.rating)}$voteText"
                                )
                            }
                            val runtimeLabel = finishSummary?.totalMinutes ?: data.tmdbRuntimeMinutes
                            if (runtimeLabel > 0) {
                                XRayMetaBadge(text = "${runtimeLabel}m runtime")
                            }
                            if (!data.seasonEpisodeSummary.isNullOrBlank()) {
                                XRayMetaBadge(text = data.seasonEpisodeSummary)
                            }
                            data.genres.take(2).forEach { genre ->
                                XRayMetaBadge(text = genre)
                            }
                        }
                    }
                }
            }
        }

        // 2. Active Scene / Episode Context & Trivia Card
        val sceneHeadline = data.episodeTitle?.let { "${data.episodeLabel}: $it" }
        val sceneBody = data.episodeOverview ?: data.overview
        val hasTrivia = data.tagline.isNotBlank() ||
            sceneBody.isNotBlank() ||
            data.studios.isNotEmpty() ||
            data.countries.isNotEmpty() ||
            data.writers.isNotEmpty() ||
            !data.releaseDateLabel.isNullOrBlank()

        if (hasTrivia) {
            item(key = "scene_trivia") {
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(15.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.11f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = accentLight,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (data.isTv) "SCENE & TRIVIA" else "TRIVIA & PRODUCTION",
                                color = accentLight,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                        }

                        if (!sceneHeadline.isNullOrBlank()) {
                            Text(
                                text = sceneHeadline,
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (data.tagline.isNotBlank()) {
                            Text(
                                text = "\"${data.tagline}\"",
                                color = Color(0xFFE6E4F0),
                                fontSize = 11.5.sp,
                                fontStyle = FontStyle.Italic,
                                lineHeight = 15.sp
                            )
                        }

                        if (sceneBody.isNotBlank()) {
                            Text(
                                text = sceneBody,
                                color = Color(0xFFC5C4D4),
                                fontSize = 11.5.sp,
                                lineHeight = 15.5.sp,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        val triviaFacts = buildList {
                            data.releaseDateLabel?.takeIf { it.isNotBlank() }?.let { add("Released $it") }
                            if (data.writers.isNotEmpty()) add("Writers: ${data.writers.joinToString(", ")}")
                            if (data.studios.isNotEmpty()) add(data.studios.joinToString(" • "))
                            if (data.countries.isNotEmpty()) add(data.countries.joinToString(", "))
                            data.originalLanguage?.takeIf { it.isNotBlank() }?.let { add("Lang: $it") }
                        }
                        if (triviaFacts.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                triviaFacts.forEach { fact ->
                                    XRayMetaBadge(text = fact)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Directors / Creators (1-tap clickable for Filmography)
        if (data.directors.isNotEmpty()) {
            item(key = "directors_header") {
                XRaySectionTitle(
                    text = if (data.isTv) "CREATOR & DIRECTION" else "DIRECTED BY",
                    hint = "Tap for filmography"
                )
            }
            items(data.directors, key = { "dir_${it.id}_${it.role}" }) { director ->
                XRayPersonRowCard(
                    person = director,
                    accentColor = accentColor,
                    accentLight = accentLight,
                    onClick = { onSelectPerson(director) }
                )
            }
        }

        // 4. Cast List (1-tap clickable for Actor Filmography)
        if (data.cast.isNotEmpty()) {
            item(key = "cast_header") {
                XRaySectionTitle(
                    text = "CAST (${data.cast.size})",
                    hint = "1-tap filmography"
                )
            }
            items(data.cast, key = { "cast_${it.id}_${it.order ?: 0}" }) { member ->
                val personRef = remember(member) {
                    XRayPersonRef(
                        id = member.id,
                        name = member.name,
                        role = member.character?.takeIf { it.isNotBlank() }?.let { "as $it" }
                            ?: (member.knownForDepartment ?: "Actor"),
                        profileUrl = member.fullProfileUrl
                    )
                }
                XRayPersonRowCard(
                    person = personRef,
                    accentColor = accentColor,
                    accentLight = accentLight,
                    onClick = { onSelectPerson(personRef) }
                )
            }
        } else {
            item(key = "no_cast") {
                Surface(
                    color = Color.White.copy(alpha = 0.05f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Cast credits are unavailable for this playback session.",
                        color = Color(0xFFA7A6B8),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        // Bottom subtle hint pill
        item(key = "footer_pill") {
            Spacer(modifier = Modifier.height(2.dp))
            Surface(
                color = Color.White.copy(alpha = 0.04f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.09f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MovieCreation,
                        contentDescription = null,
                        tint = Color(0xFF9C9BB0),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Tap any cast member or director to explore filmography",
                        color = Color(0xFF9C9BB0),
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun XRayPersonFilmographyContent(
    person: XRayPersonRef,
    items: List<HomeMediaItem>,
    isLoading: Boolean,
    errorMessage: String?,
    accentColor: Color,
    accentLight: Color,
    onOpenFullPage: () -> Unit,
    onSelectTitle: (HomeMediaItem) -> Unit
) {
    when {
        isLoading -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        color = accentColor,
                        strokeWidth = 2.6.dp,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "Loading ${person.name}'s filmography...",
                        color = Color(0xFFC5C4D4),
                        fontSize = 12.sp
                    )
                }
            }
        }
        items.isEmpty() -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = errorMessage ?: "No titles found for ${person.name}.",
                    color = Color(0xFFB5B4C6),
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                item(key = "full_page_banner") {
                    Surface(
                        color = accentColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.36f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenFullPage)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = accentLight,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(7.dp))
                            Text(
                                text = "Open ${person.name}'s Full Filmography Grid",
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = accentLight,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }

                items(items, key = { it.uniqueKey }) { media ->
                    Surface(
                        color = Color.White.copy(alpha = 0.06f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectTitle(media) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(48.dp)
                                    .height(70.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(Color.White.copy(alpha = 0.08f)),
                                contentAlignment = Alignment.Center
                            ) {
                                val posterUrl = media.fullPosterUrl
                                if (!posterUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = posterUrl,
                                        contentDescription = media.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (media.isTv) Icons.Rounded.Tv else Icons.Rounded.LocalMovies,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.6f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = media.title,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Spacer(modifier = Modifier.height(3.dp))

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val releaseYear = media.releaseDate?.take(4).orEmpty()
                                    if (releaseYear.isNotBlank()) {
                                        Text(
                                            text = releaseYear,
                                            color = Color(0xFFB7B6C8),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Surface(
                                        color = Color.White.copy(alpha = 0.10f),
                                        shape = RoundedCornerShape(5.dp)
                                    ) {
                                        Text(
                                            text = if (media.isTv) "Series" else "Movie",
                                            color = accentLight,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                    if (media.voteAverage > 0.0) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Star,
                                                contentDescription = null,
                                                tint = Color(0xFFFFC107),
                                                modifier = Modifier.size(11.dp)
                                            )
                                            Text(
                                                text = String.format(Locale.US, "%.1f", media.voteAverage),
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }

                                val desc = media.overview?.takeIf { it.isNotBlank() }
                                if (desc != null) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = desc,
                                        color = Color(0xFF9E9DB0),
                                        fontSize = 10.5.sp,
                                        lineHeight = 13.5.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(4.dp))

                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "Open title",
                                tint = Color.White.copy(alpha = 0.52f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun XRaySectionTitle(
    text: String,
    hint: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, start = 2.dp, end = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            color = Color(0xFFB3B2C4),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )
        Text(
            text = hint,
            color = Color(0xFF838296),
            fontSize = 10.sp
        )
    }
}

@Composable
private fun XRayPersonRowCard(
    person: XRayPersonRef,
    accentColor: Color,
    accentLight: Color,
    onClick: () -> Unit
) {
    Surface(
        color = Color.White.copy(alpha = 0.06f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (!person.profileUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = person.profileUrl,
                        contentDescription = person.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = person.name,
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = person.name,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = person.role,
                    color = Color(0xFFB5B4C6),
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            Surface(
                color = accentColor.copy(alpha = 0.16f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Films",
                        color = accentLight,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = accentLight,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun XRayMetaBadge(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    iconTint: Color = Color.White
) {
    Surface(
        color = Color.White.copy(alpha = 0.09f),
        shape = RoundedCornerShape(7.dp),
        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.12f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(11.dp)
                )
            }
            Text(
                text = text,
                color = Color(0xFFE1E0EC),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
