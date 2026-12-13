package com.oam.zenithmovies.ui.screens.settings

import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Update

import android.accounts.AccountManager
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import com.oam.zenithmovies.ui.common.ZenithToastManager
import com.oam.zenithmovies.ui.common.LiquidGlassModalOverlay
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.oam.zenithmovies.data.repository.CatalogProviderInfo
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Wifi
import com.oam.zenithmovies.core.haptics.HapticDuration
import com.oam.zenithmovies.core.haptics.HapticLevel
import com.oam.zenithmovies.core.haptics.HapticPreferencesManager
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import com.oam.zenithmovies.data.repository.ContentRegion
import com.oam.zenithmovies.data.repository.ContentRegionManager
import com.oam.zenithmovies.data.repository.FeedCacheManager
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oam.zenithmovies.R
import com.oam.zenithmovies.data.repository.DriveBackupItem
import com.oam.zenithmovies.data.repository.GoogleAccountInfo
import com.oam.zenithmovies.data.repository.GoogleDriveBackupManager
import com.oam.zenithmovies.data.repository.UserDataSyncManager
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    val otaManager = remember(context) { com.oam.zenithmovies.data.update.OtaUpdateManager.getInstance(context) }
    val remoteConfigManager = remember(context) { com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager.getInstance(context) }
    val otaUiState by otaManager.uiState.collectAsState()
    val autoUpdateCheckEnabled by otaManager.autoCheckEnabled.collectAsState()
    val remoteConfig by remoteConfigManager.config.collectAsState()
    val syncManager = remember { UserDataSyncManager.getInstance(context) }
    val googleDriveManager = remember { GoogleDriveBackupManager.getInstance(context) }
    val selectedGoogleAccount by googleDriveManager.selectedAccount.collectAsState()
    val hapticManager = remember { HapticPreferencesManager.getInstance(context) }
    val hapticConfig by hapticManager.configFlow.collectAsState()

    var showGoogleBackupDialog by remember { mutableStateOf(false) }
    var showGoogleRestoreDialog by remember { mutableStateOf(false) }
    var showRestartDialog by remember { mutableStateOf(false) }

    var selectedQuality by remember { mutableStateOf("Auto (Adaptive)") }
    var selectedSubtitleLang by remember { mutableStateOf("English") }
    var downloadWifiOnly by remember { mutableStateOf(true) }

    var showDnsDialog by remember { mutableStateOf(false) }
    var activeDnsProvider by remember { mutableStateOf(com.oam.zenithmovies.core.network.AntiCensorshipDns.activeProvider) }
    val serverPrefMgr = remember(context) { com.oam.zenithmovies.data.repository.PlaybackServerPreferenceManager.getInstance(context) }
    var parallelStreamingEnabled by remember { mutableStateOf(serverPrefMgr.isParallelStreamingEnabled()) }

    var showRegionDialog by remember { mutableStateOf(false) }
    var showCatalogProviderDialog by remember { mutableStateOf(false) }
    var showExcludedQualitiesDialog by remember { mutableStateOf(false) }
    var showProviderPrefsDialog by remember { mutableStateOf(false) }
    val excludedQualities by serverPrefMgr.excludedQualitiesFlow.collectAsState()
    val disabledProviders by serverPrefMgr.disabledProvidersFlow.collectAsState()
    val providerOrder by serverPrefMgr.providerOrderFlow.collectAsState()
    val selectedContentRegion by ContentRegionManager.selectedRegionFlow.collectAsState()
    val detectedCountryIso by ContentRegionManager.detectedCountryIsoFlow.collectAsState()
    val catalogProviders by CatalogProviderManager.providersFlow.collectAsState()
    val selectedCatalogProviderId by CatalogProviderManager.selectedProviderIdFlow.collectAsState()
    val isSingleProviderMode = selectedCatalogProviderId != CatalogProviderManager.ALL_DEFAULT
    LaunchedEffect(isSingleProviderMode) {
        if (isSingleProviderMode) {
            showRegionDialog = false
            showProviderPrefsDialog = false
        }
    }

    // Storage Access Framework launchers for backup export and import
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            val success = context.contentResolver.openOutputStream(uri)?.use { out ->
                syncManager.exportToUri(out)
            } ?: false
            if (success) {
                ZenithToastManager.show(context, "Backup exported successfully!")
            } else {
                ZenithToastManager.show(context, "Backup export failed")
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val success = context.contentResolver.openInputStream(uri)?.use { inp ->
                syncManager.importFromUri(inp)
            } ?: false
            if (success) {
                ZenithToastManager.show(context, "Backup imported! Watch history & server preferences restored.")
                showRestartDialog = true
            } else {
                ZenithToastManager.show(context, "Import failed: File format invalid")
            }
        }
    }

    val settingsBackdrop = rememberLayerBackdrop()
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(settingsBackdrop)
                .background(Color.Black)
                .statusBarsPadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
        ) {
        item {
            Text(
                text = "Settings",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 16.dp)
            )
        }

        // Section: Google Drive Cloud Backup & Persistent User Data
        item {
            SettingsCategoryHeader(title = "Google Drive & Cloud Backup")

            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF14141A)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    // Sync Key Row with copy button
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Zenith Sync ID", syncManager.deviceSyncId))
                                ZenithToastManager.show(context, "Sync ID copied to clipboard!")
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.VpnKey,
                            contentDescription = null,
                            tint = Color(0xFFE50914),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Device Sync ID",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${syncManager.deviceSyncId} (Tap to copy)",
                                color = Color(0xFFE50914),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy",
                            tint = Color(0xFF888888),
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    // Sync to Cloud Now (Google Drive Integration)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showGoogleBackupDialog = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_google_drive),
                            contentDescription = "Google Drive",
                            tint = Color.Unspecified,
                            modifier = Modifier.size(24.dp)
                        )

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sync Data to Cloud Now",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            val subtitle = if (selectedGoogleAccount != null) {
                                "Google Drive: ${selectedGoogleAccount!!.email} • Tap to back up"
                            } else {
                                "Back up watch history & preferences securely to Google Drive"
                            }
                            Text(
                                text = subtitle,
                                color = if (selectedGoogleAccount != null) Color(0xFF4285F4) else Color(0xFF888888),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = Color(0xFF666666),
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    // Restore from Cloud (Google Drive)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showGoogleRestoreDialog = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudDownload,
                            contentDescription = null,
                            tint = Color(0xFF4285F4),
                            modifier = Modifier.size(24.dp)
                        )

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Restore Data from Cloud",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Restore watch progress & server preferences from Google Drive",
                                color = Color(0xFF888888),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = Color(0xFF666666),
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    // Export Backup File (SAF)
                    SettingsClickableRow(
                        icon = Icons.Default.SaveAlt,
                        title = "Export Backup File (JSON)",
                        subtitle = "Save a persistent backup file anywhere on your device",
                        onClick = {
                            val defaultName = "zenith_backup_${syncManager.deviceSyncId}.json"
                            exportLauncher.launch(defaultName)
                        }
                    )

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    // Import Backup File (SAF)
                    SettingsClickableRow(
                        icon = Icons.Default.FileUpload,
                        title = "Import Backup File (JSON)",
                        subtitle = "Restore watch progress from a previously exported backup file",
                        onClick = {
                            importLauncher.launch(arrayOf("application/json"))
                        }
                    )

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    // Persistent Storage Status
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderShared,
                            contentDescription = null,
                            tint = Color(0xFF00C853),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Persistent Storage Mirror",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Active • Mirrors to /Documents & /Download/ZenithMovies",
                                color = Color(0xFF00C853),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }

        // Section: Haptics & Vibration
        item {
            SettingsCategoryHeader(title = "Haptics & Vibration")

            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF14141A)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    SettingsSwitchRow(
                        icon = Icons.Default.Vibration,
                        title = "Haptic Feedback",
                        subtitle = if (hapticConfig.isEnabled) "Tactile response active across buttons, gestures & player" else "Vibrations disabled throughout the app",
                        checked = hapticConfig.isEnabled,
                        onCheckedChange = { enabled ->
                            hapticManager.setEnabled(enabled)
                            if (enabled) {
                                ZenithHaptics.testPulse(context, hapticConfig.level, hapticConfig.duration)
                            }
                        }
                    )

                    if (hapticConfig.isEnabled) {
                        HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                        // Haptic Level / Strength Selector
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Tune,
                                        contentDescription = null,
                                        tint = Color(0xFFB0B0B0),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "Vibration Strength",
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                Text(
                                    text = hapticConfig.level.displayName,
                                    color = Color(0xFFE50914),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                HapticLevel.values().forEach { level ->
                                    val isSelected = hapticConfig.level == level
                                    Surface(
                                        onClick = {
                                            hapticManager.setLevel(level)
                                            ZenithHaptics.testPulse(context, level, hapticConfig.duration)
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isSelected) Color(0xFFE50914) else Color(0xFF20202A),
                                        border = if (isSelected) null else BorderStroke(1.dp, Color(0xFF323242)),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 9.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = level.displayName,
                                                color = if (isSelected) Color.White else Color(0xFFAAAAAA),
                                                fontSize = 12.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                        // Haptic Duration Selector
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Schedule,
                                        contentDescription = null,
                                        tint = Color(0xFFB0B0B0),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "Vibration Duration",
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                Text(
                                    text = hapticConfig.duration.displayName,
                                    color = Color(0xFFE50914),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                HapticDuration.values().forEach { dur ->
                                    val isSelected = hapticConfig.duration == dur
                                    Surface(
                                        onClick = {
                                            hapticManager.setDuration(dur)
                                            ZenithHaptics.testPulse(context, hapticConfig.level, dur)
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isSelected) Color(0xFFE50914) else Color(0xFF20202A),
                                        border = if (isSelected) null else BorderStroke(1.dp, Color(0xFF323242)),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 9.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = dur.displayName,
                                                color = if (isSelected) Color.White else Color(0xFFAAAAAA),
                                                fontSize = 12.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                        // Granular Toggles
                        SettingsSwitchRow(
                            icon = Icons.Default.TouchApp,
                            title = "Navigation & Button Haptics",
                            subtitle = "Feel subtle ticks when switching tabs, chips, or pressing buttons",
                            checked = hapticConfig.navigationHaptics,
                            onCheckedChange = {
                                hapticManager.setNavigationHaptics(it)
                                if (it) ZenithHaptics.tick(context)
                            }
                        )

                        HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                        SettingsSwitchRow(
                            icon = Icons.Default.PlayArrow,
                            title = "Player & Gesture Haptics",
                            subtitle = "Tactile feedback for 10s seek, play/pause and swipe limits",
                            checked = hapticConfig.playerHaptics,
                            onCheckedChange = {
                                hapticManager.setPlayerHaptics(it)
                                if (it) ZenithHaptics.click(context)
                            }
                        )

                        HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                        // Test Haptic Button
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    ZenithHaptics.testPulse(context, hapticConfig.level, hapticConfig.duration)
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Vibration,
                                contentDescription = null,
                                tint = Color(0xFFE50914),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Test Haptic Pulse",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Tap to feel",
                                color = Color(0xFF888888),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }

        // Section: Streaming & Playback
        item {
            SettingsCategoryHeader(title = "Streaming & Playback")

            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF14141A)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    SettingsClickableRow(
                        icon = Icons.Default.HighQuality,
                        title = "Default Video Quality",
                        subtitle = selectedQuality,
                        onClick = {
                            ZenithHaptics.tick(context)
                            selectedQuality = when (selectedQuality) {
                                "Auto (Adaptive)" -> "1080p Full HD"
                                "1080p Full HD" -> "720p HD"
                                "720p HD" -> "480p SD"
                                else -> "Auto (Adaptive)"
                            }
                        }
                    )

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    SettingsClickableRow(
                        icon = Icons.Default.Subtitles,
                        title = "Preferred Subtitle Language",
                        subtitle = selectedSubtitleLang,
                        onClick = {
                            ZenithHaptics.tick(context)
                            selectedSubtitleLang = when (selectedSubtitleLang) {
                                "English" -> "Hindi"
                                "Hindi" -> "Spanish"
                                "Spanish" -> "French"
                                else -> "English"
                            }
                        }
                    )

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    val selectedCatalogName = if (!isSingleProviderMode) {
                        "All Providers (Default · Unified TMDB catalog)"
                    } else {
                        "${CatalogProviderManager.getProviderInfo(selectedCatalogProviderId)?.displayName ?: selectedCatalogProviderId} only"
                    }
                    SettingsClickableRow(
                        icon = Icons.Default.Apps,
                        title = "Content Provider",
                        subtitle = selectedCatalogName,
                        onClick = {
                            ZenithHaptics.tick(context)
                            showCatalogProviderDialog = true
                        }
                    )

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    SettingsClickableRow(
                        icon = Icons.Default.Public,
                        title = "Content Region",
                        subtitle = if (isSingleProviderMode) {
                            "Disabled in single-provider mode (only active in All Providers Default)"
                        } else {
                            when (selectedContentRegion) {
                                ContentRegion.AUTO -> "Auto · Detected: $detectedCountryIso (70% Regional / 30% Global)"
                                ContentRegion.GLOBAL -> "Global (Worldwide TMDB catalog)"
                                else -> "${selectedContentRegion.displayName} (70% Regional / 30% Global)"
                            }
                        },
                        enabled = !isSingleProviderMode,
                        onClick = {
                            ZenithHaptics.tick(context)
                            showRegionDialog = true
                        }
                    )

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    val excludedSummary = if (excludedQualities.isEmpty()) {
                        "None (All resolutions shown)"
                    } else {
                        "Hidden: ${excludedQualities.sorted().joinToString(", ")}"
                    }
                    SettingsClickableRow(
                        icon = Icons.Default.FilterAlt,
                        title = "Hide Bad Qualities",
                        subtitle = excludedSummary,
                        onClick = {
                            ZenithHaptics.tick(context)
                            showExcludedQualitiesDialog = true
                        }
                    )

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    val enabledProviderNames = com.oam.zenithmovies.data.repository.StreamPreferencePolicy
                        .effectiveEnabledProviders(providerOrder, disabledProviders)
                        .take(3)
                        .mapNotNull { id ->
                            com.oam.zenithmovies.data.repository.StreamPreferencePolicy.ALL_PROVIDERS
                                .firstOrNull { it.id == id }?.displayName?.substringBefore(" &")
                        }
                    val providerSummary = if (isSingleProviderMode) {
                        "Locked to ${CatalogProviderManager.getProviderInfo(selectedCatalogProviderId)?.displayName ?: selectedCatalogProviderId}"
                    } else if (disabledProviders.isEmpty() && providerOrder == com.oam.zenithmovies.data.repository.StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER) {
                        "Auto priority: ${enabledProviderNames.joinToString(" → ")}"
                    } else {
                        "Priority: ${enabledProviderNames.joinToString(" → ")} (${disabledProviders.size} hidden)"
                    }
                    SettingsClickableRow(
                        icon = Icons.Default.Tune,
                        title = "Stream Providers & Priority",
                        subtitle = providerSummary,
                        enabled = !isSingleProviderMode,
                        onClick = {
                            ZenithHaptics.tick(context)
                            showProviderPrefsDialog = true
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }

        // Section: Network & Anti-Censorship
        item {
            SettingsCategoryHeader(title = "Network & Anti-Censorship")

            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF14141A)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    SettingsClickableRow(
                        icon = Icons.Default.Dns,
                        title = "DNS over HTTPS (DoH)",
                        subtitle = activeDnsProvider.displayName,
                        onClick = {
                            ZenithHaptics.tick(context)
                            showDnsDialog = true
                        }
                    )

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    SettingsSwitchRow(
                        icon = Icons.Default.Speed,
                        title = "Faster Playback on Slow Servers",
                        subtitle = "Uses up to 4 parallel HTTP Range connections when single-connection speed drops below 1.5 MB/s",
                        checked = parallelStreamingEnabled,
                        onCheckedChange = { enabled ->
                            ZenithHaptics.click(context)
                            parallelStreamingEnabled = enabled
                            serverPrefMgr.setParallelStreamingEnabled(enabled)
                        }
                    )

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    SettingsSwitchRow(
                        icon = Icons.Default.Security,
                        title = "Automated Cloudflare / WAF Solver",
                        subtitle = "Bypasses anti-bot challenges and 403 blocks during stream extraction",
                        checked = true,
                        onCheckedChange = {
                            ZenithHaptics.click(context)
                            ZenithToastManager.show(context, "Cloudflare WAF solver is active")
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }

        // Section: Downloads & Data
        item {
            SettingsCategoryHeader(title = "Downloads & Storage")

            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF14141A)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    SettingsSwitchRow(
                        icon = Icons.Default.Wifi,
                        title = "Download on Wi-Fi Only",
                        subtitle = "Saves mobile data when downloading large movie files",
                        checked = downloadWifiOnly,
                        onCheckedChange = {
                            ZenithHaptics.click(context)
                            downloadWifiOnly = it
                        }
                    )

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    SettingsClickableRow(
                        icon = Icons.Default.CleaningServices,
                        title = "Clear Cache & Temporary Files",
                        subtitle = "Frees up space without deleting downloaded movies",
                        onClick = {
                            ZenithHaptics.heavyClick(context)
                            try {
                                context.cacheDir.deleteRecursively()
                                ZenithHaptics.success(context)
                                ZenithToastManager.show(context, "Cache cleared successfully")
                            } catch (e: Exception) {
                                ZenithToastManager.show(context, "Cache cleared")
                            }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }

        // Section: OTA Updates & Remote Configuration
        item {
            SettingsCategoryHeader(title = "App Updates & Remote Config")

            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF14141A)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val lastCheckMs = otaManager.getLastCheckedAtMs()
                    val lastCheckText = remember(lastCheckMs, otaUiState) {
                        if (lastCheckMs <= 0L) "Never checked"
                        else java.text.DateFormat.getDateTimeInstance(
                            java.text.DateFormat.SHORT,
                            java.text.DateFormat.SHORT
                        ).format(java.util.Date(lastCheckMs))
                    }
                    val updateSubtitle = when (val state = otaUiState) {
                        is com.oam.zenithmovies.data.update.OtaUiState.Checking -> "Checking for updates..."
                        is com.oam.zenithmovies.data.update.OtaUiState.Downloading -> "Downloading v${state.manifest.versionName}..."
                        is com.oam.zenithmovies.data.update.OtaUiState.Verifying -> "Verifying APK integrity..."
                        is com.oam.zenithmovies.data.update.OtaUiState.ReadyToInstall -> "Verified v${state.manifest.versionName} ready to install"
                        is com.oam.zenithmovies.data.update.OtaUiState.Available -> "Update v${state.manifest.versionName} available"
                        else -> "Current: v${com.oam.zenithmovies.BuildConfig.VERSION_NAME} (Build ${com.oam.zenithmovies.BuildConfig.VERSION_CODE}) • $lastCheckText"
                    }

                    SettingsClickableRow(
                        icon = Icons.Default.SystemUpdate,
                        title = "Check for Updates",
                        subtitle = updateSubtitle,
                        onClick = {
                            ZenithHaptics.click(context)
                            coroutineScope.launch {
                                val res = otaManager.checkForUpdates(
                                    force = true,
                                    silent = true,
                                    allowCachedFallbackOnError = false
                                )
                                when (res) {
                                    is com.oam.zenithmovies.data.update.ManifestValidationResult.UpToDate -> {
                                        ZenithToastManager.show(context, "No update available")
                                    }
                                    is com.oam.zenithmovies.data.update.ManifestValidationResult.UpdateAvailable -> Unit
                                    is com.oam.zenithmovies.data.update.ManifestValidationResult.Invalid, null -> {
                                        ZenithToastManager.show(context, "Check for update failed")
                                    }
                                }
                            }
                        }
                    )

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    SettingsSwitchRow(
                        icon = Icons.Default.Update,
                        title = "Automatic Update Checks",
                        subtitle = "Check GitHub Releases on launch and periodically in background",
                        checked = autoUpdateCheckEnabled,
                        onCheckedChange = { enabled ->
                            ZenithHaptics.tick(context)
                            otaManager.setAutoCheckEnabled(enabled)
                        }
                    )

                    HorizontalDivider(color = Color(0xFF22222E), thickness = 0.8.dp)

                    SettingsClickableRow(
                        icon = Icons.Default.Sync,
                        title = "Sync Remote Configuration",
                        subtitle = "Config v${remoteConfig.configVersion} • Sections, promo banners & accent theme",
                        onClick = {
                            ZenithHaptics.click(context)
                            coroutineScope.launch {
                                val prevSync = remoteConfigManager.getLastSyncedAtMs()
                                val cfg = remoteConfigManager.fetchAndApply(force = true)
                                val newSync = remoteConfigManager.getLastSyncedAtMs()
                                val msg = if (newSync > prevSync) {
                                    "Applied remote config v${cfg.configVersion}"
                                } else {
                                    "Could not refresh remote config (using cached defaults)"
                                }
                                ZenithToastManager.show(context, msg)
                            }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }

        // Section: App Information
        item {
            SettingsCategoryHeader(title = "About & Architecture")

            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF14141A)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = Color(0xFFE50914),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Zenith Movies v${com.oam.zenithmovies.BuildConfig.VERSION_NAME} (Build ${com.oam.zenithmovies.BuildConfig.VERSION_CODE})",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Engine: 4-Layer Hybrid Streaming Engine (Jetpack Media3 ExoPlayer + Multi-Provider Stream Harvester + PiP System Controller + Google Drive Cloud Sync)",
                        color = Color(0xFFA0A0A0),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = "Build: Production-grade Android 16 compatible",
                        color = Color(0xFF707070),
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(floatingBottomBarClearance()))
        }
    }

    // Google Drive Cloud Backup Dialog
    if (showGoogleBackupDialog) {
        GoogleDriveBackupDialog(
            googleDriveManager = googleDriveManager,
            backdrop = settingsBackdrop,
            onDismiss = { showGoogleBackupDialog = false }
        )
    }

    // Google Drive Cloud Restore Dialog
    if (showGoogleRestoreDialog) {
        GoogleDriveRestoreDialog(
            googleDriveManager = googleDriveManager,
            backdrop = settingsBackdrop,
            onDismiss = { showGoogleRestoreDialog = false },
            onRestoreSuccess = {
                showGoogleRestoreDialog = false
                showRestartDialog = true
            }
        )
    }

    // Restart App Confirmation Dialog
    if (showRestartDialog) {
        RestartAppDialog(
            backdrop = settingsBackdrop,
            onDismiss = { showRestartDialog = false },
            onRestartConfirmed = {
                GoogleDriveBackupManager.restartApp(context)
            }
        )
    }

    // DNS over HTTPS Selection Dialog
    if (showDnsDialog) {
        DnsSelectionDialog(
            currentProvider = activeDnsProvider,
            backdrop = settingsBackdrop,
            onSelect = { provider ->
                com.oam.zenithmovies.core.network.AntiCensorshipDns.saveDnsProvider(context, provider)
                activeDnsProvider = provider
                showDnsDialog = false
                ZenithToastManager.show(context, "Switched DNS to ${provider.displayName}")
            },
            onDismiss = { showDnsDialog = false }
        )
    }

    if (showExcludedQualitiesDialog) {
        ExcludedQualitiesDialog(
            excludedQualities = excludedQualities,
            backdrop = settingsBackdrop,
            onToggleQuality = { tag ->
                ZenithHaptics.click(context)
                serverPrefMgr.toggleExcludedQuality(tag)
                com.oam.zenithmovies.data.provider.StreamCacheManager.clear()
            },
            onClearAll = {
                ZenithHaptics.click(context)
                serverPrefMgr.setExcludedQualities(emptySet())
                com.oam.zenithmovies.data.provider.StreamCacheManager.clear()
            },
            onDismiss = { showExcludedQualitiesDialog = false }
        )
    }

    if (showProviderPrefsDialog) {
        StreamProvidersPreferenceDialog(
            providerOrder = providerOrder,
            disabledProviders = disabledProviders,
            backdrop = settingsBackdrop,
            onToggleProvider = { id, enabled ->
                ZenithHaptics.click(context)
                val accepted = serverPrefMgr.setProviderEnabled(id, enabled)
                if (!accepted) {
                    ZenithToastManager.show(context, "At least one stream provider must remain enabled.")
                } else {
                    com.oam.zenithmovies.data.provider.StreamCacheManager.clear()
                }
            },
            onMoveProvider = { from, to ->
                ZenithHaptics.tick(context)
                serverPrefMgr.moveProvider(from, to)
                com.oam.zenithmovies.data.provider.StreamCacheManager.clear()
            },
            onReset = {
                ZenithHaptics.click(context)
                serverPrefMgr.resetProviderPreferences()
                com.oam.zenithmovies.data.provider.StreamCacheManager.clear()
            },
            onDismiss = { showProviderPrefsDialog = false }
        )
    }

    if (showRegionDialog && !isSingleProviderMode) {
        ContentRegionSelectionDialog(
            currentRegion = selectedContentRegion,
            detectedCountryIso = detectedCountryIso,
            backdrop = settingsBackdrop,
            onSelect = { region ->
                FeedCacheManager.clearRegionCatalogCaches()
                ContentRegionManager.setSelectedRegion(context, region)
                showRegionDialog = false
                ZenithToastManager.show(context, "Content region switched to ${region.displayName}")
            },
            onDismiss = { showRegionDialog = false }
        )
    }

    if (showCatalogProviderDialog) {
        CatalogProviderSelectionDialog(
            providers = catalogProviders,
            selectedProviderId = selectedCatalogProviderId,
            backdrop = settingsBackdrop,
            onSelect = { providerId ->
                CatalogProviderManager.selectProvider(providerId)
                com.oam.zenithmovies.data.provider.StreamCacheManager.clear()
                showCatalogProviderDialog = false
                val label = if (providerId == CatalogProviderManager.ALL_DEFAULT) {
                    "All Providers (Default)"
                } else {
                    CatalogProviderManager.getProviderInfo(providerId)?.displayName ?: providerId
                }
                ZenithToastManager.show(context, "Catalog switched to $label")
            },
            onDismiss = { showCatalogProviderDialog = false }
        )
    }
    }
}

@Composable
private fun SettingsGlassModal(
    backdrop: LayerBackdrop?,
    onDismiss: () -> Unit,
    widthFraction: Float = 0.92f,
    cardModifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        shape = RoundedCornerShape(22.dp),
        overlayPadding = PaddingValues(start = 16.dp, top = 36.dp, end = 16.dp, bottom = 92.dp),
        blurRadius = 24.dp,
        refractionHeight = 14.dp,
        refractionAmount = 28.dp,
        surfaceTint = Color(0xFF13141E).copy(alpha = 0.56f),
        fallbackTint = Color(0xEE141520),
        highlightAlpha = 0.70f,
        shadowRadius = 28.dp,
        shadowAlpha = 0.64f,
        cardModifier = Modifier
            .fillMaxWidth(widthFraction)
            .then(cardModifier)
    ) {
        content()
    }
}

@Composable
private fun CatalogProviderSelectionDialog(
    providers: List<CatalogProviderInfo>,
    selectedProviderId: String,
    backdrop: LayerBackdrop? = null,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var filterText by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("all") }
    val categories = remember {
        listOf(
            "all" to "All",
            "global" to "Global",
            "india" to "India",
            "english" to "English",
            "anime" to "Anime"
        )
    }
    val filteredProviders = remember(providers, filterText, selectedCategory) {
        val q = filterText.trim().lowercase()
        providers.filter { p ->
            val catOk = selectedCategory == "all" || p.category.equals(selectedCategory, ignoreCase = true)
            val queryOk = q.isBlank() ||
                p.displayName.lowercase().contains(q) ||
                p.value.lowercase().contains(q)
            catOk && queryOk
        }
    }

    SettingsGlassModal(
        backdrop = backdrop,
        onDismiss = onDismiss,
        widthFraction = 0.92f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(Color(0xFFE50914).copy(alpha = 0.15f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Apps,
                            contentDescription = null,
                            tint = Color(0xFFE50914),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Content Provider",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Choose All Providers (Default) for Zenith's unified catalog, or pick any provider to browse and play strictly from that provider.",
                    color = Color(0xFFA0A0B0),
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = filterText,
                    onValueChange = { filterText = it },
                    placeholder = { Text("Search ${providers.size} providers...", color = Color(0xFF7D7D8E), fontSize = 13.sp) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = Color(0xFF9C9CAD),
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFFE50914),
                        unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                        focusedContainerColor = Color.White.copy(alpha = 0.06f),
                        unfocusedContainerColor = Color.White.copy(alpha = 0.05f)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(categories) { (key, label) ->
                        val active = selectedCategory == key
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) Color(0xFFE50914) else Color.White.copy(alpha = 0.07f),
                            border = BorderStroke(
                                1.dp,
                                if (active) Color(0xFFE50914) else Color.White.copy(alpha = 0.14f)
                            ),
                            modifier = Modifier.clickable { selectedCategory = key }
                        ) {
                            Text(
                                text = label,
                                color = if (active) Color.White else Color(0xFFC8C8D4),
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                ) {
                    if (filterText.isBlank() && selectedCategory == "all") {
                        item(key = CatalogProviderManager.ALL_DEFAULT) {
                            val isSelected = selectedProviderId == CatalogProviderManager.ALL_DEFAULT
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) Color(0xFFE50914).copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) Color(0xFFE50914) else Color.White.copy(alpha = 0.12f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(CatalogProviderManager.ALL_DEFAULT) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .background(Color(0xFFE50914).copy(alpha = 0.2f), RoundedCornerShape(8.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Public,
                                            contentDescription = null,
                                            tint = Color(0xFFE50914),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "All Providers (Default)",
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Zenith unified TMDB catalog across all sources",
                                            color = Color(0xFF9C9CAD),
                                            fontSize = 11.sp
                                        )
                                    }
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = Color(0xFFE50914),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    items(filteredProviders, key = { it.value }) { provider ->
                        val isSelected = selectedProviderId == provider.value
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) Color(0xFFE50914).copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) Color(0xFFE50914) else Color.White.copy(alpha = 0.11f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(provider.value) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF242430)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (provider.iconUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = provider.iconUrl,
                                            contentDescription = provider.displayName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Text(
                                            text = provider.displayName.take(2).uppercase(),
                                            color = Color(0xFFD0D0DC),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = provider.displayName,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    val metaLine = buildString {
                                        append(provider.category.uppercase())
                                        if (provider.version.isNotBlank()) {
                                            append(" · v")
                                            append(provider.version)
                                        }
                                    }
                                    Text(
                                        text = metaLine,
                                        color = Color(0xFF8E8E9E),
                                        fontSize = 11.sp
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = Color(0xFFE50914),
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

/**
 * Content Region Picker Dialog for smart 70% Regional / 30% Global catalog personalization.
 */
@Composable
private fun ContentRegionSelectionDialog(
    currentRegion: ContentRegion,
    detectedCountryIso: String,
    backdrop: LayerBackdrop? = null,
    onSelect: (ContentRegion) -> Unit,
    onDismiss: () -> Unit
) {
    SettingsGlassModal(
        backdrop = backdrop,
        onDismiss = onDismiss,
        widthFraction = 0.90f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(Color(0xFFE50914).copy(alpha = 0.15f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = null,
                            tint = Color(0xFFE50914),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Text(
                        text = "Content Region",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Prioritize local movies and series (70% regional + 30% global hits). Currently detected country: $detectedCountryIso.",
                    color = Color(0xFFA0A0B0),
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                ) {
                    items(ContentRegion.entries) { region ->
                        val isSelected = region == currentRegion
                        val subtitle = if (region == ContentRegion.AUTO) {
                            "Auto-detected: $detectedCountryIso · 70% regional / 30% global"
                        } else {
                            region.description
                        }
                        Surface(
                            onClick = { onSelect(region) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.06f),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) Color.White.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.10f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = region.displayName,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                    )
                                    Text(
                                        text = subtitle,
                                        color = Color(0xFF888898),
                                        fontSize = 11.sp
                                    )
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

/**
 * DNS over HTTPS Provider Picker Dialog.
 */
@Composable
private fun DnsSelectionDialog(
    currentProvider: com.oam.zenithmovies.core.network.AntiCensorshipDns.DnsProvider,
    backdrop: LayerBackdrop? = null,
    onSelect: (com.oam.zenithmovies.core.network.AntiCensorshipDns.DnsProvider) -> Unit,
    onDismiss: () -> Unit
) {
    SettingsGlassModal(
        backdrop = backdrop,
        onDismiss = onDismiss,
        widthFraction = 0.90f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(Color(0xFFE50914).copy(alpha = 0.15f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Dns,
                            contentDescription = null,
                            tint = Color(0xFFE50914),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Text(
                        text = "DNS over HTTPS (DoH)",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Select a secure, encrypted DNS resolver to prevent ISP censorship, DNS hijacking, and tracking.",
                    color = Color(0xFFA0A0B0),
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )

                Spacer(modifier = Modifier.height(16.dp))

                com.oam.zenithmovies.core.network.AntiCensorshipDns.DnsProvider.entries.forEach { provider ->
                    val isSelected = provider == currentProvider
                    Surface(
                        onClick = { onSelect(provider) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.06f),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (isSelected) Color.White.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.10f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = provider.displayName,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                )
                                Text(
                                    text = provider.description,
                                    color = Color(0xFF888898),
                                    fontSize = 11.sp
                                )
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

/**
 * Modern Google Drive Cloud Backup Dialog.
 * Allows adding Google accounts, displaying the active account,
 * adding another account, and creating a backup to Google Drive.
 */
@Composable
fun GoogleDriveBackupDialog(
    googleDriveManager: GoogleDriveBackupManager,
    backdrop: LayerBackdrop? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val connectedAccounts by googleDriveManager.connectedAccounts.collectAsState()
    val selectedAccount by googleDriveManager.selectedAccount.collectAsState()

    var isBackingUp by remember { mutableStateOf(false) }
    var backupResultItem by remember { mutableStateOf<DriveBackupItem?>(null) }
    var showManualInputDialog by remember { mutableStateOf(false) }

    // Account selector launcher for system Google Account chooser
    val accountPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val accountName = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
            if (!accountName.isNullOrBlank()) {
                googleDriveManager.addOrSelectAccount(accountName)
                ZenithToastManager.show(context, "Connected: $accountName")
            }
        }
    }

    fun launchAccountChooser() {
        try {
            val intent = GoogleDriveBackupManager.createAccountPickerIntent()
            accountPickerLauncher.launch(intent)
        } catch (e: Exception) {
            showManualInputDialog = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        SettingsGlassModal(
            backdrop = backdrop,
            onDismiss = onDismiss,
            widthFraction = 0.92f
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp)
            ) {
                // Header with Google Drive vector icon
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_google_drive),
                        contentDescription = "Google Drive",
                        tint = Color.Unspecified,
                        modifier = Modifier.size(32.dp)
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Google Drive Backup",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Cloud Sync & Persistence",
                            color = Color(0xFF888888),
                            fontSize = 12.sp
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color(0xFFAAAAAA),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                if (selectedAccount == null) {
                    // No Google account linked state
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E2C)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = null,
                                tint = Color(0xFF888899),
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Connect Google Account",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Link your Google account to back up watch history and server preferences to Google Drive.",
                                color = Color(0xFFA0A0B0),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Add Google Account button
                    Button(
                        onClick = { launchAccountChooser() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_google),
                            contentDescription = "Google",
                            tint = Color.Unspecified,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Add Google Account",
                            color = Color(0xFF1F1F1F),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    TextButton(
                        onClick = { showManualInputDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Or enter Google email manually",
                            color = Color(0xFF4285F4),
                            fontSize = 13.sp
                        )
                    }
                } else {
                    // Google account linked state
                    Text(
                        text = "CONNECTED GOOGLE ACCOUNT",
                        color = Color(0xFF888899),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Active account card
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E2C)),
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF38384C))
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF4285F4)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = selectedAccount!!.email.take(1).uppercase(),
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = selectedAccount!!.displayName,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = selectedAccount!!.email,
                                        color = Color(0xFFB0B0C0),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFF1A3828))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "Active",
                                        color = Color(0xFF00E676),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            if (selectedAccount!!.lastBackupTimestamp > 0) {
                                Spacer(modifier = Modifier.height(8.dp))
                                HorizontalDivider(color = Color(0xFF2E2E3E), thickness = 0.6.dp)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Last Cloud Backup:",
                                        color = Color(0xFF888899),
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        text = selectedAccount!!.lastBackupSizeFormatted,
                                        color = Color(0xFF00E676),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    // If multiple accounts are added, allow switching
                    if (connectedAccounts.size > 1) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Switch Account:",
                            color = Color(0xFF888899),
                            fontSize = 11.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Column {
                            connectedAccounts.forEach { acc ->
                                if (acc.email != selectedAccount!!.email) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { googleDriveManager.selectAccount(acc.email) }
                                            .background(Color(0xFF181824))
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Person,
                                            contentDescription = null,
                                            tint = Color(0xFF888899),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = acc.email,
                                            color = Color(0xFFA0A0B0),
                                            fontSize = 12.sp,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Select",
                                            color = Color(0xFF4285F4),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Add another account option
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { launchAccountChooser() }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add another account",
                            tint = Color(0xFF4285F4),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Add another account",
                            color = Color(0xFF4285F4),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Backup success card if just completed
                    if (backupResultItem != null) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF142C1B)),
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF00C853))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF00E676),
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Saved to Google Drive!",
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${backupResultItem!!.formattedSize} • ${backupResultItem!!.formattedDate}, ${backupResultItem!!.formattedTime}",
                                        color = Color(0xFFB0FFC8),
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                    }

                    // Content info bullet points
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF191924)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "What will be backed up:",
                                color = Color(0xFF888899),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "• All continue watching movie & series progress\n• Preferred streaming server preferences\n• Destination: Google Drive / ZenithMovies",
                                color = Color(0xFFA0A0B0),
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    // Action buttons: Cancel and Create Backup
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp),
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF38384C))
                        ) {
                            Text(text = "Cancel", color = Color(0xFFAAAAAA), fontSize = 13.sp)
                        }

                        Button(
                            onClick = {
                                if (!isBackingUp && selectedAccount != null) {
                                    isBackingUp = true
                                    coroutineScope.launch {
                                        val result = googleDriveManager.createBackup(selectedAccount!!.email)
                                        isBackingUp = false
                                        result.onSuccess { item ->
                                            backupResultItem = item
                                            ZenithToastManager.show(context, "Google Drive backup created! (${item.formattedSize})")
                                        }.onFailure { err ->
                                            ZenithToastManager.show(context, "Backup failed: ${err.message}")
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1.3f)
                                .height(46.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE50914)),
                            shape = RoundedCornerShape(8.dp),
                            enabled = !isBackingUp
                        ) {
                            if (isBackingUp) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = "Backing up...", color = Color.White, fontSize = 12.sp)
                            } else {
                                Icon(
                                    imageVector = Icons.Default.CloudUpload,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Create Backup",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showManualInputDialog) {
            ManualAccountInputDialog(
                backdrop = backdrop,
                onDismiss = { showManualInputDialog = false },
                onAccountAdded = { email ->
                    googleDriveManager.addOrSelectAccount(email)
                    showManualInputDialog = false
                    ZenithToastManager.show(context, "Added Google Account: $email")
                }
            )
        }
    }
}

/**
 * Modern Google Drive Cloud Restore Dialog.
 * Fetches backups created on Google Drive with exact date, time, and backup size.
 * Allows user to pick a backup and click "Restore Now", triggering the app restart flow.
 */
@Composable
fun GoogleDriveRestoreDialog(
    googleDriveManager: GoogleDriveBackupManager,
    backdrop: LayerBackdrop? = null,
    onDismiss: () -> Unit,
    onRestoreSuccess: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val connectedAccounts by googleDriveManager.connectedAccounts.collectAsState()
    val selectedAccount by googleDriveManager.selectedAccount.collectAsState()

    var backupsList by remember { mutableStateOf<List<DriveBackupItem>?>(null) }
    var selectedBackup by remember { mutableStateOf<DriveBackupItem?>(null) }
    var isLoadingBackups by remember { mutableStateOf(true) }
    var isRestoring by remember { mutableStateOf(false) }
    var showManualInputDialog by remember { mutableStateOf(false) }

    // Account selector launcher
    val accountPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val accountName = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
            if (!accountName.isNullOrBlank()) {
                googleDriveManager.addOrSelectAccount(accountName)
                ZenithToastManager.show(context, "Switched to: $accountName")
            }
        }
    }

    fun launchAccountChooser() {
        try {
            val intent = GoogleDriveBackupManager.createAccountPickerIntent()
            accountPickerLauncher.launch(intent)
        } catch (e: Exception) {
            showManualInputDialog = true
        }
    }

    // Fetch backups when selectedAccount changes or dialog opens
    LaunchedEffect(selectedAccount) {
        if (selectedAccount != null) {
            isLoadingBackups = true
            val items = googleDriveManager.fetchBackups(selectedAccount!!.email)
            backupsList = items
            selectedBackup = items.firstOrNull()
            isLoadingBackups = false
        } else {
            isLoadingBackups = false
            backupsList = emptyList()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        SettingsGlassModal(
            backdrop = backdrop,
            onDismiss = onDismiss,
            widthFraction = 0.92f
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_google_drive),
                        contentDescription = "Google Drive",
                        tint = Color.Unspecified,
                        modifier = Modifier.size(32.dp)
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Restore from Google Drive",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Cloud Data Recovery",
                            color = Color(0xFF888888),
                            fontSize = 12.sp
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color(0xFFAAAAAA),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (selectedAccount == null) {
                    // No account linked
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E2C)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "No Google Account Linked",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Link your Google account to fetch and restore cloud backups.",
                                color = Color(0xFFA0A0B0),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = { launchAccountChooser() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_google),
                            contentDescription = "Google",
                            tint = Color.Unspecified,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Add Google Account",
                            color = Color(0xFF1F1F1F),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    // Account info strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1E1E2C))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF4285F4)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = selectedAccount!!.email.take(1).uppercase(),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = selectedAccount!!.email,
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Change",
                            color = Color(0xFF4285F4),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { launchAccountChooser() }
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    if (isLoadingBackups) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(
                                color = Color(0xFF4285F4),
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(32.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Fetching backups from Google Drive...",
                                color = Color(0xFFA0A0B0),
                                fontSize = 12.sp
                            )
                        }
                    } else if (backupsList.isNullOrEmpty()) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E2C)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CloudUpload,
                                    contentDescription = null,
                                    tint = Color(0xFF888899),
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "No Backups Found",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "No Google Drive backups found for this account.\nUse 'Sync Data to Cloud Now' to create your first backup.",
                                    color = Color(0xFF888899),
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF38384C))
                        ) {
                            Text(text = "Cancel", color = Color(0xFFAAAAAA), fontSize = 13.sp)
                        }
                    } else {
                        // Display list of available backups
                        Text(
                            text = "SELECT BACKUP TO RESTORE",
                            color = Color(0xFF888899),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 240.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(backupsList!!) { item ->
                                val isSelected = selectedBackup?.id == item.id
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { selectedBackup = item },
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isSelected) Color(0xFF1D2638) else Color(0xFF1B1B27)
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    border = androidx.compose.foundation.BorderStroke(
                                        1.dp,
                                        if (isSelected) Color(0xFF4285F4) else Color(0xFF2C2C3E)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .border(
                                                    1.5.dp,
                                                    if (isSelected) Color(0xFF4285F4) else Color(0xFF555566),
                                                    CircleShape
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isSelected) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(12.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(0xFF4285F4))
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(12.dp))

                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.Default.Schedule,
                                                    contentDescription = null,
                                                    tint = Color(0xFF4285F4),
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    text = "${item.formattedDate} • ${item.formattedTime}",
                                                    color = Color.White,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }

                                            Spacer(modifier = Modifier.height(3.dp))

                                            Text(
                                                text = "${item.watchItemCount} Titles • ${item.serverPrefCount} Server Prefs",
                                                color = Color(0xFF9999AA),
                                                fontSize = 11.sp
                                            )
                                        }

                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color(0xFF242B38))
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = item.formattedSize,
                                                color = Color(0xFF00E676),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        // Cancel and Restore Now buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp),
                                shape = RoundedCornerShape(8.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF38384C))
                            ) {
                                Text(text = "Cancel", color = Color(0xFFAAAAAA), fontSize = 13.sp)
                            }

                            Button(
                                onClick = {
                                    if (selectedBackup != null && !isRestoring) {
                                        isRestoring = true
                                        coroutineScope.launch {
                                            val result = googleDriveManager.restoreBackup(selectedBackup!!)
                                            isRestoring = false
                                            result.onSuccess {
                                                ZenithToastManager.show(context, "Data restored successfully!")
                                                onRestoreSuccess()
                                            }.onFailure { err ->
                                                ZenithToastManager.show(context, "Restore failed: ${err.message}")
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .weight(1.3f)
                                    .height(46.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853)),
                                shape = RoundedCornerShape(8.dp),
                                enabled = selectedBackup != null && !isRestoring
                            ) {
                                if (isRestoring) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(text = "Restoring...", color = Color.White, fontSize = 12.sp)
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.CloudDownload,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Restore Now",
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showManualInputDialog) {
            ManualAccountInputDialog(
                backdrop = backdrop,
                onDismiss = { showManualInputDialog = false },
                onAccountAdded = { email ->
                    googleDriveManager.addOrSelectAccount(email)
                    showManualInputDialog = false
                }
            )
        }
    }
}

/**
 * Restart App Prompt Dialog after successful restoration.
 */
@Composable
fun RestartAppDialog(
    backdrop: LayerBackdrop? = null,
    onDismiss: () -> Unit,
    onRestartConfirmed: () -> Unit
) {
    SettingsGlassModal(
        backdrop = backdrop,
        onDismiss = onDismiss,
        widthFraction = 0.88f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF2A1518)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = "Restart",
                        tint = Color(0xFFE50914),
                        modifier = Modifier.size(30.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Backup Restored!",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Your watch history, resume progress, and playback server preferences have been successfully restored from Google Drive.\n\nRestart Zenith Movies now to load all restored data fresh into memory?",
                    color = Color(0xFFA0A0B0),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(22.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF38384C))
                    ) {
                        Text(text = "Later", color = Color(0xFFAAAAAA), fontSize = 13.sp)
                    }

                    Button(
                        onClick = onRestartConfirmed,
                        modifier = Modifier
                            .weight(1.3f)
                            .height(46.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE50914)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.RestartAlt,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Restart App",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

/**
 * Manual Google Account input dialog (fallback or direct entry).
 */
@Composable
fun ManualAccountInputDialog(
    backdrop: LayerBackdrop? = null,
    onDismiss: () -> Unit,
    onAccountAdded: (String) -> Unit
) {
    var emailInput by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }

    SettingsGlassModal(
        backdrop = backdrop,
        onDismiss = onDismiss,
        widthFraction = 0.90f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_google),
                        contentDescription = "Google",
                        tint = Color.Unspecified,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Add Google Account",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = emailInput,
                    onValueChange = {
                        emailInput = it
                        isError = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Google Email Address", fontSize = 13.sp) },
                    placeholder = { Text("e.g. user@gmail.com", color = Color(0xFF666677), fontSize = 13.sp) },
                    singleLine = true,
                    isError = isError,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (emailInput.contains("@") && emailInput.contains(".")) {
                                onAccountAdded(emailInput.trim())
                            } else {
                                isError = true
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFF4285F4),
                        unfocusedBorderColor = Color(0xFF38384C),
                        focusedLabelColor = Color(0xFF4285F4),
                        unfocusedLabelColor = Color(0xFF888899)
                    )
                )

                if (isError) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Please enter a valid email address",
                        color = Color(0xFFFF5252),
                        fontSize = 11.sp
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(text = "Cancel", color = Color(0xFFAAAAAA))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (emailInput.contains("@") && emailInput.contains(".")) {
                                onAccountAdded(emailInput.trim())
                            } else {
                                isError = true
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4285F4)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(text = "Add Account", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

@Composable
private fun SettingsCategoryHeader(title: String) {
    Text(
        text = title.uppercase(),
        color = Color(0xFF888888),
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
    )
}

@Composable
private fun SettingsClickableRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color(0xFFB0B0B0),
            modifier = Modifier.size(22.dp)
        )

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                color = Color(0xFF888888),
                fontSize = 12.sp
            )
        }

        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = Color(0xFF666666),
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color(0xFFB0B0B0),
            modifier = Modifier.size(22.dp)
        )

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                color = Color(0xFF888888),
                fontSize = 12.sp
            )
        }

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Color(0xFFE50914),
                uncheckedThumbColor = Color(0xFFA0A0A0),
                uncheckedTrackColor = Color(0xFF282834)
            )
        )
    }
}

