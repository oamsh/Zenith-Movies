package com.oam.zenithmovies.ui.screens.details

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.data.repository.MovieRepository
import com.oam.zenithmovies.ui.common.HomeMediaPosterCard
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.PosterQuickMenuHost
import com.oam.zenithmovies.ui.common.PosterQuickMenuTarget
import com.oam.zenithmovies.ui.common.animatedGridCard
import com.oam.zenithmovies.ui.common.rememberEffectiveScrollAnimationConfig
import com.oam.zenithmovies.ui.common.rememberScrollMotionState
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import com.oam.zenithmovies.ui.theme.ZenithTheme
import compose.icons.TablerIcons
import compose.icons.tablericons.ArrowLeft

/**
 * Full-screen filmography grid for an actor or director, matching Zenith's standard
 * Liquid Glass navigation and poster grid aesthetic.
 */
@Composable
fun ActorFilmographyScreen(
    personId: Int,
    personName: String,
    profileUrl: String?,
    roleHint: String?,
    onBackClick: () -> Unit,
    onMovieClick: (Int) -> Unit,
    onTvClick: (Int) -> Unit
) {
    val context = LocalContext.current
    val repository = remember { MovieRepository() }
    val gridBackdrop = rememberLayerBackdrop()
    val quickMenuBackdrop = rememberLayerBackdrop()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val gridState = rememberLazyGridState()
    val scrollAnimConfig = rememberEffectiveScrollAnimationConfig()
    val gridMotion = rememberScrollMotionState(gridState.isScrollInProgress, scrollAnimConfig.enabled)
    val zenithColors = ZenithTheme.colors

    var items by remember(personId) { mutableStateOf<List<HomeMediaItem>>(emptyList()) }
    var isLoading by remember(personId) { mutableStateOf(true) }
    var errorText by remember(personId) { mutableStateOf<String?>(null) }
    var quickMenuTarget by remember { mutableStateOf<PosterQuickMenuTarget?>(null) }

    LaunchedEffect(personId) {
        isLoading = true
        errorText = null
        repository.getArtistFilmography(personId)
            .onSuccess { list ->
                items = list
                if (list.isEmpty()) {
                    errorText = "No movies or TV shows found for $personName."
                }
            }
            .onFailure { err ->
                errorText = err.localizedMessage ?: "Failed to load filmography."
            }
        isLoading = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(quickMenuBackdrop)
                .background(zenithColors.background)
        ) {
            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(gridBackdrop),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = zenithColors.accent)
                    }
                }
                items.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(gridBackdrop)
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = errorText ?: "No titles available.",
                            color = zenithColors.textSecondary,
                            fontSize = 14.sp
                        )
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(3),
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(gridBackdrop),
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = statusBarTop + 82.dp,
                            bottom = floatingBottomBarClearance()
                        ),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(
                            count = items.size,
                            key = { index -> items[index].uniqueKey }
                        ) { index ->
                            val media = items[index]
                            Box(
                                modifier = Modifier.animatedGridCard(
                                    gridState = gridState,
                                    itemKey = media.uniqueKey,
                                    itemIndex = index,
                                    columnIndex = index % 3,
                                    totalColumns = 3,
                                    motionState = gridMotion,
                                    enabled = scrollAnimConfig.enabled,
                                    style = scrollAnimConfig.style
                                )
                            ) {
                                HomeMediaPosterCard(
                                    item = media,
                                    cardWidth = 110.dp,
                                    onClick = {
                                        if (media.isTv) onTvClick(media.id) else onMovieClick(media.id)
                                    },
                                    onLongClick = {
                                        quickMenuTarget = PosterQuickMenuTarget.fromHomeMedia(media)
                                    }
                                )
                            }
                        }

                        item(span = { GridItemSpan(3) }) {
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                }
            }

            // Frosted Top App Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                zenithColors.headerScrim.copy(alpha = 0.90f),
                                zenithColors.headerScrim.copy(alpha = 0.62f),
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

                    Spacer(modifier = Modifier.width(10.dp))

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(zenithColors.surfaceElevated)
                            .border(1.dp, zenithColors.cardBorder, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!profileUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = profileUrl,
                                contentDescription = personName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = personName,
                                tint = zenithColors.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = personName,
                            color = zenithColors.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val countLabel = if (items.isNotEmpty()) "${items.size} Titles" else (roleHint ?: "Filmography")
                        Text(
                            text = if (!roleHint.isNullOrBlank() && items.isNotEmpty()) {
                                "$roleHint • $countLabel"
                            } else {
                                countLabel
                            },
                            color = zenithColors.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        PosterQuickMenuHost(
            target = quickMenuTarget,
            backdrop = quickMenuBackdrop,
            onDismiss = { quickMenuTarget = null },
            onViewDetails = { t ->
                if (t.isTv) onTvClick(t.tmdbId) else onMovieClick(t.tmdbId)
            }
        )
    }
}
