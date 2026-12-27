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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import kotlinx.coroutines.Job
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
import com.oam.zenithmovies.data.provider.OttMirrorClient
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.provider.vega.VegaProviderRepository
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.ui.common.VegaPostCard
import com.oam.zenithmovies.ui.common.ZenithToastManager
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
import com.oam.zenithmovies.ui.common.animatedGridCard
import com.oam.zenithmovies.ui.common.rememberEffectiveScrollAnimationConfig
import com.oam.zenithmovies.ui.common.rememberScrollMotionState
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import com.oam.zenithmovies.ui.theme.ZenithTheme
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
    val gridState = rememberLazyGridState()
    val scrollAnimConfig = rememberEffectiveScrollAnimationConfig()
    val gridMotion = rememberScrollMotionState(gridState.isScrollInProgress, scrollAnimConfig.enabled)

    val zenithColors = ZenithTheme.colors
    val quickMenuBackdrop = rememberLayerBackdrop()
    var quickMenuTarget by remember { mutableStateOf<com.oam.zenithmovies.ui.common.PosterQuickMenuTarget?>(null) }
    Box(modifier = Modifier.fillMaxSize()) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .layerBackdrop(quickMenuBackdrop)
            .background(zenithColors.background)
    ) {
        // Full Vertical Scrolling Grid (3 Columns) captured for floating Liquid Glass Back button
        LazyVerticalGrid(
            state = gridState,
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
                Box(
                    modifier = Modifier.animatedGridCard(
                        gridState = gridState,
                        itemKey = item.uniqueKey,
                        itemIndex = index,
                        columnIndex = index % 3,
                        totalColumns = 3,
                        motionState = gridMotion,
                        enabled = scrollAnimConfig.enabled,
                        style = scrollAnimConfig.style
                    )
                ) {
                    HomeMediaPosterCard(
                        item = item,
                        isTop10 = title.contains("Trending", ignoreCase = true) && index < 10,
                        cardWidth = 110.dp,
                        onClick = {
                            if (item.isTv) onTvClick(item.id) else onMovieClick(item.id)
                        },
                        onLongClick = {
                            quickMenuTarget = com.oam.zenithmovies.ui.common.PosterQuickMenuTarget.fromHomeMedia(item)
                        }
                    )
                }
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
                            zenithColors.headerScrim.copy(alpha = 0.88f),
                            zenithColors.headerScrim.copy(alpha = 0.56f),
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
                        color = zenithColors.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${items.size} Titles • Full Collection",
                        color = zenithColors.textSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }

    com.oam.zenithmovies.ui.common.PosterQuickMenuHost(
        target = quickMenuTarget,
        backdrop = quickMenuBackdrop,
        onDismiss = { quickMenuTarget = null },
        onViewDetails = { target ->
            if (target.tmdbId > 0) {
                if (target.isTv) onTvClick(target.tmdbId) else onMovieClick(target.tmdbId)
            }
        }
    )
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
    val isOttCatalog = providerId == CatalogProviderManager.OTT_COMBINED ||
        OttMirrorClient.OttProvider.fromId(providerId) != null
    val gridBackdrop = rememberLayerBackdrop()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    var currentPage by remember(providerId, filter) { mutableIntStateOf(1) }
    var maxKnownPage by remember(providerId, filter) { mutableStateOf<Int?>(null) }
    var lastLoadedPage by remember(providerId, filter) { mutableIntStateOf(if (initialPosts.isNotEmpty()) 1 else 0) }
    var posts by remember(providerId, filter) { mutableStateOf(initialPosts) }
    var isLoading by remember(providerId, filter) { mutableStateOf(initialPosts.isEmpty()) }
    var pendingScrollToTop by remember(providerId, filter) { mutableStateOf(false) }
    var artworkEnrichJob by remember(providerId, filter) { mutableStateOf<Job?>(null) }

    LaunchedEffect(providerId, filter, currentPage) {
        val targetPage = currentPage
        fun scheduleBackgroundArtwork(targetPosts: List<VegaPost>) {
            if (!isOttCatalog) return
            if (targetPosts.none { OttMirrorClient.isLowResMirrorUrl(it.imageUrl) || it.backdropUrl.isNullOrBlank() }) return
            artworkEnrichJob?.cancel()
            artworkEnrichJob = scope.launch {
                val upgraded = runCatching {
                    OttMirrorClient.enrichPostsArtwork(targetPosts, maxLookups = 30)
                }.getOrNull()
                if (!upgraded.isNullOrEmpty() && currentPage == targetPage) {
                    posts = upgraded
                }
            }
        }

        if (currentPage == 1 && initialPosts.isNotEmpty()) {
            posts = initialPosts
            lastLoadedPage = 1
            isLoading = false
            if (pendingScrollToTop) {
                gridState.scrollToItem(0)
                pendingScrollToTop = false
            }
            if (isOttCatalog && filter.startsWith("OTT")) {
                val paged = OttMirrorClient.getCombinedBrowsePage(filter, page = 1)
                maxKnownPage = paged.totalPages
            }
            if (isOttCatalog && initialPosts.any { it.title.isBlank() }) {
                val enriched = runCatching {
                    OttMirrorClient.resolveMissingPostMetadata(initialPosts, enrichArtwork = false)
                }.getOrDefault(initialPosts)
                if (enriched.isNotEmpty()) {
                    posts = enriched
                }
            }
            scheduleBackgroundArtwork(posts)
        } else if (lastLoadedPage == currentPage && posts.isNotEmpty()) {
            isLoading = false
            if (pendingScrollToTop) {
                gridState.scrollToItem(0)
                pendingScrollToTop = false
            }
            if (isOttCatalog && posts.any { it.title.isBlank() }) {
                val enriched = runCatching {
                    OttMirrorClient.resolveMissingPostMetadata(posts, enrichArtwork = false)
                }.getOrDefault(posts)
                if (enriched.isNotEmpty()) {
                    posts = enriched
                }
            }
            scheduleBackgroundArtwork(posts)
        } else {
            isLoading = true
            var fetchFailed = false
            val fetched = runCatching {
                val raw = VegaProviderRepository.getPosts(providerId, filter, currentPage)
                if (isOttCatalog && raw.any { it.title.isBlank() }) {
                    OttMirrorClient.resolveMissingPostMetadata(raw, enrichArtwork = false)
                } else {
                    raw
                }
            }.getOrElse {
                fetchFailed = true
                emptyList()
            }
            if (fetched.isNotEmpty()) {
                posts = fetched
                lastLoadedPage = currentPage
                isLoading = false
                if (pendingScrollToTop) {
                    gridState.scrollToItem(0)
                    pendingScrollToTop = false
                }
                scheduleBackgroundArtwork(fetched)
            } else if (!fetchFailed && currentPage > 1 && posts.isNotEmpty()) {
                val lastValid = (currentPage - 1).coerceAtLeast(1)
                maxKnownPage = lastValid
                lastLoadedPage = lastValid
                currentPage = lastValid
                pendingScrollToTop = false
                ZenithToastManager.show(context, "Reached the last page (Page $lastValid)")
            } else if (fetchFailed && currentPage > 1 && posts.isNotEmpty()) {
                val prev = (currentPage - 1).coerceAtLeast(1)
                lastLoadedPage = prev
                currentPage = prev
                pendingScrollToTop = false
                ZenithToastManager.show(context, "Unable to load page $currentPage")
            } else {
                posts = fetched
                lastLoadedPage = currentPage
                pendingScrollToTop = false
            }
            isLoading = false
        }
    }

    val zenithColors = ZenithTheme.colors
    val quickMenuBackdrop = rememberLayerBackdrop()
    var quickMenuTarget by remember { mutableStateOf<com.oam.zenithmovies.ui.common.PosterQuickMenuTarget?>(null) }
    Box(modifier = Modifier.fillMaxSize()) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .layerBackdrop(quickMenuBackdrop)
            .background(zenithColors.background)
    ) {
        if (isLoading && posts.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = zenithColors.accent)
            }
        } else {
            val scrollAnimConfig = rememberEffectiveScrollAnimationConfig()
            val gridMotion = rememberScrollMotionState(gridState.isScrollInProgress, scrollAnimConfig.enabled)
            LazyVerticalGrid(
                state = gridState,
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
                    val post = posts[index]
                    Box(
                        modifier = Modifier.animatedGridCard(
                            gridState = gridState,
                            itemKey = "${post.link}_$index",
                            itemIndex = index,
                            columnIndex = index % 3,
                            totalColumns = 3,
                            motionState = gridMotion,
                            enabled = scrollAnimConfig.enabled,
                            style = scrollAnimConfig.style
                        )
                    ) {
                        VegaPostCard(
                            post = post,
                            cardWidth = 110.dp,
                            onClick = { onPostClick(post) },
                            onLongClick = {
                                quickMenuTarget = com.oam.zenithmovies.ui.common.PosterQuickMenuTarget.fromVegaPost(post)
                            }
                        )
                    }
                }

                if (posts.isNotEmpty() && (!isOttCatalog || (maxKnownPage ?: 1) > 1)) {
                    item(span = { GridItemSpan(3) }) {
                        PaginationBar(
                            currentPage = currentPage,
                            maxPages = maxKnownPage,
                            hasNextPage = maxKnownPage == null || currentPage < (maxKnownPage ?: currentPage),
                            onPageSelected = { page ->
                                if (currentPage != page) {
                                    pendingScrollToTop = true
                                    currentPage = page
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
                            zenithColors.headerScrim.copy(alpha = 0.88f),
                            zenithColors.headerScrim.copy(alpha = 0.56f),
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
                        color = zenithColors.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Page $currentPage · ${posts.size} Titles",
                        color = zenithColors.textSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }

    com.oam.zenithmovies.ui.common.PosterQuickMenuHost(
        target = quickMenuTarget,
        backdrop = quickMenuBackdrop,
        onDismiss = { quickMenuTarget = null },
        onViewDetails = { target ->
            target.vegaPost?.let(onPostClick)
        }
    )
    }
}
