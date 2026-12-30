package com.oam.zenithmovies.ui.screens.details

import com.oam.zenithmovies.ui.common.ZenithToastManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.provider.StreamCacheManager
import com.oam.zenithmovies.data.provider.vega.VegaEpisode
import com.oam.zenithmovies.data.provider.vega.VegaLinkGroup
import com.oam.zenithmovies.data.provider.vega.VegaMetaInfo
import com.oam.zenithmovies.data.provider.vega.VegaProviderRepository
import com.oam.zenithmovies.data.repository.AmbientBackdropPreferenceManager
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.data.api.TmdbApiService
import com.oam.zenithmovies.data.api.TmdbImagesDto
import com.oam.zenithmovies.data.api.selectDetailsPosterUrls
import com.oam.zenithmovies.ui.common.AmbientPosterBackdropContainer
import com.oam.zenithmovies.ui.common.DetailsPosterSlideshow
import com.oam.zenithmovies.ui.common.DetailsScreenSkeleton
import com.oam.zenithmovies.ui.common.HeroBottomAmbientScrim
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
import com.oam.zenithmovies.ui.common.OfficialMovieLogoTitle
import com.oam.zenithmovies.ui.common.detailsPosterScrollEffect
import com.oam.zenithmovies.ui.common.heroAmbientEdgeFade
import com.oam.zenithmovies.ui.screens.player.DownloadDialog
import com.oam.zenithmovies.ui.screens.player.InlineActionButtonsVisibility
import com.oam.zenithmovies.ui.screens.player.InlineHeroTransitionBox
import com.oam.zenithmovies.ui.screens.player.InlinePlayerDetailsScaffold
import com.oam.zenithmovies.ui.screens.player.InlinePlayerSpec
import com.oam.zenithmovies.ui.screens.player.InlinePortraitStatusBarSpacer
import com.oam.zenithmovies.ui.screens.player.PlayerActivity
import com.oam.zenithmovies.ui.screens.player.inlineHeroFrameModifier
import com.oam.zenithmovies.ui.screens.player.rememberInlineHeroHeight
import com.oam.zenithmovies.ui.theme.ZenithTheme
import compose.icons.TablerIcons
import compose.icons.tablericons.ArrowLeft
import compose.icons.tablericons.Download
import compose.icons.tablericons.PlayerPlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun ProviderDetailsScreen(
    providerId: String,
    postLink: String,
    initialTitle: String,
    initialPosterUrl: String,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val ambientPrefManager = remember(context) { AmbientBackdropPreferenceManager.getInstance(context) }
    val ambientConfig by ambientPrefManager.configFlow.collectAsState()
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val heroBackdrop = rememberLayerBackdrop()
    val providerDisplayName = remember(providerId) {
        CatalogProviderManager.getProviderInfo(providerId)?.displayName ?: providerId
    }

    val initialCachedMeta = remember(providerId, postLink) {
        VegaProviderRepository.getCachedMeta(providerId, postLink)
    }
    var metaInfo by remember(providerId, postLink) { mutableStateOf(initialCachedMeta) }
    var isLoading by remember(providerId, postLink) { mutableStateOf(initialCachedMeta == null) }
    var errorMessage by remember(providerId, postLink) { mutableStateOf<String?>(null) }

    var selectedGroupIndex by remember(providerId, postLink) { mutableIntStateOf(0) }
    var episodes by remember(providerId, postLink) { mutableStateOf<List<VegaEpisode>>(emptyList()) }
    var isLoadingEpisodes by remember(providerId, postLink) { mutableStateOf(false) }

    var showDownloadDialog by remember(providerId, postLink) { mutableStateOf(false) }
    var showWatchTogetherCreateDialog by remember(providerId, postLink) { mutableStateOf(false) }
    val moreMenuState = com.oam.zenithmovies.ui.common.rememberDetailsMoreMenuState(providerId, postLink)
    var downloadTargetTitle by remember(providerId, postLink) { mutableStateOf("") }
    var downloadTargetDurationMs by remember(providerId, postLink) { mutableStateOf(120L * 60_000L) }
    var downloadStreams by remember(providerId, postLink) { mutableStateOf<List<StreamItem>>(emptyList()) }
    var isLoadingDownloadStreams by remember(providerId, postLink) { mutableStateOf(false) }

    fun loadMeta() {
        val cached = VegaProviderRepository.getCachedMeta(providerId, postLink)
        if (cached != null) {
            metaInfo = cached
            isLoading = false
            errorMessage = null
            if (cached.tmdbId == null || cached.logoUrl.isBlank()) {
                scope.launch {
                    val upgraded = runCatching {
                        VegaProviderRepository.enrichMetaArtwork(providerId, cached)
                    }.getOrNull()
                    if (upgraded != null && metaInfo?.link == upgraded.link) {
                        metaInfo = upgraded
                    }
                }
            }
            return
        }
        isLoading = true
        errorMessage = null
        scope.launch {
            val liveDeferred = async(Dispatchers.IO) {
                runCatching {
                    VegaProviderRepository.getMetaFast(providerId, postLink)
                }.getOrNull()
            }

            // Never freeze Details for 30-35s waiting on upstream session verification;
            // show rich TMDB/card fallback details immediately if live provider fetch exceeds 1.5s.
            val fastLive = withTimeoutOrNull(1_500L) { liveDeferred.await() }
            if (fastLive != null) {
                metaInfo = fastLive
                selectedGroupIndex = 0
                isLoading = false
                if (fastLive.tmdbId == null || fastLive.logoUrl.isBlank()) {
                    val upgraded = runCatching {
                        VegaProviderRepository.enrichMetaArtwork(providerId, fastLive)
                    }.getOrNull()
                    if (upgraded != null && metaInfo?.link == upgraded.link) {
                        metaInfo = upgraded
                    }
                }
                return@launch
            }

            val fallback = runCatching {
                VegaProviderRepository.getTmdbFallbackMeta(
                    providerId = providerId,
                    link = postLink,
                    titleHint = initialTitle,
                    posterHint = initialPosterUrl
                )
            }.getOrNull()
            if (fallback != null) {
                metaInfo = fallback
                selectedGroupIndex = 0
                isLoading = false
            }

            val eventualLive = liveDeferred.await()
            if (eventualLive != null) {
                val mergedLive = eventualLive.let { live ->
                    val currentFb = fallback
                    if (currentFb != null) {
                        live.copy(
                            posterUrl = currentFb.posterUrl.ifBlank { live.posterUrl },
                            backdropUrl = currentFb.backdropUrl.ifBlank { live.backdropUrl },
                            logoUrl = currentFb.logoUrl.ifBlank { live.logoUrl },
                            tmdbId = live.tmdbId ?: currentFb.tmdbId
                        )
                    } else {
                        live
                    }
                }
                metaInfo = mergedLive
                selectedGroupIndex = 0
                isLoading = false
                if (mergedLive.tmdbId == null || mergedLive.logoUrl.isBlank()) {
                    val upgraded = runCatching {
                        VegaProviderRepository.enrichMetaArtwork(providerId, mergedLive)
                    }.getOrNull()
                    if (upgraded != null && metaInfo?.link == upgraded.link) {
                        metaInfo = upgraded
                    }
                }
            } else {
                if (metaInfo == null) {
                    errorMessage = "Failed to load details from $providerDisplayName"
                }
                isLoading = false
            }
        }
    }

    LaunchedEffect(providerId, postLink) {
        loadMeta()
    }

    val linkGroups = metaInfo?.linkList.orEmpty()
    val activeGroup: VegaLinkGroup? = linkGroups.getOrNull(selectedGroupIndex)

    LaunchedEffect(providerId, activeGroup?.episodesLink) {
        val epLink = activeGroup?.episodesLink.orEmpty()
        if (epLink.isBlank()) {
            episodes = emptyList()
            isLoadingEpisodes = false
            return@LaunchedEffect
        }
        isLoadingEpisodes = true
        episodes = runCatching {
            VegaProviderRepository.getEpisodes(providerId, epLink)
        }.getOrDefault(emptyList())
        isLoadingEpisodes = false
    }

    // Silent background pre-warming of primary link / episode 1 for instant Play startup
    LaunchedEffect(providerId, metaInfo, activeGroup, episodes) {
        val perfMode = com.oam.zenithmovies.data.repository.AppearancePreferencesManager
            .getInstance(context).currentConfig.performanceModeEnabled
        if (perfMode) return@LaunchedEffect
        val targetLink = episodes.firstOrNull()?.link
            ?: activeGroup?.directLinks?.firstOrNull()?.link
            ?: return@LaunchedEffect
        val targetType = if (episodes.isNotEmpty()) "series" else (activeGroup?.directLinks?.firstOrNull()?.type ?: "movie")
        if (com.oam.zenithmovies.data.provider.StreamCacheManager.getProviderStreams(providerId, targetLink) != null) {
            return@LaunchedEffect
        }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val streams = VegaProviderRepository.getStreams(
                    providerId = providerId,
                    link = targetLink,
                    type = targetType,
                    fallbackTitle = metaInfo?.title ?: initialTitle
                ).filter { it.url.startsWith("http", ignoreCase = true) }
                if (streams.isNotEmpty()) {
                    com.oam.zenithmovies.data.provider.StreamCacheManager.putProviderStreams(providerId, targetLink, streams)
                    com.oam.zenithmovies.streaming.engine.StreamFastArbiter.preWarmCandidates(streams, maxProbes = 3)
                }
            }
        }
    }

    var inlinePlayerSpec by remember(providerId, postLink) { mutableStateOf<InlinePlayerSpec?>(null) }
    var isInlineFullscreen by remember(providerId, postLink) { mutableStateOf(false) }
    var inlineRequestSeq by remember(providerId, postLink) { mutableLongStateOf(0L) }

    fun launchPlayback(
        streamLink: String,
        streamType: String,
        displayTitle: String,
        season: Int = 1,
        episode: Int = 1,
        epTitle: String? = null,
        totalEps: Int = episodes.size.coerceAtLeast(1)
    ) {
        if (streamLink.isBlank()) {
            ZenithToastManager.show(context, "No stream link available")
            return
        }
        val info = metaInfo
        com.oam.zenithmovies.ai.OnDeviceRecommendationEngine.getInstance(context).recordInteraction(
            tmdbId = info?.tmdbId ?: -1,
            title = info?.title?.takeIf { it.isNotBlank() } ?: initialTitle,
            isTv = info?.isTv == true || streamType.equals("series", ignoreCase = true),
            overview = info?.synopsis,
            isWatchAnchored = true,
            weightIncrement = 1.25
        )
        val cachedPool = StreamCacheManager.getProviderStreams(providerId, streamLink)
            ?.filter { it.url.startsWith("http", ignoreCase = true) }
            .orEmpty()
        inlineRequestSeq += 1L
        isInlineFullscreen = false
        inlinePlayerSpec = InlinePlayerSpec(
            tmdbId = info?.tmdbId ?: -1,
            title = displayTitle,
            cleanTitle = info?.title?.takeIf { it.isNotBlank() } ?: initialTitle,
            isTv = info?.isTv == true || streamType.equals("series", ignoreCase = true),
            season = season,
            episode = episode,
            episodeTitle = epTitle,
            totalEpisodes = totalEps.coerceAtLeast(1),
            startPositionMs = 0L,
            posterUrl = info?.posterUrl?.ifBlank { initialPosterUrl } ?: initialPosterUrl,
            backdropUrl = info?.backdropUrl?.ifBlank { info.posterUrl } ?: initialPosterUrl,
            initialStream = cachedPool.firstOrNull(),
            initialStreamsPool = cachedPool,
            lockedProviderId = providerId,
            providerPostLink = info?.link?.ifBlank { postLink } ?: postLink,
            vegaStreamLink = streamLink,
            vegaStreamType = streamType,
            requestKey = inlineRequestSeq
        )
        scope.launch {
            scrollState.animateScrollTo(0)
        }
    }

    fun openDownloadModal(
        streamLink: String,
        streamType: String,
        displayTitle: String,
        durationMinutes: Int
    ) {
        if (streamLink.isBlank()) {
            ZenithToastManager.show(context, "No stream available to download yet")
            return
        }
        downloadTargetTitle = displayTitle
        downloadTargetDurationMs = durationMinutes.coerceAtLeast(1).toLong() * 60_000L
        val cached = StreamCacheManager.getProviderStreams(providerId, streamLink)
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
            val resolved = withContext(Dispatchers.IO) {
                runCatching {
                    VegaProviderRepository.getStreams(
                        providerId = providerId,
                        link = streamLink,
                        type = streamType,
                        fallbackTitle = metaInfo?.title ?: initialTitle
                    ).filter { it.url.startsWith("http", ignoreCase = true) }
                }.getOrDefault(emptyList())
            }
            if (resolved.isNotEmpty()) {
                StreamCacheManager.putProviderStreams(providerId, streamLink, resolved)
            }
            downloadStreams = resolved
            isLoadingDownloadStreams = false
        }
    }

    if (isLoading && metaInfo == null) {
        DetailsScreenSkeleton()
        return
    }

    val info = metaInfo
    val resolvedTitle = info?.title?.ifBlank { initialTitle } ?: initialTitle
    val resolvedPoster = info?.posterUrl?.ifBlank { initialPosterUrl } ?: initialPosterUrl
    val resolvedBackdrop = info?.backdropUrl?.ifBlank { resolvedPoster } ?: resolvedPoster
    val tmdbIdForGallery = info?.tmdbId
    val isTvForGallery = info?.isTv == true || info?.linkList?.any { !it.episodesLink.isNullOrBlank() } == true
    var tmdbGalleryImages by remember(tmdbIdForGallery, isTvForGallery) { mutableStateOf<TmdbImagesDto?>(null) }

    LaunchedEffect(tmdbIdForGallery, isTvForGallery) {
        val tid = tmdbIdForGallery ?: return@LaunchedEffect
        if (tid <= 0) return@LaunchedEffect
        tmdbGalleryImages = withContext(Dispatchers.IO) {
            runCatching {
                if (isTvForGallery) TmdbApiService.instance.getTvImages(tid)
                else TmdbApiService.instance.getMovieImages(tid)
            }.getOrNull()
        }
    }

    val providerGalleryUrls = remember(resolvedPoster, resolvedBackdrop, tmdbGalleryImages) {
        val selected = selectDetailsPosterUrls(
            primaryPosterPath = resolvedPoster.takeIf { it.isNotBlank() },
            fallbackBackdropPath = resolvedBackdrop.takeIf { it.isNotBlank() },
            images = tmdbGalleryImages
        )
        if (selected.size > 1) {
            selected
        } else {
            listOfNotNull(resolvedBackdrop.takeIf { it.isNotBlank() } ?: resolvedPoster.takeIf { it.isNotBlank() })
        }
    }
    var activeHeroImage by remember(providerGalleryUrls) {
        mutableStateOf(providerGalleryUrls.firstOrNull() ?: resolvedBackdrop.takeIf { it.isNotBlank() } ?: resolvedPoster.takeIf { it.isNotBlank() })
    }

    val providerModalBackdrop = rememberLayerBackdrop()
    InlinePlayerDetailsScaffold(
        inlineSpec = inlinePlayerSpec,
        isFullscreenLandscape = isInlineFullscreen,
        isDarkDetails = zenithColors.isDark,
        onToggleFullscreen = { isInlineFullscreen = !isInlineFullscreen },
        onClosePlayer = {
            isInlineFullscreen = false
            inlinePlayerSpec = null
        }
    ) { heroPlayerSlot ->
        AmbientPosterBackdropContainer(
            imageUrl = activeHeroImage,
            config = ambientConfig,
            heroHeight = 430.dp,
            scrollOffsetPx = { scrollState.value },
            ambientVisible = inlinePlayerSpec == null,
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(providerModalBackdrop)
        ) { screenBackdrop ->
        if (info == null && !errorMessage.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = errorMessage ?: "Failed to load content",
                    color = zenithColors.textSecondary,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = { loadMeta() },
                    colors = ButtonDefaults.buttonColors(containerColor = zenithColors.accent)
                ) {
                    Icon(imageVector = Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Retry", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding()
                    .padding(bottom = 48.dp)
            ) {
                val isDarkDetails = zenithColors.isDark
                val providerCardShape = RoundedCornerShape(26.dp)
                val activeInlineSpec = inlinePlayerSpec
                val providerHeroHeight = rememberInlineHeroHeight(
                    isInlineActive = activeInlineSpec != null,
                    isDarkDetails = isDarkDetails,
                    posterHeightDark = 430.dp,
                    posterHeightLight = 400.dp
                )
                InlinePortraitStatusBarSpacer(
                    isInlineActive = activeInlineSpec != null,
                    isDarkDetails = isDarkDetails
                )
                // Hero Artwork Section — Morphs smoothly into Inline Portrait Player on Play
                Box(
                    modifier = inlineHeroFrameModifier(
                        heroHeight = providerHeroHeight,
                        isInlineActive = activeInlineSpec != null,
                        isDarkDetails = isDarkDetails,
                        cardShape = providerCardShape
                    ).layerBackdrop(heroBackdrop)
                ) {
                    InlineHeroTransitionBox(
                        inlineSpec = activeInlineSpec,
                        heroPlayerSlot = heroPlayerSlot,
                        modifier = Modifier.fillMaxSize()
                    ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                DetailsPosterSlideshow(
                                    posterUrls = providerGalleryUrls,
                                    contentDescription = resolvedTitle,
                                    scrollState = scrollState,
                                    heroHeight = if (isDarkDetails) 430.dp else 400.dp,
                                    ambientEnabled = ambientConfig.enabled,
                                    performanceMode = zenithColors.performanceMode,
                                    onActivePosterChanged = { nextUrl ->
                                        if (!nextUrl.isNullOrBlank()) {
                                            activeHeroImage = nextUrl
                                        }
                                    }
                                )
                                if (isDarkDetails) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(120.dp)
                                            .background(
                                                Brush.verticalGradient(
                                                    colors = listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)
                                                )
                                            )
                                    )
                                }
                                HeroBottomAmbientScrim(
                                    ambientEnabled = ambientConfig.enabled,
                                    containedCardScrim = !isDarkDetails
                                )

                                Column(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 16.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = zenithColors.accent.copy(alpha = if (isDarkDetails) 0.22f else 0.88f),
                                        border = BorderStroke(1.dp, zenithColors.accent.copy(alpha = if (isDarkDetails) 0.55f else 1f))
                                    ) {
                                        Text(
                                            text = providerDisplayName,
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(8.dp))

                                    OfficialMovieLogoTitle(
                                        title = resolvedTitle,
                                        logoUrl = info?.logoUrl?.takeIf { it.isNotBlank() },
                                        maxLogoHeight = 76.dp,
                                        maxLogoWidth = 260.dp
                                    )

                                    Spacer(modifier = Modifier.height(8.dp))

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (!info?.rating.isNullOrBlank()) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.Default.Star,
                                                    contentDescription = null,
                                                    tint = Color(0xFFFFD700),
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Text(
                                                    text = info?.rating.orEmpty(),
                                                    color = Color.White,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                        if (info?.tags?.isNotEmpty() == true) {
                                            Text(
                                                text = info.tags.take(3).joinToString(" • "),
                                                color = Color(0xFFD8D8E4),
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                    }
                }
                if (!isDarkDetails) {
                    Spacer(modifier = Modifier.height(14.dp))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                ) {
                    // Primary Play Button
                    val primaryDirect = activeGroup?.directLinks?.firstOrNull()
                    val firstEp = episodes.firstOrNull()
                    val canPlayPrimary = firstEp != null || primaryDirect != null

                    InlineActionButtonsVisibility(visible = activeInlineSpec == null && canPlayPrimary) {
                        LiquidGlassPillButton(
                            backdrop = screenBackdrop,
                            onClick = {
                                ZenithHaptics.click(context)
                                if (firstEp != null) {
                                    val seasonNum = com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper
                                        .extractSeasonNumber(activeGroup?.title.orEmpty(), selectedGroupIndex)
                                    val epNum = com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper
                                        .extractEpisodeNumber(firstEp, 1)
                                    launchPlayback(
                                        streamLink = firstEp.link,
                                        streamType = "series",
                                        displayTitle = "$resolvedTitle - ${firstEp.title}",
                                        season = seasonNum,
                                        episode = epNum,
                                        epTitle = firstEp.title,
                                        totalEps = episodes.size
                                    )
                                } else if (primaryDirect != null) {
                                    launchPlayback(
                                        streamLink = primaryDirect.link,
                                        streamType = primaryDirect.type,
                                        displayTitle = resolvedTitle
                                    )
                                }
                            },
                            isPrimaryGlass = true,
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Icon(
                                imageVector = TablerIcons.PlayerPlay,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (firstEp != null) "Play ${firstEp.title}" else "Play Now",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    // Synopsis
                    if (!info?.synopsis.isNullOrBlank()) {
                        Text(
                            text = info?.synopsis.orEmpty(),
                            color = zenithColors.textPrimary.copy(alpha = 0.88f),
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    // Cast
                    if (info?.cast?.isNotEmpty() == true) {
                        Text(
                            text = "Cast",
                            color = zenithColors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(info.cast.take(12)) { _, member ->
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = zenithColors.surface,
                                    border = BorderStroke(1.dp, zenithColors.cardBorder)
                                ) {
                                    Text(
                                        text = member,
                                        color = zenithColors.textPrimary,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(18.dp))
                    }

                    // Group / Season Selector (if multiple groups)
                    if (linkGroups.size > 1) {
                        Text(
                            text = if (info?.isTv == true) "Seasons & Feeds" else "Available Feeds",
                            color = zenithColors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(linkGroups) { idx, group ->
                                val selected = idx == selectedGroupIndex
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (selected) zenithColors.accent else zenithColors.chipUnselected,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) zenithColors.accent else zenithColors.chipBorder
                                    ),
                                    modifier = Modifier.clickable {
                                        ZenithHaptics.tick(context)
                                        selectedGroupIndex = idx
                                    }
                                ) {
                                    Text(
                                        text = group.title,
                                        color = if (selected) zenithColors.onAccent else zenithColors.textPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    // Episodes or Direct Links List
                    if (isLoadingEpisodes) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 14.dp)
                        ) {
                            CircularProgressIndicator(
                                color = zenithColors.accent,
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Loading episodes from $providerDisplayName...",
                                color = zenithColors.textSecondary,
                                fontSize = 13.sp
                            )
                        }
                    } else if (episodes.isNotEmpty()) {
                        Text(
                            text = "${activeGroup?.title ?: "Episodes"} (${episodes.size})",
                            color = zenithColors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            episodes.forEachIndexed { epIdx, ep ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = zenithColors.surface,
                                    border = BorderStroke(1.dp, zenithColors.cardBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            ZenithHaptics.click(context)
                                            val seasonNum = com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper
                                                .extractSeasonNumber(activeGroup?.title.orEmpty(), selectedGroupIndex)
                                            val epNum = com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper
                                                .extractEpisodeNumber(ep, epIdx + 1)
                                            launchPlayback(
                                                streamLink = ep.link,
                                                streamType = "series",
                                                displayTitle = "$resolvedTitle - ${ep.title}",
                                                season = seasonNum,
                                                episode = epNum,
                                                epTitle = ep.title,
                                                totalEps = episodes.size
                                            )
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (ep.imageUrl.isNotBlank()) {
                                            AsyncImage(
                                                model = ep.imageUrl,
                                                contentDescription = ep.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(width = 96.dp, height = 56.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(zenithColors.surfaceElevated)
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = ep.title,
                                                color = zenithColors.textPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (ep.description.isNotBlank()) {
                                                Spacer(modifier = Modifier.height(3.dp))
                                                Text(
                                                    text = ep.description,
                                                    color = zenithColors.textSecondary,
                                                    fontSize = 12.sp,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.09f))
                                                .clickable {
                                                    ZenithHaptics.click(context)
                                                    val sNum = selectedGroupIndex + 1
                                                    val eNum = epIdx + 1
                                                    openDownloadModal(
                                                        streamLink = ep.link,
                                                        streamType = "series",
                                                        displayTitle = "$resolvedTitle (S${sNum}:E${eNum}) - ${ep.title}",
                                                        durationMinutes = 45
                                                    )
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = TablerIcons.Download,
                                                contentDescription = "Download ${ep.title}",
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(zenithColors.accent.copy(alpha = 0.2f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = TablerIcons.PlayerPlay,
                                                contentDescription = "Play",
                                                tint = zenithColors.accent,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else if (activeGroup != null && activeGroup.directLinks.isNotEmpty()) {
                        Text(
                            text = if (activeGroup.directLinks.size > 1) "Sources & Qualities" else "Stream",
                            color = zenithColors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            activeGroup.directLinks.forEachIndexed { idx, dl ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = zenithColors.surface,
                                    border = BorderStroke(1.dp, zenithColors.cardBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            ZenithHaptics.click(context)
                                            launchPlayback(
                                                streamLink = dl.link,
                                                streamType = dl.type,
                                                displayTitle = resolvedTitle,
                                                episode = idx + 1,
                                                epTitle = dl.title
                                            )
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = dl.title,
                                                color = zenithColors.textPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                            if (activeGroup.quality.isNotBlank()) {
                                                Text(
                                                    text = activeGroup.quality,
                                                    color = zenithColors.textSecondary,
                                                    fontSize = 12.sp
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = TablerIcons.PlayerPlay,
                                            contentDescription = "Play",
                                            tint = zenithColors.accent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "No playable links listed on $providerDisplayName for this title.",
                            color = zenithColors.textSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }
                }
            }
        }

        // Floating Top-Left Liquid Glass Back Button & Top-Right 3-Dot More Button
        val defaultTarget = episodes.firstOrNull()?.let { ep ->
            Triple(
                ep.link,
                "series",
                "$resolvedTitle (S${selectedGroupIndex + 1}:E1) - ${ep.title}"
            )
        } ?: activeGroup?.directLinks?.firstOrNull()?.let { dl ->
            Triple(dl.link, dl.type, resolvedTitle)
        }

        if (inlinePlayerSpec == null) {
            val detailsHorizontalPad = if (zenithColors.isDark) 14.dp else 26.dp
            val detailsVerticalPad = if (zenithColors.isDark) 10.dp else 16.dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = detailsHorizontalPad, vertical = detailsVerticalPad),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassIconButton(
                    icon = TablerIcons.ArrowLeft,
                    contentDescription = "Back",
                    backdrop = heroBackdrop,
                    onClick = {
                        ZenithHaptics.tick(context, isNav = true)
                        onBackClick()
                    },
                    size = 42.dp,
                    iconSize = 22.dp
                )

                com.oam.zenithmovies.ui.common.DetailsMoreMenuButton(
                    state = moreMenuState,
                    backdrop = heroBackdrop,
                    onToggle = {
                        ZenithHaptics.click(context)
                        moreMenuState.toggle()
                    }
                )
            }

            val wtState by com.oam.zenithmovies.watchtogether.WatchTogetherManager
                .getInstance(context)
                .uiState
                .collectAsState()
            val menuItems = buildList {
                if (defaultTarget != null) {
                    add(
                        com.oam.zenithmovies.ui.common.DetailsMoreActionItem(
                            id = "download",
                            title = "Download",
                            icon = TablerIcons.Download,
                            onClick = {
                                moreMenuState.dismiss()
                                openDownloadModal(
                                    streamLink = defaultTarget.first,
                                    streamType = defaultTarget.second,
                                    displayTitle = defaultTarget.third,
                                    durationMinutes = if (info?.isTv == true) 45 else 120
                                )
                            }
                        )
                    )
                }
                add(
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
            }
            com.oam.zenithmovies.ui.common.LiquidGlassBounceDropdownOverlay(
                state = moreMenuState,
                backdrop = providerModalBackdrop,
                items = menuItems
            )
        }

        if (showWatchTogetherCreateDialog) {
            val primaryDirect = activeGroup?.directLinks?.firstOrNull()
            val firstEp = episodes.firstOrNull()
            val targetLink = firstEp?.link ?: primaryDirect?.link.orEmpty()
            val targetType = if (firstEp != null) "series" else (primaryDirect?.type ?: "movie")
            val targetSeason = if (firstEp != null) {
                com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper
                    .extractSeasonNumber(activeGroup?.title.orEmpty(), selectedGroupIndex)
            } else 1
            val targetEp = if (firstEp != null) {
                com.oam.zenithmovies.streaming.player.ProviderEpisodeMapper
                    .extractEpisodeNumber(firstEp, 1)
            } else 1
            val targetDisplayTitle = if (firstEp != null) "$resolvedTitle - ${firstEp.title}" else resolvedTitle
            val wtMedia = com.oam.zenithmovies.watchtogether.WatchTogetherMediaPayload(
                tmdbId = info?.tmdbId ?: -1,
                title = targetDisplayTitle,
                cleanTitle = resolvedTitle,
                isTv = info?.isTv == true || targetType.equals("series", ignoreCase = true),
                season = targetSeason,
                episode = targetEp,
                episodeTitle = firstEp?.title,
                totalEpisodes = episodes.size.coerceAtLeast(1),
                posterUrl = info?.posterUrl?.ifBlank { initialPosterUrl } ?: initialPosterUrl,
                backdropUrl = info?.backdropUrl?.ifBlank { info.posterUrl } ?: initialPosterUrl,
                lockedProviderId = providerId,
                providerPostLink = info?.link?.ifBlank { postLink } ?: postLink,
                vegaStreamLink = targetLink,
                vegaStreamType = targetType
            )
            com.oam.zenithmovies.ui.screens.player.WatchTogetherCreateRoomDialog(
                media = wtMedia,
                initialPositionMs = 0L,
                isPlaying = true,
                backdrop = screenBackdrop,
                onStartWatchingRoom = {
                    if (targetLink.isNotBlank()) {
                        launchPlayback(
                            streamLink = targetLink,
                            streamType = targetType,
                            displayTitle = targetDisplayTitle,
                            season = targetSeason,
                            episode = targetEp,
                            epTitle = firstEp?.title,
                            totalEps = episodes.size.coerceAtLeast(1)
                        )
                    }
                },
                onDismiss = { showWatchTogetherCreateDialog = false }
            )
        }

        if (showDownloadDialog) {
            DownloadDialog(
                movieTitle = downloadTargetTitle.ifBlank { resolvedTitle },
                stream = downloadStreams.firstOrNull(),
                durationMs = downloadTargetDurationMs,
                detectedQualities = emptyList(),
                allStreams = downloadStreams,
                isLoading = isLoadingDownloadStreams && downloadStreams.isEmpty(),
                isUnreleased = false,
                releaseDateLabel = null,
                backdrop = screenBackdrop,
                onDismiss = { showDownloadDialog = false }
            )
        }
        }
    }
}
