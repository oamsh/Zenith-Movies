package com.oam.zenithmovies.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

data class WatchProgressItem(
    val tmdbId: Int,
    val title: String,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val isTv: Boolean = false,
    val season: Int = 1,
    val episode: Int = 1,
    val episodeTitle: String? = null,
    val lastPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    val providerId: String? = null,
    val providerStreamLink: String? = null,
    val providerPostLink: String? = null,
    val providerStreamType: String? = null,
    val totalEpisodes: Int = 1
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (lastPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val progressPercent: Int
        get() = (progressFraction * 100).toInt()

    val formattedRemainingTime: String
        get() {
            val remainingMs = (durationMs - lastPositionMs).coerceAtLeast(0L)
            val totalMinutes = (remainingMs / 60000).toInt()
            return when {
                totalMinutes >= 60 -> "${totalMinutes / 60}h ${totalMinutes % 60}m left"
                totalMinutes > 0 -> "${totalMinutes}m left"
                else -> "A few moments left"
            }
        }

    val formattedPosition: String
        get() {
            val totalSeconds = (lastPositionMs / 1000).toInt()
            val m = totalSeconds / 60
            val s = totalSeconds % 60
            val h = m / 60
            return if (h > 0) String.format("%d:%02d:%02d", h, m % 60, s) else String.format("%02d:%02d", m, s)
        }
}

class WatchProgressRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _continueWatchingList = MutableStateFlow<List<WatchProgressItem>>(emptyList())
    val continueWatchingList: StateFlow<List<WatchProgressItem>> = _continueWatchingList.asStateFlow()

    init {
        // 1. Restore from SharedPreferences or persistent external backup if fresh install
        loadAll()
    }

    fun reloadFromStorage() {
        loadAll()
    }

    private fun loadAll() {
        try {
            var json = prefs.getString(KEY_WATCH_PROGRESS, null)

            // If SharedPreferences is empty (e.g. app deleted and reinstalled), restore from persistent file
            if (json.isNullOrBlank()) {
                val backupFile = getPersistentBackupFile()
                if (backupFile.exists()) {
                    json = backupFile.readText()
                    if (!json.isNullOrBlank()) {
                        prefs.edit().putString(KEY_WATCH_PROGRESS, json).apply()
                        Log.i(TAG, "Restored watch progress from persistent external backup!")
                    }
                }
            }

            if (!json.isNullOrBlank()) {
                val type = object : TypeToken<Map<String, WatchProgressItem>>() {}.type
                val map: Map<String, WatchProgressItem> = gson.fromJson(json, type) ?: emptyMap()
                _continueWatchingList.value = map.values
                    .filter { isEligibleForContinueWatching(it) }
                    .sortedByDescending { it.updatedAt }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error loading watch progress", e)
        }
    }

    /**
     * Saves or updates playback progress for a movie or TV show episode.
     */
    fun saveProgress(item: WatchProgressItem) {
        scope.launch {
            try {
                val currentMap = getStoredMap().toMutableMap()
                val key = itemStorageKey(item)

                // If user finished more than 96% of the video, consider it completed and remove from continue watching
                if (item.durationMs > 0 && item.lastPositionMs >= (item.durationMs * 0.96f)) {
                    currentMap.remove(key)
                } else if (item.lastPositionMs > 5_000) {
                    currentMap[key] = item
                }

                val json = gson.toJson(currentMap)
                prefs.edit().putString(KEY_WATCH_PROGRESS, json).apply()

                // Mirror to persistent external backup file for persistence across uninstalls
                saveToPersistentBackupFile(json)
                UserDataSyncManager.getInstance(appContext).saveToPersistentStorage()

                _continueWatchingList.value = currentMap.values
                    .filter { isEligibleForContinueWatching(it) }
                    .sortedByDescending { it.updatedAt }
            } catch (e: Exception) {
                Log.e(TAG, "Error saving watch progress", e)
            }
        }
    }

    /**
     * Gets saved watch progress for a specific content item.
     */
    fun getProgress(tmdbId: Int, isTv: Boolean, season: Int = 1, episode: Int = 1): WatchProgressItem? {
        val map = getStoredMap()
        val key = buildKey(tmdbId, isTv, season, episode)
        return map[key]
    }

    /**
     * Gets the latest watched episode or movie progress for the given TMDB ID.
     */
    fun getLatestProgress(tmdbId: Int, isTv: Boolean): WatchProgressItem? {
        val map = getStoredMap()
        return map.values
            .filter { it.tmdbId == tmdbId && it.isTv == isTv }
            .maxByOrNull { it.updatedAt }
    }

    /**
     * Returns all stored progress entries sorted by most recently updated for local personalization.
     */
    fun getAllHistorySnapshot(): List<WatchProgressItem> {
        return getStoredMap().values.sortedByDescending { it.updatedAt }
    }

    /**
     * Clears watch progress for a movie or entire TV show.
     */
    fun clearProgress(tmdbId: Int, isTv: Boolean) {
        scope.launch {
            val currentMap = getStoredMap().toMutableMap()
            val keysToRemove = currentMap.keys.filter {
                if (isTv) it.startsWith("tv_${tmdbId}_") else it == "movie_${tmdbId}"
            }
            keysToRemove.forEach { currentMap.remove(it) }

            val json = gson.toJson(currentMap)
            prefs.edit().putString(KEY_WATCH_PROGRESS, json).apply()
            saveToPersistentBackupFile(json)

            _continueWatchingList.value = currentMap.values
                .filter { isEligibleForContinueWatching(it) }
                .sortedByDescending { it.updatedAt }
        }
    }

    /**
     * Removes a specific Continue Watching entry (supporting both TMDB titles and provider-only posts).
     */
    fun clearProgressItem(item: WatchProgressItem) {
        val targetKey = itemStorageKey(item)
        val cleanProviderId = item.providerId?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        val cleanPostLink = item.providerPostLink?.trim()?.takeIf { it.isNotBlank() }
        scope.launch {
            val currentMap = getStoredMap().toMutableMap()
            val keysToRemove = currentMap.entries.filter { (key, existing) ->
                key == targetKey ||
                    (cleanProviderId != null &&
                        cleanPostLink != null &&
                        existing.providerId?.trim()?.lowercase() == cleanProviderId &&
                        existing.providerPostLink?.trim() == cleanPostLink) ||
                    (cleanProviderId == null && item.tmdbId > 0 && (
                        (item.isTv && key.startsWith("tv_${item.tmdbId}_")) ||
                            (!item.isTv && key == "movie_${item.tmdbId}")
                        ))
            }.map { it.key }
            keysToRemove.forEach { currentMap.remove(it) }

            val json = gson.toJson(currentMap)
            prefs.edit().putString(KEY_WATCH_PROGRESS, json).apply()
            saveToPersistentBackupFile(json)

            _continueWatchingList.value = currentMap.values
                .filter { isEligibleForContinueWatching(it) }
                .sortedByDescending { it.updatedAt }
        }
    }

    private fun getStoredMap(): Map<String, WatchProgressItem> {
        val json = prefs.getString(KEY_WATCH_PROGRESS, null) ?: return emptyMap()
        return try {
            val type = object : TypeToken<Map<String, WatchProgressItem>>() {}.type
            gson.fromJson(json, type) ?: emptyMap()
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun isEligibleForContinueWatching(item: WatchProgressItem): Boolean {
        if (item.lastPositionMs < 5_000) return false
        if (item.durationMs > 0 && item.lastPositionMs >= (item.durationMs * 0.96f)) return false
        return true
    }

    private fun buildKey(tmdbId: Int, isTv: Boolean, season: Int, episode: Int): String {
        return if (isTv) "tv_${tmdbId}_s${season}_e${episode}" else "movie_${tmdbId}"
    }

    private fun getPersistentBackupFile(): File {
        // Use external public Documents folder which persists even when app is uninstalled
        val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val zenithDir = File(docsDir, "ZenithMovies")
        if (!zenithDir.exists()) zenithDir.mkdirs()
        return File(zenithDir, BACKUP_FILE_NAME)
    }

    private fun saveToPersistentBackupFile(json: String) {
        try {
            val backupFile = getPersistentBackupFile()
            backupFile.writeText(json)
        } catch (e: Exception) {
            // Fallback to internal storage mirror if external documents write fails
            try {
                val internalBackup = File(appContext.filesDir, BACKUP_FILE_NAME)
                internalBackup.writeText(json)
            } catch (_: Exception) {}
        }
    }

    companion object {
        private const val TAG = "WatchProgressRepo"
        private const val PREFS_NAME = "zenith_watch_progress_prefs"
        private const val KEY_WATCH_PROGRESS = "key_watch_progress_map"
        private const val BACKUP_FILE_NAME = "zenith_watch_data_backup.json"

        fun itemStorageKey(item: WatchProgressItem): String {
            val cleanProviderId = item.providerId?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
            if (cleanProviderId != null) {
                val rawRef = item.providerPostLink?.takeIf { it.isNotBlank() }
                    ?: item.providerStreamLink?.takeIf { it.isNotBlank() }
                    ?: item.title
                val stableHash = rawRef.trim().lowercase().hashCode().toUInt().toString(16)
                return if (item.isTv) {
                    "prov_${cleanProviderId}_tv_${stableHash}_s${item.season}_e${item.episode}"
                } else {
                    "prov_${cleanProviderId}_movie_${stableHash}"
                }
            }
            return if (item.isTv) "tv_${item.tmdbId}_s${item.season}_e${item.episode}" else "movie_${item.tmdbId}"
        }

        fun filterForCatalogMode(
            items: List<WatchProgressItem>,
            activeCatalogProviderId: String,
            ottMirrorIds: Set<String> = setOf("netflixmirror", "primemirror", "disneymirror"),
            selectedOttPlatformId: String? = null
        ): List<WatchProgressItem> {
            val cleanCatalogId = activeCatalogProviderId.trim().lowercase()
            return when {
                cleanCatalogId == CatalogProviderManager.ALL_DEFAULT.lowercase() -> {
                    items.filter { it.providerId.isNullOrBlank() }
                }
                cleanCatalogId == CatalogProviderManager.OTT_COMBINED.lowercase() -> {
                    val normalizedPlatform = selectedOttPlatformId?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
                    items.filter { item ->
                        val pId = item.providerId?.trim()?.lowercase() ?: return@filter false
                        if (normalizedPlatform != null) {
                            pId == normalizedPlatform
                        } else {
                            pId in ottMirrorIds.map { it.lowercase() }
                        }
                    }
                }
                else -> {
                    items.filter { it.providerId?.trim()?.lowercase() == cleanCatalogId }
                }
            }
        }

        @Volatile
        private var instance: WatchProgressRepository? = null

        fun getInstance(context: Context): WatchProgressRepository {
            return instance ?: synchronized(this) {
                instance ?: WatchProgressRepository(context).also { instance = it }
            }
        }
    }
}
