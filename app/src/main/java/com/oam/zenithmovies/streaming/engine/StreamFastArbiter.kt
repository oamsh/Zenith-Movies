package com.oam.zenithmovies.streaming.engine

import android.util.Log
import androidx.media3.common.MimeTypes
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.core.network.RemoteSourceFailures
import com.oam.zenithmovies.core.network.UserAgent
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * High-performance Parallel Stream Health Prober & Fast Arbiter.
 *
 * Solves long sequential player timeouts by:
 * 1. Probing candidate multi-audio and regional streams in parallel (HEAD/Range GET in < 2.5s).
 * 2. Pre-identifying working multi-audio sources and filtering out broken endpoints (403, 404, HTML error pages).
 * 3. Correcting mismatched container/playlist mime types (e.g. HLS masquerading as Progressive).
 * 4. Picking the fastest responding verified stream for zero-stall instant playback start.
 */
object StreamFastArbiter {

    private const val TAG = "StreamFastArbiter"

    private val probeClient: OkHttpClient by lazy {
        NetworkClient.defaultOkHttpClient.newBuilder()
            .connectTimeout(3000, TimeUnit.MILLISECONDS)
            .readTimeout(4000, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val ipv4ProbeClient: OkHttpClient by lazy {
        probeClient.newBuilder()
            .dns(NetworkClient.ipv4PreferringDns)
            .cookieJar(okhttp3.CookieJar.NO_COOKIES)
            .build()
    }

    private fun selectEffectiveProbeClient(stream: StreamItem, requestedClient: OkHttpClient): OkHttpClient {
        if (requestedClient !== probeClient) return requestedClient
        val cookieText = listOfNotNull(
            stream.cookie,
            stream.headers.entries.firstOrNull { it.key.equals("Cookie", ignoreCase = true) }?.value
        ).joinToString("; ")
        return if (cookieText.contains("t_hash_t=") || cookieText.contains("hd=on")) {
            ipv4ProbeClient
        } else {
            requestedClient
        }
    }

    internal fun isUnplayableHlsSample(sampleText: String): Boolean {
        if (sampleText.contains("220884") || sampleText.contains("Only Valid Users Allowed", ignoreCase = true)) {
            return true
        }
        val hasAudioGroup = sampleText.contains("#EXTM3U") &&
            sampleText.contains("#EXT-X-MEDIA:TYPE=AUDIO", ignoreCase = true)
        val hasVideoOrSegments = sampleText.contains("#EXT-X-STREAM-INF", ignoreCase = true) ||
            sampleText.contains("#EXTINF:", ignoreCase = true)
        return hasAudioGroup && !hasVideoOrSegments
    }

    data class ProbeResult(
        val stream: StreamItem,
        val isHealthy: Boolean,
        val latencyMs: Long,
        val contentType: String? = null,
        val failureReason: String? = null,
        val throughputBps: Long = 0L,
        val supportsByteRange: Boolean = true
    )

    // Cache probe results for 3 minutes (URL -> ProbeResult + timestamp)
    private val healthCache = ConcurrentHashMap<String, Pair<ProbeResult, Long>>()
    private const val CACHE_TTL_MS = 3 * 60 * 1000L

    fun clearCache() {
        healthCache.clear()
    }

    internal fun buildProbeRequest(stream: StreamItem, rangeHeader: String?): Request {
        val reqBuilder = Request.Builder()
            .url(stream.url)
            .header("User-Agent", stream.headers["User-Agent"] ?: UserAgent.MODERN_MOBILE_CHROME)
            .apply {
                if (rangeHeader != null) {
                    header("Range", rangeHeader)
                }
                stream.cookie?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
            }

        stream.headers.forEach { (k, v) ->
            if (!k.equals("User-Agent", ignoreCase = true) && !k.equals("Range", ignoreCase = true)) {
                reqBuilder.header(k, v)
            }
        }

        val targetHost = runCatching { java.net.URI(stream.url).host?.lowercase() }.getOrNull().orEmpty()
        val streamReferer = stream.headers.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value.orEmpty()
        val isMobileDirectCdn = stream.stripDefaultReferer ||
            targetHost.startsWith("bcdn") ||
            (streamReferer.isBlank() &&
                stream.headers["User-Agent"]?.startsWith("ExoPlayerLib", ignoreCase = true) == true)
        val isMovieBoxInfra = !isMobileDirectCdn && (
            stream.providerId == "moviebox_web" ||
                (stream.providerId != "freekz" && (
                    targetHost.contains("hakunaymatata") ||
                        targetHost.contains("moviebox") ||
                        streamReferer.contains("moviebox")
                    ))
            )

        if (isMovieBoxInfra) {
            val mbOrigin = com.oam.zenithmovies.data.provider.ProviderCloudSupport
                .getDynamicUrl("moviebox", "https://officialmoviebox.com")
                .trimEnd('/')
            reqBuilder.header("Referer", "$mbOrigin/")
            reqBuilder.header("Origin", mbOrigin)
        }
        return reqBuilder.build()
    }

    /**
     * Probes an individual stream candidate via lightweight HTTP Range GET.
     */
    suspend fun probeStream(
        stream: StreamItem,
        client: OkHttpClient = probeClient
    ): ProbeResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (RemoteSourceFailures.isHostUnreachable(stream.url, now)) {
            return@withContext ProbeResult(stream, false, 0L, null, "Host in unreachable cooldown")
        }
        val cached = healthCache[stream.url]
        if (cached != null && (now - cached.second) < CACHE_TTL_MS) {
            return@withContext cached.first
        }

        val startTime = System.currentTimeMillis()
        try {
            val initialRange = if (stream.mediaType == StreamMediaType.PROGRESSIVE) "bytes=0-65535" else null
            val targetHost = runCatching { java.net.URI(stream.url).host?.lowercase() }.getOrNull().orEmpty()
            val isWorkersDev = targetHost == "workers.dev" || targetHost.endsWith(".workers.dev")
            val effectiveClient = selectEffectiveProbeClient(stream, client)

            effectiveClient.newCall(buildProbeRequest(stream, initialRange)).execute().use { response ->
                val headerElapsed = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                val code = response.code
                val contentType = response.header("Content-Type")?.lowercase().orEmpty()

                if (code !in 200..299 && code != 302 && code != 301) {
                    val res = ProbeResult(stream, false, headerElapsed, contentType, "HTTP $code")
                    healthCache[stream.url] = res to now
                    return@withContext res
                }

                // Check if server returned HTML error/captcha instead of media
                if (contentType.contains("text/html") && !stream.url.contains(".m3u8", ignoreCase = true)) {
                    val res = ProbeResult(stream, false, headerElapsed, contentType, "HTML error/block page")
                    healthCache[stream.url] = res to now
                    return@withContext res
                }

                val supportsRange = if (stream.mediaType == StreamMediaType.PROGRESSIVE) {
                    code == 206 || response.header("Accept-Ranges").orEmpty().contains("bytes", ignoreCase = true)
                } else {
                    true
                }

                // Sample up to 64 KB to distinguish fast CDNs (~2 MB/s) from throttled edges (< 400 KB/s)
                var sampledBytes = 0L
                val sampleStreamBuffer = java.io.ByteArrayOutputStream()
                val sampleStart = System.currentTimeMillis()
                runCatching {
                    response.body?.byteStream()?.use { input ->
                        val buf = ByteArray(8192)
                        while (sampledBytes < 65_536L) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            val toRecord = minOf(read, (65_536L - sampledBytes).toInt())
                            sampleStreamBuffer.write(buf, 0, toRecord)
                            sampledBytes += read
                        }
                    }
                }
                val isHls = contentType.contains("application/vnd.apple.mpegurl") ||
                    contentType.contains("application/x-mpegurl") ||
                    stream.url.contains(".m3u8", ignoreCase = true) ||
                    stream.url.contains("getm3u8", ignoreCase = true)
                val totalElapsed = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                if (isHls && sampledBytes > 0L) {
                    val sampleText = sampleStreamBuffer.toString(Charsets.UTF_8.name())
                    if (isUnplayableHlsSample(sampleText)) {
                        val res = ProbeResult(stream, false, totalElapsed, contentType, "Audio-only or token-rejected HLS manifest")
                        healthCache[stream.url] = res to now
                        return@withContext res
                    }
                }
                val transferElapsed = (System.currentTimeMillis() - sampleStart).coerceAtLeast(1L)
                val throughputBps = if (sampledBytes > 0L) (sampledBytes * 1000L) / transferElapsed else 0L

                // Verify a second byte range on workers.dev Drive proxies so a single lucky token
                // does not mask quota-exhausted tokens returning HTTP 403 on subsequent chunks.
                if (isWorkersDev && stream.mediaType == StreamMediaType.PROGRESSIVE) {
                    val secondCode = effectiveClient.newCall(buildProbeRequest(stream, "bytes=65536-131071")).execute().use { secondResp ->
                        val cType = secondResp.header("Content-Type")?.lowercase().orEmpty()
                        if (cType.contains("text/html") && secondResp.code !in 200..299) {
                            secondResp.code
                        } else if (cType.contains("text/html") || cType.contains("application/json")) {
                            403
                        } else {
                            secondResp.code
                        }
                    }
                    if (secondCode !in 200..299 && secondCode != 302 && secondCode != 301) {
                        val res = ProbeResult(stream, false, totalElapsed, contentType, "HTTP $secondCode (CF Worker quota)")
                        healthCache[stream.url] = res to now
                        return@withContext res
                    }
                }

                // Auto-detect HLS stream misclassified as Progressive
                var updatedStream = stream

                if (isHls && stream.mediaType != StreamMediaType.HLS) {
                    updatedStream = stream.copy(
                        mediaType = StreamMediaType.HLS,
                        mimeType = MimeTypes.APPLICATION_M3U8,
                        isDirectFile = false
                    )
                }

                val res = ProbeResult(
                    stream = updatedStream,
                    isHealthy = true,
                    latencyMs = totalElapsed,
                    contentType = contentType,
                    throughputBps = throughputBps,
                    supportsByteRange = supportsRange
                )
                healthCache[stream.url] = res to now
                return@withContext res
            }
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - startTime
            if (RemoteSourceFailures.isConnectFailure(e)) {
                runCatching {
                    java.net.URI(stream.url).host?.let {
                        com.oam.zenithmovies.core.network.AntiCensorshipDns.invalidateHost(it)
                    }
                }
                RemoteSourceFailures.recordHostUnreachable(stream.url, now)
            }
            val res = ProbeResult(stream, false, elapsed, null, e.message ?: "Connection error")
            healthCache[stream.url] = res to now
            return@withContext res
        }
    }

