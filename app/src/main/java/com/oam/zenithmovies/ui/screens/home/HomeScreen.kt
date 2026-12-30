package com.oam.zenithmovies.ui.screens.home

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import compose.icons.TablerIcons
import compose.icons.tablericons.ChevronRight
import compose.icons.tablericons.DeviceTv
import compose.icons.tablericons.InfoCircle
import compose.icons.tablericons.PlayerPlay
import compose.icons.tablericons.Refresh
import compose.icons.tablericons.Search
import compose.icons.tablericons.X
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.data.api.HeroBannerItem
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.data.provider.OttMirrorClient
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager
import com.oam.zenithmovies.data.remoteconfig.RemotePromoBanner
import com.oam.zenithmovies.data.remoteconfig.RemoteUiConfig
import com.oam.zenithmovies.data.repository.AmbientBackdropPreferenceManager
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.data.repository.PerformanceModePolicy
import com.oam.zenithmovies.data.repository.WatchProgressItem
import com.oam.zenithmovies.data.repository.WatchProgressRepository
import com.oam.zenithmovies.ui.common.AmbientPosterBackdropLayer
import com.oam.zenithmovies.ui.common.EffectiveScrollAnimationConfig
import com.oam.zenithmovies.ui.common.HeroBottomAmbientScrim
import com.oam.zenithmovies.ui.common.HomeMediaPosterCard
import com.oam.zenithmovies.ui.common.heroAmbientEdgeFade
import com.oam.zenithmovies.ui.theme.ZenithTheme
import com.oam.zenithmovies.ui.common.HomeScreenSkeleton
import com.oam.zenithmovies.ui.common.LiquidGlassCircleBadge
import com.oam.zenithmovies.ui.common.LiquidGlassDarkCanvas
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
import com.oam.zenithmovies.ui.common.VegaPostCard
import com.oam.zenithmovies.ui.common.animatedHorizontalCard
import com.oam.zenithmovies.ui.common.animatedVerticalItem
import com.oam.zenithmovies.ui.common.liquidGlassSurface
import com.oam.zenithmovies.ui.common.rememberEffectiveScrollAnimationConfig
import com.oam.zenithmovies.ui.common.rememberScrollMotionState
import com.oam.zenithmovies.ui.screens.player.PlayerActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel = viewModel(),
    onOpenCategory: (title: String, items: List<HomeMediaItem>) -> Unit = { _, _ -> },
    onMovieClick: (movieId: Int) -> Unit = {},
    onTvClick: (tvId: Int) -> Unit = {},
    onOpenVegaCategory: (providerId: String, title: String, filter: String, initialPosts: List<VegaPost>) -> Unit = { _, _, _, _ -> },
    onVegaPostClick: (VegaPost) -> Unit = {},
    onOpenAssistant: () -> Unit = {}
) {
    val activeProviderId by viewModel.activeProviderIdFlow.collectAsState()
    val isSingleProviderMode = activeProviderId != CatalogProviderManager.ALL_DEFAULT
    val isOttCombinedMode = activeProviderId == CatalogProviderManager.OTT_COMBINED
    val selectedOttPlatform by viewModel.selectedOttPlatformFlow.collectAsState()
    val activeProviderName = remember(activeProviderId) {
        CatalogProviderManager.getProviderInfo(activeProviderId)?.displayName ?: activeProviderId
    }

    val featuredItems by viewModel.featuredItems.collectAsState()
    val trendingNow by viewModel.trendingNow.collectAsState()
    val popularItems by viewModel.popularItems.collectAsState()
    val genreItems by viewModel.genreItems.collectAsState()
    val recommendedForYou by viewModel.recommendedForYou.collectAsState()
    val selectedMoodVibe by viewModel.selectedMoodVibe.collectAsState()
    val timeMoodBadge by viewModel.timeMoodBadge.collectAsState()
    val becauseYouWatched by viewModel.becauseYouWatched.collectAsState()

    val providerRows by viewModel.providerRows.collectAsState()
    val providerHeroPosts by viewModel.providerHeroPosts.collectAsState()
    val providerError by viewModel.providerError.collectAsState()
    val providerSearchResults by viewModel.providerSearchResults.collectAsState()

    val isLoading by viewModel.isLoading.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()

    val searchQuery by viewModel.searchQuery.collectAsState()
    val movieSearchResults by viewModel.movieSearchResults.collectAsState()
    val tvSearchResults by viewModel.tvSearchResults.collectAsState()
    val artistSearchResults by viewModel.artistSearchResults.collectAsState()
    val genreSearchResults by viewModel.genreSearchResults.collectAsState()
    val relatedMediaSearchResults by viewModel.relatedMediaSearchResults.collectAsState()
    val relatedMediaHeader by viewModel.relatedMediaHeader.collectAsState()
    val isSearching by viewModel.isSearching.collectAsState()
    val searchActionScope = rememberCoroutineScope()

    val lazyListState = rememberLazyListState()
    var isSearchBarVisible by remember { mutableStateOf(true) }
    var showWatchTogetherEntryDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val watchTogetherManager = remember(context) {
        com.oam.zenithmovies.watchtogether.WatchTogetherManager.getInstance(context)
    }
    val wtRoomState by watchTogetherManager.uiState.collectAsState()
    val zenithColors = ZenithTheme.colors
    val density = androidx.compose.ui.platform.LocalDensity.current
    val ambientPrefManager = remember(context) { AmbientBackdropPreferenceManager.getInstance(context) }
    val ambientConfig by ambientPrefManager.configFlow.collectAsState()
    val appearanceManager = remember(context) { AppearancePreferencesManager.getInstance(context) }
    val appearanceConfig by appearanceManager.configFlow.collectAsState()
    val immersiveStickyScroll = PerformanceModePolicy.effectiveStickyScrollEnabled(
        userStickyScrollEnabled = appearanceConfig.immersiveStickyScroll,
        performanceMode = zenithColors.performanceMode
    )
    val scrollAnimConfig = rememberEffectiveScrollAnimationConfig()
    val homeVerticalMotion = rememberScrollMotionState(lazyListState.isScrollInProgress, scrollAnimConfig.enabled)

    LaunchedEffect(featuredItems, trendingNow, popularItems, recommendedForYou) {
        val urls = buildList {
            featuredItems.take(4).forEach {
                add(it.fullPosterUrl)
                add(it.fullBackdropUrl)
                add(it.logoUrl)
            }
            recommendedForYou.take(8).forEach { add(it.item.fullPosterUrl) }
            trendingNow.take(12).forEach { add(it.fullPosterUrl) }
            popularItems.take(12).forEach { add(it.fullPosterUrl) }
        }
        if (urls.isNotEmpty()) {
            com.oam.zenithmovies.ui.common.ZenithImagePrefetcher.prefetchUrls(context, urls, maxCount = 34)
        }
    }

    var activeHeroImageUrl by remember { mutableStateOf<String?>(null) }
    val homeHeroHeight = if (isSingleProviderMode) 500.dp else 510.dp
    val homeHeroHeightPx = remember(homeHeroHeight, density) { with(density) { homeHeroHeight.toPx() } }
    val firstVisibleScrollPx by remember {
        derivedStateOf {
            if (lazyListState.firstVisibleItemIndex == 0) lazyListState.firstVisibleItemScrollOffset else 2400
        }
    }
    val heroScrollOffsetFloat by remember(homeHeroHeightPx) {
        derivedStateOf {
            if (lazyListState.firstVisibleItemIndex == 0) {
                lazyListState.firstVisibleItemScrollOffset.toFloat().coerceAtMost(homeHeroHeightPx)
            } else {
                homeHeroHeightPx
            }
        }
    }
    val stickyCollapseProgress by remember(homeHeroHeightPx) {
        derivedStateOf {
            (heroScrollOffsetFloat / (homeHeroHeightPx * 0.78f)).coerceIn(0f, 1f)
        }
    }
    val remoteConfigManager = remember(context) { RemoteConfigManager.getInstance(context) }
    val remoteConfig by remoteConfigManager.config.collectAsState()
    val accentColor = ZenithTheme.colors.accent
    val heroPlayLabel = remember(remoteConfig.uiLabels) {
        remoteConfig.uiLabels["hero_play"]?.takeIf { it.isNotBlank() }
            ?: remoteConfig.uiLabels["hero_watch_now"]?.takeIf { it.isNotBlank() && it != "Watch Now" }
            ?: "Play"
    }
    val watchProgressRepo = remember { WatchProgressRepository.getInstance(context) }
    val continueWatchingList by watchProgressRepo.continueWatchingList.collectAsState()
    var resumeTargetItem by remember { mutableStateOf<WatchProgressItem?>(null) }
    var quickMenuTarget by remember { mutableStateOf<com.oam.zenithmovies.ui.common.PosterQuickMenuTarget?>(null) }

    val openWatchHistoryInfo: (WatchProgressItem) -> Unit = { item ->
        val pId = item.providerId?.takeIf { it.isNotBlank() }
        val pPostLink = item.providerPostLink?.takeIf { it.isNotBlank() }
        if (pId != null && pPostLink != null) {
            onVegaPostClick(
                VegaPost(
                    title = item.title,
                    link = pPostLink,
                    imageUrl = item.posterUrl.orEmpty(),
                    providerId = pId
                )
            )
        } else if (item.tmdbId > 0) {
            if (item.isTv) onTvClick(item.tmdbId) else onMovieClick(item.tmdbId)
        }
    }

    val launchWatchHistoryPlayback: (WatchProgressItem, Long) -> Unit = { item, startPosMs ->
        val pId = item.providerId?.takeIf { it.isNotBlank() }
        val pStreamLink = item.providerStreamLink?.takeIf { it.isNotBlank() }
        if (pId != null && pStreamLink != null) {
            PlayerActivity.launchProviderOnly(
                context = context,
                providerId = pId,
                streamLink = pStreamLink,
                streamType = item.providerStreamType?.takeIf { it.isNotBlank() }
                    ?: if (item.isTv) "series" else "movie",
                title = if (item.isTv) "${item.title} - S${item.season}E${item.episode}" else item.title,
                cleanTitle = item.title,
                isTv = item.isTv,
                season = item.season,
                episode = item.episode,
                episodeTitle = item.episodeTitle,
                posterUrl = item.posterUrl,
                backdropUrl = item.backdropUrl ?: item.posterUrl,
                tmdbId = item.tmdbId,
                postLink = item.providerPostLink,
                totalEpisodes = item.totalEpisodes.coerceAtLeast(1),
                startPositionMs = startPosMs
            )
        } else if (item.tmdbId > 0) {
            PlayerActivity.launch(
                context = context,
                tmdbId = item.tmdbId,
                title = item.title,
                isTv = item.isTv,
                season = item.season,
                episode = item.episode,
                startPositionMs = startPosMs,
                posterUrl = item.posterUrl,
                backdropUrl = item.backdropUrl,
                episodeTitle = item.episodeTitle
            )
        }
    }

    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val delta = available.y
                if (delta < -12f) {
                    // Scrolling down (finger moves down to up) -> smoothly hide search bar
                    if (isSearchBarVisible) {
                        isSearchBarVisible = false
                    }
                } else if (delta > 12f) {
                    // Scrolling up (finger moves up to down) -> smoothly reveal search bar
                    if (!isSearchBarVisible) {
                        isSearchBarVisible = true
                    }
                }
                return Offset.Zero
            }
        }
    }

    // Always restore search bar when user scrolls back to top or enables Immersive Sticky Scroll
    LaunchedEffect(lazyListState, immersiveStickyScroll) {
        if (immersiveStickyScroll) {
            isSearchBarVisible = true
            return@LaunchedEffect
        }
        snapshotFlow { lazyListState.firstVisibleItemIndex == 0 && lazyListState.firstVisibleItemScrollOffset <= 15 }
            .collect { atTop ->
                if (atTop) {
                    isSearchBarVisible = true
                }
            }
    }

    val effectiveSearchVisible = immersiveStickyScroll || isSearchBarVisible || searchQuery.isNotBlank()
    val searchBarOffset by animateDpAsState(
        targetValue = if (effectiveSearchVisible) 0.dp else (-140).dp,
        animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing),
        label = "searchBarOffset"
    )
    val searchBarAlpha by animateFloatAsState(
        targetValue = if (effectiveSearchVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
        label = "searchBarAlpha"
    )

    val builtInGenres = remember {
        listOf(
            28 to ("genre_28" to ("Action" to "Action")),
            27 to ("genre_27" to ("Horror & Suspense" to "Horror & Suspense")),
            878 to ("genre_878" to ("Science Fiction" to "Sci-Fi")),
            53 to ("genre_53" to ("Thrillers & Crime" to "Thrillers")),
            35 to ("genre_35" to ("Comedy & Laughs" to "Comedies")),
            10749 to ("genre_10749" to ("Romance & Drama" to "Romance")),
            12 to ("genre_12" to ("Action & Adventure" to "Adventure")),
            16 to ("genre_16" to ("Animation & Anime" to "Animation")),
            18 to ("genre_18" to ("Critically Acclaimed Drama" to "Drama")),
            9648 to ("genre_9648" to ("Mystery & Whodunit" to "Mysteries"))
        )
    }
    val builtInGenreBySectionId = remember(builtInGenres) {
        builtInGenres.associate { (id, info) ->
            info.first to Triple(id, info.second.first, info.second.second)
        }
    }
    val customCategoryById = remember(remoteConfig.customCategories) {
        remoteConfig.customCategories.associateBy { it.id }
    }
    val effectiveSectionOrder = remember(remoteConfig.sectionOrder, remoteConfig.customCategories) {
        val configured = remoteConfig.sectionOrder.ifEmpty { RemoteUiConfig.DEFAULT_SECTION_ORDER }
        val missingDefaults = RemoteUiConfig.DEFAULT_SECTION_ORDER.filterNot { it in configured }
        val customIds = remoteConfig.customCategories
            .map { it.id }
            .filterNot { it in configured || it in missingDefaults }
        configured + missingDefaults + customIds
    }

    val openMediaItem: (HomeMediaItem) -> Unit = { item ->
        viewModel.recordMediaInteraction(item)
        if (item.isTv) onTvClick(item.id) else onMovieClick(item.id)
    }

    val modeTransitionEnabled = PerformanceModePolicy.effectiveModeTransitionEnabled(zenithColors.performanceMode)
    var previousModeProviderId by remember { mutableStateOf(activeProviderId) }
    val modeAuraProgress = remember { Animatable(0f) }
    var transitionTargetIsOtt by remember { mutableStateOf(activeProviderId != CatalogProviderManager.ALL_DEFAULT) }

    LaunchedEffect(activeProviderId, modeTransitionEnabled) {
        if (activeProviderId != previousModeProviderId) {
            val switchedToOtt = activeProviderId != CatalogProviderManager.ALL_DEFAULT
            previousModeProviderId = activeProviderId
            transitionTargetIsOtt = switchedToOtt
            activeHeroImageUrl = null
            runCatching { lazyListState.scrollToItem(0) }
            if (modeTransitionEnabled) {
                modeAuraProgress.snapTo(1f)
                modeAuraProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing)
                )
            } else {
                modeAuraProgress.snapTo(0f)
            }
        }
    }

    val homeContentBackdrop = rememberLayerBackdrop()

    LaunchedEffect(isSingleProviderMode, featuredItems, providerHeroPosts) {
        if (activeHeroImageUrl.isNullOrBlank()) {
            activeHeroImageUrl = if (isSingleProviderMode) {
                providerHeroPosts.firstOrNull()?.let { resolveHeroArtworkUrl(it) }
            } else {
                featuredItems.firstOrNull()?.let { it.fullBackdropUrl ?: it.fullPosterUrl }
            }
        }
    }

    val stickyHeroModifier = if (immersiveStickyScroll) {
        Modifier
            .zIndex(-1f)
            .graphicsLayer {
                translationY = heroScrollOffsetFloat
                val shrink = lerp(1f, 0.93f, stickyCollapseProgress)
                scaleX = shrink
                scaleY = shrink
                alpha = lerp(1f, 0.14f, stickyCollapseProgress)
            }
            .then(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && stickyCollapseProgress > 0.02f) {
                    Modifier.blur((stickyCollapseProgress * 10f).dp)
                } else {
                    Modifier
                }
            )
    } else {
        Modifier
    }

    val sheetSurfaceAlpha = if (!immersiveStickyScroll) {
        if (ambientConfig.enabled) 0f else 1f
    } else {
        val base = if (ambientConfig.enabled) 0f else 1f
        lerp(base, 1f, (stickyCollapseProgress * 3.2f).coerceIn(0f, 1f))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(zenithColors.background)
    ) {
        AnimatedContent(
            targetState = activeProviderId,
            transitionSpec = {
                if (!modeTransitionEnabled) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    val enteringOtt = targetState != CatalogProviderManager.ALL_DEFAULT
                    val enterAnim = slideInVertically(
                        animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
                        initialOffsetY = { fullH -> if (enteringOtt) fullH / 10 else -fullH / 10 }
                    ) + scaleIn(
                        initialScale = 0.94f,
                        animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing)
                    ) + fadeIn(animationSpec = tween(durationMillis = 340))

                    val exitAnim = scaleOut(
                        targetScale = 1.04f,
                        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
                    ) + fadeOut(animationSpec = tween(durationMillis = 240))

                    enterAnim.togetherWith(exitAnim)
                }
            },
            label = "HomeCatalogModeTransition",
            modifier = Modifier.fillMaxSize()
        ) { modeId ->
            val modeIsSingleProvider = modeId != CatalogProviderManager.ALL_DEFAULT
            val modeIsSkeletonLoading = if (modeIsSingleProvider) {
                isLoading && providerRows.isEmpty()
            } else {
                isLoading && featuredItems.isEmpty()
            }
            if (modeIsSkeletonLoading) {
                HomeScreenSkeleton()
            } else {
                // Pull to refresh container for entire Home screen
                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = { viewModel.loadHomeFeed(forceRefresh = true) },
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(homeContentBackdrop)
                ) {
            AmbientPosterBackdropLayer(
                imageUrl = activeHeroImageUrl,
                config = ambientConfig,
                heroHeight = homeHeroHeight,
                scrollOffsetPx = { firstVisibleScrollPx },
                modifier = Modifier.matchParentSize()
            )
            LazyColumn(
                state = lazyListState,
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(nestedScrollConnection)
                    .background(if (ambientConfig.enabled) Color.Transparent else zenithColors.background),
                contentPadding = PaddingValues(bottom = floatingBottomBarClearance())
            ) {
                if (isSingleProviderMode) {
                    val hasProviderHero = providerHeroPosts.isNotEmpty()
                    if (hasProviderHero) {
                        if (!zenithColors.isDark) {
                            item(key = "light_header_spacer_vega_$activeProviderId") {
                                Spacer(
                                    modifier = Modifier
                                        .statusBarsPadding()
                                        .height(if (remoteConfig.features.showSearchBar) 66.dp else 10.dp)
                                )
                            }
                        }
                        item(key = "vega_hero_$activeProviderId") {
                            Box(modifier = stickyHeroModifier) {
                                VegaProviderHeroSection(
                                    posts = providerHeroPosts,
                                    providerName = if (isOttCombinedMode) {
                                        selectedOttPlatform?.serverBrand ?: "Netflix · Prime · Disney+"
                                    } else {
                                        activeProviderName
                                    },
                                    accentColor = accentColor,
                                    showPlayButton = remoteConfig.features.showHeroPlayButton,
                                    playLabel = heroPlayLabel,
                                    ambientEnabled = ambientConfig.enabled,
                                    onActiveImageChanged = { activeHeroImageUrl = it },
                                    onPlayClick = onVegaPostClick
                                )
                            }
                        }
                    } else {
                        item(key = "vega_hero_spacer_$activeProviderId") {
                            Spacer(
                                modifier = Modifier
                                    .statusBarsPadding()
                                    .height(if (remoteConfig.features.showSearchBar) 74.dp else 16.dp)
                            )
                        }
                    }

                    item(key = "vega_provider_badge_$activeProviderId") {
                        StickySheetRowContainer(
                            immersiveStickyScroll = immersiveStickyScroll && hasProviderHero,
                            sheetSurfaceAlpha = sheetSurfaceAlpha,
                            collapseProgress = stickyCollapseProgress,
                            showFeatherCap = hasProviderHero
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = accentColor.copy(alpha = 0.16f),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
                                ) {
                                    Text(
                                        text = if (isOttCombinedMode) {
                                            "OTT Mirrors · ${selectedOttPlatform?.serverBrand ?: "Netflix · Prime · Disney+"}"
                                        } else {
                                            "Provider Mode · $activeProviderName only"
                                        },
                                        color = zenithColors.textPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                    )
                                }
                                if (isOttCombinedMode) {
                                    val ottFilterOptions: List<Pair<String, OttMirrorClient.OttProvider?>> = remember {
                                        listOf(
                                            "All OTT" to null,
                                            "Netflix" to OttMirrorClient.OttProvider.NETFLIX,
                                            "Prime Video" to OttMirrorClient.OttProvider.PRIME,
                                            "Disney+" to OttMirrorClient.OttProvider.DISNEY
                                        )
                                    }
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        items(ottFilterOptions, key = { it.first }) { (label, providerOpt) ->
                                            val isSelected = selectedOttPlatform == providerOpt
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = when {
                                                    isSelected && !zenithColors.isDark -> accentColor
                                                    isSelected -> accentColor.copy(alpha = 0.28f)
                                                    !zenithColors.isDark -> zenithColors.chipUnselected
                                                    else -> Color.White.copy(alpha = 0.08f)
                                                },
                                                border = androidx.compose.foundation.BorderStroke(
                                                    width = 1.dp,
                                                    color = when {
                                                        isSelected -> accentColor.copy(alpha = 0.90f)
                                                        !zenithColors.isDark -> zenithColors.chipBorder
                                                        else -> Color.White.copy(alpha = 0.14f)
                                                    }
                                                ),
                                                modifier = Modifier.clickable {
                                                    ZenithHaptics.click(context)
                                                    viewModel.setOttPlatformFilter(providerOpt)
                                                }
                                            ) {
                                                Text(
                                                    text = label,
                                                    color = when {
                                                        isSelected && !zenithColors.isDark -> zenithColors.onAccent
                                                        isSelected -> Color.White
                                                        else -> zenithColors.textSecondary
                                                    },
                                                    fontSize = 12.sp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val providerContinueWatchingList = WatchProgressRepository.filterForCatalogMode(
                        items = continueWatchingList,
                        activeCatalogProviderId = activeProviderId,
                        selectedOttPlatformId = selectedOttPlatform?.providerId
                    )
                    if (providerContinueWatchingList.isNotEmpty()) {
                        item(key = "ott_continue_watching_${activeProviderId}_${selectedOttPlatform?.providerId ?: "all"}") {
                            StickySheetRowContainer(
                                immersiveStickyScroll = immersiveStickyScroll && hasProviderHero,
                                sheetSurfaceAlpha = sheetSurfaceAlpha,
                                collapseProgress = stickyCollapseProgress,
                                showFeatherCap = false,
                                contentModifier = Modifier.animatedVerticalItem(
                                    listState = lazyListState,
                                    itemKey = "ott_continue_watching_${activeProviderId}_${selectedOttPlatform?.providerId ?: "all"}",
                                    itemIndex = -1,
                                    motionState = homeVerticalMotion,
                                    enabled = scrollAnimConfig.enabled,
                                    style = scrollAnimConfig.style
                                )
                            ) {
                                ContinueWatchingRow(
                                    items = providerContinueWatchingList,
                                    scrollAnimConfig = scrollAnimConfig,
                                    onInfoClick = openWatchHistoryInfo,
                                    onCardClick = { item -> resumeTargetItem = item },
                                    onCardLongClick = { item ->
                                        quickMenuTarget = com.oam.zenithmovies.ui.common.PosterQuickMenuTarget.fromWatchProgress(item)
                                    }
                                )
                            }
                        }
                    }

                    if (!providerError.isNullOrBlank() && providerRows.all { it.posts.isEmpty() }) {
                        item(key = "vega_provider_error_$activeProviderId") {
                            StickySheetRowContainer(
                                immersiveStickyScroll = immersiveStickyScroll && hasProviderHero,
                                sheetSurfaceAlpha = sheetSurfaceAlpha,
                                collapseProgress = stickyCollapseProgress,
                                showFeatherCap = false
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 48.dp)
                                ) {
                                    Text(
                                        text = providerError ?: "Unable to load $activeProviderName",
                                        color = zenithColors.textSecondary,
                                        fontSize = 13.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(14.dp))
                                    Button(
                                        onClick = { viewModel.loadHomeFeed(forceRefresh = true) },
                                        colors = ButtonDefaults.buttonColors(containerColor = accentColor)
                                    ) {
                                        Icon(
                                            imageVector = TablerIcons.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Retry", color = Color.White, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    } else {
                        items(
                            items = providerRows,
                            key = { row -> "${activeProviderId}_${row.filter}_${row.title}" }
                        ) { row ->
                            StickySheetRowContainer(
                                immersiveStickyScroll = immersiveStickyScroll && hasProviderHero,
                                sheetSurfaceAlpha = sheetSurfaceAlpha,
                                collapseProgress = stickyCollapseProgress,
                                showFeatherCap = false,
                                contentModifier = Modifier.animatedVerticalItem(
                                    listState = lazyListState,
                                    itemKey = "${activeProviderId}_${row.filter}_${row.title}",
                                    itemIndex = -1,
                                    motionState = homeVerticalMotion,
                                    enabled = scrollAnimConfig.enabled,
                                    style = scrollAnimConfig.style
                                )
                            ) {
                                if (row.isLoading && row.posts.isEmpty()) {
                                    VegaCategoryLoadingRow(title = row.title)
                                } else if (row.posts.isNotEmpty()) {
                                    VegaCategoryRow(
                                        title = row.title,
                                        posts = row.posts,
                                        accentColor = accentColor,
                                        scrollAnimConfig = scrollAnimConfig,
                                        onSeeAllClick = {
                                            onOpenVegaCategory(activeProviderId, row.title, row.filter, row.posts)
                                        },
                                        onPostClick = onVegaPostClick,
                                        onPostLongClick = { post ->
                                            quickMenuTarget = com.oam.zenithmovies.ui.common.PosterQuickMenuTarget.fromVegaPost(post)
                                        }
                                    )
                                }
                            }
                        }
                    }
                } else {
                val promoEnabled = remoteConfig.promoBanner.enabled &&
                    remoteConfig.isSectionVisible("promo_banner") &&
                    (remoteConfig.promoBanner.title.isNotBlank() || remoteConfig.promoBanner.message.isNotBlank())
                val heroVisibleInOrder = effectiveSectionOrder.contains(RemoteUiConfig.SECTION_HERO) &&
                    remoteConfig.isSectionVisible(RemoteUiConfig.SECTION_HERO)

                if (promoEnabled && !heroVisibleInOrder) {
                    item(key = "remote_promo_banner_top") {
                        Spacer(
                            modifier = Modifier
                                .statusBarsPadding()
                                .height(if (remoteConfig.features.showSearchBar) 64.dp else 16.dp)
                        )
                        RemotePromoBannerCard(
                            banner = remoteConfig.promoBanner,
                            defaultAccent = accentColor,
                            onClick = { tmdbId, isTv ->
                                if (isTv) onTvClick(tmdbId) else onMovieClick(tmdbId)
                            }
                        )
                    }
                }

                var isFirstSheetCapRendered = false
                effectiveSectionOrder.forEach { sectionId ->
                    if (!remoteConfig.isSectionVisible(sectionId)) return@forEach

                    when (sectionId) {
                        RemoteUiConfig.SECTION_HERO -> {
                            if (!zenithColors.isDark) {
                                item(key = "light_header_spacer_hero") {
                                    Spacer(
                                        modifier = Modifier
                                            .statusBarsPadding()
                                            .height(if (remoteConfig.features.showSearchBar) 66.dp else 10.dp)
                                    )
                                }
                            }
                            item(key = "section_hero") {
                                Box(modifier = stickyHeroModifier) {
                                    HeroBannerSection(
                                        items = featuredItems,
                                        accentColor = accentColor,
                                        showPlayButton = remoteConfig.features.showHeroPlayButton,
                                        playLabel = heroPlayLabel,
                                        ambientEnabled = ambientConfig.enabled,
                                        onActiveImageChanged = { activeHeroImageUrl = it },
                                        onPlayClick = { item ->
                                            if (item.isTv) onTvClick(item.id) else onMovieClick(item.id)
                                        }
                                    )
                                }
                            }
                            if (promoEnabled) {
                                val showFeatherCap = !isFirstSheetCapRendered && heroVisibleInOrder
                                isFirstSheetCapRendered = true
                                item(key = "remote_promo_banner") {
                                    StickySheetRowContainer(
                                        immersiveStickyScroll = immersiveStickyScroll && heroVisibleInOrder,
                                        sheetSurfaceAlpha = sheetSurfaceAlpha,
                                        collapseProgress = stickyCollapseProgress,
                                        showFeatherCap = showFeatherCap
                                    ) {
                                        RemotePromoBannerCard(
                                            banner = remoteConfig.promoBanner,
                                            defaultAccent = accentColor,
                                            onClick = { tmdbId, isTv ->
                                                if (isTv) onTvClick(tmdbId) else onMovieClick(tmdbId)
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        RemoteUiConfig.SECTION_TRENDING -> {
                            if (trendingNow.isNotEmpty()) {
                                val showFeatherCap = !isFirstSheetCapRendered && heroVisibleInOrder
                                isFirstSheetCapRendered = true
                                val title = remoteConfig.categoryTitle(sectionId, "Trending Now")
                                item(key = "section_trending") {
                                    StickySheetRowContainer(
                                        immersiveStickyScroll = immersiveStickyScroll && heroVisibleInOrder,
                                        sheetSurfaceAlpha = sheetSurfaceAlpha,
                                        collapseProgress = stickyCollapseProgress,
                                        showFeatherCap = showFeatherCap,
                                        contentModifier = Modifier.animatedVerticalItem(
                                            listState = lazyListState,
                                            itemKey = "section_trending",
                                            itemIndex = -1,
                                            motionState = homeVerticalMotion,
                                            enabled = scrollAnimConfig.enabled,
                                            style = scrollAnimConfig.style
                                        )
                                    ) {
                                        MediaCategoryRow(
                                            title = title,
                                            items = trendingNow,
                                            showTop10Badges = remoteConfig.features.showTop10Badges,
                                            accentColor = accentColor,
                                            scrollAnimConfig = scrollAnimConfig,
                                            onSeeAllClick = { onOpenCategory(title, trendingNow) },
                                            onItemClick = openMediaItem,
                                            onItemLongClick = { item ->
                                                quickMenuTarget = com.oam.zenithmovies.ui.common.PosterQuickMenuTarget.fromHomeMedia(item)
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        RemoteUiConfig.SECTION_CONTINUE_WATCHING -> {
                            val defaultContinueWatchingList = WatchProgressRepository.filterForCatalogMode(
                                items = continueWatchingList,
                                activeCatalogProviderId = CatalogProviderManager.ALL_DEFAULT
                            )
                            if (defaultContinueWatchingList.isNotEmpty()) {
                                val showFeatherCap = !isFirstSheetCapRendered && heroVisibleInOrder
                                isFirstSheetCapRendered = true
                                item(key = "section_continue_watching") {
                                    StickySheetRowContainer(
                                        immersiveStickyScroll = immersiveStickyScroll && heroVisibleInOrder,
                                        sheetSurfaceAlpha = sheetSurfaceAlpha,
                                        collapseProgress = stickyCollapseProgress,
                                        showFeatherCap = showFeatherCap,
                                        contentModifier = Modifier.animatedVerticalItem(
                                            listState = lazyListState,
                                            itemKey = "section_continue_watching",
                                            itemIndex = -1,
                                            motionState = homeVerticalMotion,
                                            enabled = scrollAnimConfig.enabled,
                                            style = scrollAnimConfig.style
                                        )
                                    ) {
                                        ContinueWatchingRow(
                                            items = defaultContinueWatchingList,
                                            scrollAnimConfig = scrollAnimConfig,
                                            onInfoClick = openWatchHistoryInfo,
                                            onCardClick = { item ->
                                                resumeTargetItem = item
                                            },
                                            onCardLongClick = { item ->
                                                quickMenuTarget = com.oam.zenithmovies.ui.common.PosterQuickMenuTarget.fromWatchProgress(item)
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        RemoteUiConfig.SECTION_POPULAR -> {
                            if (appearanceConfig.onDeviceRecommendationsEnabled && recommendedForYou.isNotEmpty()) {
                                val showRecFeatherCap = !isFirstSheetCapRendered && heroVisibleInOrder
                                isFirstSheetCapRendered = true
                                item(key = "section_for_you_ai") {
                                    StickySheetRowContainer(
                                        immersiveStickyScroll = immersiveStickyScroll && heroVisibleInOrder,
                                        sheetSurfaceAlpha = sheetSurfaceAlpha,
                                        collapseProgress = stickyCollapseProgress,
                                        showFeatherCap = showRecFeatherCap,
                                        contentModifier = Modifier.animatedVerticalItem(
                                            listState = lazyListState,
                                            itemKey = "section_for_you_ai",
                                            itemIndex = -1,
                                            motionState = homeVerticalMotion,
                                            enabled = scrollAnimConfig.enabled,
                                            style = scrollAnimConfig.style
                                        )
                                    ) {
                                        OnDeviceRecommendationRow(
                                            recommendations = recommendedForYou,
                                            selectedMood = selectedMoodVibe,
                                            timeMoodBadge = timeMoodBadge,
                                            accentColor = accentColor,
                                            scrollAnimConfig = scrollAnimConfig,
                                            onSelectMood = { viewModel.selectMoodVibe(it) },
                                            onSeeAllClick = {
                                                val recTitle = if (selectedMoodVibe == com.oam.zenithmovies.ai.MoodVibe.AUTO) {
                                                    "For You • $timeMoodBadge"
                                                } else {
                                                    "For You • ${selectedMoodVibe.label}"
                                                }
                                                onOpenCategory(recTitle, recommendedForYou.map { it.item })
                                            },
                                            onItemClick = openMediaItem,
                                            onItemLongClick = { item ->
                                                quickMenuTarget = com.oam.zenithmovies.ui.common.PosterQuickMenuTarget.fromHomeMedia(item)
                                            }
                                        )
                                    }
                                }
                            }

                            val activeBecauseYouWatched = becauseYouWatched
                            if (appearanceConfig.onDeviceRecommendationsEnabled && activeBecauseYouWatched != null && activeBecauseYouWatched.items.isNotEmpty()) {
                                val showBecauseFeatherCap = !isFirstSheetCapRendered && heroVisibleInOrder
                                isFirstSheetCapRendered = true
                                item(key = "section_because_you_watched_ai") {
                                    StickySheetRowContainer(
                                        immersiveStickyScroll = immersiveStickyScroll && heroVisibleInOrder,
                                        sheetSurfaceAlpha = sheetSurfaceAlpha,
                                        collapseProgress = stickyCollapseProgress,
                                        showFeatherCap = showBecauseFeatherCap,
                                        contentModifier = Modifier.animatedVerticalItem(
                                            listState = lazyListState,
                                            itemKey = "section_because_you_watched_ai",
                                            itemIndex = -1,
                                            motionState = homeVerticalMotion,
                                            enabled = scrollAnimConfig.enabled,
                                            style = scrollAnimConfig.style
                                        )
                                    ) {
                                        BecauseYouWatchedRow(
                                            section = activeBecauseYouWatched,
                                            accentColor = accentColor,
                                            scrollAnimConfig = scrollAnimConfig,
                                            onSeeAllClick = {
                                                onOpenCategory(
                                                    "Because You Watched ${activeBecauseYouWatched.anchorTitle}",
                                                    activeBecauseYouWatched.items.map { it.item }
                                                )
                                            },
                                            onItemClick = openMediaItem,
                                            onItemLongClick = { item ->
                                                quickMenuTarget = com.oam.zenithmovies.ui.common.PosterQuickMenuTarget.fromHomeMedia(item)
                                            }
                                        )
                                    }
                                }
                            }

                            if (popularItems.isNotEmpty()) {
                                val showFeatherCap = !isFirstSheetCapRendered && heroVisibleInOrder
                                isFirstSheetCapRendered = true
                                val title = remoteConfig.categoryTitle(sectionId, "Popular")
                                item(key = "section_popular") {
                                    StickySheetRowContainer(
                                        immersiveStickyScroll = immersiveStickyScroll && heroVisibleInOrder,
                                        sheetSurfaceAlpha = sheetSurfaceAlpha,
                                        collapseProgress = stickyCollapseProgress,
                                        showFeatherCap = showFeatherCap,
                                        contentModifier = Modifier.animatedVerticalItem(
                                            listState = lazyListState,
                                            itemKey = "section_popular",
                                            itemIndex = -1,
                                            motionState = homeVerticalMotion,
                                            enabled = scrollAnimConfig.enabled,
                                            style = scrollAnimConfig.style
                                        )
                                    ) {
                                        MediaCategoryRow(
                                            title = title,
                                            items = popularItems,
                                            accentColor = accentColor,
                                            scrollAnimConfig = scrollAnimConfig,
                                            onSeeAllClick = { onOpenCategory(title, popularItems) },
                                            onItemClick = openMediaItem,
                                            onItemLongClick = { item ->
                                                quickMenuTarget = com.oam.zenithmovies.ui.common.PosterQuickMenuTarget.fromHomeMedia(item)
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        else -> {
                            val builtIn = builtInGenreBySectionId[sectionId]
                            if (builtIn != null) {
                                val (genreId, defaultTitle, defaultSeeAll) = builtIn
                                val items = genreItems[genreId].orEmpty()
                                if (items.isNotEmpty()) {
                                    val showFeatherCap = !isFirstSheetCapRendered && heroVisibleInOrder
                                    isFirstSheetCapRendered = true
                                    val title = remoteConfig.categoryTitle(sectionId, defaultTitle)
                                    val seeAllTitle = remoteConfig.categoryTitles[sectionId]?.takeIf { it.isNotBlank() } ?: defaultSeeAll
                                    item(key = "section_$sectionId") {
                                        StickySheetRowContainer(
                                            immersiveStickyScroll = immersiveStickyScroll && heroVisibleInOrder,
                                            sheetSurfaceAlpha = sheetSurfaceAlpha,
                                            collapseProgress = stickyCollapseProgress,
                                            showFeatherCap = showFeatherCap,
                                            contentModifier = Modifier.animatedVerticalItem(
                                                listState = lazyListState,
                                                itemKey = "section_$sectionId",
                                                itemIndex = -1,
                                                motionState = homeVerticalMotion,
                                                enabled = scrollAnimConfig.enabled,
                                                style = scrollAnimConfig.style
                                            )
                                        ) {
                                            MediaCategoryRow(
                                                title = title,
                                                items = items,
                                                accentColor = accentColor,
                                                scrollAnimConfig = scrollAnimConfig,
                                                onSeeAllClick = { onOpenCategory(seeAllTitle, items) },
                                                onItemClick = openMediaItem,
                                                onItemLongClick = { item ->
                                                    quickMenuTarget = com.oam.zenithmovies.ui.common.PosterQuickMenuTarget.fromHomeMedia(item)
                                                }
                                            )
                                        }
                                    }
                                }
                            } else {
                                val customCat = customCategoryById[sectionId]
                                if (customCat != null) {
                                    val items = genreItems[customCat.genreId].orEmpty()
                                    if (items.isNotEmpty()) {
                                        val showFeatherCap = !isFirstSheetCapRendered && heroVisibleInOrder
                                        isFirstSheetCapRendered = true
                                        val title = remoteConfig.categoryTitle(customCat.id, customCat.title)
                                        item(key = "section_custom_${customCat.id}") {
                                            StickySheetRowContainer(
                                                immersiveStickyScroll = immersiveStickyScroll && heroVisibleInOrder,
                                                sheetSurfaceAlpha = sheetSurfaceAlpha,
                                                collapseProgress = stickyCollapseProgress,
                                                showFeatherCap = showFeatherCap,
                                                contentModifier = Modifier.animatedVerticalItem(
                                                    listState = lazyListState,
                                                    itemKey = "section_custom_${customCat.id}",
                                                    itemIndex = -1,
                                                    motionState = homeVerticalMotion,
                                                    enabled = scrollAnimConfig.enabled,
                                                    style = scrollAnimConfig.style
                                                )
                                            ) {
                                                MediaCategoryRow(
                                                    title = title,
                                                    items = items,
                                                    accentColor = accentColor,
                                                    scrollAnimConfig = scrollAnimConfig,
                                                    onSeeAllClick = { onOpenCategory(title, items) },
                                                    onItemClick = openMediaItem,
                                                    onItemLongClick = { item ->
                                                        quickMenuTarget = com.oam.zenithmovies.ui.common.PosterQuickMenuTarget.fromHomeMedia(item)
                                                    }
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
            }
                }
            }
        }

        if (modeTransitionEnabled && modeAuraProgress.value > 0.01f) {
            HomeModeTransitionEffectOverlay(
                progress = modeAuraProgress.value,
                isOttMode = transitionTargetIsOtt,
                backdrop = homeContentBackdrop,
                accentColor = accentColor
            )
        }

        // Subtle feathered header backing beneath fixed search bar as scrolled rows pass underneath
        if (remoteConfig.features.showSearchBar && ((immersiveStickyScroll && stickyCollapseProgress > 0.02f) || !zenithColors.isDark)) {
            val headerAlpha = if (!zenithColors.isDark) {
                if (stickyCollapseProgress > 0.02f) 0.96f else 0.92f
            } else {
                0.88f * stickyCollapseProgress
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(74.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                zenithColors.background.copy(alpha = headerAlpha),
                                zenithColors.background.copy(alpha = headerAlpha * 0.72f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }

        // Floating Liquid Glass Global Search Bar over Hero Banner
        if (remoteConfig.features.showSearchBar) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = searchBarOffset)
                .alpha(searchBarAlpha)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .liquidGlassSurface(
                        backdrop = homeContentBackdrop,
                        shape = RoundedCornerShape(26.dp),
                        blurRadius = 16.dp,
                        refractionHeight = 10.dp,
                        refractionAmount = 22.dp,
                        surfaceTint = zenithColors.glassSurfaceTint,
                        fallbackTint = zenithColors.glassFallbackTint,
                        highlightAlpha = if (zenithColors.isDark) 0.65f else 0.52f,
                        shadowRadius = if (zenithColors.isDark) 16.dp else 10.dp,
                        shadowAlpha = if (zenithColors.isDark) 0.45f else 0.14f,
                        innerShadowColor = if (zenithColors.isDark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.55f)
                    )
                    .then(
                        if (zenithColors.isDark) Modifier
                        else Modifier.border(0.85.dp, zenithColors.cardBorder.copy(alpha = 0.75f), RoundedCornerShape(26.dp))
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = TablerIcons.Search,
                        contentDescription = "Search",
                        tint = zenithColors.textPrimary.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp)
                    )

                    Spacer(modifier = Modifier.width(10.dp))

                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = when {
                                    isOttCombinedMode -> "Search Netflix, Prime & Disney+..."
                                    isSingleProviderMode -> "Search in $activeProviderName..."
                                    else -> remoteConfig.label("search_hint", "Search movies, TV series, genres, artist...")
                                },
                                color = zenithColors.textSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { viewModel.onSearchQueryChanged(it) },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = zenithColors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            cursorBrush = SolidColor(accentColor),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (isSearching) {
                        CircularProgressIndicator(
                            color = accentColor,
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                ZenithHaptics.tick(context)
                                viewModel.clearSearch()
                            },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = TablerIcons.X,
                                contentDescription = "Clear",
                                tint = zenithColors.textPrimary.copy(alpha = 0.8f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .liquidGlassSurface(
                        backdrop = homeContentBackdrop,
                        shape = RoundedCornerShape(24.dp),
                        blurRadius = 16.dp,
                        refractionHeight = 10.dp,
                        refractionAmount = 22.dp,
                        surfaceTint = zenithColors.glassSurfaceTint,
                        fallbackTint = zenithColors.glassFallbackTint,
                        highlightAlpha = if (zenithColors.isDark) 0.65f else 0.52f,
                        shadowRadius = if (zenithColors.isDark) 16.dp else 10.dp,
                        shadowAlpha = if (zenithColors.isDark) 0.45f else 0.14f,
                        innerShadowColor = if (zenithColors.isDark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.55f)
                    )
                    .then(
                        if (zenithColors.isDark) Modifier
                        else Modifier.border(0.85.dp, zenithColors.cardBorder.copy(alpha = 0.75f), RoundedCornerShape(24.dp))
                    )
                    .clip(RoundedCornerShape(24.dp))
                    .clickable {
                        ZenithHaptics.click(context)
                        viewModel.clearSearch()
                        showWatchTogetherEntryDialog = true
                    },
                contentAlignment = Alignment.Center
            ) {
                Box {
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = "Watch Together",
                        tint = if (wtRoomState.isActive) Color(0xFF34D399) else zenithColors.textPrimary,
                        modifier = Modifier.size(21.dp)
                    )
                    if (wtRoomState.isActive) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF34D399))
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .liquidGlassSurface(
                        backdrop = homeContentBackdrop,
                        shape = RoundedCornerShape(24.dp),
                        blurRadius = 16.dp,
                        refractionHeight = 10.dp,
                        refractionAmount = 22.dp,
                        surfaceTint = zenithColors.glassSurfaceTint,
                        fallbackTint = zenithColors.glassFallbackTint,
                        highlightAlpha = if (zenithColors.isDark) 0.65f else 0.52f,
                        shadowRadius = if (zenithColors.isDark) 16.dp else 10.dp,
                        shadowAlpha = if (zenithColors.isDark) 0.45f else 0.14f,
                        innerShadowColor = if (zenithColors.isDark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.55f)
                    )
                    .then(
                        if (zenithColors.isDark) Modifier
                        else Modifier.border(0.85.dp, zenithColors.cardBorder.copy(alpha = 0.75f), RoundedCornerShape(24.dp))
                    )
                    .clip(RoundedCornerShape(24.dp))
                    .clickable {
                        ZenithHaptics.click(context)
                        viewModel.clearSearch()
                        onOpenAssistant()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = "Zenith Assistant",
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            }

            // Real-time Global Search Results Overlay (Frosted Liquid Glass Card)
            AnimatedVisibility(
                visible = searchQuery.isNotBlank(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .heightIn(max = 380.dp)
                        .liquidGlassSurface(
                            backdrop = homeContentBackdrop,
                            shape = RoundedCornerShape(20.dp),
                            blurRadius = 20.dp,
                            refractionHeight = 12.dp,
                            refractionAmount = 24.dp,
                            surfaceTint = zenithColors.glassModalTint,
                            fallbackTint = zenithColors.glassModalFallbackTint,
                            highlightAlpha = if (zenithColors.isDark) 0.56f else 0.40f,
                            shadowRadius = 20.dp,
                            shadowAlpha = 0.55f,
                            innerShadowColor = if (zenithColors.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.04f)
                        )
                        .clip(RoundedCornerShape(20.dp))
                ) {
                    if (isSingleProviderMode) {
                        if (providerSearchResults.isEmpty() && !isSearching) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (isOttCombinedMode) {
                                        "No titles found in ${selectedOttPlatform?.serverBrand ?: "Netflix, Prime or Disney+"} for \"$searchQuery\""
                                    } else {
                                        "No titles found in $activeProviderName for \"$searchQuery\""
                                    },
                                    color = Color(0xFFA0A0B0),
                                    fontSize = 13.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(vertical = 8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(providerSearchResults, key = { it.link }) { post ->
                                    val brandLabel = post.durationText?.takeIf { it.isNotBlank() }
                                    SearchResultRow(
                                        title = post.title.ifBlank { brandLabel ?: "Watch" },
                                        subtitle = post.tag?.takeIf { it.isNotBlank() } ?: brandLabel ?: activeProviderName,
                                        posterUrl = post.imageUrl.takeIf { it.isNotBlank() },
                                        rating = 0.0,
                                        badgeText = (brandLabel ?: activeProviderName).take(12).uppercase(),
                                        onClick = {
                                            viewModel.clearSearch()
                                            onVegaPostClick(post)
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                    val hasAnyDefaultResults = genreSearchResults.isNotEmpty() ||
                        artistSearchResults.isNotEmpty() ||
                        movieSearchResults.isNotEmpty() ||
                        tvSearchResults.isNotEmpty() ||
                        relatedMediaSearchResults.isNotEmpty()

                    if (!hasAnyDefaultResults && !isSearching) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No movies, TV series, artists or genres found for \"$searchQuery\"",
                                color = Color(0xFFA0A0B0),
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(vertical = 8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (genreSearchResults.isNotEmpty()) {
                                items(genreSearchResults, key = { "genre_${it.key}" }) { genre ->
                                    SearchFacetRow(
                                        title = genre.displayName,
                                        subtitle = "Browse ${genre.displayName} movies & TV shows",
                                        badgeText = "GENRE",
                                        accentColor = accentColor,
                                        icon = Icons.Default.AutoAwesome,
                                        imageUrl = null,
                                        onClick = {
                                            viewModel.clearSearch()
                                            searchActionScope.launch {
                                                val items = viewModel.loadGenreCollection(genre)
                                                if (items.isNotEmpty()) {
                                                    onOpenCategory("${genre.displayName} • Movies & TV", items)
                                                }
                                            }
                                        }
                                    )
                                }
                            }

                            if (artistSearchResults.isNotEmpty()) {
                                items(artistSearchResults, key = { "artist_${it.id}" }) { artist ->
                                    SearchFacetRow(
                                        title = artist.name,
                                        subtitle = artist.knownForSummary,
                                        badgeText = "ARTIST",
                                        accentColor = Color(0xFFAB47BC),
                                        icon = Icons.Default.Person,
                                        imageUrl = artist.fullProfileUrl,
                                        onClick = {
                                            viewModel.clearSearch()
                                            searchActionScope.launch {
                                                val items = viewModel.loadArtistCollection(artist)
                                                if (items.isNotEmpty()) {
                                                    onOpenCategory(artist.name, items)
                                                }
                                            }
                                        }
                                    )
                                }
                            }

                            items(movieSearchResults, key = { "sr_mv_${it.id}" }) { movie ->
                                SearchResultRow(
                                    title = movie.title,
                                    subtitle = "${movie.releaseDate?.take(4) ?: "Movie"} • Movie",
                                    posterUrl = movie.fullPosterUrl,
                                    rating = movie.voteAverage,
                                    badgeText = "MOVIE",
                                    onClick = {
                                        viewModel.clearSearch()
                                        onMovieClick(movie.id)
                                    }
                                )
                            }

                            items(tvSearchResults, key = { "sr_tv_${it.id}" }) { tv ->
                                SearchResultRow(
                                    title = tv.name,
                                    subtitle = "${tv.firstAirDate?.take(4) ?: "TV"} • TV Series",
                                    posterUrl = tv.fullPosterUrl,
                                    rating = tv.voteAverage,
                                    badgeText = "TV",
                                    onClick = {
                                        viewModel.clearSearch()
                                        onTvClick(tv.id)
                                    }
                                )
                            }

                            if (relatedMediaSearchResults.isNotEmpty()) {
                                item(key = "sr_related_header") {
                                    Text(
                                        text = relatedMediaHeader ?: "Related Titles",
                                        color = zenithColors.textSecondary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                    )
                                }
                                items(relatedMediaSearchResults, key = { "sr_rel_${it.uniqueKey}" }) { item ->
                                    SearchResultRow(
                                        title = item.title,
                                        subtitle = "${item.releaseDate?.take(4) ?: if (item.isTv) "TV" else "Movie"} • ${if (item.isTv) "TV Series" else "Movie"}",
                                        posterUrl = item.fullPosterUrl,
                                        rating = item.voteAverage,
                                        badgeText = if (item.isTv) "TV" else "MOVIE",
                                        onClick = {
                                            viewModel.clearSearch()
                                            if (item.isTv) onTvClick(item.id) else onMovieClick(item.id)
                                        }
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

        // Modal popup for Resume / Start Over
        resumeTargetItem?.let { targetItem ->
            ResumeOrStartOverDialog(
                item = targetItem,
                backdrop = homeContentBackdrop,
                onDismiss = { resumeTargetItem = null },
                onResume = {
                    val item = targetItem
                    resumeTargetItem = null
                    launchWatchHistoryPlayback(item, item.lastPositionMs)
                },
                onStartOver = {
                    val item = targetItem
                    resumeTargetItem = null
                    launchWatchHistoryPlayback(item, 0L)
                }
            )
        }

        if (showWatchTogetherEntryDialog) {
            com.oam.zenithmovies.ui.screens.player.WatchTogetherEntryDialog(
                backdrop = homeContentBackdrop,
                onRoomJoined = { media ->
                    watchTogetherManager.requestLaunchForGuest(media)
                },
                onDismiss = { showWatchTogetherEntryDialog = false }
            )
        }

        // Long-press Liquid Glass Poster Quick Menu
        com.oam.zenithmovies.ui.common.PosterQuickMenuHost(
            target = quickMenuTarget,
            backdrop = homeContentBackdrop,
            onDismiss = { quickMenuTarget = null },
            onViewDetails = { target ->
                val wp = target.watchProgressItem
                val vp = target.vegaPost
                when {
                    wp != null -> openWatchHistoryInfo(wp)
                    vp != null -> onVegaPostClick(vp)
                    target.tmdbId > 0 -> if (target.isTv) onTvClick(target.tmdbId) else onMovieClick(target.tmdbId)
                }
            },
            onRemoveFromContinueWatching = { wp ->
                watchProgressRepo.clearProgressItem(wp)
            }
        )
    }
}

@Composable
private fun HomeModeTransitionEffectOverlay(
    progress: Float,
    isOttMode: Boolean,
    backdrop: com.kyant.backdrop.Backdrop,
    accentColor: Color
) {
    val zenithColors = ZenithTheme.colors
    // Bell-shaped envelope for quick rise & smooth silk fade
    val envelope = kotlin.math.sin((1f - progress) * Math.PI).toFloat().coerceIn(0f, 1f)
    val badgeScale = lerp(0.88f, 1.02f, 1f - progress)
    val badgeShape = RoundedCornerShape(28.dp)

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .zIndex(8f)
            .graphicsLayer { alpha = envelope }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.20f),
                            Color.Black.copy(alpha = 0.34f),
                            accentColor.copy(alpha = 0.14f)
                        )
                    )
                )
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .graphicsLayer {
                    scaleX = badgeScale
                    scaleY = badgeScale
                }
                .liquidGlassSurface(
                    backdrop = backdrop,
                    shape = badgeShape,
                    blurRadius = 18.dp,
                    refractionHeight = 12.dp,
                    refractionAmount = 22.dp,
                    surfaceTint = zenithColors.glassSurfaceTint,
                    fallbackTint = zenithColors.glassFallbackTint,
                    highlightAlpha = if (zenithColors.isDark) 0.72f else 0.50f,
                    shadowRadius = 24.dp,
                    shadowAlpha = if (zenithColors.isDark) 0.55f else 0.18f,
                    innerShadowColor = accentColor.copy(alpha = 0.28f)
                )
                .border(BorderStroke(1.2.dp, accentColor.copy(alpha = 0.65f)), badgeShape)
                .padding(horizontal = 20.dp, vertical = 13.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.22f))
                    .border(1.dp, accentColor.copy(alpha = 0.55f), CircleShape)
            ) {
                Icon(
                    imageVector = TablerIcons.DeviceTv,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column {
                Text(
                    text = if (isOttMode) "OTT Mode" else "Default Mode",
                    color = zenithColors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (isOttMode) "Netflix · Prime Video · Disney+" else "Unified TMDB Multi-Cloud",
                    color = zenithColors.textSecondary,
                    fontSize = 11.5.sp
                )
            }
        }
    }
}

@Composable
private fun SearchFacetRow(
    title: String,
    subtitle: String,
    badgeText: String,
    accentColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    imageUrl: String?,
    onClick: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                ZenithHaptics.click(context)
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = imageUrl,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF202028))
                    .border(1.dp, accentColor.copy(alpha = 0.45f), CircleShape)
            )
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.16f))
                    .border(1.dp, accentColor.copy(alpha = 0.42f), CircleShape)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = ZenithTheme.colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = ZenithTheme.colors.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Surface(
            shape = RoundedCornerShape(4.dp),
            color = accentColor.copy(alpha = 0.18f)
        ) {
            Text(
                text = badgeText,
                color = accentColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun SearchResultRow(
    title: String,
    subtitle: String,
    posterUrl: String?,
    rating: Double,
    badgeText: String,
    onClick: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                ZenithHaptics.click(context)
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = posterUrl,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = 38.dp, height = 54.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF202028))
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = ZenithTheme.colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = ZenithTheme.colors.textSecondary,
                fontSize = 12.sp
            )
        }

        Surface(
            shape = RoundedCornerShape(4.dp),
            color = if (badgeText == "MOVIE") ZenithTheme.colors.accentSoft else Color(0xFF2196F3).copy(alpha = 0.2f)
        ) {
            Text(
                text = badgeText,
                color = if (badgeText == "MOVIE") ZenithTheme.colors.accent else Color(0xFF64B5F6),
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }
    }
}

/**
 * 1. Hero Section — Top Trending Movies & TV Series Banner
 */
@Composable
private fun StickySheetRowContainer(
    immersiveStickyScroll: Boolean,
    sheetSurfaceAlpha: Float,
    collapseProgress: Float,
    showFeatherCap: Boolean,
    contentModifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val body: @Composable () -> Unit = {
        if (contentModifier != Modifier) {
            Box(modifier = contentModifier) { content() }
        } else {
            content()
        }
    }
    if (!immersiveStickyScroll) {
        body()
        return
    }
    val zenithColors = ZenithTheme.colors
    val sheetCorner = (22f * (1f - (collapseProgress * 0.5f).coerceIn(0f, 1f))).dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(2f)
            .let { mod ->
                if (showFeatherCap) {
                    val shape = RoundedCornerShape(topStart = sheetCorner, topEnd = sheetCorner)
                    mod
                        .clip(shape)
                        .background(zenithColors.background.copy(alpha = sheetSurfaceAlpha), shape)
                } else {
                    mod.background(zenithColors.background.copy(alpha = sheetSurfaceAlpha))
                }
            }
    ) {
        if (showFeatherCap && sheetSurfaceAlpha > 0.05f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                zenithColors.textPrimary.copy(alpha = 0.06f * sheetSurfaceAlpha),
                                Color.Transparent
                            )
                        )
                    )
            )
        }
        body()
    }
}

@Composable
private fun HeroAnimatedIndicatorDots(
    count: Int,
    activeIndex: Int,
    activeProgress: Float,
    accentColor: Color,
    performanceMode: Boolean,
    inactiveColor: Color = Color.White.copy(alpha = 0.32f),
    onSelectIndex: (Int) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until count) {
            val isSelected = i == activeIndex
            val dotWidth by animateDpAsState(
                targetValue = if (isSelected) (if (performanceMode) 18.dp else 26.dp) else 6.dp,
                animationSpec = if (performanceMode) {
                    snap()
                } else {
                    spring(dampingRatio = 0.65f, stiffness = 380f)
                },
                label = "HeroDotWidth_$i"
            )
            val trackColor by animateColorAsState(
                targetValue = if (isSelected) accentColor.copy(alpha = 0.32f) else inactiveColor,
                animationSpec = if (performanceMode) snap() else tween(260),
                label = "HeroDotColor_$i"
            )
            Box(
                modifier = Modifier
                    .height(6.dp)
                    .width(dotWidth)
                    .clip(CircleShape)
                    .background(if (isSelected && performanceMode) accentColor else trackColor)
                    .clickable { onSelectIndex(i) }
            ) {
                if (isSelected && !performanceMode) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(activeProgress.coerceIn(0.16f, 1f))
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                }
            }
        }
    }
}

private fun heroPosterTransition(performanceMode: Boolean): androidx.compose.animation.ContentTransform {
    if (performanceMode) {
        return EnterTransition.None togetherWith ExitTransition.None
    }
    val enter = scaleIn(
        initialScale = 1.08f,
        animationSpec = tween(durationMillis = 720, easing = FastOutSlowInEasing)
    ) + fadeIn(animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing))
    val exit = scaleOut(
        targetScale = 1.02f,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
    ) + fadeOut(animationSpec = tween(durationMillis = 520))
    return enter.togetherWith(exit)
}

private fun heroDetailsTransition(performanceMode: Boolean): androidx.compose.animation.ContentTransform {
    if (performanceMode) {
        return EnterTransition.None togetherWith ExitTransition.None
    }
    val enter = slideInVertically(
        animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing),
        initialOffsetY = { 22 }
    ) + fadeIn(animationSpec = tween(durationMillis = 440))
    val exit = slideOutVertically(
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        targetOffsetY = { -14 }
    ) + fadeOut(animationSpec = tween(durationMillis = 220))
    return enter.togetherWith(exit)
}

@Composable
private fun Modifier.heroHorizontalSwipe(
    itemCount: Int,
    currentIndex: Int,
    onIndexChanged: (Int) -> Unit
): Modifier {
    if (itemCount <= 1) return this
    val latestIndex by rememberUpdatedState(currentIndex)
    val latestOnIndexChanged by rememberUpdatedState(onIndexChanged)
    return pointerInput(itemCount) {
        var dragAccumX = 0f
        var consumed = false
        detectHorizontalDragGestures(
            onDragStart = {
                dragAccumX = 0f
                consumed = false
            },
            onHorizontalDrag = { change, dragAmount ->
                dragAccumX += dragAmount
                if (!consumed && kotlin.math.abs(dragAccumX) > 72f) {
                    consumed = true
                    change.consume()
                    val step = if (dragAccumX < 0f) 1 else -1
                    val next = (latestIndex + step + itemCount) % itemCount
                    latestOnIndexChanged(next)
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HeroBannerSection(
    items: List<HeroBannerItem>,
    accentColor: Color = ZenithTheme.colors.accent,
    showPlayButton: Boolean = true,
    playLabel: String = "Play",
    ambientEnabled: Boolean = false,
    onActiveImageChanged: (String?) -> Unit = {},
    onPlayClick: (HeroBannerItem) -> Unit
) {
    if (items.isEmpty()) return

    val context = androidx.compose.ui.platform.LocalContext.current
    val performanceMode = ZenithTheme.colors.performanceMode
    var activeIndex by remember(items.size) { mutableIntStateOf(0) }
    val safeIndex = activeIndex.coerceIn(0, items.lastIndex)
    val activeItem = items[safeIndex]
    val heroSlideProgress = remember { Animatable(0f) }

    LaunchedEffect(safeIndex, items) {
        onActiveImageChanged(activeItem.fullBackdropUrl ?: activeItem.fullPosterUrl)
    }

    // Smooth 5-second auto-advance synced directly with the active indicator dot sweep
    LaunchedEffect(safeIndex, items.size, performanceMode) {
        if (items.size > 1 && !performanceMode) {
            heroSlideProgress.snapTo(0f)
            heroSlideProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 5000, easing = LinearEasing)
            )
            activeIndex = (safeIndex + 1) % items.size
        } else {
            heroSlideProgress.snapTo(1f)
        }
    }

    val isDarkHero = ZenithTheme.colors.isDark
    val heroCardShape = RoundedCornerShape(26.dp)
    val heroPageBackdrop = rememberLayerBackdrop()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isDarkHero) {
                    Modifier.height(510.dp)
                } else {
                    Modifier
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 10.dp)
                        .height(445.dp)
                        .shadow(
                            elevation = 16.dp,
                            shape = heroCardShape,
                            ambientColor = Color(0xFF0E1428).copy(alpha = 0.22f),
                            spotColor = Color(0xFF0E1428).copy(alpha = 0.22f)
                        )
                        .clip(heroCardShape)
                        .border(1.dp, Color.White.copy(alpha = 0.72f), heroCardShape)
                }
            )
            .heroHorizontalSwipe(
                itemCount = items.size,
                currentIndex = safeIndex,
                onIndexChanged = { next ->
                    ZenithHaptics.tick(context)
                    activeIndex = next
                }
            )
            .clickable { onPlayClick(activeItem) }
    ) {
        // Fixed LayerBackdrop container: only the poster artwork inside cross-dissolves; scrims stay stationary
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(heroPageBackdrop)
        ) {
            AnimatedContent(
                targetState = safeIndex,
                transitionSpec = { heroPosterTransition(performanceMode) },
                label = "DefaultHeroPosterTransition",
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val slideItem = items[page]
                AsyncImage(
                    model = slideItem.fullBackdropUrl ?: slideItem.fullPosterUrl,
                    contentDescription = slideItem.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .heroAmbientEdgeFade(ambientEnabled && isDarkHero)
                )
            }

            // Fixed Top Status Bar Gradient Scrim (Dark Mode full-bleed only; Light Mode sits below status bar)
            if (isDarkHero) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.9f),
                                    Color.Black.copy(alpha = 0.5f),
                                    Color.Transparent
                                )
                            )
                        )
                )
            }

            // Fixed Bottom Cinematic Fade-to-Black / Contained Card Scrim
            HeroBottomAmbientScrim(
                ambientEnabled = ambientEnabled,
                containedCardScrim = !isDarkHero
            )
        }

        // Fixed Hero Overlay Frame: only text details transition smoothly; Play pill & dots remain stationary
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp)
        ) {
            AnimatedContent(
                targetState = safeIndex,
                transitionSpec = { heroDetailsTransition(performanceMode) },
                label = "DefaultHeroDetailsTransition",
                modifier = Modifier.fillMaxWidth()
            ) { page ->
                val item = items[page]
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Branding Tagline
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = accentColor,
                            shape = RoundedCornerShape(2.dp),
                            modifier = Modifier.size(width = 10.dp, height = 14.dp)
                        ) {}
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (item.isTv) "SERIES" else "FILM",
                            color = Color(0xFFB0B0B0),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Real Official Title Logo (with theatrical fallback)
                    com.oam.zenithmovies.ui.common.OfficialMovieLogoTitle(
                        title = item.title,
                        logoUrl = item.logoUrl,
                        maxLogoHeight = 82.dp,
                        maxLogoWidth = 275.dp
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    // Metadata Row: Genre • Year • Runtime/Seasons • 4K
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val genresText = item.genres?.take(2)?.joinToString(" • ") { it.name }
                            ?: if (item.isTv) "Series" else "Cinema"
                        val durationOrSeasons = if (item.isTv) {
                            val seasons = item.seasonsCount ?: 1
                            if (seasons > 1) "$seasons Seasons" else "1 Season"
                        } else {
                            formatRuntime(item.runtimeMinutes)
                        }
                        Text(
                            text = "$genresText • ${item.releaseDate?.take(4) ?: "2026"} • $durationOrSeasons",
                            color = Color(0xFFCCCCCC),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )

                        Surface(
                            color = Color(0x33FFFFFF),
                            shape = RoundedCornerShape(3.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x66FFFFFF)),
                            modifier = Modifier.padding(start = 2.dp)
                        ) {
                            Text(
                                text = "4K",
                                color = Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (!item.overview.isNullOrBlank()) {
                        Text(
                            text = item.overview,
                            color = Color(0xFFB0B0B0),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Fixed Bottom Row: stationary Liquid Glass Play button + animated elastic dots
            val isHeroUnreleased = activeItem.isUnreleased()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (showPlayButton) Arrangement.SpaceBetween else Arrangement.End
            ) {
                if (showPlayButton) {
                    val useLightCardWhitePill = !isDarkHero && !isHeroUnreleased
                    LiquidGlassPillButton(
                        backdrop = heroPageBackdrop,
                        onClick = {
                            ZenithHaptics.click(context)
                            onPlayClick(activeItem)
                        },
                        isPrimaryGlass = !isHeroUnreleased,
                        surfaceTint = when {
                            useLightCardWhitePill -> Color.White.copy(alpha = 0.94f)
                            !isDarkHero && isHeroUnreleased -> Color(0xFF141824).copy(alpha = 0.86f)
                            isDarkHero && !isHeroUnreleased -> Color.White.copy(alpha = 0.24f)
                            else -> Color(0xFF1C1E2B).copy(alpha = 0.56f)
                        },
                        fallbackTint = when {
                            useLightCardWhitePill -> Color.White
                            !isDarkHero && isHeroUnreleased -> Color(0xFF141824).copy(alpha = 0.94f)
                            isDarkHero && !isHeroUnreleased -> Color.White.copy(alpha = 0.26f)
                            else -> Color(0xFF1E202C).copy(alpha = 0.90f)
                        },
                        shape = RoundedCornerShape(24.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 11.dp)
                    ) {
                        val contentColor = if (useLightCardWhitePill) Color(0xFF0E111A) else Color.White
                        Icon(
                            imageVector = if (isHeroUnreleased) Icons.Default.Schedule else TablerIcons.PlayerPlay,
                            contentDescription = null,
                            tint = if (isHeroUnreleased) accentColor else contentColor,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(7.dp))
                        Text(
                            text = if (isHeroUnreleased) "Coming Soon" else playLabel,
                            color = contentColor,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                HeroAnimatedIndicatorDots(
                    count = items.size,
                    activeIndex = safeIndex,
                    activeProgress = heroSlideProgress.value,
                    accentColor = accentColor,
                    performanceMode = performanceMode,
                    inactiveColor = if (isDarkHero) Color.White.copy(alpha = 0.32f) else Color.White.copy(alpha = 0.48f),
                    onSelectIndex = { idx ->
                        ZenithHaptics.tick(context)
                        activeIndex = idx
                    }
                )
            }
        }
    }
}

@Composable
private fun RemotePromoBannerCard(
    banner: RemotePromoBanner,
    defaultAccent: Color,
    onClick: (tmdbId: Int, isTv: Boolean) -> Unit
) {
    val bannerAccent = remember(banner.accentHex, defaultAccent) {
        RemoteUiConfig.parseSafeHexColor(banner.accentHex) ?: defaultAccent
    }
    val hasActionTarget = banner.tmdbId != null && banner.tmdbId > 0

    val zenithColors = ZenithTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (hasActionTarget) {
                    Modifier.clickable { onClick(banner.tmdbId!!, banner.isTv) }
                } else {
                    Modifier
                }
            ),
        shape = RoundedCornerShape(16.dp),
        color = zenithColors.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, bannerAccent.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            bannerAccent.copy(alpha = 0.16f),
                            zenithColors.surface
                        )
                    )
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (banner.title.isNotBlank()) {
                    Text(
                        text = banner.title,
                        color = zenithColors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (banner.message.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = banner.message,
                        color = zenithColors.textSecondary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }
            if (hasActionTarget && banner.ctaLabel.isNotBlank()) {
                Spacer(modifier = Modifier.width(12.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = bannerAccent
                ) {
                    Text(
                        text = banner.ctaLabel,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}

/**
 * On-Device "For You" AI Recommendation & Mood Engine carousel.
 */
@Composable
private fun OnDeviceRecommendationRow(
    recommendations: List<com.oam.zenithmovies.ai.RecommendedTitle>,
    selectedMood: com.oam.zenithmovies.ai.MoodVibe,
    timeMoodBadge: String,
    accentColor: Color = ZenithTheme.colors.accent,
    scrollAnimConfig: EffectiveScrollAnimationConfig = rememberEffectiveScrollAnimationConfig(),
    onSelectMood: (com.oam.zenithmovies.ai.MoodVibe) -> Unit,
    onSeeAllClick: () -> Unit,
    onItemClick: (HomeMediaItem) -> Unit,
    onItemLongClick: (HomeMediaItem) -> Unit = {}
) {
    if (recommendations.isEmpty()) return
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val rowListState = rememberLazyListState()
    val rowMotion = rememberScrollMotionState(rowListState.isScrollInProgress, scrollAnimConfig.enabled)
    val badgeLabel = if (selectedMood == com.oam.zenithmovies.ai.MoodVibe.AUTO) {
        timeMoodBadge
    } else {
        selectedMood.badgeTitle
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    ZenithHaptics.tick(context, isNav = true)
                    onSeeAllClick()
                }
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "For You",
                    color = zenithColors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.2.sp
                )
                Icon(
                    imageVector = TablerIcons.ChevronRight,
                    contentDescription = "See All",
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = accentColor.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.40f))
            ) {
                Text(
                    text = badgeLabel,
                    color = zenithColors.textPrimary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Interactive Mood Selector Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(com.oam.zenithmovies.ai.MoodVibe.entries, key = { it.id }) { vibe ->
                val isSelected = vibe == selectedMood
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isSelected) accentColor.copy(alpha = 0.24f) else zenithColors.chipUnselected,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isSelected) accentColor.copy(alpha = 0.85f) else zenithColors.chipBorder
                    ),
                    modifier = Modifier.clickable {
                        ZenithHaptics.tick(context)
                        onSelectMood(vibe)
                    }
                ) {
                    Text(
                        text = vibe.label,
                        color = if (isSelected) zenithColors.textPrimary else zenithColors.textSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyRow(
            state = rowListState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(
                count = recommendations.size,
                key = { index -> "ai_${recommendations[index].item.uniqueKey}" }
            ) { index ->
                val rec = recommendations[index]
                Box(
                    modifier = Modifier.animatedHorizontalCard(
                        listState = rowListState,
                        itemKey = "ai_${rec.item.uniqueKey}",
                        itemIndex = index,
                        motionState = rowMotion,
                        enabled = scrollAnimConfig.enabled,
                        style = scrollAnimConfig.style
                    )
                ) {
                    Column(modifier = Modifier.width(120.dp)) {
                        HomeMediaPosterCard(
                            item = rec.item,
                            isTop10 = false,
                            cardWidth = 120.dp,
                            onClick = { onItemClick(rec.item) },
                            onLongClick = { onItemLongClick(rec.item) }
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = rec.reason,
                            color = zenithColors.textSecondary.copy(alpha = 0.85f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dynamic "Because You Watched <Title>" collaborative AI row anchored to the user's
 * most engaging recent Movie or TV Series across Default or OTT Mode.
 */
@Composable
private fun BecauseYouWatchedRow(
    section: com.oam.zenithmovies.ai.BecauseYouWatchedSection,
    accentColor: Color = ZenithTheme.colors.accent,
    scrollAnimConfig: EffectiveScrollAnimationConfig = rememberEffectiveScrollAnimationConfig(),
    onSeeAllClick: () -> Unit,
    onItemClick: (HomeMediaItem) -> Unit,
    onItemLongClick: (HomeMediaItem) -> Unit = {}
) {
    if (section.items.isEmpty()) return
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val rowListState = rememberLazyListState()
    val rowMotion = rememberScrollMotionState(rowListState.isScrollInProgress, scrollAnimConfig.enabled)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    ZenithHaptics.tick(context, isNav = true)
                    onSeeAllClick()
                }
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Because you watched ${section.anchorTitle}",
                    color = zenithColors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = TablerIcons.ChevronRight,
                    contentDescription = "See All",
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        LazyRow(
            state = rowListState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(
                count = section.items.size,
                key = { index -> "byw_${section.items[index].item.uniqueKey}" }
            ) { index ->
                val rec = section.items[index]
                Box(
                    modifier = Modifier.animatedHorizontalCard(
                        listState = rowListState,
                        itemKey = "byw_${rec.item.uniqueKey}",
                        itemIndex = index,
                        motionState = rowMotion,
                        enabled = scrollAnimConfig.enabled,
                        style = scrollAnimConfig.style
                    )
                ) {
                    Column(modifier = Modifier.width(120.dp)) {
                        HomeMediaPosterCard(
                            item = rec.item,
                            isTop10 = false,
                            cardWidth = 120.dp,
                            onClick = { onItemClick(rec.item) },
                            onLongClick = { onItemLongClick(rec.item) }
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = rec.reason,
                            color = zenithColors.textSecondary.copy(alpha = 0.85f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Reusable Horizontal Category Carousel supporting mixed Movies and TV Series.
 */
@Composable
private fun MediaCategoryRow(
    title: String,
    items: List<HomeMediaItem>,
    showTop10Badges: Boolean = false,
    accentColor: Color = ZenithTheme.colors.accent,
    scrollAnimConfig: EffectiveScrollAnimationConfig = rememberEffectiveScrollAnimationConfig(),
    onSeeAllClick: () -> Unit,
    onItemClick: (HomeMediaItem) -> Unit,
    onItemLongClick: (HomeMediaItem) -> Unit = {}
) {
    if (items.isEmpty()) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val rowListState = rememberLazyListState()
    val rowMotion = rememberScrollMotionState(rowListState.isScrollInProgress, scrollAnimConfig.enabled)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        // Section Header with Chevron
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    ZenithHaptics.tick(context, isNav = true)
                    onSeeAllClick()
                }
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = ZenithTheme.colors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = TablerIcons.ChevronRight,
                contentDescription = "See All",
                tint = accentColor,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Horizontal Row of Poster Cards
        LazyRow(
            state = rowListState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(
                count = items.size,
                key = { index -> items[index].uniqueKey }
            ) { index ->
                val item = items[index]
                Box(
                    modifier = Modifier.animatedHorizontalCard(
                        listState = rowListState,
                        itemKey = item.uniqueKey,
                        itemIndex = index,
                        motionState = rowMotion,
                        enabled = scrollAnimConfig.enabled,
                        style = scrollAnimConfig.style
                    )
                ) {
                    HomeMediaPosterCard(
                        item = item,
                        isTop10 = showTop10Badges && index < 10,
                        cardWidth = 120.dp,
                        onClick = { onItemClick(item) },
                        onLongClick = { onItemLongClick(item) }
                    )
                }
            }
        }
    }
}

private fun formatRuntime(minutes: Int?): String {
    if (minutes == null || minutes <= 0) return "2h 10m"
    val hours = minutes / 60
    val remMinutes = minutes % 60
    return if (hours > 0) "${hours}h ${remMinutes}m" else "${remMinutes}m"
}

@Composable
private fun ContinueWatchingRow(
    items: List<WatchProgressItem>,
    scrollAnimConfig: EffectiveScrollAnimationConfig = rememberEffectiveScrollAnimationConfig(),
    onInfoClick: (WatchProgressItem) -> Unit,
    onCardClick: (WatchProgressItem) -> Unit,
    onCardLongClick: (WatchProgressItem) -> Unit = {}
) {
    val rowListState = rememberLazyListState()
    val rowMotion = rememberScrollMotionState(rowListState.isScrollInProgress, scrollAnimConfig.enabled)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Continue Watching",
                color = ZenithTheme.colors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        LazyRow(
            state = rowListState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                count = items.size,
                key = { idx -> WatchProgressRepository.itemStorageKey(items[idx]) }
            ) { idx ->
                val item = items[idx]
                Box(
                    modifier = Modifier.animatedHorizontalCard(
                        listState = rowListState,
                        itemKey = WatchProgressRepository.itemStorageKey(item),
                        itemIndex = idx,
                        motionState = rowMotion,
                        enabled = scrollAnimConfig.enabled,
                        style = scrollAnimConfig.style
                    )
                ) {
                    ContinueWatchingCard(
                        item = item,
                        onInfoClick = { onInfoClick(item) },
                        onCardClick = { onCardClick(item) },
                        onLongClick = { onCardLongClick(item) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContinueWatchingCard(
    item: WatchProgressItem,
    onInfoClick: () -> Unit,
    onCardClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(
        modifier = Modifier
            .width(135.dp)
            .combinedClickable(
                onClick = {
                    ZenithHaptics.click(context)
                    onCardClick()
                },
                onLongClick = onLongClick?.let { longPress ->
                    {
                        ZenithHaptics.heavyClick(context)
                        longPress()
                    }
                }
            )
    ) {
        val cardPosterBackdrop = rememberLayerBackdrop()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ZenithTheme.colors.surfaceVariant)
        ) {
            // Capture Poster + Bottom Scrim into cardPosterBackdrop for glass Play/Info badges
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(cardPosterBackdrop)
            ) {
                // Poster / Backdrop Image
                AsyncImage(
                    model = item.posterUrl ?: item.backdropUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                // Bottom Gradient Scrim
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.7f)
                                )
                            )
                        )
                )
            }

            // Liquid Glass Play badge in center
            LiquidGlassCircleBadge(
                icon = TablerIcons.PlayerPlay,
                contentDescription = "Resume",
                backdrop = cardPosterBackdrop,
                size = 38.dp,
                iconSize = 19.dp,
                modifier = Modifier.align(Alignment.Center)
            )

            // Liquid Glass "i" (Info) Button in top-right corner
            LiquidGlassIconButton(
                icon = TablerIcons.InfoCircle,
                contentDescription = "Details",
                backdrop = cardPosterBackdrop,
                onClick = {
                    ZenithHaptics.click(context)
                    onInfoClick()
                },
                size = 34.dp,
                iconSize = 18.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            )

            // Watched Progress Bar at bottom of poster
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Color(0xFF2E2E3C))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(item.progressFraction)
                        .fillMaxHeight()
                        .background(ZenithTheme.colors.accent)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Title
        Text(
            text = item.title,
            color = ZenithTheme.colors.textPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        // Remaining time / Episode tag
        val subtitle = if (item.isTv) "S${item.season}:E${item.episode} • ${item.formattedRemainingTime}" else item.formattedRemainingTime
        Text(
            text = subtitle,
            color = ZenithTheme.colors.textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ResumeOrStartOverDialog(
    item: WatchProgressItem,
    backdrop: com.kyant.backdrop.backdrops.LayerBackdrop? = null,
    onDismiss: () -> Unit,
    onResume: () -> Unit,
    onStartOver: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val zenithColors = ZenithTheme.colors
    com.oam.zenithmovies.ui.common.LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        shape = RoundedCornerShape(20.dp),
        overlayPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        blurRadius = 22.dp,
        refractionHeight = 14.dp,
        refractionAmount = 26.dp,
        surfaceTint = zenithColors.glassModalTint,
        fallbackTint = zenithColors.glassModalFallbackTint,
        cardModifier = Modifier.fillMaxWidth()
    ) { dialogGlassBackdrop ->
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top header with close icon
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (item.isTv) "CONTINUE TV SHOW" else "CONTINUE MOVIE",
                    color = zenithColors.textSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                IconButton(
                    onClick = {
                        ZenithHaptics.click(context)
                        onDismiss()
                    },
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = zenithColors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Title
            Text(
                text = item.title,
                color = zenithColors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (item.isTv) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Season ${item.season}, Episode ${item.episode}${item.episodeTitle?.let { " • $it" } ?: ""}",
                    color = zenithColors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Progress Info Box
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(zenithColors.surfaceElevated.copy(alpha = if (zenithColors.isDark) 0.72f else 0.76f), RoundedCornerShape(10.dp))
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Stopped at ${item.formattedPosition}",
                        color = zenithColors.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = item.formattedRemainingTime,
                        color = zenithColors.textSecondary,
                        fontSize = 12.sp
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(zenithColors.divider)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(item.progressFraction)
                            .fillMaxHeight()
                            .background(zenithColors.accent)
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Column(modifier = Modifier.fillMaxWidth()) {
                // 1. Resume Button (Luminous Liquid Glass)
                LiquidGlassPillButton(
                    backdrop = dialogGlassBackdrop,
                    onClick = {
                        ZenithHaptics.click(context)
                        onResume()
                    },
                    isPrimaryGlass = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Icon(
                        imageVector = TablerIcons.PlayerPlay,
                        contentDescription = "Resume",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Resume (${item.formattedPosition})",
                        color = Color.White,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 2. Start Over Button (Liquid Glass)
                LiquidGlassPillButton(
                    backdrop = dialogGlassBackdrop,
                    onClick = {
                        ZenithHaptics.click(context)
                        onStartOver()
                    },
                    isPrimaryGlass = false,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Icon(
                        imageVector = TablerIcons.Refresh,
                        contentDescription = "Start Over",
                        tint = zenithColors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Start Over from Beginning",
                        color = zenithColors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

private fun resolveHeroArtworkUrl(post: VegaPost): String? {
    val primary = post.imageUrl.takeIf { it.isNotBlank() }
    val backdrop = post.backdropUrl?.takeIf { it.isNotBlank() }
    return if (primary != null && !OttMirrorClient.isLowResMirrorUrl(primary)) {
        primary
    } else {
        backdrop ?: primary
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VegaProviderHeroSection(
    posts: List<VegaPost>,
    providerName: String,
    accentColor: Color = ZenithTheme.colors.accent,
    showPlayButton: Boolean = true,
    playLabel: String = "Play",
    ambientEnabled: Boolean = false,
    onActiveImageChanged: (String?) -> Unit = {},
    onPlayClick: (VegaPost) -> Unit
) {
    if (posts.isEmpty()) return
    val context = LocalContext.current
    val providerPerformanceMode = ZenithTheme.colors.performanceMode
    var activeIndex by remember(posts.size) { mutableIntStateOf(0) }
    val safeIndex = activeIndex.coerceIn(0, posts.lastIndex)
    val activePost = posts[safeIndex]
    val heroSlideProgress = remember { Animatable(0f) }

    LaunchedEffect(safeIndex, posts) {
        onActiveImageChanged(resolveHeroArtworkUrl(activePost))
    }

    LaunchedEffect(safeIndex, posts.size, providerPerformanceMode) {
        if (posts.size > 1 && !providerPerformanceMode) {
            heroSlideProgress.snapTo(0f)
            heroSlideProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 5000, easing = LinearEasing)
            )
            activeIndex = (safeIndex + 1) % posts.size
        } else {
            heroSlideProgress.snapTo(1f)
        }
    }

    val isDarkHero = ZenithTheme.colors.isDark
    val heroCardShape = RoundedCornerShape(26.dp)
    val heroPageBackdrop = rememberLayerBackdrop()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isDarkHero) {
                    Modifier.height(500.dp)
                } else {
                    Modifier
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 10.dp)
                        .height(440.dp)
                        .shadow(
                            elevation = 16.dp,
                            shape = heroCardShape,
                            ambientColor = Color(0xFF0E1428).copy(alpha = 0.22f),
                            spotColor = Color(0xFF0E1428).copy(alpha = 0.22f)
                        )
                        .clip(heroCardShape)
                        .border(1.dp, Color.White.copy(alpha = 0.72f), heroCardShape)
                }
            )
            .heroHorizontalSwipe(
                itemCount = posts.size,
                currentIndex = safeIndex,
                onIndexChanged = { next ->
                    ZenithHaptics.tick(context)
                    activeIndex = next
                }
            )
            .clickable { onPlayClick(activePost) }
    ) {
        // Fixed LayerBackdrop container: only the poster artwork inside cross-dissolves
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(heroPageBackdrop)
        ) {
            AnimatedContent(
                targetState = safeIndex,
                transitionSpec = { heroPosterTransition(providerPerformanceMode) },
                label = "OttHeroPosterTransition",
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val post = posts[page]
                val heroArtUrl = remember(post.link, post.imageUrl, post.backdropUrl) {
                    resolveHeroArtworkUrl(post)
                }
                AsyncImage(
                    model = heroArtUrl,
                    contentDescription = post.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .heroAmbientEdgeFade(ambientEnabled && isDarkHero)
                )
            }

            if (isDarkHero) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.9f),
                                    Color.Black.copy(alpha = 0.5f),
                                    Color.Transparent
                                )
                            )
                        )
                )
            }
            HeroBottomAmbientScrim(
                ambientEnabled = ambientEnabled,
                containedCardScrim = !isDarkHero
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp)
        ) {
            AnimatedContent(
                targetState = safeIndex,
                transitionSpec = { heroDetailsTransition(providerPerformanceMode) },
                label = "OttHeroDetailsTransition",
                modifier = Modifier.fillMaxWidth()
            ) { page ->
                val post = posts[page]
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val cardBrand = post.durationText?.takeIf { it.isNotBlank() } ?: providerName
                        Surface(
                            color = accentColor,
                            shape = RoundedCornerShape(2.dp),
                            modifier = Modifier.size(width = 10.dp, height = 14.dp)
                        ) {}
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = cardBrand.uppercase(),
                            color = Color(0xFFD0D0DA),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = post.title.ifBlank {
                            post.durationText?.takeIf { it.isNotBlank() } ?: providerName
                        },
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 30.sp
                    )

                    if (!post.tag.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = post.tag,
                            color = Color(0xFFCCCCCC),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (showPlayButton) Arrangement.SpaceBetween else Arrangement.End
            ) {
                if (showPlayButton) {
                    val useLightCardWhitePill = !isDarkHero
                    LiquidGlassPillButton(
                        backdrop = heroPageBackdrop,
                        onClick = {
                            ZenithHaptics.click(context)
                            onPlayClick(activePost)
                        },
                        isPrimaryGlass = true,
                        surfaceTint = if (useLightCardWhitePill) Color.White.copy(alpha = 0.94f) else Color.White.copy(alpha = 0.24f),
                        fallbackTint = if (useLightCardWhitePill) Color.White else Color.White.copy(alpha = 0.26f),
                        shape = RoundedCornerShape(24.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 11.dp)
                    ) {
                        val contentColor = if (useLightCardWhitePill) Color(0xFF0E111A) else Color.White
                        Icon(
                            imageVector = TablerIcons.PlayerPlay,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(7.dp))
                        Text(
                            text = playLabel,
                            color = contentColor,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                HeroAnimatedIndicatorDots(
                    count = posts.size,
                    activeIndex = safeIndex,
                    activeProgress = heroSlideProgress.value,
                    accentColor = accentColor,
                    performanceMode = providerPerformanceMode,
                    inactiveColor = if (isDarkHero) Color.White.copy(alpha = 0.32f) else Color.White.copy(alpha = 0.48f),
                    onSelectIndex = { idx ->
                        ZenithHaptics.tick(context)
                        activeIndex = idx
                    }
                )
            }
        }
    }
}

@Composable
private fun VegaCategoryRow(
    title: String,
    posts: List<VegaPost>,
    accentColor: Color = ZenithTheme.colors.accent,
    scrollAnimConfig: EffectiveScrollAnimationConfig = rememberEffectiveScrollAnimationConfig(),
    onSeeAllClick: () -> Unit,
    onPostClick: (VegaPost) -> Unit,
    onPostLongClick: (VegaPost) -> Unit = {}
) {
    val context = LocalContext.current
    val rowListState = rememberLazyListState()
    val rowMotion = rememberScrollMotionState(rowListState.isScrollInProgress, scrollAnimConfig.enabled)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    ZenithHaptics.tick(context, isNav = true)
                    onSeeAllClick()
                }
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = ZenithTheme.colors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = TablerIcons.ChevronRight,
                contentDescription = "See All",
                tint = accentColor,
                modifier = Modifier.size(18.dp)
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        LazyRow(
            state = rowListState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(
                count = posts.size,
                key = { idx -> "${posts[idx].link}_$idx" }
            ) { idx ->
                val post = posts[idx]
                Box(
                    modifier = Modifier.animatedHorizontalCard(
                        listState = rowListState,
                        itemKey = "${post.link}_$idx",
                        itemIndex = idx,
                        motionState = rowMotion,
                        enabled = scrollAnimConfig.enabled,
                        style = scrollAnimConfig.style
                    )
                ) {
                    VegaPostCard(
                        post = post,
                        cardWidth = 114.dp,
                        onClick = { onPostClick(post) },
                        onLongClick = { onPostLongClick(post) }
                    )
                }
            }
        }
    }
}

@Composable
private fun VegaCategoryLoadingRow(title: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        Text(
            text = title,
            color = ZenithTheme.colors.textPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(5) {
                Box(
                    modifier = Modifier
                        .size(width = 114.dp, height = 171.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(ZenithTheme.colors.shimmerBase)
                )
            }
        }
    }
}

