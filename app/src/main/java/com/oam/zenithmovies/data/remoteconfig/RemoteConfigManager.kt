package com.oam.zenithmovies.data.remoteconfig

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.oam.zenithmovies.BuildConfig
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.data.update.UpdateManifestParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Fetches, caches, validates, and serves declarative remote UI configuration (`remote-config.json`).
 * Keeps the app usable offline via cached valid configuration or built-in defaults.
 */
class RemoteConfigManager private constructor(
    context: Context,
    private val httpClient: OkHttpClient = defaultConfigClient(),
    private val configUrlProvider: () -> String = { BuildConfig.REMOTE_CONFIG_URL },
    private val installedVersionCode: Int = BuildConfig.VERSION_CODE
) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val fetchMutex = Mutex()

    private val _config = MutableStateFlow(loadCachedConfigOrDefault())
    val config: StateFlow<RemoteUiConfig> = _config.asStateFlow()

    init {
        propagateServerConfig(_config.value)
    }

    private fun propagateServerConfig(cfg: RemoteUiConfig) {
        runCatching {
            com.oam.zenithmovies.data.provider.ProviderCloudSupport.applyRemoteServerConfig(cfg.servers.defaultMode)
        }
        runCatching {
            com.oam.zenithmovies.data.provider.OttMirrorClient.applyRemoteServerConfig(cfg.servers.ottMode)
        }
    }

    fun getLastSyncedAtMs(): Long = prefs.getLong(KEY_LAST_SYNC_AT_MS, 0L)

    private fun loadCachedConfigOrDefault(): RemoteUiConfig {
        val rawJson = prefs.getString(KEY_CACHED_RAW_JSON, null) ?: return RemoteUiConfig()
        return when (val parsed = RemoteUiConfigParser.parseAndValidate(rawJson, installedVersionCode)) {
            is RemoteConfigParseResult.Valid -> parsed.config
            is RemoteConfigParseResult.Invalid -> RemoteUiConfig()
        }
    }

    /**
     * Fetches remote UI configuration asynchronously over HTTPS and applies valid changes cleanly.
     * Never breaks offline usability or applies malformed JSON.
     */
    suspend fun fetchAndApply(force: Boolean = false): RemoteUiConfig = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && (now - getLastSyncedAtMs()) < REFRESH_COOLDOWN_MS) {
            return@withContext _config.value
        }

        fetchMutex.withLock {
            val targetUrl = configUrlProvider().trim()
            if (!UpdateManifestParser.isValidHttpsUrl(targetUrl)) {
                Log.w(TAG, "Ignoring non-HTTPS remote config URL: $targetUrl")
                return@withLock _config.value
            }

            val rawJson = fetchJsonWithRetry(targetUrl) ?: return@withLock _config.value
            return@withLock when (val parsed = RemoteUiConfigParser.parseAndValidate(rawJson, installedVersionCode)) {
                is RemoteConfigParseResult.Valid -> {
                    prefs.edit()
                        .putString(KEY_CACHED_RAW_JSON, rawJson)
                        .putLong(KEY_LAST_SYNC_AT_MS, System.currentTimeMillis())
                        .apply()
                    _config.value = parsed.config
                    propagateServerConfig(parsed.config)
                    Log.i(TAG, "Applied remote UI config v${parsed.config.configVersion}")
                    parsed.config
                }

                is RemoteConfigParseResult.Invalid -> {
                    Log.w(TAG, "Rejected invalid remote config (${parsed.reason}); keeping cached/default config")
                    _config.value
                }
            }
        }
    }

    private fun fetchJsonWithRetry(url: String): String? {
        for (attempt in 1..2) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("Cache-Control", "no-cache")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        return resp.body?.string()
                    }
                    Log.w(TAG, "Remote config HTTP ${resp.code} on attempt $attempt for $url")
                    if (resp.code == 404 || resp.code == 403 || resp.code == 401) {
                        return null
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Remote config fetch attempt $attempt failed for $url: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        return null
    }

    internal fun setConfigForTest(cfg: RemoteUiConfig) {
        _config.value = cfg
        propagateServerConfig(cfg)
    }

    companion object {
        private const val TAG = "RemoteConfigManager"
        private const val PREFS_NAME = "zenith_remote_config_prefs"
        private const val KEY_CACHED_RAW_JSON = "cached_remote_config_json"
        private const val KEY_LAST_SYNC_AT_MS = "last_remote_config_sync_ms"
        private const val REFRESH_COOLDOWN_MS = 5 * 60 * 1000L

        @Volatile
        private var instance: RemoteConfigManager? = null

        fun getInstance(context: Context): RemoteConfigManager {
            return instance ?: synchronized(this) {
                instance ?: RemoteConfigManager(context).also { instance = it }
            }
        }

        internal fun createForTest(
            context: Context,
            client: OkHttpClient,
            configUrl: String,
            installedVersionCode: Int = 1
        ): RemoteConfigManager = RemoteConfigManager(
            context = context,
            httpClient = client,
            configUrlProvider = { configUrl },
            installedVersionCode = installedVersionCode
        )

        private fun defaultConfigClient(): OkHttpClient =
            NetworkClient.buildBaseClient()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
    }
}
