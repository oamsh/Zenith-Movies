package com.oam.zenithmovies.ui.screens.tvshows

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.oam.zenithmovies.ui.common.GridPageSkeleton
import com.oam.zenithmovies.ui.common.LiquidGlassFilterChipBar
import com.oam.zenithmovies.ui.common.LiquidGlassSearchField
import com.oam.zenithmovies.ui.common.ScreenHeaderPill
import compose.icons.TablerIcons
import compose.icons.tablericons.DeviceTv
import com.oam.zenithmovies.ui.common.animatedGridCard
import com.oam.zenithmovies.ui.common.rememberEffectiveScrollAnimationConfig
import com.oam.zenithmovies.ui.common.rememberScrollMotionState
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.api.TvDto
import com.oam.zenithmovies.data.api.toHomeMediaItem
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.data.repository.ContentRegionManager
import com.oam.zenithmovies.data.repository.MovieRepository
import com.oam.zenithmovies.ui.common.TvPosterCard
import com.oam.zenithmovies.ui.common.VegaProviderBrowseContent
import com.oam.zenithmovies.ui.common.ZenithToastManager
import com.oam.zenithmovies.ui.screens.movies.PaginationBar
import com.oam.zenithmovies.ui.screens.player.PlayerActivity
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.launch

private data class TvGenre(val name: String, val id: Int)

private val TV_GENRES = listOf(
    TvGenre("All", 0),
    TvGenre("For You", -3),
    TvGenre("Trending", -1),
    TvGenre("Popular", -2),
    TvGenre("Drama", 18),
    TvGenre("Sci-Fi & Fantasy", 10765),
    TvGenre("Comedy", 35),
    TvGenre("Action & Adventure", 10759),
    TvGenre("Animation", 16),
    TvGenre("Crime", 80),
    TvGenre("Mystery", 9648)
)

object TvShowsScreenStateHolder {
    var selectedGenreIndex by mutableIntStateOf(0)
    var currentPage by mutableIntStateOf(1)
    var maxKnownPage by mutableStateOf<Int?>(null)
    var tvList by mutableStateOf<List<TvDto>>(emptyList())
    var searchResults by mutableStateOf<List<TvDto>>(emptyList())
    var searchQuery by mutableStateOf("")
    var scrollIndex by mutableIntStateOf(0)
    var scrollOffset by mutableIntStateOf(0)
    var isLoaded by mutableStateOf(false)
    var loadedRegion by mutableStateOf("")

    fun resetForRegionChange(newRegion: String) {
        loadedRegion = newRegion
        currentPage = 1
        maxKnownPage = null
        scrollIndex = 0
        scrollOffset = 0
        tvList = emptyList()
        isLoaded = false
    }
}

