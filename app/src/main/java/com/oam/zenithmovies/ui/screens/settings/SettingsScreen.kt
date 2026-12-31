package com.oam.zenithmovies.ui.screens.settings

import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Update

import android.content.Context
import android.net.Uri
import com.oam.zenithmovies.ui.common.ZenithToastManager
import com.oam.zenithmovies.ui.common.LiquidGlassModalOverlay
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.graphics.graphicsLayer
import compose.icons.TablerIcons
import compose.icons.tablericons.DeviceTv
import compose.icons.tablericons.Download
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.oam.zenithmovies.data.repository.CacheMaintenanceManager
import com.oam.zenithmovies.data.repository.CatalogProviderInfo
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.streaming.download.InternalStorageHelper
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LinearScale
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Wifi
import com.oam.zenithmovies.core.haptics.HapticDuration
import com.oam.zenithmovies.core.haptics.HapticLevel
import com.oam.zenithmovies.core.haptics.HapticPreferencesManager
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.ui.screens.main.BottomNavTab
import com.oam.zenithmovies.ui.screens.main.FloatingGlassBottomBar
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import com.oam.zenithmovies.data.repository.AmbientBackdropPreferenceManager
import com.oam.zenithmovies.data.repository.AmbientGlowIntensity
import com.oam.zenithmovies.data.repository.AmbientGlowStyle
import com.oam.zenithmovies.data.repository.AppAccentMode
import com.oam.zenithmovies.data.repository.AppThemeMode
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.data.repository.BottomNavStyle
import com.oam.zenithmovies.data.repository.ContentRegion
import com.oam.zenithmovies.data.repository.GlassStylePreset
import com.oam.zenithmovies.data.repository.PlayerSeekbarStyle
import com.oam.zenithmovies.data.repository.ScrollAnimationStyle
import com.oam.zenithmovies.data.repository.StreamingSourceMode
import com.oam.zenithmovies.ui.common.animatedVerticalItem
import com.oam.zenithmovies.ui.common.liquidGlassSurface
import com.oam.zenithmovies.ui.common.rememberEffectiveScrollAnimationConfig
import com.oam.zenithmovies.ui.common.rememberScrollMotionState
import com.oam.zenithmovies.ui.screens.player.PlayerSeekbarCanvas
import com.oam.zenithmovies.ui.theme.MaterialYouAccentResolver
import com.oam.zenithmovies.ui.theme.ZenithTheme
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oam.zenithmovies.data.repository.BackupRestoreResult
import com.oam.zenithmovies.data.repository.UserDataSyncManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    val backupSummary by syncManager.backupSummary.collectAsState()
    val hapticManager = remember { HapticPreferencesManager.getInstance(context) }
    val hapticConfig by hapticManager.configFlow.collectAsState()
    val ambientPrefManager = remember(context) { AmbientBackdropPreferenceManager.getInstance(context) }
    val ambientConfig by ambientPrefManager.configFlow.collectAsState()
    val appearanceManager = remember(context) { AppearancePreferencesManager.getInstance(context) }
    val appearanceConfig by appearanceManager.configFlow.collectAsState()
    val zenithColors = ZenithTheme.colors

    var showRestartDialog by remember { mutableStateOf(false) }
    var lastRestoreSummary by remember { mutableStateOf<BackupRestoreResult?>(null) }
    var showNavBarStyleDialog by remember { mutableStateOf(false) }
    var showSeekbarStyleDialog by remember { mutableStateOf(false) }
    var showAccentThemeDialog by remember { mutableStateOf(false) }

    var selectedQuality by remember { mutableStateOf("Auto (Adaptive)") }
    var selectedSubtitleLang by remember { mutableStateOf("English") }

    var showDnsDialog by remember { mutableStateOf(false) }
    var activeDnsProvider by remember { mutableStateOf(com.oam.zenithmovies.core.network.AntiCensorshipDns.activeProvider) }
    val serverPrefMgr = remember(context) { com.oam.zenithmovies.data.repository.PlaybackServerPreferenceManager.getInstance(context) }
    var parallelStreamingEnabled by remember { mutableStateOf(serverPrefMgr.isParallelStreamingEnabled()) }

    var showRegionDialog by remember { mutableStateOf(false) }
    var showCatalogProviderDialog by remember { mutableStateOf(false) }
    var showStreamingSourceModeDialog by remember { mutableStateOf(false) }
    var showExcludedQualitiesDialog by remember { mutableStateOf(false) }
    var showProviderPrefsDialog by remember { mutableStateOf(false) }
    val excludedQualities by serverPrefMgr.excludedQualitiesFlow.collectAsState()
    val disabledProviders by serverPrefMgr.disabledProvidersFlow.collectAsState()
    val providerOrder by serverPrefMgr.providerOrderFlow.collectAsState()
    val streamingSourceMode by serverPrefMgr.streamingSourceModeFlow.collectAsState()
    val autoFallbackToOtt by serverPrefMgr.autoFallbackToOttMirrorsFlow.collectAsState()
    val selectedContentRegion by ContentRegionManager.selectedRegionFlow.collectAsState()
    val detectedCountryIso by ContentRegionManager.detectedCountryIsoFlow.collectAsState()
    val catalogProviders by CatalogProviderManager.providersFlow.collectAsState()
    val selectedCatalogProviderId by CatalogProviderManager.selectedProviderIdFlow.collectAsState()
    val isSingleProviderMode = selectedCatalogProviderId != CatalogProviderManager.ALL_DEFAULT
    LaunchedEffect(isSingleProviderMode) {
        if (isSingleProviderMode) {
            showRegionDialog = false
            showProviderPrefsDialog = false
            showStreamingSourceModeDialog = false
        }
    }

    // Storage Access Framework launchers for local backup creation and restoration
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                val success = withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        syncManager.exportToUri(out)
                    } ?: false
                }
                if (success) {
                    ZenithToastManager.show(context, "Local backup saved! All app data backed up.")
                } else {
                    ZenithToastManager.show(context, "Could not save backup file")
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                val result = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { inp ->
                        syncManager.importFromUri(inp)
                    } ?: BackupRestoreResult(success = false, message = "Could not open backup file")
                }
                if (result.success) {
                    activeDnsProvider = com.oam.zenithmovies.core.network.AntiCensorshipDns.activeProvider
                    parallelStreamingEnabled = serverPrefMgr.isParallelStreamingEnabled()
                    lastRestoreSummary = result
                    ZenithToastManager.show(context, "Backup restored! All app data & settings recovered.")
                    showRestartDialog = true
                } else {
                    ZenithToastManager.show(context, "Restore failed: ${result.message}")
                }
            }
        }
    }

    var selectedCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    BackHandler(enabled = selectedCategory != null) {
        ZenithHaptics.tick(context)
        selectedCategory = null
    }

    val isRecommendedLowEnd = remember(context) {
        com.oam.zenithmovies.data.repository.PerformanceModePolicy.detectLowEndDevice(context)
    }

    val settingsBackdrop = rememberLayerBackdrop()
    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = selectedCategory,
            transitionSpec = {
                if (targetState != null) {
                    (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 4 } + fadeIn(tween(200)))
                        .togetherWith(slideOutHorizontally(tween(200)) { -it / 6 } + fadeOut(tween(150)))
                } else {
                    (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { -it / 6 } + fadeIn(tween(200)))
                        .togetherWith(slideOutHorizontally(tween(200)) { it / 4 } + fadeOut(tween(150)))
                }
            },
            label = "SettingsCategoryTransition",
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(settingsBackdrop)
                .background(zenithColors.background)
        ) { activeCategory ->
            if (activeCategory == null) {
                val selectedCatalogName = if (isSingleProviderMode) {
                    "${CatalogProviderManager.getProviderInfo(selectedCatalogProviderId)?.displayName ?: selectedCatalogProviderId} only"
                } else if (streamingSourceMode == StreamingSourceMode.OTT_MIRRORS) {
                    "OTT Mirrors (Netflix · Prime · Disney+)"
                } else {
                    "All Providers (Default)"
                }
                val hapticsSummary = if (hapticConfig.isEnabled) {
                    "On • ${hapticConfig.level.displayName} / ${hapticConfig.duration.displayName}"
                } else {
                    "Vibrations disabled"
                }
                val appearanceSummary = buildList {
                    add(appearanceConfig.themeMode.shortLabel)
                    if (appearanceConfig.performanceModeEnabled) add("Performance Mode")
                    else if (appearanceConfig.liquidGlassEnabled) add("Liquid Glass")
                    else add("Matte Blur")
                    add(
                        when (appearanceConfig.accentMode) {
                            AppAccentMode.DEFAULT_RED -> "Zenith Red"
                            AppAccentMode.MATERIAL_YOU -> "Material You"
                            AppAccentMode.CUSTOM -> "Custom Accent"
                        }
                    )
                    if (!appearanceConfig.performanceModeEnabled && appearanceConfig.scrollAnimationsEnabled) {
                        add(appearanceConfig.scrollAnimationStyle.displayName)
                    }
                    add(appearanceConfig.navBarStyle.shortLabel)
                    if (appearanceConfig.onDeviceRecommendationsEnabled) add("For You AI")
                    if (appearanceConfig.showHomeModeSwitch) add("Home Switch On")
                }.joinToString(" • ")
                val streamingSummary = "$selectedCatalogName • $selectedQuality"
                val networkSummary = "${activeDnsProvider.displayName} • ${if (parallelStreamingEnabled) "Parallel On" else "Standard"}"
                val downloadsSummary = if (appearanceConfig.wifiOnlyDownloads) {
                    "Wi-Fi Only Downloads • Manage cache"
                } else {
                    "Wi-Fi & Mobile Data • Manage cache"
                }
                val backupSummaryText = if (backupSummary.watchItemCount > 0 || backupSummary.serverPrefCount > 0) {
                    "${backupSummary.watchItemCount} watched items • ${backupSummary.serverPrefCount} server prefs"
                } else {
                    "Export & restore local .json backups"
                }
                val updatesSummary = when (val state = otaUiState) {
                    is com.oam.zenithmovies.data.update.OtaUiState.Available -> "Update v${state.manifest.versionName} available"
                    is com.oam.zenithmovies.data.update.OtaUiState.Downloading -> "Downloading v${state.manifest.versionName}..."
                    else -> "v${com.oam.zenithmovies.BuildConfig.VERSION_NAME} • Config v${remoteConfig.configVersion}"
                }
                val aboutSummary = "Zenith Movies v${com.oam.zenithmovies.BuildConfig.VERSION_NAME} (Build ${com.oam.zenithmovies.BuildConfig.VERSION_CODE})"

                val personalizationCategories = listOf(
                    SettingsCategory.APPEARANCE to appearanceSummary,
                    SettingsCategory.HAPTICS to hapticsSummary
                )
                val mediaCategories = listOf(
                    SettingsCategory.STREAMING to streamingSummary,
                    SettingsCategory.NETWORK to networkSummary,
                    SettingsCategory.DOWNLOADS to downloadsSummary
                )
                val systemCategories = listOf(
                    SettingsCategory.BACKUP to backupSummaryText,
                    SettingsCategory.UPDATES to updatesSummary,
                    SettingsCategory.ABOUT to aboutSummary
                )

                val hubListState = rememberLazyListState()
                val scrollAnimConfig = rememberEffectiveScrollAnimationConfig()
                val hubMotion = rememberScrollMotionState(hubListState.isScrollInProgress, scrollAnimConfig.enabled)

                LazyColumn(
                    state = hubListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Column(modifier = Modifier.padding(bottom = 4.dp)) {
                            com.oam.zenithmovies.ui.common.ScreenHeaderPill(
                                title = "Settings",
                                icon = Icons.Rounded.Settings
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Choose a category to customize Zenith Movies",
                                color = zenithColors.textSecondary,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }
                    }

                    item {
                        SettingsSectionTitle(
                            title = "Personalization",
                            accentTint = SettingsCategory.APPEARANCE.tintColor,
                            isFirst = true
                        )
                    }

                    items(personalizationCategories, key = { it.first.name }) { (category, summary) ->
                        Box(
                            modifier = Modifier.animatedVerticalItem(
                                listState = hubListState,
                                itemKey = category.name,
                                itemIndex = -1,
                                motionState = hubMotion,
                                enabled = scrollAnimConfig.enabled,
                                style = scrollAnimConfig.style
                            )
                        ) {
                            SettingsCategoryHubRow(
                                category = category,
                                subtitle = summary,
                                performanceMode = zenithColors.performanceMode,
                                onClick = {
                                    ZenithHaptics.click(context)
                                    selectedCategory = category
                                }
                            )
                        }
                    }

                    item {
                        SettingsSectionTitle(
                            title = "Media & Connectivity",
                            accentTint = SettingsCategory.STREAMING.tintColor
                        )
                    }

                    items(mediaCategories, key = { it.first.name }) { (category, summary) ->
                        Box(
                            modifier = Modifier.animatedVerticalItem(
                                listState = hubListState,
                                itemKey = category.name,
                                itemIndex = -1,
                                motionState = hubMotion,
                                enabled = scrollAnimConfig.enabled,
                                style = scrollAnimConfig.style
                            )
                        ) {
                            SettingsCategoryHubRow(
                                category = category,
                                subtitle = summary,
                                performanceMode = zenithColors.performanceMode,
                                onClick = {
                                    ZenithHaptics.click(context)
                                    selectedCategory = category
                                }
                            )
                        }
                    }

                    item {
                        SettingsSectionTitle(
                            title = "Data & Application",
                            accentTint = SettingsCategory.BACKUP.tintColor
                        )
                    }

                    items(systemCategories, key = { it.first.name }) { (category, summary) ->
                        Box(
                            modifier = Modifier.animatedVerticalItem(
                                listState = hubListState,
                                itemKey = category.name,
                                itemIndex = -1,
                                motionState = hubMotion,
                                enabled = scrollAnimConfig.enabled,
                                style = scrollAnimConfig.style
                            )
                        ) {
                            SettingsCategoryHubRow(
                                category = category,
                                subtitle = summary,
                                performanceMode = zenithColors.performanceMode,
                                onClick = {
                                    ZenithHaptics.click(context)
                                    selectedCategory = category
                                }
                            )
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(floatingBottomBarClearance()))
                    }
                }
            } else {
                val subListState = rememberLazyListState()

                LazyColumn(
                    state = subListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        SettingsSubPageHeader(
                            category = activeCategory,
                            performanceMode = zenithColors.performanceMode,
                            onBack = {
                                ZenithHaptics.tick(context)
                                selectedCategory = null
                            }
                        )
                    }

                    when (activeCategory) {
                        SettingsCategory.BACKUP -> {
                            item {
                                SettingsSectionTitle(
                                    title = "Manual Backup & Restore",
                                    accentTint = activeCategory.tintColor,
                                    isFirst = true
                                )
                            }

                            item {
                                val createSubtitle = if (backupSummary.lastBackupTimestamp > 0L) {
                                    val dateText = remember(backupSummary.lastBackupTimestamp) {
                                        SimpleDateFormat("MMM dd, yyyy • hh:mm a", Locale.getDefault())
                                            .format(Date(backupSummary.lastBackupTimestamp))
                                    }
                                    val sizeText = UserDataSyncManager.formatBytes(backupSummary.lastBackupSizeBytes)
                                    "Last saved: $dateText ($sizeText) • Tap to create a new backup"
                                } else {
                                    "Save all watch history, server preferences & app settings into a local file"
                                }

                                SettingsOptionCard(accentTint = activeCategory.tintColor) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.SaveAlt,
                                        title = "Create Backup",
                                        subtitle = createSubtitle,
                                        iconTint = activeCategory.tintColor,
                                        onClick = {
                                            ZenithHaptics.tick(context)
                                            exportLauncher.launch(UserDataSyncManager.defaultBackupFileName())
                                        }
                                    )
                                }
                            }

                            item {
                                SettingsOptionCard(accentTint = Color(0xFF0EA5E9)) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.FileUpload,
                                        title = "Restore Backup",
                                        subtitle = "Choose a previously saved Zenith .json backup file to restore everything",
                                        iconTint = Color(0xFF0EA5E9),
                                        onClick = {
                                            ZenithHaptics.tick(context)
                                            importLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
                                        }
                                    )
                                }
                            }

                            item {
                                SettingsSectionTitle(
                                    title = "Auto-Snapshot Status",
                                    accentTint = Color(0xFF00C853)
                                )
                            }

                            item {
                                SettingsOptionCard(accentTint = Color(0xFF00C853)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        SettingsIconBadge(
                                            icon = Icons.Default.Storage,
                                            tintColor = Color(0xFF00C853)
                                        )
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Local Auto-Backup Snapshot",
                                                color = zenithColors.textPrimary,
                                                fontSize = 14.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Spacer(modifier = Modifier.height(3.dp))
                                            Text(
                                                text = "${backupSummary.watchItemCount} watched items • ${backupSummary.serverPrefCount} server prefs • All settings included\nAuto-saved in /Documents & /Download/ZenithMovies",
                                                color = Color(0xFF00C853),
                                                fontSize = 12.sp,
                                                lineHeight = 16.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        SettingsCategory.APPEARANCE -> {
                            item {
                                SettingsSectionTitle(
                                    title = "Theme & Accent",
                                    accentTint = Color(0xFF6366F1),
                                    isFirst = true
                                )
                            }

                            // 1. Theme Mode Card
                            item {
                                val themeBadgeColor = when (appearanceConfig.themeMode) {
                                    AppThemeMode.AUTO -> Color(0xFF6366F1)
                                    AppThemeMode.DARK -> Color(0xFFF59E0B)
                                    AppThemeMode.LIGHT -> Color(0xFF0EA5E9)
                                }
                                SettingsOptionCard(accentTint = themeBadgeColor) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 14.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                SettingsIconBadge(
                                                    icon = when (appearanceConfig.themeMode) {
                                                        AppThemeMode.AUTO -> Icons.Rounded.BrightnessAuto
                                                        AppThemeMode.DARK -> Icons.Rounded.DarkMode
                                                        AppThemeMode.LIGHT -> Icons.Rounded.LightMode
                                                    },
                                                    tintColor = themeBadgeColor
                                                )
                                                Spacer(modifier = Modifier.width(12.dp))
                                                Column {
                                                    Text(
                                                        text = "Theme Mode",
                                                        color = zenithColors.textPrimary,
                                                        fontSize = 14.5.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    Text(
                                                        text = appearanceConfig.themeMode.description,
                                                        color = zenithColors.textSecondary,
                                                        fontSize = 12.sp,
                                                        lineHeight = 16.sp
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = zenithColors.accentSoft,
                                                border = BorderStroke(0.75.dp, zenithColors.accentBorder)
                                            ) {
                                                Text(
                                                    text = appearanceConfig.themeMode.displayName,
                                                    color = zenithColors.accent,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(12.dp))

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(zenithColors.surfaceVariant)
                                                .border(0.75.dp, zenithColors.chipBorder.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                                                .padding(4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            AppThemeMode.entries.forEach { modeOption ->
                                                val isSelected = appearanceConfig.themeMode == modeOption
                                                val modeIcon = when (modeOption) {
                                                    AppThemeMode.AUTO -> Icons.Rounded.BrightnessAuto
                                                    AppThemeMode.DARK -> Icons.Rounded.DarkMode
                                                    AppThemeMode.LIGHT -> Icons.Rounded.LightMode
                                                }
                                                Surface(
                                                    onClick = {
                                                        ZenithHaptics.tick(context)
                                                        appearanceManager.setThemeMode(modeOption)
                                                    },
                                                    shape = RoundedCornerShape(9.dp),
                                                    color = if (isSelected) zenithColors.accent else Color.Transparent,
                                                    shadowElevation = if (isSelected && !zenithColors.isDark) 3.dp else 0.dp,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(vertical = 9.dp, horizontal = 6.dp),
                                                        horizontalArrangement = Arrangement.Center,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Icon(
                                                            imageVector = modeIcon,
                                                            contentDescription = modeOption.shortLabel,
                                                            tint = if (isSelected) zenithColors.onAccent else zenithColors.textSecondary,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(5.dp))
                                                        Text(
                                                            text = modeOption.shortLabel,
                                                            color = if (isSelected) zenithColors.onAccent else zenithColors.textSecondary,
                                                            fontSize = 12.5.sp,
                                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // 2. App Accent & Material You Card
                            item {
                                val accentSubtitle = when (appearanceConfig.accentMode) {
                                    AppAccentMode.DEFAULT_RED -> "Zenith Red (Default) • #E50914"
                                    AppAccentMode.MATERIAL_YOU -> {
                                        val oem = MaterialYouAccentResolver.detectOemUiLabel()
                                        "Material You • Live wallpaper colors ($oem)"
                                    }
                                    AppAccentMode.CUSTOM -> {
                                        "Custom Color • ${MaterialYouAccentResolver.formatHexRgb(appearanceConfig.customAccentArgb)}"
                                    }
                                }
                                SettingsOptionCard(accentTint = zenithColors.accent) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                ZenithHaptics.tick(context)
                                                showAccentThemeDialog = true
                                            }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        SettingsIconBadge(
                                            icon = Icons.Default.Palette,
                                            tintColor = zenithColors.accent
                                        )
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "App Accent & Material You",
                                                color = zenithColors.textPrimary,
                                                fontSize = 14.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = accentSubtitle,
                                                color = zenithColors.textSecondary,
                                                fontSize = 12.sp,
                                                lineHeight = 16.sp
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(zenithColors.accent)
                                                .border(1.5.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = zenithColors.textMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            item {
                                SettingsSectionTitle(
                                    title = "Performance & Glass Studio",
                                    accentTint = Color(0xFF06B6D4)
                                )
                            }

                            // 3. Performance Mode Card
                            item {
                                SettingsOptionCard(accentTint = Color(0xFFF59E0B)) {
                                    SettingsSwitchRow(
                                        icon = Icons.Default.Speed,
                                        title = "Performance Mode (Low-End Devices)",
                                        subtitle = when {
                                            appearanceConfig.performanceModeEnabled ->
                                                "Active • GPU blurs, ambient glow, heavy animations & multi-decoder caching disabled"
                                            isRecommendedLowEnd ->
                                                "Recommended for your device • Disables blurs, ambient glow & reduces RAM/player buffers"
                                            else ->
                                                "Off • Auto-optimizes RAM, removes GPU blurs & caps video/image buffers for smoother playback"
                                        },
                                        iconTint = Color(0xFFF59E0B),
                                        checked = appearanceConfig.performanceModeEnabled,
                                        onCheckedChange = { enabled ->
                                            ZenithHaptics.tick(context)
                                            appearanceManager.setPerformanceModeEnabled(enabled)
                                        }
                                    )
                                }
                            }

                            // 4. Liquid Glass Effects Card
                            item {
                                SettingsOptionCard(accentTint = Color(0xFF06B6D4)) {
                                    SettingsSwitchRow(
                                        icon = Icons.Default.BlurOn,
                                        title = "Liquid Glass Effects",
                                        subtitle = when {
                                            appearanceConfig.performanceModeEnabled ->
                                                "Paused while Performance Mode is active"
                                            appearanceConfig.liquidGlassEnabled ->
                                                "On • Refractive glass blur across navigation, buttons, modals & player"
                                            else ->
                                                "Off • Matte blur mode enabled to save battery & improve performance"
                                        },
                                        iconTint = Color(0xFF06B6D4),
                                        checked = appearanceConfig.liquidGlassEnabled,
                                        onCheckedChange = { enabled ->
                                            ZenithHaptics.tick(context)
                                            appearanceManager.setLiquidGlassEnabled(enabled)
                                        }
                                    )
                                }
                            }

                            // 5. Blur & Glass Studio Card
                            if (!appearanceConfig.performanceModeEnabled) {
                                item {
                                    val previewBackdrop = rememberLayerBackdrop()
                                    val isDefaultGlass =
                                        appearanceConfig.glassPreset == GlassStylePreset.FROSTED_SILK &&
                                            kotlin.math.abs(appearanceConfig.blurAmount - GlassStylePreset.FROSTED_SILK.blurAmount) <= 0.02f &&
                                            kotlin.math.abs(appearanceConfig.glassEffectAmount - GlassStylePreset.FROSTED_SILK.glassEffectAmount) <= 0.02f

                                    SettingsOptionCard(accentTint = Color(0xFF14B8A6)) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    SettingsIconBadge(
                                                        icon = Icons.Default.AutoAwesome,
                                                        tintColor = Color(0xFF14B8A6)
                                                    )
                                                    Spacer(modifier = Modifier.width(12.dp))
                                                    Column {
                                                        Text(
                                                            text = "Blur & Glass Studio",
                                                            color = zenithColors.textPrimary,
                                                            fontSize = 14.5.sp,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                        Spacer(modifier = Modifier.height(2.dp))
                                                        Text(
                                                            text = appearanceConfig.glassPreset.description,
                                                            color = zenithColors.textSecondary,
                                                            fontSize = 11.5.sp,
                                                            maxLines = 2,
                                                            lineHeight = 15.sp
                                                        )
                                                    }
                                                }
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Surface(
                                                        shape = RoundedCornerShape(999.dp),
                                                        color = zenithColors.accentSoft,
                                                        border = BorderStroke(0.8.dp, zenithColors.accentBorder)
                                                    ) {
                                                        Text(
                                                            text = appearanceConfig.glassPreset.displayName,
                                                            color = zenithColors.accent,
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                                        )
                                                    }
                                                    if (!isDefaultGlass) {
                                                        IconButton(
                                                            onClick = {
                                                                ZenithHaptics.tick(context)
                                                                appearanceManager.resetGlassSettings()
                                                            },
                                                            modifier = Modifier.size(28.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.RestartAlt,
                                                                contentDescription = "Reset Blur & Glass",
                                                                tint = zenithColors.textSecondary,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(12.dp))

                                            // Live Blur & Glass Preview Canvas (works in both Dark & Light Mode)
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(84.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .border(0.85.dp, zenithColors.cardBorder, RoundedCornerShape(14.dp))
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .matchParentSize()
                                                        .layerBackdrop(previewBackdrop)
                                                        .background(
                                                            Brush.linearGradient(
                                                                colors = if (zenithColors.isDark) {
                                                                    listOf(
                                                                        Color(0xFF1E1B4B),
                                                                        zenithColors.accent.copy(alpha = 0.72f),
                                                                        Color(0xFF0F766E)
                                                                    )
                                                                } else {
                                                                    listOf(
                                                                        Color(0xFF93C5FD),
                                                                        zenithColors.accent.copy(alpha = 0.75f),
                                                                        Color(0xFFFDE68A)
                                                                    )
                                                                }
                                                            )
                                                        )
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.TopStart)
                                                            .padding(start = 18.dp, top = 10.dp)
                                                            .size(44.dp)
                                                            .clip(CircleShape)
                                                            .background(Color.White.copy(alpha = 0.55f))
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.BottomEnd)
                                                            .padding(end = 22.dp, bottom = 8.dp)
                                                            .size(width = 76.dp, height = 34.dp)
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .background(Color(0xFF111827).copy(alpha = 0.65f))
                                                    )
                                                }

                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    modifier = Modifier
                                                        .align(Alignment.Center)
                                                        .fillMaxWidth(0.82f)
                                                        .height(48.dp)
                                                        .liquidGlassSurface(
                                                            backdrop = previewBackdrop,
                                                            shape = RoundedCornerShape(18.dp),
                                                            blurRadius = 14.dp,
                                                            refractionHeight = 10.dp,
                                                            refractionAmount = 22.dp,
                                                            surfaceTint = zenithColors.glassSurfaceTint,
                                                            fallbackTint = zenithColors.glassFallbackTint,
                                                            highlightAlpha = 0.68f,
                                                            shadowRadius = 10.dp,
                                                            shadowAlpha = 0.25f
                                                        )
                                                        .padding(horizontal = 14.dp)
                                                ) {
                                                    Text(
                                                        text = "Live Glass Preview",
                                                        color = zenithColors.textPrimary,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                    Text(
                                                        text = "${kotlin.math.round(appearanceConfig.blurAmount * 100f).toInt()}% • ${kotlin.math.round(appearanceConfig.glassEffectAmount * 100f).toInt()}%",
                                                        color = zenithColors.accent,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(14.dp))

                                            Text(
                                                text = "PREMADE PRESETS",
                                                color = zenithColors.textMuted,
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 0.8.sp
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))

                                            LazyRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                items(GlassStylePreset.selectablePresets, key = { it.id }) { preset ->
                                                    val isSelected = appearanceConfig.glassPreset == preset
                                                    Surface(
                                                        onClick = {
                                                            ZenithHaptics.tick(context)
                                                            appearanceManager.applyGlassPreset(preset)
                                                        },
                                                        shape = RoundedCornerShape(10.dp),
                                                        color = if (isSelected) zenithColors.accent else zenithColors.chipUnselected,
                                                        border = if (isSelected) null else BorderStroke(0.9.dp, zenithColors.chipBorder)
                                                    ) {
                                                        Column(
                                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                            horizontalAlignment = Alignment.Start
                                                        ) {
                                                            Text(
                                                                text = preset.displayName,
                                                                color = if (isSelected) zenithColors.onAccent else zenithColors.textPrimary,
                                                                fontSize = 12.5.sp,
                                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                                maxLines = 1
                                                            )
                                                            Text(
                                                                text = "Blur ${(preset.blurAmount * 100).toInt()}% · Glass ${(preset.glassEffectAmount * 100).toInt()}%",
                                                                color = if (isSelected) zenithColors.onAccent.copy(alpha = 0.86f) else zenithColors.textSecondary,
                                                                fontSize = 10.5.sp,
                                                                maxLines = 1
                                                            )
                                                        }
                                                    }
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(14.dp))

                                            // Blur Amount Slider
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        imageVector = Icons.Default.BlurOn,
                                                        contentDescription = null,
                                                        tint = zenithColors.accent,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = "Blur Amount",
                                                        color = zenithColors.textPrimary,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                }
                                                Text(
                                                    text = "${kotlin.math.round(appearanceConfig.blurAmount * 100f).toInt()}%",
                                                    color = zenithColors.accent,
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            Slider(
                                                value = appearanceConfig.blurAmount,
                                                onValueChange = { appearanceManager.setBlurAmount(it) },
                                                valueRange = 0f..1f,
                                                colors = SliderDefaults.colors(
                                                    thumbColor = zenithColors.accent,
                                                    activeTrackColor = zenithColors.accent,
                                                    inactiveTrackColor = zenithColors.chipUnselected
                                                )
                                            )

                                            Spacer(modifier = Modifier.height(4.dp))

                                            // Glass Effect Amount Slider
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        imageVector = Icons.Default.AutoAwesome,
                                                        contentDescription = null,
                                                        tint = zenithColors.accent,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = if (appearanceConfig.liquidGlassEnabled) {
                                                            "Glass Effect Amount"
                                                        } else {
                                                            "Glass Effect (Turn on Liquid Glass above)"
                                                        },
                                                        color = if (appearanceConfig.liquidGlassEnabled) zenithColors.textPrimary else zenithColors.textMuted,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                }
                                                Text(
                                                    text = "${kotlin.math.round(appearanceConfig.glassEffectAmount * 100f).toInt()}%",
                                                    color = zenithColors.accent,
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            Slider(
                                                value = appearanceConfig.glassEffectAmount,
                                                onValueChange = { appearanceManager.setGlassEffectAmount(it) },
                                                valueRange = 0f..1f,
                                                colors = SliderDefaults.colors(
                                                    thumbColor = zenithColors.accent,
                                                    activeTrackColor = zenithColors.accent,
                                                    inactiveTrackColor = zenithColors.chipUnselected
                                                )
                                            )
                                        }
                                    }
                                }
                            }

                            item {
                                SettingsSectionTitle(
                                    title = "Home & Interface",
                                    accentTint = Color(0xFF8B5CF6)
                                )
                            }

                            // Navigation Bar Style Card
                            item {
                                SettingsOptionCard(accentTint = Color(0xFF8B5CF6)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                ZenithHaptics.tick(context)
                                                showNavBarStyleDialog = true
                                            }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        SettingsIconBadge(
                                            icon = Icons.Default.AutoAwesome,
                                            tintColor = Color(0xFF8B5CF6)
                                        )
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Navigation Bar Style",
                                                color = zenithColors.textPrimary,
                                                fontSize = 14.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = "${appearanceConfig.navBarStyle.displayName} • ${appearanceConfig.navBarStyle.tagline}",
                                                color = zenithColors.textSecondary,
                                                fontSize = 12.sp,
                                                lineHeight = 16.sp
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = zenithColors.accentSoft,
                                            border = BorderStroke(0.75.dp, zenithColors.accentBorder)
                                        ) {
                                            Text(
                                                text = appearanceConfig.navBarStyle.shortLabel,
                                                color = zenithColors.accent,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = zenithColors.textMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            // 6. Home OTT / Default Quick Switch Card
                            item {
                                SettingsOptionCard(accentTint = Color(0xFF0EA5E9)) {
                                    SettingsSwitchRow(
                                        icon = TablerIcons.DeviceTv,
                                        title = "Home OTT / Default Quick Switch",
                                        subtitle = if (appearanceConfig.showHomeModeSwitch) {
                                            "On • Shows floating OTT Mode / Default Mode toggle switch on Home screen"
                                        } else {
                                            "Off • Floating switch hidden from Home screen (switch modes in Streaming & Playback)"
                                        },
                                        iconTint = Color(0xFF0EA5E9),
                                        checked = appearanceConfig.showHomeModeSwitch,
                                        onCheckedChange = { enabled ->
                                            ZenithHaptics.tick(context)
                                            appearanceManager.setShowHomeModeSwitch(enabled)
                                        }
                                    )
                                }
                            }

                            // 7. On-Device "For You" Recommendations Card
                            item {
                                SettingsOptionCard(accentTint = Color(0xFFA855F7)) {
                                    SettingsSwitchRow(
                                        icon = Icons.Default.AutoAwesome,
                                        title = "On-Device \"For You\" Recommendations",
                                        subtitle = if (appearanceConfig.onDeviceRecommendationsEnabled) {
                                            "On • Learns privately from watch history & time-of-day mood (zero external API)"
                                        } else {
                                            "Off • Personalized \"For You\" & Mood row hidden from Home screen"
                                        },
                                        iconTint = Color(0xFFA855F7),
                                        checked = appearanceConfig.onDeviceRecommendationsEnabled,
                                        onCheckedChange = { enabled ->
                                            ZenithHaptics.tick(context)
                                            appearanceManager.setOnDeviceRecommendationsEnabled(enabled)
                                        }
                                    )
                                }
                            }

                            // 8. Immersive Sticky Scroll Card
                            item {
                                SettingsOptionCard(accentTint = Color(0xFF3B82F6)) {
                                    SettingsSwitchRow(
                                        icon = Icons.Default.Tune,
                                        title = "Immersive Sticky Scroll",
                                        subtitle = when {
                                            appearanceConfig.performanceModeEnabled ->
                                                "Paused while Performance Mode is active (using classic stock scrolling)"
                                            appearanceConfig.immersiveStickyScroll ->
                                                "Pins Hero & Search Bar on Home as Trending rises over it, and auto-hides the bottom bar while scrolling"
                                            else ->
                                                "Off (Classic stock scrolling)"
                                        },
                                        iconTint = Color(0xFF3B82F6),
                                        checked = appearanceConfig.immersiveStickyScroll,
                                        onCheckedChange = { enabled ->
                                            ZenithHaptics.tick(context)
                                            appearanceManager.setImmersiveStickyScroll(enabled)
                                        }
                                    )
                                }
                            }

                            // 9. Scroll Animations (+ inline Style Picker) Card
                            item {
                                SettingsOptionCard(accentTint = Color(0xFFEC4899)) {
                                    Column {
                                        SettingsSwitchRow(
                                            icon = Icons.Default.SwapVert,
                                            title = "Scroll Animations",
                                            subtitle = when {
                                                appearanceConfig.performanceModeEnabled ->
                                                    "Disabled automatically while Performance Mode is active"
                                                appearanceConfig.scrollAnimationsEnabled ->
                                                    "${appearanceConfig.scrollAnimationStyle.displayName} • ${appearanceConfig.scrollAnimationStyle.description}"
                                                else ->
                                                    "Off • Standard flat scrolling across all tabs"
                                            },
                                            iconTint = Color(0xFFEC4899),
                                            checked = appearanceConfig.scrollAnimationsEnabled,
                                            onCheckedChange = { enabled ->
                                                ZenithHaptics.tick(context)
                                                appearanceManager.setScrollAnimationsEnabled(enabled)
                                            }
                                        )

                                        if (appearanceConfig.scrollAnimationsEnabled && !appearanceConfig.performanceModeEnabled) {
                                            HorizontalDivider(
                                                color = zenithColors.divider,
                                                thickness = 0.75.dp,
                                                modifier = Modifier.padding(horizontal = 16.dp)
                                            )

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
                                                            imageVector = Icons.Default.AutoAwesome,
                                                            contentDescription = null,
                                                            tint = zenithColors.accent,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                        Text(
                                                            text = "Scroll Animation Style",
                                                            color = zenithColors.textPrimary,
                                                            fontSize = 13.5.sp,
                                                            fontWeight = FontWeight.Medium
                                                        )
                                                    }
                                                    Text(
                                                        text = appearanceConfig.scrollAnimationStyle.displayName,
                                                        color = zenithColors.accent,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }

                                                Spacer(modifier = Modifier.height(10.dp))

                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    ScrollAnimationStyle.entries.forEach { styleOption ->
                                                        val isSelected = appearanceConfig.scrollAnimationStyle == styleOption
                                                        Surface(
                                                            onClick = {
                                                                ZenithHaptics.tick(context)
                                                                appearanceManager.setScrollAnimationStyle(styleOption)
                                                            },
                                                            shape = RoundedCornerShape(9.dp),
                                                            color = if (isSelected) zenithColors.accent else zenithColors.chipUnselected,
                                                            border = if (isSelected) null else BorderStroke(0.9.dp, zenithColors.chipBorder),
                                                            modifier = Modifier.weight(1f)
                                                        ) {
                                                            Box(
                                                                modifier = Modifier.padding(vertical = 9.dp),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Text(
                                                                    text = styleOption.shortLabel,
                                                                    color = if (isSelected) zenithColors.onAccent else zenithColors.textSecondary,
                                                                    fontSize = 12.sp,
                                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis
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

                            item {
                                SettingsSectionTitle(
                                    title = "Playback & Visual Effects",
                                    accentTint = Color(0xFF10B981)
                                )
                            }

                            // 10. Cinema Frame-Rate Matching Card
                            item {
                                SettingsOptionCard(accentTint = Color(0xFF10B981)) {
                                    SettingsSwitchRow(
                                        icon = Icons.Default.Speed,
                                        title = "Cinema Frame-Rate Matching",
                                        subtitle = if (appearanceConfig.cinemaFrameRateMatching) {
                                            "Matches display Hz to 24fps / 30fps / 60fps video in Player (capped at 60Hz in Performance Mode)"
                                        } else {
                                            "Off • Uses default system display refresh rate during playback"
                                        },
                                        iconTint = Color(0xFF10B981),
                                        checked = appearanceConfig.cinemaFrameRateMatching,
                                        onCheckedChange = { enabled ->
                                            ZenithHaptics.tick(context)
                                            appearanceManager.setCinemaFrameRateMatching(enabled)
                                        }
                                    )
                                }
                            }

                            // 11. Poster Ambient Glow & Reflection Card (+ Glow Style & Intensity)
                            item {
                                SettingsOptionCard(accentTint = Color(0xFFF97316)) {
                                    Column {
                                        SettingsSwitchRow(
                                            icon = Icons.Default.AutoAwesome,
                                            title = "Poster Ambient Glow & Reflection",
                                            subtitle = when {
                                                appearanceConfig.performanceModeEnabled ->
                                                    "Paused while Performance Mode is active"
                                                ambientConfig.enabled ->
                                                    "${ambientConfig.style.displayName} • ${ambientConfig.intensity.displayName}"
                                                else ->
                                                    "Off (Clean solid background)"
                                            },
                                            iconTint = Color(0xFFF97316),
                                            checked = ambientConfig.enabled,
                                            onCheckedChange = { enabled ->
                                                ZenithHaptics.tick(context)
                                                ambientPrefManager.setEnabled(enabled)
                                            }
                                        )

                                        if (ambientConfig.enabled) {
                                            HorizontalDivider(
                                                color = zenithColors.divider,
                                                thickness = 0.75.dp,
                                                modifier = Modifier.padding(horizontal = 16.dp)
                                            )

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
                                                            tint = zenithColors.accent,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                        Text(
                                                            text = "Glow Style",
                                                            color = zenithColors.textPrimary,
                                                            fontSize = 13.5.sp,
                                                            fontWeight = FontWeight.Medium
                                                        )
                                                    }
                                                    Text(
                                                        text = ambientConfig.style.displayName,
                                                        color = zenithColors.accent,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }

                                                Spacer(modifier = Modifier.height(4.dp))
                                                Text(
                                                    text = ambientConfig.style.subtitle,
                                                    color = zenithColors.textSecondary,
                                                    fontSize = 11.5.sp
                                                )

                                                Spacer(modifier = Modifier.height(10.dp))

                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    AmbientGlowStyle.entries.forEach { styleOption ->
                                                        val isSelected = ambientConfig.style == styleOption
                                                        Surface(
                                                            onClick = {
                                                                ZenithHaptics.tick(context)
                                                                ambientPrefManager.setStyle(styleOption)
                                                            },
                                                            shape = RoundedCornerShape(9.dp),
                                                            color = if (isSelected) zenithColors.accent else zenithColors.chipUnselected,
                                                            border = if (isSelected) null else BorderStroke(0.9.dp, zenithColors.chipBorder),
                                                            modifier = Modifier.weight(1f)
                                                        ) {
                                                            Box(
                                                                modifier = Modifier.padding(vertical = 9.dp),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Text(
                                                                    text = styleOption.shortLabel,
                                                                    color = if (isSelected) zenithColors.onAccent else zenithColors.textSecondary,
                                                                    fontSize = 12.sp,
                                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                                                )
                                                            }
                                                        }
                                                    }
                                                }

                                                Spacer(modifier = Modifier.height(14.dp))

                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Icon(
                                                            imageVector = Icons.Default.AutoAwesome,
                                                            contentDescription = null,
                                                            tint = zenithColors.accent,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                        Text(
                                                            text = "Glow Intensity",
                                                            color = zenithColors.textPrimary,
                                                            fontSize = 13.5.sp,
                                                            fontWeight = FontWeight.Medium
                                                        )
                                                    }
                                                    Text(
                                                        text = ambientConfig.intensity.displayName,
                                                        color = zenithColors.accent,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }

                                                Spacer(modifier = Modifier.height(10.dp))

                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    AmbientGlowIntensity.entries.forEach { preset ->
                                                        val isSelected = ambientConfig.intensity == preset
                                                        Surface(
                                                            onClick = {
                                                                ZenithHaptics.tick(context)
                                                                ambientPrefManager.setIntensity(preset)
                                                            },
                                                            shape = RoundedCornerShape(9.dp),
                                                            color = if (isSelected) zenithColors.accent else zenithColors.chipUnselected,
                                                            border = if (isSelected) null else BorderStroke(0.9.dp, zenithColors.chipBorder),
                                                            modifier = Modifier.weight(1f)
                                                        ) {
                                                            Box(
                                                                modifier = Modifier.padding(vertical = 9.dp),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Text(
                                                                    text = preset.displayName,
                                                                    color = if (isSelected) zenithColors.onAccent else zenithColors.textSecondary,
                                                                    fontSize = 12.sp,
                                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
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

                            // 12. Player Seekbar Style Card
                            item {
                                SettingsOptionCard(accentTint = Color(0xFFEF4444)) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.LinearScale,
                                        title = "Player Seekbar Style",
                                        subtitle = "${appearanceConfig.seekbarStyle.displayName} • ${appearanceConfig.seekbarStyle.description}",
                                        iconTint = Color(0xFFEF4444),
                                        onClick = {
                                            ZenithHaptics.tick(context)
                                            showSeekbarStyleDialog = true
                                        }
                                    )
                                }
                            }
                        }

                        SettingsCategory.HAPTICS -> {
                            item {
                                SettingsSectionTitle(
                                    title = "Master Control",
                                    accentTint = activeCategory.tintColor,
                                    isFirst = true
                                )
                            }

                            item {
                                SettingsOptionCard(accentTint = activeCategory.tintColor) {
                                    SettingsSwitchRow(
                                        icon = Icons.Default.Vibration,
                                        title = "Haptic Feedback",
                                        subtitle = if (hapticConfig.isEnabled) "Tactile response active across buttons, gestures & player" else "Vibrations disabled throughout the app",
                                        iconTint = activeCategory.tintColor,
                                        checked = hapticConfig.isEnabled,
                                        onCheckedChange = { enabled ->
                                            hapticManager.setEnabled(enabled)
                                            if (enabled) {
                                                ZenithHaptics.testPulse(context, hapticConfig.level, hapticConfig.duration)
                                            }
                                        }
                                    )
                                }
                            }

                            if (hapticConfig.isEnabled) {
                                item {
                                    SettingsSectionTitle(
                                        title = "Tactile Tuning",
                                        accentTint = Color(0xFF8B5CF6)
                                    )
                                }

                                item {
                                    SettingsOptionCard(accentTint = Color(0xFF8B5CF6)) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    SettingsIconBadge(
                                                        icon = Icons.Default.Tune,
                                                        tintColor = Color(0xFF8B5CF6)
                                                    )
                                                    Spacer(modifier = Modifier.width(12.dp))
                                                    Text(
                                                        text = "Vibration Strength",
                                                        color = zenithColors.textPrimary,
                                                        fontSize = 14.5.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                                Text(
                                                    text = hapticConfig.level.displayName,
                                                    color = zenithColors.accent,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }

                                            Spacer(modifier = Modifier.height(12.dp))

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
                                                        shape = RoundedCornerShape(9.dp),
                                                        color = if (isSelected) zenithColors.accent else zenithColors.chipUnselected,
                                                        border = if (isSelected) null else BorderStroke(0.9.dp, zenithColors.chipBorder),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Box(
                                                            modifier = Modifier.padding(vertical = 9.dp),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Text(
                                                                text = level.displayName,
                                                                color = if (isSelected) zenithColors.onAccent else zenithColors.textSecondary,
                                                                fontSize = 12.sp,
                                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                item {
                                    SettingsOptionCard(accentTint = Color(0xFFEC4899)) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    SettingsIconBadge(
                                                        icon = Icons.Default.Schedule,
                                                        tintColor = Color(0xFFEC4899)
                                                    )
                                                    Spacer(modifier = Modifier.width(12.dp))
                                                    Text(
                                                        text = "Vibration Duration",
                                                        color = zenithColors.textPrimary,
                                                        fontSize = 14.5.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                                Text(
                                                    text = hapticConfig.duration.displayName,
                                                    color = zenithColors.accent,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }

                                            Spacer(modifier = Modifier.height(12.dp))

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
                                                        shape = RoundedCornerShape(9.dp),
                                                        color = if (isSelected) zenithColors.accent else zenithColors.chipUnselected,
                                                        border = if (isSelected) null else BorderStroke(0.9.dp, zenithColors.chipBorder),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Box(
                                                            modifier = Modifier.padding(vertical = 9.dp),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Text(
                                                                text = dur.displayName,
                                                                color = if (isSelected) zenithColors.onAccent else zenithColors.textSecondary,
                                                                fontSize = 12.sp,
                                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                item {
                                    SettingsSectionTitle(
                                        title = "Feedback Surfaces & Test",
                                        accentTint = Color(0xFF0EA5E9)
                                    )
                                }

                                item {
                                    SettingsOptionCard(accentTint = Color(0xFF0EA5E9)) {
                                        SettingsSwitchRow(
                                            icon = Icons.Default.TouchApp,
                                            title = "Navigation & Button Haptics",
                                            subtitle = "Feel subtle ticks when switching tabs, chips, or pressing buttons",
                                            iconTint = Color(0xFF0EA5E9),
                                            checked = hapticConfig.navigationHaptics,
                                            onCheckedChange = {
                                                hapticManager.setNavigationHaptics(it)
                                                if (it) ZenithHaptics.tick(context)
                                            }
                                        )
                                    }
                                }

                                item {
                                    SettingsOptionCard(accentTint = Color(0xFF10B981)) {
                                        SettingsSwitchRow(
                                            icon = Icons.Default.PlayArrow,
                                            title = "Player & Gesture Haptics",
                                            subtitle = "Tactile feedback for 10s seek, play/pause and swipe limits",
                                            iconTint = Color(0xFF10B981),
                                            checked = hapticConfig.playerHaptics,
                                            onCheckedChange = {
                                                hapticManager.setPlayerHaptics(it)
                                                if (it) ZenithHaptics.click(context)
                                            }
                                        )
                                    }
                                }

                                item {
                                    SettingsOptionCard(accentTint = Color(0xFFF59E0B)) {
                                        SettingsSwitchRow(
                                            icon = Icons.Default.SwapVert,
                                            title = "Scroll Haptics",
                                            subtitle = "Feel subtle tactile ticks while scrolling through lists and carousels",
                                            iconTint = Color(0xFFF59E0B),
                                            checked = hapticConfig.scrollHaptics,
                                            onCheckedChange = {
                                                hapticManager.setScrollHaptics(it)
                                                if (it) ZenithHaptics.tick(context)
                                            }
                                        )
                                    }
                                }

                                item {
                                    SettingsOptionCard(accentTint = zenithColors.accent) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    ZenithHaptics.testPulse(context, hapticConfig.level, hapticConfig.duration)
                                                }
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            SettingsIconBadge(
                                                icon = Icons.Default.Vibration,
                                                tintColor = zenithColors.accent
                                            )
                                            Spacer(modifier = Modifier.width(14.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Test Haptic Pulse",
                                                    color = zenithColors.textPrimary,
                                                    fontSize = 14.5.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = "Preview current strength & duration instantly",
                                                    color = zenithColors.textSecondary,
                                                    fontSize = 12.sp
                                                )
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = zenithColors.accentSoft,
                                                border = BorderStroke(0.75.dp, zenithColors.accentBorder)
                                            ) {
                                                Text(
                                                    text = "Tap to feel",
                                                    color = zenithColors.accent,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        SettingsCategory.STREAMING -> {
                            item {
                                SettingsSectionTitle(
                                    title = "Source & Catalog",
                                    accentTint = activeCategory.tintColor,
                                    isFirst = true
                                )
                            }

                            item {
                                SettingsOptionCard(accentTint = activeCategory.tintColor) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.Dns,
                                        title = "Streaming Source Mode",
                                        subtitle = if (isSingleProviderMode) {
                                            "Locked in single-provider catalog mode"
                                        } else {
                                            streamingSourceMode.displayName
                                        },
                                        iconTint = activeCategory.tintColor,
                                        enabled = !isSingleProviderMode,
                                        onClick = {
                                            ZenithHaptics.tick(context)
                                            showStreamingSourceModeDialog = true
                                        }
                                    )
                                }
                            }

                            if (!isSingleProviderMode && streamingSourceMode == StreamingSourceMode.MULTI_CLOUD) {
                                item {
                                    SettingsOptionCard(accentTint = Color(0xFF8B5CF6)) {
                                        SettingsSwitchRow(
                                            icon = Icons.Default.AutoAwesome,
                                            title = "Auto-Fallback to OTT Mirrors",
                                            subtitle = "Switch automatically to OTT Mirror HLS servers if Multi-Cloud finds 0 streams",
                                            iconTint = Color(0xFF8B5CF6),
                                            checked = autoFallbackToOtt,
                                            onCheckedChange = { enabled ->
                                                ZenithHaptics.click(context)
                                                serverPrefMgr.setAutoFallbackToOttMirrorsEnabled(enabled)
                                                if (enabled) {
                                                    coroutineScope.launch(Dispatchers.IO) {
                                                        runCatching {
                                                            com.oam.zenithmovies.data.provider.OttMirrorStreamResolver.preWarmSessionIfNeeded(context)
                                                        }
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                            }

                            item {
                                val selectedCatalogName = if (isSingleProviderMode) {
                                    "${CatalogProviderManager.getProviderInfo(selectedCatalogProviderId)?.displayName ?: selectedCatalogProviderId} only"
                                } else if (streamingSourceMode == StreamingSourceMode.OTT_MIRRORS) {
                                    "OTT Mirrors (Netflix · Prime Video · Disney+)"
                                } else {
                                    "All Providers (Default · Unified TMDB catalog)"
                                }
                                SettingsOptionCard(accentTint = Color(0xFF0EA5E9)) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.Apps,
                                        title = "Content Provider",
                                        subtitle = selectedCatalogName,
                                        iconTint = Color(0xFF0EA5E9),
                                        onClick = {
                                            ZenithHaptics.tick(context)
                                            showCatalogProviderDialog = true
                                        }
                                    )
                                }
                            }

                            item {
                                val regionDisabled = isSingleProviderMode || streamingSourceMode == StreamingSourceMode.OTT_MIRRORS
                                SettingsOptionCard(accentTint = Color(0xFF10B981)) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.Public,
                                        title = "Content Region",
                                        subtitle = if (isSingleProviderMode) {
                                            "Disabled in single-provider mode (only active in All Providers Default)"
                                        } else if (streamingSourceMode == StreamingSourceMode.OTT_MIRRORS) {
                                            "Disabled in OTT Mirror catalog mode (shows live Netflix, Prime & Disney+ catalogs)"
                                        } else {
                                            when (selectedContentRegion) {
                                                ContentRegion.AUTO -> "Auto · Detected: $detectedCountryIso (70% Regional / 30% Global)"
                                                ContentRegion.GLOBAL -> "Global (Worldwide TMDB catalog)"
                                                else -> "${selectedContentRegion.displayName} (70% Regional / 30% Global)"
                                            }
                                        },
                                        iconTint = Color(0xFF10B981),
                                        enabled = !regionDisabled,
                                        onClick = {
                                            ZenithHaptics.tick(context)
                                            showRegionDialog = true
                                        }
                                    )
                                }
                            }

                            item {
                                SettingsSectionTitle(
                                    title = "Video & Subtitles",
                                    accentTint = Color(0xFFF59E0B)
                                )
                            }

                            item {
                                SettingsOptionCard(accentTint = Color(0xFFF59E0B)) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.HighQuality,
                                        title = "Default Video Quality",
                                        subtitle = selectedQuality,
                                        iconTint = Color(0xFFF59E0B),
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
                                }
                            }

                            item {
                                SettingsOptionCard(accentTint = Color(0xFF06B6D4)) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.Subtitles,
                                        title = "Preferred Subtitle Language",
                                        subtitle = selectedSubtitleLang,
                                        iconTint = Color(0xFF06B6D4),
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
                                }
                            }

                            item {
                                SettingsSectionTitle(
                                    title = "Stream Filtering & Priority",
                                    accentTint = Color(0xFFEC4899)
                                )
                            }

                            item {
                                val excludedSummary = if (excludedQualities.isEmpty()) {
                                    "None (All resolutions shown)"
                                } else {
                                    "Hidden: ${excludedQualities.sorted().joinToString(", ")}"
                                }
                                SettingsOptionCard(accentTint = Color(0xFFEC4899)) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.FilterAlt,
                                        title = "Hide Bad Qualities",
                                        subtitle = excludedSummary,
                                        iconTint = Color(0xFFEC4899),
                                        onClick = {
                                            ZenithHaptics.tick(context)
                                            showExcludedQualitiesDialog = true
                                        }
                                    )
                                }
                            }

                            item {
                                val enabledProviderNames = com.oam.zenithmovies.data.repository.StreamPreferencePolicy
                                    .effectiveEnabledProviders(providerOrder, disabledProviders)
                                    .take(3)
                                    .mapNotNull { id ->
                                        com.oam.zenithmovies.data.repository.StreamPreferencePolicy.ALL_PROVIDERS
                                            .firstOrNull { it.id == id }?.displayName?.substringBefore(" &")
                                    }
                                val providerSummary = if (isSingleProviderMode) {
                                    "Locked to ${CatalogProviderManager.getProviderInfo(selectedCatalogProviderId)?.displayName ?: selectedCatalogProviderId}"
                                } else if (streamingSourceMode == StreamingSourceMode.OTT_MIRRORS) {
                                    "Paused while OTT Mirror Servers (HLS) mode is active"
                                } else if (disabledProviders.isEmpty() && providerOrder == com.oam.zenithmovies.data.repository.StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER) {
                                    "Auto priority: ${enabledProviderNames.joinToString(" → ")}"
                                } else {
                                    "Priority: ${enabledProviderNames.joinToString(" → ")} (${disabledProviders.size} hidden)"
                                }
                                SettingsOptionCard(accentTint = Color(0xFF6366F1)) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.Tune,
                                        title = "Stream Providers & Priority",
                                        subtitle = providerSummary,
                                        iconTint = Color(0xFF6366F1),
                                        enabled = !isSingleProviderMode && streamingSourceMode == StreamingSourceMode.MULTI_CLOUD,
                                        onClick = {
                                            ZenithHaptics.tick(context)
                                            showProviderPrefsDialog = true
                                        }
                                    )
                                }
                            }
                        }

                        SettingsCategory.NETWORK -> {
                            item {
                                SettingsSectionTitle(
                                    title = "DNS & Routing",
                                    accentTint = activeCategory.tintColor,
                                    isFirst = true
                                )
                            }

                            item {
                                SettingsOptionCard(accentTint = activeCategory.tintColor) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.Dns,
                                        title = "DNS over HTTPS (DoH)",
                                        subtitle = activeDnsProvider.displayName,
                                        iconTint = activeCategory.tintColor,
                                        onClick = {
                                            ZenithHaptics.tick(context)
                                            showDnsDialog = true
                                        }
                                    )
                                }
                            }

                            item {
                                SettingsSectionTitle(
                                    title = "Speed & Anti-Block Protection",
                                    accentTint = Color(0xFF10B981)
                                )
                            }

                            item {
                                SettingsOptionCard(accentTint = Color(0xFFF59E0B)) {
                                    SettingsSwitchRow(
                                        icon = Icons.Default.Speed,
                                        title = "Faster Playback on Slow Servers",
                                        subtitle = "Uses up to 4 parallel HTTP Range connections when single-connection speed drops below 1.5 MB/s",
                                        iconTint = Color(0xFFF59E0B),
                                        checked = parallelStreamingEnabled,
                                        onCheckedChange = { enabled ->
                                            ZenithHaptics.click(context)
                                            parallelStreamingEnabled = enabled
                                            serverPrefMgr.setParallelStreamingEnabled(enabled)
                                        }
                                    )
                                }
                            }

                            item {
                                SettingsOptionCard(accentTint = Color(0xFF10B981)) {
                                    SettingsSwitchRow(
                                        icon = Icons.Default.Security,
                                        title = "Automated Cloudflare / WAF Solver",
                                        subtitle = "Bypasses anti-bot challenges and 403 blocks during stream extraction",
                                        iconTint = Color(0xFF10B981),
                                        checked = true,
                                        onCheckedChange = {
                                            ZenithHaptics.click(context)
                                            ZenithToastManager.show(context, "Cloudflare WAF solver is active")
                                        }
                                    )
                                }
                            }
                        }

                        SettingsCategory.DOWNLOADS -> {
                            item {
                                SettingsSectionTitle(
                                    title = "Download Preferences",
                                    accentTint = activeCategory.tintColor,
                                    isFirst = true
                                )
                            }

                            item {
                                SettingsOptionCard(accentTint = activeCategory.tintColor) {
                                    SettingsSwitchRow(
                                        icon = Icons.Default.Wifi,
                                        title = "Download on Wi-Fi Only",
                                        subtitle = if (appearanceConfig.wifiOnlyDownloads) {
                                            "On • Downloads pause in 'Waiting for Wi-Fi' on cellular data and auto-resume on Wi-Fi"
                                        } else {
                                            "Off • Allows downloading on both Wi-Fi and mobile data"
                                        },
                                        iconTint = activeCategory.tintColor,
                                        checked = appearanceConfig.wifiOnlyDownloads,
                                        onCheckedChange = {
                                            ZenithHaptics.click(context)
                                            appearanceManager.setWifiOnlyDownloads(it)
                                        }
                                    )
                                }
                            }

                            item {
                                SettingsSectionTitle(
                                    title = "Cache & Storage",
                                    accentTint = Color(0xFFF97316)
                                )
                            }

                            item {
                                var appCacheBytes by remember { mutableStateOf<Long?>(null) }
                                var clearingCache by remember { mutableStateOf(false) }
                                LaunchedEffect(selectedCategory) {
                                    appCacheBytes = withContext(Dispatchers.IO) {
                                        CacheMaintenanceManager.computeAppCacheSizeBytes(context)
                                    }
                                }
                                val cacheSubtitle = when {
                                    clearingCache -> "Clearing image, WebView & temporary caches..."
                                    appCacheBytes != null -> "${InternalStorageHelper.formatSiStorageBytes(appCacheBytes!!)} cached • Clears images, WebView & temp files (keeps downloads)"
                                    else -> "Frees up space without deleting downloaded movies"
                                }

                                SettingsOptionCard(accentTint = Color(0xFFF97316)) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.CleaningServices,
                                        title = "Clear Cache & Temporary Files",
                                        subtitle = cacheSubtitle,
                                        iconTint = Color(0xFFF97316),
                                        onClick = {
                                            if (clearingCache) return@SettingsClickableRow
                                            ZenithHaptics.heavyClick(context)
                                            clearingCache = true
                                            coroutineScope.launch {
                                                try {
                                                    CacheMaintenanceManager.clearAllCaches(context)
                                                    appCacheBytes = withContext(Dispatchers.IO) {
                                                        CacheMaintenanceManager.computeAppCacheSizeBytes(context)
                                                    }
                                                    ZenithHaptics.success(context)
                                                    ZenithToastManager.show(context, "Cache cleared successfully")
                                                } catch (_: Exception) {
                                                    ZenithToastManager.show(context, "Cache cleared")
                                                } finally {
                                                    clearingCache = false
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        SettingsCategory.UPDATES -> {
                            item {
                                SettingsSectionTitle(
                                    title = "App Updates",
                                    accentTint = activeCategory.tintColor,
                                    isFirst = true
                                )
                            }

                            item {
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

                                SettingsOptionCard(accentTint = activeCategory.tintColor) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.SystemUpdate,
                                        title = "Check for Updates",
                                        subtitle = updateSubtitle,
                                        iconTint = activeCategory.tintColor,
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
                                }
                            }

                            item {
                                SettingsOptionCard(accentTint = Color(0xFF0EA5E9)) {
                                    SettingsSwitchRow(
                                        icon = Icons.Default.Update,
                                        title = "Automatic Update Checks",
                                        subtitle = "Check GitHub Releases on launch and periodically in background",
                                        iconTint = Color(0xFF0EA5E9),
                                        checked = autoUpdateCheckEnabled,
                                        onCheckedChange = { enabled ->
                                            ZenithHaptics.tick(context)
                                            otaManager.setAutoCheckEnabled(enabled)
                                        }
                                    )
                                }
                            }

                            item {
                                SettingsSectionTitle(
                                    title = "Remote Configuration",
                                    accentTint = Color(0xFF8B5CF6)
                                )
                            }

                            item {
                                SettingsOptionCard(accentTint = Color(0xFF8B5CF6)) {
                                    SettingsClickableRow(
                                        icon = Icons.Default.Sync,
                                        title = "Sync Remote Configuration",
                                        subtitle = "Config v${remoteConfig.configVersion} • Server mirrors, sections & accent theme",
                                        iconTint = Color(0xFF8B5CF6),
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
                        }

                        SettingsCategory.ABOUT -> {
                            item {
                                SettingsSectionTitle(
                                    title = "Application Info",
                                    accentTint = activeCategory.tintColor,
                                    isFirst = true
                                )
                            }

                            item {
                                SettingsOptionCard(accentTint = activeCategory.tintColor) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        SettingsIconBadge(
                                            icon = Icons.Default.Info,
                                            tintColor = activeCategory.tintColor
                                        )
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Zenith Movies",
                                                color = zenithColors.textPrimary,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = "Version ${com.oam.zenithmovies.BuildConfig.VERSION_NAME} (Build ${com.oam.zenithmovies.BuildConfig.VERSION_CODE})",
                                                color = zenithColors.textSecondary,
                                                fontSize = 12.5.sp
                                            )
                                        }
                                    }
                                }
                            }

                            item {
                                Spacer(modifier = Modifier.height(10.dp))

                                val heartScale: Float = if (zenithColors.performanceMode) {
                                    1f
                                } else {
                                    val heartTransition = rememberInfiniteTransition(label = "madeWithHeartPulse")
                                    val animatedHeartScale by heartTransition.animateFloat(
                                        initialValue = 0.88f,
                                        targetValue = 1.24f,
                                        animationSpec = infiniteRepeatable(
                                            animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
                                            repeatMode = RepeatMode.Reverse
                                        ),
                                        label = "heartScale"
                                    )
                                    animatedHeartScale
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Made with ",
                                        color = zenithColors.textSecondary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Icon(
                                        imageVector = Icons.Default.Favorite,
                                        contentDescription = "Heart",
                                        tint = zenithColors.accent,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .scale(heartScale)
                                    )
                                    Text(
                                        text = " By Oam",
                                        color = zenithColors.textSecondary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(floatingBottomBarClearance()))
                    }
                }
            }
        }

    // Restart App Confirmation Dialog
    if (showRestartDialog) {
        RestartAppDialog(
            backdrop = settingsBackdrop,
            restoreResult = lastRestoreSummary,
            onDismiss = { showRestartDialog = false },
            onRestartConfirmed = {
                UserDataSyncManager.restartApp(context)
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

    if (showStreamingSourceModeDialog && !isSingleProviderMode) {
        StreamingSourceModeSelectionDialog(
            currentMode = streamingSourceMode,
            backdrop = settingsBackdrop,
            onSelect = { mode ->
                ZenithHaptics.click(context)
                serverPrefMgr.setStreamingSourceMode(mode)
                showStreamingSourceModeDialog = false
                if (mode == StreamingSourceMode.OTT_MIRRORS) {
                    coroutineScope.launch(Dispatchers.IO) {
                        runCatching {
                            com.oam.zenithmovies.data.provider.OttMirrorStreamResolver.preWarmSessionIfNeeded(context)
                        }
                    }
                }
                ZenithToastManager.show(context, "Streaming source switched to ${mode.displayName}")
            },
            onDismiss = { showStreamingSourceModeDialog = false }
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

    if (showNavBarStyleDialog) {
        NavBarStyleSelectionDialog(
            currentStyle = appearanceConfig.navBarStyle,
            backdrop = settingsBackdrop,
            onSelect = { style ->
                ZenithHaptics.click(context)
                appearanceManager.setNavBarStyle(style)
                showNavBarStyleDialog = false
                ZenithToastManager.show(context, "Navigation bar set to ${style.displayName}")
            },
            onDismiss = { showNavBarStyleDialog = false }
        )
    }

    if (showSeekbarStyleDialog) {
        PlayerSeekbarStyleSelectionDialog(
            currentStyle = appearanceConfig.seekbarStyle,
            backdrop = settingsBackdrop,
            onSelect = { style ->
                ZenithHaptics.click(context)
                appearanceManager.setSeekbarStyle(style)
                showSeekbarStyleDialog = false
                ZenithToastManager.show(context, "Player seekbar set to ${style.displayName}")
            },
            onDismiss = { showSeekbarStyleDialog = false }
        )
    }

    if (showAccentThemeDialog) {
        AppAccentSelectionDialog(
            currentMode = appearanceConfig.accentMode,
            customAccentArgb = appearanceConfig.customAccentArgb,
            backdrop = settingsBackdrop,
            onSelectDefaultRed = {
                ZenithHaptics.click(context)
                appearanceManager.setAccentMode(AppAccentMode.DEFAULT_RED)
                showAccentThemeDialog = false
                ZenithToastManager.show(context, "Accent set to Zenith Red")
            },
            onSelectMaterialYou = {
                ZenithHaptics.click(context)
                appearanceManager.setAccentMode(AppAccentMode.MATERIAL_YOU)
                showAccentThemeDialog = false
                val resolved = MaterialYouAccentResolver.resolveDynamicAccent(context, isDark = zenithColors.isDark)
                ZenithToastManager.show(context, "Material You enabled (${resolved.sourceLabel})")
            },
            onApplyCustomColor = { argb ->
                ZenithHaptics.click(context)
                appearanceManager.setCustomAccentArgb(argb)
                showAccentThemeDialog = false
                ZenithToastManager.show(
                    context,
                    "Custom accent set to ${MaterialYouAccentResolver.formatHexRgb(argb)}"
                )
            },
            onDismiss = { showAccentThemeDialog = false }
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
    val zenithColors = ZenithTheme.colors
    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        shape = RoundedCornerShape(22.dp),
        overlayPadding = PaddingValues(start = 16.dp, top = 36.dp, end = 16.dp, bottom = 92.dp),
        blurRadius = 24.dp,
        refractionHeight = 14.dp,
        refractionAmount = 28.dp,
        surfaceTint = zenithColors.glassModalTint,
        fallbackTint = zenithColors.glassModalFallbackTint,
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
private fun StreamingSourceModeSelectionDialog(
    currentMode: StreamingSourceMode,
    backdrop: LayerBackdrop? = null,
    onSelect: (StreamingSourceMode) -> Unit,
    onDismiss: () -> Unit
) {
    val zenithColors = ZenithTheme.colors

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
                        .background(zenithColors.accent.copy(alpha = 0.15f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Dns,
                        contentDescription = null,
                        tint = zenithColors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Streaming Source Mode",
                    color = zenithColors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = zenithColors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Switch how Zenith resolves playback streams behind its unified TMDB catalog. ExoPlayer, subtitles & custom UI stay identical.",
                color = zenithColors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )

            Spacer(modifier = Modifier.height(14.dp))

            StreamingSourceMode.entries.forEach { mode ->
                val isSelected = mode == currentMode
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) zenithColors.accent.copy(alpha = 0.16f) else zenithColors.surfaceElevated.copy(alpha = 0.55f),
                    border = BorderStroke(
                        1.2.dp,
                        if (isSelected) zenithColors.accent else zenithColors.cardBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 5.dp)
                        .clickable { onSelect(mode) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(
                                    if (isSelected) zenithColors.accent.copy(alpha = 0.22f) else zenithColors.surfaceElevated,
                                    RoundedCornerShape(10.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (mode == StreamingSourceMode.MULTI_CLOUD) Icons.Default.Public else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = if (isSelected) zenithColors.accent else zenithColors.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = mode.displayName,
                                    color = zenithColors.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (isSelected) zenithColors.accent.copy(alpha = 0.22f) else zenithColors.chipUnselected
                                ) {
                                    Text(
                                        text = mode.shortBadge,
                                        color = if (isSelected) zenithColors.accent else zenithColors.textSecondary,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = mode.subtitle,
                                color = zenithColors.textSecondary,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                        if (isSelected) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Selected",
                                tint = zenithColors.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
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
    val zenithColors = ZenithTheme.colors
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
                            .background(zenithColors.accent.copy(alpha = 0.15f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Apps,
                            contentDescription = null,
                            tint = zenithColors.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Content Provider",
                        color = zenithColors.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = zenithColors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Choose All Providers (Default) for Zenith's unified catalog, or pick any provider to browse and play strictly from that provider.",
                    color = zenithColors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = filterText,
                    onValueChange = { filterText = it },
                    placeholder = { Text("Search ${providers.size} providers...", color = zenithColors.textMuted, fontSize = 13.sp) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = zenithColors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = zenithColors.textPrimary,
                        unfocusedTextColor = zenithColors.textPrimary,
                        focusedBorderColor = zenithColors.accent,
                        unfocusedBorderColor = zenithColors.cardBorder,
                        focusedContainerColor = zenithColors.surfaceElevated.copy(alpha = 0.65f),
                        unfocusedContainerColor = zenithColors.surfaceElevated.copy(alpha = 0.45f)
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
                            color = if (active) zenithColors.accent else zenithColors.chipUnselected,
                            border = BorderStroke(
                                1.dp,
                                if (active) zenithColors.accent else zenithColors.chipBorder
                            ),
                            modifier = Modifier.clickable { selectedCategory = key }
                        ) {
                            Text(
                                text = label,
                                color = if (active) zenithColors.onAccent else zenithColors.textPrimary,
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
                                color = if (isSelected) zenithColors.accent.copy(alpha = 0.16f) else zenithColors.surfaceElevated.copy(alpha = 0.55f),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) zenithColors.accent else zenithColors.cardBorder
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
                                            .background(zenithColors.accent.copy(alpha = 0.2f), RoundedCornerShape(8.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Public,
                                            contentDescription = null,
                                            tint = zenithColors.accent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "All Providers (Default)",
                                            color = zenithColors.textPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Zenith unified TMDB catalog across all sources",
                                            color = zenithColors.textSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = zenithColors.accent,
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
                            color = if (isSelected) zenithColors.accent.copy(alpha = 0.16f) else zenithColors.surfaceElevated.copy(alpha = 0.55f),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) zenithColors.accent else zenithColors.cardBorder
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
                                        .background(zenithColors.surfaceElevated),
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
                                            color = zenithColors.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = provider.displayName,
                                        color = zenithColors.textPrimary,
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
                                        color = zenithColors.textSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = zenithColors.accent,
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
    val zenithColors = ZenithTheme.colors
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
                            .background(zenithColors.accent.copy(alpha = 0.15f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = null,
                            tint = zenithColors.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Text(
                        text = "Content Region",
                        color = zenithColors.textPrimary,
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
                            tint = zenithColors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Prioritize local movies and series (70% regional + 30% global hits). Currently detected country: $detectedCountryIso.",
                    color = zenithColors.textSecondary,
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
                            color = if (isSelected) zenithColors.accent.copy(alpha = 0.15f) else zenithColors.surfaceElevated.copy(alpha = 0.55f),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) zenithColors.accent else zenithColors.cardBorder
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
                                        color = zenithColors.textPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                    )
                                    Text(
                                        text = subtitle,
                                        color = zenithColors.textSecondary,
                                        fontSize = 11.sp
                                    )
                                }

                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = zenithColors.accent,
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
    val zenithColors = ZenithTheme.colors
    val coroutineScope = rememberCoroutineScope()
    var isTestingSpeed by remember { mutableStateOf(false) }
    var speedResults by remember {
        mutableStateOf<Map<com.oam.zenithmovies.core.network.AntiCensorshipDns.DnsProvider, com.oam.zenithmovies.core.network.AntiCensorshipDns.DnsSpeedResult>>(
            emptyMap()
        )
    }
    val fastestReachable = remember(speedResults, isTestingSpeed) {
        if (isTestingSpeed) null
        else speedResults.values
            .filter { it.isReachable && it.latencyMs != null }
            .minByOrNull { it.latencyMs!! }
            ?.provider
    }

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
                            .background(zenithColors.accent.copy(alpha = 0.15f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Dns,
                            contentDescription = null,
                            tint = zenithColors.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Text(
                        text = "DNS over HTTPS (DoH)",
                        color = zenithColors.textPrimary,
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
                            tint = zenithColors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Select a secure, encrypted DNS resolver to prevent ISP censorship, DNS hijacking, and tracking.",
                    color = zenithColors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val statusText = when {
                        isTestingSpeed -> "Testing live DNS latency..."
                        speedResults.isNotEmpty() -> {
                            val fastest = fastestReachable
                            val ms = fastest?.let { speedResults[it]?.latencyMs }
                            if (fastest != null && ms != null) "Fastest: ${fastest.displayName.substringBefore(" (")} ($ms ms)"
                            else "Speed test finished"
                        }
                        else -> "Choose resolver"
                    }
                    Text(
                        text = statusText,
                        color = zenithColors.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Surface(
                        onClick = {
                            if (!isTestingSpeed) {
                                isTestingSpeed = true
                                speedResults = emptyMap()
                                coroutineScope.launch {
                                    try {
                                        com.oam.zenithmovies.core.network.AntiCensorshipDns.measureAllProvidersSpeed { result ->
                                            coroutineScope.launch {
                                                speedResults = speedResults + (result.provider to result)
                                            }
                                        }
                                    } finally {
                                        isTestingSpeed = false
                                    }
                                }
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = zenithColors.accent.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, zenithColors.accent.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isTestingSpeed) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    color = zenithColors.accent,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Speed,
                                    contentDescription = null,
                                    tint = zenithColors.accent,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = when {
                                    isTestingSpeed -> "Testing..."
                                    speedResults.isNotEmpty() -> "Re-test Speed"
                                    else -> "Test Speed"
                                },
                                color = zenithColors.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                com.oam.zenithmovies.core.network.AntiCensorshipDns.DnsProvider.entries.forEach { provider ->
                    val isSelected = provider == currentProvider
                    val speedResult = speedResults[provider]
                    Surface(
                        onClick = { onSelect(provider) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) zenithColors.accent.copy(alpha = 0.15f) else zenithColors.surfaceElevated.copy(alpha = 0.55f),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (isSelected) zenithColors.accent else zenithColors.cardBorder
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
                                    color = zenithColors.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                )
                                Text(
                                    text = provider.description,
                                    color = zenithColors.textSecondary,
                                    fontSize = 11.sp
                                )
                            }

                            if (isTestingSpeed && speedResult == null) {
                                Spacer(modifier = Modifier.width(8.dp))
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    color = zenithColors.textSecondary,
                                    strokeWidth = 2.dp
                                )
                            } else if (speedResult != null) {
                                Spacer(modifier = Modifier.width(8.dp))
                                val isFastest = provider == fastestReachable
                                val latency = speedResult.latencyMs
                                val badgeColor = when {
                                    !speedResult.isReachable || latency == null -> Color(0xFFEF4444)
                                    isFastest || latency < 150L -> Color(0xFF22C55E)
                                    latency < 400L -> Color(0xFFF59E0B)
                                    else -> Color(0xFFF97316)
                                }
                                val badgeLabel = when {
                                    !speedResult.isReachable || latency == null -> "Blocked"
                                    isFastest -> "Fastest • ${latency} ms"
                                    else -> "${latency} ms"
                                }
                                Box(
                                    modifier = Modifier
                                        .background(badgeColor.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                                        .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = badgeLabel,
                                        color = badgeColor,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            if (isSelected) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = zenithColors.accent,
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
 * Restart App Prompt Dialog after successful restoration.
 */
@Composable
fun RestartAppDialog(
    backdrop: LayerBackdrop? = null,
    restoreResult: BackupRestoreResult? = null,
    onDismiss: () -> Unit,
    onRestartConfirmed: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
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
                        .background(zenithColors.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = "Restart",
                        tint = zenithColors.accent,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Backup Restored!",
                    color = zenithColors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(8.dp))

                val detailLine = if (restoreResult != null) {
                    "Restored ${restoreResult.restoredWatchItems} watch progress item(s), ${restoreResult.restoredServerPrefs} server preference(s), and all app settings from your local backup file.\n\nRestart Zenith Movies now to load all restored data fresh into memory?"
                } else {
                    "Your watch history, server preferences, and app settings have been successfully restored from your local backup.\n\nRestart Zenith Movies now to load all restored data fresh into memory?"
                }
                Text(
                    text = detailLine,
                    color = zenithColors.textSecondary,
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
                        border = androidx.compose.foundation.BorderStroke(1.dp, zenithColors.cardBorder)
                    ) {
                        Text(text = "Later", color = zenithColors.textSecondary, fontSize = 13.sp)
                    }

                    Button(
                        onClick = onRestartConfirmed,
                        modifier = Modifier
                            .weight(1.3f)
                            .height(46.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = zenithColors.accent),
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

private enum class CategoryIconAnimStyle {
    PULSE,
    SWAY,
    SHAKE,
    BOB,
    ROTATE_SLOW
}

private enum class SettingsCategory(
    val title: String,
    val icon: ImageVector,
    val tintColor: Color,
    val tintColorEnd: Color,
    val animStyle: CategoryIconAnimStyle
) {
    APPEARANCE(
        title = "Appearance & Behavior",
        icon = Icons.Rounded.WbSunny,
        tintColor = Color(0xFF6B63FF),
        tintColorEnd = Color(0xFF473FE0),
        animStyle = CategoryIconAnimStyle.SWAY
    ),
    HAPTICS(
        title = "Haptics & Vibration",
        icon = Icons.Rounded.Bolt,
        tintColor = Color(0xFF9353FF),
        tintColorEnd = Color(0xFF6D28D9),
        animStyle = CategoryIconAnimStyle.SHAKE
    ),
    STREAMING(
        title = "Streaming & Playback",
        icon = Icons.Rounded.PlayArrow,
        tintColor = Color(0xFFF95738),
        tintColorEnd = Color(0xFFDC3A1E),
        animStyle = CategoryIconAnimStyle.PULSE
    ),
    NETWORK(
        title = "Network & Anti-Censorship",
        icon = Icons.Rounded.Shield,
        tintColor = Color(0xFF14B8E4),
        tintColorEnd = Color(0xFF0284C7),
        animStyle = CategoryIconAnimStyle.BOB
    ),
    DOWNLOADS(
        title = "Downloads & Storage",
        icon = TablerIcons.Download,
        tintColor = Color(0xFF1EC76B),
        tintColorEnd = Color(0xFF129A4F),
        animStyle = CategoryIconAnimStyle.BOB
    ),
    BACKUP(
        title = "Local Backup & Restore",
        icon = Icons.Rounded.CloudUpload,
        tintColor = Color(0xFFF59E0B),
        tintColorEnd = Color(0xFFD97706),
        animStyle = CategoryIconAnimStyle.PULSE
    ),
    UPDATES(
        title = "App Updates & Remote Config",
        icon = Icons.Rounded.Autorenew,
        tintColor = Color(0xFF10B981),
        tintColorEnd = Color(0xFF059669),
        animStyle = CategoryIconAnimStyle.ROTATE_SLOW
    ),
    ABOUT(
        title = "About Zenith Movies",
        icon = Icons.Rounded.Info,
        tintColor = Color(0xFF2979FF),
        tintColorEnd = Color(0xFF1565C0),
        animStyle = CategoryIconAnimStyle.PULSE
    )
}

@Composable
private fun AnimatedSettingsCategoryIcon(
    category: SettingsCategory,
    performanceMode: Boolean,
    size: androidx.compose.ui.unit.Dp = 42.dp
) {
    val badgeShape = RoundedCornerShape(12.dp)
    val topSpecular = remember(category.tintColor) { lerp(category.tintColor, Color.White, 0.24f) }
    val phase: Float = if (performanceMode) {
        0.5f
    } else {
        val transition = rememberInfiniteTransition(label = "CategoryIcon_${category.name}")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = when (category.animStyle) {
                        CategoryIconAnimStyle.SHAKE -> 650
                        CategoryIconAnimStyle.BOB -> 1150
                        CategoryIconAnimStyle.SWAY -> 1300
                        CategoryIconAnimStyle.PULSE -> 1200
                        CategoryIconAnimStyle.ROTATE_SLOW -> 3800
                    },
                    easing = if (category.animStyle == CategoryIconAnimStyle.ROTATE_SLOW) LinearEasing else FastOutSlowInEasing
                ),
                repeatMode = if (category.animStyle == CategoryIconAnimStyle.ROTATE_SLOW) RepeatMode.Restart else RepeatMode.Reverse
            ),
            label = "CategoryIconPhase_${category.name}"
        )
        animated
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .shadow(
                elevation = if (performanceMode) 0.dp else 6.dp,
                shape = badgeShape,
                ambientColor = category.tintColor.copy(alpha = 0.45f),
                spotColor = category.tintColor.copy(alpha = 0.45f)
            )
            .clip(badgeShape)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(topSpecular, category.tintColor, category.tintColorEnd)
                ),
                shape = badgeShape
            )
            .border(
                width = 0.85.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.38f),
                        Color.White.copy(alpha = 0.06f)
                    )
                ),
                shape = badgeShape
            )
    ) {
        Icon(
            imageVector = category.icon,
            contentDescription = category.title,
            tint = Color.White,
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer {
                    if (!performanceMode) {
                        when (category.animStyle) {
                            CategoryIconAnimStyle.PULSE -> {
                                val s = 0.92f + (phase * 0.18f)
                                scaleX = s
                                scaleY = s
                            }
                            CategoryIconAnimStyle.SWAY -> {
                                rotationZ = (phase - 0.5f) * 18f
                            }
                            CategoryIconAnimStyle.SHAKE -> {
                                val swing = (phase - 0.5f) * 2f
                                rotationZ = swing * 11f
                                translationX = swing * 1.6.dp.toPx()
                            }
                            CategoryIconAnimStyle.BOB -> {
                                translationY = (phase - 0.5f) * 4.dp.toPx()
                            }
                            CategoryIconAnimStyle.ROTATE_SLOW -> {
                                rotationZ = phase * 360f
                            }
                        }
                    }
                }
        )
    }
}

@Composable
private fun SettingsCategoryHubRow(
    category: SettingsCategory,
    subtitle: String,
    performanceMode: Boolean,
    onClick: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
    val cardShape = RoundedCornerShape(16.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (zenithColors.isDark) {
                    Modifier
                } else {
                    Modifier.shadow(
                        elevation = 5.dp,
                        shape = cardShape,
                        ambientColor = Color(0xFF0F172A).copy(alpha = 0.08f),
                        spotColor = Color(0xFF0F172A).copy(alpha = 0.08f)
                    )
                }
            )
            .clip(cardShape)
            .background(
                brush = Brush.verticalGradient(
                    colors = if (zenithColors.isDark) {
                        listOf(
                            zenithColors.surface.copy(alpha = 0.96f),
                            zenithColors.surface.copy(alpha = 0.86f)
                        )
                    } else {
                        listOf(
                            Color.White,
                            Color(0xFFFAFBFD)
                        )
                    }
                ),
                shape = cardShape
            )
            .border(
                BorderStroke(
                    0.95.dp,
                    Brush.verticalGradient(
                        colors = if (zenithColors.isDark) {
                            listOf(
                                Color.White.copy(alpha = 0.14f),
                                category.tintColor.copy(alpha = 0.24f)
                            )
                        } else {
                            listOf(
                                zenithColors.cardBorder,
                                category.tintColor.copy(alpha = 0.30f)
                            )
                        }
                    )
                ),
                cardShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp)
    ) {
        AnimatedSettingsCategoryIcon(
            category = category,
            performanceMode = performanceMode
        )

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = category.title,
                color = zenithColors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = zenithColors.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = zenithColors.textMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SettingsSubPageHeader(
    category: SettingsCategory,
    performanceMode: Boolean,
    onBack: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(zenithColors.surface.copy(alpha = if (zenithColors.isDark) 0.92f else 0.98f), CircleShape)
                .border(
                    BorderStroke(
                        0.85.dp,
                        if (zenithColors.isDark) Color.White.copy(alpha = 0.16f) else zenithColors.cardBorder
                    ),
                    CircleShape
                )
                .clickable(onClick = onBack)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = zenithColors.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        AnimatedSettingsCategoryIcon(
            category = category,
            performanceMode = performanceMode,
            size = 38.dp
        )

        Spacer(modifier = Modifier.width(12.dp))

        Text(
            text = category.title,
            color = zenithColors.textPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SettingsSectionTitle(
    title: String,
    accentTint: Color,
    isFirst: Boolean = false
) {
    val zenithColors = ZenithTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 4.dp,
                end = 4.dp,
                top = if (isFirst) 2.dp else 10.dp,
                bottom = 2.dp
            )
    ) {
        Box(
            modifier = Modifier
                .size(width = 3.dp, height = 13.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(accentTint)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title.uppercase(Locale.getDefault()),
            color = zenithColors.textMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.9.sp
        )
    }
}

@Composable
private fun SettingsOptionCard(
    accentTint: Color = ZenithTheme.colors.accent,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val zenithColors = ZenithTheme.colors
    val cardShape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (zenithColors.isDark || zenithColors.performanceMode) {
                    Modifier
                } else {
                    Modifier.shadow(
                        elevation = 4.dp,
                        shape = cardShape,
                        ambientColor = Color(0xFF0F172A).copy(alpha = 0.06f),
                        spotColor = Color(0xFF0F172A).copy(alpha = 0.06f)
                    )
                }
            )
            .clip(cardShape)
            .background(
                brush = Brush.verticalGradient(
                    colors = if (zenithColors.isDark) {
                        listOf(
                            zenithColors.surface.copy(alpha = 0.96f),
                            zenithColors.surface.copy(alpha = 0.88f)
                        )
                    } else {
                        listOf(
                            Color.White,
                            Color(0xFFFAFBFD)
                        )
                    }
                ),
                shape = cardShape
            )
            .border(
                BorderStroke(
                    0.9.dp,
                    Brush.verticalGradient(
                        colors = if (zenithColors.isDark) {
                            listOf(
                                Color.White.copy(alpha = 0.12f),
                                accentTint.copy(alpha = 0.18f)
                            )
                        } else {
                            listOf(
                                zenithColors.cardBorder,
                                accentTint.copy(alpha = 0.24f)
                            )
                        }
                    )
                ),
                cardShape
            )
    ) {
        content()
    }
}

@Composable
private fun SettingsIconBadge(
    icon: ImageVector,
    tintColor: Color,
    modifier: Modifier = Modifier
) {
    val zenithColors = ZenithTheme.colors
    val badgeShape = RoundedCornerShape(11.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(36.dp)
            .clip(badgeShape)
            .background(
                color = tintColor.copy(alpha = if (zenithColors.isDark) 0.16f else 0.12f),
                shape = badgeShape
            )
            .border(
                width = 0.8.dp,
                color = tintColor.copy(alpha = if (zenithColors.isDark) 0.30f else 0.24f),
                shape = badgeShape
            )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tintColor,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun SettingsClickableRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    iconTint: Color = ZenithTheme.colors.accent,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingsIconBadge(
            icon = icon,
            tintColor = iconTint
        )

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = zenithColors.textPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = zenithColors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = zenithColors.textMuted,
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
    iconTint: Color = ZenithTheme.colors.accent,
    onCheckedChange: (Boolean) -> Unit
) {
    val zenithColors = ZenithTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingsIconBadge(
            icon = icon,
            tintColor = iconTint
        )

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = zenithColors.textPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = zenithColors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = zenithColors.onAccent,
                checkedTrackColor = zenithColors.accent,
                uncheckedThumbColor = if (zenithColors.isDark) Color(0xFFA0A0A0) else Color.White,
                uncheckedTrackColor = zenithColors.chipBorder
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
    val zenithColors = ZenithTheme.colors
    SettingsGlassModal(
        backdrop = backdrop,
        onDismiss = onDismiss,
        widthFraction = 0.90f
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Hide Bad Qualities",
                    color = zenithColors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Selected qualities are hidden unless no better streams exist for that movie.",
                    color = zenithColors.textSecondary,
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
                                color = zenithColors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = label,
                                color = zenithColors.textSecondary,
                                fontSize = 11.5.sp
                            )
                        }
                        Switch(
                            checked = isExcluded,
                            onCheckedChange = { onToggleQuality(tag) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = zenithColors.onAccent,
                                checkedTrackColor = zenithColors.accent,
                                uncheckedThumbColor = if (zenithColors.isDark) Color(0xFFA0A0A0) else Color.White,
                                uncheckedTrackColor = zenithColors.chipBorder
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
                        Text("Show All", color = zenithColors.textSecondary)
                    }
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = zenithColors.accent)
                    ) {
                        Text("Done", color = zenithColors.onAccent, fontWeight = FontWeight.Bold)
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
    val zenithColors = ZenithTheme.colors
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val sanitizedOrder = remember(providerOrder) {
        com.oam.zenithmovies.data.repository.StreamPreferencePolicy.sanitizeProviderOrder(providerOrder)
    }
    var isInspecting by remember { mutableStateOf(false) }
    var healthReports by remember {
        mutableStateOf<Map<String, com.oam.zenithmovies.data.provider.ProviderHealthReport>>(emptyMap())
    }
    SettingsGlassModal(
        backdrop = backdrop,
        onDismiss = onDismiss,
        widthFraction = 0.92f,
        cardModifier = Modifier.heightIn(max = 620.dp)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Stream Providers & Priority",
                        color = zenithColors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        onClick = {
                            if (!isInspecting) {
                                ZenithHaptics.click(context)
                                isInspecting = true
                                healthReports = emptyMap()
                                coroutineScope.launch {
                                    try {
                                        runCatching {
                                            com.oam.zenithmovies.data.provider.RemoteProviderSyncManager
                                                .getInstance(context)
                                                .syncProviders(force = true)
                                        }
                                        com.oam.zenithmovies.data.provider.ProviderHealthInspector.inspectAllProviders(
                                            providerIds = sanitizedOrder
                                        ) { report ->
                                            coroutineScope.launch {
                                                healthReports = healthReports + (report.providerId to report)
                                            }
                                        }
                                    } finally {
                                        isInspecting = false
                                    }
                                }
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = zenithColors.accent.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, zenithColors.accent.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isInspecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    color = zenithColors.accent,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Speed,
                                    contentDescription = "Test all providers",
                                    tint = zenithColors.accent,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = when {
                                    isInspecting -> "Testing..."
                                    healthReports.isNotEmpty() -> "Re-test"
                                    else -> "Test"
                                },
                                color = zenithColors.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Zenith checks providers from top to bottom. Disable slow providers or reorder your favorite first.",
                    color = zenithColors.textSecondary,
                    fontSize = 12.sp
                )
                if (isInspecting || healthReports.isNotEmpty()) {
                    val healthyCount = healthReports.values.count {
                        it.status == com.oam.zenithmovies.data.provider.ProviderHealthStatus.HEALTHY
                    }
                    val degradedCount = healthReports.values.count {
                        it.status == com.oam.zenithmovies.data.provider.ProviderHealthStatus.DEGRADED
                    }
                    val offlineCount = healthReports.values.count {
                        it.status == com.oam.zenithmovies.data.provider.ProviderHealthStatus.OFFLINE
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Deep inspection (${healthReports.size}/${sanitizedOrder.size}): $healthyCount healthy · $degradedCount degraded · $offlineCount offline",
                        color = zenithColors.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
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
                        val report = healthReports[providerId]
                        val badgeColor = when (report?.status) {
                            com.oam.zenithmovies.data.provider.ProviderHealthStatus.HEALTHY -> Color(0xFF22C55E)
                            com.oam.zenithmovies.data.provider.ProviderHealthStatus.DEGRADED -> Color(0xFFF59E0B)
                            com.oam.zenithmovies.data.provider.ProviderHealthStatus.OFFLINE -> Color(0xFFEF4444)
                            null -> zenithColors.textSecondary
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (enabled) zenithColors.surfaceElevated.copy(alpha = 0.72f) else zenithColors.surfaceElevated.copy(alpha = 0.35f),
                            border = BorderStroke(
                                1.dp,
                                if (report != null) badgeColor.copy(alpha = 0.4f) else zenithColors.cardBorder
                            )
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
                                            tint = if (index > 0) zenithColors.textPrimary else zenithColors.textMuted.copy(alpha = 0.35f),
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
                                            tint = if (index < sanitizedOrder.lastIndex) zenithColors.textPrimary else zenithColors.textMuted.copy(alpha = 0.35f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "${index + 1}. ${descriptor?.displayName ?: providerId}",
                                            color = if (enabled) zenithColors.textPrimary else zenithColors.textMuted,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isInspecting && report == null) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(12.dp),
                                                color = zenithColors.textSecondary,
                                                strokeWidth = 1.8.dp
                                            )
                                        } else if (report != null) {
                                            val badgeText = when (report.status) {
                                                com.oam.zenithmovies.data.provider.ProviderHealthStatus.HEALTHY -> "Healthy • ${report.latencyMs}ms"
                                                com.oam.zenithmovies.data.provider.ProviderHealthStatus.DEGRADED -> "Degraded • ${report.latencyMs}ms"
                                                com.oam.zenithmovies.data.provider.ProviderHealthStatus.OFFLINE -> "Offline"
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .background(badgeColor.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                                                    .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = badgeText,
                                                    color = badgeColor,
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = report?.detail ?: descriptor?.subtitle.orEmpty(),
                                        color = if (report != null) badgeColor.copy(alpha = 0.92f) else zenithColors.textSecondary,
                                        fontSize = 11.sp,
                                        maxLines = if (report != null) 2 else 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Switch(
                                    checked = enabled,
                                    onCheckedChange = { isChecked -> onToggleProvider(providerId, isChecked) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = zenithColors.onAccent,
                                        checkedTrackColor = zenithColors.accent,
                                        uncheckedThumbColor = if (zenithColors.isDark) Color(0xFFA0A0A0) else Color.White,
                                        uncheckedTrackColor = zenithColors.chipBorder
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
                        Text("Reset Order", color = zenithColors.textSecondary)
                    }
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = zenithColors.accent)
                    ) {
                        Text("Done", color = zenithColors.onAccent, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

/**
 * Liquid Glass picker modal for choosing among the 6 player seekbar styles with live previews.
 */
@Composable
private fun NavBarStyleSelectionDialog(
    currentStyle: BottomNavStyle,
    backdrop: LayerBackdrop? = null,
    onSelect: (BottomNavStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
    val previewTabs = remember {
        listOf(
            BottomNavTab.HOME,
            BottomNavTab.MOVIES,
            BottomNavTab.TV_SHOWS,
            BottomNavTab.LIVE_TV,
            BottomNavTab.SETTINGS
        )
    }
    var previewStep by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(zenithColors.performanceMode) {
        if (!zenithColors.performanceMode) {
            while (true) {
                kotlinx.coroutines.delay(1650L)
                previewStep = (previewStep + 1) % previewTabs.size
            }
        }
    }

    SettingsGlassModal(
        backdrop = backdrop,
        onDismiss = onDismiss,
        widthFraction = 0.94f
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
                        .background(zenithColors.accent.copy(alpha = 0.15f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = zenithColors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Navigation Bar Style",
                    color = zenithColors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = zenithColors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Pick a bottom navigation dock with its own silhouette, animation & transitions",
                color = zenithColors.textSecondary,
                fontSize = 12.sp
            )

            Spacer(modifier = Modifier.height(14.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 470.dp)
            ) {
                items(BottomNavStyle.entries, key = { it.id }) { style ->
                    val isSelected = style == currentStyle
                    val previewBackdrop = rememberLayerBackdrop()
                    val previewTab = previewTabs[previewStep % previewTabs.size]

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) zenithColors.accent.copy(alpha = 0.13f) else zenithColors.surfaceElevated.copy(alpha = 0.58f),
                        border = BorderStroke(
                            if (isSelected) 1.3.dp else 0.9.dp,
                            if (isSelected) zenithColors.accent else zenithColors.cardBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(style) }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = style.displayName,
                                        color = zenithColors.textPrimary,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (style == BottomNavStyle.LIQUID_GLASS_DOCK) {
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = zenithColors.chipUnselected,
                                            border = BorderStroke(0.75.dp, zenithColors.chipBorder)
                                        ) {
                                            Text(
                                                text = "Default",
                                                color = zenithColors.textSecondary,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = zenithColors.accent,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(3.dp))

                            Text(
                                text = style.tagline,
                                color = zenithColors.textSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            // Live animated miniature dock showcase (tap card anywhere to apply)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(94.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .border(0.8.dp, zenithColors.cardBorder, RoundedCornerShape(14.dp))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .layerBackdrop(previewBackdrop)
                                        .background(
                                            Brush.linearGradient(
                                                colors = if (zenithColors.isDark) {
                                                    listOf(
                                                        Color(0xFF0E1019),
                                                        zenithColors.accent.copy(alpha = 0.24f),
                                                        Color(0xFF101827)
                                                    )
                                                } else {
                                                    listOf(
                                                        Color(0xFFE2E8F0),
                                                        zenithColors.accent.copy(alpha = 0.16f),
                                                        Color(0xFFDBEAFE)
                                                    )
                                                }
                                            )
                                        )
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp)
                                        .graphicsLayer {
                                            scaleX = 0.90f
                                            scaleY = 0.90f
                                        }
                                ) {
                                    FloatingGlassBottomBar(
                                        selectedTab = previewTab,
                                        backdrop = previewBackdrop,
                                        onTabSelected = { onSelect(style) },
                                        tabs = previewTabs,
                                        style = style,
                                        applySystemBarInsets = false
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
private fun PlayerSeekbarStyleSelectionDialog(
    currentStyle: PlayerSeekbarStyle,
    backdrop: LayerBackdrop? = null,
    onSelect: (PlayerSeekbarStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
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
                        .background(zenithColors.accent.copy(alpha = 0.15f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.LinearScale,
                        contentDescription = null,
                        tint = zenithColors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Player Seekbar Style",
                    color = zenithColors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = zenithColors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Choose how the playback timeline looks on the player screen",
                color = zenithColors.textSecondary,
                fontSize = 12.sp
            )

            Spacer(modifier = Modifier.height(14.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                items(PlayerSeekbarStyle.entries, key = { it.id }) { style ->
                    val isSelected = style == currentStyle
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) zenithColors.accent.copy(alpha = 0.14f) else zenithColors.surfaceElevated.copy(alpha = 0.55f),
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) zenithColors.accent else zenithColors.cardBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(style) }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = style.displayName,
                                    color = zenithColors.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = zenithColors.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(3.dp))

                            Text(
                                text = style.description,
                                color = zenithColors.textSecondary,
                                fontSize = 11.5.sp
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            // Live visual preview of this seekbar style on a dark player strip
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF0A0A10))
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                PlayerSeekbarCanvas(
                                    style = style,
                                    progressFraction = 0.62f,
                                    bufferedFraction = 0.80f,
                                    isDragging = isSelected
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private val ACCENT_PRESET_COLORS = listOf(
    MaterialYouAccentResolver.DEFAULT_RED_ARGB,
    0xFF7C4DFF.toInt(), // Electric Violet
    0xFF2979FF.toInt(), // Ocean Blue
    0xFF00E5FF.toInt(), // Cyan Teal
    0xFF00E676.toInt(), // Emerald Mint
    0xFFFFB300.toInt(), // Gold Amber
    0xFFFF6D00.toInt(), // Sunset Orange
    0xFFFF2E93.toInt()  // Neon Rose
)

/**
 * Liquid Glass modal allowing users to switch between Zenith Red (Default),
 * OEM-universal Material You (Wallpaper Colors), or a full Custom Color Picker.
 */
@Composable
private fun AppAccentSelectionDialog(
    currentMode: AppAccentMode,
    customAccentArgb: Int,
    backdrop: LayerBackdrop? = null,
    onSelectDefaultRed: () -> Unit,
    onSelectMaterialYou: () -> Unit,
    onApplyCustomColor: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val dynamicInfo = remember(context, zenithColors.isDark, zenithColors.accent) {
        MaterialYouAccentResolver.resolveDynamicAccent(context, isDark = zenithColors.isDark)
    }

    val initialHsv = remember(customAccentArgb, zenithColors.isDark) {
        MaterialYouAccentResolver.rgbToHsv(
            MaterialYouAccentResolver.sanitizeCustomAccentForUi(customAccentArgb, zenithColors.isDark)
        )
    }
    var selectedMode by remember { mutableStateOf(currentMode) }
    var hue by remember { mutableStateOf(initialHsv[0]) }
    var sat by remember { mutableStateOf(initialHsv[1].coerceAtLeast(0.25f)) }
    var brightness by remember { mutableStateOf(initialHsv[2].coerceAtLeast(0.55f)) }
    var hexInput by remember {
        mutableStateOf(MaterialYouAccentResolver.formatHexRgb(customAccentArgb).removePrefix("#"))
    }
    val pickerArgb = remember(hue, sat, brightness, zenithColors.isDark) {
        MaterialYouAccentResolver.sanitizeCustomAccentForUi(
            MaterialYouAccentResolver.hsvToRgb(hue, sat, brightness),
            zenithColors.isDark
        )
    }

    fun updatePickerFromArgb(argb: Int) {
        val safe = MaterialYouAccentResolver.sanitizeCustomAccentForUi(argb, zenithColors.isDark)
        val hsv = MaterialYouAccentResolver.rgbToHsv(safe)
        hue = hsv[0]
        sat = hsv[1]
        brightness = hsv[2]
        hexInput = MaterialYouAccentResolver.formatHexRgb(safe).removePrefix("#")
        selectedMode = AppAccentMode.CUSTOM
    }

    SettingsGlassModal(
        backdrop = backdrop,
        onDismiss = onDismiss,
        widthFraction = 0.92f
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(zenithColors.accentSoft, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Palette,
                            contentDescription = null,
                            tint = zenithColors.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "App Accent & Material You",
                        color = zenithColors.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = zenithColors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Matches wallpaper colors on HyperOS, OxygenOS, OriginOS, One UI & Pixel, or use a custom accent.",
                    color = zenithColors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }

            // 1. Default Red
            item {
                AccentModeCard(
                    title = AppAccentMode.DEFAULT_RED.displayName,
                    subtitle = "Classic signature crimson (#E50914)",
                    swatchColor = Color(MaterialYouAccentResolver.DEFAULT_RED_ARGB),
                    isSelected = selectedMode == AppAccentMode.DEFAULT_RED,
                    activeAccent = zenithColors.accent,
                    onClick = { onSelectDefaultRed() }
                )
            }

            // 2. Material You (Wallpaper)
            item {
                val materialSubtitle = if (dynamicInfo.isSystemWallpaperSupported) {
                    "Wallpaper • ${dynamicInfo.oemUiLabel} (${dynamicInfo.sourceLabel})"
                } else {
                    "Requires Android 8.1+ (falls back cleanly on older versions)"
                }
                AccentModeCard(
                    title = AppAccentMode.MATERIAL_YOU.displayName,
                    subtitle = materialSubtitle,
                    swatchColor = Color(dynamicInfo.accentArgb),
                    isSelected = selectedMode == AppAccentMode.MATERIAL_YOU,
                    activeAccent = zenithColors.accent,
                    onClick = { onSelectMaterialYou() }
                )
            }

            // 3. Custom Color Option + Color Picker
            item {
                AccentModeCard(
                    title = AppAccentMode.CUSTOM.displayName,
                    subtitle = "Selected: ${MaterialYouAccentResolver.formatHexRgb(pickerArgb)}",
                    swatchColor = Color(pickerArgb),
                    isSelected = selectedMode == AppAccentMode.CUSTOM,
                    activeAccent = zenithColors.accent,
                    onClick = { selectedMode = AppAccentMode.CUSTOM }
                )
            }

            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = zenithColors.surfaceElevated.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, zenithColors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Color Swatches & Custom Picker",
                            color = zenithColors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )

                        // Quick Preset Swatches
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(ACCENT_PRESET_COLORS) { swatchArgb ->
                                val isCurrentSwatch = selectedMode == AppAccentMode.CUSTOM &&
                                    (swatchArgb and 0xFFFFFF) == (pickerArgb and 0xFFFFFF)
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color(swatchArgb))
                                        .border(
                                            width = if (isCurrentSwatch) 2.5.dp else 1.dp,
                                            color = if (isCurrentSwatch) Color.White else Color.White.copy(alpha = 0.25f),
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            ZenithHaptics.tick(context)
                                            updatePickerFromArgb(swatchArgb)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isCurrentSwatch) {
                                        val checkTint = Color(
                                            MaterialYouAccentResolver.computeOnAccentArgb(swatchArgb)
                                        )
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = checkTint,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Rainbow Hue Slider
                        ColorSpectrumBar(
                            label = "Hue",
                            valueText = "${hue.toInt()}°",
                            fraction = (hue / 360f).coerceIn(0f, 1f),
                            gradientColors = listOf(
                                Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red
                            ),
                            thumbColor = Color(MaterialYouAccentResolver.hsvToRgb(hue, 1f, 1f)),
                            onFractionChange = { f ->
                                hue = (f * 360f).coerceIn(0f, 360f)
                                val next = MaterialYouAccentResolver.hsvToRgb(hue, sat, brightness)
                                hexInput = MaterialYouAccentResolver.formatHexRgb(next).removePrefix("#")
                                selectedMode = AppAccentMode.CUSTOM
                            }
                        )

                        // Saturation Slider
                        ColorSpectrumBar(
                            label = "Saturation",
                            valueText = "${(sat * 100).toInt()}%",
                            fraction = sat.coerceIn(0f, 1f),
                            gradientColors = listOf(
                                Color(MaterialYouAccentResolver.hsvToRgb(hue, 0.08f, brightness)),
                                Color(MaterialYouAccentResolver.hsvToRgb(hue, 1f, brightness))
                            ),
                            thumbColor = Color(pickerArgb),
                            onFractionChange = { f ->
                                sat = f.coerceIn(0.08f, 1f)
                                val next = MaterialYouAccentResolver.hsvToRgb(hue, sat, brightness)
                                hexInput = MaterialYouAccentResolver.formatHexRgb(next).removePrefix("#")
                                selectedMode = AppAccentMode.CUSTOM
                            }
                        )

                        // Brightness Slider
                        ColorSpectrumBar(
                            label = "Brightness",
                            valueText = "${(brightness * 100).toInt()}%",
                            fraction = ((brightness - 0.35f) / 0.65f).coerceIn(0f, 1f),
                            gradientColors = listOf(
                                Color(MaterialYouAccentResolver.hsvToRgb(hue, sat, 0.35f)),
                                Color(MaterialYouAccentResolver.hsvToRgb(hue, sat, 1f))
                            ),
                            thumbColor = Color(pickerArgb),
                            onFractionChange = { f ->
                                brightness = (0.35f + f * 0.65f).coerceIn(0.35f, 1f)
                                val next = MaterialYouAccentResolver.hsvToRgb(hue, sat, brightness)
                                hexInput = MaterialYouAccentResolver.formatHexRgb(next).removePrefix("#")
                                selectedMode = AppAccentMode.CUSTOM
                            }
                        )

                        // Hex Input + Live Button Preview
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = hexInput,
                                onValueChange = { raw ->
                                    val cleaned = raw.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(6)
                                    hexInput = cleaned
                                    if (cleaned.length == 6) {
                                        MaterialYouAccentResolver.parseHexColorArgb(cleaned)?.let { parsed ->
                                            val hsv = MaterialYouAccentResolver.rgbToHsv(
                                                MaterialYouAccentResolver.sanitizeCustomAccentForDarkUi(parsed)
                                            )
                                            hue = hsv[0]
                                            sat = hsv[1]
                                            brightness = hsv[2]
                                            selectedMode = AppAccentMode.CUSTOM
                                        }
                                    }
                                },
                                singleLine = true,
                                prefix = { Text("#", color = zenithColors.textSecondary, fontSize = 13.sp) },
                                label = { Text("Hex Color", fontSize = 11.sp) },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = zenithColors.textPrimary,
                                    unfocusedTextColor = zenithColors.textPrimary,
                                    focusedBorderColor = Color(pickerArgb),
                                    unfocusedBorderColor = zenithColors.cardBorder
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            )

                            val previewOnAccent = Color(MaterialYouAccentResolver.computeOnAccentArgb(pickerArgb))
                            Button(
                                onClick = { onApplyCustomColor(pickerArgb) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(pickerArgb),
                                    contentColor = previewOnAccent
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(50.dp)
                            ) {
                                Text(
                                    text = "Apply Color",
                                    color = previewOnAccent,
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

@Composable
private fun AccentModeCard(
    title: String,
    subtitle: String,
    swatchColor: Color,
    isSelected: Boolean,
    activeAccent: Color,
    onClick: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) activeAccent.copy(alpha = 0.14f) else zenithColors.surfaceElevated.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, if (isSelected) activeAccent else zenithColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(swatchColor)
                    .border(1.5.dp, Color.White.copy(alpha = 0.50f), CircleShape)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = zenithColors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    color = zenithColors.textSecondary,
                    fontSize = 11.5.sp
                )
            }
            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Selected",
                    tint = activeAccent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ColorSpectrumBar(
    label: String,
    valueText: String,
    fraction: Float,
    gradientColors: List<Color>,
    thumbColor: Color,
    onFractionChange: (Float) -> Unit
) {
    val zenithColors = ZenithTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = zenithColors.textSecondary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = valueText,
                color = zenithColors.textPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        onFractionChange((offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        onFractionChange((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    }
                }
        ) {
            val barH = 10.dp.toPx()
            val centerY = size.height / 2f
            val corner = CornerRadius(barH / 2f, barH / 2f)
            drawRoundRect(
                brush = Brush.horizontalGradient(gradientColors),
                topLeft = Offset(0f, centerY - barH / 2f),
                size = androidx.compose.ui.geometry.Size(size.width, barH),
                cornerRadius = corner
            )
            val thumbX = (size.width * fraction.coerceIn(0f, 1f))
            drawCircle(
                color = Color.White,
                radius = 9.5.dp.toPx(),
                center = Offset(thumbX, centerY)
            )
            drawCircle(
                color = thumbColor,
                radius = 6.8.dp.toPx(),
                center = Offset(thumbX, centerY)
            )
        }
    }
}
