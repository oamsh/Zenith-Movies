package com.oam.zenithmovies.ui.screens.main

import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oam.zenithmovies.data.provider.OttMirrorStreamResolver
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.data.repository.PlaybackServerPreferenceManager
import com.oam.zenithmovies.data.repository.StreamingSourceMode
import com.oam.zenithmovies.ui.common.ZenithToastManager
import com.oam.zenithmovies.ui.common.liquidGlassSurface
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.api.CastMemberDto
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.ui.screens.category.CategoryDetailScreen
import com.oam.zenithmovies.ui.screens.category.VegaCategoryDetailScreen
import com.oam.zenithmovies.ui.screens.details.ActorFilmographyScreen
import com.oam.zenithmovies.ui.screens.details.CastScreen
import com.oam.zenithmovies.ui.screens.details.MovieDetailsScreen
import com.oam.zenithmovies.ui.screens.details.ProviderDetailsScreen
import com.oam.zenithmovies.ui.screens.details.TvShowDetailsScreen
import com.oam.zenithmovies.ui.screens.downloads.DownloadsScreen
import com.oam.zenithmovies.ui.screens.home.HomeScreen
import com.oam.zenithmovies.ui.screens.livetv.LiveTvScreen
import com.oam.zenithmovies.ui.screens.movies.MoviesScreen
import com.oam.zenithmovies.ui.screens.settings.SettingsScreen
import com.oam.zenithmovies.ui.screens.tvshows.TvShowsScreen
import com.oam.zenithmovies.assistant.presentation.AssistantScreen
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Settings
import compose.icons.TablerIcons
import compose.icons.tablericons.DeviceTv
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

enum class BottomNavTab(
    val title: String,
    val icon: ImageVector
) {
    HOME("Home", Icons.Rounded.Home),
    MOVIES("Movies", Icons.Rounded.Movie),
    TV_SHOWS("TV Shows", Icons.Rounded.LiveTv),
    LIVE_TV("Live TV", Icons.Rounded.Podcasts),
    DOWNLOADS("Downloads", Icons.Rounded.Download),
    SETTINGS("Settings", Icons.Rounded.Settings)
}

private sealed interface DetailRoute {
    data class CategoryCollection(val title: String, val items: List<HomeMediaItem>) : DetailRoute
    data class VegaCategoryCollection(
        val providerId: String,
        val title: String,
        val filter: String,
        val initialPosts: List<VegaPost>
    ) : DetailRoute
    data class ProviderDetails(
        val providerId: String,
        val link: String,
        val title: String,
        val posterUrl: String
    ) : DetailRoute
    data class MovieDetails(val movieId: Int) : DetailRoute
    data class TvShowDetails(val tvId: Int) : DetailRoute
    data class CastDetails(val contentTitle: String, val cast: List<CastMemberDto>) : DetailRoute
    data class ActorFilmography(
        val personId: Int,
        val personName: String,
        val profileUrl: String?,
        val roleHint: String?
    ) : DetailRoute
    data object ZenithAssistant : DetailRoute
}

private sealed class ScreenUiState {
    data class TabScreen(val tab: BottomNavTab) : ScreenUiState()
    data class DetailScreen(val route: DetailRoute, val depth: Int) : ScreenUiState()
}

internal data class ScrollReaction(
    val shouldHideBar: Boolean,
    val shouldTriggerHaptic: Boolean,
    val hasVerticalMovement: Boolean
)

/**
 * Pure Kotlin scroll-threshold and detent tracker.
 * Prevents accidental taps or sub-threshold finger wobble from hiding the bottom navigation bar,
 * ignores automated horizontal pager advances for haptics, and emits crisp spaced haptic ticks
 * only on genuine consumed scroll travel.
 */
