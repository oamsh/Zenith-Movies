package com.oam.zenithmovies

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.data.repository.CacheMaintenanceManager
import com.oam.zenithmovies.data.repository.PerformanceModePolicy
import com.oam.zenithmovies.data.update.OtaAndConfigSyncWorker
import com.oam.zenithmovies.streaming.download.HlsDownloadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class ZenithApp : Application(), ImageLoaderFactory {

    companion object {
        lateinit var instance: ZenithApp
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        com.oam.zenithmovies.core.network.AntiCensorshipDns.initFromPreferences(this)
        NetworkClient.prewarmMetadataHosts()
        runCatching { CacheMaintenanceManager.pruneWebViewStartupCaches(this) }
        com.oam.zenithmovies.core.network.CookieSyncManager.initialize(this)
        com.oam.zenithmovies.streaming.diagnostics.StreamingDiagnostics.init(this)
        com.oam.zenithmovies.data.provider.ProviderCloudSupport.init(this)
        com.oam.zenithmovies.data.provider.OttMirrorClient.init(this)
        com.oam.zenithmovies.data.repository.CatalogProviderManager.init(this)
        com.oam.zenithmovies.data.repository.PlaybackServerPreferenceManager.getInstance(this)
        com.oam.zenithmovies.data.provider.vega.VegaProviderSandbox.init(this)
        registerNetworkRouteChangeCallback()
        com.oam.zenithmovies.data.repository.ContentRegionManager.init(this)
        createGlobalNotificationChannels()
        com.oam.zenithmovies.data.repository.UserDataSyncManager.getInstance(this)
        com.oam.zenithmovies.ui.common.ZenithToastManager.init(this)
        val remoteConfigMgr = RemoteConfigManager.getInstance(this)
        val remoteProviderSyncMgr = com.oam.zenithmovies.data.provider.RemoteProviderSyncManager.getInstance(this)
        OtaAndConfigSyncWorker.schedule(this)
        val appearanceMgr = AppearancePreferencesManager.getInstance(this)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            launch { runCatching { CacheMaintenanceManager.pruneSecondaryCaches(this@ZenithApp) } }
            launch { runCatching { com.oam.zenithmovies.data.provider.ProviderCloudSupport.prefetchDynamicUrls() } }
            launch { runCatching { com.oam.zenithmovies.data.provider.OttMirrorStreamResolver.preWarmSessionIfNeeded(this@ZenithApp) } }
            launch { runCatching { remoteProviderSyncMgr.syncProviders(force = true) } }
            launch {
                appearanceMgr.configFlow
                    .map { it.performanceModeEnabled }
                    .distinctUntilChanged()
                    .drop(1)
                    .collect { perfEnabled ->
                        runCatching {
                            Coil.imageLoader(this@ZenithApp).memoryCache?.clear()
                            Coil.setImageLoader(buildImageLoader(perfEnabled))
                        }
                    }
            }
            runCatching { remoteConfigMgr.fetchAndApply(force = false) }
        }
    }

    override fun newImageLoader(): ImageLoader {
        val perfMode = runCatching {
            AppearancePreferencesManager.getInstance(this).currentConfig.performanceModeEnabled
        }.getOrDefault(false)
        return buildImageLoader(perfMode)
    }

    private fun buildImageLoader(performanceMode: Boolean): ImageLoader {
        val profile = PerformanceModePolicy.imageLoaderProfile(performanceMode)
        return ImageLoader.Builder(this)
            .okHttpClient { NetworkClient.imageOkHttpClient }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(profile.memoryCachePercent)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(profile.diskCacheMaxBytes)
                    .build()
            }
            .allowRgb565(profile.allowRgb565)
            .respectCacheHeaders(false) // Ensures posters remain cached on disk for true offline display regardless of CDN headers
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .crossfade(false)
            .build()
    }

    private fun createGlobalNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = getSystemService(NotificationManager::class.java) ?: return

            // High/Default priority channel to ensure notifications are prominently displayed on HyperOS & Android 16
            val downloadChannel = NotificationChannel(
                HlsDownloadService.CHANNEL_ID,
                HlsDownloadService.CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Shows live download progress, ETA, and speed for Zenith Movies"
                setShowBadge(true)
                enableVibration(false)
                setSound(null, null)
            }

            notificationManager.createNotificationChannel(downloadChannel)

            val providerUpdatesChannel = NotificationChannel(
                com.oam.zenithmovies.data.provider.RemoteProviderSyncManager.NOTIFICATION_CHANNEL_ID,
                "Provider Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies when streaming providers are updated remotely"
            }
            notificationManager.createNotificationChannel(providerUpdatesChannel)
        }
    }

    private fun invalidateNetworkStateOnRouteChange() {
        com.oam.zenithmovies.core.network.AntiCensorshipDns.clearCache()
        com.oam.zenithmovies.core.network.RemoteSourceFailures.clearUnreachableHosts()
        com.oam.zenithmovies.streaming.engine.StreamFastArbiter.clearCache()
        NetworkClient.evictConnections()
    }

    private fun registerNetworkRouteChangeCallback() {
        runCatching {
            val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return
            var lastVpnActive: Boolean? = null
            var lastNetworkId: String? = null
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    val netId = network.toString()
                    if (lastNetworkId != null && lastNetworkId != netId) {
                        invalidateNetworkStateOnRouteChange()
                    }
                    lastNetworkId = netId
                }

                override fun onCapabilitiesChanged(
                    network: android.net.Network,
                    networkCapabilities: android.net.NetworkCapabilities
                ) {
                    val vpnActive = networkCapabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)
                    if (lastVpnActive != null && lastVpnActive != vpnActive) {
                        invalidateNetworkStateOnRouteChange()
                    }
                    lastVpnActive = vpnActive
                }

                override fun onLost(network: android.net.Network) {
                    invalidateNetworkStateOnRouteChange()
                }
            })
        }
    }
}
