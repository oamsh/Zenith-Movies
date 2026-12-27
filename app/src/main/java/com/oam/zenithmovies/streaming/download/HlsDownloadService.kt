package com.oam.zenithmovies.streaming.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.oam.zenithmovies.ui.common.ZenithToastManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Foreground Service for downloading full movies in HLS or progressive format.
 *
 * Runs stably in the background with persistent notification progress,
 * cancel/pause/resume actions, download speed indicators, and media indexing upon completion.
 */
class HlsDownloadService : Service() {

    companion object {
        private const val TAG = "HlsDownloadService"

        const val CHANNEL_ID = "zenith_downloads_channel"
        const val CHANNEL_NAME = "Zenith Movie Downloads"

        const val ACTION_START_DOWNLOAD = "com.oam.zenithmovies.action.START_DOWNLOAD"
        const val ACTION_CANCEL_DOWNLOAD = "com.oam.zenithmovies.action.CANCEL_DOWNLOAD"
        const val ACTION_PAUSE_DOWNLOAD = "com.oam.zenithmovies.action.PAUSE_DOWNLOAD"
        const val ACTION_RESUME_DOWNLOAD = "com.oam.zenithmovies.action.RESUME_DOWNLOAD"

        const val EXTRA_MOVIE_TITLE = "extra_movie_title"
        const val EXTRA_QUALITY_LABEL = "extra_quality_label"
        const val EXTRA_AUDIO_INFO = "extra_audio_info"
        const val EXTRA_DOWNLOAD_URL = "extra_download_url"
        const val EXTRA_HEADERS = "extra_headers"
        const val EXTRA_ESTIMATED_BYTES = "extra_estimated_bytes"
        const val EXTRA_DOWNLOAD_ID = "extra_download_id"
        const val EXTRA_AUDIO_TRACK_URI = "extra_audio_track_uri"
        const val EXTRA_SUBTITLE_URL = "extra_subtitle_url"
        const val EXTRA_SUBTITLE_LABEL = "extra_subtitle_label"
        const val EXTRA_MEDIA_TYPE = "extra_media_type"
        const val EXTRA_FALLBACK_URLS = "extra_fallback_urls"

        private const val BASE_NOTIFICATION_ID = 2000

        /**
         * Helper to start an in-app full movie download.
         */
        fun startDownload(
            context: Context,
            movieTitle: String,
            qualityLabel: String,
            downloadUrl: String,
            headers: Map<String, String>,
            estimatedSizeBytes: Long,
            audioInfo: String = "",
            audioTrackUri: String? = null,
            subtitleUrl: String? = null,
            subtitleLabel: String = "",
            mediaType: String = DownloadMetadataManager.inferMediaType(movieTitle),
            fallbackUrls: List<String> = emptyList()
        ) {
            if (downloadUrl.isBlank() || !downloadUrl.startsWith("http", ignoreCase = true)) {
                Log.w(TAG, "Rejected startDownload for invalid URL: '$downloadUrl'")
                return
            }

            val intent = Intent(context, HlsDownloadService::class.java).apply {
                action = ACTION_START_DOWNLOAD
                putExtra(EXTRA_MOVIE_TITLE, movieTitle)
                putExtra(EXTRA_QUALITY_LABEL, qualityLabel)
                putExtra(EXTRA_AUDIO_INFO, audioInfo)
                putExtra(EXTRA_DOWNLOAD_URL, downloadUrl)
                putExtra(EXTRA_HEADERS, HashMap(headers))
                putExtra(EXTRA_ESTIMATED_BYTES, estimatedSizeBytes)
                putExtra(EXTRA_AUDIO_TRACK_URI, audioTrackUri.orEmpty())
                putExtra(EXTRA_SUBTITLE_URL, subtitleUrl.orEmpty())
                putExtra(EXTRA_SUBTITLE_LABEL, subtitleLabel)
                putExtra(EXTRA_MEDIA_TYPE, mediaType)
                if (fallbackUrls.isNotEmpty()) {
                    putStringArrayListExtra(EXTRA_FALLBACK_URLS, ArrayList(fallbackUrls))
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val activeDownloads = ConcurrentHashMap<String, DownloadTask>()
    private var notificationManager: NotificationManager? = null

    private data class DownloadTask(
        val downloadId: String,
        val notificationId: Int,
        val movieTitle: String,
        val qualityLabel: String,
        var isCancelled: Boolean = false,
        var lastPercent: Int = 0,
        var lastStatusText: String = "Downloading...",
        var job: kotlinx.coroutines.Job? = null
    )

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_DOWNLOAD -> {
                val title = intent.getStringExtra(EXTRA_MOVIE_TITLE) ?: "Movie"
                val quality = intent.getStringExtra(EXTRA_QUALITY_LABEL) ?: "HD"
                val audio = intent.getStringExtra(EXTRA_AUDIO_INFO).orEmpty()
                val url = intent.getStringExtra(EXTRA_DOWNLOAD_URL).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val headers = (intent.getSerializableExtra(EXTRA_HEADERS) as? HashMap<String, String>) ?: emptyMap()
                val estimatedBytes = intent.getLongExtra(EXTRA_ESTIMATED_BYTES, 0L)
                val audioTrackUri = intent.getStringExtra(EXTRA_AUDIO_TRACK_URI)?.takeIf { it.isNotBlank() }
                val subtitleUrl = intent.getStringExtra(EXTRA_SUBTITLE_URL)?.takeIf { it.isNotBlank() }
                val subtitleLabel = intent.getStringExtra(EXTRA_SUBTITLE_LABEL).orEmpty()
                val mediaType = intent.getStringExtra(EXTRA_MEDIA_TYPE)
                    ?.takeIf { it.isNotBlank() }
                    ?: DownloadMetadataManager.inferMediaType(title)
                val fallbackUrls = intent.getStringArrayListExtra(EXTRA_FALLBACK_URLS)?.toList().orEmpty()

                if (url.isNotBlank() && url.startsWith("http", ignoreCase = true)) {
                    handleStartDownload(
                        movieTitle = title,
                        qualityLabel = quality,
                        downloadUrl = url,
                        headers = headers,
                        estimatedBytes = estimatedBytes,
                        audioInfo = audio,
                        audioTrackUri = audioTrackUri,
                        subtitleUrl = subtitleUrl,
                        subtitleLabel = subtitleLabel,
                        mediaType = mediaType,
                        fallbackUrls = fallbackUrls
                    )
                } else {
                    Log.w(TAG, "Ignored ACTION_START_DOWNLOAD with invalid URL: '$url'")
                    checkStopSelf()
                }
            }
            ACTION_CANCEL_DOWNLOAD -> {
                val downloadId = intent.getStringExtra(EXTRA_DOWNLOAD_ID)
                if (downloadId != null) {
                    handleCancelDownload(downloadId)
                }
            }
            ACTION_PAUSE_DOWNLOAD -> {
                val downloadId = intent.getStringExtra(EXTRA_DOWNLOAD_ID)
                if (downloadId != null) {
                    handlePauseResume(downloadId, isPaused = true)
                }
            }
            ACTION_RESUME_DOWNLOAD -> {
                val downloadId = intent.getStringExtra(EXTRA_DOWNLOAD_ID)
                if (downloadId != null) {
                    handlePauseResume(downloadId, isPaused = false)
                }
            }
        }

        return START_NOT_STICKY
    }

    private fun handleStartDownload(
        movieTitle: String,
        qualityLabel: String,
        downloadUrl: String,
        headers: Map<String, String>,
        estimatedBytes: Long,
        audioInfo: String = "",
        audioTrackUri: String? = null,
        subtitleUrl: String? = null,
        subtitleLabel: String = "",
        mediaType: String = DownloadMetadataManager.inferMediaType(movieTitle),
        fallbackUrls: List<String> = emptyList()
    ) {
        val downloadId = "${movieTitle}_${qualityLabel}"
        val notifId = BASE_NOTIFICATION_ID + kotlin.math.abs(downloadId.hashCode() % 1000)

        // Cancel previous task if one existed with same key
        activeDownloads[downloadId]?.let {
            it.isCancelled = true
            it.job?.cancel()
        }

        val task = DownloadTask(
            downloadId = downloadId,
            notificationId = notifId,
            movieTitle = movieTitle,
            qualityLabel = qualityLabel
        )
        activeDownloads[downloadId] = task

        // Register in DownloadTracker & DownloadMetadataManager
        DownloadTracker.startTracking(
            downloadId = downloadId,
            movieTitle = movieTitle,
            qualityLabel = qualityLabel,
            audioInfo = audioInfo,
            estimatedBytes = estimatedBytes,
            mediaType = mediaType,
            subtitleLabel = subtitleLabel
        )
        DownloadMetadataManager.saveMetadata(
            context = applicationContext,
            downloadId = downloadId,
            title = movieTitle,
            quality = qualityLabel,
            audioInfo = audioInfo,
            sizeText = DownloadTracker.DownloadItemState.formatBytes(estimatedBytes),
            fileFormat = "MP4",
            mediaType = mediaType,
            subtitleLabel = subtitleLabel
        )

        // 1. Immediately start foreground with initial notification to satisfy Android OS timing
        val initialNotif = buildProgressNotification(
            task = task,
            percent = 0,
            statusText = "Initializing stream download...",
            isPaused = false
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(notifId, initialNotif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(notifId, initialNotif)
            }
        } catch (e: Exception) {
            Log.e(TAG, "startForeground error: ${e.message}", e)
        }

        ZenithToastManager.show(
            applicationContext,
            "Downloading: $movieTitle ($qualityLabel)\nCheck Downloads tab for live speed & progress.",
            isLong = true
        )

        // 2. Launch background download coroutine
        val engine = HlsDownloadEngine(applicationContext)
        val job = serviceScope.launch(Dispatchers.IO) {
            var lastUpdate = 0L

            val result = engine.download(
                movieTitle = movieTitle,
                qualityLabel = qualityLabel,
                downloadUrl = downloadUrl,
                audioInfo = audioInfo,
                headers = headers,
                estimatedSizeBytes = estimatedBytes,
                audioTrackUri = audioTrackUri,
                subtitleUrl = subtitleUrl,
                subtitleLabel = subtitleLabel,
                fallbackUrls = fallbackUrls,
                onWaitingForNetwork = { waiting, reason ->
                    DownloadTracker.setWaitingForNetwork(downloadId, waiting, reason)
                    val waitStatus = if (waiting) reason else task.lastStatusText
                    val waitNotif = buildProgressNotification(task, task.lastPercent, waitStatus, isPaused = waiting)
                    notificationManager?.notify(notifId, waitNotif)
                },
                onProgress = { percent, downloaded, total, speed, currentSeg, totalSeg ->
                    val isProgressiveThreads = totalSeg in 2..16
                    val conns = if (isProgressiveThreads) currentSeg else if (totalSeg > 16) HlsDownloadEngine.HLS_PARALLEL_WORKERS else 1

                    val formattedDl = formatBytes(downloaded)
                    val formattedTot = formatBytes(total)
                    val formattedSpeed = formatSpeed(speed)
                    val status = if (isProgressiveThreads) {
                        "$percent% • $formattedDl / $formattedTot • $formattedSpeed ($currentSeg Threads)"
                    } else if (totalSeg > 16) {
                        "$percent% • $formattedDl / $formattedTot • $formattedSpeed (Seg $currentSeg/$totalSeg)"
                    } else {
                        "$percent% • $formattedDl / $formattedTot • $formattedSpeed"
                    }

                    DownloadTracker.updateProgress(
                        downloadId = downloadId,
                        percent = percent,
                        downloadedBytes = downloaded,
                        totalBytes = total,
                        speedBytesPerSec = speed,
                        currentSegment = currentSeg,
                        totalSegments = totalSeg,
                        connections = conns,
                        statusMessage = status
                    )

                    val now = System.currentTimeMillis()
                    if (now - lastUpdate >= 750 || percent == 100) {
                        lastUpdate = now
                        task.lastPercent = percent
                        task.lastStatusText = status

                        val isPaused = DownloadTracker.isPaused(downloadId)
                        val updatedNotif = buildProgressNotification(task, percent, status, isPaused)
                        notificationManager?.notify(notifId, updatedNotif)
                    }
                },
                isCancelled = { task.isCancelled || DownloadTracker.isCancelled(downloadId) },
                isPaused = { DownloadTracker.isPaused(downloadId) }
            )

            withContext(Dispatchers.Main) {
                activeDownloads.remove(downloadId)

                if (result.success) {
                    DownloadTracker.markCompleted(downloadId, result.outputUri, result.totalBytes)
                    DownloadMetadataManager.saveMetadata(
                        context = applicationContext,
                        downloadId = downloadId,
                        title = movieTitle,
                        quality = qualityLabel,
                        audioInfo = audioInfo,
                        sizeText = DownloadTracker.DownloadItemState.formatBytes(result.totalBytes),
                        fileFormat = "MP4",
                        mediaType = mediaType,
                        subtitlePath = result.subtitleFilePath.orEmpty(),
                        subtitleLabel = subtitleLabel,
                        filePath = result.filePath.orEmpty()
                    )
                    showCompletionNotification(task, result.outputUri, result.totalBytes)
                    ZenithToastManager.show(
                        applicationContext,
                        "✓ Download Complete: $movieTitle ($qualityLabel)",
                        isLong = true
                    )
                } else if (!task.isCancelled && !DownloadTracker.isCancelled(downloadId)) {
                    val errMsg = result.error?.localizedMessage ?: "Network error"
                    DownloadTracker.markFailed(downloadId, errMsg)
                    showFailureNotification(task, errMsg)
                } else {
                    notificationManager?.cancel(notifId)
                    ZenithToastManager.show(applicationContext, "Download cancelled: $movieTitle")
                }

                checkStopSelf()
            }
        }

        task.job = job
    }

    private fun handlePauseResume(downloadId: String, isPaused: Boolean) {
        val task = activeDownloads[downloadId] ?: return
        val status = if (isPaused) "Paused • ${task.lastPercent}%" else task.lastStatusText
        val notif = buildProgressNotification(task, task.lastPercent, status, isPaused)
        notificationManager?.notify(task.notificationId, notif)
    }

    private fun handleCancelDownload(downloadId: String) {
        val task = activeDownloads[downloadId]
        if (task != null) {
            Log.i(TAG, "User requested cancellation for: $downloadId")
            task.isCancelled = true
            task.job?.cancel()
            activeDownloads.remove(downloadId)
            notificationManager?.cancel(task.notificationId)
            checkStopSelf()
        }
    }

    private fun checkStopSelf() {
        if (activeDownloads.isEmpty()) {
            Log.i(TAG, "No active downloads remaining. Stopping foreground service.")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_DETACH)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(false)
            }
            stopSelf()
        }
    }

