package com.oam.zenithmovies.ui.common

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.data.api.MovieDto
import com.oam.zenithmovies.data.api.TvDto
import com.oam.zenithmovies.data.provider.MultiProviderResolver
import com.oam.zenithmovies.data.provider.StreamCacheManager
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.provider.vega.VegaProviderRepository
import com.oam.zenithmovies.data.repository.PlaybackServerPreferenceManager
import com.oam.zenithmovies.data.repository.WatchProgressItem
import com.oam.zenithmovies.data.repository.WatchProgressRepository
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import com.oam.zenithmovies.ui.screens.player.DownloadDialog
import com.oam.zenithmovies.ui.screens.player.PlayerActivity
import com.oam.zenithmovies.ui.theme.ZenithTheme
import compose.icons.TablerIcons
import compose.icons.tablericons.InfoCircle
import compose.icons.tablericons.PlayerPlay
import compose.icons.tablericons.Trash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Target payload describing any movie, series, provider post, or Continue Watching item
 * shown inside the Liquid Glass Long-Press Poster Quick Menu.
 */
data class PosterQuickMenuTarget(
    val title: String,
    val subtitle: String,
    val posterUrl: String?,
    val backdropUrl: String? = null,
    val voteAverage: Double = 0.0,
    val releaseYear: String? = null,
    val tmdbId: Int = 0,
    val isTv: Boolean = false,
    val season: Int = 1,
    val episode: Int = 1,
    val episodeTitle: String? = null,
    val totalEpisodes: Int = 1,
    val startPositionMs: Long = 0L,
    val formattedPosition: String? = null,
    val progressFraction: Float = 0f,
    val remainingTimeLabel: String? = null,
    val vegaPost: VegaPost? = null,
    val watchProgressItem: WatchProgressItem? = null
) {
    val isContinueWatching: Boolean
        get() = watchProgressItem != null

    companion object {
        fun fromMovie(movie: MovieDto): PosterQuickMenuTarget {
            val year = movie.releaseDate?.take(4)?.takeIf { it.isNotBlank() }
            return PosterQuickMenuTarget(
                title = movie.title,
                subtitle = listOfNotNull(year, "Movie").joinToString(" • "),
                posterUrl = movie.fullPosterUrl,
                backdropUrl = movie.fullBackdropUrl ?: movie.fullPosterUrl,
                voteAverage = movie.voteAverage,
                releaseYear = year,
                tmdbId = movie.id,
                isTv = false
            )
        }

        fun fromTvShow(tv: TvDto): PosterQuickMenuTarget {
            val year = tv.firstAirDate?.take(4)?.takeIf { it.isNotBlank() }
            return PosterQuickMenuTarget(
                title = tv.name,
                subtitle = listOfNotNull(year, "TV Series").joinToString(" • "),
                posterUrl = tv.fullPosterUrl,
                backdropUrl = tv.fullBackdropUrl ?: tv.fullPosterUrl,
                voteAverage = tv.voteAverage,
                releaseYear = year,
                tmdbId = tv.id,
                isTv = true
            )
        }

        fun fromHomeMedia(item: HomeMediaItem): PosterQuickMenuTarget {
            val year = item.releaseDate?.take(4)?.takeIf { it.isNotBlank() }
            val typeLabel = if (item.isTv) "TV Series" else "Movie"
            return PosterQuickMenuTarget(
                title = item.title,
                subtitle = listOfNotNull(year, typeLabel).joinToString(" • "),
                posterUrl = item.fullPosterUrl,
                backdropUrl = item.fullBackdropUrl ?: item.fullPosterUrl,
                voteAverage = item.voteAverage,
                releaseYear = year,
                tmdbId = item.id,
                isTv = item.isTv
            )
        }

        fun fromVegaPost(post: VegaPost): PosterQuickMenuTarget {
            val subtitle = listOfNotNull(
                post.tag?.takeIf { it.isNotBlank() },
                post.durationText?.takeIf { it.isNotBlank() }
            ).joinToString(" • ").ifBlank { "Stream Source" }
            return PosterQuickMenuTarget(
                title = post.title.ifBlank { post.durationText ?: "Title" },
                subtitle = subtitle,
                posterUrl = post.imageUrl.takeIf { it.isNotBlank() },
                backdropUrl = post.backdropUrl?.takeIf { it.isNotBlank() } ?: post.imageUrl.takeIf { it.isNotBlank() },
                vegaPost = post
            )
        }

        fun fromWatchProgress(item: WatchProgressItem): PosterQuickMenuTarget {
            val subtitle = if (item.isTv) {
                listOfNotNull(
                    "S${item.season}:E${item.episode}",
                    item.episodeTitle?.takeIf { it.isNotBlank() },
                    item.formattedRemainingTime
                ).joinToString(" • ")
            } else {
                listOfNotNull(
                    "Movie",
                    item.formattedRemainingTime
                ).joinToString(" • ")
            }
            return PosterQuickMenuTarget(
                title = item.title,
                subtitle = subtitle,
                posterUrl = item.posterUrl ?: item.backdropUrl,
                backdropUrl = item.backdropUrl ?: item.posterUrl,
                tmdbId = item.tmdbId,
                isTv = item.isTv,
                season = item.season,
                episode = item.episode,
                episodeTitle = item.episodeTitle,
                totalEpisodes = item.totalEpisodes,
                startPositionMs = item.lastPositionMs,
                formattedPosition = item.formattedPosition,
                progressFraction = item.progressFraction,
                remainingTimeLabel = item.formattedRemainingTime,
                watchProgressItem = item
            )
        }
    }
}

