package com.oam.zenithmovies.ui.screens.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.api.CastMemberDto
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.ui.screens.category.CategoryDetailScreen
import com.oam.zenithmovies.ui.screens.details.CastScreen
import com.oam.zenithmovies.ui.screens.details.MovieDetailsScreen
import com.oam.zenithmovies.ui.screens.details.TvShowDetailsScreen
import com.oam.zenithmovies.ui.screens.downloads.DownloadsScreen
import com.oam.zenithmovies.ui.screens.home.HomeScreen
import com.oam.zenithmovies.ui.screens.movies.MoviesScreen
import com.oam.zenithmovies.ui.screens.settings.SettingsScreen
import com.oam.zenithmovies.ui.screens.tvshows.TvShowsScreen
import compose.icons.TablerIcons
import compose.icons.tablericons.DeviceTv
import compose.icons.tablericons.Download
import compose.icons.tablericons.Home
import compose.icons.tablericons.Movie
import compose.icons.tablericons.Settings
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

enum class BottomNavTab(
    val title: String,
    val icon: ImageVector
) {
    HOME("Home", TablerIcons.Home),
    MOVIES("Movies", TablerIcons.Movie),
    TV_SHOWS("TV Shows", TablerIcons.DeviceTv),
    DOWNLOADS("Downloads", TablerIcons.Download),
    SETTINGS("Settings", TablerIcons.Settings)
}

private sealed interface DetailRoute {
    data class CategoryCollection(val title: String, val items: List<HomeMediaItem>) : DetailRoute
    data class MovieDetails(val movieId: Int) : DetailRoute
    data class TvShowDetails(val tvId: Int) : DetailRoute
    data class CastDetails(val contentTitle: String, val cast: List<CastMemberDto>) : DetailRoute
}

private sealed class ScreenUiState {
    data class TabScreen(val tab: BottomNavTab) : ScreenUiState()
    data class DetailScreen(val route: DetailRoute, val depth: Int) : ScreenUiState()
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

    val currentDetailRoute = detailStack.lastOrNull()
    val currentScreenState: ScreenUiState = if (currentDetailRoute != null) {
        ScreenUiState.DetailScreen(currentDetailRoute, detailStack.size)
    } else {
        ScreenUiState.TabScreen(selectedTab)
    }

    val context = LocalContext.current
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
            .background(Color.Black)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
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
                                    }
                                )
                                BottomNavTab.MOVIES -> MoviesScreen(
                                    onMovieClick = { movieId ->
                                        detailStack.add(DetailRoute.MovieDetails(movieId))
                                    }
                                )
                                BottomNavTab.TV_SHOWS -> TvShowsScreen(
                                    onTvClick = { tvId ->
                                        detailStack.add(DetailRoute.TvShowDetails(tvId))
                                    }
                                )
                                BottomNavTab.DOWNLOADS -> DownloadsScreen(
                                    onExploreClick = { selectedTab = BottomNavTab.HOME }
                                )
                                BottomNavTab.SETTINGS -> SettingsScreen()
                            }
                        }
                    }
                }
        }

        val showBottomNavBar = currentDetailRoute !is DetailRoute.MovieDetails &&
            currentDetailRoute !is DetailRoute.TvShowDetails

        AnimatedVisibility(
            visible = showBottomNavBar,
            enter = slideInVertically(
                animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
                initialOffsetY = { fullHeight -> fullHeight }
            ) + fadeIn(animationSpec = tween(durationMillis = 240)),
            exit = slideOutVertically(
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                targetOffsetY = { fullHeight -> fullHeight }
            ) + fadeOut(animationSpec = tween(durationMillis = 200)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            FloatingGlassBottomBar(
                selectedTab = selectedTab,
                backdrop = backdrop,
                onTabSelected = { tab ->
                    detailStack.clear()
                    selectedTab = tab
                },
                tabs = visibleTabs
            )
        }
    }
}
