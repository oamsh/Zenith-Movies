package com.oam.zenithmovies.ui.screens.downloads

import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import compose.icons.TablerIcons
import compose.icons.tablericons.Download
import compose.icons.tablericons.PlayerPlay
import compose.icons.tablericons.Refresh
import compose.icons.tablericons.Trash
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import com.oam.zenithmovies.streaming.download.DownloadMetadataManager
import com.oam.zenithmovies.streaming.download.DownloadTracker
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.ui.screens.player.PlayerActivity
import com.oam.zenithmovies.streaming.download.DownloadTracker.DownloadItemState
import com.oam.zenithmovies.ui.theme.ZenithTheme
import java.io.File
import java.util.Locale

data class CompletedMovieFile(
    val name: String,
    val path: String,
    val sizeText: String,
    val dateModified: String,
    val audioInfo: String = ""
)

@Composable
fun DownloadsScreen(
    onExploreClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val activeDownloadsMap by DownloadTracker.downloads.collectAsState()
    val activeDownloads = activeDownloadsMap.values.filter { !it.isCompleted }

    // Scan for finished local downloads in Zenith Movie/Downloads
    var completedFiles by remember { mutableStateOf<List<CompletedMovieFile>>(emptyList()) }

    fun refreshCompletedFiles() {
        try {
            val targetFolders = listOf(
                File(Environment.getExternalStorageDirectory(), "Zenith Movie/Downloads"),
                File(context.getExternalFilesDir(null), "Zenith Movie/Downloads"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ZenithMovies")
            )

            val results = mutableListOf<CompletedMovieFile>()
            val seenPaths = mutableSetOf<String>()

            for (folder in targetFolders) {
                if (folder.exists() && folder.isDirectory) {
                    val list = folder.listFiles { file ->
                        file.isFile &&
                            !file.name.endsWith(".part", ignoreCase = true) &&
                            !file.name.startsWith(".") &&
                            file.length() > 500_000L &&
                            (file.extension.equals("mp4", true) || file.extension.equals("mkv", true))
                    }?.mapNotNull { file ->
                        if (!seenPaths.add(file.absolutePath)) return@mapNotNull null
                        val meta = DownloadMetadataManager.findMetadataForFile(context, file.name)
                        CompletedMovieFile(
                            name = file.nameWithoutExtension.replace("_", " "),
                            path = file.absolutePath,
                            sizeText = DownloadItemState.formatBytes(file.length()),
                            dateModified = "",
                            audioInfo = meta?.audioInfo ?: ""
                        )
                    } ?: emptyList()
                    results.addAll(list)
                }
            }
            completedFiles = results
        } catch (_: Exception) {
            completedFiles = emptyList()
        }
    }

    LaunchedEffect(activeDownloadsMap) {
        refreshCompletedFiles()
    }

    val zenithColors = ZenithTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(zenithColors.background)
            .statusBarsPadding()
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Downloads",
                color = zenithColors.textPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )

            IconButton(onClick = {
                ZenithHaptics.click(context)
                refreshCompletedFiles()
            }) {
                Icon(
                    imageVector = TablerIcons.Refresh,
                    contentDescription = "Refresh",
                    tint = zenithColors.textSecondary
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = floatingBottomBarClearance()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Active In-Progress Downloads (Stylish cards with speed, ETA, %, pause/resume, cancel)
            if (activeDownloads.isNotEmpty()) {
                item {
                    Text(
                        text = "DOWNLOADING NOW (${activeDownloads.size})",
                        color = zenithColors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )
                }

                items(activeDownloads, key = { it.downloadId }) { download ->
                    ActiveDownloadCard(
                        download = download,
                        onTogglePause = { DownloadTracker.togglePause(context, download.downloadId) },
                        onCancel = { DownloadTracker.cancel(context, download.downloadId) }
                    )
                }
            }

            // 3. Completed Downloaded Movies List
            if (completedFiles.isNotEmpty()) {
                item {
                    Text(
                        text = "READY FOR OFFLINE WATCHING (${completedFiles.size})",
                        color = zenithColors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                }

                items(completedFiles, key = { it.path }) { movie ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = zenithColors.surface),
                        border = androidx.compose.foundation.BorderStroke(0.75.dp, zenithColors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF4CAF50).copy(alpha = 0.16f),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Completed",
                                        tint = Color(0xFF2E9E44),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = movie.name,
                                    color = zenithColors.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "${movie.sizeText} • MP4 Video",
                                        color = zenithColors.textSecondary,
                                        fontSize = 12.sp
                                    )
                                    if (movie.audioInfo.isNotBlank()) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = Color(0xFF1E3A28)
                                        ) {
                                            Text(
                                                text = movie.audioInfo,
                                                color = Color(0xFF4ADE80),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // Play Button
                            IconButton(
                                onClick = {
                                    ZenithHaptics.click(context)
                                    try {
                                        PlayerActivity.launch(
                                            context = context,
                                            tmdbId = 0,
                                            title = movie.name,
                                            selectedStream = StreamItem(
                                                url = movie.path,
                                                title = movie.name,
                                                serverName = "Offline Download",
                                                qualityBadge = "Local",
                                                audioInfo = movie.audioInfo
                                            )
                                        )
                                    } catch (_: Exception) {
                                        try {
                                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                                setDataAndType(Uri.parse(movie.path), "video/mp4")
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                            context.startActivity(intent)
                                        } catch (_: Exception) {}
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = TablerIcons.PlayerPlay,
                                    contentDescription = "Play",
                                    tint = zenithColors.textPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            // Delete Button
                            IconButton(
                                onClick = {
                                    ZenithHaptics.heavyClick(context)
                                    try {
                                        File(movie.path).delete()
                                        refreshCompletedFiles()
                                    } catch (_: Exception) {}
                                }
                            ) {
                                Icon(
                                    imageVector = TablerIcons.Trash,
                                    contentDescription = "Delete",
                                    tint = zenithColors.accent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 4. Empty State (When no active downloads and no offline files)
            if (activeDownloads.isEmpty() && completedFiles.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 60.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = zenithColors.surfaceElevated,
                                modifier = Modifier.size(90.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = TablerIcons.Download,
                                        contentDescription = null,
                                        tint = zenithColors.accent,
                                        modifier = Modifier.size(46.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            Text(
                                text = "Never Be Without Entertainment",
                                color = zenithColors.textPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            Text(
                                text = "Download movies and TV shows so you can watch offline anytime, anywhere without buffering.",
                                color = zenithColors.textSecondary,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                lineHeight = 18.sp
                            )

                            Spacer(modifier = Modifier.height(24.dp))

                            Button(
                                onClick = onExploreClick,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (zenithColors.isDark) Color.White else Color(0xFF111319)
                                ),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth(0.7f)
                                    .height(44.dp)
                            ) {
                                Text(
                                    text = "Find Something to Watch",
                                    color = if (zenithColors.isDark) Color.Black else Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Stylish live download card with progress bar, ETA, speed, downloaded size,
 * Pause/Resume toggle, and Cancel button.
 */
@Composable
private fun ActiveDownloadCard(
    download: DownloadItemState,
    onTogglePause: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = zenithColors.surface),
        border = androidx.compose.foundation.BorderStroke(0.75.dp, zenithColors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Header Row: Title + Quality + Status Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = download.movieTitle,
                        color = zenithColors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = download.qualityLabel,
                            color = zenithColors.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (download.audioInfo.isNotBlank()) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = Color(0xFF1E3A28)
                            ) {
                                Text(
                                    text = download.audioInfo,
                                    color = Color(0xFF4ADE80),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (download.isPaused) Color(0xFF3E3E20) else Color(0xFF1E2838)
                ) {
                    Text(
                        text = if (download.isPaused) "PAUSED" else "DOWNLOADING",
                        color = if (download.isPaused) Color(0xFFFFD700) else Color(0xFF64B5F6),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Stylish Linear Progress Bar
            val progressFraction = (download.percent / 100f).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { progressFraction },
                color = if (download.isPaused) Color(0xFFD99A00) else zenithColors.accent,
                trackColor = zenithColors.divider,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Row 1: % and Downloaded / Total Size (Left) + Segment Progress Badge (Right)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${download.percent}%",
                        color = zenithColors.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "• ${download.formattedDownloaded} / ${download.formattedTotal}",
                        color = zenithColors.textSecondary,
                        fontSize = 12.sp
                    )
                }

                if (download.totalSegments > 16) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = zenithColors.surfaceElevated
                    ) {
                        Text(
                            text = "Seg ${download.currentSegment}/${download.totalSegments}",
                            color = zenithColors.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Row 2: Threads Badge & Live Speed (Left) + ETA Remaining Time (Right)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!download.isPaused && download.connections > 1) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = Color(0xFF1A2A3A),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Text(
                                text = "${download.connections} Threads",
                                color = Color(0xFF64B5F6),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    if (!download.isPaused && download.speedBytesPerSec > 0) {
                        Icon(
                            imageVector = Icons.Default.Speed,
                            contentDescription = null,
                            tint = Color(0xFF4CAF50),
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = download.formattedSpeed,
                            color = Color(0xFF4CAF50),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    } else if (download.isPaused) {
                        Text(
                            text = "Paused",
                            color = Color(0xFFFFD700),
                            fontSize = 12.sp
                        )
                    }
                }

                // ETA / Remaining Time
                if (!download.isPaused && download.speedBytesPerSec > 0 && download.formattedEta != "--") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = null,
                            tint = zenithColors.textSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${download.formattedEta} left",
                            color = zenithColors.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Control Actions: Pause/Resume + Cancel Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Pause / Resume Toggle Button
                Surface(
                    onClick = {
                        ZenithHaptics.click(context)
                        onTogglePause()
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = zenithColors.surfaceElevated
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (download.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = null,
                            tint = zenithColors.textPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (download.isPaused) "Resume" else "Pause",
                            color = zenithColors.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Cancel Button
                Surface(
                    onClick = {
                        ZenithHaptics.heavyClick(context)
                        onCancel()
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = zenithColors.accent.copy(alpha = 0.14f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel",
                            tint = zenithColors.accent,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Cancel",
                            color = zenithColors.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