/**
 * Self-contained host that renders the blurred [PosterQuickMenuOverlay] and handles
 * Play Immediately, direct Download stream resolution + [DownloadDialog], View Details,
 * and Continue Watching removal across Home, Movies, TV Shows, and Category grids.
 */
@Composable
fun PosterQuickMenuHost(
    target: PosterQuickMenuTarget?,
    backdrop: LayerBackdrop?,
    onDismiss: () -> Unit,
    onViewDetails: (PosterQuickMenuTarget) -> Unit,
    onRemoveFromContinueWatching: ((WatchProgressItem) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showDownloadDialog by remember { mutableStateOf(false) }
    var downloadTitle by remember { mutableStateOf("") }
    var downloadDurationMs by remember { mutableStateOf(120L * 60_000L) }
    var downloadStreams by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var isLoadingDownloadStreams by remember { mutableStateOf(false) }

    fun launchPlayImmediately(item: PosterQuickMenuTarget) {
        val wp = item.watchProgressItem
        if (wp != null) {
            val pId = wp.providerId?.takeIf { it.isNotBlank() }
            val pStreamLink = wp.providerStreamLink?.takeIf { it.isNotBlank() }
            if (pId != null && pStreamLink != null) {
                PlayerActivity.launchProviderOnly(
                    context = context,
                    providerId = pId,
                    streamLink = pStreamLink,
                    streamType = wp.providerStreamType?.takeIf { it.isNotBlank() }
                        ?: if (wp.isTv) "series" else "movie",
                    title = if (wp.isTv) "${wp.title} - S${wp.season}E${wp.episode}" else wp.title,
                    cleanTitle = wp.title,
                    isTv = wp.isTv,
                    season = wp.season,
                    episode = wp.episode,
                    episodeTitle = wp.episodeTitle,
                    posterUrl = wp.posterUrl,
                    backdropUrl = wp.backdropUrl ?: wp.posterUrl,
                    tmdbId = wp.tmdbId,
                    postLink = wp.providerPostLink,
                    totalEpisodes = wp.totalEpisodes.coerceAtLeast(1),
                    startPositionMs = wp.lastPositionMs
                )
                return
            }
            if (wp.tmdbId > 0) {
                PlayerActivity.launch(
                    context = context,
                    tmdbId = wp.tmdbId,
                    title = wp.title,
                    isTv = wp.isTv,
                    season = wp.season,
                    episode = wp.episode,
                    startPositionMs = wp.lastPositionMs,
                    posterUrl = wp.posterUrl,
                    backdropUrl = wp.backdropUrl,
                    episodeTitle = wp.episodeTitle
                )
                return
            }
        }

        val post = item.vegaPost
        if (post != null) {
            ZenithToastManager.show(context, "Loading ${item.title}...")
            scope.launch {
                val meta = withContext(Dispatchers.IO) {
                    runCatching { VegaProviderRepository.getMeta(post.providerId, post.link) }.getOrNull()
                }
                val firstGroup = meta?.linkList?.firstOrNull()
                val firstDirect = firstGroup?.directLinks?.firstOrNull()
                val firstEpLink = firstGroup?.episodesLink?.takeIf { it.isNotBlank() }
                val episodes = if (firstEpLink != null) {
                    withContext(Dispatchers.IO) {
                        runCatching { VegaProviderRepository.getEpisodes(post.providerId, firstEpLink) }
                            .getOrDefault(emptyList())
                    }
                } else {
                    emptyList()
                }
                val firstEp = episodes.firstOrNull()
                val streamLink = firstEp?.link ?: firstDirect?.link
                if (streamLink.isNullOrBlank()) {
                    onViewDetails(item)
                    return@launch
                }
                val streamType = if (firstEp != null) "series" else (firstDirect?.type ?: "movie")
                PlayerActivity.launchProviderOnly(
                    context = context,
                    providerId = post.providerId,
                    streamLink = streamLink,
                    streamType = streamType,
                    title = if (firstEp != null) "${item.title} - ${firstEp.title}" else item.title,
                    cleanTitle = meta?.title?.ifBlank { item.title } ?: item.title,
                    isTv = meta?.isTv == true || firstEp != null,
                    season = 1,
                    episode = 1,
                    episodeTitle = firstEp?.title,
                    posterUrl = meta?.posterUrl?.ifBlank { item.posterUrl } ?: item.posterUrl,
                    backdropUrl = meta?.backdropUrl?.ifBlank { item.backdropUrl } ?: item.backdropUrl,
                    tmdbId = meta?.tmdbId ?: -1,
                    postLink = meta?.link?.ifBlank { post.link } ?: post.link,
                    totalEpisodes = episodes.size.coerceAtLeast(1)
                )
            }
            return
        }

        if (item.tmdbId > 0) {
            PlayerActivity.launch(
                context = context,
                tmdbId = item.tmdbId,
                title = item.title,
                isTv = item.isTv,
                season = item.season,
                episode = item.episode,
                startPositionMs = 0L,
                posterUrl = item.posterUrl,
                backdropUrl = item.backdropUrl,
                releaseYear = item.releaseYear,
                cleanTitle = item.title
            )
        }
    }

    fun startQuickDownload(item: PosterQuickMenuTarget) {
        downloadTitle = if (item.isTv) "${item.title} (S${item.season}:E${item.episode})" else item.title
        downloadDurationMs = if (item.isTv) 45L * 60_000L else 120L * 60_000L

        val wp = item.watchProgressItem
        val pId = wp?.providerId?.takeIf { it.isNotBlank() } ?: item.vegaPost?.providerId
        val wpStreamLink = wp?.providerStreamLink?.takeIf { it.isNotBlank() }
        val postLink = item.vegaPost?.link ?: wp?.providerPostLink

        if (pId != null && (wpStreamLink != null || !postLink.isNullOrBlank())) {
            val directCached = wpStreamLink?.let {
                StreamCacheManager.getProviderStreams(pId, it)?.filter { s -> s.url.startsWith("http", ignoreCase = true) }
            }.orEmpty()
            downloadStreams = directCached
            showDownloadDialog = true
            if (directCached.isNotEmpty()) {
                isLoadingDownloadStreams = false
                return
            }
            isLoadingDownloadStreams = true
            scope.launch {
                val resolved = withContext(Dispatchers.IO) {
                    runCatching {
                        val targetLink: String
                        val targetType: String
                        if (wpStreamLink != null) {
                            targetLink = wpStreamLink
                            targetType = wp?.providerStreamType?.ifBlank { if (item.isTv) "series" else "movie" } ?: "movie"
                        } else {
                            val meta = VegaProviderRepository.getMeta(pId, postLink.orEmpty())
                            val firstGroup = meta?.linkList?.firstOrNull()
                            val epLink = firstGroup?.episodesLink?.takeIf { it.isNotBlank() }
                            val eps = if (epLink != null) VegaProviderRepository.getEpisodes(pId, epLink) else emptyList()
                            val firstEp = eps.firstOrNull()
                            val firstDl = firstGroup?.directLinks?.firstOrNull()
                            targetLink = firstEp?.link ?: firstDl?.link.orEmpty()
                            targetType = if (firstEp != null) "series" else (firstDl?.type ?: "movie")
                        }
                        if (targetLink.isBlank()) {
                            emptyList()
                        } else {
                            VegaProviderRepository.getStreams(
                                providerId = pId,
                                link = targetLink,
                                type = targetType,
                                fallbackTitle = item.title
                            ).filter { s -> s.url.startsWith("http", ignoreCase = true) }.also { streams ->
                                if (streams.isNotEmpty()) {
                                    StreamCacheManager.putProviderStreams(pId, targetLink, streams)
                                }
                            }
                        }
                    }.getOrDefault(emptyList())
                }
                downloadStreams = resolved
                isLoadingDownloadStreams = false
            }
            return
        }

        if (item.tmdbId > 0) {
            val cached = StreamCacheManager.get(item.tmdbId, item.isTv, item.season, item.episode)
                ?.filter { it.url.startsWith("http", ignoreCase = true) }
                .orEmpty()
            downloadStreams = cached
            showDownloadDialog = true
            if (cached.isNotEmpty()) {
                isLoadingDownloadStreams = false
                return
            }
            isLoadingDownloadStreams = true
            scope.launch {
                val prefAudio = PlaybackServerPreferenceManager.getInstance(context).getPreferredAudioLanguage()
                val collected = mutableListOf<StreamItem>()
                val lock = Any()
                withContext(Dispatchers.IO) {
                    runCatching {
                        MultiProviderResolver.resolveAllStreams(
                            tmdbId = item.tmdbId,
                            initialTitle = item.title,
                            isTv = item.isTv,
                            season = item.season,
                            episode = item.episode,
                            releaseYear = item.releaseYear,
                            preferredAudio = prefAudio,
                            allowWafPrompt = false,
                            onFirstStream = { first ->
                                if (first.url.startsWith("http", ignoreCase = true)) {
                                    synchronized(lock) {
                                        if (collected.none { it.url == first.url }) collected.add(first)
                                        downloadStreams = collected.toList()
                                    }
                                }
                            },
                            onStreamsUpdated = { updated ->
                                synchronized(lock) {
                                    for (s in updated) {
                                        if (s.url.startsWith("http", ignoreCase = true) && collected.none { it.url == s.url }) {
                                            collected.add(s)
                                        }
                                    }
                                    downloadStreams = collected.toList()
                                }
                            }
                        )
                    }
                }
                if (collected.isNotEmpty()) {
                    StreamCacheManager.put(item.tmdbId, item.isTv, item.season, item.episode, collected.toList())
                }
                isLoadingDownloadStreams = false
            }
        }
    }

    if (target != null) {
        PosterQuickMenuOverlay(
            target = target,
            backdrop = backdrop,
            onDismiss = onDismiss,
            onPlayImmediately = {
                onDismiss()
                launchPlayImmediately(it)
            },
            onDownload = {
                onDismiss()
                startQuickDownload(it)
            },
            onViewDetails = {
                onDismiss()
                onViewDetails(it)
            },
            onRemoveFromContinueWatching = target.watchProgressItem?.let { wp ->
                {
                    onDismiss()
                    if (onRemoveFromContinueWatching != null) {
                        onRemoveFromContinueWatching(wp)
                    } else {
                        WatchProgressRepository.getInstance(context).clearProgressItem(wp)
                    }
                    ZenithToastManager.show(context, "Removed \"${target.title}\" from Continue Watching")
                }
            }
        )
    }

    if (showDownloadDialog) {
        DownloadDialog(
            movieTitle = downloadTitle,
            stream = downloadStreams.firstOrNull(),
            durationMs = downloadDurationMs,
            allStreams = downloadStreams,
            isLoading = isLoadingDownloadStreams && downloadStreams.isEmpty(),
            backdrop = backdrop,
            onDismiss = { showDownloadDialog = false }
        )
    }
}

/**
 * Blurred Liquid Glass Long-Press Poster Quick Menu overlay spotlighting the pressed poster card
 * above a frosted modal action sheet.
 */
@Composable
fun PosterQuickMenuOverlay(
    target: PosterQuickMenuTarget,
    backdrop: LayerBackdrop?,
    onDismiss: () -> Unit,
    onPlayImmediately: (PosterQuickMenuTarget) -> Unit,
    onDownload: (PosterQuickMenuTarget) -> Unit,
    onViewDetails: (PosterQuickMenuTarget) -> Unit,
    onRemoveFromContinueWatching: (() -> Unit)? = null
) {
    if (backdrop != null) {
        BackHandler(enabled = true, onBack = onDismiss)
        PosterQuickMenuScene(
            target = target,
            outerBackdrop = backdrop,
            onDismiss = onDismiss,
            onPlayImmediately = onPlayImmediately,
            onDownload = onDownload,
            onViewDetails = onViewDetails,
            onRemoveFromContinueWatching = onRemoveFromContinueWatching
        )
    } else {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            LiquidGlassDarkCanvas(
                color = ZenithTheme.colors.background,
                modifier = Modifier.fillMaxSize()
            ) { fallbackBackdrop ->
                PosterQuickMenuScene(
                    target = target,
                    outerBackdrop = fallbackBackdrop,
                    onDismiss = onDismiss,
                    onPlayImmediately = onPlayImmediately,
                    onDownload = onDownload,
                    onViewDetails = onViewDetails,
                    onRemoveFromContinueWatching = onRemoveFromContinueWatching
                )
            }
        }
    }
}

