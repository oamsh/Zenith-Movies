package com.oam.zenithmovies.data.repository

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Environment
import android.os.Process
import android.provider.Settings
import android.util.Log
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import com.oam.zenithmovies.BuildConfig
import com.oam.zenithmovies.core.haptics.HapticDuration
import com.oam.zenithmovies.core.haptics.HapticLevel
import com.oam.zenithmovies.core.haptics.HapticPreferencesManager
import com.oam.zenithmovies.core.network.AntiCensorshipDns
import com.oam.zenithmovies.data.update.OtaUpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class BackupHapticSettings(
    val isEnabled: Boolean = true,
    val level: String = "MEDIUM",
    val duration: String = "NORMAL",
    val navigationHaptics: Boolean = true,
    val playerHaptics: Boolean = true,
    val scrollHaptics: Boolean = true
)

data class BackupAmbientSettings(
    val enabled: Boolean = true,
    val styleId: String = AmbientGlowStyle.BLUR_REFLECTION.id,
    val intensityId: String = AmbientGlowIntensity.VIVID.id
)

data class BackupAppearanceSettings(
    val themeModeId: String? = null,
    val immersiveStickyScroll: Boolean = false,
    val seekbarStyleId: String? = null,
    val navBarStyleId: String? = null,
    val accentModeId: String? = null,
    val customAccentArgb: Int? = null,
    val liquidGlassEnabled: Boolean? = null,
    val performanceModeEnabled: Boolean? = null,
    val cinemaFrameRateMatching: Boolean? = null,
    val showHomeModeSwitch: Boolean? = null,
    val scrollAnimationsEnabled: Boolean? = null,
    val scrollAnimationStyleId: String? = null,
    val onDeviceRecommendationsEnabled: Boolean? = null,
    val videoSharpeningEnabled: Boolean? = null,
    val videoSharpeningLevel: String? = null,
    val cinemaAmbilightEnabled: Boolean? = null,
    val cinemaAmbilightLevel: String? = null,
    val glassPresetId: String? = null,
    val blurAmount: Float? = null,
    val glassEffectAmount: Float? = null
)

data class BackupAppSettings(
    val preferredAudioLanguage: String? = null,
    val parallelStreamingEnabled: Boolean? = null,
    val excludedQualities: List<String>? = null,
    val disabledProviders: List<String>? = null,
    val providerOrder: List<String>? = null,
    val streamingSourceModeId: String? = null,
    val autoFallbackToOttMirrors: Boolean? = null,
    val catalogProviderId: String? = null,
    val contentRegionCode: String? = null,
    val dnsProviderId: String? = null,
    val otaAutoCheckEnabled: Boolean? = null,
    val wifiOnlyDownloads: Boolean? = null,
    val haptics: BackupHapticSettings? = null,
    val ambientBackdrop: BackupAmbientSettings? = null,
    val appearance: BackupAppearanceSettings? = null,
    val downloadMetadata: Map<String, String>? = null
)

data class UserBackupBundle(
    val version: Int = CURRENT_BACKUP_VERSION,
    val deviceSyncId: String = "",
    val exportTimestamp: Long = System.currentTimeMillis(),
    val watchProgressMap: Map<String, WatchProgressItem> = emptyMap(),
    val serverPreferencesMap: Map<String, ServerPreference> = emptyMap(),
    val serverReliabilityMap: Map<String, ServerReliability> = emptyMap(),
    val appSettings: BackupAppSettings? = null,
    val metadata: Map<String, String> = emptyMap()
) {
    companion object {
        const val CURRENT_BACKUP_VERSION = 2
    }
}

data class BackupSummary(
    val watchItemCount: Int = 0,
    val serverPrefCount: Int = 0,
    val settingsIncluded: Boolean = false,
    val lastBackupTimestamp: Long = 0L,
    val lastBackupSizeBytes: Long = 0L,
    val lastRestoreTimestamp: Long = 0L,
    val localMirrorAvailable: Boolean = false
)

data class BackupRestoreResult(
    val success: Boolean,
    val message: String,
    val restoredWatchItems: Int = 0,
    val restoredServerPrefs: Int = 0,
    val restoredSettings: Boolean = false
)

/**
 * Manages full local device backup and file restoration for Zenith Movies.
 * Backs up all watch history, resume timestamps, server preferences, reliability stats,
 * provider/quality filters, DNS, region, haptics, visual behavior, and download metadata
 * into a portable local JSON file.
 */
class UserDataSyncManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _backupSummary = MutableStateFlow(loadSummary())
    val backupSummary: StateFlow<BackupSummary> = _backupSummary.asStateFlow()

    val deviceSyncId: String
        get() {
            var id = prefs.getString(KEY_SYNC_ID, null)
            if (id.isNullOrBlank()) {
                val androidId = runCatching {
                    Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
                }.getOrNull()

                id = if (!androidId.isNullOrBlank() && androidId != "9774d56d682e549c") {
                    val hash = MessageDigest.getInstance("MD5").digest(androidId.toByteArray())
                    "ZENITH-" + hash.joinToString("") { "%02x".format(it) }.take(10).uppercase()
                } else {
                    "ZENITH-" + UUID.randomUUID().toString().take(10).uppercase()
                }
                prefs.edit().putString(KEY_SYNC_ID, id).apply()
            }
            return id
        }

    init {
        scope.launch {
            checkAndAutoRestoreIfEmpty()
            refreshSummary()
        }
    }

    private fun loadSummary(): BackupSummary {
        val watchPrefs = appContext.getSharedPreferences(PREFS_WATCH_PROGRESS, Context.MODE_PRIVATE)
        val watchJson = watchPrefs.getString(KEY_WATCH_PROGRESS_MAP, null)
        val watchCount = if (!watchJson.isNullOrBlank()) {
            runCatching {
                gson.fromJson<Map<String, WatchProgressItem>>(
                    watchJson,
                    object : TypeToken<Map<String, WatchProgressItem>>() {}.type
                )?.size ?: 0
            }.getOrDefault(0)
        } else 0

        val serverCount = runCatching {
            PlaybackServerPreferenceManager.getInstance(appContext).getAllPreferencesSnapshot().size
        }.getOrDefault(0)

        return BackupSummary(
            watchItemCount = watchCount,
            serverPrefCount = serverCount,
            settingsIncluded = true,
            lastBackupTimestamp = prefs.getLong(KEY_LAST_BACKUP_TIME, 0L),
            lastBackupSizeBytes = prefs.getLong(KEY_LAST_BACKUP_SIZE, 0L),
            lastRestoreTimestamp = prefs.getLong(KEY_LAST_RESTORE_TIME, 0L),
            localMirrorAvailable = findBestMirrorFile() != null
        )
    }

    fun refreshSummary() {
        _backupSummary.value = loadSummary()
    }

    /**
     * Checks if local user data is empty (e.g. freshly installed or app data cleared).
     * If so, scans persistent local backup files to auto-restore.
     */
    suspend fun checkAndAutoRestoreIfEmpty(): Boolean = withContext(Dispatchers.IO) {
        val watchRepo = WatchProgressRepository.getInstance(appContext)
        val hasLocalWatchData = watchRepo.continueWatchingList.value.isNotEmpty()

        if (!hasLocalWatchData) {
            val restored = restoreFromPersistentStorage()
            if (restored) {
                Log.i(TAG, "Auto-restored user data from local mirror backup!")
                return@withContext true
            }
        }
        return@withContext false
    }

    /**
     * Captures a full snapshot of all Zenith Movies user data and settings.
     */
    fun createBackupBundle(): UserBackupBundle {
        val watchPrefs = appContext.getSharedPreferences(PREFS_WATCH_PROGRESS, Context.MODE_PRIVATE)
        val watchJson = watchPrefs.getString(KEY_WATCH_PROGRESS_MAP, null)
        val watchMap: Map<String, WatchProgressItem> = if (!watchJson.isNullOrBlank()) {
            runCatching {
                gson.fromJson<Map<String, WatchProgressItem>>(
                    watchJson,
                    object : TypeToken<Map<String, WatchProgressItem>>() {}.type
                )
            }.getOrNull().orEmpty()
        } else emptyMap()

        val serverPrefManager = PlaybackServerPreferenceManager.getInstance(appContext)
        val hapticConfig = HapticPreferencesManager.getInstance(appContext).currentConfig
        val ambientConfig = AmbientBackdropPreferenceManager.getInstance(appContext).currentConfig
        val appearanceConfig = AppearancePreferencesManager.getInstance(appContext).currentConfig
        val otaAutoCheck = runCatching {
            OtaUpdateManager.getInstance(appContext).autoCheckEnabled.value
        }.getOrNull()

        val downloadMetaPrefs = appContext.getSharedPreferences(PREFS_DOWNLOAD_META, Context.MODE_PRIVATE)
        val downloadMetaMap = downloadMetaPrefs.all
            .mapNotNull { (k, v) -> (v as? String)?.let { k to it } }
            .toMap()
            .takeIf { it.isNotEmpty() }

        val appSettings = BackupAppSettings(
            preferredAudioLanguage = serverPrefManager.getPreferredAudioLanguage(),
            parallelStreamingEnabled = serverPrefManager.isParallelStreamingEnabled(),
            excludedQualities = serverPrefManager.getExcludedQualities().sorted(),
            disabledProviders = serverPrefManager.getDisabledProviders().sorted(),
            providerOrder = serverPrefManager.getProviderOrder(),
            streamingSourceModeId = serverPrefManager.getStreamingSourceMode().id,
            autoFallbackToOttMirrors = serverPrefManager.isAutoFallbackToOttMirrorsEnabled(),
            catalogProviderId = CatalogProviderManager.getSelectedProviderId(),
            contentRegionCode = ContentRegionManager.selectedRegionFlow.value.code,
            dnsProviderId = AntiCensorshipDns.activeProvider.id,
            otaAutoCheckEnabled = otaAutoCheck,
            wifiOnlyDownloads = appearanceConfig.wifiOnlyDownloads,
            haptics = BackupHapticSettings(
                isEnabled = hapticConfig.isEnabled,
                level = hapticConfig.level.name,
                duration = hapticConfig.duration.name,
                navigationHaptics = hapticConfig.navigationHaptics,
                playerHaptics = hapticConfig.playerHaptics,
                scrollHaptics = hapticConfig.scrollHaptics
            ),
            ambientBackdrop = BackupAmbientSettings(
                enabled = ambientConfig.enabled,
                styleId = ambientConfig.style.id,
                intensityId = ambientConfig.intensity.id
            ),
            appearance = BackupAppearanceSettings(
                themeModeId = appearanceConfig.themeMode.id,
                immersiveStickyScroll = appearanceConfig.immersiveStickyScroll,
                seekbarStyleId = appearanceConfig.seekbarStyle.id,
                navBarStyleId = appearanceConfig.navBarStyle.id,
                accentModeId = appearanceConfig.accentMode.id,
                customAccentArgb = appearanceConfig.customAccentArgb,
                liquidGlassEnabled = appearanceConfig.liquidGlassEnabled,
                performanceModeEnabled = appearanceConfig.performanceModeEnabled,
                cinemaFrameRateMatching = appearanceConfig.cinemaFrameRateMatching,
                showHomeModeSwitch = appearanceConfig.showHomeModeSwitch,
                scrollAnimationsEnabled = appearanceConfig.scrollAnimationsEnabled,
                scrollAnimationStyleId = appearanceConfig.scrollAnimationStyle.id,
                onDeviceRecommendationsEnabled = appearanceConfig.onDeviceRecommendationsEnabled,
                videoSharpeningEnabled = appearanceConfig.videoSharpeningEnabled,
                videoSharpeningLevel = appearanceConfig.videoSharpeningLevel,
                cinemaAmbilightEnabled = appearanceConfig.cinemaAmbilightEnabled,
                cinemaAmbilightLevel = appearanceConfig.cinemaAmbilightLevel,
                glassPresetId = appearanceConfig.glassPreset.id,
                blurAmount = appearanceConfig.blurAmount,
                glassEffectAmount = appearanceConfig.glassEffectAmount
            ),
            downloadMetadata = downloadMetaMap
        )

        return UserBackupBundle(
            version = UserBackupBundle.CURRENT_BACKUP_VERSION,
            deviceSyncId = deviceSyncId,
            exportTimestamp = System.currentTimeMillis(),
            watchProgressMap = watchMap,
            serverPreferencesMap = serverPrefManager.getAllPreferencesSnapshot(),
            serverReliabilityMap = serverPrefManager.getServerReliabilitySnapshot(),
            appSettings = appSettings,
            metadata = mapOf(
                "appName" to "ZenithMovies",
                "appVersion" to BuildConfig.VERSION_NAME,
                "versionCode" to BuildConfig.VERSION_CODE.toString(),
                "os" to "Android"
            )
        )
    }

    /**
     * Restores all user data and preferences synchronously from [bundle].
     */
    fun applyBackupBundle(bundle: UserBackupBundle): Boolean {
        return try {
            // 1. Watch progress & resume history
            val watchPrefs = appContext.getSharedPreferences(PREFS_WATCH_PROGRESS, Context.MODE_PRIVATE)
            if (bundle.watchProgressMap.isNotEmpty() || bundle.version >= 2) {
                val json = gson.toJson(bundle.watchProgressMap)
                watchPrefs.edit().putString(KEY_WATCH_PROGRESS_MAP, json).commit()
                WatchProgressRepository.getInstance(appContext).reloadFromStorage()
            }

            // 2. Server preferences, reliability & streaming filters
            val serverPrefManager = PlaybackServerPreferenceManager.getInstance(appContext)
            val settings = bundle.appSettings
            serverPrefManager.restoreBackupData(
                preferencesMap = if (bundle.serverPreferencesMap.isNotEmpty() || bundle.version >= 2) {
                    bundle.serverPreferencesMap
                } else null,
                reliabilityMap = if (bundle.serverReliabilityMap.isNotEmpty() || bundle.version >= 2) {
                    bundle.serverReliabilityMap
                } else null,
                preferredAudioLang = settings?.preferredAudioLanguage,
                parallelStreaming = settings?.parallelStreamingEnabled,
                excludedQualities = settings?.excludedQualities,
                disabledProviders = settings?.disabledProviders,
                providerOrder = settings?.providerOrder,
                streamingSourceModeId = settings?.streamingSourceModeId,
                autoFallbackToOttMirrors = settings?.autoFallbackToOttMirrors
            )

            // 3. App-wide preferences
            if (settings != null) {
                settings.catalogProviderId?.let { CatalogProviderManager.selectProvider(it) }

                settings.contentRegionCode?.let { regionCode ->
                    val region = ContentRegion.fromCode(regionCode)
                    ContentRegionManager.setSelectedRegion(appContext, region)
                }

                settings.dnsProviderId?.let { dnsId ->
                    val dnsProvider = AntiCensorshipDns.DnsProvider.entries.firstOrNull { it.id == dnsId }
                    if (dnsProvider != null) {
                        AntiCensorshipDns.saveDnsProvider(appContext, dnsProvider)
                    }
                }

                settings.otaAutoCheckEnabled?.let { autoCheck ->
                    runCatching { OtaUpdateManager.getInstance(appContext).setAutoCheckEnabled(autoCheck) }
                }

                settings.haptics?.let { h ->
                    val hapticMgr = HapticPreferencesManager.getInstance(appContext)
                    hapticMgr.setEnabled(h.isEnabled)
                    runCatching { HapticLevel.valueOf(h.level) }.getOrNull()?.let { hapticMgr.setLevel(it) }
                    runCatching { HapticDuration.valueOf(h.duration) }.getOrNull()?.let { hapticMgr.setDuration(it) }
                    hapticMgr.setNavigationHaptics(h.navigationHaptics)
                    hapticMgr.setPlayerHaptics(h.playerHaptics)
                    hapticMgr.setScrollHaptics(h.scrollHaptics)
                }

                settings.ambientBackdrop?.let { a ->
                    val ambientMgr = AmbientBackdropPreferenceManager.getInstance(appContext)
                    ambientMgr.setEnabled(a.enabled)
                    ambientMgr.setStyle(AmbientGlowStyle.fromId(a.styleId))
                    ambientMgr.setIntensity(AmbientGlowIntensity.fromId(a.intensityId))
                }

                settings.appearance?.let { ap ->
                    val appearanceMgr = AppearancePreferencesManager.getInstance(appContext)
                    ap.themeModeId?.let { modeId ->
                        appearanceMgr.setThemeMode(AppThemeMode.fromId(modeId))
                    }
                    appearanceMgr.setImmersiveStickyScroll(ap.immersiveStickyScroll)
                    ap.seekbarStyleId?.let { styleId ->
                        appearanceMgr.setSeekbarStyle(PlayerSeekbarStyle.fromId(styleId))
                    }
                    ap.navBarStyleId?.let { styleId ->
                        appearanceMgr.setNavBarStyle(BottomNavStyle.fromId(styleId))
                    }
                    ap.customAccentArgb?.let { argb ->
                        appearanceMgr.setCustomAccentArgb(argb)
                    }
                    ap.accentModeId?.let { modeId ->
                        appearanceMgr.setAccentMode(AppAccentMode.fromId(modeId))
                    }
                    ap.liquidGlassEnabled?.let { enabled ->
                        appearanceMgr.setLiquidGlassEnabled(enabled)
                    }
                    ap.performanceModeEnabled?.let { enabled ->
                        appearanceMgr.setPerformanceModeEnabled(enabled)
                    }
                    ap.cinemaFrameRateMatching?.let { enabled ->
                        appearanceMgr.setCinemaFrameRateMatching(enabled)
                    }
                    ap.showHomeModeSwitch?.let { enabled ->
                        appearanceMgr.setShowHomeModeSwitch(enabled)
                    }
                    ap.scrollAnimationsEnabled?.let { enabled ->
                        appearanceMgr.setScrollAnimationsEnabled(enabled)
                    }
                    ap.scrollAnimationStyleId?.let { styleId ->
                        appearanceMgr.setScrollAnimationStyle(ScrollAnimationStyle.fromId(styleId))
                    }
                    ap.onDeviceRecommendationsEnabled?.let { enabled ->
                        appearanceMgr.setOnDeviceRecommendationsEnabled(enabled)
                    }
                    ap.videoSharpeningEnabled?.let { enabled ->
                        appearanceMgr.setVideoSharpeningEnabled(enabled)
                    }
                    ap.videoSharpeningLevel?.let { lvl ->
                        appearanceMgr.setVideoSharpeningLevel(lvl)
                    }
                    ap.cinemaAmbilightEnabled?.let { enabled ->
                        appearanceMgr.setCinemaAmbilightEnabled(enabled)
                    }
                    ap.cinemaAmbilightLevel?.let { lvl ->
                        appearanceMgr.setCinemaAmbilightLevel(lvl)
                    }
                    ap.blurAmount?.let { blur ->
                        appearanceMgr.setBlurAmount(blur)
                    }
                    ap.glassEffectAmount?.let { glass ->
                        appearanceMgr.setGlassEffectAmount(glass)
                    }
                    ap.glassPresetId?.let { id ->
                        val preset = GlassStylePreset.fromId(id)
                        if (preset.isSelectablePreset && ap.blurAmount == null && ap.glassEffectAmount == null) {
                            appearanceMgr.applyGlassPreset(preset)
                        }
                    }
                }
                settings.wifiOnlyDownloads?.let { wifiOnly ->
                    AppearancePreferencesManager.getInstance(appContext).setWifiOnlyDownloads(wifiOnly)
                }

                settings.downloadMetadata?.let { metaMap ->
                    val dlPrefs = appContext.getSharedPreferences(PREFS_DOWNLOAD_META, Context.MODE_PRIVATE)
                    val editor = dlPrefs.edit().clear()
                    metaMap.forEach { (k, v) -> editor.putString(k, v) }
                    editor.commit()
                }
            }

            prefs.edit()
                .putLong(KEY_LAST_RESTORE_TIME, System.currentTimeMillis())
                .commit()

            saveToPersistentStorage(bundle)
            refreshSummary()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply backup bundle", e)
            false
        }
    }

    /**
     * Saves an automatic local mirror to public Documents and Downloads folders.
     */
    fun saveToPersistentStorage(bundle: UserBackupBundle = createBackupBundle()) {
        scope.launch {
            writeMirrorFiles(bundle)
            refreshSummary()
        }
    }

    private fun writeMirrorFiles(bundle: UserBackupBundle): Long {
        return try {
            val json = serializeBackupBundle(bundle)
            val bytes = json.toByteArray(Charsets.UTF_8).size.toLong()

            val docsDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                LOCAL_DIR_NAME
            )
            if (!docsDir.exists()) docsDir.mkdirs()
            File(docsDir, LOCAL_MIRROR_FILE).writeText(json)
            File(docsDir, WATCH_MIRROR_FILE).writeText(gson.toJson(bundle.watchProgressMap))

            val downloadsDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                LOCAL_DIR_NAME
            )
            if (!downloadsDir.exists()) downloadsDir.mkdirs()
            File(downloadsDir, LOCAL_MIRROR_FILE).writeText(json)

            // Also keep an internal copy in filesDir so mirror works even without external storage permissions
            File(appContext.filesDir, LOCAL_MIRROR_FILE).writeText(json)

            bytes
        } catch (e: Exception) {
            Log.w(TAG, "Local mirror write notice: ${e.message}")
            runCatching {
                val json = serializeBackupBundle(bundle)
                File(appContext.filesDir, LOCAL_MIRROR_FILE).writeText(json)
                json.toByteArray(Charsets.UTF_8).size.toLong()
            }.getOrDefault(0L)
        }
    }

    private fun findBestMirrorFile(): File? {
        val candidates = listOf(
            File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), LOCAL_DIR_NAME), LOCAL_MIRROR_FILE),
            File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), LOCAL_DIR_NAME), LOCAL_MIRROR_FILE),
            File(appContext.filesDir, LOCAL_MIRROR_FILE),
            File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), LOCAL_DIR_NAME), WATCH_MIRROR_FILE)
        )
        return candidates.firstOrNull { it.exists() && it.length() > 0L }
    }

    /**
     * Restores data from the newest available local mirror file.
     */
    fun restoreFromPersistentStorage(): Boolean {
        val candidates = listOf(
            File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), LOCAL_DIR_NAME), LOCAL_MIRROR_FILE),
            File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), LOCAL_DIR_NAME), LOCAL_MIRROR_FILE),
            File(appContext.filesDir, LOCAL_MIRROR_FILE),
            File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), LOCAL_DIR_NAME), WATCH_MIRROR_FILE)
        )

        for (file in candidates) {
            try {
                if (file.exists() && file.length() > 0) {
                    val text = file.readText()
                    val bundle = parseBackupJson(text, deviceSyncId)
                    if (bundle != null &&
                        (bundle.watchProgressMap.isNotEmpty() || bundle.serverPreferencesMap.isNotEmpty() || bundle.appSettings != null)
                    ) {
                        return applyBackupBundle(bundle)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not read mirror backup ${file.absolutePath}: ${e.message}")
            }
        }
        return false
    }

    /**
     * Creates a full backup and writes it to a user-selected file [outputStream] via SAF.
     */
    fun exportToUri(outputStream: OutputStream): Boolean {
        return try {
            val bundle = createBackupBundle()
            val json = serializeBackupBundle(bundle)
            outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(json) }
            val bytes = json.toByteArray(Charsets.UTF_8).size.toLong()
            prefs.edit()
                .putLong(KEY_LAST_BACKUP_TIME, System.currentTimeMillis())
                .putLong(KEY_LAST_BACKUP_SIZE, bytes)
                .commit()
            saveToPersistentStorage(bundle)
            refreshSummary()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Local backup export failed", e)
            false
        }
    }

    /**
     * Reads and validates a user-selected backup file [inputStream] and restores all data.
     */
    fun importFromUri(inputStream: InputStream): BackupRestoreResult {
        return try {
            val raw = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val bundle = parseBackupJson(raw, deviceSyncId)
                ?: return BackupRestoreResult(
                    success = false,
                    message = "Invalid backup file format"
                )

            val applied = applyBackupBundle(bundle)
            if (applied) {
                BackupRestoreResult(
                    success = true,
                    message = "All app data restored successfully!",
                    restoredWatchItems = bundle.watchProgressMap.size,
                    restoredServerPrefs = bundle.serverPreferencesMap.size,
                    restoredSettings = bundle.appSettings != null
                )
            } else {
                BackupRestoreResult(
                    success = false,
                    message = "Could not apply backup data"
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Local backup restore failed", e)
            BackupRestoreResult(
                success = false,
                message = e.localizedMessage ?: "Restore failed"
            )
        }
    }

    companion object {
        private const val TAG = "LocalBackupManager"
        private const val PREFS_NAME = "zenith_sync_prefs"
        private const val PREFS_WATCH_PROGRESS = "zenith_watch_progress_prefs"
        private const val PREFS_DOWNLOAD_META = "zenith_downloads_metadata"
        private const val KEY_WATCH_PROGRESS_MAP = "key_watch_progress_map"
        private const val KEY_SYNC_ID = "key_device_sync_id"
        private const val KEY_LAST_BACKUP_TIME = "key_last_backup_timestamp"
        private const val KEY_LAST_BACKUP_SIZE = "key_last_backup_size"
        private const val KEY_LAST_RESTORE_TIME = "key_last_restore_timestamp"
        private const val LOCAL_DIR_NAME = "ZenithMovies"
        private const val LOCAL_MIRROR_FILE = "zenith_backup.json"
        private const val WATCH_MIRROR_FILE = "zenith_watch_data_backup.json"

        private val gson: Gson = Gson()
        private val prettyGson: Gson = GsonBuilder().setPrettyPrinting().create()

        @Volatile
        private var instance: UserDataSyncManager? = null

        fun getInstance(context: Context): UserDataSyncManager {
            return instance ?: synchronized(this) {
                instance ?: UserDataSyncManager(context).also { instance = it }
            }
        }

        fun defaultBackupFileName(nowMs: Long = System.currentTimeMillis()): String {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(nowMs))
            return "zenith_movies_backup_$stamp.json"
        }

        fun formatBytes(bytes: Long): String {
            return when {
                bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
                bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
                bytes > 0L -> "$bytes B"
                else -> "0 B"
            }
        }

        fun serializeBackupBundle(bundle: UserBackupBundle): String {
            return prettyGson.toJson(bundle)
        }

        /**
         * Parses and validates both v2 full bundles, v1 bundles, and raw watch-history JSON maps.
         * Returns null when the input is blank, malformed, or not a Zenith backup file.
         */
        fun parseBackupJson(rawJson: String, fallbackDeviceId: String = "LOCAL"): UserBackupBundle? {
            if (rawJson.isBlank()) return null
            val rootObj = runCatching {
                val el = JsonParser.parseString(rawJson)
                if (el.isJsonObject) el.asJsonObject else null
            }.getOrNull() ?: return null

            val looksLikeBundle = rootObj.has("watchProgressMap") ||
                rootObj.has("serverPreferencesMap") ||
                rootObj.has("serverReliabilityMap") ||
                rootObj.has("appSettings") ||
                (rootObj.has("version") && rootObj.has("exportTimestamp"))

            if (looksLikeBundle) {
                val parsed = runCatching {
                    gson.fromJson(rootObj, UserBackupBundle::class.java)
                }.getOrNull() ?: return null

                // Sanitize collections in case Gson populated omitted Kotlin fields with null
                @Suppress("USELESS_ELVIS")
                return UserBackupBundle(
                    version = if (parsed.version > 0) parsed.version else 1,
                    deviceSyncId = (parsed.deviceSyncId ?: "").ifBlank { fallbackDeviceId },
                    exportTimestamp = if (parsed.exportTimestamp > 0L) parsed.exportTimestamp else System.currentTimeMillis(),
                    watchProgressMap = parsed.watchProgressMap ?: emptyMap(),
                    serverPreferencesMap = parsed.serverPreferencesMap ?: emptyMap(),
                    serverReliabilityMap = parsed.serverReliabilityMap ?: emptyMap(),
                    appSettings = parsed.appSettings,
                    metadata = parsed.metadata ?: emptyMap()
                )
            }

            // Legacy raw watch progress map (keys -> WatchProgressItem objects containing tmdbId & lastPositionMs)
            val looksLikeLegacyWatchMap = rootObj.entrySet().isNotEmpty() && rootObj.entrySet().all { (_, v) ->
                v.isJsonObject && v.asJsonObject.has("tmdbId") && v.asJsonObject.has("lastPositionMs")
            }
            if (looksLikeLegacyWatchMap) {
                val mapType = object : TypeToken<Map<String, WatchProgressItem>>() {}.type
                val map: Map<String, WatchProgressItem> = runCatching {
                    gson.fromJson<Map<String, WatchProgressItem>>(rootObj, mapType)
                }.getOrNull().orEmpty()
                if (map.isNotEmpty()) {
                    return UserBackupBundle(
                        version = 1,
                        deviceSyncId = fallbackDeviceId,
                        exportTimestamp = System.currentTimeMillis(),
                        watchProgressMap = map
                    )
                }
            }

            return null
        }

        fun restartApp(context: Context) {
            try {
                val packageManager = context.packageManager
                val intent = packageManager.getLaunchIntentForPackage(context.packageName)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    context.startActivity(intent)
                    Process.killProcess(Process.myPid())
                    System.exit(0)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error restarting app", e)
            }
        }
    }
}
