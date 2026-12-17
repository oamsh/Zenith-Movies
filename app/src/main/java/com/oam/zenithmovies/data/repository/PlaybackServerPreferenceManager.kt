package com.oam.zenithmovies.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.oam.zenithmovies.streaming.model.StreamItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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

    private val _excludedQualitiesFlow = MutableStateFlow<Set<String>>(emptySet())
    val excludedQualitiesFlow: StateFlow<Set<String>> = _excludedQualitiesFlow.asStateFlow()

    private val _disabledProvidersFlow = MutableStateFlow<Set<String>>(emptySet())
    val disabledProvidersFlow: StateFlow<Set<String>> = _disabledProvidersFlow.asStateFlow()

    private val _providerOrderFlow = MutableStateFlow(StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER)
    val providerOrderFlow: StateFlow<List<String>> = _providerOrderFlow.asStateFlow()

    private val _streamingSourceModeFlow = MutableStateFlow(StreamingSourceMode.MULTI_CLOUD)
    val streamingSourceModeFlow: StateFlow<StreamingSourceMode> = _streamingSourceModeFlow.asStateFlow()

    private val _autoFallbackToOttMirrorsFlow = MutableStateFlow(true)
    val autoFallbackToOttMirrorsFlow: StateFlow<Boolean> = _autoFallbackToOttMirrorsFlow.asStateFlow()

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

            val excluded = prefs.getStringSet(KEY_EXCLUDED_QUALITIES, emptySet()).orEmpty()
                .map { StreamPreferencePolicy.normalizeQualityTag(it) }
                .toSet()
            _excludedQualitiesFlow.value = excluded

            val disabled = prefs.getStringSet(KEY_DISABLED_PROVIDERS, emptySet()).orEmpty()
                .map { it.trim().lowercase() }
                .toSet()
            _disabledProvidersFlow.value = disabled

            val orderRaw = prefs.getString(KEY_PROVIDER_ORDER, null).orEmpty()
            val savedOrder = if (orderRaw.isNotBlank()) orderRaw.split(",") else emptyList()
            _providerOrderFlow.value = StreamPreferencePolicy.sanitizeProviderOrder(savedOrder)

            val savedSourceMode = StreamingSourceMode.fromId(prefs.getString(KEY_STREAMING_SOURCE_MODE, null))
            _streamingSourceModeFlow.value = savedSourceMode
            CatalogProviderManager.updateStreamingSourceMode(savedSourceMode)

            val autoFallback = prefs.getBoolean(KEY_AUTO_FALLBACK_OTT_MIRRORS, true)
            _autoFallbackToOttMirrorsFlow.value = autoFallback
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
    fun getAllPreferencesSnapshot(): Map<String, ServerPreference> {
        return serverPreferences.toMap()
    }

    @Synchronized
    fun getServerReliabilitySnapshot(): Map<String, ServerReliability> {
        return serverReliabilityMap.toMap()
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

    /**
     * Restores all persisted playback server preferences, reliability stats,
     * quality exclusions, provider ordering/toggles, and streaming flags synchronously.
     */
    @Synchronized
    fun restoreBackupData(
        preferencesMap: Map<String, ServerPreference>?,
        reliabilityMap: Map<String, ServerReliability>?,
        preferredAudioLang: String? = null,
        parallelStreaming: Boolean? = null,
        excludedQualities: Collection<String>? = null,
        disabledProviders: Collection<String>? = null,
        providerOrder: List<String>? = null,
        streamingSourceModeId: String? = null,
        autoFallbackToOttMirrors: Boolean? = null
    ) {
        if (preferencesMap != null) {
            serverPreferences.clear()
            serverPreferences.putAll(preferencesMap)
        }
        if (reliabilityMap != null) {
            serverReliabilityMap.clear()
            serverReliabilityMap.putAll(reliabilityMap)
        }

        val editor = prefs.edit()
            .putString(KEY_SERVER_PREFS, gson.toJson(serverPreferences))
            .putString(KEY_SERVER_RELIABILITY, gson.toJson(serverReliabilityMap))

        if (!preferredAudioLang.isNullOrBlank()) {
            editor.putString(KEY_PREFERRED_AUDIO_LANG, preferredAudioLang.trim().lowercase())
        }
        if (parallelStreaming != null) {
            editor.putBoolean(KEY_PARALLEL_STREAMING, parallelStreaming)
            com.oam.zenithmovies.streaming.player.ParallelDataSource.setEnabled(parallelStreaming)
        }
        if (excludedQualities != null) {
            val normalizedQualities = excludedQualities
                .map { StreamPreferencePolicy.normalizeQualityTag(it) }
                .filter { it.isNotBlank() }
                .toSet()
            _excludedQualitiesFlow.value = normalizedQualities
            editor.putStringSet(KEY_EXCLUDED_QUALITIES, normalizedQualities)
        }
        if (disabledProviders != null) {
            val normalizedDisabled = disabledProviders
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() }
                .toSet()
            val allIds = StreamPreferencePolicy.ALL_PROVIDERS.map { it.id }.toSet()
            val safeDisabled = if (normalizedDisabled.containsAll(allIds)) emptySet() else normalizedDisabled
            _disabledProvidersFlow.value = safeDisabled
            editor.putStringSet(KEY_DISABLED_PROVIDERS, safeDisabled)
        }
        if (providerOrder != null) {
            val sanitizedOrder = StreamPreferencePolicy.sanitizeProviderOrder(providerOrder)
            _providerOrderFlow.value = sanitizedOrder
            editor.putString(KEY_PROVIDER_ORDER, sanitizedOrder.joinToString(","))
        }
        if (!streamingSourceModeId.isNullOrBlank()) {
            val mode = StreamingSourceMode.fromId(streamingSourceModeId)
            _streamingSourceModeFlow.value = mode
            editor.putString(KEY_STREAMING_SOURCE_MODE, mode.id)
            CatalogProviderManager.updateStreamingSourceMode(mode)
        }
        if (autoFallbackToOttMirrors != null) {
            _autoFallbackToOttMirrorsFlow.value = autoFallbackToOttMirrors
            editor.putBoolean(KEY_AUTO_FALLBACK_OTT_MIRRORS, autoFallbackToOttMirrors)
        }

        editor.commit()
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

    @Synchronized
    fun isParallelStreamingEnabled(): Boolean {
        return prefs.getBoolean(KEY_PARALLEL_STREAMING, true)
    }

    @Synchronized
    fun setParallelStreamingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PARALLEL_STREAMING, enabled).apply()
        com.oam.zenithmovies.streaming.player.ParallelDataSource.setEnabled(enabled)
        Log.i(TAG, "Parallel progressive streaming set to: $enabled")
    }

    @Synchronized
    fun getExcludedQualities(): Set<String> = _excludedQualitiesFlow.value

    @Synchronized
    fun setExcludedQualities(qualities: Set<String>) {
        val normalized = qualities.map { StreamPreferencePolicy.normalizeQualityTag(it) }.toSet()
        _excludedQualitiesFlow.value = normalized
        prefs.edit().putStringSet(KEY_EXCLUDED_QUALITIES, normalized).apply()
    }

    @Synchronized
    fun toggleExcludedQuality(quality: String): Set<String> {
        val tag = StreamPreferencePolicy.normalizeQualityTag(quality)
        val current = _excludedQualitiesFlow.value
        val updated = if (tag in current) current - tag else current + tag
        setExcludedQualities(updated)
        return updated
    }

    @Synchronized
    fun getDisabledProviders(): Set<String> = _disabledProvidersFlow.value

    @Synchronized
    fun isProviderEnabled(providerId: String): Boolean {
        return providerId.trim().lowercase() !in _disabledProvidersFlow.value
    }

    @Synchronized
    fun setProviderEnabled(providerId: String, enabled: Boolean): Boolean {
        val normalizedId = providerId.trim().lowercase()
        val currentDisabled = _disabledProvidersFlow.value
        if (!enabled) {
            val enabledRemaining = StreamPreferencePolicy.ALL_PROVIDERS.count {
                it.id != normalizedId && it.id !in currentDisabled
            }
            if (enabledRemaining <= 0) {
                return false
            }
        }
        val updated = if (enabled) currentDisabled - normalizedId else currentDisabled + normalizedId
        _disabledProvidersFlow.value = updated
        prefs.edit().putStringSet(KEY_DISABLED_PROVIDERS, updated).apply()
        return true
    }

    @Synchronized
    fun getProviderOrder(): List<String> = _providerOrderFlow.value

    @Synchronized
    fun setProviderOrder(order: List<String>) {
        val sanitized = StreamPreferencePolicy.sanitizeProviderOrder(order)
        _providerOrderFlow.value = sanitized
        prefs.edit().putString(KEY_PROVIDER_ORDER, sanitized.joinToString(",")).apply()
    }

    @Synchronized
    fun moveProvider(fromIndex: Int, toIndex: Int) {
        setProviderOrder(StreamPreferencePolicy.moveProvider(_providerOrderFlow.value, fromIndex, toIndex))
    }

    @Synchronized
    fun resetProviderPreferences() {
        _disabledProvidersFlow.value = emptySet()
        _providerOrderFlow.value = StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER
        prefs.edit()
            .remove(KEY_DISABLED_PROVIDERS)
            .remove(KEY_PROVIDER_ORDER)
            .apply()
    }

    @Synchronized
    fun getEffectiveEnabledProviders(): List<String> {
        return StreamPreferencePolicy.effectiveEnabledProviders(
            providerOrder = _providerOrderFlow.value,
            disabledProviders = _disabledProvidersFlow.value
        )
    }

    @Synchronized
    fun getStreamingSourceMode(): StreamingSourceMode = _streamingSourceModeFlow.value

    @Synchronized
    fun setStreamingSourceMode(mode: StreamingSourceMode) {
        val previous = _streamingSourceModeFlow.value
        _streamingSourceModeFlow.value = mode
        prefs.edit().putString(KEY_STREAMING_SOURCE_MODE, mode.id).apply()
        CatalogProviderManager.updateStreamingSourceMode(mode)
        if (previous != mode) {
            com.oam.zenithmovies.data.provider.StreamCacheManager.clear()
        }
        Log.i(TAG, "Streaming source mode set to: ${mode.id}")
    }

    @Synchronized
    fun isAutoFallbackToOttMirrorsEnabled(): Boolean = _autoFallbackToOttMirrorsFlow.value

    @Synchronized
    fun setAutoFallbackToOttMirrorsEnabled(enabled: Boolean) {
        _autoFallbackToOttMirrorsFlow.value = enabled
        prefs.edit().putBoolean(KEY_AUTO_FALLBACK_OTT_MIRRORS, enabled).apply()
        com.oam.zenithmovies.data.provider.StreamCacheManager.clear()
        Log.i(TAG, "Auto-fallback to OTT Mirror servers set to: $enabled")
    }

    companion object {
        private const val TAG = "ServerPrefManager"
        private const val PREFS_NAME = "zenith_server_prefs"
        private const val KEY_SERVER_PREFS = "key_saved_server_preferences"
        private const val KEY_SERVER_RELIABILITY = "key_saved_server_reliability"
        private const val KEY_PREFERRED_AUDIO_LANG = "key_preferred_audio_language"
        private const val KEY_PARALLEL_STREAMING = "key_parallel_streaming_enabled"
        private const val KEY_EXCLUDED_QUALITIES = "key_excluded_qualities"
        private const val KEY_DISABLED_PROVIDERS = "key_disabled_providers"
        private const val KEY_PROVIDER_ORDER = "key_provider_order"
        private const val KEY_STREAMING_SOURCE_MODE = "key_streaming_source_mode"
        private const val KEY_AUTO_FALLBACK_OTT_MIRRORS = "key_auto_fallback_ott_mirrors"

        @Volatile
        private var instance: PlaybackServerPreferenceManager? = null

        fun getInstance(context: Context): PlaybackServerPreferenceManager {
            return instance ?: synchronized(this) {
                instance ?: PlaybackServerPreferenceManager(context).also { instance = it }
            }
        }
    }
}
