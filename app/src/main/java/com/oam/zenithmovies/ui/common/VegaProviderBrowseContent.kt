package com.oam.zenithmovies.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.snapshotFlow
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.data.provider.OttMirrorClient
import com.oam.zenithmovies.data.provider.vega.VegaCatalogSection
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.provider.vega.VegaProviderRepository
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import com.oam.zenithmovies.ui.screens.movies.PaginationBar
import com.oam.zenithmovies.ui.theme.ZenithTheme
import compose.icons.TablerIcons
import compose.icons.tablericons.DeviceTv
import compose.icons.tablericons.Movie
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class VegaBrowseTabState(
    val sections: List<VegaCatalogSection> = emptyList(),
    val selectedSectionIndex: Int = 0,
    val currentPage: Int = 1,
    val maxKnownPage: Int? = null,
    val lastLoadedKey: Triple<String, Int, Int>? = null,
    val posts: List<VegaPost> = emptyList(),
    val scrollIndex: Int = 0,
    val scrollOffset: Int = 0
)

private object VegaBrowseSessionCache {
    private val states = ConcurrentHashMap<String, VegaBrowseTabState>()

    fun key(providerId: String, preferTvSections: Boolean): String =
        "$providerId|$preferTvSections"

    fun get(key: String): VegaBrowseTabState? = states[key]

    fun update(key: String, transform: (VegaBrowseTabState) -> VegaBrowseTabState) {
        states.compute(key) { _, existing ->
            transform(existing ?: VegaBrowseTabState())
        }
    }
}

/**
 * Shared provider-scoped Movies/TV browsing grid with section/genre chips, pagination,
 * and strict provider-only search (zero TMDB fallback).
 */
