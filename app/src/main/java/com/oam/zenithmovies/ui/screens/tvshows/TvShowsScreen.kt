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
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.data.repository.ContentRegionManager
import com.oam.zenithmovies.data.repository.MovieRepository
import com.oam.zenithmovies.ui.common.TvPosterCard
import com.oam.zenithmovies.ui.common.VegaProviderBrowseContent
import com.oam.zenithmovies.ui.screens.movies.PaginationBar
import com.oam.zenithmovies.ui.screens.player.PlayerActivity
import kotlinx.coroutines.launch

private data class TvGenre(val name: String, val id: Int)

private val TV_GENRES = listOf(
    TvGenre("All", 0),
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
    val activeProviderId by CatalogProviderManager.selectedProviderIdFlow.collectAsState()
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
        isLoading = true
        coroutineScope.launch {
            repository.getTvPaged(genreId = genre.id, page = page, pageSize = 30)
                .onSuccess {
                    TvShowsScreenStateHolder.tvList = it
                    TvShowsScreenStateHolder.isLoaded = true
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
    val genreNames = remember { TV_GENRES.map { it.name } }
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightDp by remember { mutableStateOf(statusBarTop + 148.dp) }

    val displayList = if (TvShowsScreenStateHolder.searchQuery.isNotBlank() && TvShowsScreenStateHolder.searchResults.isNotEmpty()) {
        TvShowsScreenStateHolder.searchResults
    } else {
        TvShowsScreenStateHolder.tvList
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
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
                    TvPosterCard(
                        tvShow = tvShow,
                        isTop10 = (TvShowsScreenStateHolder.selectedGenreIndex == 1) && index < 10 && TvShowsScreenStateHolder.searchQuery.isBlank(),
                        cardWidth = 110.dp,
                        onClick = {
                            onTvClick(tvShow.id)
                        }
                    )
                }

                // Bottom Liquid Glass Pagination Controls (Prev, 1, 2, 3, 4 ... Next)
                if (TvShowsScreenStateHolder.searchQuery.isBlank() && displayList.isNotEmpty()) {
                    item(span = { GridItemSpan(3) }) {
                        PaginationBar(
                            currentPage = TvShowsScreenStateHolder.currentPage,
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
                            Color.Black.copy(alpha = 0.88f),
                            Color.Black.copy(alpha = 0.62f),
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
            Text(
                text = "TV Shows",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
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
}
