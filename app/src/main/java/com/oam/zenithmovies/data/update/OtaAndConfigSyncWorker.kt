package com.oam.zenithmovies.data.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.oam.zenithmovies.MainActivity
import com.oam.zenithmovies.R
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager
import java.util.concurrent.TimeUnit

/**
 * Battery-conscious periodic WorkManager job syncing remote UI configuration and checking
 * GitHub `update.json` when connected with sufficient battery.
 */
class OtaAndConfigSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val remoteConfigMgr = RemoteConfigManager.getInstance(applicationContext)
            val cfg = remoteConfigMgr.fetchAndApply(force = true)
            runCatching {
                com.oam.zenithmovies.data.provider.RemoteProviderSyncManager
                    .getInstance(applicationContext)
                    .syncProviders(force = true)
            }

            if (cfg.features.enableAutoUpdateCheck) {
                val otaMgr = OtaUpdateManager.getInstance(applicationContext)
                val checkResult = otaMgr.checkForUpdates(force = false, silent = true)
                if (checkResult is ManifestValidationResult.UpdateAvailable) {
                    maybeNotifyUpdateAvailable(checkResult.manifest, checkResult.isMandatory)
                }
            }
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "Background OTA/Config sync failed cleanly: ${e.message}")
            Result.retry()
        }
    }

    private fun maybeNotifyUpdateAvailable(manifest: UpdateManifest, isMandatory: Boolean) {
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastNotifiedVersion = prefs.getInt(KEY_LAST_NOTIFIED_VERSION, -1)
        if (!isMandatory && lastNotifiedVersion >= manifest.versionCode) {
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "App Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies when a new version of Zenith Movies is ready"
            }
            nm.createNotificationChannel(channel)
        }

        val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (isMandatory) {
            "Required Update: Zenith Movies v${manifest.versionName}"
        } else {
            "Update Available: Zenith Movies v${manifest.versionName}"
        }
        val body = manifest.releaseNotes.ifBlank { "Tap to review and install the latest release." }

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        nm.notify(NOTIFICATION_ID, notification)
        prefs.edit().putInt(KEY_LAST_NOTIFIED_VERSION, manifest.versionCode).apply()
    }

    companion object {
        private const val TAG = "OtaAndConfigSyncWorker"
        private const val UNIQUE_WORK_NAME = "zenith_ota_and_config_sync"
        private const val PREFS_NAME = "zenith_ota_prefs"
        private const val KEY_LAST_NOTIFIED_VERSION = "last_notified_version_code"
        private const val CHANNEL_ID = "zenith_ota_updates"
        private const val NOTIFICATION_ID = 44091

        fun schedule(context: Context) {
            runCatching {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build()

                val workRequest = PeriodicWorkRequestBuilder<OtaAndConfigSyncWorker>(
                    12, TimeUnit.HOURS
                )
                    .setConstraints(constraints)
                    .build()

                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    workRequest
                )
            }.onFailure { err ->
                Log.w(TAG, "Failed scheduling periodic WorkManager OTA sync: ${err.message}")
            }
        }
    }
}
