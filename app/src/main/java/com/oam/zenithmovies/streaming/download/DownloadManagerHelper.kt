package com.oam.zenithmovies.streaming.download

import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Log
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.player.NativePlayerEngine
import com.oam.zenithmovies.ui.common.ZenithToastManager
import java.io.File
import java.util.Locale

/**
 * Data models and helper utilities for resolving multiple download sources,
 * video quality renditions, and launching in-app or external downloads.
 */
data class DownloadSource(
    val id: String,
    val name: String,
    val host: String,
    val isPrimary: Boolean,
    val qualities: List<DownloadQualityOption>
)

data class DownloadTarget(
    val tmdbId: Int,
    val title: String,
    val isTv: Boolean,
    val season: Int = 1,
    val episode: Int = 1,
    val imdbId: String? = null,
    val releaseYear: String? = null,
    val preferredAudio: String? = null
)

data class DownloadQualityOption(
    val label: String,
    val resolution: String,
    val bitrateText: String,
    val estimatedSizeText: String,
    val estimatedSizeBytes: Long = 0L,
    val downloadUrl: String,
    val headers: Map<String, String> = emptyMap(),
    val format: String = "Direct MP4",
    val audioInfo: String = "",
    val providerName: String = "HDHub4u",
    val audioTrackUri: String? = null,
    val subtitleUrl: String? = null,
    val subtitleLabel: String = "",
    val mediaType: String = "",
    val codecLabel: String = "",
    val hostLabel: String = "",
    val fallbackUrls: List<String> = emptyList()
)

object DownloadManagerHelper {

    private const val TAG = "DownloadManagerHelper"

    /**
     * Resolves and normalizes a prominent, user-friendly audio language badge
     * (e.g., "Multi-Audio (Hindi + English)", "Hindi Dubbed", "Dual Audio", "English (Original)")
     * from provider audio tags, server names, and stream metadata.
     */
    fun resolveAudioLabel(audioInfo: String, serverName: String = "", title: String = ""): String {
        val combined = "$audioInfo $serverName $title".trim()
        val lower = combined.lowercase(Locale.ROOT)

        val hasHindi = lower.contains("hindi") || lower.contains("{hin") || lower.contains("[hin") || lower.contains("hin-") || lower.contains("hin+")
        val hasEnglish = lower.contains("english") || lower.contains("eng")
        val hasTamil = lower.contains("tamil") || lower.contains("tam")
        val hasTelugu = lower.contains("telugu") || lower.contains("tel")
        val hasMulti = lower.contains("multi") || lower.contains("multiaudio")
        val hasDual = lower.contains("dual") || lower.contains("dual audio")

        return when {
            (hasMulti || hasDual) && hasHindi && (hasTamil || hasTelugu) -> "Multi-Audio (Hindi + Regional)"
            (hasMulti || hasDual) && hasHindi -> "Multi-Audio (Hindi + English)"
            hasDual -> "Dual Audio (Hindi + English)"
            hasMulti -> "Multi-Audio"
            hasHindi && hasEnglish -> "Dual Audio (Hindi + English)"
            hasHindi && (lower.contains("dubbed") || lower.contains("dub")) -> "Hindi Dubbed"
            hasHindi -> "Hindi Dubbed"
            hasTamil -> "Tamil Audio"
            hasTelugu -> "Telugu Audio"
            lower.contains("spanish") || lower.contains("spa") -> "Spanish Audio"
            audioInfo.isNotBlank() && !audioInfo.equals("Default", ignoreCase = true) -> {
                audioInfo.replace("{", "").replace("}", "").replace("[", "").replace("]", "").trim()
            }
            hasEnglish -> "English (Original)"
            else -> "Original Audio"
        }
    }

