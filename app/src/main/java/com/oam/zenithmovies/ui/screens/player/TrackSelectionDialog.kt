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
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import java.util.Locale

private val PlayerTrackPurple = Color(0xFF9D7BFF)

@Composable
fun ServerSelectionDialog(
    streams: List<StreamItem>,
    currentStream: StreamItem,
    qualities: List<NativePlayerEngine.VideoQualityInfo> = emptyList(),
    selectedQualityIndex: Int = -1,
    backdrop: LayerBackdrop? = null,
    onSelectStream: (StreamItem) -> Unit,
    onSelectQuality: (Int) -> Unit = {},
    onPickLocalVideo: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val maxDialogHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.86f).coerceIn(250.dp, 390.dp)

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        cardModifier = Modifier
            .fillMaxWidth(0.92f)
            .widthIn(max = 720.dp)
            .heightIn(min = 250.dp, max = maxDialogHeight)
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
                        color = Color.White,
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
                        items(streams) { stream ->
                            val isSelected = stream.url == currentStream.url
                            LiquidGlassCardItem(
                                backdrop = innerBackdrop,
                                shape = RoundedCornerShape(12.dp),
                                isSelected = isSelected,
                                accentColor = Color.White,
                                selectedTint = Color.White.copy(alpha = 0.16f),
                                selectedBorderColor = Color.White.copy(alpha = 0.88f),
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
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Dns,
                                        contentDescription = null,
                                        tint = if (isSelected) Color.White else Color(0xFFB8B8CA),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = stream.serverName,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(Color.White.copy(alpha = 0.12f))
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            LiquidGlassCardItem(
                                backdrop = innerBackdrop,
                                shape = RoundedCornerShape(12.dp),
                                isSelected = false,
                                onClick = {
                                    onDismiss()
                                    onPickLocalVideo()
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
                                        imageVector = Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = "Local video",
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Choose a file from this device",
                                            color = Color(0xFFA8A8BA),
                                            fontSize = 11.sp
                                        )
                                    }
                                }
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
                        .background(Color.White.copy(alpha = 0.14f))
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
                        color = Color.White,
                        fontSize = 17.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )

                    val displayQualities = qualities.filter { it.index >= 0 }
                    val hasMultiple = displayQualities.size > 1
                    val subtitleText = when {
                        displayQualities.isEmpty() -> "This stream has a single quality"
                        hasMultiple -> "Select stream quality"
                        else -> "This stream has a single quality"
                    }

                    Text(
                        text = subtitleText,
                        color = Color(0xFFA8A8BE),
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
                        if (displayQualities.isEmpty()) {
                            val qBadge = currentStream.qualityBadge.ifBlank { "HD" }
                            item {
                                LiquidGlassCardItem(
                                    backdrop = innerBackdrop,
                                    shape = RoundedCornerShape(12.dp),
                                    isSelected = true,
                                    accentColor = Color.White,
                                    selectedTint = Color.White.copy(alpha = 0.16f),
                                    selectedBorderColor = Color.White.copy(alpha = 0.88f),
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
                                            color = Color.White.copy(alpha = 0.16f),
                                            modifier = Modifier.padding(end = 12.dp)
                                        ) {
                                            Text(
                                                text = "HD",
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = qBadge,
                                                color = Color.White,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "Direct high-speed cloud stream",
                                                color = Color(0xFFA8A8BE),
                                                fontSize = 11.sp
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = Color.White,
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
                                        accentColor = Color.White,
                                        selectedTint = Color.White.copy(alpha = 0.16f),
                                        selectedBorderColor = Color.White.copy(alpha = 0.88f),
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
                                                tint = Color.White,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Auto",
                                                    color = Color.White,
                                                    fontSize = 14.sp,
                                                    fontWeight = if (isAuto) FontWeight.Bold else FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = "Adaptive bitrate",
                                                    color = Color(0xFFA8A8BE),
                                                    fontSize = 11.sp
                                                )
                                            }
                                            if (isAuto) {
                                                Icon(
                                                    imageVector = Icons.Default.CheckCircle,
                                                    contentDescription = "Selected",
                                                    tint = Color.White,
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
                                    accentColor = Color.White,
                                    selectedTint = Color.White.copy(alpha = 0.16f),
                                    selectedBorderColor = Color.White.copy(alpha = 0.88f),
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
                                            color = Color.White.copy(alpha = 0.16f),
                                            modifier = Modifier.padding(end = 12.dp)
                                        ) {
                                            Text(
                                                text = "HD",
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = quality.label,
                                                color = Color.White,
                                                fontSize = 14.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                            )
                                            if (metaText.isNotBlank()) {
                                                Text(
                                                    text = metaText,
                                                    color = Color(0xFFA8A8BE),
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = "Selected",
                                                tint = Color.White,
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
                surfaceTint = Color(0xFF1C1E2B).copy(alpha = 0.56f),
                fallbackTint = Color(0xFF1C1E2B).copy(alpha = 0.88f),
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
    val maxDialogHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.86f).coerceIn(240.dp, 400.dp)

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        cardModifier = Modifier
            .fillMaxWidth(0.90f)
            .widthIn(max = 460.dp)
            .heightIn(max = maxDialogHeight)
    ) { innerBackdrop ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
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
                        color = Color.White,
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
                    surfaceTint = Color(0xFF1C1E2B).copy(alpha = 0.56f),
                    fallbackTint = Color(0xFF1C1E2B).copy(alpha = 0.88f),
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (qualities.isEmpty()) {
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
                            color = Color(0xFFB4B4C6),
                            fontSize = 15.sp
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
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
                                        color = if (isSelected) Color.White else Color(0xFFE0E0EA),
                                        fontSize = 15.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                    if (meta.isNotBlank()) {
                                        Text(
                                            text = meta,
                                            color = Color(0xFFA6A6B8),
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
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val maxDialogHeight = (configuration.screenHeightDp.dp * 0.88f).coerceAtLeast(250.dp)
    val trackListMaxHeight = if (isLandscape) 180.dp else 260.dp

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        cardModifier = Modifier
            .fillMaxWidth(0.92f)
            .widthIn(max = 480.dp)
            .heightIn(max = maxDialogHeight)
    ) { innerBackdrop ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(18.dp)
        ) {
            // Header: "Audio" centered with glass close button
            Box(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Audio",
                    color = Color.White,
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
                    surfaceTint = Color(0xFF1C1E2B).copy(alpha = 0.56f),
                    fallbackTint = Color(0xFF1C1E2B).copy(alpha = 0.88f),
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
                        tint = Color(0xFFC0C0D0),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Audio delay",
                            color = Color.White,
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
                            color = if (audioDelayMs == 0L) Color(0xFF9E9EB2) else Color(0xFFFFCA28),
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
                        surfaceTint = Color(0xFF282A3B).copy(alpha = 0.56f),
                        fallbackTint = Color(0xFF343438)
                    )

                    val delayText = String.format(Locale.US, "%.2fs", Math.abs(audioDelayMs) / 1000f)
                    Text(
                        text = if (audioDelayMs < 0) "-$delayText" else delayText,
                        color = Color.White,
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
                        surfaceTint = Color(0xFF282A3B).copy(alpha = 0.56f),
                        fallbackTint = Color(0xFF343438)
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
                            surfaceTint = Color(0xFF281F4D).copy(alpha = 0.56f),
                            fallbackTint = Color(0xFF281F4D).copy(alpha = 0.90f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "Reset",
                                color = Color(0xFFE0D5FF),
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
                            color = Color(0xFFB4B4C6),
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
                                    tint = if (isSelected) PlayerTrackPurple else Color.White,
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
                                        color = Color.White,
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
                                            bgColor = Color(0xFF38384A).copy(alpha = 0.80f),
                                            textColor = Color(0xFFC8C8EE)
                                        )
                                        if (track.codecLabel.isNotBlank()) {
                                            AudioBadge(
                                                text = track.codecLabel,
                                                bgColor = Color(0xFF2E3D4F).copy(alpha = 0.80f),
                                                textColor = Color(0xFF64B5F6)
                                            )
                                        }
                                        if (track.channelLayout.isNotBlank()) {
                                            AudioBadge(
                                                text = track.channelLayout,
                                                bgColor = Color(0xFF2E453B).copy(alpha = 0.80f),
                                                textColor = Color(0xFF81C784)
                                            )
                                        }
                                        if (track.bitrateText.isNotBlank()) {
                                            AudioBadge(
                                                text = track.bitrateText,
                                                bgColor = Color(0xFF3B334A).copy(alpha = 0.80f),
                                                textColor = Color(0xFFCE93D8)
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
                Spacer(modifier = Modifier.height(14.dp))
                LiquidGlassCardItem(
                    backdrop = innerBackdrop,
                    shape = RoundedCornerShape(12.dp),
                    defaultTint = Color(0xFF162838).copy(alpha = 0.54f),
                    defaultBorderColor = Color(0xFF00E5FF).copy(alpha = 0.42f),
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
                                tint = Color(0xFF00E5FF),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Dual-Audio / Regional Audio Available",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Other servers offer multi-audio streams (e.g. Hindi + English). Switch servers to enjoy regional audio.",
                            color = Color(0xFFA8BED2),
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LiquidGlassCardItem(
                            backdrop = innerBackdrop,
                            shape = RoundedCornerShape(9.dp),
                            defaultTint = Color(0xFF00E5FF).copy(alpha = 0.16f),
                            defaultBorderColor = Color(0xFF00E5FF).copy(alpha = 0.72f),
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
                                    tint = Color(0xFF00E5FF),
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Switch to Multi-Audio Server (${otherMultiServers.size} available)",
                                    color = Color(0xFF00E5FF),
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
    LiquidGlassCardItem(
        backdrop = backdrop,
        shape = RoundedCornerShape(12.dp),
        isSelected = selected,
        accentColor = Color.White,
        selectedTint = Color.White.copy(alpha = 0.16f),
        selectedBorderColor = Color.White.copy(alpha = 0.88f),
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
                    tint = if (selected) Color.White else Color.White.copy(alpha = 0.80f),
                    modifier = Modifier.size(21.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!detail.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = detail,
                        color = Color.White.copy(alpha = 0.62f),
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
                    tint = Color.White,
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
    backdrop: LayerBackdrop? = null,
    onSelectTrack: (Int) -> Unit,
    onAdjustSubtitleDelay: (Long) -> Unit = {},
    onResetSubtitleDelay: () -> Unit = {},
    onOpenSearchOnline: () -> Unit = {},
    onPickLocalSubtitle: () -> Unit = {},
    onOpenAutoTranslate: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val listMaxHeight = if (isLandscape) 200.dp else 360.dp
    val maxDialogHeight = (configuration.screenHeightDp.dp * 0.88f).coerceAtLeast(250.dp)

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        cardModifier = Modifier
            .fillMaxWidth(0.92f)
            .widthIn(max = 500.dp)
            .heightIn(max = maxDialogHeight)
    ) { innerBackdrop ->
        Box(modifier = Modifier.fillMaxWidth()) {
            // Close button (X) top right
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
                surfaceTint = Color(0xFF1C1E2B).copy(alpha = 0.56f),
                fallbackTint = Color(0xFF1C1E2B).copy(alpha = 0.88f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)
            ) {
                // Header: "Subtitle" centered, bold white
                Text(
                    text = "Subtitle",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Subtitle delay control (active when a subtitle track is selected)
                val isTrackActive = selectedIndex != -1 && !isAutoTranslateActive
                if (isTrackActive) {
                    LiquidGlassCardItem(
                        backdrop = innerBackdrop,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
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
                                tint = Color.White.copy(alpha = 0.82f),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Subtitle delay",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                val delayStatus = when {
                                    subtitleDelayMs == 0L -> "In sync"
                                    subtitleDelayMs > 0L -> String.format(Locale.US, "+%.2fs (Shows later)", subtitleDelayMs / 1000f)
                                    else -> String.format(Locale.US, "%.2fs (Shows earlier)", subtitleDelayMs / 1000f)
                                }
                                Text(
                                    text = delayStatus,
                                    color = if (subtitleDelayMs == 0L) Color(0xFF81C784) else Color(0xFFFFCA28),
                                    fontSize = 11.sp
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                LiquidGlassIconButton(
                                    icon = Icons.Default.Remove,
                                    contentDescription = "Decrease delay",
                                    backdrop = innerBackdrop,
                                    onClick = { onAdjustSubtitleDelay(-50L) },
                                    size = 32.dp,
                                    iconSize = 15.dp,
                                    surfaceTint = Color(0xFF282A3B).copy(alpha = 0.56f),
                                    fallbackTint = Color(0xFF343438)
                                )

                                val delayText = String.format(Locale.US, "%.2fs", Math.abs(subtitleDelayMs) / 1000f)
                                Text(
                                    text = if (subtitleDelayMs < 0) "-$delayText" else if (subtitleDelayMs > 0) "+$delayText" else "0.0s",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.widthIn(min = 44.dp),
                                    textAlign = TextAlign.Center
                                )

                                LiquidGlassIconButton(
                                    icon = Icons.Default.Add,
                                    contentDescription = "Increase delay",
                                    backdrop = innerBackdrop,
                                    onClick = { onAdjustSubtitleDelay(50L) },
                                    size = 32.dp,
                                    iconSize = 15.dp,
                                    surfaceTint = Color(0xFF282A3B).copy(alpha = 0.56f),
                                    fallbackTint = Color(0xFF343438)
                                )

                                if (subtitleDelayMs != 0L) {
                                    Text(
                                        text = "Reset",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clickable { onResetSubtitleDelay() }
                                            .padding(start = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Scrollable tracks container
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = listMaxHeight),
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
                        val mime = track.mimeType ?: "application/x-media3-cues"
                        val detail = if (track.label.isNotBlank() && !track.label.equals(langTitle, ignoreCase = true)) {
                            "$mime · ${track.label}"
                        } else if (track.label.isNotBlank()) {
                            "$mime · ${track.label}"
                        } else {
                            mime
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

                    // 3. Add external file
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
}

