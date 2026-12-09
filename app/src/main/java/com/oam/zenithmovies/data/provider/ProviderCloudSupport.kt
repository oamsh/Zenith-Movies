package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonParser
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.player.AudioLanguageDetector
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Shared dynamic URL registry lookup, quality/audio tagging, and cloud-locker resolution adapter
 * used by [HdHub4uProvider] and [MoviesModProvider] without altering [VegaMoviesProvider].
 */
internal object ProviderCloudSupport {

    private const val TAG = "ProviderCloudSupport"
    private const val URLS_ENDPOINT =
        "https://raw.githubusercontent.com/Zenda-Cross/vega-providers/refs/heads/main/urls.json"
    private const val URL_CACHE_TTL_MS = 60L * 60L * 1000L

    internal const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val registryCache = ConcurrentHashMap<String, String>()
    @Volatile
    private var registryExpiresAtMs: Long = 0L

    @Volatile
    internal var cloudResolverOverrideForTest:
        (suspend (candidate: VegaMoviesProvider.VegaReleaseCandidate, isTv: Boolean, episode: Int) -> List<StreamItem>)? = null

    val sharedProviderClient: OkHttpClient by lazy {
        NetworkClient.buildBaseClient()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    internal fun resetForTest() {
        cloudResolverOverrideForTest = null
        registryCache.clear()
        registryExpiresAtMs = 0L
    }

    fun getDynamicUrl(
        key: String,
        defaultUrl: String,
        client: OkHttpClient = sharedProviderClient
    ): String {
        val now = System.currentTimeMillis()
        if (now < registryExpiresAtMs) {
            registryCache[key]?.let { return it }
        }
        try {
            val req = Request.Builder()
                .url(URLS_ENDPOINT)
                .header("User-Agent", DESKTOP_USER_AGENT)
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    val root = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull()
                    if (root != null) {
                        var populated = false
                        for ((entryKey, value) in root.entrySet()) {
                            val url = value?.takeIf { it.isJsonObject }?.asJsonObject
                                ?.get("url")?.takeIf { it.isJsonPrimitive }?.asString
                                ?.trim()?.trimEnd('/')
                                ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                            if (!url.isNullOrBlank()) {
                                registryCache[entryKey] = url
                                populated = true
                            }
                        }
                        if (populated) {
                            registryExpiresAtMs = now + URL_CACHE_TTL_MS
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Dynamic provider registry fetch notice for '$key': ${e.message}")
        }
        return registryCache[key] ?: defaultUrl
    }

    fun isCloudflareChallenge(html: String?): Boolean {
        if (html.isNullOrBlank()) return false
        return Regex(
            """<title>\s*(?:Just a moment|Attention Required)[^<]*</title>|id=["']challenge-form["']|id=["']cf-challenge-running["']""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(html)
    }

    fun normalizeQualityBadge(text: String): String {
        val lower = text.lowercase()
        return when {
            lower.contains("2160p") || lower.contains("4k") -> "4K"
            lower.contains("1080p") -> "1080p"
            lower.contains("720p") -> "720p"
            lower.contains("480p") -> "480p"
            lower.contains("360p") -> "360p"
            else -> "HD"
        }
    }

    fun qualityRank(badgeOrText: String): Int = when (normalizeQualityBadge(badgeOrText)) {
        "4K" -> 4
        "1080p" -> 3
        "720p" -> 2
        "480p" -> 1
        else -> 0
    }

    fun inferAudioSummary(text: String): String {
        val detected = AudioLanguageDetector.detectLanguagesFromText(text)
        return AudioLanguageDetector.buildAudioBadge(detected, text)
    }

    fun buildDirectStream(
        url: String,
        serverName: String,
        title: String,
        qualityBadge: String,
        providerId: String,
        providerName: String,
        headers: Map<String, String> = emptyMap(),
        mimeTypeOverride: String? = null
    ): StreamItem {
        val detected = AudioLanguageDetector.detectLanguagesFromText(title)
        val isMulti = detected.size > 1 ||
            title.contains("Dual", true) ||
            title.contains("Multi", true)
        val audioBadge = AudioLanguageDetector.buildAudioBadge(detected, "")
        val lowerUrl = url.lowercase()
        val (mediaType, mimeType) = when {
            mimeTypeOverride != null -> {
                val mt = when (mimeTypeOverride) {
                    MimeTypes.APPLICATION_M3U8 -> StreamMediaType.HLS
                    MimeTypes.APPLICATION_MPD -> StreamMediaType.DASH
                    else -> StreamMediaType.PROGRESSIVE
                }
                mt to mimeTypeOverride
            }
            lowerUrl.contains(".m3u8") -> StreamMediaType.HLS to MimeTypes.APPLICATION_M3U8
            lowerUrl.contains(".mpd") -> StreamMediaType.DASH to MimeTypes.APPLICATION_MPD
            lowerUrl.contains(".mp4") -> StreamMediaType.PROGRESSIVE to MimeTypes.VIDEO_MP4
            else -> StreamMediaType.PROGRESSIVE to MimeTypes.VIDEO_MATROSKA
        }
        return StreamItem(
            url = url,
            headers = headers,
            mediaType = mediaType,
            mimeType = mimeType,
            title = title,
            providerId = providerId,
            providerName = providerName,
            serverName = serverName,
            qualityBadge = qualityBadge,
            audioInfo = audioBadge,
            audioLanguages = detected,
            isMultiAudio = isMulti,
            isDirectFile = mediaType == StreamMediaType.PROGRESSIVE
        )
    }

    suspend fun resolveCandidateCloudStreams(
        candidate: VegaMoviesProvider.VegaReleaseCandidate,
        isTv: Boolean,
        episode: Int,
        providerId: String,
        providerName: String,
        client: OkHttpClient = sharedProviderClient
    ): List<StreamItem> {
        val override = cloudResolverOverrideForTest
        val raw = if (override != null) {
            override(candidate, isTv, episode)
        } else {
            VegaMoviesProvider.resolveReleaseToStreams(candidate, isTv, episode)
        }
        return sanitizeCloudStreams(
            raw = raw,
            providerId = providerId,
            providerName = providerName,
            verifyPixeldrain = (override == null),
            client = client
        )
    }

    /**
     * Unwraps `hbplay.pages.dev/?u=<base64>` player wrappers into direct media URLs,
     * promotes T3/FSLv2 `r2.cloudflarestorage.com` streams to `CF Storage` (separating
     * the rate-limited `FSL` mirror bucket into `CF Mirror`), drops HTML/archive wrapper
     * links, and filters dead `pixeldrain` 404 placeholders.
     */
    internal fun sanitizeCloudStreams(
        raw: List<StreamItem>,
        providerId: String,
        providerName: String,
        verifyPixeldrain: Boolean = false,
        client: OkHttpClient = sharedProviderClient
    ): List<StreamItem> {
        val cleaned = mutableListOf<StreamItem>()
        val seenUrls = mutableSetOf<String>()

        for (item in raw) {
            var currentUrl = item.url.trim()
            var currentServer = item.serverName

            if (currentUrl.contains("hbplay.pages.dev", ignoreCase = true)) {
                val unwrapped = decodeBase64QueryParam(currentUrl, "u") ?: continue
                currentUrl = unwrapped
                currentServer = classifyR2OrWorkerServer(currentUrl, defaultWorkerName = "CF Worker")
            }

            if (isNonPlayableArchiveOrWrapperUrl(currentUrl)) {
                continue
            }

            if (currentServer.equals("GDrive (download only)", ignoreCase = true)) {
                if (isCloudflareR2Url(currentUrl)) {
                    currentServer = classifyR2OrWorkerServer(currentUrl, defaultWorkerName = "CF Storage")
                } else if (!currentUrl.contains("googleusercontent.com", true)) {
                    continue
                }
            } else if (isCloudflareR2Url(currentUrl) && isThrottledFslR2Url(currentUrl)) {
                currentServer = "CF Mirror"
            }

            if (verifyPixeldrain && currentUrl.contains("pixeldrain.", ignoreCase = true)) {
                if (!isDirectMediaReachable(currentUrl, client)) continue
            }

            if (seenUrls.add(currentUrl)) {
                cleaned.add(
                    item.copy(
                        url = currentUrl,
                        serverName = currentServer,
                        providerId = providerId,
                        providerName = providerName
                    )
                )
            }
        }
        return cleaned.sortedByDescending { streamReliabilityScore(it) }
    }

    internal fun isCloudflareR2Url(url: String): Boolean {
        return url.contains("r2.cloudflarestorage.com", true) || url.contains(".r2.dev", true)
    }

    internal fun isThrottledFslR2Url(url: String): Boolean {
        return url.contains("ea440757db08188919db6927408e5661", true)
    }

    internal fun classifyR2OrWorkerServer(url: String, defaultWorkerName: String): String {
        return when {
            isCloudflareR2Url(url) -> if (isThrottledFslR2Url(url)) "CF Mirror" else "CF Storage"
            else -> defaultWorkerName
        }
    }

    internal fun isNonPlayableArchiveOrWrapperUrl(url: String): Boolean {
        val lower = url.lowercase()
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        return (lower.contains("pixel.") && lower.contains(".workers.dev/?id=")) ||
            pathOnly.endsWith(".zip") ||
            pathOnly.endsWith(".rar") ||
            pathOnly.endsWith(".7z") ||
            pathOnly.endsWith(".tar") ||
            pathOnly.endsWith(".ac3") ||
            pathOnly.endsWith(".dts")
    }

    internal fun isLowReliabilityOrNoRangeStream(serverName: String, url: String): Boolean {
        val server = serverName.trim()
        return server.equals("GDrive (download only)", ignoreCase = true) ||
            server.equals("Instant Download", ignoreCase = true) ||
            server.equals("CF Mirror", ignoreCase = true) ||
            url.contains("googleusercontent.com", ignoreCase = true)
    }

    /**
     * Scores mirror reliability within a quality tier so fast range-capable CDNs
     * (`FSLv2` / `T3` `CF Storage`, `CF Worker`, `Pixeldrain`) consistently outrank
     * throttled R2 mirrors (`CF Mirror`) and non-range `GDrive` URLs.
     */
    internal fun streamReliabilityScore(stream: StreamItem): Int {
        val server = stream.serverName.trim()
        return when {
            server.equals("GDrive (download only)", ignoreCase = true) ||
                server.equals("Instant Download", ignoreCase = true) ||
                stream.url.contains("googleusercontent.com", ignoreCase = true) -> 150
            server.equals("CF Storage", ignoreCase = true) -> {
                if (isThrottledFslR2Url(stream.url)) 620
                else if (stream.url.contains("t3", ignoreCase = true)) 880
                else 950
            }
            server.equals("CF Worker", ignoreCase = true) -> 830
            server.equals("Pixeldrain", ignoreCase = true) -> 790
            server.equals("Gofile", ignoreCase = true) -> 760
            server.equals("CF Mirror", ignoreCase = true) -> 620
            server.equals("HDStream4u HLS", ignoreCase = true) -> 600
            server.equals("filepress", ignoreCase = true) -> 580
            server.equals("FastDl", ignoreCase = true) || server.equals("HubCdn", ignoreCase = true) -> 540
            else -> 400
        }
    }

    internal fun decodeBase64QueryParam(url: String, paramName: String): String? {
        return runCatching {
            val rawQuery = URI(url).rawQuery.orEmpty()
            val encoded = rawQuery.split("&")
                .mapNotNull { part ->
                    val eq = part.indexOf('=')
                    if (eq <= 0) null
                    else part.substring(0, eq) to java.net.URLDecoder.decode(part.substring(eq + 1), "UTF-8")
                }
                .firstOrNull { it.first == paramName }
                ?.second
                ?: return null
            val padded = encoded + "=".repeat((4 - encoded.length % 4) % 4)
            val decoded = String(java.util.Base64.getDecoder().decode(padded), java.nio.charset.StandardCharsets.UTF_8).trim()
            decoded.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        }.getOrNull()
    }

    private fun isDirectMediaReachable(url: String, client: OkHttpClient): Boolean {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Range", "bytes=0-0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) return false
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                !contentType.contains("text/html")
            }
        } catch (_: Exception) {
            false
        }
    }

    fun resolveAbsoluteUrl(href: String, baseOrPageUrl: String): String? {
        val trimmed = href.trim()
        if (trimmed.isBlank() || trimmed.startsWith("#") || trimmed.startsWith("javascript:", true)) {
            return null
        }
        return runCatching {
            val resolved = URI(baseOrPageUrl).resolve(trimmed).toString()
            resolved.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        }.getOrNull()
    }
}
