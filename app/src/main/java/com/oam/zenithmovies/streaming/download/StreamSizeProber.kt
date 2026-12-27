package com.oam.zenithmovies.streaming.download

import android.util.Log
import com.oam.zenithmovies.core.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

data class ProbedSizeResult(
    val bytes: Long,
    val isExact: Boolean,
    val httpStatus: Int = 0,
    val isReachableMedia: Boolean = true
)

data class ProbedHlsVariant(
    val label: String,
    val resolution: String,
    val height: Int,
    val bandwidth: Long,
    val uri: String,
    val audioGroupId: String?,
    val estimatedBytes: Long,
    val isProbedExact: Boolean
)

data class ProbedHlsAudioTrack(
    val label: String,
    val language: String,
    val groupId: String,
    val uri: String,
    val isDefault: Boolean,
    val estimatedBytes: Long,
    val isProbedExact: Boolean
)

data class ProbedHlsMasterResult(
    val variants: List<ProbedHlsVariant>,
    val audioTracks: List<ProbedHlsAudioTrack>,
    val masterUrl: String
)

/**
 * Pre-download HTTP size prober for progressive and HLS streams:
 * - Progressive streams (`.mp4`, `.mkv`, `.webm`): issues `HEAD` then `Range: bytes=0-0`
 *   to extract true `Content-Length` / `Content-Range` size before downloading.
 * - HLS `.m3u8` master playlists: extracts all video variants and demuxed
 *   `#EXT-X-MEDIA:TYPE=AUDIO` tracks, parses media playlists, samples up to 2 media
 *   segments via `HEAD`/`Range`, and scales to full track byte sizes.
 */
object StreamSizeProber {

    private const val TAG = "StreamSizeProber"

    @Volatile
    internal var probeClientOverrideForTest: OkHttpClient? = null

