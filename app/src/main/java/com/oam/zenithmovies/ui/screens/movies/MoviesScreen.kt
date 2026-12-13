package com.oam.zenithmovies.ui.screens.movies

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import com.oam.zenithmovies.ui.common.GridPageSkeleton
import com.oam.zenithmovies.ui.common.LiquidGlassDarkCanvas
import com.oam.zenithmovies.ui.common.LiquidGlassFilterChipBar
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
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
import com.oam.zenithmovies.data.api.MovieDto
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.data.repository.ContentRegionManager
import com.oam.zenithmovies.data.repository.MovieRepository
import com.oam.zenithmovies.ui.common.MoviePosterCard
import com.oam.zenithmovies.ui.common.VegaProviderBrowseContent
import com.oam.zenithmovies.ui.screens.player.PlayerActivity
import kotlinx.coroutines.launch

private data class MovieGenre(val name: String, val id: Int)

private val MOVIE_GENRES = listOf(
    MovieGenre("All", 0),
    MovieGenre("Trending", -1),
    MovieGenre("Popular", -2),
    MovieGenre("Action", 28),
    MovieGenre("Horror", 27),
    MovieGenre("Sci-Fi", 878),
    MovieGenre("Thriller", 53),
    MovieGenre("Comedy", 35),
    MovieGenre("Romance", 10749),
    MovieGenre("Adventure", 12),
    MovieGenre("Animation", 16),
    MovieGenre("Drama", 18),
    MovieGenre("Mystery", 9648)
)

object MoviesScreenStateHolder {
    var selectedGenreIndex by mutableIntStateOf(0)
    var currentPage by mutableIntStateOf(1)
    var moviesList by mutableStateOf<List<MovieDto>>(emptyList())
    var searchResults by mutableStateOf<List<MovieDto>>(emptyList())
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
        moviesList = emptyList()
        isLoaded = false
    }
}