    fun extractCodecLabel(title: String, serverName: String = "", url: String = ""): String {
        val combined = "$title $serverName $url"
        return when {
            Regex("""\b10\s*bit\b""", RegexOption.IGNORE_CASE).containsMatchIn(combined) &&
                Regex("""\b(hevc|x265|h\.?265)\b""", RegexOption.IGNORE_CASE).containsMatchIn(combined) -> "10bit HEVC"
            Regex("""\b(hevc|x265|h\.?265)\b""", RegexOption.IGNORE_CASE).containsMatchIn(combined) -> "HEVC x265"
            Regex("""\bav1\b""", RegexOption.IGNORE_CASE).containsMatchIn(combined) -> "AV1"
            Regex("""\b(x264|h\.?264|avc)\b""", RegexOption.IGNORE_CASE).containsMatchIn(combined) -> "x264"
            Regex("""\b10\s*bit\b""", RegexOption.IGNORE_CASE).containsMatchIn(combined) -> "10bit"
            else -> ""
        }
    }

    fun extractHostLabel(serverName: String, url: String): String {
        val s = serverName.trim()
        if (s.isNotBlank() && !s.equals("Default", ignoreCase = true) && !s.equals("Direct", ignoreCase = true)) {
            return s.replace(Regex("""\s*\([^)]*\)\s*$"""), "").trim().takeIf { it.isNotBlank() } ?: s
        }
        val host = runCatching { Uri.parse(url).host.orEmpty().lowercase(Locale.ROOT) }.getOrDefault("")
        return when {
            host.contains("r2.dev") || host.contains("r2.cloudflarestorage") -> "CF Storage"
            host.contains("pixeldrain") -> "Pixeldrain"
            host.contains("gofile") -> "GoFile"
            host.contains("hubcdn") -> "HubCDN"
            host.contains("workers.dev") -> "CF Worker"
            host.contains("googleusercontent") -> "Google CDN"
            host.isNotBlank() -> host.removePrefix("www.")
            else -> "Direct CDN"
        }
    }

    private fun qualityTierRank(label: String): Int {
        val lower = label.lowercase(Locale.ROOT)
        return when {
            "4k" in lower || "2160" in lower -> 5
            "1080" in lower -> 4
            "720" in lower -> 3
            "480" in lower -> 2
            "360" in lower -> 1
            else -> 0
        }
    }

    private fun hostReliabilityRank(serverName: String, url: String): Int {
        val lower = serverName.lowercase(Locale.ROOT)
        return when {
            "cf storage" in lower -> 100
            "pixeldrain" in lower || "pixeldrain" in url.lowercase(Locale.ROOT) -> 90
            "gofile" in lower -> 85
            "cf mirror" in lower -> 75
            "hubcdn" in lower || "fastdl" in lower -> 70
            "cf worker" in lower || "workers.dev" in url.lowercase(Locale.ROOT) -> 45
            "gdrive" in lower || "googleusercontent" in url.lowercase(Locale.ROOT) -> 20
            else -> 60
        }
    }

