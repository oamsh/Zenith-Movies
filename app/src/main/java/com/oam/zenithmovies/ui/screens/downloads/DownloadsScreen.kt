package com.oam.zenithmovies.ui.screens.downloads

import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Wifi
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.ui.common.ScreenHeaderPill
import com.oam.zenithmovies.ui.common.animatedVerticalItem
import com.oam.zenithmovies.ui.common.rememberEffectiveScrollAnimationConfig
import com.oam.zenithmovies.ui.common.rememberScrollMotionState
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import com.oam.zenithmovies.streaming.download.DownloadMetadataManager
import com.oam.zenithmovies.streaming.download.DownloadTracker
import com.oam.zenithmovies.streaming.download.InternalStorageHelper
import com.oam.zenithmovies.streaming.download.InternalStorageStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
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
    val audioInfo: String = "",
    val mediaType: String = "movie",
    val subtitlePath: String = "",
    val subtitleLabel: String = ""
)

enum class DownloadsFilterTab(val label: String) {
    ALL("All"),
    MOVIES("Movies"),
    SERIES("Series")
}

@Composable
fun DownloadsScreen(
    onExploreClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val appearanceManager = remember(context) { AppearancePreferencesManager.getInstance(context) }
    val appearanceConfig by appearanceManager.configFlow.collectAsState()
    val activeDownloadsMap by DownloadTracker.downloads.collectAsState()
    val allActiveDownloads = activeDownloadsMap.values.filter { !it.isCompleted }

    var selectedTab by remember { mutableStateOf(DownloadsFilterTab.ALL) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }

    // Scan for finished local downloads in Zenith Movie/Downloads
    val downloadFolders = remember(context) {
        listOf(
            File(Environment.getExternalStorageDirectory(), "Zenith Movie/Downloads"),
            File(context.getExternalFilesDir(null), "Zenith Movie/Downloads"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ZenithMovies")
        )
    }
    var completedFiles by remember { mutableStateOf<List<CompletedMovieFile>>(emptyList()) }
    var storageStats by remember { mutableStateOf<InternalStorageStats?>(null) }
    var storageRefreshTick by remember { mutableStateOf(0) }

    fun refreshCompletedFiles() {
        try {
            val targetFolders = downloadFolders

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
                        val meta = DownloadMetadataManager.findMetadataForFile(context, file.nameWithoutExtension, file.absolutePath)
                        val cleanName = file.nameWithoutExtension.replace("_", " ")
                        CompletedMovieFile(
                            name = meta?.title?.takeIf { it.isNotBlank() } ?: cleanName,
                            path = file.absolutePath,
                            sizeText = DownloadItemState.formatBytes(file.length()),
                            dateModified = "",
                            audioInfo = meta?.audioInfo ?: "",
                            mediaType = meta?.mediaType ?: DownloadMetadataManager.inferMediaType(cleanName),
                            subtitlePath = meta?.subtitlePath?.takeIf { it.isNotBlank() && File(it).exists() }.orEmpty(),
                            subtitleLabel = meta?.subtitleLabel.orEmpty()
                        )
                    } ?: emptyList()
                    results.addAll(list)
                }
            }
            completedFiles = results
            selectedPaths = selectedPaths.intersect(results.map { it.path }.toSet())
            if (results.isEmpty()) selectionMode = false
        } catch (_: Exception) {
            completedFiles = emptyList()
        }
        storageRefreshTick++
    }

    LaunchedEffect(activeDownloadsMap) {
        refreshCompletedFiles()
    }

    val hasActiveTransfers = allActiveDownloads.isNotEmpty()
    LaunchedEffect(storageRefreshTick, hasActiveTransfers) {
        storageStats = withContext(Dispatchers.IO) {
            InternalStorageHelper.readDeviceStorageStats(context, downloadFolders)
        }
        while (hasActiveTransfers) {
            delay(2000L)
            storageStats = withContext(Dispatchers.IO) {
                InternalStorageHelper.readDeviceStorageStats(context, downloadFolders)
            }
        }
    }

    val activeDownloads = remember(allActiveDownloads, selectedTab) {
        when (selectedTab) {
            DownloadsFilterTab.ALL -> allActiveDownloads
            DownloadsFilterTab.MOVIES -> allActiveDownloads.filter { it.mediaType != "tv" }
            DownloadsFilterTab.SERIES -> allActiveDownloads.filter { it.mediaType == "tv" }
        }
    }

    val filteredCompletedFiles = remember(completedFiles, selectedTab) {
        when (selectedTab) {
            DownloadsFilterTab.ALL -> completedFiles
            DownloadsFilterTab.MOVIES -> completedFiles.filter { it.mediaType != "tv" }
            DownloadsFilterTab.SERIES -> completedFiles.filter { it.mediaType == "tv" }
        }
    }

    val zenithColors = ZenithTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(zenithColors.background)
            .statusBarsPadding()
    ) {
        // Top Header + Batch Actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ScreenHeaderPill(
                title = "Downloads",
                icon = TablerIcons.Download,
                modifier = Modifier.weight(1f, fill = false)
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (completedFiles.isNotEmpty()) {
                    Surface(
                        onClick = {
                            ZenithHaptics.tick(context)
                            if (selectionMode) {
                                selectionMode = false
                                selectedPaths = emptySet()
                            } else {
                                selectionMode = true
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = if (selectionMode) zenithColors.accent.copy(alpha = 0.2f) else zenithColors.surfaceElevated
                    ) {
                        Text(
                            text = if (selectionMode) "Done" else "Select",
                            color = if (selectionMode) zenithColors.accent else zenithColors.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                }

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
        }

        // Filter Tabs + Wi-Fi Only Pill Bar
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(DownloadsFilterTab.entries) { tab ->
                val isSelected = selectedTab == tab
                Surface(
                    onClick = {
                        ZenithHaptics.tick(context)
                        selectedTab = tab
                    },
                    shape = RoundedCornerShape(999.dp),
                    color = if (isSelected) zenithColors.accent else zenithColors.surface,
                    border = BorderStroke(
                        width = 0.8.dp,
                        color = if (isSelected) zenithColors.accent else zenithColors.cardBorder
                    )
                ) {
                    Text(
                        text = tab.label,
                        color = if (isSelected) zenithColors.onAccent else zenithColors.textSecondary,
                        fontSize = 12.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            item {
                val wifiOnly = appearanceConfig.wifiOnlyDownloads
                Surface(
                    onClick = {
                        ZenithHaptics.tick(context)
                        appearanceManager.setWifiOnlyDownloads(!wifiOnly)
                    },
                    shape = RoundedCornerShape(999.dp),
                    color = if (wifiOnly) Color(0xFF10B981).copy(alpha = 0.18f) else zenithColors.surface,
                    border = BorderStroke(
                        width = 0.8.dp,
                        color = if (wifiOnly) Color(0xFF34D399) else zenithColors.cardBorder
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Wifi,
                            contentDescription = null,
                            tint = if (wifiOnly) Color(0xFF34D399) else zenithColors.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (wifiOnly) "Wi-Fi Only" else "Wi-Fi + Data",
                            color = if (wifiOnly) Color(0xFF34D399) else zenithColors.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Batch Selection Toolbar
        AnimatedVisibility(visible = selectionMode && filteredCompletedFiles.isNotEmpty()) {
            val allVisiblePaths = filteredCompletedFiles.map { it.path }.toSet()
            val allSelected = allVisiblePaths.isNotEmpty() && selectedPaths.containsAll(allVisiblePaths)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            ZenithHaptics.tick(context)
                            selectedPaths = if (allSelected) emptySet() else allVisiblePaths
                        },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (allSelected) "Deselect All" else "Select All",
                            fontSize = 12.sp,
                            color = zenithColors.textPrimary
                        )
                    }

                    Button(
                        onClick = {
                            ZenithHaptics.heavyClick(context)
                            val targets = filteredCompletedFiles.filter { it.path in selectedPaths }
                            targets.forEach { m ->
                                runCatching { File(m.path).delete() }
                                DownloadMetadataManager.removeMetadataForFile(context, m.path, File(m.path).nameWithoutExtension)
                            }
                            selectedPaths = emptySet()
                            selectionMode = false
                            refreshCompletedFiles()
                        },
                        enabled = selectedPaths.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = zenithColors.accent),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "Delete (${selectedPaths.size})",
                            fontSize = 12.sp,
                            color = zenithColors.onAccent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Text(
                    text = "${selectedPaths.size} selected",
                    color = zenithColors.textSecondary,
                    fontSize = 12.sp
                )
            }
        }

        val downloadsListState = rememberLazyListState()
        val scrollAnimConfig = rememberEffectiveScrollAnimationConfig()
        val downloadsScrollMotion = rememberScrollMotionState(
            isScrollInProgress = downloadsListState.isScrollInProgress,
            enabled = scrollAnimConfig.enabled
        )
        LazyColumn(
            state = downloadsListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = floatingBottomBarClearance()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            storageStats?.let { stats ->
                item(key = "internal_storage_summary") {
                    InternalStorageSummaryCard(stats = stats)
                }
            }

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
                    Box(
                        modifier = Modifier.animatedVerticalItem(
                            listState = downloadsListState,
                            itemKey = download.downloadId,
                            itemIndex = -1,
                            motionState = downloadsScrollMotion,
                            enabled = scrollAnimConfig.enabled,
                            style = scrollAnimConfig.style
                        )
                    ) {
                        ActiveDownloadCard(
                            download = download,
                            onTogglePause = { DownloadTracker.togglePause(context, download.downloadId) },
                            onCancel = { DownloadTracker.cancel(context, download.downloadId) }
                        )
                    }
                }
            }

            // 2. Completed Downloaded Files List
            if (filteredCompletedFiles.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "READY FOR OFFLINE WATCHING (${filteredCompletedFiles.size})",
                            color = zenithColors.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                        if (filteredCompletedFiles.size > 1 && !selectionMode) {
                            Text(
                                text = "Delete All",
                                color = zenithColors.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable {
                                    ZenithHaptics.heavyClick(context)
                                    filteredCompletedFiles.forEach { m ->
                                        runCatching { File(m.path).delete() }
                                        DownloadMetadataManager.removeMetadataForFile(context, m.path, File(m.path).nameWithoutExtension)
                                    }
                                    refreshCompletedFiles()
                                }
                            )
                        }
                    }
                }

                items(filteredCompletedFiles, key = { it.path }) { movie ->
                    val isChecked = movie.path in selectedPaths
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = zenithColors.surface),
                        border = BorderStroke(
                            width = if (isChecked) 1.2.dp else 0.75.dp,
                            color = if (isChecked) zenithColors.accent else zenithColors.cardBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .animatedVerticalItem(
                                listState = downloadsListState,
                                itemKey = movie.path,
                                itemIndex = -1,
                                motionState = downloadsScrollMotion,
                                enabled = scrollAnimConfig.enabled,
                                style = scrollAnimConfig.style
                            )
                            .clickable(enabled = selectionMode) {
                                ZenithHaptics.tick(context)
                                selectedPaths = if (isChecked) selectedPaths - movie.path else selectedPaths + movie.path
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selectionMode) {
                                IconButton(
                                    onClick = {
                                        ZenithHaptics.tick(context)
                                        selectedPaths = if (isChecked) selectedPaths - movie.path else selectedPaths + movie.path
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isChecked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                        contentDescription = "Select",
                                        tint = if (isChecked) zenithColors.accent else zenithColors.textSecondary
                                    )
                                }
                            } else {
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFF2E9E44).copy(alpha = 0.14f),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Completed",
                                            tint = Color(0xFF34D399),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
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
                                Spacer(modifier = Modifier.height(3.dp))
                                val audioTint = if (zenithColors.isDark) Color(0xFF34D399) else Color(0xFF15803D)
                                val subTint = if (zenithColors.isDark) Color(0xFF60A5FA) else Color(0xFF1D4ED8)
                                val metaLine = buildAnnotatedString {
                                    append("${movie.sizeText} · ${if (movie.mediaType == "tv") "Series" else "Movie"}")
                                    if (movie.audioInfo.isNotBlank()) {
                                        append(" · ")
                                        withStyle(SpanStyle(color = audioTint, fontWeight = FontWeight.SemiBold)) {
                                            append(movie.audioInfo)
                                        }
                                    }
                                    if (movie.subtitlePath.isNotBlank()) {
                                        append(" · ")
                                        withStyle(SpanStyle(color = subTint, fontWeight = FontWeight.SemiBold)) {
                                            append("CC")
                                        }
                                    }
                                }
                                Text(
                                    text = metaLine,
                                    color = zenithColors.textSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (!selectionMode) {
                                // Play Button
                                IconButton(
                                    onClick = {
                                        ZenithHaptics.click(context)
                                        try {
                                            val offlineSubs = if (movie.subtitlePath.isNotBlank() && File(movie.subtitlePath).exists()) {
                                                listOf(
                                                    SubtitleItem(
                                                        url = movie.subtitlePath,
                                                        language = "und",
                                                        label = movie.subtitleLabel.ifBlank { "Offline Subtitle" },
                                                        source = SubtitleSource.LOCAL
                                                    )
                                                )
                                            } else emptyList()

                                            PlayerActivity.launch(
                                                context = context,
                                                tmdbId = 0,
                                                title = movie.name,
                                                isTv = movie.mediaType == "tv",
                                                selectedStream = StreamItem(
                                                    url = movie.path,
                                                    title = movie.name,
                                                    serverName = "Offline Download",
                                                    qualityBadge = "Local",
                                                    audioInfo = movie.audioInfo,
                                                    subtitles = offlineSubs,
                                                    isDirectFile = true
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
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = TablerIcons.PlayerPlay,
                                        contentDescription = "Play",
                                        tint = zenithColors.textPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                // Delete Button
                                IconButton(
                                    onClick = {
                                        ZenithHaptics.heavyClick(context)
                                        try {
                                            val f = File(movie.path)
                                            f.delete()
                                            DownloadMetadataManager.removeMetadataForFile(context, movie.path, f.nameWithoutExtension)
                                            refreshCompletedFiles()
                                        } catch (_: Exception) {}
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = TablerIcons.Trash,
                                        contentDescription = "Delete",
                                        tint = zenithColors.accent,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Empty State
            if (activeDownloads.isEmpty() && filteredCompletedFiles.isEmpty()) {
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
    val isDark = zenithColors.isDark
    var expanded by remember { mutableStateOf(false) }

    val statusColor = when {
        download.isWaitingForNetwork -> if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
        download.isPaused -> if (isDark) Color(0xFFFACC15) else Color(0xFFA16207)
        else -> if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    }
    val statusText = when {
        download.isWaitingForNetwork -> "Waiting Net"
        download.isPaused -> "Paused"
        else -> "Downloading"
    }
    val cardBorder = if (!download.isPaused && !download.isWaitingForNetwork) {
        zenithColors.accent.copy(alpha = if (isDark) 0.28f else 0.24f)
    } else {
        zenithColors.cardBorder
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = zenithColors.surface),
        border = BorderStroke(0.9.dp, cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
    ) {
        Column(modifier = Modifier.padding(horizontal = 15.dp, vertical = 13.dp)) {
            // Row 1: Title & clean inline Quality/Audio on Left; compact Status Pill + Chevron on Right
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp)
                ) {
                    Text(
                        text = download.movieTitle,
                        color = zenithColors.textPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    val audioTint = if (isDark) Color(0xFF34D399) else Color(0xFF047857)
                    val tagLine = buildAnnotatedString {
                        withStyle(SpanStyle(color = zenithColors.accent, fontWeight = FontWeight.Bold)) {
                            append(download.qualityLabel)
                        }
                        if (download.audioInfo.isNotBlank()) {
                            append(" · ")
                            withStyle(SpanStyle(color = audioTint, fontWeight = FontWeight.SemiBold)) {
                                append(download.audioInfo)
                            }
                        }
                        if (download.totalSegments > 16) {
                            append(" · Seg ${download.currentSegment}/${download.totalSegments}")
                        }
                    }
                    Text(
                        text = tagLine,
                        color = zenithColors.textSecondary,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = statusColor.copy(alpha = if (isDark) 0.14f else 0.12f),
                        border = BorderStroke(0.6.dp, statusColor.copy(alpha = 0.28f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = statusText,
                                color = statusColor,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Details",
                        tint = zenithColors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Row 2: Slim Progress Bar + Crisp Right-Aligned Percentage
            val progressFraction = (download.percent / 100f).coerceIn(0f, 1f)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LinearProgressIndicator(
                    progress = { progressFraction },
                    color = when {
                        download.isWaitingForNetwork -> Color(0xFFF59E0B)
                        download.isPaused -> Color(0xFFD99A00)
                        else -> zenithColors.accent
                    },
                    trackColor = zenithColors.divider,
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
                Text(
                    text = "${download.percent}%",
                    color = zenithColors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Row 3: Two-Line Live Metrics (Left) + Compact Pill Actions (Right)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp)
                ) {
                    val speedColor = if (isDark) Color(0xFF34D399) else Color(0xFF047857)
                    val threadsColor = if (isDark) Color(0xFF60A5FA) else Color(0xFF1D4ED8)
                    val primaryStat = buildAnnotatedString {
                        withStyle(SpanStyle(color = zenithColors.textPrimary, fontWeight = FontWeight.SemiBold)) {
                            append(download.formattedDownloaded)
                        }
                        append(" / ${download.formattedTotal}")
                        if (!download.isPaused && !download.isWaitingForNetwork && download.speedBytesPerSec > 0) {
                            append(" · ")
                            withStyle(SpanStyle(color = speedColor, fontWeight = FontWeight.SemiBold)) {
                                append(download.formattedSpeed)
                            }
                        }
                    }
                    Text(
                        text = primaryStat,
                        color = zenithColors.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(2.dp))
                    val secondaryStat = buildAnnotatedString {
                        when {
                            download.isWaitingForNetwork -> {
                                withStyle(SpanStyle(color = Color(0xFFFBBF24), fontWeight = FontWeight.Medium)) {
                                    append(download.waitingReason.ifBlank { "Waiting for network..." })
                                }
                            }
                            download.isPaused -> {
                                withStyle(SpanStyle(color = statusColor, fontWeight = FontWeight.Medium)) {
                                    append("Tap Resume to continue")
                                }
                            }
                            else -> {
                                if (download.connections > 1) {
                                    withStyle(SpanStyle(color = threadsColor, fontWeight = FontWeight.Medium)) {
                                        append("${download.connections} Threads")
                                    }
                                    if (download.formattedEta != "--" && download.speedBytesPerSec > 0) {
                                        append(" · ${download.formattedEta} left")
                                    }
                                } else if (download.formattedEta != "--" && download.speedBytesPerSec > 0) {
                                    append("${download.formattedEta} left")
                                } else {
                                    append("Connecting...")
                                }
                            }
                        }
                    }
                    Text(
                        text = secondaryStat,
                        color = zenithColors.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Compact inline controls on right
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = {
                            ZenithHaptics.click(context)
                            onTogglePause()
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = zenithColors.surfaceElevated,
                        border = BorderStroke(0.7.dp, zenithColors.cardBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (download.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = null,
                                tint = zenithColors.textPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (download.isPaused) "Resume" else "Pause",
                                color = zenithColors.textPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            ZenithHaptics.heavyClick(context)
                            onCancel()
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = zenithColors.accent.copy(alpha = 0.14f),
                        border = BorderStroke(0.7.dp, zenithColors.accent.copy(alpha = 0.28f)),
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Cancel",
                                tint = zenithColors.accent,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            // Expandable Drawer: Remaining size + bundled subtitle + error details
            AnimatedVisibility(visible = expanded) {
                val remainingBytes = (download.totalBytes - download.downloadedBytes).coerceAtLeast(0L)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(zenithColors.surfaceElevated)
                        .padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Downloaded: ${download.formattedDownloaded} · Remaining: ${DownloadItemState.formatBytes(remainingBytes)}",
                        color = zenithColors.textSecondary,
                        fontSize = 11.5.sp
                    )
                    if (download.subtitleLabel.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Subtitles,
                                contentDescription = null,
                                tint = Color(0xFF60A5FA),
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Bundled subtitle: ${download.subtitleLabel}",
                                color = Color(0xFF60A5FA),
                                fontSize = 11.5.sp
                            )
                        }
                    }
                    if (!download.error.isNullOrBlank()) {
                        Text(
                            text = "Error: ${download.error}",
                            color = zenithColors.accent,
                            fontSize = 11.5.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InternalStorageSummaryCard(stats: InternalStorageStats) {
    val zenithColors = ZenithTheme.colors
    val otherColor = Color(0xFF6366F1)
    val availColor = Color(0xFF10B981)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = zenithColors.surface),
        border = BorderStroke(0.9.dp, zenithColors.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Row 1: Storage Title + Usage % Pill | Available / Total
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(otherColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Storage,
                            contentDescription = "Internal Storage",
                            tint = otherColor,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = "Internal Storage",
                        color = zenithColors.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = zenithColors.surfaceElevated,
                        border = BorderStroke(1.dp, zenithColors.cardBorder)
                    ) {
                        Text(
                            text = "${stats.usedPercent}%",
                            color = zenithColors.textSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = availColor, fontWeight = FontWeight.Bold)) {
                            append("${InternalStorageHelper.formatSiStorageBytes(stats.availableBytes)} free")
                        }
                        withStyle(SpanStyle(color = zenithColors.textMuted, fontWeight = FontWeight.Medium)) {
                            append(" / ${InternalStorageHelper.formatSiStorageBytes(stats.totalBytes)}")
                        }
                    },
                    fontSize = 11.5.sp
                )
            }

            // Row 2: Segmented Capacity Bar (Apps/OS + Zenith Downloads + Free Space)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(zenithColors.surfaceElevated)
            ) {
                if (stats.totalBytes > 0L) {
                    val totalF = stats.totalBytes.toFloat()
                    if (stats.otherConsumedBytes > 0L) {
                        Box(
                            modifier = Modifier
                                .weight((stats.otherConsumedBytes.toFloat() / totalF).coerceAtLeast(0.015f))
                                .fillMaxHeight()
                                .background(otherColor)
                        )
                    }
                    if (stats.zenithDownloadsBytes > 0L) {
                        Box(
                            modifier = Modifier
                                .weight((stats.zenithDownloadsBytes.toFloat() / totalF).coerceAtLeast(0.015f))
                                .fillMaxHeight()
                                .background(zenithColors.accent)
                        )
                    }
                    if (stats.availableBytes > 0L) {
                        Spacer(
                            modifier = Modifier
                                .weight((stats.availableBytes.toFloat() / totalF).coerceAtLeast(0.015f))
                                .fillMaxHeight()
                        )
                    }
                }
            }

            // Row 3: Clear Consumed / Zenith / Available Legend
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StorageLegendItem(
                        dotColor = otherColor,
                        label = "Consumed ${InternalStorageHelper.formatSiStorageBytes(stats.consumedBytes)}",
                        textColor = zenithColors.textSecondary
                    )
                    if (stats.zenithDownloadsBytes > 0L) {
                        StorageLegendItem(
                            dotColor = zenithColors.accent,
                            label = "Zenith ${InternalStorageHelper.formatSiStorageBytes(stats.zenithDownloadsBytes)}",
                            textColor = zenithColors.textSecondary
                        )
                    }
                }
                StorageLegendItem(
                    dotColor = availColor,
                    label = "Avail ${InternalStorageHelper.formatSiStorageBytes(stats.availableBytes)}",
                    textColor = zenithColors.textSecondary
                )
            }
        }
    }
}

@Composable
private fun StorageLegendItem(
    dotColor: Color,
    label: String,
    textColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