@Composable
fun MoviesScreen(
    onMovieClick: (Int) -> Unit = {},
    onVegaPostClick: (VegaPost) -> Unit = {},
    repository: MovieRepository = remember { MovieRepository() }
) {
    val activeProviderId by CatalogProviderManager.selectedProviderIdFlow.collectAsState()
    if (activeProviderId != CatalogProviderManager.ALL_DEFAULT) {
        VegaProviderBrowseContent(
            providerId = activeProviderId,
            screenTitle = "Movies",
            preferTvSections = false,
            onPostClick = onVegaPostClick
        )
        return
    }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = MoviesScreenStateHolder.scrollIndex,
        initialFirstVisibleItemScrollOffset = MoviesScreenStateHolder.scrollOffset
    )

    // Save scroll state continuously
    LaunchedEffect(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) {
        MoviesScreenStateHolder.scrollIndex = gridState.firstVisibleItemIndex
        MoviesScreenStateHolder.scrollOffset = gridState.firstVisibleItemScrollOffset
    }

    var isLoading by remember { mutableStateOf(false) }

    fun loadMovies(genre: MovieGenre, page: Int) {
        isLoading = true
        coroutineScope.launch {
            repository.getMoviesPaged(genreId = genre.id, page = page, pageSize = 30)
                .onSuccess {
                    MoviesScreenStateHolder.moviesList = it
                    MoviesScreenStateHolder.isLoaded = true
                }
            isLoading = false
            if (MoviesScreenStateHolder.scrollIndex == 0 && MoviesScreenStateHolder.scrollOffset == 0) {
                gridState.scrollToItem(0)
            }
        }
    }

    val activeRegion by ContentRegionManager.effectiveRegionFlow.collectAsState()

    LaunchedEffect(MoviesScreenStateHolder.selectedGenreIndex, MoviesScreenStateHolder.currentPage, activeRegion) {
        if (MoviesScreenStateHolder.loadedRegion != activeRegion) {
            MoviesScreenStateHolder.resetForRegionChange(activeRegion)
        }
        if (MoviesScreenStateHolder.searchQuery.isBlank()) {
            if (!MoviesScreenStateHolder.isLoaded || MoviesScreenStateHolder.moviesList.isEmpty()) {
                loadMovies(MOVIE_GENRES[MoviesScreenStateHolder.selectedGenreIndex], MoviesScreenStateHolder.currentPage)
            }
        }
    }

    val density = LocalDensity.current
    val gridBackdrop = rememberLayerBackdrop()
    val genreNames = remember { MOVIE_GENRES.map { it.name } }
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightDp by remember { mutableStateOf(statusBarTop + 148.dp) }

    val displayList = if (MoviesScreenStateHolder.searchQuery.isNotBlank() && MoviesScreenStateHolder.searchResults.isNotEmpty()) {
        MoviesScreenStateHolder.searchResults
    } else {
        MoviesScreenStateHolder.moviesList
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
                    val movie = displayList[index]
                    MoviePosterCard(
                        movie = movie,
                        isTop10 = (MoviesScreenStateHolder.selectedGenreIndex == 1) && index < 10 && MoviesScreenStateHolder.searchQuery.isBlank(),
                        cardWidth = 110.dp,
                        onClick = {
                            onMovieClick(movie.id)
                        }
                    )
                }

                // Bottom Liquid Glass Pagination Controls (Prev, 1, 2, 3, 4 ... Next)
                if (MoviesScreenStateHolder.searchQuery.isBlank() && displayList.isNotEmpty()) {
                    item(span = { GridItemSpan(3) }) {
                        PaginationBar(
                            currentPage = MoviesScreenStateHolder.currentPage,
                            onPageSelected = { page ->
                                if (MoviesScreenStateHolder.currentPage != page) {
                                    MoviesScreenStateHolder.currentPage = page
                                    MoviesScreenStateHolder.scrollIndex = 0
                                    MoviesScreenStateHolder.scrollOffset = 0
                                    MoviesScreenStateHolder.isLoaded = false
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
                text = "Movies",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp)
            )

            LiquidGlassSearchField(
                query = MoviesScreenStateHolder.searchQuery,
                onQueryChange = { q ->
                    MoviesScreenStateHolder.searchQuery = q
                    if (q.length >= 3) {
                        coroutineScope.launch {
                            repository.searchMovies(q).onSuccess { MoviesScreenStateHolder.searchResults = it }
                        }
                    } else {
                        MoviesScreenStateHolder.searchResults = emptyList()
                    }
                },
                placeholder = "Search movies...",
                backdrop = gridBackdrop,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            if (MoviesScreenStateHolder.searchQuery.isBlank()) {
                LiquidGlassFilterChipBar(
                    labels = genreNames,
                    selectedIndex = MoviesScreenStateHolder.selectedGenreIndex,
                    backdrop = gridBackdrop,
                    onSelected = { index ->
                        if (MoviesScreenStateHolder.selectedGenreIndex != index) {
                            MoviesScreenStateHolder.selectedGenreIndex = index
                            MoviesScreenStateHolder.currentPage = 1
                            MoviesScreenStateHolder.scrollIndex = 0
                            MoviesScreenStateHolder.scrollOffset = 0
                            MoviesScreenStateHolder.isLoaded = false
                        }
                    },
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

/**
 * Reusable Liquid Glass pagination bar showing Prev, active/inactive page capsules, and Next.
 */
@Composable
fun PaginationBar(
    currentPage: Int,
    maxPages: Int = 10,
    onPageSelected: (Int) -> Unit
) {
    val context = LocalContext.current
    LiquidGlassDarkCanvas(
        color = Color.Black,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 20.dp)
    ) { barBackdrop ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Prev capsule
            if (currentPage > 1) {
                LiquidGlassPillButton(
                    backdrop = barBackdrop,
                    onClick = {
                        ZenithHaptics.click(context)
                        onPageSelected(currentPage - 1)
                    },
                    isPrimaryGlass = false,
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.padding(end = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Previous Page",
                        tint = Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Prev",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Dynamic page window: show 4-5 pages around current page
            val startPage = (currentPage - 2).coerceAtLeast(1)
            val endPage = (startPage + 4).coerceAtMost(maxPages)

            for (page in startPage..endPage) {
                val isCurrent = page == currentPage
                LiquidGlassPillButton(
                    backdrop = barBackdrop,
                    onClick = {
                        ZenithHaptics.tick(context)
                        onPageSelected(page)
                    },
                    isPrimaryGlass = isCurrent,
                    shape = CircleShape,
                    surfaceTint = if (isCurrent) {
                        Color(0xFFE50914).copy(alpha = 0.56f)
                    } else {
                        Color(0xFF1A1B26).copy(alpha = 0.54f)
                    },
                    fallbackTint = if (isCurrent) {
                        Color(0xFFE50914).copy(alpha = 0.85f)
                    } else {
                        Color(0xFF1E1E2A).copy(alpha = 0.90f)
                    },
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .size(36.dp)
                ) {
                    Text(
                        text = page.toString(),
                        color = if (isCurrent) Color.White else Color(0xFFC0C0CC),
                        fontSize = 13.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }

            // Next capsule
            if (currentPage < maxPages) {
                LiquidGlassPillButton(
                    backdrop = barBackdrop,
                    onClick = {
                        ZenithHaptics.click(context)
                        onPageSelected(currentPage + 1)
                    },
                    isPrimaryGlass = false,
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.padding(start = 6.dp)
                ) {
                    Text(
                        text = "Next",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Next Page",
                        tint = Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}
