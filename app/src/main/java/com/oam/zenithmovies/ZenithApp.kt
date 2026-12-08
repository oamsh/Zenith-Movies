package com.oam.zenithmovies

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager
import com.oam.zenithmovies.data.update.OtaAndConfigSyncWorker
import com.oam.zenithmovies.data.update.OtaUpdateManager
import com.oam.zenithmovies.streaming.download.HlsDownloadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
        com.oam.zenithmovies.data.repository.ContentRegionManager.init(this)
        createGlobalNotificationChannels()
        com.oam.zenithmovies.data.repository.UserDataSyncManager.getInstance(this)
        val remoteConfigMgr = RemoteConfigManager.getInstance(this)
        val otaMgr = OtaUpdateManager.getInstance(this)
        OtaAndConfigSyncWorker.schedule(this)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val cfg = runCatching { remoteConfigMgr.fetchAndApply(force = false) }.getOrNull()
            if (cfg?.features?.enableAutoUpdateCheck != false) {
                runCatching { otaMgr.checkForUpdates(force = false, silent = true) }
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient { NetworkClient.defaultOkHttpClient }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(250L * 1024 * 1024) // 250 MB generous disk cache for offline posters
                    .build()
            }
            .respectCacheHeaders(false) // Ensures posters remain cached on disk for true offline display regardless of CDN headers
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .crossfade(true)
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
        }
    }
}
