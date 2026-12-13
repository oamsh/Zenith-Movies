package com.oam.zenithmovies.ui.screens.category

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.provider.vega.VegaProviderRepository
import com.oam.zenithmovies.ui.common.VegaPostCard
import com.oam.zenithmovies.ui.screens.movies.PaginationBar
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.ui.common.HomeMediaPosterCard
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import compose.icons.TablerIcons
import compose.icons.tablericons.ArrowLeft

@Composable
fun CategoryDetailScreen(
    title: String,
    items: List<HomeMediaItem>,
    onBackClick: () -> Unit,
    onMovieClick: (Int) -> Unit,
    onTvClick: (Int) -> Unit
) {
    val context = LocalContext.current
    val gridBackdrop = rememberLayerBackdrop()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Full Vertical Scrolling Grid (3 Columns) captured for floating Liquid Glass Back button
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = statusBarTop + 72.dp,
                bottom = floatingBottomBarClearance()
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(gridBackdrop)
        ) {
            items(
                count = items.size,
                key = { index -> items[index].uniqueKey }
            ) { index ->
                val item = items[index]
                HomeMediaPosterCard(
                    item = item,
                    isTop10 = title.contains("Trending", ignoreCase = true) && index < 10,
                    cardWidth = 110.dp,
                    onClick = {
                        if (item.isTv) onTvClick(item.id) else onMovieClick(item.id)
                    }
                )
            }
        }

        // Top Header with Floating Circular Liquid Glass Back Button
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.88f),
                            Color.Black.copy(alpha = 0.56f),
                            Color.Transparent
                        )
                    )
                )
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassIconButton(
                    icon = TablerIcons.ArrowLeft,
                    contentDescription = "Back",
                    backdrop = gridBackdrop,
                    onClick = {
                        ZenithHaptics.tick(context, isNav = true)
                        onBackClick()
                    },
                    size = 42.dp,
                    iconSize = 22.dp
                )

                Spacer(modifier = Modifier.width(12.dp))

                Column {
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${items.size} Titles • Full Collection",
                        color = Color(0xFFB0B0BC),
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
fun VegaCategoryDetailScreen(
    providerId: String,
    title: String,
    filter: String,
    initialPosts: List<VegaPost>,
    onBackClick: () -> Unit,
    onPostClick: (VegaPost) -> Unit
) {
    val context = LocalContext.current
    val gridBackdrop = rememberLayerBackdrop()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val scope = rememberCoroutineScope()
    var currentPage by remember(providerId, filter) { mutableIntStateOf(1) }
    var posts by remember(providerId, filter) { mutableStateOf(initialPosts) }
    var isLoading by remember(providerId, filter) { mutableStateOf(initialPosts.isEmpty()) }

    fun loadPage(page: Int) {
        if (page == 1 && initialPosts.isNotEmpty() && currentPage == 1 && posts == initialPosts) {
            return
        }
        isLoading = true
        scope.launch {
            val fetched = runCatching {
                VegaProviderRepository.getPosts(providerId, filter, page)
            }.getOrDefault(emptyList())
            if (fetched.isNotEmpty() || page > 1) {
                posts = fetched
            }
            isLoading = false
        }
    }

    LaunchedEffect(providerId, filter, currentPage) {
        if (currentPage == 1 && initialPosts.isNotEmpty()) {
            posts = initialPosts
            isLoading = false
        } else {
            isLoading = true
            val fetched = runCatching {
                VegaProviderRepository.getPosts(providerId, filter, currentPage)
            }.getOrDefault(emptyList())
            posts = fetched
            isLoading = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (isLoading && posts.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color(0xFFE50914))
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = statusBarTop + 72.dp,
                    bottom = floatingBottomBarClearance()
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(gridBackdrop)
            ) {
                items(
                    count = posts.size,
                    key = { index -> "${posts[index].link}_$index" }
                ) { index ->
                    VegaPostCard(
                        post = posts[index],
                        cardWidth = 110.dp,
                        onClick = { onPostClick(posts[index]) }
                    )
                }

                if (posts.isNotEmpty()) {
                    item(span = { GridItemSpan(3) }) {
                        PaginationBar(
                            currentPage = currentPage,
                            onPageSelected = { page ->
                                if (currentPage != page) {
                                    currentPage = page
                                    loadPage(page)
                                }
                            }
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.88f),
                            Color.Black.copy(alpha = 0.56f),
                            Color.Transparent
                        )
                    )
                )
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassIconButton(
                    icon = TablerIcons.ArrowLeft,
                    contentDescription = "Back",
                    backdrop = gridBackdrop,
                    onClick = {
                        ZenithHaptics.tick(context, isNav = true)
                        onBackClick()
                    },
                    size = 42.dp,
                    iconSize = 22.dp
                )

                Spacer(modifier = Modifier.width(12.dp))

                Column {
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Page $currentPage · ${posts.size} Titles",
                        color = Color(0xFFB0B0BC),
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}