    /**
     * Resolves all available download sources and quality options across the active stream
     * and all multi-provider streams discovered in the background.
     */
    fun resolveDownloadSources(
        stream: StreamItem?,
        durationMs: Long,
        detectedQualities: List<NativePlayerEngine.VideoQualityInfo>,
        allStreams: List<StreamItem> = emptyList()
    ): List<DownloadSource> {
        val sources = mutableListOf<DownloadSource>()
        val allReleases = (allStreams + listOfNotNull(stream))
            .filter { it.url.isNotBlank() && !it.url.startsWith("dummy:", ignoreCase = true) && it.url.startsWith("http", ignoreCase = true) }
            .distinctBy { it.url }

        if (allReleases.isEmpty()) {
            return emptyList()
        }

        // 1. Direct Multi-Audio / Progressive Releases (Primary)
        val progressiveStreams = allReleases
            .filter { it.isDirectFile || it.mediaType == StreamMediaType.PROGRESSIVE }
            .sortedWith(
                compareByDescending<StreamItem> { qualityTierRank(it.qualityBadge) }
                    .thenByDescending { hostReliabilityRank(it.serverName, it.url) }
            )
        if (progressiveStreams.isNotEmpty()) {
            val rawOptions = progressiveStreams.map { item ->
                val formatDesc = if (item.url.contains(".mkv", ignoreCase = true) || item.mimeType.contains("matroska") || item.serverName.contains("MKV", ignoreCase = true)) {
                    "Direct MKV"
                } else {
                    "Direct MP4"
                }
                val resText = when (item.qualityBadge) {
                    "4K", "2160p" -> "3840x2160"
                    "1080p" -> "1920x1080"
                    "720p" -> "1280x720"
                    "480p" -> "854x480"
                    else -> "1920x1080"
                }
                val bitrateText = when (item.qualityBadge) {
                    "4K", "2160p" -> "8.5 Mbps"
                    "1080p" -> "3.5 Mbps"
                    "720p" -> "1.8 Mbps"
                    else -> "1.2 Mbps"
                }
                val (estSizeText, estSizeBytes) = estimateFileSizeAndBytes(durationMs, item.qualityBadge, bitrateText)
                val effectiveHeaders = LinkedHashMap(item.headers).apply {
                    if (!item.cookie.isNullOrBlank()) put("Cookie", item.cookie)
                }
                val extractedSize = Regex("""\d+(\.\d+)?\s*(GB|MB)""", RegexOption.IGNORE_CASE).find(item.serverName)?.value
                    ?: Regex("""\d+(\.\d+)?\s*(GB|MB)""", RegexOption.IGNORE_CASE).find(item.title)?.value
                val finalSizeText = extractedSize ?: estSizeText
                val audioBadge = resolveAudioLabel(item.audioInfo, item.serverName, item.title)
                val codecBadge = extractCodecLabel(item.title, item.serverName, item.url)
                val hostBadge = extractHostLabel(item.serverName, item.url)

                DownloadQualityOption(
                    label = item.qualityBadge.ifBlank { "HD" },
                    resolution = "$resText · $formatDesc",
                    bitrateText = bitrateText,
                    estimatedSizeText = finalSizeText,
                    estimatedSizeBytes = estSizeBytes,
                    downloadUrl = item.url,
                    headers = effectiveHeaders,
                    format = formatDesc,
                    audioInfo = audioBadge,
                    providerName = item.providerName,
                    codecLabel = codecBadge,
                    hostLabel = hostBadge
                )
            }
            val options = rawOptions.map { opt ->
                val sameTierFallbacks = rawOptions
                    .filter { it.downloadUrl != opt.downloadUrl && qualityTierRank(it.label) == qualityTierRank(opt.label) }
                    .map { it.downloadUrl }
                val otherFallbacks = rawOptions
                    .filter { it.downloadUrl != opt.downloadUrl && qualityTierRank(it.label) != qualityTierRank(opt.label) }
                    .map { it.downloadUrl }
                opt.copy(fallbackUrls = (sameTierFallbacks + otherFallbacks).distinct())
            }

            val isMultiAudioSource = options.any {
                it.audioInfo.contains("Multi", ignoreCase = true) ||
                it.audioInfo.contains("Hindi", ignoreCase = true) ||
                it.audioInfo.contains("Dual", ignoreCase = true)
            }
            val providerDisplay = progressiveStreams.firstOrNull()?.providerName?.takeIf { it.isNotBlank() }
            val sourceName = when {
                providerDisplay != null && progressiveStreams.all { it.providerId == "hdhub4u" } ->
                    if (isMultiAudioSource) "HDHub4u · Multi-Audio Releases" else "HDHub4u · Direct Releases"
                isMultiAudioSource -> "Multi-Audio Direct Releases"
                else -> "Direct Video Releases"
            }
            val hostName = progressiveStreams.firstOrNull()?.let {
                runCatching { Uri.parse(it.url).host }.getOrNull()
            }?.takeIf { !it.isNullOrBlank() } ?: "Direct CDN"

            sources.add(
                DownloadSource(
                    id = "progressive_releases",
                    name = sourceName,
                    host = hostName,
                    isPrimary = true,
                    qualities = options
                )
            )
        }

        // 2. Additional HLS / Adaptive Multi-Provider Servers
        val otherHlsStreams = allReleases.filter {
            !it.isDirectFile && it.mediaType != StreamMediaType.PROGRESSIVE
        }
        otherHlsStreams.take(5).forEachIndexed { idx, item ->
            val host = runCatching { Uri.parse(item.url).host }.getOrNull() ?: item.providerName
            val qualities = buildQualityOptionsForStream(
                item = item,
                durationMs = durationMs,
                detectedQualities = if (idx == 0 && sources.isEmpty()) detectedQualities else emptyList()
            )
            sources.add(
                DownloadSource(
                    id = "hls_${idx}_${item.url.hashCode()}",
                    name = item.serverName.ifBlank { "Server ${idx + 1}" },
                    host = host,
                    isPrimary = sources.isEmpty(),
                    qualities = qualities
                )
            )
        }

        if (sources.isEmpty() && stream != null && stream.url.startsWith("http", ignoreCase = true)) {
            val qualities = buildQualityOptionsForStream(stream, durationMs, detectedQualities)
            sources.add(
                DownloadSource(
                    id = "default_stream",
                    name = stream.serverName.ifBlank { "Default Server" },
                    host = "stream",
                    isPrimary = true,
                    qualities = qualities
                )
            )
        }

        // 3. Fallback URL of active stream (if present)
        val fallback = stream?.fallbackUrl
        if (!fallback.isNullOrBlank() && fallback.startsWith("http", ignoreCase = true) && fallback != stream.url && allReleases.none { it.url == fallback }) {
            val fallbackHost = runCatching { Uri.parse(fallback).host }.getOrNull() ?: "Mirror Server"
            val fallbackAudio = resolveAudioLabel(stream.audioInfo, stream.serverName, stream.title)
            val fallbackQualities = buildQualityOptionsForUrl(
                baseUrl = fallback,
                headers = stream.headers,
                cookie = stream.cookie,
                mediaType = stream.mediaType,
                durationMs = durationMs,
                detectedQualities = detectedQualities,
                audioInfo = fallbackAudio,
                providerName = stream.providerName
            )
            sources.add(
                DownloadSource(
                    id = "proxy_mirror",
                    name = "Mirror Server",
                    host = fallbackHost,
                    isPrimary = false,
                    qualities = fallbackQualities
                )
            )
        }

        return sources
    }