internal class SmartScrollBehaviorTracker(
    private val hideThresholdPx: Float,
    private val hapticStepPx: Float
) {
    private var verticalHideAccumPx: Float = 0f
    private var hapticAccumPx: Float = 0f

    fun onScrollConsumed(
        consumedX: Float,
        consumedY: Float,
        isUserInput: Boolean,
        isAlreadyHidden: Boolean
    ): ScrollReaction {
        val absY = abs(consumedY)
        val absX = abs(consumedX)
        val hasVerticalMovement = absY > 1.2f

        if (hasVerticalMovement) {
            verticalHideAccumPx += absY
        }

        val shouldHide = isAlreadyHidden || (hasVerticalMovement && verticalHideAccumPx >= hideThresholdPx)

        val hapticDelta = (if (absY > 1.5f) absY else 0f) +
            (if (isUserInput && absX > 1.5f) absX else 0f)
        var triggerHaptic = false
        if (hapticDelta > 0f) {
            hapticAccumPx += hapticDelta
            if (hapticAccumPx >= hapticStepPx) {
                hapticAccumPx %= hapticStepPx
                triggerHaptic = true
            }
        }

        return ScrollReaction(
            shouldHideBar = shouldHide,
            shouldTriggerHaptic = triggerHaptic,
            hasVerticalMovement = hasVerticalMovement
        )
    }

    fun onScrollStopped() {
        verticalHideAccumPx = 0f
        hapticAccumPx = 0f
    }
}