@Composable
fun VegaProviderBrowseContent(
    providerId: String,
    screenTitle: String,
    preferTvSections: Boolean,
    onPostClick: (VegaPost) -> Unit
) {
    val context = LocalContext.current
    val isOttCombined = providerId == CatalogProviderManager.OTT_COMBINED
    val isOttCatalog = isOttCombined || OttMirrorClient.OttProvider.fromId(providerId) != null
    val ottSurface = if (preferTvSections) {
        OttMirrorClient.OttSurface.SERIES
    } else {
        OttMirrorClient.OttSurface.MOVIES
    }
    val providerName = remember(providerId) {
        CatalogProviderManager.getProviderInfo(providerId)?.displayName ?: providerId
    }
    val cacheKey = remember(providerId, preferTvSections) {
        VegaBrowseSessionCache.key(providerId, preferTvSections)
    }
    val restoredState = remember(cacheKey) { VegaBrowseSessionCache.get(cacheKey) }
    val coroutineScope = rememberCoroutineScope()
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = restoredState?.scrollIndex ?: 0,
        initialFirstVisibleItemScrollOffset = restoredState?.scrollOffset ?: 0
    )
    val gridBackdrop = rememberLayerBackdrop()
    val density = LocalDensity.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightDp by remember { mutableStateOf(statusBarTop + 148.dp) }

    var sections by remember(cacheKey) { mutableStateOf(restoredState?.sections.orEmpty()) }
    var selectedSectionIndex by remember(cacheKey) { mutableIntStateOf(restoredState?.selectedSectionIndex ?: 0) }
    var currentPage by remember(cacheKey) { mutableIntStateOf(restoredState?.currentPage ?: 1) }
    var maxKnownPage by remember(cacheKey) { mutableStateOf(restoredState?.maxKnownPage) }
    var lastLoadedKey by remember(cacheKey) { mutableStateOf(restoredState?.lastLoadedKey) }
    var posts by remember(cacheKey) { mutableStateOf(restoredState?.posts.orEmpty()) }
    var pendingScrollToTop by remember(cacheKey) { mutableStateOf(false) }
    var searchQuery by remember(cacheKey) { mutableStateOf("") }
    var searchResults by remember(cacheKey) { mutableStateOf<List<VegaPost>>(emptyList()) }
    var isLoading by remember(cacheKey) { mutableStateOf(restoredState?.posts.isNullOrEmpty()) }
    var isSearching by remember(cacheKey) { mutableStateOf(false) }
    var errorMessage by remember(cacheKey) { mutableStateOf<String?>(null) }
    var searchJob by remember(cacheKey) { mutableStateOf<Job?>(null) }
    var artworkEnrichJob by remember(cacheKey) { mutableStateOf<Job?>(null) }

    LaunchedEffect(cacheKey, gridState) {
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (idx, offset) ->
                VegaBrowseSessionCache.update(cacheKey) {
                    it.copy(scrollIndex = idx, scrollOffset = offset)
                }
            }
    }

    LaunchedEffect(providerId, preferTvSections) {
        val existing = VegaBrowseSessionCache.get(cacheKey)
        if (existing != null && existing.sections.isNotEmpty()) {
            if (existing.posts.isNotEmpty()) {
                isLoading = false
            }
            return@LaunchedEffect
        }
        isLoading = true
        errorMessage = null
        val ordered = if (isOttCombined) {
            runCatching {
                OttMirrorClient.getCombinedBrowseSections(ottSurface)
            }.getOrElse { err ->
                errorMessage = err.message ?: "Failed to load OTT Mirrors"
                emptyList()
            }
        } else {
            val (catalog, genres) = runCatching {
                VegaProviderRepository.getCatalogAndGenres(providerId)
            }.getOrElse { err ->
                errorMessage = err.message ?: "Failed to load $providerName"
                emptyList<VegaCatalogSection>() to emptyList()
            }

            val combined = (catalog + genres).distinctBy { it.filter to it.title }
            if (preferTvSections) {
                val tvMatching = combined.filter { s ->
                    val text = "${s.title} ${s.filter}".lowercase()
                    text.contains("series") || text.contains("tv") || text.contains("drama") || text.contains("anime")
                }
                if (tvMatching.isNotEmpty()) {
                    tvMatching + combined.filterNot { it in tvMatching }
                } else {
                    combined
                }
            } else {
                val movieMatching = combined.filter { s ->
                    val text = "${s.title} ${s.filter}".lowercase()
                    text.contains("movie") || text.contains("film") || text.contains("latest") || text.contains("new") || text.contains("trending")
                }
                if (movieMatching.isNotEmpty()) {
                    movieMatching + combined.filterNot { it in movieMatching }
                } else {
                    combined
                }
            }
        }
        sections = ordered
        selectedSectionIndex = 0
        currentPage = 1
        maxKnownPage = null
        lastLoadedKey = null
        VegaBrowseSessionCache.update(cacheKey) {
            it.copy(
                sections = ordered,
                selectedSectionIndex = 0,
                currentPage = 1,
                maxKnownPage = null,
                lastLoadedKey = null
            )
        }
        if (ordered.isEmpty() && errorMessage == null) {
            isLoading = false
        }
    }

    LaunchedEffect(providerId, sections, selectedSectionIndex, currentPage) {
        val activeSection = sections.getOrNull(selectedSectionIndex) ?: return@LaunchedEffect
        if (searchQuery.isNotBlank()) return@LaunchedEffect
        val key = Triple(providerId, selectedSectionIndex, currentPage)
        if (lastLoadedKey == key && posts.isNotEmpty()) {
            if (pendingScrollToTop) {
                gridState.scrollToItem(0)
                pendingScrollToTop = false
            }
            return@LaunchedEffect
        }

        val targetSectionIdx = selectedSectionIndex
        val targetPage = currentPage
        val syncScroll: suspend () -> Unit = {
            if (pendingScrollToTop) {
                gridState.scrollToItem(0)
                pendingScrollToTop = false
            }
        }
        val persistState: () -> Unit = {
            VegaBrowseSessionCache.update(cacheKey) {
                it.copy(
                    sections = sections,
                    selectedSectionIndex = selectedSectionIndex,
                    currentPage = currentPage,
                    maxKnownPage = maxKnownPage,
                    lastLoadedKey = lastLoadedKey,
                    posts = posts
                )
            }
        }

        if (isOttCombined) {
            errorMessage = null
            val instantPage = OttMirrorClient.getCachedBrowsePage(
                filter = activeSection.filter,
                page = targetPage,
                fallbackSurface = ottSurface
            )
            if (instantPage.posts.isNotEmpty()) {
                posts = instantPage.posts
                maxKnownPage = instantPage.totalPages
                lastLoadedKey = key
                isLoading = false
                persistState()
                syncScroll()
            } else {
                isLoading = true
                val fastPage = runCatching {
                    OttMirrorClient.getCombinedBrowsePageFast(
                        filter = activeSection.filter,
                        page = targetPage,
                        fallbackSurface = ottSurface
                    )
                }.getOrDefault(OttMirrorClient.OttBrowsePageResult(emptyList(), targetPage, 1))
                if (fastPage.posts.isNotEmpty()) {
                    posts = fastPage.posts
                    maxKnownPage = fastPage.totalPages
                    isLoading = false
                    persistState()
                    syncScroll()
                }
            }

            // Verify/resolve missing titles and strict Movies-only / TV Shows-only classification (without blocking on TMDB artwork)
            val verifiedPage = runCatching {
                OttMirrorClient.getCombinedBrowsePage(
                    filter = activeSection.filter,
                    page = targetPage,
                    fallbackSurface = ottSurface
                )
            }.getOrElse { err ->
                if (posts.isEmpty()) errorMessage = err.message ?: "Unable to fetch $providerName catalog"
                OttMirrorClient.OttBrowsePageResult(emptyList(), targetPage, 1)
            }
            if (verifiedPage.posts.isNotEmpty()) {
                posts = verifiedPage.posts
                maxKnownPage = verifiedPage.totalPages
                lastLoadedKey = key
                isLoading = false
                persistState()
                syncScroll()

                // Non-blocking background TMDB HD artwork upgrade so page turns stay instant
                val pagePosts = verifiedPage.posts
                if (pagePosts.any { OttMirrorClient.isLowResMirrorUrl(it.imageUrl) || it.backdropUrl.isNullOrBlank() }) {
                    artworkEnrichJob?.cancel()
                    artworkEnrichJob = coroutineScope.launch {
                        val enriched = runCatching {
                            OttMirrorClient.enrichPostsArtwork(pagePosts, maxLookups = 30)
                        }.getOrNull()
                        if (!enriched.isNullOrEmpty() && currentPage == targetPage && selectedSectionIndex == targetSectionIdx) {
                            posts = enriched
                            VegaBrowseSessionCache.update(cacheKey) { it.copy(posts = enriched) }
                        }
                    }
                }
            } else if (targetPage > 1 && posts.isNotEmpty()) {
                val lastValid = (targetPage - 1).coerceAtLeast(1)
                maxKnownPage = lastValid
                lastLoadedKey = Triple(providerId, targetSectionIdx, lastValid)
                currentPage = lastValid
                pendingScrollToTop = false
                persistState()
                ZenithToastManager.show(context, "Reached the last page (Page $lastValid)")
            } else if (posts.isEmpty()) {
                maxKnownPage = verifiedPage.totalPages
                lastLoadedKey = key
                persistState()
            }
            isLoading = false
            return@LaunchedEffect
        }

        isLoading = true
        errorMessage = null
        var fetchFailed = false
        val fetched = runCatching {
            VegaProviderRepository.getPosts(providerId, activeSection.filter, targetPage)
        }.getOrElse { err ->
            fetchFailed = true
            errorMessage = err.message ?: "Unable to fetch $providerName catalog"
            emptyList()
        }
        if (fetched.isNotEmpty()) {
            posts = fetched
            lastLoadedKey = key
            isLoading = false
            persistState()
            syncScroll()
        } else if (!fetchFailed && targetPage > 1 && posts.isNotEmpty()) {
            val lastValid = (targetPage - 1).coerceAtLeast(1)
            maxKnownPage = lastValid
            lastLoadedKey = Triple(providerId, targetSectionIdx, lastValid)
            currentPage = lastValid
            isLoading = false
            pendingScrollToTop = false
            persistState()
            ZenithToastManager.show(context, "Reached the last page (Page $lastValid)")
        } else if (fetchFailed && currentPage > 1 && posts.isNotEmpty()) {
            val prev = (currentPage - 1).coerceAtLeast(1)
            lastLoadedKey = Triple(providerId, selectedSectionIndex, prev)
            currentPage = prev
            isLoading = false
            ZenithToastManager.show(context, "Unable to load page $currentPage")
        } else {
            posts = emptyList()
            lastLoadedKey = key
            isLoading = false
        }
    }

    val isInSearch = searchQuery.isNotBlank()
    val displayPosts = if (isInSearch) searchResults else posts
    val chipLabels = remember(sections) { sections.map { it.title } }

    val zenithColors = ZenithTheme.colors
    val quickMenuBackdrop = rememberLayerBackdrop()
    var quickMenuTarget by remember { mutableStateOf<PosterQuickMenuTarget?>(null) }
    Box(modifier = Modifier.fillMaxSize()) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .layerBackdrop(quickMenuBackdrop)
            .background(zenithColors.background)
    ) {
        when {
            (isLoading || (isInSearch && isSearching)) && displayPosts.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(gridBackdrop)
                        .padding(top = headerHeightDp)
                ) {
                    GridPageSkeleton(showSearchBar = false)
                }
            }

            displayPosts.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = headerHeightDp, bottom = floatingBottomBarClearance())
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (isInSearch) {
                                if (isOttCombined) {
                                    "No titles found in Netflix, Prime & Disney+ for \"$searchQuery\""
                                } else {
                                    "No titles found in $providerName for \"$searchQuery\""
                                }
                            } else {
                                errorMessage ?: "No items available in $providerName"
                            },
                            color = zenithColors.textSecondary,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center
                        )
                        if (!isInSearch && sections.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = {
                                    val sec = sections.getOrNull(selectedSectionIndex) ?: return@Button
                                    isLoading = true
                                    errorMessage = null
                                    coroutineScope.launch {
                                        posts = runCatching {
                                            if (isOttCombined) {
                                                OttMirrorClient.getCombinedBrowsePosts(sec.filter, ottSurface)
                                            } else {
                                                VegaProviderRepository.getPosts(providerId, sec.filter, currentPage)
                                            }
                                        }.getOrElse {
                                            errorMessage = it.message
                                            emptyList()
                                        }
                                        isLoading = false
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ZenithTheme.colors.accent,
                                    contentColor = ZenithTheme.colors.onAccent
                                )
                            ) {
                                Text("Retry", color = ZenithTheme.colors.onAccent, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            else -> {
                val scrollAnimConfig = rememberEffectiveScrollAnimationConfig()
                val gridMotion = rememberScrollMotionState(gridState.isScrollInProgress, scrollAnimConfig.enabled)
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
                    items(displayPosts.size, key = { idx -> "${displayPosts[idx].link}_$idx" }) { idx ->
                        val post = displayPosts[idx]
                        Box(
                            modifier = Modifier.animatedGridCard(
                                gridState = gridState,
                                itemKey = "${post.link}_$idx",
                                itemIndex = idx,
                                columnIndex = idx % 3,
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
                                    quickMenuTarget = PosterQuickMenuTarget.fromVegaPost(post)
                                }
                            )
                        }
                    }

                    if (!isInSearch && displayPosts.isNotEmpty() && (!isOttCatalog || (maxKnownPage ?: 1) > 1)) {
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
        }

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
                title = "$screenTitle · $providerName",
                icon = if (preferTvSections) TablerIcons.DeviceTv else TablerIcons.Movie,
                fontSize = 18.sp,
                backdrop = gridBackdrop,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)
            )

            LiquidGlassSearchField(
                query = searchQuery,
                onQueryChange = { q ->
                    searchQuery = q
                    searchJob?.cancel()
                    if (q.trim().length >= 2) {
                        isSearching = true
                        searchJob = coroutineScope.launch {
                            delay(350)
                            searchResults = runCatching {
                                if (isOttCombined) {
                                    OttMirrorClient.searchCombinedPosts(q)
                                } else {
                                    VegaProviderRepository.searchPosts(providerId, q, page = 1)
                                }
                            }.getOrDefault(emptyList())
                            isSearching = false
                        }
                    } else {
                        isSearching = false
                        searchResults = emptyList()
                    }
                },
                placeholder = if (isOttCombined) {
                    "Search Netflix, Prime & Disney+..."
                } else {
                    "Search in $providerName..."
                },
                backdrop = gridBackdrop,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            if (searchQuery.isBlank() && chipLabels.isNotEmpty()) {
                LiquidGlassFilterChipBar(
                    labels = chipLabels,
                    selectedIndex = selectedSectionIndex.coerceIn(0, chipLabels.lastIndex),
                    backdrop = gridBackdrop,
                    onSelected = { idx ->
                        if (selectedSectionIndex != idx) {
                            pendingScrollToTop = true
                            selectedSectionIndex = idx
                            currentPage = 1
                            maxKnownPage = null
                            lastLoadedKey = null
                            VegaBrowseSessionCache.update(cacheKey) {
                                it.copy(
                                    selectedSectionIndex = idx,
                                    currentPage = 1,
                                    maxKnownPage = null,
                                    lastLoadedKey = null
                                )
                            }
                        }
                    },
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }

    PosterQuickMenuHost(
        target = quickMenuTarget,
        backdrop = quickMenuBackdrop,
        onDismiss = { quickMenuTarget = null },
        onViewDetails = { target ->
            target.vegaPost?.let(onPostClick)
        }
    )
    }
}