    private fun buildQualityOptionsForStream(
        item: StreamItem,
        durationMs: Long,
        detectedQualities: List<NativePlayerEngine.VideoQualityInfo>
    ): List<DownloadQualityOption> {
        val audioBadge = resolveAudioLabel(item.audioInfo, item.serverName, item.title)
        if (item.isDirectFile || item.mediaType == StreamMediaType.PROGRESSIVE) {
            val effectiveHeaders = LinkedHashMap(item.headers).apply {
                if (!item.cookie.isNullOrBlank()) put("Cookie", item.cookie)
            }
            val isMkv = item.url.contains(".mkv", ignoreCase = true) || item.mimeType.contains("matroska")
            val formatDesc = if (isMkv) "Direct MKV" else "Direct MP4"
            val badge = item.qualityBadge.ifBlank { "1080p" }
            val (res, bitrate) = when (badge) {
                "4K", "2160p" -> "3840x2160" to "8.5 Mbps"
                "1080p" -> "1920x1080" to "3.5 Mbps"
                "720p" -> "1280x720" to "1.8 Mbps"
                else -> "1280x720" to "1.2 Mbps"
            }
            val (estSizeText, estSizeBytes) = estimateFileSizeAndBytes(durationMs, badge, bitrate)
            val label = badge.ifBlank { "HD" }
            return listOf(
                DownloadQualityOption(
                    label = label,
                    resolution = "$res · $formatDesc",
                    bitrateText = bitrate,
                    estimatedSizeText = estSizeText,
                    estimatedSizeBytes = estSizeBytes,
                    downloadUrl = item.url,
                    headers = effectiveHeaders,
                    format = formatDesc,
                    audioInfo = audioBadge,
                    providerName = item.providerName
                )
            )
        }
        return buildQualityOptionsForUrl(
            baseUrl = item.url,
            headers = item.headers,
            cookie = item.cookie,
            mediaType = item.mediaType,
            durationMs = durationMs,
            detectedQualities = detectedQualities,
            audioInfo = audioBadge,
            providerName = item.providerName
        )
    }