    /**
     * Probes candidate streams in parallel and returns all probe results.
     */
    suspend fun probeStreamsParallel(
        streams: List<StreamItem>,
        client: OkHttpClient = probeClient
    ): List<ProbeResult> = withContext(Dispatchers.IO) {
        if (streams.isEmpty()) return@withContext emptyList()
        supervisorScope {
            streams.map { item ->
                async { probeStream(item, client) }
            }.awaitAll()
        }
    }

    /**
     * Evaluates candidates in parallel and immediately returns the fastest verified stream
     * matching the preferred audio language (e.g. "Hindi-English" / "Hindi").
     */
    suspend fun findFastestHealthyStream(
        candidates: List<StreamItem>,
        preferredAudio: String? = null,
        failedUrls: Set<String> = emptySet(),
        client: OkHttpClient = probeClient
    ): StreamItem? = withContext(Dispatchers.IO) {
        val eligibleAll = candidates.filter { it.url !in failedUrls }
        if (eligibleAll.isEmpty()) return@withContext null
        val reachable = eligibleAll.filterNot { RemoteSourceFailures.isHostUnreachable(it.url) }
        val eligible = if (reachable.isNotEmpty()) reachable else eligibleAll

        val wantsHindi = preferredAudio?.contains("Hindi", ignoreCase = true) == true

        // Partition by audio match
        val audioMatching = if (wantsHindi) {
            eligible.filter { it.audioInfo.contains("Hindi", ignoreCase = true) }
        } else if (!preferredAudio.isNullOrBlank()) {
            eligible.filter { it.audioInfo.contains(preferredAudio, ignoreCase = true) }
        } else {
            eligible
        }

        // Target up to 8 top candidates for parallel probing
        val probeBatch = (if (audioMatching.isNotEmpty()) audioMatching else eligible).take(8)

        Log.i(TAG, "Probing ${probeBatch.size} candidates in parallel (Target Audio: $preferredAudio)...")
        val results = probeStreamsParallel(probeBatch, client)

        val healthy = results.filter { it.isHealthy }
        Log.i(TAG, "Probe results: ${healthy.size}/${probeBatch.size} streams healthy")

        if (healthy.isNotEmpty()) {
            val banditPicker = runCatching {
                com.oam.zenithmovies.ai.StreamBanditPicker.getInstance(com.oam.zenithmovies.ZenithApp.instance)
            }.getOrNull()
            // Rank healthy streams: Google CDN / FastDL top bonus, 1080p mobile standard, lowest latency + learned RL reward
            val best = healthy.sortedWith(
                compareByDescending<ProbeResult> { r ->
                    var score = 0
                    if (r.stream.providerId == "vegamovies" || r.stream.providerId == "moviesdrive") score += 1000
                    if (r.stream.providerId == "moviebox_web") score += 900
                    if (wantsHindi && (r.stream.audioInfo.contains("Hindi", ignoreCase = true) || r.stream.isMultiAudio)) score += 500
                    if (r.stream.serverName.equals("CF Storage", ignoreCase = true) || r.stream.serverName.contains("CF Storage", ignoreCase = true)) score += 500
                    if (r.stream.serverName.equals("Pixeldrain", ignoreCase = true) || r.stream.serverName.equals("Buzzheavier", ignoreCase = true)) score += 430
                    if (r.stream.serverName.equals("CF Mirror", ignoreCase = true)) score += 360
                    if (r.stream.serverName.equals("Gofile", ignoreCase = true)) score += 310
                    if (r.stream.serverName.equals("filepress", ignoreCase = true) || r.stream.serverName.contains("filepress", ignoreCase = true)) score += 380
                    if (r.stream.serverName.equals("Transfer.it", ignoreCase = true)) score += 350
                    if (r.stream.serverName.equals("ResumeCloud", ignoreCase = true) || r.stream.serverName.equals("ResumeBot", ignoreCase = true) || r.stream.serverName.equals("HubCdn", ignoreCase = true)) score += 320
                    if (r.stream.serverName.contains("FastDL", ignoreCase = true) || r.stream.serverName.equals("Instant Download", ignoreCase = true)) score += 300
                    if (r.stream.serverName.equals("CF Worker", ignoreCase = true) || r.stream.serverName.contains("CF Worker", ignoreCase = true)) score += 200
                    if (r.stream.serverName.contains("GDrive", ignoreCase = true) || r.stream.url.contains("googleusercontent.com", ignoreCase = true)) score -= 200

                    if (banditPicker != null) {
                        score += banditPicker.getArbiterBonusPoints(r.stream)
                    }

                    if (r.supportsByteRange) {
                        score += 250
                    } else {
                        score -= 400
                    }
                    if (r.throughputBps > 0L) {
                        score += (r.throughputBps / 50_000L).toInt().coerceIn(0, 350)
                    }

                    // Penalize Dolby Vision / HEVC 10-bit which cause decoder failure on devices without DV Profile 8
                    if (r.stream.title.contains("Dolby Vision", ignoreCase = true) || r.stream.title.contains(" DV ", ignoreCase = true)) {
                        score -= 200
                    }
                    if (r.stream.title.contains("10Bit", ignoreCase = true) || r.stream.title.contains("HEVC", ignoreCase = true)) {
                        score -= 50
                    }

                    when (r.stream.qualityBadge) {
                        "1080p" -> score += 100
                        "720p" -> score += 80
                        "4K", "2160p" -> score += 50
                        else -> score += 40
                    }
                    score
                }.thenByDescending { it.throughputBps }.thenBy { it.latencyMs }
            ).first().stream

            Log.i(TAG, "Selected fastest healthy stream [${best.serverName}]: ${best.url}")
            return@withContext best
        }

        // If all probed streams in batch failed, fall back to first unfailed stream
        return@withContext eligible.firstOrNull()
    }

