package com.oam.zenithmovies.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.oam.zenithmovies.streaming.model.StreamItem

data class ServerPreference(
    val mediaKey: String,
    val serverName: String,
    val providerId: String,
    val qualityBadge: String = "Auto",
    val lastUsedAt: Long = System.currentTimeMillis()
)

data class ServerReliability(
    val serverName: String,
    val providerId: String,
    var successCount: Int = 0,
    var failureCount: Int = 0,
    var lastSuccessAt: Long = 0L,
    var lastFailureAt: Long = 0L
) {
    val reliabilityScore: Int
        get() {
            val total = successCount + failureCount
            if (total == 0) return 50
            val ratio = (successCount.toFloat() / total.toFloat()) * 100
            return ratio.toInt()
        }
}

/**
 * Manages persistent playback server preferences per movie/episode and global server reliability.
 * Provides instant prioritized resumption so users don't wait for sequential server checking.
 */
class PlaybackServerPreferenceManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    private val serverPreferences = mutableMapOf<String, ServerPreference>()
    private val serverReliabilityMap = mutableMapOf<String, ServerReliability>()

    init {
        loadPreferences()
    }

    @Synchronized
    private fun loadPreferences() {
        try {
            val prefJson = prefs.getString(KEY_SERVER_PREFS, null)
            if (!prefJson.isNullOrBlank()) {
                val type = object : TypeToken<Map<String, ServerPreference>>() {}.type
                val map: Map<String, ServerPreference> = gson.fromJson(prefJson, type) ?: emptyMap()
                serverPreferences.putAll(map)
            }

            val relJson = prefs.getString(KEY_SERVER_RELIABILITY, null)
            if (!relJson.isNullOrBlank()) {
                val type = object : TypeToken<Map<String, ServerReliability>>() {}.type
                val map: Map<String, ServerReliability> = gson.fromJson(relJson, type) ?: emptyMap()
                serverReliabilityMap.putAll(map)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error loading server preferences", e)
        }
    }

    private fun persistPreferences() {
        try {
            val prefJson = gson.toJson(serverPreferences)
            val relJson = gson.toJson(serverReliabilityMap)
            prefs.edit()
                .putString(KEY_SERVER_PREFS, prefJson)
                .putString(KEY_SERVER_RELIABILITY, relJson)
                .apply()
        } catch (e: Exception) {
            Log.e(TAG, "Error persisting server preferences", e)
        }
    }

    /**
     * Saves the preferred server for a specific movie or episode.
     */
    @Synchronized
    fun savePreferredServer(
        tmdbId: Int,
        isTv: Boolean,
        season: Int = 1,
        episode: Int = 1,
        stream: StreamItem
    ) {
        val key = buildMediaKey(tmdbId, isTv, season, episode)
        val pref = ServerPreference(
            mediaKey = key,
            serverName = stream.serverName,
            providerId = stream.providerId,
            qualityBadge = stream.qualityBadge,
            lastUsedAt = System.currentTimeMillis()
        )
        serverPreferences[key] = pref

        // Also save generic media-level preference for TV shows (so subsequent episodes inherit preferred server)
        if (isTv) {
            val tvGeneralKey = "tv_${tmdbId}_general"
            serverPreferences[tvGeneralKey] = pref.copy(mediaKey = tvGeneralKey)
        }

        recordServerSuccess(stream.serverName, stream.providerId)
        persistPreferences()
        Log.i(TAG, "Saved preferred server [$key]: ${stream.serverName} (${stream.providerId})")
    }

    /**
     * Retrieves the preferred server for a movie or episode (falls back to show-level preference for TV).
     */
    @Synchronized
    fun getPreferredServer(
        tmdbId: Int,
        isTv: Boolean,
        season: Int = 1,
        episode: Int = 1
    ): ServerPreference? {
        val key = buildMediaKey(tmdbId, isTv, season, episode)
        serverPreferences[key]?.let { return it }

        if (isTv) {
            val tvGeneralKey = "tv_${tmdbId}_general"
            serverPreferences[tvGeneralKey]?.let { return it }
        }
        return null
    }

    /**
     * Records a successful playback start from a server, increasing its reliability score.
     */
    @Synchronized
    fun recordServerSuccess(serverName: String, providerId: String) {
        val normKey = normalizeServerKey(serverName, providerId)
        val reliability = serverReliabilityMap.getOrPut(normKey) {
            ServerReliability(serverName = serverName, providerId = providerId)
        }
        reliability.successCount++
        reliability.lastSuccessAt = System.currentTimeMillis()
        persistPreferences()
    }

    /**
     * Records a playback failure on a server, reducing its score and allowing automatic failover.
     */
    @Synchronized
    fun recordServerFailure(serverName: String, providerId: String) {
        val normKey = normalizeServerKey(serverName, providerId)
        val reliability = serverReliabilityMap.getOrPut(normKey) {
            ServerReliability(serverName = serverName, providerId = providerId)
        }
        reliability.failureCount++
        reliability.lastFailureAt = System.currentTimeMillis()
        persistPreferences()
        Log.w(TAG, "Recorded server failure for '$serverName' (Fail count: ${reliability.failureCount})")
    }

    /**
     * Checks if a stream matches the preferred server for this media item.
     */
    fun isStreamPreferred(
        stream: StreamItem,
        preferred: ServerPreference?
    ): Boolean {
        if (preferred == null) return false
        if (stream.serverName.equals(preferred.serverName, ignoreCase = true)) return true
        if (stream.providerId.equals(preferred.providerId, ignoreCase = true) &&
            stream.serverName.contains(preferred.serverName.take(6), ignoreCase = true)
        ) return true
        return false
    }

    /**
     * Gets reliability weight bonus for stream sorting.
     */
    fun getReliabilityBonus(stream: StreamItem): Int {
        val normKey = normalizeServerKey(stream.serverName, stream.providerId)
        val rel = serverReliabilityMap[normKey] ?: return 50
        return rel.reliabilityScore
    }

    private fun normalizeServerKey(serverName: String, providerId: String): String {
        return "${providerId.lowercase()}_${serverName.lowercase()}"
    }

    fun buildMediaKey(tmdbId: Int, isTv: Boolean, season: Int, episode: Int): String {
        return if (isTv) "tv_${tmdbId}_s${season}_e${episode}" else "movie_${tmdbId}"
    }

    @Synchronized
    fun getAllPreferencesJson(): String {
        return gson.toJson(serverPreferences)
    }

    @Synchronized
    fun restorePreferencesFromJson(json: String) {
        try {
            val type = object : TypeToken<Map<String, ServerPreference>>() {}.type
            val map: Map<String, ServerPreference> = gson.fromJson(json, type) ?: emptyMap()
            serverPreferences.putAll(map)
            persistPreferences()
        } catch (e: Exception) {
            Log.e(TAG, "Error restoring server preferences", e)
        }
    }

    @Synchronized
    fun getPreferredAudioLanguage(): String {
        return prefs.getString(KEY_PREFERRED_AUDIO_LANG, "auto") ?: "auto"
    }

    @Synchronized
    fun setPreferredAudioLanguage(langCode: String) {
        val clean = langCode.trim().lowercase()
        prefs.edit().putString(KEY_PREFERRED_AUDIO_LANG, clean).apply()
        Log.i(TAG, "Saved global preferred audio language: $clean")
    }

    companion object {
        private const val TAG = "ServerPrefManager"
        private const val PREFS_NAME = "zenith_server_prefs"
        private const val KEY_SERVER_PREFS = "key_saved_server_preferences"
        private const val KEY_SERVER_RELIABILITY = "key_saved_server_reliability"
        private const val KEY_PREFERRED_AUDIO_LANG = "key_preferred_audio_language"

        @Volatile
        private var instance: PlaybackServerPreferenceManager? = null

        fun getInstance(context: Context): PlaybackServerPreferenceManager {
            return instance ?: synchronized(this) {
                instance ?: PlaybackServerPreferenceManager(context).also { instance = it }
            }
        }
    }
}