    private fun buildQualityOptionsForUrl(
        baseUrl: String,
        headers: Map<String, String>,
        cookie: String?,
        mediaType: StreamMediaType,
        durationMs: Long,
        detectedQualities: List<NativePlayerEngine.VideoQualityInfo>,
        audioInfo: String = "",
        providerName: String = "MultiProvider"
    ): List<DownloadQualityOption> {
        val options = mutableListOf<DownloadQualityOption>()
        val effectiveHeaders = LinkedHashMap(headers).apply {
            if (!cookie.isNullOrBlank()) put("Cookie", cookie)
        }

        val formatDesc = when (mediaType) {
            StreamMediaType.HLS -> "HLS (.m3u8)"
            StreamMediaType.DASH -> "DASH (.mpd)"
            StreamMediaType.PROGRESSIVE -> if (baseUrl.contains(".mkv", ignoreCase = true)) "MKV Video" else "MP4 Video"
        }

        val specificQualities = detectedQualities.filter { it.index != -1 }
        val hasPartitionedTokens = Regex("""-s(\d+p)-""").containsMatchIn(baseUrl)

        if (specificQualities.size > 1) {
            specificQualities.forEach { quality ->
                val qualityUrl = deriveQualityUrl(baseUrl, quality.label)
                val (estSizeText, estSizeBytes) = estimateFileSizeAndBytes(durationMs, quality.label, quality.bitrateText)
                options.add(
                    DownloadQualityOption(
                        label = quality.label,
                        resolution = quality.resolution,
                        bitrateText = quality.bitrateText,
                        estimatedSizeText = estSizeText,
                        estimatedSizeBytes = estSizeBytes,
                        downloadUrl = qualityUrl,
                        headers = effectiveHeaders,
                        format = formatDesc,
                        audioInfo = audioInfo,
                        providerName = providerName
                    )
                )
            }
        } else if (hasPartitionedTokens || specificQualities.isEmpty()) {
            // Provide full range of standard resolution tiers
            val defaultTiers = listOf(
                Triple("1080p (FHD)", "1920x1080", "3.2 Mbps"),
                Triple("720p (HD)", "1280x720", "1.8 Mbps"),
                Triple("480p (SD)", "854x480", "1.0 Mbps"),
                Triple("360p", "640x360", "600 kbps")
            )

            defaultTiers.forEach { (label, res, bitrate) ->
                val qualityUrl = deriveQualityUrl(baseUrl, label)
                val (estSizeText, estSizeBytes) = estimateFileSizeAndBytes(durationMs, label, bitrate)
                options.add(
                    DownloadQualityOption(
                        label = label,
                        resolution = res,
                        bitrateText = bitrate,
                        estimatedSizeText = estSizeText,
                        estimatedSizeBytes = estSizeBytes,
                        downloadUrl = qualityUrl,
                        headers = effectiveHeaders,
                        format = formatDesc,
                        audioInfo = audioInfo,
                        providerName = providerName
                    )
                )
            }
        } else {
            val q = specificQualities.first()
            val (estSizeText, estSizeBytes) = estimateFileSizeAndBytes(durationMs, q.label, q.bitrateText)
            options.add(
                DownloadQualityOption(
                    label = q.label,
                    resolution = q.resolution,
                    bitrateText = q.bitrateText,
                    estimatedSizeText = estSizeText,
                    estimatedSizeBytes = estSizeBytes,
                    downloadUrl = baseUrl,
                    headers = effectiveHeaders,
                    format = formatDesc,
                    audioInfo = audioInfo,
                    providerName = providerName
                )
            )
        }

        return options
    }

