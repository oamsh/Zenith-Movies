package com.oam.zenithmovies.ui.common

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.data.api.MovieDto
import com.oam.zenithmovies.data.api.TvDto
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.ui.theme.ZenithTheme
import java.util.Collections

object ZenithImagePrefetcher {
    private val enqueuedUrls = Collections.synchronizedSet(LinkedHashSet<String>())
    private const val MAX_TRACKED_URLS = 400

    fun prefetchUrls(
        context: android.content.Context,
        urls: Iterable<String?>,
        maxCount: Int = 36
    ) {
        val perfMode = runCatching {
            AppearancePreferencesManager.getInstance(context).currentConfig.performanceModeEnabled
        }.getOrDefault(false)
        val effectiveLimit = if (perfMode) minOf(maxCount, 12) else maxCount
        if (effectiveLimit <= 0) return

        val loader = context.imageLoader
        var count = 0
        for (raw in urls) {
            if (count >= effectiveLimit) break
            val url = raw?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) } ?: continue
            val added = synchronized(enqueuedUrls) {
                if (enqueuedUrls.size >= MAX_TRACKED_URLS) {
                    enqueuedUrls.clear()
                }
                enqueuedUrls.add(url)
            }
            if (!added) continue
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(url)
                    .memoryCacheKey(url)
                    .diskCacheKey(url)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .allowHardware(true)
                    .build()
            )
            count++
        }
    }
}

/**
 * Shared internal poster card renderer to keep Movie, TV, and mixed Home cards visually consistent
 * without duplicating badge/layout markup.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PosterCardContent(
    title: String,
    subtitle: String,
    posterUrl: String?,
    voteAverage: Double,
    isTop10: Boolean,
    cardWidth: Dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    Column(
        modifier = Modifier
            .width(cardWidth)
            .combinedClickable(
                onClick = {
                    ZenithHaptics.click(context)
                    onClick()
                },
                onLongClick = onLongClick?.let { longPress ->
                    {
                        ZenithHaptics.heavyClick(context)
                        longPress()
                    }
                }
            )
    ) {
        Card(
            shape = RoundedCornerShape(8.dp),
            colors = CardDefaults.cardColors(containerColor = zenithColors.surface),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                val imageRequest = androidx.compose.runtime.remember(posterUrl) {
                    posterUrl?.takeIf { it.isNotBlank() }?.let { url ->
                        ImageRequest.Builder(context)
                            .data(url)
                            .memoryCacheKey(url)
                            .diskCacheKey(url)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .allowHardware(true)
                            .crossfade(false)
                            .build()
                    }
                }
                AsyncImage(
                    model = imageRequest,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                // TOP 10 Badge in top-right corner
                if (isTop10) {
                    Surface(
                        color = zenithColors.accent,
                        shape = RoundedCornerShape(bottomStart = 5.dp, topEnd = 8.dp),
                        modifier = Modifier.align(Alignment.TopEnd)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "TOP",
                                color = zenithColors.onAccent,
                                fontSize = 7.sp,
                                fontWeight = FontWeight.ExtraBold,
                                lineHeight = 8.sp
                            )
                            Text(
                                text = "10",
                                color = zenithColors.onAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                lineHeight = 10.sp
                            )
                        }
                    }
                } else if (voteAverage > 0) {
                    // Subtle Rating Badge (when not Top 10)
                    Surface(
                        color = Color.Black.copy(alpha = 0.75f),
                        shape = RoundedCornerShape(bottomEnd = 6.dp),
                        modifier = Modifier.align(Alignment.TopStart)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = null,
                                tint = Color(0xFFFFD700),
                                modifier = Modifier.size(10.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = String.format("%.1f", voteAverage),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = title,
            color = zenithColors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Text(
            text = subtitle,
            color = zenithColors.textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Reusable clean cinematic movie poster card.
 */
@Composable
fun MoviePosterCard(
    movie: MovieDto,
    isTop10: Boolean = false,
    cardWidth: Dp = 124.dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    PosterCardContent(
        title = movie.title,
        subtitle = movie.releaseDate?.take(4)?.takeIf { it.isNotBlank() } ?: "Movie",
        posterUrl = movie.fullPosterUrl,
        voteAverage = movie.voteAverage,
        isTop10 = isTop10,
        cardWidth = cardWidth,
        onClick = onClick,
        onLongClick = onLongClick
    )
}

/**
 * Reusable clean cinematic TV series poster card.
 */
@Composable
fun TvPosterCard(
    tvShow: TvDto,
    isTop10: Boolean = false,
    cardWidth: Dp = 124.dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    PosterCardContent(
        title = tvShow.name,
        subtitle = tvShow.firstAirDate?.take(4)?.takeIf { it.isNotBlank() } ?: "TV Series",
        posterUrl = tvShow.fullPosterUrl,
        voteAverage = tvShow.voteAverage,
        isTop10 = isTop10,
        cardWidth = cardWidth,
        onClick = onClick,
        onLongClick = onLongClick
    )
}

/**
 * Poster card for mixed Home shelves and Category grids supporting both Movies and TV Series.
 */
@Composable
fun HomeMediaPosterCard(
    item: HomeMediaItem,
    isTop10: Boolean = false,
    cardWidth: Dp = 124.dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val year = item.releaseDate?.take(4)?.takeIf { it.isNotBlank() }
    val subtitle = when {
        item.isTv && year != null -> "$year • Series"
        item.isTv -> "TV Series"
        year != null -> year
        else -> "Movie"
    }
    PosterCardContent(
        title = item.title,
        subtitle = subtitle,
        posterUrl = item.fullPosterUrl,
        voteAverage = item.voteAverage,
        isTop10 = isTop10,
        cardWidth = cardWidth,
        onClick = onClick,
        onLongClick = onLongClick
    )
}

/**
 * Poster card for Vega single-provider catalog items.
 */
@Composable
fun VegaPostCard(
    post: VegaPost,
    isTop10: Boolean = false,
    cardWidth: Dp = 124.dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val platformFallback = post.durationText?.takeIf { it.isNotBlank() }
    val hasRealTitle = post.title.isNotBlank() && !post.title.equals(platformFallback, ignoreCase = true)
    val cardTitle = if (hasRealTitle) post.title else "Loading title..."
    val cardSubtitle = if (hasRealTitle) {
        listOfNotNull(
            post.tag?.takeIf { it.isNotBlank() },
            platformFallback
        ).joinToString(" · ").ifBlank { "Watch" }
    } else {
        platformFallback ?: "Watch"
    }
    PosterCardContent(
        title = cardTitle,
        subtitle = cardSubtitle,
        posterUrl = post.imageUrl.takeIf { it.isNotBlank() },
        voteAverage = 0.0,
        isTop10 = isTop10,
        cardWidth = cardWidth,
        onClick = onClick,
        onLongClick = onLongClick
    )
}