@Composable
fun MainScreen() {
    val mainContext = androidx.compose.ui.platform.LocalContext.current
    val remoteConfigManager = remember(mainContext) {
        com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager.getInstance(mainContext)
    }
    var remoteConfig by remember { mutableStateOf(remoteConfigManager.config.value) }
    androidx.compose.runtime.LaunchedEffect(remoteConfigManager) {
        remoteConfigManager.config.collect { remoteConfig = it }
    }
    val visibleTabs = remember(remoteConfig.features.showDownloadsTab) {
        if (remoteConfig.features.showDownloadsTab) {
            BottomNavTab.entries
        } else {
            BottomNavTab.entries.filter { it != BottomNavTab.DOWNLOADS }
        }
    }
    var selectedTab by remember { mutableStateOf(BottomNavTab.HOME) }
    androidx.compose.runtime.LaunchedEffect(visibleTabs, selectedTab) {
        if (selectedTab !in visibleTabs) {
            selectedTab = visibleTabs.firstOrNull() ?: BottomNavTab.HOME
        }
    }
    val detailStack = remember { mutableStateListOf<DetailRoute>() }
    var deepLinkJoinRoomCode by remember { mutableStateOf<String?>(null) }
    val pendingDeepLink by com.oam.zenithmovies.MainActivity.pendingDeepLinkFlow.collectAsState()
    androidx.compose.runtime.LaunchedEffect(pendingDeepLink) {
        val link = pendingDeepLink ?: return@LaunchedEffect
        when (link) {
            is com.oam.zenithmovies.MainActivity.DeepLinkTarget.TitleDetails -> {
                val targetRoute = if (link.isTv) DetailRoute.TvShowDetails(link.tmdbId) else DetailRoute.MovieDetails(link.tmdbId)
                if (detailStack.lastOrNull() != targetRoute) {
                    detailStack.add(targetRoute)
                }
            }
            is com.oam.zenithmovies.MainActivity.DeepLinkTarget.PersonFilmography -> {
                val targetRoute = DetailRoute.ActorFilmography(
                    personId = link.personId,
                    personName = link.personName,
                    profileUrl = link.profileUrl,
                    roleHint = link.roleHint
                )
                if (detailStack.lastOrNull() != targetRoute) {
                    detailStack.add(targetRoute)
                }
            }
            is com.oam.zenithmovies.MainActivity.DeepLinkTarget.WatchTogetherRoom -> {
                deepLinkJoinRoomCode = link.roomCode
            }
        }
        com.oam.zenithmovies.MainActivity.pendingDeepLinkFlow.value = null
    }

    val watchTogetherContext = LocalContext.current
    val watchTogetherManager = remember(watchTogetherContext) {
        com.oam.zenithmovies.watchtogether.WatchTogetherManager.getInstance(watchTogetherContext)
    }
    LaunchedEffect(watchTogetherManager) {
        launch {
            watchTogetherManager.guestLaunchRequests.collect { media ->
                val wtState = watchTogetherManager.uiState.value
                val startPosMs = wtState.lastSyncedPositionMs.coerceAtLeast(0L)
                com.oam.zenithmovies.ui.screens.player.launchWatchTogetherPlayerActivity(
                    context = watchTogetherContext,
                    media = media,
                    startPositionMs = startPosMs,
                    startInLandscape = false
                )
            }
        }
        launch {
            watchTogetherManager.roomEndedEvents.collect { notice ->
                if (!watchTogetherManager.isBridgeCurrentlyMounted()) {
                    ZenithToastManager.show(watchTogetherContext, notice, isLong = true)
                }
            }
        }
    }

    val currentDetailRoute = detailStack.lastOrNull()
    val currentScreenState: ScreenUiState = if (currentDetailRoute != null) {
        ScreenUiState.DetailScreen(currentDetailRoute, detailStack.size)
    } else {
        ScreenUiState.TabScreen(selectedTab)
    }

    val context = LocalContext.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val appearanceManager = remember(context) { AppearancePreferencesManager.getInstance(context) }
    val appearanceConfig by appearanceManager.configFlow.collectAsState()
    val serverPrefMgr = remember(context) { PlaybackServerPreferenceManager.getInstance(context) }
    val streamingSourceMode by serverPrefMgr.streamingSourceModeFlow.collectAsState()
    val effectiveCatalogId by CatalogProviderManager.effectiveCatalogProviderIdFlow.collectAsState()
    val ottMirrorIds = remember { OttMirrorStreamResolver.MIRROR_PROVIDERS.map { it.id }.toSet() }
    val isInOttMode = streamingSourceMode == StreamingSourceMode.OTT_MIRRORS ||
        effectiveCatalogId == CatalogProviderManager.OTT_COMBINED ||
        effectiveCatalogId in ottMirrorIds

    val hideThresholdPx = remember(density) { with(density) { 24.dp.toPx() } }
    val hapticStepPx = remember(density) { with(density) { 56.dp.toPx() } }
    val scrollTracker = remember(hideThresholdPx, hapticStepPx) {
        SmartScrollBehaviorTracker(
            hideThresholdPx = hideThresholdPx,
            hapticStepPx = hapticStepPx
        )
    }

    var isBottomBarScrollHidden by remember { mutableStateOf(false) }
    var isHomeSwitchScrollHidden by remember { mutableStateOf(false) }
    var scrollActivityTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(
        selectedTab,
        currentDetailRoute,
        appearanceConfig.immersiveStickyScroll,
        appearanceConfig.showHomeModeSwitch
    ) {
        isBottomBarScrollHidden = false
        isHomeSwitchScrollHidden = false
        scrollTracker.onScrollStopped()
        if (currentDetailRoute != null) {
            scrollActivityTick = 0
        }
    }

    LaunchedEffect(scrollActivityTick) {
        if (!isBottomBarScrollHidden && !isHomeSwitchScrollHidden) {
            return@LaunchedEffect
        }
        delay(140L)
        scrollTracker.onScrollStopped()
        isBottomBarScrollHidden = false
        isHomeSwitchScrollHidden = false
    }

    val bottomBarScrollConnection = remember(
        appearanceConfig.immersiveStickyScroll,
        appearanceConfig.showHomeModeSwitch,
        selectedTab,
        currentDetailRoute,
        scrollTracker,
        context
    ) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                val reaction = scrollTracker.onScrollConsumed(
                    consumedX = consumed.x,
                    consumedY = consumed.y,
                    isUserInput = source == NestedScrollSource.UserInput,
                    isAlreadyHidden = isBottomBarScrollHidden || isHomeSwitchScrollHidden
                )
                if (reaction.shouldTriggerHaptic) {
                    ZenithHaptics.scrollTick(context)
                }
                val canHideHomeSwitch = selectedTab == BottomNavTab.HOME &&
                    currentDetailRoute == null &&
                    appearanceConfig.showHomeModeSwitch
                if (reaction.shouldHideBar && reaction.hasVerticalMovement) {
                    if (appearanceConfig.immersiveStickyScroll) {
                        isBottomBarScrollHidden = true
                    }
                    if (canHideHomeSwitch) {
                        isHomeSwitchScrollHidden = true
                    }
                    if (appearanceConfig.immersiveStickyScroll || canHideHomeSwitch) {
                        scrollActivityTick++
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                scrollTracker.onScrollStopped()
                isBottomBarScrollHidden = false
                isHomeSwitchScrollHidden = false
                return Velocity.Zero
            }
        }
    }

    BackHandler(enabled = detailStack.isNotEmpty()) {
        if (detailStack.isNotEmpty()) {
            ZenithHaptics.tick(context, isNav = true)
            detailStack.removeAt(detailStack.lastIndex)
        }
    }

    val backdrop = rememberLayerBackdrop()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ZenithTheme.colors.background)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(bottomBarScrollConnection)
                .layerBackdrop(backdrop)
        ) {
            AnimatedContent(
                targetState = currentScreenState,
                transitionSpec = {
                    val isTabSwitch = initialState is ScreenUiState.TabScreen &&
                        targetState is ScreenUiState.TabScreen
                    val isForward = when {
                        initialState is ScreenUiState.TabScreen && targetState is ScreenUiState.DetailScreen -> true
                        initialState is ScreenUiState.DetailScreen && targetState is ScreenUiState.DetailScreen ->
                            (targetState as ScreenUiState.DetailScreen).depth >= (initialState as ScreenUiState.DetailScreen).depth
                        initialState is ScreenUiState.DetailScreen && targetState is ScreenUiState.TabScreen -> false
                        isTabSwitch ->
                            (targetState as ScreenUiState.TabScreen).tab.ordinal >= (initialState as ScreenUiState.TabScreen).tab.ordinal
                        else -> true
                    }

                    val slideFraction = if (isTabSwitch) 0.14f else 0.22f
                    val enterDuration = if (isTabSwitch) 340 else 320
                    val exitDuration = if (isTabSwitch) 260 else 280

                    if (isForward) {
                        (slideInHorizontally(
                            animationSpec = tween(durationMillis = enterDuration, easing = FastOutSlowInEasing),
                            initialOffsetX = { fullWidth -> (fullWidth * slideFraction).toInt() }
                        ) + fadeIn(animationSpec = tween(280)) + scaleIn(
                            initialScale = if (isTabSwitch) 0.975f else 1f,
                            animationSpec = tween(enterDuration, easing = FastOutSlowInEasing)
                        ))
                        .togetherWith(
                            slideOutHorizontally(
                                animationSpec = tween(durationMillis = exitDuration, easing = FastOutSlowInEasing),
                                targetOffsetX = { fullWidth -> (-fullWidth * slideFraction).toInt() }
                            ) + fadeOut(animationSpec = tween(200)) + scaleOut(
                                targetScale = if (isTabSwitch) 0.985f else 1f,
                                animationSpec = tween(exitDuration, easing = FastOutSlowInEasing)
                            )
                        )
                    } else {
                        (slideInHorizontally(
                            animationSpec = tween(durationMillis = enterDuration, easing = FastOutSlowInEasing),
                            initialOffsetX = { fullWidth -> (-fullWidth * slideFraction).toInt() }
                        ) + fadeIn(animationSpec = tween(280)) + scaleIn(
                            initialScale = if (isTabSwitch) 0.975f else 1f,
                            animationSpec = tween(enterDuration, easing = FastOutSlowInEasing)
                        ))
                        .togetherWith(
                            slideOutHorizontally(
                                animationSpec = tween(durationMillis = exitDuration, easing = FastOutSlowInEasing),
                                targetOffsetX = { fullWidth -> (fullWidth * slideFraction).toInt() }
                            ) + fadeOut(animationSpec = tween(200)) + scaleOut(
                                targetScale = if (isTabSwitch) 0.985f else 1f,
                                animationSpec = tween(exitDuration, easing = FastOutSlowInEasing)
                            )
                        )
                    }
                },
                label = "UnifiedPageTransition",
                modifier = Modifier.fillMaxSize()
            ) { state ->
                    when (state) {
                        is ScreenUiState.DetailScreen -> {
                            when (val route = state.route) {
                                is DetailRoute.CategoryCollection -> {
                                    CategoryDetailScreen(
                                        title = route.title,
                                        items = route.items,
                                        onBackClick = {
                                            if (detailStack.isNotEmpty()) {
                                                detailStack.removeAt(detailStack.lastIndex)
                                            }
                                        },
                                        onMovieClick = { movieId ->
                                            detailStack.add(DetailRoute.MovieDetails(movieId))
                                        },
                                        onTvClick = { tvId ->
                                            detailStack.add(DetailRoute.TvShowDetails(tvId))
                                        }
                                    )
                                }
                                is DetailRoute.VegaCategoryCollection -> {
                                    VegaCategoryDetailScreen(
                                        providerId = route.providerId,
                                        title = route.title,
                                        filter = route.filter,
                                        initialPosts = route.initialPosts,
                                        onBackClick = {
                                            if (detailStack.isNotEmpty()) {
                                                detailStack.removeAt(detailStack.lastIndex)
                                            }
                                        },
                                        onPostClick = { post ->
                                            detailStack.add(
                                                DetailRoute.ProviderDetails(
                                                    providerId = post.providerId,
                                                    link = post.link,
                                                    title = post.title,
                                                    posterUrl = post.imageUrl
                                                )
                                            )
                                        }
                                    )
                                }
                                is DetailRoute.ProviderDetails -> {
                                    ProviderDetailsScreen(
                                        providerId = route.providerId,
                                        postLink = route.link,
                                        initialTitle = route.title,
                                        initialPosterUrl = route.posterUrl,
                                        onBackClick = {
                                            if (detailStack.isNotEmpty()) {
                                                detailStack.removeAt(detailStack.lastIndex)
                                            }
                                        }
                                    )
                                }
                                is DetailRoute.MovieDetails -> {
                                    MovieDetailsScreen(
                                        movieId = route.movieId,
                                        onBackClick = {
                                            if (detailStack.isNotEmpty()) {
                                                detailStack.removeAt(detailStack.lastIndex)
                                            }
                                        },
                                        onMovieClick = { nextMovieId ->
                                            detailStack.add(DetailRoute.MovieDetails(nextMovieId))
                                        },
                                        onOpenCastScreen = { title, cast ->
                                            detailStack.add(DetailRoute.CastDetails(title, cast))
                                        }
                                    )
                                }
                                is DetailRoute.TvShowDetails -> {
                                    TvShowDetailsScreen(
                                        tvId = route.tvId,
                                        onBackClick = {
                                            if (detailStack.isNotEmpty()) {
                                                detailStack.removeAt(detailStack.lastIndex)
                                            }
                                        },
                                        onTvClick = { nextTvId ->
                                            detailStack.add(DetailRoute.TvShowDetails(nextTvId))
                                        },
                                        onOpenCastScreen = { title, cast ->
                                            detailStack.add(DetailRoute.CastDetails(title, cast))
                                        }
                                    )
                                }
                                is DetailRoute.CastDetails -> {
                                    CastScreen(
                                        contentTitle = route.contentTitle,
                                        cast = route.cast,
                                        onBackClick = {
                                            if (detailStack.isNotEmpty()) {
                                                detailStack.removeAt(detailStack.lastIndex)
                                            }
                                        },
                                        onActorClick = { member ->
                                            detailStack.add(
                                                DetailRoute.ActorFilmography(
                                                    personId = member.id,
                                                    personName = member.name,
                                                    profileUrl = member.fullProfileUrl,
                                                    roleHint = member.character?.takeIf { it.isNotBlank() }?.let { "as $it" }
                                                        ?: member.knownForDepartment
                                                )
                                            )
                                        }
                                    )
                                }
                                is DetailRoute.ActorFilmography -> {
                                    ActorFilmographyScreen(
                                        personId = route.personId,
                                        personName = route.personName,
                                        profileUrl = route.profileUrl,
                                        roleHint = route.roleHint,
                                        onBackClick = {
                                            if (detailStack.isNotEmpty()) {
                                                detailStack.removeAt(detailStack.lastIndex)
                                            }
                                        },
                                        onMovieClick = { movieId ->
                                            detailStack.add(DetailRoute.MovieDetails(movieId))
                                        },
                                        onTvClick = { tvId ->
                                            detailStack.add(DetailRoute.TvShowDetails(tvId))
                                        }
                                    )
                                }
                                DetailRoute.ZenithAssistant -> {
                                    AssistantScreen(
                                        onBackClick = {
                                            if (detailStack.isNotEmpty()) {
                                                detailStack.removeAt(detailStack.lastIndex)
                                            }
                                        },
                                        onMovieClick = { movieId ->
                                            detailStack.add(DetailRoute.MovieDetails(movieId))
                                        }
                                    )
                                }
                            }
                        }
                        is ScreenUiState.TabScreen -> {
                            when (state.tab) {
                                BottomNavTab.HOME -> HomeScreen(
                                    onOpenCategory = { title, items ->
                                        detailStack.add(DetailRoute.CategoryCollection(title, items))
                                    },
                                    onMovieClick = { movieId ->
                                        detailStack.add(DetailRoute.MovieDetails(movieId))
                                    },
                                    onTvClick = { tvId ->
                                        detailStack.add(DetailRoute.TvShowDetails(tvId))
                                    },
                                    onOpenVegaCategory = { providerId, title, filter, posts ->
                                        detailStack.add(
                                            DetailRoute.VegaCategoryCollection(providerId, title, filter, posts)
                                        )
                                    },
                                    onVegaPostClick = { post ->
                                        detailStack.add(
                                            DetailRoute.ProviderDetails(
                                                providerId = post.providerId,
                                                link = post.link,
                                                title = post.title,
                                                posterUrl = post.imageUrl
                                            )
                                        )
                                    },
                                    onOpenAssistant = {
                                        detailStack.add(DetailRoute.ZenithAssistant)
                                    }
                                )
                                BottomNavTab.MOVIES -> MoviesScreen(
                                    onMovieClick = { movieId ->
                                        detailStack.add(DetailRoute.MovieDetails(movieId))
                                    },
                                    onVegaPostClick = { post ->
                                        detailStack.add(
                                            DetailRoute.ProviderDetails(
                                                providerId = post.providerId,
                                                link = post.link,
                                                title = post.title,
                                                posterUrl = post.imageUrl
                                            )
                                        )
                                    },
                                    onOpenAssistant = {
                                        detailStack.add(DetailRoute.ZenithAssistant)
                                    }
                                )
                                BottomNavTab.TV_SHOWS -> TvShowsScreen(
                                    onTvClick = { tvId ->
                                        detailStack.add(DetailRoute.TvShowDetails(tvId))
                                    },
                                    onVegaPostClick = { post ->
                                        detailStack.add(
                                            DetailRoute.ProviderDetails(
                                                providerId = post.providerId,
                                                link = post.link,
                                                title = post.title,
                                                posterUrl = post.imageUrl
                                            )
                                        )
                                    }
                                )
                                BottomNavTab.LIVE_TV -> LiveTvScreen()
                                BottomNavTab.DOWNLOADS -> DownloadsScreen(
                                    onExploreClick = { selectedTab = BottomNavTab.HOME }
                                )
                                BottomNavTab.SETTINGS -> SettingsScreen()
                            }
                        }
                    }
                }
        }

        val isOnDetailBottomHiddenRoute = currentDetailRoute is DetailRoute.MovieDetails ||
            currentDetailRoute is DetailRoute.TvShowDetails ||
            currentDetailRoute is DetailRoute.ProviderDetails ||
            currentDetailRoute is DetailRoute.ZenithAssistant
        val showBottomNavBar = !isOnDetailBottomHiddenRoute &&
            (!appearanceConfig.immersiveStickyScroll || !isBottomBarScrollHidden)
        val showHomeModePill = currentDetailRoute == null &&
            selectedTab == BottomNavTab.HOME &&
            appearanceConfig.showHomeModeSwitch &&
            !isHomeSwitchScrollHidden &&
            showBottomNavBar

        val homePillBottomPadding by androidx.compose.animation.core.animateDpAsState(
            targetValue = when (appearanceConfig.navBarStyle) {
                com.oam.zenithmovies.data.repository.BottomNavStyle.MATERIAL_CLASSIC -> 80.dp
                else -> 86.dp
            },
            label = "HomeModePillBottomPadding"
        )

        AnimatedVisibility(
            visible = showHomeModePill,
            enter = slideInVertically(
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                initialOffsetY = { fullHeight -> fullHeight }
            ) + fadeIn(animationSpec = tween(durationMillis = 180)),
            exit = slideOutVertically(
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                targetOffsetY = { fullHeight -> fullHeight }
            ) + fadeOut(animationSpec = tween(durationMillis = 150)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(end = 18.dp, bottom = homePillBottomPadding)
        ) {
            HomeModeSwitchFloatingPill(
                isInOttMode = isInOttMode,
                backdrop = backdrop,
                onToggle = {
                    ZenithHaptics.click(context)
                    val targetMode = if (isInOttMode) {
                        StreamingSourceMode.MULTI_CLOUD
                    } else {
                        StreamingSourceMode.OTT_MIRRORS
                    }
                    CatalogProviderManager.selectProvider(CatalogProviderManager.ALL_DEFAULT)
                    serverPrefMgr.setStreamingSourceMode(targetMode)
                    if (targetMode == StreamingSourceMode.OTT_MIRRORS) {
                        coroutineScope.launch(Dispatchers.IO) {
                            runCatching { OttMirrorStreamResolver.preWarmSessionIfNeeded(context) }
                        }
                        ZenithToastManager.show(context, "Switched to OTT Mode")
                    } else {
                        ZenithToastManager.show(context, "Switched to Default Mode")
                    }
                }
            )
        }

        AnimatedVisibility(
            visible = showBottomNavBar,
            enter = slideInVertically(
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                initialOffsetY = { fullHeight -> fullHeight }
            ) + fadeIn(animationSpec = tween(durationMillis = 180)),
            exit = slideOutVertically(
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                targetOffsetY = { fullHeight -> fullHeight }
            ) + fadeOut(animationSpec = tween(durationMillis = 150)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            FloatingGlassBottomBar(
                selectedTab = selectedTab,
                backdrop = backdrop,
                onTabSelected = { tab ->
                    detailStack.clear()
                    selectedTab = tab
                },
                tabs = visibleTabs,
                style = appearanceConfig.navBarStyle
            )
        }

        val pendingCode = deepLinkJoinRoomCode
        if (!pendingCode.isNullOrBlank()) {
            com.oam.zenithmovies.ui.screens.player.WatchTogetherEntryDialog(
                initialCode = pendingCode,
                backdrop = backdrop,
                onRoomJoined = { media ->
                    deepLinkJoinRoomCode = null
                    watchTogetherManager.requestLaunchForGuest(media)
                },
                onDismiss = { deepLinkJoinRoomCode = null }
            )
        }
    }
}