    /**
     * Replaces standard quality markers in the stream URL (e.g. index-s1080p-v1-a1.m3u8 -> index-s720p-v1-a1.m3u8)
     * if the provider uses partitioned playlist renditions.
     */
    private fun deriveQualityUrl(originalUrl: String, targetQualityLabel: String): String {
        val targetToken = when {
            "1080" in targetQualityLabel -> "1080p"
            "720" in targetQualityLabel -> "720p"
            "480" in targetQualityLabel -> "480p"
            "360" in targetQualityLabel -> "360p"
            "266" in targetQualityLabel || "240" in targetQualityLabel -> "266p"
            else -> return originalUrl
        }

        val qualityRegex = Regex("""-s(\d+p)-""")
        return if (qualityRegex.containsMatchIn(originalUrl)) {
            originalUrl.replace(qualityRegex, "-s${targetToken}-")
        } else {
            originalUrl
        }
    }

    /**
     * Estimates file size in human-readable units and raw bytes based on duration and bitrate.
     */
    private fun estimateFileSizeAndBytes(durationMs: Long, qualityLabel: String, bitrateText: String): Pair<String, Long> {
        val durationSec = if (durationMs > 0) durationMs / 1000.0 else 7200.0 // fallback to 2h typical movie

        val estimatedBytes = when {
            "Mbps" in bitrateText -> {
                val mbps = bitrateText.replace("Mbps", "").trim().toDoubleOrNull() ?: 2.5
                (mbps * 1_000_000 / 8.0) * durationSec
            }
            "kbps" in bitrateText -> {
                val kbps = bitrateText.replace("kbps", "").trim().toDoubleOrNull() ?: 800.0
                (kbps * 1_000 / 8.0) * durationSec
            }
            "1080" in qualityLabel -> (3.2 * 1_000_000 / 8.0) * durationSec
            "720" in qualityLabel -> (1.8 * 1_000_000 / 8.0) * durationSec
            "480" in qualityLabel -> (1.0 * 1_000_000 / 8.0) * durationSec
            else -> (0.6 * 1_000_000 / 8.0) * durationSec
        }.toLong()

        return Pair(formatBytes(estimatedBytes), estimatedBytes)
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1_073_741_824 -> String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824.0)
            bytes >= 1_048_576 -> String.format(Locale.US, "%.0f MB", bytes / 1_048_576.0)
            else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        }
    }

    /**
     * Starts a full movie in-app download via [HlsDownloadService].
     * Handles HLS streams (fMP4 / TS segments stitched into .mp4) and progressive video.
     */
    fun startInAppDownload(context: Context, movieTitle: String, option: DownloadQualityOption) {
        if (option.downloadUrl.isBlank() || !option.downloadUrl.startsWith("http", ignoreCase = true)) {
            ZenithToastManager.show(context, "Cannot download: No valid stream source available")
            Log.e(TAG, "Rejected startInAppDownload with invalid URL: '${option.downloadUrl}'")
            return
        }

        // Check if Android 11+ All Files Access is needed for Zenith Movie/Downloads
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                ZenithToastManager.show(context, "Please allow 'All files access' to save movies in Zenith Movie/Downloads", isLong = true)
                return
            } catch (_: Exception) {
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    return
                } catch (_: Exception) {}
            }
        }

        try {
            val resolvedType = option.mediaType.ifBlank {
                DownloadMetadataManager.inferMediaType(movieTitle)
            }
            HlsDownloadService.startDownload(
                context = context,
                movieTitle = movieTitle,
                qualityLabel = option.label,
                downloadUrl = option.downloadUrl,
                headers = option.headers,
                estimatedSizeBytes = option.estimatedSizeBytes,
                audioInfo = option.audioInfo,
                audioTrackUri = option.audioTrackUri,
                subtitleUrl = option.subtitleUrl,
                subtitleLabel = option.subtitleLabel,
                mediaType = resolvedType,
                fallbackUrls = option.fallbackUrls
            )
            Log.i(TAG, "Dispatched in-app full movie download for $movieTitle (${option.label}) [${option.audioInfo}]")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start in-app download: ${e.message}", e)
            ZenithToastManager.show(context, "Download error: ${e.localizedMessage}")
        }
    }

    /**
     * Legacy alias: redirects to [startInAppDownload] to ensure real full movie downloads.
     */
    fun startSystemDownload(context: Context, movieTitle: String, option: DownloadQualityOption) {
        startInAppDownload(context, movieTitle, option)
    }

    /**
     * Resolves an intermediate landing page URL to the underlying direct video stream URL
     * so that external downloaders (1DM / ADM) download the full high-speed video file.
     */
    suspend fun resolveDirectMediaUrl(rawUrl: String, title: String, quality: String, audioInfo: String): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (!com.oam.zenithmovies.data.provider.VegaMoviesProvider.isResolvableIntermediateUrl(rawUrl)) {
            return@withContext rawUrl
        }

        try {
            val candidate = com.oam.zenithmovies.data.provider.VegaMoviesProvider.VegaReleaseCandidate(
                fullTitle = title,
                downloadUrl = rawUrl,
                qualityBadge = quality,
                audioInfo = audioInfo,
                sizeFormatted = ""
            )
            val resolved = com.oam.zenithmovies.data.provider.VegaMoviesProvider.resolveReleaseToStreams(
                candidate = candidate,
                isTv = false,
                targetEpisode = 1
            )
            resolved.firstOrNull { it.isDirectFile || it.url.startsWith("http") }?.url ?: rawUrl
        } catch (_: Exception) {
            rawUrl
        }
    }

    /**
     * Dispatches an ACTION_VIEW intent with HTTP headers bundle to let external downloaders
     * (such as 1DM, ADM, IDM, or Chrome/Brave) download the stream with multi-threaded segment stitching.
     */
    fun openInExternalDownloader(context: Context, movieTitle: String, option: DownloadQualityOption, directUrl: String? = null) {
        try {
            val targetUrl = directUrl ?: option.downloadUrl
            val uri = Uri.parse(targetUrl)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

                // Forward headers bundle recognized by 1DM, ADM, and advanced downloaders
                val headersBundle = Bundle()
                option.headers.forEach { (key, value) ->
                    headersBundle.putString(key, value)
                }
                putExtra("android.media.intent.extra.HTTP_HEADERS", headersBundle)
                putExtra("headers", headersBundle)
                putExtra("title", "$movieTitle (${option.label})")
            }

            val chooser = Intent.createChooser(intent, "Download with External App (1DM / ADM / Browser)")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (e: Exception) {
            Log.w(TAG, "Could not open external downloader chooser: ${e.message}")
            ZenithToastManager.show(context, "No external downloader app found. Starting in-app download instead.")
            startInAppDownload(context, movieTitle, option)
        }
    }

    /**
     * Copies the direct stream URL to system clipboard.
     */
    fun copyDownloadLink(context: Context, option: DownloadQualityOption, directUrl: String? = null) {
        val targetUrl = directUrl ?: option.downloadUrl
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Download Link", targetUrl)
        clipboard.setPrimaryClip(clip)
        ZenithToastManager.show(context, "Direct download link copied to clipboard!")
    }
}
