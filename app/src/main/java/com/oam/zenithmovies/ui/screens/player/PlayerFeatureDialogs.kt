package com.oam.zenithmovies.ui.screens.player

import android.content.res.Configuration
import com.oam.zenithmovies.ui.common.ZenithToastManager
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.api.TvEpisodeDto
import com.oam.zenithmovies.data.api.TvSeasonSummaryDto
import com.oam.zenithmovies.streaming.cast.CastDevice
import com.oam.zenithmovies.streaming.cast.CastDeviceType
import com.oam.zenithmovies.streaming.cast.ZenithCastManager
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.ui.common.LiquidGlassCardItem
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.LiquidGlassModalOverlay
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
import com.oam.zenithmovies.ui.theme.ZenithTheme
import java.util.Locale

private val AccentPurple: Color
    @Composable
    get() = ZenithTheme.colors.accent

/**
 * Shared responsive card bounds for all player modal option cards (`Server`, `Quality`,
 * `Episodes`, `Speed`, `Audio`, `Subtitle`, `Auto-Translate`, `Cast`) so switching between
 * any player menu keeps a consistent outer container size.
 */
@Composable
internal fun playerOptionDialogCardModifier(): Modifier {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val screenHeight = configuration.screenHeightDp.dp
    val screenWidth = configuration.screenWidthDp.dp
    val targetHeight = if (isLandscape) {
        (screenHeight * 0.84f).coerceIn(240.dp, 380.dp)
    } else {
        (screenHeight * 0.65f).coerceIn(300.dp, 540.dp)
    }
    val maxWidth = if (isLandscape) 720.dp else (screenWidth * 0.92f).coerceIn(300.dp, 520.dp)
    return Modifier
        .fillMaxWidth(0.92f)
        .widthIn(max = maxWidth)
        .height(targetHeight)
}

fun formatSpeedLabel(speed: Float): String {
    val rounded = Math.round(speed * 100f) / 100f
    return when {
        rounded % 1.0f == 0f -> "${rounded.toInt()}.0×"
        (rounded * 10f) % 1.0f == 0f -> String.format(Locale.US, "%.1f×", rounded)
        else -> String.format(Locale.US, "%.2f×", rounded)
    }
}

