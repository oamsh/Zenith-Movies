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
import com.oam.zenithmovies.data.provider.vega.VegaCatalogSection
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.provider.vega.VegaProviderRepository
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import com.oam.zenithmovies.ui.screens.movies.PaginationBar
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val providerName = remember(providerId) {
        CatalogProviderManager.getProviderInfo(providerId)?.displayName ?: providerId
    }
    val coroutineScope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val gridBackdrop = rememberLayerBackdrop()
    val density = LocalDensity.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightDp by remember { mutableStateOf(statusBarTop + 148.dp) }

    var sections by remember(providerId, preferTvSections) { mutableStateOf<List<VegaCatalogSection>>(emptyList()) }
    var selectedSectionIndex by remember(providerId, preferTvSections) { mutableIntStateOf(0) }
    var currentPage by remember(providerId, preferTvSections) { mutableIntStateOf(1) }
    var maxKnownPage by remember(providerId, preferTvSections) { mutableStateOf<Int?>(null) }
    var lastLoadedKey by remember(providerId, preferTvSections) { mutableStateOf<Triple<String, Int, Int>?>(null) }
    var posts by remember(providerId, preferTvSections) { mutableStateOf<List<VegaPost>>(emptyList()) }
    var searchQuery by remember(providerId, preferTvSections) { mutableStateOf("") }
    var searchResults by remember(providerId, preferTvSections) { mutableStateOf<List<VegaPost>>(emptyList()) }
    var isLoading by remember(providerId, preferTvSections) { mutableStateOf(true) }
    var isSearching by remember(providerId, preferTvSections) { mutableStateOf(false) }
    var errorMessage by remember(providerId, preferTvSections) { mutableStateOf<String?>(null) }
    var searchJob by remember(providerId, preferTvSections) { mutableStateOf<Job?>(null) }

    LaunchedEffect(providerId, preferTvSections) {
        isLoading = true
        errorMessage = null
        val (catalog, genres) = runCatching {
            VegaProviderRepository.getCatalogAndGenres(providerId)
        }.getOrElse { err ->
            errorMessage = err.message ?: "Failed to load $providerName"
            emptyList<VegaCatalogSection>() to emptyList()
        }

        val combined = (catalog + genres).distinctBy { it.filter to it.title }
        val ordered = if (preferTvSections) {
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
        sections = ordered
        selectedSectionIndex = 0
        currentPage = 1
        maxKnownPage = null
        lastLoadedKey = null
        if (ordered.isEmpty() && errorMessage == null) {
            isLoading = false
        }
    }

    LaunchedEffect(providerId, sections, selectedSectionIndex, currentPage) {
        val activeSection = sections.getOrNull(selectedSectionIndex) ?: return@LaunchedEffect
        if (searchQuery.isNotBlank()) return@LaunchedEffect
        val key = Triple(providerId, selectedSectionIndex, currentPage)
        if (lastLoadedKey == key && posts.isNotEmpty()) return@LaunchedEffect

        isLoading = true
        errorMessage = null
        var fetchFailed = false
        val fetched = runCatching {
            VegaProviderRepository.getPosts(providerId, activeSection.filter, currentPage)
        }.getOrElse { err ->
            fetchFailed = true
            errorMessage = err.message ?: "Unable to fetch $providerName catalog"
            emptyList()
        }
        if (fetched.isNotEmpty()) {
            posts = fetched
            lastLoadedKey = key
            isLoading = false
            gridState.scrollToItem(0)
        } else if (!fetchFailed && currentPage > 1 && posts.isNotEmpty()) {
            val lastValid = (currentPage - 1).coerceAtLeast(1)
            maxKnownPage = lastValid
            lastLoadedKey = Triple(providerId, selectedSectionIndex, lastValid)
            currentPage = lastValid
            isLoading = false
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
    Box(
        modifier = Modifier
            .fillMaxSize()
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
                                "No titles found in $providerName for \"$searchQuery\""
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
                                            VegaProviderRepository.getPosts(providerId, sec.filter, currentPage)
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
                        VegaPostCard(
                            post = post,
                            cardWidth = 110.dp,
                            onClick = { onPostClick(post) }
                        )
                    }

                    if (!isInSearch && displayPosts.isNotEmpty()) {
                        item(span = { GridItemSpan(3) }) {
                            PaginationBar(
                                currentPage = currentPage,
                                maxPages = maxKnownPage,
                                onPageSelected = { page ->
                                    if (currentPage != page) {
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
            Text(
                text = "$screenTitle · $providerName",
                color = zenithColors.textPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp)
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
                                VegaProviderRepository.searchPosts(providerId, q, page = 1)
                            }.getOrDefault(emptyList())
                            isSearching = false
                        }
                    } else {
                        isSearching = false
                        searchResults = emptyList()
                    }
                },
                placeholder = "Search in $providerName...",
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
                            selectedSectionIndex = idx
                            currentPage = 1
                            maxKnownPage = null
                            lastLoadedKey = null
                        }
                    },
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}