    private val probeClient: OkHttpClient by lazy {
        NetworkClient.defaultOkHttpClient.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private fun activeClient(): OkHttpClient = probeClientOverrideForTest ?: probeClient

    suspend fun probeProgressiveSize(
        url: String,
        headers: Map<String, String> = emptyMap(),
        cookie: String? = null
    ): ProbedSizeResult = withContext(Dispatchers.IO) {
        if (!url.startsWith("http", ignoreCase = true)) return@withContext ProbedSizeResult(0L, false)

        val effectiveHeaders = buildHeaders(headers, cookie)

        // 1. Try fast HEAD
        val headResult = runCatching {
            val req = Request.Builder().url(url).head().apply {
                effectiveHeaders.forEach { (k, v) -> header(k, v) }
            }.build()
            activeClient().newCall(req).execute().use { resp ->
                val ct = (resp.header("Content-Type") ?: resp.body?.contentType()?.toString()).orEmpty().lowercase(Locale.ROOT)
                val isNonMedia = ct.contains("text/html") || ct.contains("application/json")
                val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                Triple(resp.code, isNonMedia, if (resp.isSuccessful && !isNonMedia) len else -1L)
            }
        }.getOrNull()

        if (headResult != null && headResult.third > 0L) {
            return@withContext ProbedSizeResult(
                bytes = headResult.third,
                isExact = true,
                httpStatus = headResult.first,
                isReachableMedia = true
            )
        }

        // 2. Fallback to bounded 1-byte Range GET -> Content-Range total & live health check
        val rangeResult = runCatching {
            val req = Request.Builder().url(url).get()
                .header("Range", "bytes=0-0")
                .header("Accept-Encoding", "identity")
                .apply {
                    effectiveHeaders.forEach { (k, v) ->
                        if (!k.equals("range", ignoreCase = true)) header(k, v)
                    }
                }.build()
            activeClient().newCall(req).execute().use { resp ->
                val ct = (resp.header("Content-Type") ?: resp.body?.contentType()?.toString()).orEmpty().lowercase(Locale.ROOT)
                val isNonMedia = ct.contains("text/html") || ct.contains("application/json")
                val code = resp.code
                val deadStatus = code in listOf(403, 404, 410, 429) || code >= 500
                if (deadStatus || isNonMedia) {
                    ProbedSizeResult(0L, isExact = false, httpStatus = code, isReachableMedia = false)
                } else if (code == 206) {
                    val total = parseContentRangeTotal(resp.header("Content-Range"))
                    ProbedSizeResult(total.coerceAtLeast(0L), isExact = total > 0L, httpStatus = code, isReachableMedia = true)
                } else if (resp.isSuccessful) {
                    val total = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    ProbedSizeResult(total.coerceAtLeast(0L), isExact = total > 0L, httpStatus = code, isReachableMedia = true)
                } else {
                    ProbedSizeResult(0L, isExact = false, httpStatus = code, isReachableMedia = true)
                }
            }
        }.getOrNull()

        rangeResult ?: ProbedSizeResult(0L, isExact = false, httpStatus = headResult?.first ?: 0, isReachableMedia = true)
    }

    suspend fun probeHlsMaster(
        manifestUrl: String,
        headers: Map<String, String> = emptyMap(),
        cookie: String? = null,
        fallbackDurationMs: Long = 0L
    ): ProbedHlsMasterResult? = withContext(Dispatchers.IO) {
        if (!manifestUrl.startsWith("http", ignoreCase = true)) return@withContext null
        val effectiveHeaders = buildHeaders(headers, cookie)

        val masterBody = fetchText(manifestUrl, effectiveHeaders) ?: return@withContext null
        if (!masterBody.contains("#EXTM3U", ignoreCase = true)) return@withContext null

        val durationFallbackSec = (fallbackDurationMs / 1000.0).coerceAtLeast(0.0)

        if (!HlsPlaylistParser.isMasterPlaylist(masterBody)) {
            val media = HlsPlaylistParser.parseMediaPlaylist(masterBody, manifestUrl)
            val totalSec = media.segments.sumOf { it.durationSec }.takeIf { it > 0.0 } ?: durationFallbackSec
            val sampledBytes = estimateMediaPlaylistBytes(
                segments = media.segments,
                bandwidthBps = 2_400_000L,
                totalDurationSec = totalSec,
                headers = effectiveHeaders
            )
            return@withContext ProbedHlsMasterResult(
                variants = listOf(
                    ProbedHlsVariant(
                        label = "Auto HD",
                        resolution = "Adaptive HLS",
                        height = 1080,
                        bandwidth = 2_400_000L,
                        uri = manifestUrl,
                        audioGroupId = null,
                        estimatedBytes = sampledBytes.bytes,
                        isProbedExact = sampledBytes.isExact
                    )
                ),
                audioTracks = emptyList(),
                masterUrl = manifestUrl
            )
        }

        val masterData = HlsPlaylistParser.parseMasterPlaylistData(masterBody, manifestUrl)

        val variants = coroutineScope {
            masterData.variants.sortedByDescending { it.height * 1_000_000L + it.bandwidth }
                .take(5)
                .map { variant ->
                    async {
                        val playlistText = fetchText(variant.uri, effectiveHeaders)
                        val media = playlistText?.let { HlsPlaylistParser.parseMediaPlaylist(it, variant.uri) }
                        val totalSec = media?.segments?.sumOf { it.durationSec }?.takeIf { it > 0.0 }
                            ?: durationFallbackSec
                        val est = if (media != null && media.segments.isNotEmpty()) {
                            estimateMediaPlaylistBytes(
                                segments = media.segments,
                                bandwidthBps = variant.bandwidth,
                                totalDurationSec = totalSec,
                                headers = effectiveHeaders
                            )
                        } else {
                            ProbedSizeResult(
                                bytes = estimateFromBandwidth(variant.bandwidth, totalSec),
                                isExact = false
                            )
                        }
                        val label = when {
                            variant.height >= 2160 -> "4K"
                            variant.height > 0 -> "${variant.height}p"
                            variant.bandwidth >= 3_000_000L -> "1080p"
                            variant.bandwidth >= 1_200_000L -> "720p"
                            else -> "480p"
                        }
                        val res = variant.resolution ?: if (variant.height > 0) "${(variant.height * 16) / 9}x${variant.height}" else label
                        ProbedHlsVariant(
                            label = label,
                            resolution = res,
                            height = variant.height,
                            bandwidth = variant.bandwidth,
                            uri = variant.uri,
                            audioGroupId = variant.audioGroupId,
                            estimatedBytes = est.bytes,
                            isProbedExact = est.isExact
                        )
                    }
                }.awaitAll()
                .distinctBy { it.label }
        }

        val audioTracks = coroutineScope {
            masterData.audioTracks.distinctBy { it.uri }
                .take(8)
                .map { audio ->
                    async {
                        val playlistText = fetchText(audio.uri, effectiveHeaders)
                        val media = playlistText?.let { HlsPlaylistParser.parseMediaPlaylist(it, audio.uri) }
                        val totalSec = media?.segments?.sumOf { it.durationSec }?.takeIf { it > 0.0 }
                            ?: durationFallbackSec
                        val est = if (media != null && media.segments.isNotEmpty()) {
                            estimateMediaPlaylistBytes(
                                segments = media.segments,
                                bandwidthBps = 128_000L,
                                totalDurationSec = totalSec,
                                headers = effectiveHeaders
                            )
                        } else {
                            ProbedSizeResult(estimateFromBandwidth(128_000L, totalSec), false)
                        }
                        ProbedHlsAudioTrack(
                            label = audio.name.ifBlank { audio.language.ifBlank { "Audio Track" } },
                            language = audio.language,
                            groupId = audio.groupId,
                            uri = audio.uri,
                            isDefault = audio.isDefault,
                            estimatedBytes = est.bytes,
                            isProbedExact = est.isExact
                        )
                    }
                }.awaitAll()
        }

        ProbedHlsMasterResult(
            variants = variants,
            audioTracks = audioTracks,
            masterUrl = manifestUrl
        )
    }

    private suspend fun estimateMediaPlaylistBytes(
        segments: List<HlsPlaylistParser.Segment>,
        bandwidthBps: Long,
        totalDurationSec: Double,
        headers: Map<String, String>
    ): ProbedSizeResult {
        if (segments.isEmpty()) {
            return ProbedSizeResult(estimateFromBandwidth(bandwidthBps, totalDurationSec), false)
        }
        val sampleIndices = selectSampleIndices(segments.size)
        val sampleSizes = mutableListOf<Long>()
        for (idx in sampleIndices) {
            val probed = probeProgressiveSize(segments[idx].uri, headers, null)
            if (probed.bytes > 0L) {
                sampleSizes.add(probed.bytes)
            }
        }
        val estimated = estimateFromSegmentSamples(
            sampleSizes = sampleSizes,
            totalSegments = segments.size,
            bandwidthBps = bandwidthBps,
            totalDurationSec = totalDurationSec
        )
        return ProbedSizeResult(
            bytes = estimated,
            isExact = sampleSizes.isNotEmpty()
        )
    }

    internal fun selectSampleIndices(totalSegments: Int): List<Int> {
        if (totalSegments <= 0) return emptyList()
        if (totalSegments == 1) return listOf(0)
        return listOf(0, totalSegments / 2).distinct()
    }

    internal fun estimateFromSegmentSamples(
        sampleSizes: List<Long>,
        totalSegments: Int,
        bandwidthBps: Long,
        totalDurationSec: Double
    ): Long {
        val valid = sampleSizes.filter { it > 0L }
        if (valid.isNotEmpty() && totalSegments > 0) {
            val avgSegmentBytes = valid.average()
            return (avgSegmentBytes * totalSegments).roundToLong().coerceAtLeast(0L)
        }
        return estimateFromBandwidth(bandwidthBps, totalDurationSec)
    }

    internal fun estimateFromBandwidth(bandwidthBps: Long, totalDurationSec: Double): Long {
        if (bandwidthBps <= 0L || totalDurationSec <= 0.0) return 0L
        return ((bandwidthBps / 8.0) * totalDurationSec).roundToLong().coerceAtLeast(0L)
    }

    internal fun parseContentRangeTotal(headerValue: String?): Long {
        if (headerValue.isNullOrBlank()) return -1L
        return Regex("""/(\d+)\s*$""")
            .find(headerValue.trim())
            ?.groupValues
            ?.getOrNull(1)
            ?.toLongOrNull() ?: -1L
    }

    private fun buildHeaders(headers: Map<String, String>, cookie: String?): Map<String, String> {
        return LinkedHashMap<String, String>(headers).apply {
            if (!cookie.isNullOrBlank() && keys.none { it.equals("cookie", ignoreCase = true) }) {
                put("Cookie", cookie)
            }
        }
    }

    private fun fetchText(url: String, headers: Map<String, String>): String? {
        return runCatching {
            val req = Request.Builder().url(url).apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.build()
            probeClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.onFailure { e ->
            Log.d(TAG, "Manifest fetch failed for $url: ${e.message}")
        }.getOrNull()
    }
}
