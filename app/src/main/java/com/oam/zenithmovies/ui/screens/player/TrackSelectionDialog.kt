package com.oam.zenithmovies.ui.screens.player

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SubtitlesOff
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.player.NativePlayerEngine
import com.oam.zenithmovies.streaming.player.TrackFormatter
import com.oam.zenithmovies.ui.common.LiquidGlassCardItem
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.LiquidGlassModalOverlay
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
import com.oam.zenithmovies.ui.theme.ZenithTheme
import java.util.Locale

private val PlayerTrackPurple: Color
    @Composable
    get() = ZenithTheme.colors.accent

@Composable
fun ServerSelectionDialog(
    streams: List<StreamItem>,
    currentStream: StreamItem,
    qualities: List<NativePlayerEngine.VideoQualityInfo> = emptyList(),
    selectedQualityIndex: Int = -1,
    backdrop: LayerBackdrop? = null,
    onSelectStream: (StreamItem) -> Unit,
    onSelectQualityStream: ((StreamItem) -> Unit)? = null,
    onSelectQuality: (Int) -> Unit = {},
    onPickLocalVideo: () -> Unit = {},
    onOpenExternalPlayer: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFFA8A8BE) else zenithColors.textSecondary
    val modalDivider = if (isDark) Color.White.copy(alpha = 0.14f) else zenithColors.divider
    val modalBadgeBg = if (isDark) Color.White.copy(alpha = 0.16f) else zenithColors.surfaceVariant
    val modalSelectedAccent = if (isDark) Color.White else zenithColors.accent
    val modalSelectedTint = if (isDark) {
        Color.White.copy(alpha = 0.16f)
    } else {
        androidx.compose.ui.graphics.lerp(zenithColors.accent, Color.White, 0.85f).copy(alpha = 0.92f)
    }
    val modalSelectedBorder = if (isDark) Color.White.copy(alpha = 0.88f) else zenithColors.accent.copy(alpha = 0.88f)
    val closeSurfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else zenithColors.glassSurfaceTint
    val closeFallbackTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.88f) else zenithColors.glassFallbackTint
    val formattedLabels = remember(streams) {
        com.oam.zenithmovies.streaming.player.ServerLabelFormatter.formatLabels(streams)
    }

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        cardModifier = playerOptionDialogCardModifier()
    ) { innerBackdrop ->
        Box(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                // LEFT COLUMN: Server
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Text(
                        text = "Server",
                        fontWeight = FontWeight.ExtraBold,
                        color = modalTextPrimary,
                        fontSize = 17.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    )

                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(streams.size) { index ->
                            val stream = streams[index]
                            val formatted = formattedLabels.getOrNull(index)
                            val isSelected = stream.url == currentStream.url
                            LiquidGlassCardItem(
                                backdrop = innerBackdrop,
                                shape = RoundedCornerShape(12.dp),
                                isSelected = isSelected,
                                accentColor = modalSelectedAccent,
                                selectedTint = modalSelectedTint,
                                selectedBorderColor = modalSelectedBorder,
                                onClick = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    onSelectStream(stream)
                                    onDismiss()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Dns,
                                        contentDescription = null,
                                        tint = if (isSelected) modalSelectedAccent else if (isDark) Color(0xFFB8B8CA) else zenithColors.textSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = formatted?.title ?: stream.serverName,
                                            color = modalTextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val detail = formatted?.detail.orEmpty()
                                        if (detail.isNotBlank()) {
                                            Text(
                                                text = detail,
                                                color = modalTextSecondary,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    val badge = formatted?.qualityBadge ?: stream.qualityBadge.trim()
                                    if (badge.isNotBlank() && !badge.equals("HD", ignoreCase = true)) {
                                        val is4kBadge = badge.equals("4K", true) || badge.contains("2160")
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (is4kBadge) {
                                                zenithColors.accent.copy(alpha = if (isDark) 0.28f else 0.16f)
                                            } else {
                                                modalBadgeBg
                                            },
                                            modifier = Modifier.padding(start = 6.dp, end = if (isSelected) 8.dp else 0.dp)
                                        ) {
                                            Text(
                                                text = badge,
                                                color = if (is4kBadge && !isDark) zenithColors.accent else modalTextPrimary,
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = modalSelectedAccent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(modalDivider)
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onOpenExternalPlayer != null) {
                            LiquidGlassCardItem(
                                backdrop = innerBackdrop,
                                shape = RoundedCornerShape(10.dp),
                                isSelected = false,
                                onClick = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    onDismiss()
                                    onOpenExternalPlayer()
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        tint = modalTextPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "External Player",
                                        color = modalTextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        LiquidGlassCardItem(
                            backdrop = innerBackdrop,
                            shape = RoundedCornerShape(10.dp),
                            isSelected = false,
                            onClick = {
                                ZenithHaptics.click(context, isPlayer = true)
                                onDismiss()
                                onPickLocalVideo()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = modalTextPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Local Video",
                                    color = modalTextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // VERTICAL DIVIDER
                Box(
                    modifier = Modifier
                        .padding(horizontal = 10.dp)
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(modalDivider)
                )

                // RIGHT COLUMN: Quality
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Text(
                        text = "Quality",
                        fontWeight = FontWeight.ExtraBold,
                        color = modalTextPrimary,
                        fontSize = 17.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )

                    val displayQualities = qualities.filter { it.index >= 0 }
                    val hasMultiple = displayQualities.size > 1
                    val streamQualityOptions = remember(streams, currentStream) {
                        streams
                            .groupBy { item ->
                                when (com.oam.zenithmovies.data.provider.MultiProviderResolver.qualityTierScore(item)) {
                                    5 -> "4K"
                                    4 -> "1080p"
                                    3 -> "720p"
                                    2 -> "480p"
                                    1 -> "360p"
                                    else -> item.qualityBadge.ifBlank { "HD" }
                                }
                            }
                            .map { (_, candidates) ->
                                val sortedByHealth = candidates.sortedByDescending {
                                    com.oam.zenithmovies.data.provider.ProviderCloudSupport.streamReliabilityScore(it)
                                }
                                sortedByHealth.firstOrNull {
                                    it.serverName.equals(currentStream.serverName, ignoreCase = true) &&
                                        com.oam.zenithmovies.data.provider.ProviderCloudSupport.streamReliabilityScore(it) >= 750
                                } ?: sortedByHealth.firstOrNull {
                                    !it.serverName.equals("GDrive (download only)", ignoreCase = true)
                                } ?: sortedByHealth.first()
                            }
                            .sortedByDescending {
                                com.oam.zenithmovies.data.provider.MultiProviderResolver.qualityTierScore(it)
                            }
                    }
                    val hasStreamQualityOptions = !hasMultiple && streamQualityOptions.size > 1
                    val subtitleText = when {
                        hasMultiple || hasStreamQualityOptions -> "Select stream quality"
                        else -> "This stream has a single quality"
                    }

                    Text(
                        text = subtitleText,
                        color = modalTextSecondary,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 10.dp)
                    )

                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (hasStreamQualityOptions) {
                            items(streamQualityOptions) { option ->
                                val activeTier = com.oam.zenithmovies.data.provider.MultiProviderResolver.qualityTierScore(currentStream)
                                val optionTier = com.oam.zenithmovies.data.provider.MultiProviderResolver.qualityTierScore(option)
                                val isSelected = option.url == currentStream.url ||
                                    (optionTier > 0 && optionTier == activeTier)
                                val qLabel = when (optionTier) {
                                    5 -> "4K"
                                    4 -> "1080p"
                                    3 -> "720p"
                                    2 -> "480p"
                                    1 -> "360p"
                                    else -> option.qualityBadge.ifBlank { "HD" }
                                }
                                val pillTag = if (optionTier >= 5) "UHD" else if (optionTier >= 4) "FHD" else "HD"
                                val activeTrack = displayQualities.firstOrNull()
                                val subMeta = if (isSelected && activeTrack != null) {
                                    listOf(
                                        activeTrack.resolution,
                                        activeTrack.codecs.ifBlank { activeTrack.bitrateText }
                                    ).filter { it.isNotBlank() && it != "Auto" }
                                        .joinToString(" · ")
                                        .ifBlank { "via ${option.serverName}" }
                                } else {
                                    "via ${option.serverName}"
                                }

                                LiquidGlassCardItem(
                                    backdrop = innerBackdrop,
                                    shape = RoundedCornerShape(12.dp),
                                    isSelected = isSelected,
                                    accentColor = modalSelectedAccent,
                                    selectedTint = modalSelectedTint,
                                    selectedBorderColor = modalSelectedBorder,
                                    onClick = {
                                        ZenithHaptics.tick(context, isNav = false)
                                        (onSelectQualityStream ?: onSelectStream)(option)
                                        onDismiss()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = modalBadgeBg,
                                            modifier = Modifier.padding(end = 12.dp)
                                        ) {
                                            Text(
                                                text = pillTag,
                                                color = modalTextPrimary,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = qLabel,
                                                color = modalTextPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                            )
                                            Text(
                                                text = subMeta,
                                                color = modalTextSecondary,
                                                fontSize = 11.sp
                                            )
                                        }
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = "Selected",
                                                tint = modalSelectedAccent,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        } else if (displayQualities.isEmpty() || !hasMultiple) {
                            val activeTrack = displayQualities.firstOrNull()
                            val qBadge = activeTrack?.label?.takeIf { it.isNotBlank() }
                                ?: currentStream.qualityBadge.ifBlank { "HD" }
                            val metaText = if (activeTrack != null) {
                                listOf(
                                    activeTrack.resolution,
                                    activeTrack.codecs.ifBlank { activeTrack.bitrateText }
                                ).filter { it.isNotBlank() && it != "Auto" }.joinToString(" · ")
                            } else ""
                            item {
                                LiquidGlassCardItem(
                                    backdrop = innerBackdrop,
                                    shape = RoundedCornerShape(12.dp),
                                    isSelected = true,
                                    accentColor = modalSelectedAccent,
                                    selectedTint = modalSelectedTint,
                                    selectedBorderColor = modalSelectedBorder,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = modalBadgeBg,
                                            modifier = Modifier.padding(end = 12.dp)
                                        ) {
                                            Text(
                                                text = if (qBadge.contains("4K", true) || qBadge.contains("2160")) "UHD" else "HD",
                                                color = modalTextPrimary,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = qBadge,
                                                color = modalTextPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = metaText.ifBlank { "Direct high-speed cloud stream" },
                                                color = modalTextSecondary,
                                                fontSize = 11.sp
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = modalSelectedAccent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            if (hasMultiple) {
                                val isAuto = selectedQualityIndex == -1
                                item {
                                    LiquidGlassCardItem(
                                        backdrop = innerBackdrop,
                                        shape = RoundedCornerShape(12.dp),
                                        isSelected = isAuto,
                                        accentColor = modalSelectedAccent,
                                        selectedTint = modalSelectedTint,
                                        selectedBorderColor = modalSelectedBorder,
                                        onClick = {
                                            ZenithHaptics.tick(context, isNav = false)
                                            onSelectQuality(-1)
                                            onDismiss()
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.HighQuality,
                                                contentDescription = null,
                                                tint = modalTextPrimary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Auto",
                                                    color = modalTextPrimary,
                                                    fontSize = 14.sp,
                                                    fontWeight = if (isAuto) FontWeight.Bold else FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = "Adaptive bitrate",
                                                    color = modalTextSecondary,
                                                    fontSize = 11.sp
                                                )
                                            }
                                            if (isAuto) {
                                                Icon(
                                                    imageVector = Icons.Default.CheckCircle,
                                                    contentDescription = "Selected",
                                                    tint = modalSelectedAccent,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            items(displayQualities) { quality ->
                                val isSelected = quality.isSelected || (quality.index == selectedQualityIndex)
                                val metaText = listOf(
                                    quality.resolution,
                                    quality.codecs.ifBlank { quality.bitrateText }
                                ).filter { it.isNotBlank() && it != "Auto" }.joinToString(" · ")

                                LiquidGlassCardItem(
                                    backdrop = innerBackdrop,
                                    shape = RoundedCornerShape(12.dp),
                                    isSelected = isSelected,
                                    accentColor = modalSelectedAccent,
                                    selectedTint = modalSelectedTint,
                                    selectedBorderColor = modalSelectedBorder,
                                    onClick = {
                                        ZenithHaptics.tick(context, isNav = false)
                                        onSelectQuality(quality.index)
                                        onDismiss()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = modalBadgeBg,
                                            modifier = Modifier.padding(end = 12.dp)
                                        ) {
                                            Text(
                                                text = "HD",
                                                color = modalTextPrimary,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = quality.label,
                                                color = modalTextPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                            )
                                            if (metaText.isNotBlank()) {
                                                Text(
                                                    text = metaText,
                                                    color = modalTextSecondary,
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = "Selected",
                                                tint = modalSelectedAccent,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            LiquidGlassIconButton(
                icon = Icons.Default.Close,
                contentDescription = "Close",
                backdrop = innerBackdrop,
                onClick = {
                    ZenithHaptics.click(context, isPlayer = true)
                    onDismiss()
                },
                size = 30.dp,
                iconSize = 16.dp,
                tint = modalTextPrimary,
                surfaceTint = closeSurfaceTint,
                fallbackTint = closeFallbackTint,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            )
        }
    }
}

@Composable
private fun ServerBadge(
    text: String,
    bgColor: Color,
    textColor: Color
) {
    Box(
        modifier = Modifier
            .background(bgColor, RoundedCornerShape(5.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun VideoQualityDialog(
    qualities: List<NativePlayerEngine.VideoQualityInfo>,
    selectedIndex: Int,
    backdrop: LayerBackdrop? = null,
    onSelectQuality: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFFA6A6B8) else zenithColors.textSecondary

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
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.align(Alignment.CenterStart)
                ) {
                    Icon(
                        imageVector = Icons.Default.HighQuality,
                        contentDescription = null,
                        tint = PlayerTrackPurple,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Video Quality",
                        fontWeight = FontWeight.Bold,
                        color = modalTextPrimary,
                        fontSize = 18.sp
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
                    size = 32.dp,
                    iconSize = 18.dp,
                    tint = modalTextPrimary,
                    surfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else zenithColors.glassSurfaceTint,
                    fallbackTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.88f) else zenithColors.glassFallbackTint,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (qualities.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    LiquidGlassCardItem(
                        backdrop = innerBackdrop,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Auto (Adaptive)",
                                color = modalTextSecondary,
                                fontSize = 15.sp
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(qualities) { quality ->
                        val isSelected = quality.index == selectedIndex
                        val meta = listOf(quality.resolution, quality.bitrateText)
                            .filter { it.isNotBlank() && it != "Auto" }
                            .joinToString(" · ")

                        LiquidGlassCardItem(
                            backdrop = innerBackdrop,
                            shape = RoundedCornerShape(14.dp),
                            isSelected = isSelected,
                            accentColor = PlayerTrackPurple,
                            onClick = {
                                ZenithHaptics.tick(context)
                                onSelectQuality(quality.index)
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = quality.label,
                                        color = if (isSelected) modalTextPrimary else if (isDark) Color(0xFFE0E0EA) else zenithColors.textPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                    if (meta.isNotBlank()) {
                                        Text(
                                            text = meta,
                                            color = modalTextSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = PlayerTrackPurple,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AudioTrackDialog(
    tracks: List<NativePlayerEngine.AudioTrackInfo>,
    selectedIndex: Int,
    audioDelayMs: Long = 0L,
    allStreams: List<StreamItem> = emptyList(),
    backdrop: LayerBackdrop? = null,
    onSelectTrack: (Int) -> Unit,
    onAdjustAudioDelay: (Long) -> Unit = {},
    onResetAudioDelay: () -> Unit = {},
    onSwitchServer: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFF9E9EB2) else zenithColors.textSecondary
    val stepButtonSurfaceTint = if (isDark) Color(0xFF282A3B).copy(alpha = 0.56f) else zenithColors.chipUnselected
    val stepButtonFallbackTint = if (isDark) Color(0xFF343438) else zenithColors.surfaceVariant
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val trackListMaxHeight = if (isLandscape) 180.dp else 260.dp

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
            // Header: "Audio" centered with glass close button
            Box(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Audio",
                    color = modalTextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center)
                )

            LiquidGlassIconButton(
                    icon = Icons.Default.Close,
                    contentDescription = "Close",
                    backdrop = innerBackdrop,
                    onClick = {
                        ZenithHaptics.click(context, isPlayer = true)
                        onDismiss()
                    },
                    size = 32.dp,
                    iconSize = 18.dp,
                    tint = modalTextPrimary,
                    surfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else zenithColors.glassSurfaceTint,
                    fallbackTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.88f) else zenithColors.glassFallbackTint,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Audio delay card
            LiquidGlassCardItem(
                backdrop = innerBackdrop,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.AccessTime,
                        contentDescription = null,
                        tint = if (isDark) Color(0xFFC0C0D0) else zenithColors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Audio delay",
                            color = modalTextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        val delayStatus = if (audioDelayMs == 0L) {
                            "In sync"
                        } else {
                            String.format(Locale.US, "%+.2fs", audioDelayMs / 1000f)
                        }
                        Text(
                            text = delayStatus,
                            color = if (audioDelayMs == 0L) modalTextSecondary else if (isDark) Color(0xFFFFCA28) else Color(0xFFB45309),
                            fontSize = 12.sp
                        )
                    }

            LiquidGlassIconButton(
                        icon = Icons.Default.Remove,
                        contentDescription = "Decrease delay",
                        backdrop = innerBackdrop,
                        onClick = {
                            ZenithHaptics.tick(context)
                            onAdjustAudioDelay(-50L)
                        },
                        size = 34.dp,
                        iconSize = 16.dp,
                        tint = modalTextPrimary,
                        surfaceTint = stepButtonSurfaceTint,
                        fallbackTint = stepButtonFallbackTint
                    )

                    val delayText = String.format(Locale.US, "%.2fs", Math.abs(audioDelayMs) / 1000f)
                    Text(
                        text = if (audioDelayMs < 0) "-$delayText" else delayText,
                        color = modalTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(min = 52.dp)
                    )

            LiquidGlassIconButton(
                        icon = Icons.Default.Add,
                        contentDescription = "Increase delay",
                        backdrop = innerBackdrop,
                        onClick = {
                            ZenithHaptics.tick(context)
                            onAdjustAudioDelay(50L)
                        },
                        size = 34.dp,
                        iconSize = 16.dp,
                        tint = modalTextPrimary,
                        surfaceTint = stepButtonSurfaceTint,
                        fallbackTint = stepButtonFallbackTint
                    )

                    if (audioDelayMs != 0L) {
                        Spacer(modifier = Modifier.width(6.dp))
                        LiquidGlassPillButton(
                            backdrop = innerBackdrop,
                            onClick = {
                                ZenithHaptics.tick(context)
                                onResetAudioDelay()
                            },
                            shape = RoundedCornerShape(8.dp),
                            isPrimaryGlass = true,
                            surfaceTint = if (isDark) Color(0xFF281F4D).copy(alpha = 0.56f) else zenithColors.accent,
                            fallbackTint = if (isDark) Color(0xFF281F4D).copy(alpha = 0.90f) else zenithColors.accent,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "Reset",
                                color = if (isDark) lerp(ZenithTheme.colors.accent, Color.White, 0.72f) else zenithColors.onAccent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Audio Tracks list
            if (tracks.isEmpty()) {
                LiquidGlassCardItem(
                    backdrop = innerBackdrop,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Default Audio (Stereo)",
                            color = modalTextSecondary,
                            fontSize = 14.sp
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = trackListMaxHeight),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(tracks) { track ->
                        val isSelected = track.index == selectedIndex
                        LiquidGlassCardItem(
                            backdrop = innerBackdrop,
                            shape = RoundedCornerShape(14.dp),
                            isSelected = isSelected,
                            accentColor = PlayerTrackPurple,
                            onClick = {
                                ZenithHaptics.tick(context)
                                onSelectTrack(track.index)
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.GraphicEq,
                                    contentDescription = null,
                                    tint = if (isSelected) PlayerTrackPurple else modalTextPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    val rawLabel = track.label.trim().trim('"', '\'', ' ', '[', ']', '(', ')', '{', '}')
                                    val cleanLangCode = track.languageCode.trim().trim('"', '\'', ' ', '[', ']', '(', ')', '{', '}').lowercase()
                                    val hasValidLabel = rawLabel.any { it.isLetter() } && !rawLabel.equals("und", ignoreCase = true)
                                    val displayLang = if (hasValidLabel) rawLabel else {
                                        when (cleanLangCode) {
                                            "hi", "hin" -> "Hindi"
                                            "en", "eng" -> "English"
                                            "ta", "tam" -> "Tamil"
                                            "te", "tel" -> "Telugu"
                                            "es", "spa" -> "Spanish"
                                            "fr", "fra" -> "French"
                                            "de", "deu" -> "German"
                                            "ja", "jpn" -> "Japanese"
                                            "ko", "kor" -> "Korean"
                                            else -> cleanLangCode.uppercase().takeIf { it.any { c -> c.isLetter() } && it != "UND" } ?: "English"
                                        }
                                    }
                                    Text(
                                        text = displayLang,
                                        color = modalTextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val langBadge = cleanLangCode.uppercase().takeIf { it.any { c -> c.isLetter() } && it != "UND" } ?: "ENG"
                                        AudioBadge(
                                            text = langBadge,
                                            bgColor = if (isDark) Color(0xFF38384A).copy(alpha = 0.80f) else zenithColors.surfaceVariant,
                                            textColor = if (isDark) Color(0xFFC8C8EE) else zenithColors.textPrimary
                                        )
                                        if (track.codecLabel.isNotBlank()) {
                                            AudioBadge(
                                                text = track.codecLabel,
                                                bgColor = if (isDark) Color(0xFF2E3D4F).copy(alpha = 0.80f) else Color(0xFFE0ECFF),
                                                textColor = if (isDark) Color(0xFF64B5F6) else Color(0xFF1D4ED8)
                                            )
                                        }
                                        if (track.channelLayout.isNotBlank()) {
                                            AudioBadge(
                                                text = track.channelLayout,
                                                bgColor = if (isDark) Color(0xFF2E453B).copy(alpha = 0.80f) else Color(0xFFDDF5E8),
                                                textColor = if (isDark) Color(0xFF81C784) else Color(0xFF15803D)
                                            )
                                        }
                                        if (track.bitrateText.isNotBlank()) {
                                            AudioBadge(
                                                text = track.bitrateText,
                                                bgColor = if (isDark) Color(0xFF3B334A).copy(alpha = 0.80f) else Color(0xFFF3E8FF),
                                                textColor = if (isDark) Color(0xFFCE93D8) else Color(0xFF7E22CE)
                                            )
                                        }
                                    }
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = PlayerTrackPurple,
                                        modifier = Modifier.size(22.dp)
                                    )
                                } else {
                                    Spacer(modifier = Modifier.size(22.dp))
                                }
                            }
                        }
                    }
                }
            }

            // If currently playing a single-audio track but other resolved servers have multi-audio/Hindi
            val otherMultiServers = allStreams.filter { it.isMultiAudio || it.audioLanguages.contains("hi") || it.audioLanguages.size > 1 }
            if (tracks.size <= 1 && otherMultiServers.isNotEmpty()) {
                val infoAccent = if (isDark) Color(0xFF00E5FF) else Color(0xFF0284C7)
                Spacer(modifier = Modifier.height(14.dp))
                LiquidGlassCardItem(
                    backdrop = innerBackdrop,
                    shape = RoundedCornerShape(12.dp),
                    defaultTint = if (isDark) Color(0xFF162838).copy(alpha = 0.54f) else Color(0xFFE0F2FE).copy(alpha = 0.88f),
                    defaultBorderColor = infoAccent.copy(alpha = 0.52f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Language,
                                contentDescription = null,
                                tint = infoAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Dual-Audio / Regional Audio Available",
                                color = modalTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Other servers offer multi-audio streams (e.g. Hindi + English). Switch servers to enjoy regional audio.",
                            color = if (isDark) Color(0xFFA8BED2) else Color(0xFF334155),
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LiquidGlassCardItem(
                            backdrop = innerBackdrop,
                            shape = RoundedCornerShape(9.dp),
                            defaultTint = infoAccent.copy(alpha = 0.16f),
                            defaultBorderColor = infoAccent.copy(alpha = 0.72f),
                            onClick = {
                                onDismiss()
                                onSwitchServer()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp, horizontal = 12.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Dns,
                                    contentDescription = null,
                                    tint = infoAccent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Switch to Multi-Audio Server (${otherMultiServers.size} available)",
                                    color = infoAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioBadge(
    text: String,
    bgColor: Color,
    textColor: Color
) {
    Box(
        modifier = Modifier
            .background(bgColor, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SubtitleMenuRow(
    title: String,
    detail: String? = null,
    selected: Boolean = false,
    icon: ImageVector? = null,
    backdrop: Backdrop,
    onPress: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val rowTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val rowTextSecondary = if (isDark) Color.White.copy(alpha = 0.62f) else zenithColors.textSecondary
    val selectedAccent = if (isDark) Color.White else zenithColors.accent
    val selectedTint = if (isDark) {
        Color.White.copy(alpha = 0.16f)
    } else {
        androidx.compose.ui.graphics.lerp(zenithColors.accent, Color.White, 0.85f).copy(alpha = 0.92f)
    }
    val selectedBorder = if (isDark) Color.White.copy(alpha = 0.88f) else zenithColors.accent.copy(alpha = 0.88f)
    LiquidGlassCardItem(
        backdrop = backdrop,
        shape = RoundedCornerShape(12.dp),
        isSelected = selected,
        accentColor = selectedAccent,
        selectedTint = selectedTint,
        selectedBorderColor = selectedBorder,
        onClick = onPress,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) selectedAccent else rowTextPrimary.copy(alpha = 0.80f),
                    modifier = Modifier.size(21.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = rowTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!detail.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = detail,
                        color = rowTextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (selected) {
                Spacer(modifier = Modifier.width(12.dp))
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Selected",
                    tint = selectedAccent,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun SubtitleTrackDialog(
    tracks: List<NativePlayerEngine.SubtitleTrackInfo>,
    selectedIndex: Int,
    subtitleDelayMs: Long = 0L,
    isAutoTranslateActive: Boolean = false,
    autoTranslateLanguage: String? = null,
    onlineSubtitlesCount: Int = 0,
    onlineSubtitlesLoaded: Boolean = false,
    isLoadingOnlineSubtitles: Boolean = false,
    backdrop: LayerBackdrop? = null,
    onSelectTrack: (Int) -> Unit,
    onLoadOnlineSubtitles: () -> Unit = {},
    onAdjustSubtitleDelay: (Long) -> Unit = {},
    onResetSubtitleDelay: () -> Unit = {},
    onOpenSearchOnline: () -> Unit = {},
    onPickLocalSubtitle: () -> Unit = {},
    onOpenAutoTranslate: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val stepButtonSurfaceTint = if (isDark) Color(0xFF282A3B).copy(alpha = 0.56f) else zenithColors.chipUnselected
    val stepButtonFallbackTint = if (isDark) Color(0xFF343438) else zenithColors.surfaceVariant
    val stepChipBg = if (isDark) Color(0xFF282A3B).copy(alpha = 0.7f) else zenithColors.chipUnselected

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        cardModifier = playerOptionDialogCardModifier()
    ) { innerBackdrop ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            // Header: "Subtitle" centered with glass close button
            Box(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Subtitle",
                    color = modalTextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center)
                )

            LiquidGlassIconButton(
                    icon = Icons.Default.Close,
                    contentDescription = "Close",
                    backdrop = innerBackdrop,
                    onClick = {
                        ZenithHaptics.click(context, isPlayer = true)
                        onDismiss()
                    },
                    size = 32.dp,
                    iconSize = 18.dp,
                    tint = modalTextPrimary,
                    surfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else zenithColors.glassSurfaceTint,
                    fallbackTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.88f) else zenithColors.glassFallbackTint,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

                // Subtitle delay control (always visible whenever the Subtitle menu opens)
                LiquidGlassCardItem(
                    backdrop = innerBackdrop,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccessTime,
                                contentDescription = null,
                                tint = modalTextPrimary.copy(alpha = 0.82f),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Subtitle sync",
                                color = modalTextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            val delayStatus = when {
                                subtitleDelayMs == 0L -> "In sync"
                                subtitleDelayMs > 0L -> String.format(Locale.US, "+%.2fs later", subtitleDelayMs / 1000f)
                                else -> String.format(Locale.US, "%.2fs earlier", subtitleDelayMs / 1000f)
                            }
                            Text(
                                text = delayStatus,
                                color = when {
                                    subtitleDelayMs == 0L && isDark -> Color(0xFF81C784)
                                    subtitleDelayMs == 0L -> Color(0xFF15803D)
                                    isDark -> Color(0xFFFFCA28)
                                    else -> Color(0xFFB45309)
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                            if (subtitleDelayMs != 0L) {
                                Text(
                                    text = "Reset",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clickable { onResetSubtitleDelay() }
                                        .padding(start = 10.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "-0.5s",
                                color = modalTextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(stepChipBg)
                                    .clickable {
                                        ZenithHaptics.tick(context)
                                        onAdjustSubtitleDelay(-500L)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                            LiquidGlassIconButton(
                                icon = Icons.Default.Remove,
                                contentDescription = "Decrease delay 50ms",
                                backdrop = innerBackdrop,
                                onClick = { onAdjustSubtitleDelay(-50L) },
                                size = 30.dp,
                                iconSize = 14.dp,
                                tint = modalTextPrimary,
                                surfaceTint = stepButtonSurfaceTint,
                                fallbackTint = stepButtonFallbackTint
                            )

                            val delayText = String.format(Locale.US, "%.2fs", Math.abs(subtitleDelayMs) / 1000f)
                            Text(
                                text = if (subtitleDelayMs < 0) "-$delayText" else if (subtitleDelayMs > 0) "+$delayText" else "0.0s",
                                color = modalTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.Center
                            )

                            LiquidGlassIconButton(
                                icon = Icons.Default.Add,
                                contentDescription = "Increase delay 50ms",
                                backdrop = innerBackdrop,
                                onClick = { onAdjustSubtitleDelay(50L) },
                                size = 30.dp,
                                iconSize = 14.dp,
                                tint = modalTextPrimary,
                                surfaceTint = stepButtonSurfaceTint,
                                fallbackTint = stepButtonFallbackTint
                            )
                            Text(
                                text = "+0.5s",
                                color = modalTextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(stepChipBg)
                                    .clickable {
                                        ZenithHaptics.tick(context)
                                        onAdjustSubtitleDelay(500L)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // Scrollable tracks container
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    // 1. "Disabled" row (subtitles-off icon, checkmark when selected)
                    item(key = "disabled") {
                        val isDisabled = selectedIndex == -1 && !isAutoTranslateActive
                        SubtitleMenuRow(
                            title = "Disabled",
                            selected = isDisabled,
                            icon = Icons.Default.SubtitlesOff,
                            backdrop = innerBackdrop,
                            onPress = {
                                ZenithHaptics.tick(context)
                                onSelectTrack(-1)
                                onDismiss()
                            }
                        )
                    }

                    // 2. Track rows (language label, mime · label detail, subtitles icon)
                    items(tracks, key = { it.index }) { track ->
                        val isSelected = selectedIndex == track.index && !isAutoTranslateActive
                        val langTitle = TrackFormatter.languageLabel(track.language, track.label.ifBlank { "Unknown" })
                        val sourceTag = when (track.sourceOrigin) {
                            com.oam.zenithmovies.streaming.model.SubtitleSource.EMBEDDED -> "Stream Synced"
                            com.oam.zenithmovies.streaming.model.SubtitleSource.SERVER -> "Host Synced"
                            com.oam.zenithmovies.streaming.model.SubtitleSource.LOCAL -> "Local File"
                            com.oam.zenithmovies.streaming.model.SubtitleSource.OPENSUBTITLES -> "Online Match"
                        }
                        val detail = if (track.label.isNotBlank() && !track.label.equals(langTitle, ignoreCase = true)) {
                            "$sourceTag · ${track.label}"
                        } else if (!track.releaseName.isNullOrBlank()) {
                            "$sourceTag · ${track.releaseName}"
                        } else {
                            "$sourceTag · ${track.mimeType ?: "Subtitle"}"
                        }

                        SubtitleMenuRow(
                            title = langTitle,
                            detail = detail,
                            selected = isSelected,
                            icon = Icons.Default.Subtitles,
                            backdrop = innerBackdrop,
                            onPress = {
                                ZenithHaptics.tick(context)
                                onSelectTrack(track.index)
                                onDismiss()
                            }
                        )
                    }

                    // 3. Smart Hybrid: Load OpenSubtitles / Wing matches on demand when not yet revealed
                    if (!onlineSubtitlesLoaded) {
                        item(key = "load_online_subs") {
                            val detailText = when {
                                isLoadingOnlineSubtitles -> "Fetching OpenSubtitles & Wing matches..."
                                onlineSubtitlesCount > 0 && tracks.isEmpty() ->
                                    "No provider subtitles · Tap to show $onlineSubtitlesCount online matches"
                                onlineSubtitlesCount > 0 ->
                                    "$onlineSubtitlesCount online matches ready · Tap to show"
                                tracks.isEmpty() ->
                                    "No provider subtitles · Tap to load online matches"
                                else -> "Show OpenSubtitles & Wing matches"
                            }
                            SubtitleMenuRow(
                                title = "Load online subtitles",
                                detail = detailText,
                                icon = Icons.Default.Language,
                                backdrop = innerBackdrop,
                                onPress = {
                                    ZenithHaptics.click(context, isPlayer = true)
                                    onLoadOnlineSubtitles()
                                }
                            )
                        }
                    }

                    // 4. Add external file
                    item(key = "add_file") {
                        SubtitleMenuRow(
                            title = "Add external file",
                            icon = Icons.Default.Add,
                            backdrop = innerBackdrop,
                            onPress = {
                                ZenithHaptics.click(context, isPlayer = true)
                                onPickLocalSubtitle()
                                onDismiss()
                            }
                        )
                    }

                    // 4. Search online subtitles
                    item(key = "search_online") {
                        SubtitleMenuRow(
                            title = "Search online subtitles",
                            icon = Icons.Default.Search,
                            backdrop = innerBackdrop,
                            onPress = {
                                ZenithHaptics.click(context, isPlayer = true)
                                onOpenSearchOnline()
                                onDismiss()
                            }
                        )
                    }

                    // 5. Auto-Translate Subtitles (Google ML Kit on-device translation)
                    item(key = "auto_translate") {
                        SubtitleMenuRow(
                            title = "Auto-Translate Subtitles",
                            detail = if (isAutoTranslateActive) "Active (${autoTranslateLanguage ?: "AI Translation"})" else "Google ML Kit on-device translation",
                            selected = isAutoTranslateActive,
                            icon = Icons.Default.Translate,
                            backdrop = innerBackdrop,
                            onPress = {
                                ZenithHaptics.click(context, isPlayer = true)
                                onOpenAutoTranslate()
                                onDismiss()
                            }
                        )
                    }
                }
            }
        }
    }