@Composable
private fun ExcludedQualitiesDialog(
    excludedQualities: Set<String>,
    backdrop: LayerBackdrop? = null,
    onToggleQuality: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    SettingsGlassModal(
        backdrop = backdrop,
        onDismiss = onDismiss,
        widthFraction = 0.90f
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Hide Bad Qualities",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Selected qualities are hidden unless no better streams exist for that movie.",
                    color = Color(0xFFA0A0AE),
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(14.dp))

                com.oam.zenithmovies.data.repository.StreamPreferencePolicy.EXCLUDABLE_QUALITY_OPTIONS.forEach { (tag, label) ->
                    val isExcluded = tag in excludedQualities
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onToggleQuality(tag) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tag,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = label,
                                color = Color(0xFF8E8E9E),
                                fontSize = 11.5.sp
                            )
                        }
                        Switch(
                            checked = isExcluded,
                            onCheckedChange = { onToggleQuality(tag) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFFE50914),
                                uncheckedThumbColor = Color(0xFFA0A0A0),
                                uncheckedTrackColor = Color(0xFF282834)
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = onClearAll) {
                        Text("Show All", color = Color(0xFFB8B8C8))
                    }
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE50914))
                    ) {
                        Text("Done", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

@Composable
private fun StreamProvidersPreferenceDialog(
    providerOrder: List<String>,
    disabledProviders: Set<String>,
    backdrop: LayerBackdrop? = null,
    onToggleProvider: (String, Boolean) -> Unit,
    onMoveProvider: (Int, Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val sanitizedOrder = remember(providerOrder) {
        com.oam.zenithmovies.data.repository.StreamPreferencePolicy.sanitizeProviderOrder(providerOrder)
    }
    SettingsGlassModal(
        backdrop = backdrop,
        onDismiss = onDismiss,
        widthFraction = 0.92f,
        cardModifier = Modifier.heightIn(max = 580.dp)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Stream Providers & Priority",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Zenith checks providers from top to bottom. Disable slow providers or reorder your favorite first.",
                    color = Color(0xFFA0A0AE),
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(12.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(sanitizedOrder.size) { index ->
                        val providerId = sanitizedOrder[index]
                        val descriptor = com.oam.zenithmovies.data.repository.StreamPreferencePolicy.ALL_PROVIDERS
                            .firstOrNull { it.id == providerId }
                        val enabled = providerId !in disabledProviders
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (enabled) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.03f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = if (enabled) 0.16f else 0.06f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    IconButton(
                                        onClick = { onMoveProvider(index, index - 1) },
                                        enabled = index > 0,
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ArrowUpward,
                                            contentDescription = "Move up",
                                            tint = if (index > 0) Color.White else Color(0xFF454555),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { onMoveProvider(index, index + 1) },
                                        enabled = index < sanitizedOrder.lastIndex,
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ArrowDownward,
                                            contentDescription = "Move down",
                                            tint = if (index < sanitizedOrder.lastIndex) Color.White else Color(0xFF454555),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${index + 1}. ${descriptor?.displayName ?: providerId}",
                                        color = if (enabled) Color.White else Color(0xFF7A7A8C),
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = descriptor?.subtitle.orEmpty(),
                                        color = Color(0xFF8A8A9C),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Switch(
                                    checked = enabled,
                                    onCheckedChange = { isChecked -> onToggleProvider(providerId, isChecked) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = Color(0xFFE50914),
                                        uncheckedThumbColor = Color(0xFFA0A0A0),
                                        uncheckedTrackColor = Color(0xFF282834)
                                    )
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = onReset) {
                        Text("Reset Order", color = Color(0xFFB8B8C8))
                    }
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE50914))
                    ) {
                        Text("Done", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