    /**
     * Silently warms connection pools and [healthCache] for the top [maxProbes] candidate streams
     * while the user is browsing a Details screen, making tapping Play near-instant.
     */
    suspend fun preWarmCandidates(
        candidates: List<StreamItem>,
        preferredAudio: String? = null,
        maxProbes: Int = 4,
        client: OkHttpClient = probeClient
    ) = withContext(Dispatchers.IO) {
        if (candidates.isEmpty()) return@withContext
        val now = System.currentTimeMillis()
        val eligible = candidates.filter {
            it.url.startsWith("http", ignoreCase = true) && !RemoteSourceFailures.isHostUnreachable(it.url, now)
        }
        if (eligible.isEmpty()) return@withContext

        val wantsHindi = preferredAudio?.contains("Hindi", ignoreCase = true) == true
        val prioritized = if (wantsHindi) {
            eligible.filter { it.audioInfo.contains("Hindi", ignoreCase = true) }.ifEmpty { eligible }
        } else {
            eligible
        }

        val toWarm = prioritized
            .filter { item ->
                val cached = healthCache[item.url]
                cached == null || (now - cached.second) >= CACHE_TTL_MS
            }
            .take(maxProbes.coerceIn(1, 6))

        if (toWarm.isEmpty()) return@withContext
        Log.d(TAG, "Silent pre-warm probing ${toWarm.size} stream(s) on details screen...")
        probeStreamsParallel(toWarm, client)
    }
}
