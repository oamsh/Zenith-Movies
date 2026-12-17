package com.oam.zenithmovies.streaming.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Real-time state holder and coordinator for in-app video downloads.
 * Exposes active download states, speeds, ETAs, and commands (pause, resume, cancel)
 * to DownloadsScreen and foreground services.
 */
object DownloadTracker {

    data class DownloadItemState(
        val downloadId: String,
        val movieTitle: String,
        val qualityLabel: String,
        val audioInfo: String = "",
        val percent: Int = 0,
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = 0L,
        val speedBytesPerSec: Long = 0L,
        val currentSegment: Int = 0,
        val totalSegments: Int = 0,
        val connections: Int = 1,
        val statusMessage: String = "",
        val isPaused: Boolean = false,
        val isWaitingForNetwork: Boolean = false,
        val waitingReason: String = "",
        val mediaType: String = "movie",
        val subtitleLabel: String = "",
        val isCancelled: Boolean = false,
        val isCompleted: Boolean = false,
        val error: String? = null,
        val completedUri: Uri? = null,
        val startTimeMs: Long = System.currentTimeMillis()
    ) {
        val etaSeconds: Long
            get() {
                if (speedBytesPerSec <= 0 || totalBytes <= downloadedBytes) return 0L
                return (totalBytes - downloadedBytes) / speedBytesPerSec
            }

        val formattedSpeed: String
            get() = when {
                speedBytesPerSec >= 1_048_576 -> String.format(Locale.US, "%.1f MB/s", speedBytesPerSec / 1_048_576.0)
                speedBytesPerSec >= 1024 -> String.format(Locale.US, "%.0f KB/s", speedBytesPerSec / 1024.0)
                else -> "$speedBytesPerSec B/s"
            }

        val formattedDownloaded: String
            get() = formatBytes(downloadedBytes)

        val formattedTotal: String
            get() = formatBytes(totalBytes)

        val formattedEta: String
            get() {
                val sec = etaSeconds
                return when {
                    sec <= 0 -> "--"
                    sec < 60 -> "${sec}s"
                    sec < 3600 -> "${sec / 60}m ${sec % 60}s"
                    else -> "${sec / 3600}h ${(sec % 3600) / 60}m"
                }
            }

        companion object {
            fun formatBytes(bytes: Long): String {
                return when {
                    bytes >= 1_073_741_824 -> String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824.0)
                    bytes >= 1_048_576 -> String.format(Locale.US, "%.0f MB", bytes / 1_048_576.0)
                    else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
                }
            }
        }
    }

    private val _downloads = MutableStateFlow<Map<String, DownloadItemState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadItemState>> = _downloads.asStateFlow()

    private val pauseMap = ConcurrentHashMap<String, Boolean>()
    private val cancelMap = ConcurrentHashMap<String, Boolean>()

    fun startTracking(
        downloadId: String,
        movieTitle: String,
        qualityLabel: String,
        audioInfo: String = "",
        estimatedBytes: Long = 0L,
        mediaType: String = DownloadMetadataManager.inferMediaType(movieTitle),
        subtitleLabel: String = ""
    ) {
        pauseMap[downloadId] = false
        cancelMap[downloadId] = false
        val item = DownloadItemState(
            downloadId = downloadId,
            movieTitle = movieTitle,
            qualityLabel = qualityLabel,
            audioInfo = audioInfo,
            totalBytes = estimatedBytes,
            mediaType = mediaType,
            subtitleLabel = subtitleLabel
        )
        _downloads.value = _downloads.value + (downloadId to item)
    }

    fun updateProgress(
        downloadId: String,
        percent: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        currentSegment: Int,
        totalSegments: Int,
        connections: Int = 1,
        statusMessage: String = ""
    ) {
        val current = _downloads.value[downloadId] ?: return
        val updated = current.copy(
            percent = percent,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            speedBytesPerSec = speedBytesPerSec,
            currentSegment = currentSegment,
            totalSegments = totalSegments,
            connections = connections,
            statusMessage = statusMessage,
            isPaused = pauseMap[downloadId] ?: false,
            isWaitingForNetwork = false,
            waitingReason = ""
        )
        _downloads.value = _downloads.value + (downloadId to updated)
    }

    fun setWaitingForNetwork(downloadId: String, waiting: Boolean, reason: String = "") {
        val current = _downloads.value[downloadId] ?: return
        if (current.isWaitingForNetwork == waiting && current.waitingReason == reason) return
        _downloads.value = _downloads.value + (
            downloadId to current.copy(
                isWaitingForNetwork = waiting,
                waitingReason = if (waiting) reason else "",
                speedBytesPerSec = if (waiting) 0L else current.speedBytesPerSec,
                statusMessage = if (waiting && reason.isNotBlank()) reason else current.statusMessage
            )
        )
    }

    fun togglePause(context: Context, downloadId: String) {
        val currentPause = pauseMap[downloadId] ?: false
        val newPause = !currentPause
        pauseMap[downloadId] = newPause

        val current = _downloads.value[downloadId]
        if (current != null) {
            _downloads.value = _downloads.value + (downloadId to current.copy(isPaused = newPause, speedBytesPerSec = 0L))
        }

        // Notify HlsDownloadService
        val action = if (newPause) HlsDownloadService.ACTION_PAUSE_DOWNLOAD else HlsDownloadService.ACTION_RESUME_DOWNLOAD
        val intent = Intent(context, HlsDownloadService::class.java).apply {
            this.action = action
            putExtra(HlsDownloadService.EXTRA_DOWNLOAD_ID, downloadId)
        }
        context.startService(intent)
    }

    fun cancel(context: Context, downloadId: String) {
        cancelMap[downloadId] = true
        _downloads.value = _downloads.value - downloadId
        pauseMap.remove(downloadId)

        val intent = Intent(context, HlsDownloadService::class.java).apply {
            action = HlsDownloadService.ACTION_CANCEL_DOWNLOAD
            putExtra(HlsDownloadService.EXTRA_DOWNLOAD_ID, downloadId)
        }
        context.startService(intent)
    }

    fun markCompleted(downloadId: String, outputUri: Uri?, totalBytes: Long) {
        val current = _downloads.value[downloadId]
        if (current != null) {
            val completed = current.copy(
                percent = 100,
                downloadedBytes = totalBytes,
                totalBytes = totalBytes,
                speedBytesPerSec = 0L,
                isPaused = false,
                isWaitingForNetwork = false,
                waitingReason = "",
                isCompleted = true,
                completedUri = outputUri
            )
            _downloads.value = _downloads.value + (downloadId to completed)
        }
        pauseMap.remove(downloadId)
        cancelMap.remove(downloadId)
    }

    fun markFailed(downloadId: String, error: String) {
        val current = _downloads.value[downloadId]
        if (current != null) {
            _downloads.value = _downloads.value + (downloadId to current.copy(error = error, speedBytesPerSec = 0L))
        }
        pauseMap.remove(downloadId)
        cancelMap.remove(downloadId)
    }

    fun removeCompletedOrFailed(downloadId: String) {
        _downloads.value = _downloads.value - downloadId
        pauseMap.remove(downloadId)
        cancelMap.remove(downloadId)
    }

    fun isPaused(downloadId: String): Boolean = pauseMap[downloadId] ?: false

    fun isCancelled(downloadId: String): Boolean = cancelMap[downloadId] ?: false
}