@Composable
fun PlaybackSpeedDialog(
    currentSpeed: Float,
    backdrop: LayerBackdrop? = null,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFF9E9EB2) else zenithColors.textSecondary
    val stepSurface = if (isDark) Color(0xFF282A3B).copy(alpha = 0.56f) else zenithColors.chipUnselected
    val stepFallback = if (isDark) Color(0xFF282A3B).copy(alpha = 0.90f) else zenithColors.surfaceVariant
    val presets = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f)

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        cardModifier = playerOptionDialogCardModifier()
    ) { innerBackdrop ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            // Header
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = null,
                        tint = AccentPurple,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Playback Speed",
                        color = modalTextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                LiquidGlassIconButton(
                    icon = Icons.Default.Close,
                    contentDescription = "Close",
                    backdrop = innerBackdrop,
                    onClick = {
                        ZenithHaptics.click(context, isPlayer = true)
                        onDismiss()
                    },
                    size = 34.dp,
                    iconSize = 18.dp,
                    tint = modalTextPrimary,
                    surfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else zenithColors.glassSurfaceTint,
                    fallbackTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.88f) else zenithColors.glassFallbackTint,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            // Current speed + Fine stepper row
            LiquidGlassCardItem(
                backdrop = innerBackdrop,
                shape = RoundedCornerShape(14.dp),
                isSelected = false,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = formatSpeedLabel(currentSpeed),
                            color = modalTextPrimary,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = if (currentSpeed == 1.0f) "Normal Speed" else "Custom Playback Rate",
                            color = modalTextSecondary,
                            fontSize = 11.5.sp
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LiquidGlassIconButton(
                            icon = Icons.Default.Remove,
                            contentDescription = "Slower",
                            backdrop = innerBackdrop,
                            onClick = {
                                ZenithHaptics.tick(context)
                                onSelectSpeed((currentSpeed - 0.05f).coerceAtLeast(0.25f))
                            },
                            size = 34.dp,
                            iconSize = 16.dp,
                            tint = modalTextPrimary,
                            surfaceTint = stepSurface,
                            fallbackTint = stepFallback
                        )

                        if (currentSpeed != 1.0f) {
                            LiquidGlassPillButton(
                                backdrop = innerBackdrop,
                                onClick = {
                                    ZenithHaptics.tick(context)
                                    onSelectSpeed(1.0f)
                                },
                                shape = RoundedCornerShape(10.dp),
                                isPrimaryGlass = true,
                                surfaceTint = if (isDark) Color(0xFF281F4D).copy(alpha = 0.56f) else zenithColors.accent,
                                fallbackTint = if (isDark) Color(0xFF281F4D).copy(alpha = 0.90f) else zenithColors.accent,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "Reset",
                                    color = if (isDark) lerp(ZenithTheme.colors.accent, Color.White, 0.72f) else zenithColors.onAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        LiquidGlassIconButton(
                            icon = Icons.Default.Add,
                            contentDescription = "Faster",
                            backdrop = innerBackdrop,
                            onClick = {
                                ZenithHaptics.tick(context)
                                onSelectSpeed((currentSpeed + 0.05f).coerceAtMost(3.0f))
                            },
                            size = 34.dp,
                            iconSize = 16.dp,
                            tint = modalTextPrimary,
                            surfaceTint = stepSurface,
                            fallbackTint = stepFallback
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Quick Preset Speed Grid (2 rows of 4 pills)
            val rows = presets.chunked(4)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { preset ->
                            val isSelected = kotlin.math.abs(currentSpeed - preset) < 0.01f
                            LiquidGlassCardItem(
                                backdrop = innerBackdrop,
                                shape = RoundedCornerShape(12.dp),
                                isSelected = isSelected,
                                accentColor = AccentPurple,
                                onClick = {
                                    ZenithHaptics.tick(context)
                                    onSelectSpeed(preset)
                                    onDismiss()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Text(
                                        text = formatSpeedLabel(preset),
                                        color = if (isSelected) modalTextPrimary else if (isDark) Color(0xFFD0D0DC) else zenithColors.textSecondary,
                                        fontSize = 13.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
fun EpisodesSelectionDialog(
    seriesTitle: String,
    seasons: List<TvSeasonSummaryDto>,
    currentSeason: Int,
    currentEpisode: Int,
    seasonEpisodesMap: Map<Int, List<TvEpisodeDto>>,
    isEpisodesLoading: Boolean,
    fallbackBackdropUrl: String?,
    fallbackTotalEpisodes: Int,
    backdrop: LayerBackdrop? = null,
    onLoadSeason: (Int) -> Unit,
    onSelectEpisode: (seasonNumber: Int, episodeNumber: Int, episodeTitle: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var browsedSeason by remember(currentSeason) { mutableIntStateOf(currentSeason) }

    LaunchedEffect(browsedSeason) {
        onLoadSeason(browsedSeason)
    }

    val effectiveSeasons = remember(seasons, currentSeason) {
        seasons.filter { it.seasonNumber > 0 }.ifEmpty {
            listOf(
                TvSeasonSummaryDto(
                    id = currentSeason,
                    seasonNumber = currentSeason,
                    name = "Season $currentSeason",
                    episodeCount = fallbackTotalEpisodes.coerceAtLeast(currentEpisode)
                )
            )
        }
    }

    val episodesForBrowsedSeason = seasonEpisodesMap[browsedSeason].orEmpty()
    val fallbackCount = remember(effectiveSeasons, browsedSeason, currentEpisode, fallbackTotalEpisodes) {
        effectiveSeasons.firstOrNull { it.seasonNumber == browsedSeason }?.episodeCount
            ?: maxOf(fallbackTotalEpisodes, if (browsedSeason == currentSeason) currentEpisode else 1)
    }

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        cardModifier = playerOptionDialogCardModifier()
    ) { innerBackdrop ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            val zenithColors = ZenithTheme.colors
            val isDark = zenithColors.isDark
            val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
            val modalTextSecondary = if (isDark) Color(0xFFB4B4CA) else zenithColors.textSecondary
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Episodes",
                        color = modalTextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "$seriesTitle • Season $browsedSeason",
                        color = modalTextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                LiquidGlassIconButton(
                    icon = Icons.Default.Close,
                    contentDescription = "Close",
                    backdrop = innerBackdrop,
                    onClick = {
                        ZenithHaptics.click(context, isPlayer = true)
                        onDismiss()
                    },
                    size = 34.dp,
                    iconSize = 18.dp,
                    tint = modalTextPrimary,
                    surfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else zenithColors.glassSurfaceTint,
                    fallbackTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.88f) else zenithColors.glassFallbackTint
                )
            }

            // Season Selector Tabs
            if (effectiveSeasons.size > 1) {
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(effectiveSeasons, key = { it.seasonNumber }) { season ->
                        val isSelected = season.seasonNumber == browsedSeason
                        LiquidGlassCardItem(
                            backdrop = innerBackdrop,
                            shape = RoundedCornerShape(10.dp),
                            isSelected = isSelected,
                            accentColor = AccentPurple,
                            onClick = {
                                ZenithHaptics.tick(context)
                                browsedSeason = season.seasonNumber
                            }
                        ) {
                            Text(
                                text = "Season ${season.seasonNumber}",
                                color = if (isSelected) modalTextPrimary else if (isDark) Color(0xFFC8C8DC) else zenithColors.textSecondary,
                                fontSize = 12.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Episode List
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (isEpisodesLoading && episodesForBrowsedSeason.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = AccentPurple, modifier = Modifier.size(30.dp))
                    }
                } else if (episodesForBrowsedSeason.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 8.dp)
                    ) {
                        items(episodesForBrowsedSeason, key = { it.id }) { ep ->
                            val isCurrent = (browsedSeason == currentSeason && ep.episodeNumber == currentEpisode)
                            EpisodeRowCard(
                                episodeNumber = ep.episodeNumber,
                                title = ep.name.ifBlank { "Episode ${ep.episodeNumber}" },
                                overview = ep.overview,
                                runtimeMin = ep.runtime,
                                stillUrl = ep.fullStillUrl ?: fallbackBackdropUrl,
                                isCurrent = isCurrent,
                                backdrop = innerBackdrop,
                                onClick = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    onSelectEpisode(browsedSeason, ep.episodeNumber, ep.name)
                                    onDismiss()
                                }
                            )
                        }
                    }
                } else {
                    // Offline / Fallback numeric episodes list
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items((1..fallbackCount.coerceAtLeast(1)).toList()) { epNum ->
                            val isCurrent = (browsedSeason == currentSeason && epNum == currentEpisode)
                            EpisodeRowCard(
                                episodeNumber = epNum,
                                title = "Episode $epNum",
                                overview = null,
                                runtimeMin = null,
                                stillUrl = fallbackBackdropUrl,
                                isCurrent = isCurrent,
                                backdrop = innerBackdrop,
                                onClick = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    onSelectEpisode(browsedSeason, epNum, "Episode $epNum")
                                    onDismiss()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRowCard(
    episodeNumber: Int,
    title: String,
    overview: String?,
    runtimeMin: Int?,
    stillUrl: String?,
    isCurrent: Boolean,
    backdrop: Backdrop,
    onClick: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val rowTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val rowTextSecondary = if (isDark) Color(0xFF9E9EB4) else zenithColors.textSecondary
    LiquidGlassCardItem(
        backdrop = backdrop,
        shape = RoundedCornerShape(14.dp),
        isSelected = isCurrent,
        accentColor = AccentPurple,
        selectedTint = if (isDark) Color(0xFF281F4D).copy(alpha = 0.60f) else lerp(AccentPurple, Color.White, 0.84f).copy(alpha = 0.92f),
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 16:9 Still Thumbnail
            Box(
                modifier = Modifier
                    .width(124.dp)
                    .height(70.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0E0E14))
            ) {
                if (!stillUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = stillUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = if (isCurrent) 0.25f else 0.35f))
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color.Black.copy(alpha = 0.72f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                ) {
                    Text(
                        text = "E$episodeNumber",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(28.dp)
                        .background(
                            if (isCurrent) AccentPurple else Color.Black.copy(alpha = 0.65f),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isCurrent) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "$episodeNumber. $title",
                        color = rowTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isCurrent) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = AccentPurple.copy(alpha = if (isDark) 0.26f else 0.14f),
                            border = BorderStroke(1.dp, AccentPurple.copy(alpha = 0.65f))
                        ) {
                            Text(
                                text = "Playing",
                                color = if (isDark) lerp(ZenithTheme.colors.accent, Color.White, 0.72f) else zenithColors.accent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if ((runtimeMin ?: 0) > 0) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${runtimeMin} min",
                        color = rowTextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (!overview.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = overview,
                        color = rowTextSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun CastDevicesDialog(
    castManager: ZenithCastManager,
    stream: StreamItem,
    title: String,
    currentPositionMs: Long,
    backdrop: LayerBackdrop? = null,
    onPauseLocalPlayback: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFFA8A8BE) else zenithColors.textSecondary
    val castState by castManager.state.collectAsState()

    LaunchedEffect(Unit) {
        if (castState.connectedDevice == null) {
            castManager.startDiscovery()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            castManager.stopDiscovery()
        }
    }

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        cardModifier = playerOptionDialogCardModifier()
    ) { innerBackdrop ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (castState.connectedDevice != null) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                        contentDescription = null,
                        tint = AccentPurple,
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = if (castState.connectedDevice != null) "Casting Active" else "Cast to TV / Device",
                            color = modalTextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = title,
                            color = modalTextSecondary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (castState.connectedDevice == null) {
                        LiquidGlassIconButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Rescan",
                            backdrop = innerBackdrop,
                            onClick = {
                                ZenithHaptics.tick(context)
                                castManager.startDiscovery()
                            },
                            size = 34.dp,
                            iconSize = 18.dp,
                            tint = modalTextPrimary,
                            surfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else zenithColors.glassSurfaceTint,
                            fallbackTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.88f) else zenithColors.glassFallbackTint
                        )
                    }
                    LiquidGlassIconButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Close",
                        backdrop = innerBackdrop,
                        onClick = {
                            ZenithHaptics.click(context, isPlayer = true)
                            onDismiss()
                        },
                        size = 34.dp,
                        iconSize = 18.dp,
                        tint = modalTextPrimary,
                        surfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else zenithColors.glassSurfaceTint,
                        fallbackTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.88f) else zenithColors.glassFallbackTint
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val connected = castState.connectedDevice
            if (connected != null) {
                // Active Cast Remote Control Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                ) {
                    LiquidGlassCardItem(
                        backdrop = innerBackdrop,
                        shape = RoundedCornerShape(16.dp),
                        isSelected = true,
                        accentColor = AccentPurple,
                        selectedTint = if (isDark) Color(0xFF281F4D).copy(alpha = 0.58f) else lerp(AccentPurple, Color.White, 0.86f).copy(alpha = 0.94f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tv,
                                contentDescription = null,
                                tint = AccentPurple,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = connected.name,
                                color = modalTextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${connected.model} • ${connected.ipAddress}",
                                color = modalTextSecondary,
                                fontSize = 12.sp
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            Text(
                                text = "${formatDuration(castState.castPositionMs)} / ${formatDuration(castState.castDurationMs)}",
                                color = modalTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )

                            Spacer(modifier = Modifier.height(14.dp))

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LiquidGlassIconButton(
                                    icon = Icons.Rounded.Replay10,
                                    contentDescription = "Rewind 10s",
                                    backdrop = innerBackdrop,
                                    onClick = {
                                        ZenithHaptics.tick(context)
                                        castManager.seekCastBy(-10_000L)
                                    },
                                    size = 44.dp,
                                    iconSize = 22.dp,
                                    tint = modalTextPrimary,
                                    surfaceTint = if (isDark) Color.White.copy(alpha = 0.14f) else zenithColors.chipUnselected,
                                    fallbackTint = if (isDark) Color(0xFF2B2840) else zenithColors.surfaceVariant
                                )

                                LiquidGlassIconButton(
                                    icon = if (castState.isPlayingOnCast) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = "Play / Pause",
                                    backdrop = innerBackdrop,
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        castManager.toggleCastPlayPause()
                                    },
                                    size = 56.dp,
                                    iconSize = 28.dp,
                                    tint = Color.White,
                                    surfaceTint = AccentPurple.copy(alpha = 0.88f),
                                    fallbackTint = AccentPurple
                                )

                                LiquidGlassIconButton(
                                    icon = Icons.Rounded.Forward10,
                                    contentDescription = "Forward 10s",
                                    backdrop = innerBackdrop,
                                    onClick = {
                                        ZenithHaptics.tick(context)
                                        castManager.seekCastBy(10_000L)
                                    },
                                    size = 44.dp,
                                    iconSize = 22.dp,
                                    tint = modalTextPrimary,
                                    surfaceTint = if (isDark) Color.White.copy(alpha = 0.14f) else zenithColors.chipUnselected,
                                    fallbackTint = if (isDark) Color(0xFF2B2840) else zenithColors.surfaceVariant
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            LiquidGlassCardItem(
                                backdrop = innerBackdrop,
                                shape = RoundedCornerShape(10.dp),
                                isSelected = false,
                                defaultTint = if (isDark) Color(0xFF3E1820).copy(alpha = 0.50f) else Color(0xFFFEE2E2).copy(alpha = 0.90f),
                                defaultBorderColor = Color(0xFFFF6B6B).copy(alpha = 0.72f),
                                onClick = {
                                    ZenithHaptics.heavyClick(context)
                                    castManager.disconnectCast()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp)
                                ) {
                                    Text(
                                        text = "Disconnect Cast",
                                        color = if (isDark) Color(0xFFFF9898) else Color(0xFFB91C1C),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // Device Scanning + Discovered Devices + External/System Cast Routes
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!castState.errorMessage.isNullOrBlank()) {
                        LiquidGlassCardItem(
                            backdrop = innerBackdrop,
                            shape = RoundedCornerShape(10.dp),
                            defaultTint = if (isDark) Color(0xFF3A1F24).copy(alpha = 0.56f) else Color(0xFFFEE2E2).copy(alpha = 0.92f),
                            defaultBorderColor = Color(0xFFE55353).copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = castState.errorMessage.orEmpty(),
                                color = if (isDark) Color(0xFFFFB4B4) else Color(0xFFB91C1C),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (castState.isConnecting) {
                        LiquidGlassCardItem(
                            backdrop = innerBackdrop,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(color = AccentPurple, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = castState.statusMessage ?: "Connecting to TV...",
                                    color = modalTextPrimary,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }

                    // Discovered Wi-Fi TVs / Cast Targets
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "NEARBY WI-FI DEVICES",
                            color = modalTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp
                        )
                        if (castState.isScanning) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    color = AccentPurple,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Scanning...",
                                    color = AccentPurple,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    if (castState.devices.isEmpty()) {
                        LiquidGlassCardItem(
                            backdrop = innerBackdrop,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (castState.isScanning) {
                                    "Searching local Wi-Fi for DLNA Smart TVs and Chromecast devices..."
                                } else {
                                    "No DLNA/Chromecast receivers detected automatically on Wi-Fi. You can still use System Wireless Display or an External Cast App below."
                                },
                                color = modalTextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        castState.devices.forEach { device ->
                            CastDeviceRow(
                                device = device,
                                backdrop = innerBackdrop,
                                onClick = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    if (device.type == CastDeviceType.DLNA_TV) {
                                        castManager.castToDlnaDevice(
                                            device = device,
                                            stream = stream,
                                            title = title,
                                            startPositionMs = currentPositionMs,
                                            onCastStarted = {
                                                onPauseLocalPlayback()
                                                ZenithToastManager.show(context, "Casting to ${device.name}")
                                            }
                                        )
                                    } else {
                                        val opened = castManager.launchExternalCastApp(context, stream, title)
                                        if (!opened) {
                                            castManager.openSystemCastSettings(context)
                                        }
                                        onDismiss()
                                    }
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = "MORE CASTING OPTIONS",
                        color = modalTextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )

                    // 1. Cast via External App (Web Video Caster, BubbleUPnP, VLC, LocalCast)
                    CastOptionActionRow(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        title = "Cast with External Cast App",
                        subtitle = "Open stream in Web Video Caster, BubbleUPnP, or VLC",
                        backdrop = innerBackdrop,
                        onClick = {
                            ZenithHaptics.click(context, isPlayer = true)
                            val ok = castManager.launchExternalCastApp(context, stream, title)
                            if (!ok) {
                                ZenithToastManager.show(context, "No compatible cast player app installed")
                            } else {
                                onPauseLocalPlayback()
                                onDismiss()
                            }
                        }
                    )

                    // 2. Android System Cast / Wireless Display
                    CastOptionActionRow(
                        icon = Icons.Rounded.SettingsInputAntenna,
                        title = "System Wireless Cast / Smart View",
                        subtitle = "Open Android Cast settings for Chromecast or Miracast",
                        backdrop = innerBackdrop,
                        onClick = {
                            ZenithHaptics.click(context, isPlayer = true)
                            castManager.openSystemCastSettings(context)
                        }
                    )

                    // 3. Copy LAN Stream Link
                    CastOptionActionRow(
                        icon = Icons.Rounded.ContentCopy,
                        title = "Copy LAN Stream URL",
                        subtitle = "Copy TV-ready URL to open in Smart TV browser",
                        backdrop = innerBackdrop,
                        onClick = {
                            ZenithHaptics.success(context)
                            castManager.copyCastUrlToClipboard(context, stream)
                            ZenithToastManager.show(context, "Stream URL copied to clipboard")
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CastDeviceRow(
    device: CastDevice,
    backdrop: Backdrop,
    onClick: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val rowTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val rowTextSecondary = if (isDark) Color(0xFFA0A0B6) else zenithColors.textSecondary
    LiquidGlassCardItem(
        backdrop = backdrop,
        shape = RoundedCornerShape(12.dp),
        isSelected = false,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(AccentPurple.copy(alpha = if (isDark) 0.22f else 0.14f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tv,
                    contentDescription = null,
                    tint = AccentPurple,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    color = rowTextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${device.model} • ${device.ipAddress}",
                    color = rowTextSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = AccentPurple.copy(alpha = if (isDark) 0.22f else 0.14f)
            ) {
                Text(
                    text = if (device.type == CastDeviceType.DLNA_TV) "DLNA" else "Cast",
                    color = if (isDark) lerp(ZenithTheme.colors.accent, Color.White, 0.72f) else zenithColors.accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun CastOptionActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    backdrop: Backdrop,
    onClick: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val rowTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val rowTextSecondary = if (isDark) Color(0xFF9898AE) else zenithColors.textSecondary
    LiquidGlassCardItem(
        backdrop = backdrop,
        shape = RoundedCornerShape(12.dp),
        isSelected = false,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = rowTextPrimary.copy(alpha = 0.88f),
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = rowTextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    color = rowTextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
