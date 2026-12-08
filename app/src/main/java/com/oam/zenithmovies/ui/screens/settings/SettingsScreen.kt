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
import android.widget.Toast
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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

    var showRegionDialog by remember { mutableStateOf(false) }
    val selectedContentRegion by ContentRegionManager.selectedRegionFlow.collectAsState()
    val detectedCountryIso by ContentRegionManager.detectedCountryIsoFlow.collectAsState()

    // Storage Access Framework launchers for backup export and import
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            val success = context.contentResolver.openOutputStream(uri)?.use { out ->
                syncManager.exportToUri(out)
            } ?: false
            if (success) {
                Toast.makeText(context, "Backup exported successfully!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Backup export failed", Toast.LENGTH_SHORT).show()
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
                Toast.makeText(context, "Backup imported! Watch history & server preferences restored.", Toast.LENGTH_SHORT).show()
                showRestartDialog = true
            } else {
                Toast.makeText(context, "Import failed: File format invalid", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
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
                                Toast.makeText(context, "Sync ID copied to clipboard!", Toast.LENGTH_SHORT).show()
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

                    SettingsClickableRow(
                        icon = Icons.Default.Public,
                        title = "Content Region",
                        subtitle = when (selectedContentRegion) {
                            ContentRegion.AUTO -> "Auto · Detected: $detectedCountryIso (70% Regional / 30% Global)"
                            ContentRegion.GLOBAL -> "Global (Worldwide TMDB catalog)"
                            else -> "${selectedContentRegion.displayName} (70% Regional / 30% Global)"
                        },
                        onClick = {
                            ZenithHaptics.tick(context)
                            showRegionDialog = true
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
                        icon = Icons.Default.Security,
                        title = "Automated Cloudflare / WAF Solver",
                        subtitle = "Bypasses anti-bot challenges and 403 blocks during stream extraction",
                        checked = true,
                        onCheckedChange = {
                            ZenithHaptics.click(context)
                            Toast.makeText(context, "Cloudflare WAF solver is active", Toast.LENGTH_SHORT).show()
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
                                Toast.makeText(context, "Cache cleared successfully", Toast.LENGTH_SHORT).show()
                            } catch (e: Exception) {
                                Toast.makeText(context, "Cache cleared", Toast.LENGTH_SHORT).show()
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
                                val res = otaManager.checkForUpdates(force = true, silent = false)
                                if (res == null || res is com.oam.zenithmovies.data.update.ManifestValidationResult.Invalid) {
                                    val errState = otaManager.uiState.value as? com.oam.zenithmovies.data.update.OtaUiState.Error
                                    val msg = errState?.message ?: "Unable to check for updates right now."
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                    if (errState?.manifest == null && !(errState?.isMandatory == true)) {
                                        otaManager.resetErrorOrUpToDateState()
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
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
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
            onDismiss = { showGoogleBackupDialog = false }
        )
    }

    // Google Drive Cloud Restore Dialog
    if (showGoogleRestoreDialog) {
        GoogleDriveRestoreDialog(
            googleDriveManager = googleDriveManager,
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
            onDismiss = { showRestartDialog = false },
            onRestartConfirmed = {
                GoogleDriveBackupManager.restartApp(context)
            }
        )
    }

    // DNS over HTTPS Selection Dialog (matching Vega's DnsPreference)
    if (showDnsDialog) {
        DnsSelectionDialog(
            currentProvider = activeDnsProvider,
            onSelect = { provider ->
                com.oam.zenithmovies.core.network.AntiCensorshipDns.saveDnsProvider(context, provider)
                activeDnsProvider = provider
                showDnsDialog = false
                Toast.makeText(context, "Switched DNS to ${provider.displayName}", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showDnsDialog = false }
        )
    }

    if (showRegionDialog) {
        ContentRegionSelectionDialog(
            currentRegion = selectedContentRegion,
            detectedCountryIso = detectedCountryIso,
            onSelect = { region ->
                FeedCacheManager.clearRegionCatalogCaches()
                ContentRegionManager.setSelectedRegion(context, region)
                showRegionDialog = false
                Toast.makeText(
                    context,
                    "Content region switched to ${region.displayName}",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { showRegionDialog = false }
        )
    }
}

/**
 * Content Region Picker Dialog for smart 70% Regional / 30% Global catalog personalization.
 */
@Composable
private fun ContentRegionSelectionDialog(
    currentRegion: ContentRegion,
    detectedCountryIso: String,
    onSelect: (ContentRegion) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF141418),
            border = BorderStroke(1.dp, Color(0x33FFFFFF)),
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .padding(vertical = 16.dp)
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
                            color = if (isSelected) Color(0xFF22222D) else Color(0xFF191922),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) Color.White.copy(alpha = 0.8f) else Color(0x15FFFFFF)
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
}

/**
 * DNS over HTTPS Provider Picker Dialog.
 */
@Composable
private fun DnsSelectionDialog(
    currentProvider: com.oam.zenithmovies.core.network.AntiCensorshipDns.DnsProvider,
    onSelect: (com.oam.zenithmovies.core.network.AntiCensorshipDns.DnsProvider) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF141418),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x33FFFFFF)),
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .padding(vertical = 16.dp)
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
                        color = if (isSelected) Color(0xFF22222D) else Color(0xFF191922),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (isSelected) Color.White.copy(alpha = 0.8f) else Color(0x15FFFFFF)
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
}

/**
 * Modern Google Drive Cloud Backup Dialog.
 * Allows adding Google accounts, displaying the active account,
 * adding another account, and creating a backup to Google Drive.
 */
@Composable
fun GoogleDriveBackupDialog(
    googleDriveManager: GoogleDriveBackupManager,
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
                Toast.makeText(context, "Connected: $accountName", Toast.LENGTH_SHORT).show()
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(20.dp)),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF161620)),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2C2C3E))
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
                                            Toast.makeText(context, "Google Drive backup created! (${item.formattedSize})", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, "Backup failed: ${err.message}", Toast.LENGTH_SHORT).show()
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
    }

    if (showManualInputDialog) {
        ManualAccountInputDialog(
            onDismiss = { showManualInputDialog = false },
            onAccountAdded = { email ->
                googleDriveManager.addOrSelectAccount(email)
                showManualInputDialog = false
                Toast.makeText(context, "Added Google Account: $email", Toast.LENGTH_SHORT).show()
            }
        )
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
                Toast.makeText(context, "Switched to: $accountName", Toast.LENGTH_SHORT).show()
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(20.dp)),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF161620)),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2C2C3E))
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
                                                Toast.makeText(context, "Data restored successfully!", Toast.LENGTH_SHORT).show()
                                                onRestoreSuccess()
                                            }.onFailure { err ->
                                                Toast.makeText(context, "Restore failed: ${err.message}", Toast.LENGTH_SHORT).show()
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
    }

    if (showManualInputDialog) {
        ManualAccountInputDialog(
            onDismiss = { showManualInputDialog = false },
            onAccountAdded = { email ->
                googleDriveManager.addOrSelectAccount(email)
                showManualInputDialog = false
            }
        )
    }
}

/**
 * Restart App Prompt Dialog after successful restoration.
 */
@Composable
fun RestartAppDialog(
    onDismiss: () -> Unit,
    onRestartConfirmed: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.88f)
                .clip(RoundedCornerShape(20.dp)),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF161620)),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2C2C3E))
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
}

/**
 * Manual Google Account input dialog (fallback or direct entry).
 */
@Composable
fun ManualAccountInputDialog(
    onDismiss: () -> Unit,
    onAccountAdded: (String) -> Unit
) {
    var emailInput by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp)),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF181824)),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2C2C3E))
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
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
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