@Composable
private fun PosterQuickMenuScene(
    target: PosterQuickMenuTarget,
    outerBackdrop: LayerBackdrop,
    onDismiss: () -> Unit,
    onPlayImmediately: (PosterQuickMenuTarget) -> Unit,
    onDownload: (PosterQuickMenuTarget) -> Unit,
    onViewDetails: (PosterQuickMenuTarget) -> Unit,
    onRemoveFromContinueWatching: (() -> Unit)?
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFFB4B6C8) else zenithColors.textSecondary

    val enterAlpha = remember { Animatable(0f) }
    val enterScale = remember { Animatable(0.90f) }
    LaunchedEffect(Unit) {
        launch {
            enterAlpha.animateTo(1f, animationSpec = tween(durationMillis = 200))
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
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(
                if (isDark) {
                    Color.Black.copy(alpha = 0.56f * enterAlpha.value)
                } else {
                    zenithColors.dialogScrim.copy(alpha = 0.38f * enterAlpha.value)
                }
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .statusBarsPadding()
            .padding(
                start = 18.dp,
                end = 18.dp,
                top = 14.dp,
                bottom = floatingBottomBarClearance() * 0.68f
            )
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .widthIn(max = 390.dp)
                .fillMaxWidth(0.94f)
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
        ) {
            // 1. Lifted Spotlight Poster Card
            val posterShape = RoundedCornerShape(16.dp)
            Box(
                modifier = Modifier
                    .width(126.dp)
                    .aspectRatio(2f / 3f)
                    .shadow(
                        elevation = 22.dp,
                        shape = posterShape,
                        ambientColor = Color.Black.copy(alpha = if (isDark) 0.72f else 0.30f),
                        spotColor = Color.Black.copy(alpha = if (isDark) 0.72f else 0.30f)
                    )
                    .clip(posterShape)
                    .background(zenithColors.surface)
                    .border(1.2.dp, Color.White.copy(alpha = if (isDark) 0.32f else 0.85f), posterShape)
            ) {
                AsyncImage(
                    model = target.posterUrl ?: target.backdropUrl,
                    contentDescription = target.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (target.voteAverage > 0) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.75f),
                        shape = RoundedCornerShape(bottomEnd = 8.dp),
                        modifier = Modifier.align(Alignment.TopStart)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = null,
                                tint = Color(0xFFFFD700),
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = String.format("%.1f", target.voteAverage),
                                color = Color.White,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 2. Floating Frosted Liquid Glass Quick Menu Sheet
            val sheetShape = RoundedCornerShape(24.dp)
            val sheetBackdrop = rememberLayerBackdrop()
            Box(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .layerBackdrop(sheetBackdrop)
                        .liquidGlassSurface(
                            backdrop = outerBackdrop,
                            shape = sheetShape,
                            blurRadius = 24.dp,
                            refractionHeight = 14.dp,
                            refractionAmount = 28.dp,
                            surfaceTint = zenithColors.glassModalTint,
                            fallbackTint = zenithColors.glassModalFallbackTint,
                            highlightAlpha = 0.70f,
                            shadowRadius = 26.dp,
                            shadowAlpha = 0.56f,
                            innerShadowColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.55f)
                        )
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    // Sheet Header: Title, Subtitle, Close Button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = target.title,
                                color = modalTextPrimary,
                                fontSize = 17.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = target.subtitle,
                                    color = modalTextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (isDark) Color.White.copy(alpha = 0.12f) else zenithColors.surfaceVariant,
                                    border = BorderStroke(
                                        width = 0.7.dp,
                                        color = if (isDark) Color.White.copy(alpha = 0.22f) else zenithColors.cardBorder
                                    )
                                ) {
                                    Text(
                                        text = if (target.isTv) "SERIES" else "HD",
                                        color = modalTextPrimary,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        LiquidGlassIconButton(
                            icon = Icons.Default.Close,
                            contentDescription = "Close",
                            backdrop = sheetBackdrop,
                            onClick = {
                                ZenithHaptics.click(context)
                                onDismiss()
                            },
                            size = 32.dp,
                            iconSize = 17.dp,
                            tint = modalTextPrimary,
                            surfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else zenithColors.glassSurfaceTint,
                            fallbackTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.88f) else zenithColors.glassFallbackTint
                        )
                    }

                    if (target.isContinueWatching && target.progressFraction > 0f) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(zenithColors.divider)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(target.progressFraction)
                                    .fillMaxHeight()
                                    .background(zenithColors.accent)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Action 1: Play Immediately (Primary Accent Pill)
                    val playLabel = if (target.startPositionMs > 5_000L && !target.formattedPosition.isNullOrBlank()) {
                        "Resume (${target.formattedPosition})"
                    } else {
                        "Play Immediately"
                    }
                    LiquidGlassPillButton(
                        backdrop = sheetBackdrop,
                        onClick = {
                            ZenithHaptics.click(context)
                            onPlayImmediately(target)
                        },
                        isPrimaryGlass = true,
                        surfaceTint = zenithColors.accent.copy(alpha = 0.94f),
                        fallbackTint = zenithColors.accent,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Start,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = TablerIcons.PlayerPlay,
                                contentDescription = playLabel,
                                tint = zenithColors.onAccent,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = playLabel,
                                color = zenithColors.onAccent,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Action 2: Download
                    QuickMenuGlassActionRow(
                        icon = Icons.Default.Download,
                        label = "Download",
                        backdrop = sheetBackdrop,
                        onClick = {
                            ZenithHaptics.click(context)
                            onDownload(target)
                        }
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Action 3: View Details
                    QuickMenuGlassActionRow(
                        icon = TablerIcons.InfoCircle,
                        label = "View Details",
                        backdrop = sheetBackdrop,
                        onClick = {
                            ZenithHaptics.click(context)
                            onViewDetails(target)
                        }
                    )

                    // Action 4: Remove from Continue Watching (when invoked on Continue Watching card)
                    if (onRemoveFromContinueWatching != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        val dangerText = if (isDark) Color(0xFFFF8A8A) else Color(0xFFDC2626)
                        val dangerBg = if (isDark) {
                            Color(0xFF3E1820).copy(alpha = 0.48f)
                        } else {
                            Color(0xFFFEE2E2).copy(alpha = 0.78f)
                        }
                        val dangerBorder = dangerText.copy(alpha = if (isDark) 0.42f else 0.35f)
                        LiquidGlassCardItem(
                            backdrop = sheetBackdrop,
                            shape = RoundedCornerShape(14.dp),
                            defaultTint = dangerBg,
                            defaultBorderColor = dangerBorder,
                            onClick = {
                                ZenithHaptics.heavyClick(context)
                                onRemoveFromContinueWatching()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 11.dp)
                            ) {
                                Icon(
                                    imageVector = TablerIcons.Trash,
                                    contentDescription = "Remove from Continue Watching",
                                    tint = dangerText,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Remove from Continue Watching",
                                    color = dangerText,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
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
private fun QuickMenuGlassActionRow(
    icon: ImageVector,
    label: String,
    backdrop: Backdrop,
    onClick: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
    val textColor = if (zenithColors.isDark) Color.White else zenithColors.textPrimary
    LiquidGlassCardItem(
        backdrop = backdrop,
        shape = RoundedCornerShape(14.dp),
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = textColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = label,
                color = textColor,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
