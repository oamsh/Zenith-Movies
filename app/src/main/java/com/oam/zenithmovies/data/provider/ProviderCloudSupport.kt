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
        providerName: String
    ): List<StreamItem> {
        val override = cloudResolverOverrideForTest
        val raw = if (override != null) {
            override(candidate, isTv, episode)
        } else {
            VegaMoviesProvider.resolveReleaseToStreams(candidate, isTv, episode)
        }
        return raw.map { item ->
            item.copy(
                providerId = providerId,
                providerName = providerName
            )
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
