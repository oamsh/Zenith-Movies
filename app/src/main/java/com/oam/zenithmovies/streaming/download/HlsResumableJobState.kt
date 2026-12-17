package com.oam.zenithmovies.streaming.download

import com.google.gson.Gson
import java.io.File

enum class DownloadNetworkStatus(val waitingMessage: String) {
    OK(""),
    WAIT_WIFI("Waiting for Wi-Fi connection..."),
    WAIT_INTERNET("Waiting for internet connection...")
}

/**
 * Pure policy deciding whether downloads should actively transfer or pause cleanly in WAITING_FOR_NETWORK.
 */
object DownloadNetworkPolicy {
    fun evaluate(
        hasValidatedInternet: Boolean,
        isUnmeteredOrWifi: Boolean,
        wifiOnlyEnabled: Boolean
    ): DownloadNetworkStatus {
        if (!hasValidatedInternet) return DownloadNetworkStatus.WAIT_INTERNET
        if (wifiOnlyEnabled && !isUnmeteredOrWifi) return DownloadNetworkStatus.WAIT_WIFI
        return DownloadNetworkStatus.OK
    }
}

/**
 * Disk-backed state checkpoint for resumable multi-track HLS downloads.
 * Persists completed video and audio segment indices so pausing, network drops,
 * or process restarts continue without re-downloading completed segments.
 */
data class HlsResumableJobState(
    val jobId: String,
    val manifestUrl: String,
    val videoPlaylistUri: String,
    val audioPlaylistUri: String = "",
    val totalVideoSegments: Int,
    val totalAudioSegments: Int = 0,
    val completedVideoIndices: Set<Int> = emptySet(),
    val completedAudioIndices: Set<Int> = emptySet(),
    val videoBytesDownloaded: Long = 0L,
    val audioBytesDownloaded: Long = 0L,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun toJson(): String = gson.toJson(this)

    companion object {
        private val gson = Gson()

        fun fromJson(raw: String?): HlsResumableJobState? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                gson.fromJson(raw, HlsResumableJobState::class.java)
            }.getOrNull()
        }

        fun jobWorkDir(baseDir: File, jobId: String): File {
            val safeId = jobId.replace(Regex("""[^\w.-]"""), "_")
            return File(File(baseDir, "hls_jobs"), safeId)
        }

        fun loadFromDir(jobDir: File): HlsResumableJobState? {
            val stateFile = File(jobDir, "job_state.json")
            if (!stateFile.exists()) return null
            return runCatching { fromJson(stateFile.readText()) }.getOrNull()
        }

        fun saveToDir(jobDir: File, state: HlsResumableJobState) {
            if (!jobDir.exists()) jobDir.mkdirs()
            val stateFile = File(jobDir, "job_state.json")
            val tmpFile = File(jobDir, "job_state.json.tmp")
            tmpFile.writeText(state.toJson())
            if (stateFile.exists()) stateFile.delete()
            tmpFile.renameTo(stateFile)
        }
    }
}
