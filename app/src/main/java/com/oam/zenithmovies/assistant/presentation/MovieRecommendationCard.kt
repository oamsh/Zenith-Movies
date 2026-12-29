package com.oam.zenithmovies.assistant.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.oam.zenithmovies.assistant.domain.ScoredMovieRecommendation
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.ui.theme.ZenithTheme
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MovieRecommendationCard(
    recommendation: ScoredMovieRecommendation,
    onViewDetails: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val movie = recommendation.movie
    val ratingText = if (movie.voteAverage > 0.0) {
        String.format(Locale.US, "%.1f", movie.voteAverage)
    } else {
        null
    }
    val yearText = movie.releaseYear?.toString()
    val genreSummary = movie.genreNames.take(3).joinToString(" · ")

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable {
                ZenithHaptics.click(context)
                onViewDetails(movie.id)
            },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = zenithColors.surface),
        border = BorderStroke(0.9.dp, zenithColors.cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(11.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            // Poster Thumbnail (reuses existing Coil image cache, lazy-loaded per visible card)
            Box(
                modifier = Modifier
                    .width(78.dp)
                    .height(114.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(zenithColors.surfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (!movie.fullPosterUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = movie.fullPosterUrl,
                        contentDescription = movie.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Movie,
                        contentDescription = null,
                        tint = zenithColors.textMuted,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = movie.title,
                    color = zenithColors.textPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                // Year · Rating · Primary Genres metadata row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (yearText != null) {
                        Text(
                            text = yearText,
                            color = zenithColors.textSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (ratingText != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = null,
                                tint = Color(0xFFFBBF24),
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = ratingText,
                                color = zenithColors.textPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (genreSummary.isNotBlank()) {
                        Text(
                            text = genreSummary,
                            color = zenithColors.textMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }

                // Short overview when available locally
                if (movie.overview.isNotBlank()) {
                    Text(
                        text = movie.overview,
                        color = zenithColors.textSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 15.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Match badges + View Details action row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FlowRow(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        recommendation.matchReasons.take(2).forEach { reason ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = zenithColors.accentSoft,
                                border = BorderStroke(0.6.dp, zenithColors.accentBorder)
                            ) {
                                Text(
                                    text = reason,
                                    color = zenithColors.accent,
                                    fontSize = 9.8.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            ZenithHaptics.click(context)
                            onViewDetails(movie.id)
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, zenithColors.accentBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = zenithColors.accentSoft,
                            contentColor = zenithColors.accent
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text(
                            text = "View Details",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}