@Composable
fun TvShowsScreen(
    onTvClick: (Int) -> Unit = {},
    onVegaPostClick: (VegaPost) -> Unit = {},
    repository: MovieRepository = remember { MovieRepository() }
) {
    val activeProviderId by CatalogProviderManager.effectiveCatalogProviderIdFlow.collectAsState()
    if (activeProviderId != CatalogProviderManager.ALL_DEFAULT) {
        VegaProviderBrowseContent(
            providerId = activeProviderId,
            screenTitle = "TV Shows",
            preferTvSections = true,
            onPostClick = onVegaPostClick
        )
        return
    }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = TvShowsScreenStateHolder.scrollIndex,
        initialFirstVisibleItemScrollOffset = TvShowsScreenStateHolder.scrollOffset
    )

    // Save scroll state continuously
    LaunchedEffect(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) {
        TvShowsScreenStateHolder.scrollIndex = gridState.firstVisibleItemIndex
        TvShowsScreenStateHolder.scrollOffset = gridState.firstVisibleItemScrollOffset
    }

    var isLoading by remember { mutableStateOf(false) }

    fun loadTvShows(genre: TvGenre, page: Int) {
        val cachedPage = if (genre.id != -3) {
            repository.getCachedTvPaged(genreId = genre.id, page = page).orEmpty()
        } else {
            emptyList()
        }
        if (cachedPage.isNotEmpty()) {
            TvShowsScreenStateHolder.tvList = cachedPage
            TvShowsScreenStateHolder.isLoaded = true
            isLoading = false
        } else {
            isLoading = true
        }
        coroutineScope.launch {
            if (genre.id == -3) {
                val recEngine = com.oam.zenithmovies.ai.OnDeviceRecommendationEngine.getInstance(context)
                runCatching { recEngine.enrichMissingSignalsInBackground(repository) }
                val trendingPool = repository.getTvPaged(genreId = -1, page = page, pageSize = 30).getOrDefault(emptyList())
                val popularPool = repository.getTvPaged(genreId = -2, page = page, pageSize = 30).getOrDefault(emptyList())
                val tvCandidates = (trendingPool + popularPool)
                    .distinctBy { it.id }
                    .map { it.toHomeMediaItem() }
                val ranked = recEngine.buildRecommendations(
                    trendingNow = tvCandidates,
                    popularItems = emptyList(),
                    genreItems = emptyMap(),
                    limit = 30
                )
                    .filter { it.item.isTv }
                    .map { rec ->
                        TvDto(
                            id = rec.item.id,
                            name = rec.item.title,
                            overview = rec.item.overview,
                            posterPath = rec.item.posterPath,
                            backdropPath = rec.item.backdropPath,
                            firstAirDate = rec.item.releaseDate,
                            voteAverage = rec.item.voteAverage,
                            voteCount = rec.item.voteCount,
                            genreIds = rec.item.safeGenreIds,
                            originalLanguage = rec.item.originalLanguage
                        )
                    }
                if (ranked.isNotEmpty()) {
                    TvShowsScreenStateHolder.tvList = ranked
                    TvShowsScreenStateHolder.isLoaded = true
                } else if (page > 1 && TvShowsScreenStateHolder.tvList.isNotEmpty()) {
                    val lastValid = (page - 1).coerceAtLeast(1)
                    TvShowsScreenStateHolder.maxKnownPage = lastValid
                    TvShowsScreenStateHolder.currentPage = lastValid
                    TvShowsScreenStateHolder.isLoaded = true
                    ZenithToastManager.show(context, "Reached the last page (Page $lastValid)")
                }
                isLoading = false
                if (TvShowsScreenStateHolder.scrollIndex == 0 && TvShowsScreenStateHolder.scrollOffset == 0) {
                    gridState.scrollToItem(0)
                }
                return@launch
            }
            repository.getTvPaged(genreId = genre.id, page = page, pageSize = 30)
                .onSuccess { fetched ->
                    if (fetched.isNotEmpty()) {
                        TvShowsScreenStateHolder.tvList = fetched
                        TvShowsScreenStateHolder.isLoaded = true
                    } else if (cachedPage.isNotEmpty()) {
                        TvShowsScreenStateHolder.tvList = cachedPage
                        TvShowsScreenStateHolder.isLoaded = true
                    } else if (page > 1 && TvShowsScreenStateHolder.tvList.isNotEmpty()) {
                        val lastValid = (page - 1).coerceAtLeast(1)
                        TvShowsScreenStateHolder.maxKnownPage = lastValid
                        TvShowsScreenStateHolder.currentPage = lastValid
                        TvShowsScreenStateHolder.isLoaded = true
                        ZenithToastManager.show(context, "Reached the last page (Page $lastValid)")
                    } else {
                        TvShowsScreenStateHolder.tvList = emptyList()
                        TvShowsScreenStateHolder.maxKnownPage = page
                        TvShowsScreenStateHolder.isLoaded = true
                    }
                }
                .onFailure {
                    if (page > 1 && TvShowsScreenStateHolder.tvList.isNotEmpty()) {
                        val prev = (page - 1).coerceAtLeast(1)
                        TvShowsScreenStateHolder.currentPage = prev
                        TvShowsScreenStateHolder.isLoaded = true
                        ZenithToastManager.show(context, "Unable to load page $page")
                    }
                }
            isLoading = false
            if (TvShowsScreenStateHolder.scrollIndex == 0 && TvShowsScreenStateHolder.scrollOffset == 0) {
                gridState.scrollToItem(0)
            }
        }
    }

    val activeRegion by ContentRegionManager.effectiveRegionFlow.collectAsState()

    LaunchedEffect(TvShowsScreenStateHolder.selectedGenreIndex, TvShowsScreenStateHolder.currentPage, activeRegion) {
        if (TvShowsScreenStateHolder.loadedRegion != activeRegion) {
            TvShowsScreenStateHolder.resetForRegionChange(activeRegion)
        }
        if (TvShowsScreenStateHolder.searchQuery.isBlank()) {
            if (!TvShowsScreenStateHolder.isLoaded || TvShowsScreenStateHolder.tvList.isEmpty()) {
                loadTvShows(TV_GENRES[TvShowsScreenStateHolder.selectedGenreIndex], TvShowsScreenStateHolder.currentPage)
            }
        }
    }

    val density = LocalDensity.current
    val gridBackdrop = rememberLayerBackdrop()
    val quickMenuBackdrop = rememberLayerBackdrop()
    var quickMenuTarget by remember { mutableStateOf<com.oam.zenithmovies.ui.common.PosterQuickMenuTarget?>(null) }
    val genreNames = remember { TV_GENRES.map { it.name } }
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightDp by remember { mutableStateOf(statusBarTop + 148.dp) }

    val displayList = if (TvShowsScreenStateHolder.searchQuery.isNotBlank() && TvShowsScreenStateHolder.searchResults.isNotEmpty()) {
        TvShowsScreenStateHolder.searchResults
    } else {
        TvShowsScreenStateHolder.tvList
    }

    LaunchedEffect(displayList) {
        if (displayList.isNotEmpty()) {
            com.oam.zenithmovies.ui.common.ZenithImagePrefetcher.prefetchUrls(
                context = context,
                urls = displayList.map { it.fullPosterUrl },
                maxCount = 24
            )
        }
    }

    val zenithColors = ZenithTheme.colors
    Box(modifier = Modifier.fillMaxSize()) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .layerBackdrop(quickMenuBackdrop)
            .background(zenithColors.background)
    ) {
        if (isLoading && displayList.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(gridBackdrop)
                    .padding(top = headerHeightDp)
            ) {
                GridPageSkeleton(showSearchBar = false)
            }
        } else {
            val scrollAnimConfig = rememberEffectiveScrollAnimationConfig()
            val gridMotion = rememberScrollMotionState(gridState.isScrollInProgress, scrollAnimConfig.enabled)
            // Vertical Scrolling Grid (3 Columns, up to 30 items) flowing behind Liquid Glass chrome
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = headerHeightDp + 6.dp,
                    bottom = floatingBottomBarClearance()
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(gridBackdrop)
            ) {
                items(displayList.size) { index ->
                    val tvShow = displayList[index]
                    Box(
                        modifier = Modifier.animatedGridCard(
                            gridState = gridState,
                            itemKey = index,
                            itemIndex = index,
                            columnIndex = index % 3,
                            totalColumns = 3,
                            motionState = gridMotion,
                            enabled = scrollAnimConfig.enabled,
                            style = scrollAnimConfig.style
                        )
                    ) {
                        TvPosterCard(
                            tvShow = tvShow,
                            isTop10 = (TvShowsScreenStateHolder.selectedGenreIndex == 1) && index < 10 && TvShowsScreenStateHolder.searchQuery.isBlank(),
                            cardWidth = 110.dp,
                            onClick = {
                                onTvClick(tvShow.id)
                            },
                            onLongClick = {
                                quickMenuTarget = com.oam.zenithmovies.ui.common.PosterQuickMenuTarget.fromTvShow(tvShow)
                            }
                        )
                    }
                }

                // Bottom Liquid Glass Pagination Controls (Prev, 1, 2, 3, 4 ... Next)
                if (TvShowsScreenStateHolder.searchQuery.isBlank() && displayList.isNotEmpty()) {
                    item(span = { GridItemSpan(3) }) {
                        PaginationBar(
                            currentPage = TvShowsScreenStateHolder.currentPage,
                            maxPages = TvShowsScreenStateHolder.maxKnownPage,
                            onPageSelected = { page ->
                                if (TvShowsScreenStateHolder.currentPage != page) {
                                    TvShowsScreenStateHolder.currentPage = page
                                    TvShowsScreenStateHolder.scrollIndex = 0
                                    TvShowsScreenStateHolder.scrollOffset = 0
                                    TvShowsScreenStateHolder.isLoaded = false
                                }
                            }
                        )
                    }
                }
            }
        }

        // Floating Header with Liquid Glass Search Bar & Sliding Genre Filter Chips
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            zenithColors.headerScrim.copy(alpha = 0.90f),
                            zenithColors.headerScrim.copy(alpha = 0.65f),
                            Color.Transparent
                        )
                    )
                )
                .onSizeChanged { size ->
                    headerHeightDp = with(density) { size.height.toDp() }
                }
                .statusBarsPadding()
                .padding(bottom = 8.dp)
        ) {
            ScreenHeaderPill(
                title = "TV Shows",
                icon = TablerIcons.DeviceTv,
                backdrop = gridBackdrop,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp)
            )

            LiquidGlassSearchField(
                query = TvShowsScreenStateHolder.searchQuery,
                onQueryChange = { q ->
                    TvShowsScreenStateHolder.searchQuery = q
                    if (q.length >= 3) {
                        coroutineScope.launch {
                            repository.searchTv(q).onSuccess { TvShowsScreenStateHolder.searchResults = it }
                        }
                    } else {
                        TvShowsScreenStateHolder.searchResults = emptyList()
                    }
                },
                placeholder = "Search TV shows...",
                backdrop = gridBackdrop,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            if (TvShowsScreenStateHolder.searchQuery.isBlank()) {
                LiquidGlassFilterChipBar(
                    labels = genreNames,
                    selectedIndex = TvShowsScreenStateHolder.selectedGenreIndex,
                    backdrop = gridBackdrop,
                    onSelected = { index ->
                        if (TvShowsScreenStateHolder.selectedGenreIndex != index) {
                            TvShowsScreenStateHolder.selectedGenreIndex = index
                            TvShowsScreenStateHolder.currentPage = 1
                            TvShowsScreenStateHolder.maxKnownPage = null
                            TvShowsScreenStateHolder.scrollIndex = 0
                            TvShowsScreenStateHolder.scrollOffset = 0
                            TvShowsScreenStateHolder.isLoaded = false
                        }
                    },
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }

    com.oam.zenithmovies.ui.common.PosterQuickMenuHost(
        target = quickMenuTarget,
        backdrop = quickMenuBackdrop,
        onDismiss = { quickMenuTarget = null },
        onViewDetails = { target ->
            if (target.tmdbId > 0) onTvClick(target.tmdbId)
        }
    )
    }
}