    private fun buildProgressNotification(
        task: DownloadTask,
        percent: Int,
        statusText: String,
        isPaused: Boolean
    ): android.app.Notification {
        val cancelIntent = Intent(this, HlsDownloadService::class.java).apply {
            action = ACTION_CANCEL_DOWNLOAD
            putExtra(EXTRA_DOWNLOAD_ID, task.downloadId)
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            task.notificationId + 1,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseResumeIntent = Intent(this, HlsDownloadService::class.java).apply {
            action = if (isPaused) ACTION_RESUME_DOWNLOAD else ACTION_PAUSE_DOWNLOAD
            putExtra(EXTRA_DOWNLOAD_ID, task.downloadId)
        }
        val pauseResumePendingIntent = PendingIntent.getService(
            this,
            task.notificationId + 2,
            pauseResumeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseActionText = if (isPaused) "Resume" else "Pause"
        val pauseActionIcon = if (isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("${task.movieTitle} (${task.qualityLabel})")
            .setContentText(statusText)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(100, percent, percent == 0)
            .setOngoing(!isPaused)
            .setOnlyAlertOnce(true)
            .addAction(pauseActionIcon, pauseActionText, pauseResumePendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun showCompletionNotification(task: DownloadTask, outputUri: Uri?, totalBytes: Long) {
        val viewIntent = Intent(this, com.oam.zenithmovies.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "downloads")
        }
        val viewPendingIntent = PendingIntent.getActivity(
            this,
            task.notificationId + 500,
            viewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Download Complete: ${task.movieTitle}")
            .setContentText("${task.qualityLabel} • ${formatBytes(totalBytes)} • Saved in Zenith Movie/Downloads")
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentIntent(viewPendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        notificationManager?.notify(task.notificationId, notif)
    }

    private fun showFailureNotification(task: DownloadTask, errorMsg: String) {
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Download Failed: ${task.movieTitle}")
            .setContentText(errorMsg)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        notificationManager?.notify(task.notificationId, notif)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Shows live download progress for ZenithMovies"
                setShowBadge(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                enableVibration(false)
                setSound(null, null)
            }
            notificationManager?.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1_073_741_824 -> String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824.0)
            bytes >= 1_048_576 -> String.format(Locale.US, "%.0f MB", bytes / 1_048_576.0)
            else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        }
    }

    private fun formatSpeed(bytesPerSec: Long): String {
        return when {
            bytesPerSec >= 1_048_576 -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / 1_048_576.0)
            bytesPerSec >= 1024 -> String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024.0)
            else -> "$bytesPerSec B/s"
        }
    }
}
