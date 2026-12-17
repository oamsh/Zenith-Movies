package com.oam.zenithmovies.ui.common

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.oam.zenithmovies.ui.theme.ZenithTheme

/**
 * Animated Shimmer Modifier that renders a fluid, premium cinematic ghost shimmer.
 */
@Composable
fun Modifier.shimmerEffect(
    shape: Shape = RoundedCornerShape(8.dp)
): Modifier {
    val zenithColors = ZenithTheme.colors
    if (zenithColors.performanceMode) {
        return this
            .clip(shape)
            .background(zenithColors.shimmerBase)
    }

    val transition = rememberInfiniteTransition(label = "shimmerTransition")
    val translateAnim by transition.animateFloat(
        initialValue = -800f,
        targetValue = 1800f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerTranslate"
    )

    val shimmerColors = listOf(
        zenithColors.shimmerBase,
        zenithColors.shimmerHighlight,
        zenithColors.shimmerBase
    )

    val brush = Brush.linearGradient(
        colors = shimmerColors,
        start = Offset(x = translateAnim - 350f, y = translateAnim - 350f),
        end = Offset(x = translateAnim, y = translateAnim)
    )

    return this
        .clip(shape)
        .background(brush)
}

/**
 * Ghost Skeleton UI for HomeScreen while initial TMDB feeds load.
 */
@Composable
fun HomeScreenSkeleton() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ZenithTheme.colors.background)
    ) {
        // Hero Banner Skeleton
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(490.dp)
                .shimmerEffect(RoundedCornerShape(0.dp))
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 24.dp)
            ) {
                // Film branding pill
                Box(
                    modifier = Modifier
                        .size(width = 65.dp, height = 14.dp)
                        .shimmerEffect(RoundedCornerShape(3.dp))
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Title placeholder
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .height(34.dp)
                        .shimmerEffect(RoundedCornerShape(6.dp))
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Metadata row placeholder
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .width(160.dp)
                            .height(16.dp)
                            .shimmerEffect(RoundedCornerShape(4.dp))
                    )
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(16.dp)
                            .shimmerEffect(RoundedCornerShape(4.dp))
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Play button placeholder
                Box(
                    modifier = Modifier
                        .width(115.dp)
                        .height(42.dp)
                        .shimmerEffect(RoundedCornerShape(8.dp))
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Category Row 1 Skeleton
        CategoryRowSkeleton(titleWidth = 140.dp)

        Spacer(modifier = Modifier.height(16.dp))

        // Category Row 2 Skeleton
        CategoryRowSkeleton(titleWidth = 120.dp)
    }
}

@Composable
private fun CategoryRowSkeleton(titleWidth: androidx.compose.ui.unit.Dp) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .width(titleWidth)
                .height(20.dp)
                .shimmerEffect(RoundedCornerShape(4.dp))
        )

        Spacer(modifier = Modifier.height(10.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(5) {
                Box(
                    modifier = Modifier
                        .width(115.dp)
                        .height(165.dp)
                        .shimmerEffect(RoundedCornerShape(10.dp))
                )
            }
        }
    }
}

/**
 * Ghost Skeleton UI for MovieDetailsScreen & TvShowDetailsScreen while details load.
 */
@Composable
fun DetailsScreenSkeleton() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ZenithTheme.colors.background)
    ) {
        // Hero backdrop placeholder
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(440.dp)
                .shimmerEffect(RoundedCornerShape(0.dp))
        ) {
            // Top back button placeholder
            Box(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(start = 12.dp, top = 10.dp)
                    .size(40.dp)
                    .shimmerEffect(CircleShape)
            )

            // Bottom title and metadata
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.65f)
                        .height(38.dp)
                        .shimmerEffect(RoundedCornerShape(6.dp))
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .width(180.dp)
                            .height(16.dp)
                            .shimmerEffect(RoundedCornerShape(4.dp))
                    )
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .height(16.dp)
                            .shimmerEffect(RoundedCornerShape(4.dp))
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Play Button placeholder
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .height(48.dp)
                .shimmerEffect(RoundedCornerShape(8.dp))
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Synopsis lines placeholder
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .shimmerEffect(RoundedCornerShape(4.dp))
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .height(14.dp)
                    .shimmerEffect(RoundedCornerShape(4.dp))
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(14.dp)
                    .shimmerEffect(RoundedCornerShape(4.dp))
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Director & Writers placeholders
            Row {
                Box(
                    modifier = Modifier
                        .width(75.dp)
                        .height(14.dp)
                        .shimmerEffect(RoundedCornerShape(4.dp))
                )
                Spacer(modifier = Modifier.width(16.dp))
                Box(
                    modifier = Modifier
                        .width(140.dp)
                        .height(14.dp)
                        .shimmerEffect(RoundedCornerShape(4.dp))
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row {
                Box(
                    modifier = Modifier
                        .width(75.dp)
                        .height(14.dp)
                        .shimmerEffect(RoundedCornerShape(4.dp))
                )
                Spacer(modifier = Modifier.width(16.dp))
                Box(
                    modifier = Modifier
                        .width(190.dp)
                        .height(14.dp)
                        .shimmerEffect(RoundedCornerShape(4.dp))
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Cast avatars row placeholder
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            repeat(4) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .shimmerEffect(CircleShape)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(60.dp)
                            .height(12.dp)
                            .shimmerEffect(RoundedCornerShape(4.dp))
                    )
                }
            }
        }
    }
}

/**
 * Ghost Skeleton UI for Movies tab, TV Shows tab, and Category Grids.
 */
@Composable
fun GridPageSkeleton(
    showSearchBar: Boolean = true
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ZenithTheme.colors.background)
            .statusBarsPadding()
    ) {
        // Header title
        Box(
            modifier = Modifier
                .padding(start = 16.dp, top = 12.dp, bottom = 8.dp)
                .width(110.dp)
                .height(28.dp)
                .shimmerEffect(RoundedCornerShape(6.dp))
        )

        if (showSearchBar) {
            // Search Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .height(48.dp)
                    .shimmerEffect(RoundedCornerShape(12.dp))
            )

            // Chips row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                repeat(4) {
                    Box(
                        modifier = Modifier
                            .width(68.dp)
                            .height(30.dp)
                            .shimmerEffect(RoundedCornerShape(20.dp))
                    )
                }
            }
        }

        // 3-Column Poster Grid
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(12) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .shimmerEffect(RoundedCornerShape(10.dp))
                )
            }
        }
    }
}