@Composable
private fun HomeModeSwitchFloatingPill(
    isInOttMode: Boolean,
    backdrop: com.kyant.backdrop.Backdrop,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zenithColors = ZenithTheme.colors
    val animateTransitions = com.oam.zenithmovies.data.repository.PerformanceModePolicy
        .effectiveModeTransitionEnabled(zenithColors.performanceMode)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (animateTransitions && isPressed) 0.94f else 1f,
        animationSpec = if (animateTransitions) spring(dampingRatio = 0.65f, stiffness = 480f) else snap(),
        label = "HomeModePillPressScale"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (isInOttMode) 18.dp else 2.dp,
        animationSpec = if (animateTransitions) spring(dampingRatio = 0.72f, stiffness = 440f) else snap(),
        label = "HomeModeSwitchThumb"
    )
    val isDark = zenithColors.isDark
    val trackColor by animateColorAsState(
        targetValue = when {
            isInOttMode -> zenithColors.accent
            isDark -> Color.White.copy(alpha = 0.24f)
            else -> Color(0xFFB3BDD4)
        },
        animationSpec = if (animateTransitions) tween(durationMillis = 200) else snap(),
        label = "HomeModeSwitchTrack"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isInOttMode -> zenithColors.accent.copy(alpha = 0.55f)
            isDark -> Color.White.copy(alpha = 0.24f)
            else -> Color(0xFFCFD7EA)
        },
        animationSpec = if (animateTransitions) tween(durationMillis = 200) else snap(),
        label = "HomeModePillBorder"
    )

    val labelText = if (isInOttMode) "Default Mode" else "OTT Mode"
    val pillShape = RoundedCornerShape(50)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .liquidGlassSurface(
                backdrop = backdrop,
                shape = pillShape,
                blurRadius = 11.dp,
                refractionHeight = 10.dp,
                refractionAmount = 18.dp,
                surfaceTint = zenithColors.glassSurfaceTint,
                fallbackTint = zenithColors.glassFallbackTint,
                highlightAlpha = if (isDark) 0.62f else 0.45f,
                shadowRadius = 16.dp,
                shadowAlpha = if (isDark) 0.45f else 0.16f,
                innerShadowColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.55f)
            )
            .border(BorderStroke(0.9.dp, borderColor), pillShape)
            .clip(pillShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onToggle
            )
            .padding(start = 13.dp, end = 10.dp, top = 7.dp, bottom = 7.dp)
    ) {
        Icon(
            imageVector = TablerIcons.DeviceTv,
            contentDescription = labelText,
            tint = if (isInOttMode) zenithColors.accent else zenithColors.textPrimary,
            modifier = Modifier.size(18.dp)
        )
        AnimatedContent(
            targetState = labelText,
            transitionSpec = {
                if (animateTransitions) {
                    (fadeIn(tween(180)) + scaleIn(initialScale = 0.94f, animationSpec = tween(180)))
                        .togetherWith(fadeOut(tween(120)))
                } else {
                    EnterTransition.None togetherWith ExitTransition.None
                }
            },
            label = "HomeModePillLabel"
        ) { targetLabel ->
            Text(
                text = targetLabel,
                color = zenithColors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.1).sp
            )
        }
        Box(
            modifier = Modifier
                .width(40.dp)
                .height(24.dp)
                .clip(CircleShape)
                .background(trackColor)
                .border(0.7.dp, Color.White.copy(alpha = 0.22f), CircleShape)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = thumbOffset)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
    }
}
