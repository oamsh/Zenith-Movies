package com.oam.zenithmovies.data.provider

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.media3.common.MimeTypes
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.oam.zenithmovies.ZenithApp
import com.oam.zenithmovies.core.network.UserAgent
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import com.oam.zenithmovies.streaming.player.AudioLanguageDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.Source
import okio.buffer
import java.io.ByteArrayInputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/**
 * Native provider for BingeAPI (`https://bingeapi.st/` / `https://bingeapi.com/docs/`).
 *
 * Supports movies (`/embed/movie/{tmdbId}`) and TV episodes (`/embed/tv/{tmdbId}/{season}/{episode}`):
 * - Hooks `window.__BB_PLAYER__.resolve`, `window.BBSecureFetch`, and `/api/player/sources` inside an
 *   ad-blocked off-screen [WebView], probing multiple servers (including 4K Sirius/Yildun and
 *   multi-audio Indian/English Aldebaran/Canopus) in priority order.
 * - Decodes `BBHlsObfLoader` XOR-obfuscated `.txt` HLS playlists on `obfHosts` and normalizes
 *   disguised `.html` media segments cleanly for both [HlsManifestInspectHelper] and ExoPlayer.
 * - Extracts multi-quality playlists/MP4 feeds, multi-audio tracks, and built-in `.vtt` subtitles.
 */
object BingeApiProvider {

    private const val TAG = "BingeApiProvider"
    const val PROVIDER_ID = "bingeapi"
    const val PROVIDER_NAME = "BingeAPI"

    internal const val DEFAULT_BASE_URL = "https://bingeapi.st"
    internal const val CHROME_USER_AGENT = UserAgent.MODERN_MOBILE_CHROME

    private const val WEBVIEW_TIMEOUT_MS = 12_000L
    private const val SECONDARY_SETTLE_WINDOW_MS = 650L
    private const val POST_WEBVIEW_VERIFY_WAIT_MS = 500L
    private const val JS_POLL_INTERVAL_MS = 120L
    private const val MAX_SUBS_PER_LANGUAGE = 3
    private const val MAX_AUDIO_VARIANTS_PER_SERVER = 2
    private const val STREAM_CACHE_TTL_MS = 4 * 60_000L
    private const val MAX_CACHED_TITLES = 12
    private const val DEFAULT_RATE_LIMIT_COOLDOWN_SEC = 15 * 60L
    private const val MAX_RATE_LIMIT_COOLDOWN_SEC = 60 * 60L
    private const val PLAYLIST_CACHE_TTL_MS = 45_000L
    private const val MAX_CACHED_PLAYLISTS = 8
    private const val MAX_CACHEABLE_PLAYLIST_BYTES = 4 * 1024 * 1024

    private data class CachedPlaylistEntry(
        val decodedBytes: ByteArray,
        val cachedAtMs: Long
    )

    private data class CachedStreamResult(
        val streams: List<StreamItem>,
        val cachedAtMs: Long
    )

    private val playlistMemoryCache = ConcurrentHashMap<String, CachedPlaylistEntry>()
    private val inFlightPlaylistPrefetches = ConcurrentHashMap<String, CompletableFuture<ByteArray?>>()
    private val streamResultCache = ConcurrentHashMap<String, CachedStreamResult>()
    private val rateLimitedUntilMs = AtomicLong(0L)
    private val MEDIA_URI_LINE_REGEX = Regex("""#EXT-X-MEDIA:([^\r\n]+)""")
    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val M3U8_PATH_REGEX = Regex("""\.m3u8(?=$|[?#])""", RegexOption.IGNORE_CASE)

    // Exact 32-byte key derivation used by BingeAPI's `BBHlsObfLoader` in `player.bundle.min.js`.
    private val OBF_XOR_SEED = intArrayOf(
        86, 82, 132, 178, 234, 93, 156, 216, 222, 68, 110, 37, 115, 52, 99, 18,
        159, 22, 49, 115, 77, 91, 187, 73, 74, 71, 15, 77, 48, 204, 58, 69
    )

    internal val OBF_XOR_KEY: ByteArray = ByteArray(OBF_XOR_SEED.size) { i ->
        (OBF_XOR_SEED[i] xor ((i * 37 + 11) and 0xFF)).toByte()
    }

    private val DEFAULT_OBF_HOSTS = setOf(
        "reliablephonerepairs.website",
        "brewerynearyou.cfd",
        "barracudaaquarium.cfd",
        "bakeryordersonline.cyou",
        "barelyworkingsite.cyou",
        "57a7d702.f6ewg6q3.workers.dev"
    )

    private val knownObfHosts: MutableSet<String> = ConcurrentHashMap.newKeySet<String>().apply {
        addAll(DEFAULT_OBF_HOSTS)
    }

    private val BLOCKED_ANALYTICS_HOSTS = listOf(
        "histats.com",
        "doubleclick",
        "googlesyndication",
        "popads",
        "onclick",
        "googletagmanager",
        "google-analytics",
        "cloudflareinsights",
        "mc.yandex"
    )

    private val NON_ESSENTIAL_WEB_EXTENSIONS = listOf(
        ".png", ".jpg", ".jpeg", ".webp", ".gif", ".svg", ".ico",
        ".woff", ".woff2", ".ttf", ".otf", ".eot",
        ".css", ".vtt"
    )

    private val EXTRA_SUB_LANG_MAP = mapOf(
        "fre" to "fr",
        "pob" to "pt",
        "zht" to "zh",
        "dut" to "nl",
        "rum" to "ro",
        "cze" to "cs",
        "slo" to "sk",
        "scc" to "sr",
        "alb" to "sq",
        "arm" to "hy",
        "bul" to "bg",
        "geo" to "ka",
        "ell" to "el",
        "gre" to "el",
        "heb" to "he",
        "hun" to "hu",
        "ice" to "is",
        "ind" to "id",
        "mac" to "mk",
        "nor" to "no",
        "per" to "fa",
        "pol" to "pl",
        "slv" to "sl",
        "swe" to "sv",
        "tha" to "th",
        "tur" to "tr",
        "ukr" to "uk",
        "vie" to "vi",
        "ara" to "ar",
        "dan" to "da",
        "est" to "et",
        "fin" to "fi",
        "hrv" to "hr"
    )

    private val SUB_LANGUAGE_PRIORITY = mapOf(
        "en" to 0,
        "hi" to 1,
        "ta" to 2,
        "te" to 3,
        "ml" to 4,
        "kn" to 5,
        "bn" to 6,
        "pa" to 7,
        "es" to 8,
        "fr" to 9,
        "de" to 10,
        "pt" to 11,
        "it" to 12,
        "ar" to 13,
        "ja" to 14,
        "ko" to 15
    )

    private val INDIAN_LANGUAGE_CODES = setOf("hi", "ta", "te", "ml", "kn", "bn", "pa", "mr", "gu", "ur")

    // Fast Cloudflare-CDN servers first for global/English; regional Indian/multi-audio servers prioritized for Indian titles.
    internal val PRIORITY_SERVER_KEYWORDS_GLOBAL = listOf(
        "sirius", "yildun", "vega", "wezen", "markab",
        "regulus", "canopus", "aldebaran", "nashira", "fomalhaut", "tarazed", "mira", "botein", "ogma"
    )

    internal val PRIORITY_SERVER_KEYWORDS_INDIAN = listOf(
        "sirius", "aldebaran", "yildun", "vega", "canopus",
        "wezen", "regulus", "markab", "nashira", "fomalhaut", "tarazed", "mira", "botein", "ogma"
    )

    internal fun priorityKeywordsForLanguage(originalLanguage: String?): List<String> {
        val norm = originalLanguage?.trim()?.lowercase(Locale.US)
        return if (norm != null && (norm in INDIAN_LANGUAGE_CODES || INDIAN_LANGUAGE_CODES.any { norm.startsWith(it) })) {
            PRIORITY_SERVER_KEYWORDS_INDIAN
        } else {
            PRIORITY_SERVER_KEYWORDS_GLOBAL
        }
    }

    private val httpClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .addInterceptor(createMediaInterceptor())
            .build()
    }

    internal data class StreamVariantSpec(
        val url: String,
        val mediaType: StreamMediaType,
        val audioLabel: String? = null,
        val codecHint: String? = null,
        val qualityLabel: String? = null,
        val declaredHeight: Int = 0
    )

    internal data class ResolvedServerPayload(
        val serverId: String,
        val serverLabel: String,
        val variants: List<StreamVariantSpec>,
        val subtitles: List<SubtitleItem>
    )

    internal data class CollectedBingeApiSession(
        val payloads: List<ResolvedServerPayload> = emptyList(),
        val obfHosts: List<String> = emptyList(),
        val cookie: String? = null,
        val userAgent: String = CHROME_USER_AGENT
    )

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var baseUrlOverrideForTest: String? = null

    @Volatile
    internal var sessionCollectorOverrideForTest:
        (suspend (embedUrl: String, isTv: Boolean, season: Int, episode: Int) -> CollectedBingeApiSession?)? = null

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        baseUrlOverrideForTest = null
        sessionCollectorOverrideForTest = null
        extractionOverrideForTest = null
        playlistMemoryCache.clear()
        inFlightPlaylistPrefetches.clear()
        streamResultCache.clear()
        rateLimitedUntilMs.set(0L)
    }

    internal fun recordRateLimited(retryAfterSec: Long, reason: String = "") {
        val safeSec = when {
            retryAfterSec > 0L -> retryAfterSec.coerceIn(30L, MAX_RATE_LIMIT_COOLDOWN_SEC)
            else -> DEFAULT_RATE_LIMIT_COOLDOWN_SEC
        }
        val until = System.currentTimeMillis() + (safeSec * 1_000L)
        rateLimitedUntilMs.updateAndGet { prev -> maxOf(prev, until) }
        Log.w(TAG, "BingeAPI playback limit active for ~${safeSec}s ($reason)")
    }

    fun getRemainingRateLimitCooldownSec(nowMs: Long = System.currentTimeMillis()): Long {
        val diff = rateLimitedUntilMs.get() - nowMs
        return if (diff > 0L) (diff + 999L) / 1_000L else 0L
    }

    private fun cacheStreamResult(key: String, streams: List<StreamItem>) {
        if (streams.isEmpty()) return
        val now = System.currentTimeMillis()
        if (streamResultCache.size >= MAX_CACHED_TITLES) {
            val expired = streamResultCache.entries
                .filter { now - it.value.cachedAtMs > STREAM_CACHE_TTL_MS }
                .map { it.key }
            expired.forEach { streamResultCache.remove(it) }
            if (streamResultCache.size >= MAX_CACHED_TITLES) {
                streamResultCache.keys.firstOrNull()?.let { streamResultCache.remove(it) }
            }
        }
        streamResultCache[key] = CachedStreamResult(streams, now)
    }

    private fun getCachedStreamResult(key: String): List<StreamItem>? {
        val entry = streamResultCache[key] ?: return null
        if (System.currentTimeMillis() - entry.cachedAtMs > STREAM_CACHE_TTL_MS) {
            streamResultCache.remove(key)
            return null
        }
        return entry.streams
    }

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: httpClient

    private fun activeBaseUrl(): String =
        (baseUrlOverrideForTest
            ?: ProviderCloudSupport.getDynamicUrl(PROVIDER_ID, DEFAULT_BASE_URL, activeClient()))
            .trimEnd('/')

    internal fun buildEmbedUrl(baseUrl: String, tmdbId: Int, isTv: Boolean, season: Int, episode: Int): String {
        val clean = baseUrl.trimEnd('/')
        return if (isTv) {
            "$clean/embed/tv/$tmdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}"
        } else {
            "$clean/embed/movie/$tmdbId"
        }
    }

    internal fun registerObfHosts(hosts: Iterable<String>) {
        hosts.forEach { raw ->
            val clean = raw.trim().lowercase(Locale.US)
            if (clean.isNotBlank()) {
                knownObfHosts.add(clean)
            }
        }
    }

    internal fun isObfHostUrl(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        if (host.isBlank()) return false
        return knownObfHosts.any { known -> host == known || host.endsWith(".$known") } ||
            host.endsWith(".workers.dev")
    }

    internal fun rewriteObfPlaylistUrl(url: String): String {
        if (!url.startsWith("http", ignoreCase = true) || !isObfHostUrl(url)) return url
        return if (M3U8_PATH_REGEX.containsMatchIn(url)) {
            M3U8_PATH_REGEX.replace(url, ".txt")
        } else {
            url
        }
    }

    internal fun isXorObfuscatedPlaylist(rawBytes: ByteArray): Boolean {
        if (rawBytes.size < 7) return false
        val plainHead = rawBytes.copyOfRange(0, minOf(rawBytes.size, 16)).toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (plainHead.startsWith("#EXTM3U")) return false
        val prefixLen = minOf(rawBytes.size, 7)
        val decodedPrefix = ByteArray(prefixLen) { i ->
            (rawBytes[i].toInt() xor (OBF_XOR_KEY[i].toInt() and 0xFF)).toByte()
        }
        return decodedPrefix.toString(Charsets.US_ASCII) == "#EXTM3U"
    }

    internal fun decodePlaylistBytesIfObfuscated(rawBytes: ByteArray): ByteArray {
        if (!isXorObfuscatedPlaylist(rawBytes)) return rawBytes
        val out = ByteArray(rawBytes.size)
        val keyLen = OBF_XOR_KEY.size
        for (i in rawBytes.indices) {
            out[i] = (rawBytes[i].toInt() xor (OBF_XOR_KEY[i % keyLen].toInt() and 0xFF)).toByte()
        }
        return out
    }

    private fun cacheDecodedPlaylist(url: String, bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size > MAX_CACHEABLE_PLAYLIST_BYTES) return
        val now = System.currentTimeMillis()
        if (playlistMemoryCache.size >= MAX_CACHED_PLAYLISTS) {
            val expiredKeys = playlistMemoryCache.entries
                .filter { now - it.value.cachedAtMs > PLAYLIST_CACHE_TTL_MS }
                .map { it.key }
            expiredKeys.forEach { playlistMemoryCache.remove(it) }
            if (playlistMemoryCache.size >= MAX_CACHED_PLAYLISTS) {
                playlistMemoryCache.keys.firstOrNull()?.let { playlistMemoryCache.remove(it) }
            }
        }
        playlistMemoryCache[url] = CachedPlaylistEntry(bytes, now)
    }

    private fun getCachedPlaylist(url: String): ByteArray? {
        val entry = playlistMemoryCache[url] ?: return null
        if (System.currentTimeMillis() - entry.cachedAtMs > PLAYLIST_CACHE_TTL_MS) {
            playlistMemoryCache.remove(url)
            return null
        }
        return entry.decodedBytes
    }

    private class XorDecodingSource(
        delegate: Source,
        private val key: ByteArray,
        private val cacheUrl: String? = null
    ) : ForwardingSource(delegate) {
        private var offset = 0L
        private val scratch = Buffer()
        private var teeStream: java.io.ByteArrayOutputStream? = if (cacheUrl != null) {
            java.io.ByteArrayOutputStream(64 * 1024)
        } else {
            null
        }
        private var teeExceeded = false

        override fun read(sink: Buffer, byteCount: Long): Long {
            val readCount = super.read(scratch, byteCount)
            if (readCount <= 0L) {
                if (readCount == -1L && cacheUrl != null && !teeExceeded) {
                    teeStream?.let { out ->
                        if (out.size() > 0) {
                            cacheDecodedPlaylist(cacheUrl, out.toByteArray())
                        }
                    }
                    teeStream = null
                }
                return readCount
            }
            val bytes = scratch.readByteArray(readCount)
            val keyLen = key.size
            var pos = offset
            for (i in bytes.indices) {
                bytes[i] = (bytes[i].toInt() xor (key[(pos % keyLen).toInt()].toInt() and 0xFF)).toByte()
                pos++
            }
            offset = pos
            teeStream?.let { out ->
                if (!teeExceeded) {
                    if (out.size() + bytes.size <= MAX_CACHEABLE_PLAYLIST_BYTES) {
                        out.write(bytes)
                    } else {
                        teeExceeded = true
                        teeStream = null
                    }
                }
            }
            sink.write(bytes)
            return readCount
        }
    }

    /**
     * Transparent zero-buffer OkHttp interceptor shared between [BingeApiProvider] verification and
     * [com.oam.zenithmovies.streaming.player.NativePlayerEngine] playback:
     * 1. Mirrors `BBHlsObfLoader` URL rewriting (`.m3u8` -> `.txt`) on known `obfHosts`.
     * 2. Avoids incompressible Worker gzip overhead via `Accept-Encoding: identity` on obfuscated
     *    `.txt`/`.m3u8` manifests, serves warm manifests from [playlistMemoryCache] in 0ms, and
     *    streams XOR-decoded `#EXTM3U` manifests on-the-fly (`XorDecodingSource`) into cache.
     * 3. Sniffs disguised `.html` media segments (`barracudaaquarium.cfd`, `bakeryordersonline.cyou`, etc.)
     *    so ExoPlayer receives accurate `video/mp2t` / `video/mp4` MIME hints instead of `text/html`.
     */
    fun createMediaInterceptor(): Interceptor = Interceptor { chain ->
        val origReq = chain.request()
        val origUrl = origReq.url.toString()
        val rewrittenUrl = rewriteObfPlaylistUrl(origUrl)
        val path = rewrittenUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        val looksPlaylist = path.endsWith(".txt") || path.endsWith(".m3u8")

        if (looksPlaylist && origReq.method.equals("GET", ignoreCase = true)) {
            val cachedBytes = getCachedPlaylist(rewrittenUrl)
                ?: inFlightPlaylistPrefetches[rewrittenUrl]?.let { fut ->
                    runCatching { fut.get(8_500L, TimeUnit.MILLISECONDS) }.getOrNull()
                }
            if (cachedBytes != null) {
                val m3uMime = "application/vnd.apple.mpegurl".toMediaType()
                return@Interceptor okhttp3.Response.Builder()
                    .request(origReq)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/vnd.apple.mpegurl")
                    .body(cachedBytes.toResponseBody(m3uMime))
                    .build()
            }
        }

        val targetReqBuilder = origReq.newBuilder()
        var reqModified = false
        if (rewrittenUrl != origUrl) {
            targetReqBuilder.url(rewrittenUrl)
            reqModified = true
        }
        // High-entropy XOR playlists compress poorly (~6%) while gzip buffering on Cloudflare Workers
        // adds seconds of TTFB/streaming lag; request uncompressed identity bytes when unset.
        if (looksPlaylist && isObfHostUrl(rewrittenUrl) && origReq.header("Accept-Encoding") == null) {
            targetReqBuilder.header("Accept-Encoding", "identity")
            reqModified = true
        }
        val targetReq = if (reqModified) targetReqBuilder.build() else origReq

        val response = chain.proceed(targetReq)
        if (!response.isSuccessful) return@Interceptor response

        val body = response.body ?: return@Interceptor response
        val contentType = response.header("Content-Type").orEmpty().lowercase(Locale.US)
        val isPlaylistResp = looksPlaylist ||
            contentType.contains("mpegurl") ||
            (contentType.contains("text/plain") && isObfHostUrl(rewrittenUrl))

        if (isPlaylistResp) {
            val peekBytes = runCatching { response.peekBody(16).bytes() }.getOrNull()
            if (peekBytes != null && isXorObfuscatedPlaylist(peekBytes)) {
                val m3uMime = "application/vnd.apple.mpegurl".toMediaType()
                val cacheKey = rewrittenUrl.takeIf { origReq.method.equals("GET", ignoreCase = true) }
                val decodedSource = XorDecodingSource(body.source(), OBF_XOR_KEY, cacheKey).buffer()
                return@Interceptor response.newBuilder()
                    .header("Content-Type", "application/vnd.apple.mpegurl")
                    .body(decodedSource.asResponseBody(m3uMime, body.contentLength()))
                    .build()
            }
            return@Interceptor response
        }

        if (contentType.contains("text/html") || path.endsWith(".html")) {
            val peekBytes = runCatching { response.peekBody(16).bytes() }.getOrNull()
            if (peekBytes != null && peekBytes.isNotEmpty()) {
                val fixedMime = when {
                    peekBytes[0] == 0x47.toByte() -> "video/mp2t"
                    HlsManifestInspectHelper.isMpegTsOrIsobmffHeader(peekBytes) -> "video/mp4"
                    else -> null
                }
                if (fixedMime != null) {
                    return@Interceptor response.newBuilder()
                        .header("Content-Type", fixedMime)
                        .build()
                }
            }
        }

        response
    }

    internal fun isBlockedAdOrTrackerUrl(url: String): Boolean {
        if (WebViewEmbedSniffer.isBlockedAdOrTrackerUrl(url)) return true
        val lower = url.lowercase(Locale.US)
        return BLOCKED_ANALYTICS_HOSTS.any { lower.contains(it) }
    }

    internal fun inferMediaType(rawType: String?, url: String): StreamMediaType {
        val type = rawType.orEmpty().trim().lowercase(Locale.US)
        val lowerUrl = url.lowercase(Locale.US)
        return when {
            type == "dash" || lowerUrl.contains(".mpd") -> StreamMediaType.DASH
            type == "progressive" || type == "mp4" ||
                lowerUrl.contains(".mp4") || lowerUrl.contains(".mkv") -> StreamMediaType.PROGRESSIVE
            else -> StreamMediaType.HLS
        }
    }

    internal fun parseResolveResponseJson(
        serverId: String,
        serverLabel: String,
        payloadJson: String,
        baseUrl: String
    ): ResolvedServerPayload? {
        if (payloadJson.isBlank()) return null
        val root = runCatching { JsonParser.parseString(payloadJson).asJsonObject }.getOrNull() ?: return null

        val variants = ArrayList<StreamVariantSpec>()
        val seenUrls = HashSet<String>()

        fun addQualityEntries(
            qualitiesArr: com.google.gson.JsonArray?,
            audioLabel: String?,
            codecHint: String?
        ) {
            if (qualitiesArr == null) return
            for (el in qualitiesArr) {
                val qObj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val rawUrl = qObj.stringOrNull("url") ?: continue
                val absUrl = HlsManifestInspectHelper.resolveRelativeUri(rawUrl, baseUrl)
                if (!absUrl.startsWith("http", ignoreCase = true) || !seenUrls.add(absUrl)) continue
                val label = qObj.stringOrNull("label") ?: qObj.stringOrNull("quality")
                val height = qObj.intOrZero("height").takeIf { it > 0 } ?: parseHeightFromLabel(label)
                variants.add(
                    StreamVariantSpec(
                        url = rewriteObfPlaylistUrl(absUrl),
                        mediaType = inferMediaType(qObj.stringOrNull("type"), absUrl),
                        audioLabel = audioLabel,
                        codecHint = codecHint,
                        qualityLabel = label,
                        declaredHeight = height
                    )
                )
            }
        }

        fun collectGroup(
            obj: JsonObject,
            fallbackAudioLabel: String?,
            codecHint: String?
        ) {
            val audios = obj.get("audios")?.takeIf { it.isJsonArray }?.asJsonArray
            if (audios != null && audios.size() > 0) {
                val addedBeforeAudios = variants.size
                for (el in audios) {
                    val aObj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val audioLbl = aObj.stringOrNull("label") ?: aObj.stringOrNull("name") ?: aObj.stringOrNull("lang") ?: fallbackAudioLabel
                    collectGroup(aObj, audioLbl, codecHint)
                }
                if (variants.size > addedBeforeAudios) return
            }

            val typeStr = obj.stringOrNull("type")
            val primaryUrl = obj.stringOrNull("url")?.let { HlsManifestInspectHelper.resolveRelativeUri(it, baseUrl) }
            val qualities = obj.get("qualities")?.takeIf { it.isJsonArray }?.asJsonArray
            val inferType = inferMediaType(typeStr, primaryUrl.orEmpty())

            if (inferType == StreamMediaType.PROGRESSIVE && qualities != null && qualities.size() > 0) {
                val addedBefore = variants.size
                addQualityEntries(qualities, fallbackAudioLabel, codecHint)
                if (variants.size > addedBefore) return
            }

            if (!primaryUrl.isNullOrBlank() &&
                primaryUrl.startsWith("http", ignoreCase = true) &&
                seenUrls.add(primaryUrl)
            ) {
                val topQual = obj.stringOrNull("quality")
                    ?: qualities?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject?.stringOrNull("label")
                val topHeight = parseHeightFromLabel(topQual)
                variants.add(
                    StreamVariantSpec(
                        url = rewriteObfPlaylistUrl(primaryUrl),
                        mediaType = inferType,
                        audioLabel = fallbackAudioLabel,
                        codecHint = codecHint,
                        qualityLabel = topQual,
                        declaredHeight = topHeight
                    )
                )
            }
        }

        val codecs = root.get("codecs")?.takeIf { it.isJsonArray }?.asJsonArray
        if (codecs != null && codecs.size() > 0) {
            for (el in codecs) {
                val cObj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val codecName = cObj.stringOrNull("codec")
                collectGroup(cObj, fallbackAudioLabel = null, codecHint = codecName)
            }
        } else {
            collectGroup(root, fallbackAudioLabel = null, codecHint = null)
        }

        val subtitles = parseSubtitlesArray(root.get("subtitles"), baseUrl)
        if (variants.isEmpty() && subtitles.isEmpty()) return null
        return ResolvedServerPayload(
            serverId = serverId,
            serverLabel = serverLabel.ifBlank { formatServerDisplayName(serverId) },
            variants = variants,
            subtitles = subtitles
        )
    }

    internal fun parseSubtitlesArray(element: JsonElement?, baseUrl: String): List<SubtitleItem> {
        val arr = element?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val seenUrls = HashSet<String>()
        val perLangCount = HashMap<String, Int>()
        val out = ArrayList<SubtitleItem>()

        for (el in arr) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val rawUrl = obj.stringOrNull("url") ?: obj.stringOrNull("src") ?: continue
            val absUrl = HlsManifestInspectHelper.resolveRelativeUri(rawUrl, baseUrl)
            if (!absUrl.startsWith("http", ignoreCase = true) || !seenUrls.add(absUrl)) continue

            val rawLang = obj.stringOrNull("lang") ?: obj.stringOrNull("language") ?: obj.stringOrNull("code")
            val rawLabel = obj.stringOrNull("label") ?: obj.stringOrNull("name") ?: obj.stringOrNull("note")
            val normLang = normalizeBingeSubtitleLang(rawLang, rawLabel)
            val count = perLangCount.getOrDefault(normLang, 0)
            if (count >= MAX_SUBS_PER_LANGUAGE) continue
            perLangCount[normLang] = count + 1

            val displayBase = rawLabel?.takeIf { it.isNotBlank() }
                ?: AudioLanguageDetector.getDisplayLanguage(normLang).takeIf { it.isNotBlank() }
                ?: "English"
            val label = if (count > 0) "$displayBase (${count + 1})" else displayBase

            HlsManifestInspectHelper.buildSubtitleItem(
                url = absUrl,
                language = normLang,
                label = label,
                format = obj.stringOrNull("format"),
                source = SubtitleSource.SERVER
            )?.let { item ->
                out.add(item)
            }
        }
        return rankSubtitles(out)
    }

    internal fun normalizeBingeSubtitleLang(rawLang: String?, rawLabel: String?): String {
        val candidate = listOf(rawLang, rawLabel)
            .mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .firstOrNull { !it.equals("und", ignoreCase = true) }
            ?: "en"
        val lower = candidate.lowercase(Locale.US)
        EXTRA_SUB_LANG_MAP[lower]?.let { return it }
        return when {
            lower.contains("chinese") -> "zh"
            lower.contains("portuguese") -> "pt"
            lower.contains("dutch") -> "nl"
            lower.contains("romanian") -> "ro"
            lower.contains("czech") -> "cs"
            lower.contains("arabic") -> "ar"
            lower.contains("turkish") -> "tr"
            lower.contains("vietnamese") -> "vi"
            lower.contains("indonesian") -> "id"
            lower.contains("thai") -> "th"
            lower.contains("tagalog") || lower == "tl" -> "tl"
            else -> AudioLanguageDetector.normalizeLanguageCode(candidate)
        }
    }

    private fun rankSubtitles(subs: List<SubtitleItem>): List<SubtitleItem> {
        return subs.distinctBy { it.url }.sortedWith(
            compareBy<SubtitleItem> {
                SUB_LANGUAGE_PRIORITY[it.language?.lowercase(Locale.US)] ?: 50
            }.thenBy { it.label.orEmpty() }
        )
    }

    internal fun formatServerDisplayName(serverId: String): String {
        val clean = serverId.trim().replaceFirstChar { it.titlecase(Locale.US) }
        return clean.ifBlank { "Sirius" }
    }

    internal fun buildMediaHeaders(
        baseUrl: String,
        cookie: String?,
        targetUrl: String,
        userAgent: String = CHROME_USER_AGENT
    ): LinkedHashMap<String, String> {
        val cleanBase = baseUrl.trimEnd('/')
        val headers = linkedMapOf(
            "User-Agent" to userAgent,
            "Origin" to cleanBase,
            "Referer" to "$cleanBase/"
        )
        val baseHost = runCatching { URI(cleanBase).host?.lowercase(Locale.US) }.getOrNull()
        val targetHost = runCatching { URI(targetUrl).host?.lowercase(Locale.US) }.getOrNull()
        if (!cookie.isNullOrBlank() && baseHost != null && targetHost == baseHost) {
            headers["Cookie"] = cookie
        }
        return headers
    }

    suspend fun extractStreams(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        originalLanguage: String? = null,
        singleServerOnly: Boolean = false,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (tmdbId <= 0) return@withContext emptyList()
        extractionOverrideForTest?.let { override ->
            val mocked = override(tmdbId, title, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        val safeSeason = season.coerceAtLeast(1)
        val safeEpisode = episode.coerceAtLeast(1)
        val cacheKey = "$tmdbId|$isTv|$safeSeason|$safeEpisode|${originalLanguage?.trim()?.lowercase(Locale.US).orEmpty()}"
        if (sessionCollectorOverrideForTest == null || streamResultCache.containsKey(cacheKey)) {
            getCachedStreamResult(cacheKey)?.let { cached ->
                cached.forEach(onStreamFound)
                return@withContext cached
            }
        }

        val remainingCooldownSec = getRemainingRateLimitCooldownSec()
        if (remainingCooldownSec > 0L && sessionCollectorOverrideForTest == null) {
            Log.i(TAG, "Skipping BingeAPI probe while cooldown active (${remainingCooldownSec}s remaining)")
            return@withContext emptyList()
        }

        val client = activeClient()
        val baseUrl = activeBaseUrl()
        val embedUrl = buildEmbedUrl(baseUrl, tmdbId, isTv, safeSeason, safeEpisode)

        val subtitleLock = Any()
        val collectedSubs = ArrayList<SubtitleItem>()
        val verifiedLock = Any()
        val verifiedStreams = ArrayList<StreamItem>()
        val seenVariantUrls = ConcurrentHashMap.newKeySet<String>()
        val emittedStreamUrls = ConcurrentHashMap.newKeySet<String>()
        val activeCookieRef = AtomicReference<String?>(null)

        fun addSubtitles(items: List<SubtitleItem>) {
            if (items.isEmpty()) return
            synchronized(subtitleLock) {
                collectedSubs.addAll(items)
            }
        }

        fun snapshotSubtitles(): List<SubtitleItem> = synchronized(subtitleLock) {
            rankSubtitles(collectedSubs)
        }

        val verifyJobs = java.util.Collections.synchronizedList(ArrayList<kotlinx.coroutines.Job>())
        val audioPrefetchTriggered = AtomicBoolean(false)
        supervisorScope {
            val verifyScope = this
            val verificationCallbackRef = AtomicReference<((verified: Boolean, serverId: String) -> Unit)?>(null)
            val targetLangCode = originalLanguage?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }

            fun selectBestVariants(variants: List<StreamVariantSpec>): List<StreamVariantSpec> {
                if (variants.size <= MAX_AUDIO_VARIANTS_PER_SERVER) return variants
                val distinctAudios = variants.mapNotNull { it.audioLabel?.lowercase(Locale.US) }.distinct()
                if (distinctAudios.size <= 1) return variants
                val prioritized = variants.sortedBy { v ->
                    val audioCode = v.audioLabel?.let { AudioLanguageDetector.normalizeLanguageCode(it) }.orEmpty()
                    when {
                        targetLangCode != null && audioCode == targetLangCode -> 0
                        audioCode == "hi" -> 1
                        audioCode == "en" -> 2
                        else -> 3
                    }
                }
                return prioritized.take(MAX_AUDIO_VARIANTS_PER_SERVER)
            }

            fun dispatchPayload(payload: ResolvedServerPayload) {
                addSubtitles(payload.subtitles)
                for (variant in selectBestVariants(payload.variants)) {
                    if (!seenVariantUrls.add(variant.url)) continue
                    val job = verifyScope.launch {
                        val item = verifyAndBuildStreamItem(
                            client = client,
                            serverLabel = payload.serverLabel,
                            variant = variant,
                            title = title,
                            baseUrl = baseUrl,
                            cookie = activeCookieRef.get(),
                            originalLanguage = originalLanguage,
                            currentSubtitles = snapshotSubtitles()
                        )
                        if (item == null) {
                            verificationCallbackRef.get()?.invoke(false, payload.serverId)
                            return@launch
                        }
                        if (item.mediaType == StreamMediaType.HLS &&
                            isObfHostUrl(item.url) &&
                            audioPrefetchTriggered.compareAndSet(false, true)
                        ) {
                            prefetchScope.launch { warmDefaultAudioPlaylist(client, item.url, item.headers) }
                        }
                        synchronized(verifiedLock) {
                            verifiedStreams.add(item)
                        }
                        if (emittedStreamUrls.add(item.url)) {
                            onStreamFound(item)
                        }
                        verificationCallbackRef.get()?.invoke(true, payload.serverId)
                    }
                    verifyJobs.add(job)
                }
            }

            val overrideCollector = sessionCollectorOverrideForTest
            if (overrideCollector != null) {
                val session = overrideCollector(embedUrl, isTv, safeSeason, safeEpisode)
                if (session != null) {
                    registerObfHosts(session.obfHosts)
                    activeCookieRef.set(session.cookie)
                    session.payloads.forEach { payload ->
                        dispatchPayload(payload)
                    }
                }
            } else {
                collectSessionViaWebView(
                    embedUrl = embedUrl,
                    baseUrl = baseUrl,
                    originalLanguage = originalLanguage,
                    singleServerOnly = singleServerOnly,
                    onVerificationHandlerReady = { handler -> verificationCallbackRef.set(handler) },
                    onCookieObserved = { cookie ->
                        if (!cookie.isNullOrBlank()) activeCookieRef.set(cookie)
                    },
                    onObfHostsObserved = { hosts ->
                        registerObfHosts(hosts)
                    },
                    onRateLimited = { retryAfterSec, reason ->
                        recordRateLimited(retryAfterSec, reason)
                    },
                    onServerResolved = { serverId, serverLabel, payloadJson ->
                        val parsed = parseResolveResponseJson(serverId, serverLabel, payloadJson, baseUrl)
                        if (parsed != null) {
                            dispatchPayload(parsed)
                        }
                    }
                )
            }

            // Cap post-WebView verification wait so slow regional CDNs never block completion
            val deadlineMs = if (synchronized(verifiedLock) { verifiedStreams.isNotEmpty() }) {
                POST_WEBVIEW_VERIFY_WAIT_MS
            } else {
                4_500L
            }
            withTimeoutOrNull(deadlineMs) {
                val snapshot = synchronized(verifyJobs) { verifyJobs.toList() }
                snapshot.forEach { it.join() }
            }
            val lingering = synchronized(verifyJobs) { verifyJobs.toList() }
            lingering.forEach { if (it.isActive) it.cancel() }
        }

        val finalAllSubtitles = snapshotSubtitles()
        val sorted = synchronized(verifiedLock) {
            verifiedStreams.map { item ->
                if (finalAllSubtitles.size > item.subtitles.size) {
                    val merged = rankSubtitles(
                        HlsManifestInspectHelper.mergeAndNormalizeSubtitles(item.subtitles, finalAllSubtitles)
                    )
                    item.copy(subtitles = merged)
                } else {
                    item
                }
            }.sortedWith(
                compareByDescending<StreamItem> { if (isSlowOriginUrl(it.url)) 0 else 1 }
                    .thenByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
                    .thenByDescending { if (it.isMultiAudio) 1 else 0 }
                    .thenByDescending { if (it.mediaType == StreamMediaType.HLS) 1 else 0 }
                    .thenByDescending { if (it.serverName.contains("Sirius", ignoreCase = true)) 1 else 0 }
            )
        }

        if (sorted.isNotEmpty()) {
            cacheStreamResult(cacheKey, sorted)
            Log.i(TAG, "Resolved ${sorted.size} BingeAPI stream(s) & ${finalAllSubtitles.size} subtitle(s) for tmdb=$tmdbId")
        }
        sorted
    }

    private suspend fun verifyAndBuildStreamItem(
        client: OkHttpClient,
        serverLabel: String,
        variant: StreamVariantSpec,
        title: String,
        baseUrl: String,
        cookie: String?,
        originalLanguage: String?,
        currentSubtitles: List<SubtitleItem>
    ): StreamItem? {
        val headers = buildMediaHeaders(baseUrl, cookie, variant.url)
        val cleanServer = serverLabel.trim().ifBlank { "Sirius" }

        when (variant.mediaType) {
            StreamMediaType.PROGRESSIVE -> {
                if (!HlsManifestInspectHelper.probeProgressivePlayable(client, variant.url, headers)) {
                    return null
                }
                val (audioInfo, audioLangs, isMulti) = resolveAudioMetadata(
                    audioLabel = variant.audioLabel,
                    manifestLangs = emptyList(),
                    originalLanguage = originalLanguage
                )
                val qualityBadge = variant.qualityLabel
                    ?.let { FMoviesProvider.normalizeQualityLabel(it) }
                    ?.takeUnless { it == "Auto" }
                    ?: qualityBadgeFromHeight(variant.declaredHeight)
                val label = buildServerDisplayLabel(cleanServer, audioInfo, isMulti, qualityBadge, variant.codecHint)
                return StreamItem(
                    url = variant.url,
                    headers = headers,
                    mediaType = StreamMediaType.PROGRESSIVE,
                    mimeType = if (variant.url.contains(".mkv", ignoreCase = true)) {
                        MimeTypes.VIDEO_MATROSKA
                    } else {
                        MimeTypes.VIDEO_MP4
                    },
                    title = title,
                    subtitles = currentSubtitles,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME,
                    serverName = label,
                    qualityBadge = qualityBadge,
                    audioInfo = audioInfo,
                    audioLanguages = audioLangs,
                    isMultiAudio = isMulti,
                    isDirectFile = true,
                    stripDefaultReferer = true
                )
            }

            StreamMediaType.DASH -> {
                val res = HlsManifestInspectHelper.executeHttp(
                    client = client,
                    url = variant.url,
                    headers = headers,
                    timeoutMs = 5_000L,
                    maxBodyBytes = 64 * 1024
                ) ?: return null
                if (res.code !in 200..299 || !res.body.contains("<MPD", ignoreCase = true)) return null
                val (audioInfo, audioLangs, isMulti) = resolveAudioMetadata(
                    audioLabel = variant.audioLabel,
                    manifestLangs = emptyList(),
                    originalLanguage = originalLanguage
                )
                val qualityBadge = variant.qualityLabel
                    ?.let { FMoviesProvider.normalizeQualityLabel(it) }
                    ?.takeUnless { it == "Auto" }
                    ?: qualityBadgeFromHeight(variant.declaredHeight)
                val label = buildServerDisplayLabel(cleanServer, audioInfo, isMulti, qualityBadge, variant.codecHint)
                return StreamItem(
                    url = variant.url,
                    headers = headers,
                    mediaType = StreamMediaType.DASH,
                    mimeType = MimeTypes.APPLICATION_MPD,
                    title = title,
                    subtitles = currentSubtitles,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME,
                    serverName = label,
                    qualityBadge = qualityBadge,
                    audioInfo = audioInfo,
                    audioLanguages = audioLangs,
                    isMultiAudio = isMulti,
                    isDirectFile = false,
                    stripDefaultReferer = true
                )
            }

            StreamMediaType.HLS -> {
                // `httpClient` attaches `createMediaInterceptor()`, decoding `.txt` XOR playlists cleanly.
                // Verify master manifest directly and cache it in memory so ExoPlayer gets 0ms master hit
                // without stalling search on multi-MB 4K child playlists before emitting first stream.
                val firstRes = HlsManifestInspectHelper.executeHttp(
                    client = client,
                    url = variant.url,
                    headers = headers,
                    timeoutMs = 4_500L,
                    maxBodyBytes = 128 * 1024
                ) ?: return null
                if (firstRes.code !in 200..299 || !firstRes.body.contains("#EXTM3U")) return null

                val decodedMasterBytes = decodePlaylistBytesIfObfuscated(firstRes.rawBytes)
                val masterBody = String(decodedMasterBytes, Charsets.UTF_8)
                val effectiveMasterUrl = firstRes.finalUrl.ifBlank { variant.url }
                cacheDecodedPlaylist(rewriteObfPlaylistUrl(variant.url), decodedMasterBytes)
                if (effectiveMasterUrl != variant.url) {
                    cacheDecodedPlaylist(rewriteObfPlaylistUrl(effectiveMasterUrl), decodedMasterBytes)
                }

                val manifest = HlsManifestInspectHelper.parseManifest(masterBody, effectiveMasterUrl)
                if (!manifest.isMaster) {
                    val probeTarget = HlsManifestInspectHelper.extractFirstProbeTarget(masterBody, effectiveMasterUrl)
                        ?: return null
                    val probeHeaders = LinkedHashMap(headers).apply { put("Range", probeTarget.rangeHeader) }
                    val segRes = HlsManifestInspectHelper.executeHttp(
                        client = client,
                        url = probeTarget.url,
                        headers = probeHeaders,
                        timeoutMs = 3_500L,
                        maxBodyBytes = 2048
                    ) ?: return null
                    if (segRes.code !in 200..399 || segRes.rawBytes.isEmpty()) return null
                } else if (manifest.variants.isEmpty()) {
                    return null
                }

                val (audioInfo, audioLangs, isMulti) = resolveAudioMetadata(
                    audioLabel = variant.audioLabel,
                    manifestLangs = manifest.audioLanguages,
                    originalLanguage = originalLanguage
                )
                val qualityBadge = manifest.variants.firstOrNull()?.qualityLabel
                    ?.takeUnless { it.equals("Auto", ignoreCase = true) }
                    ?: variant.qualityLabel?.let { FMoviesProvider.normalizeQualityLabel(it) }
                    ?: qualityBadgeFromHeight(variant.declaredHeight)
                val variantChain = manifest.variants.map { it.qualityLabel }.distinct()
                    .takeIf { it.size > 1 }?.joinToString("/") ?: qualityBadge
                val mergedSubs = rankSubtitles(
                    HlsManifestInspectHelper.mergeAndNormalizeSubtitles(manifest.embeddedSubtitles, currentSubtitles)
                )
                val label = buildServerDisplayLabel(cleanServer, audioInfo, isMulti, variantChain, variant.codecHint)
                return StreamItem(
                    url = variant.url,
                    headers = headers,
                    cookie = cookie?.takeIf {
                        URI(variant.url).host.equals(URI(baseUrl).host, ignoreCase = true)
                    },
                    mediaType = StreamMediaType.HLS,
                    mimeType = MimeTypes.APPLICATION_M3U8,
                    title = title,
                    subtitles = mergedSubs,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME,
                    serverName = label,
                    qualityBadge = qualityBadge,
                    audioInfo = audioInfo,
                    audioLanguages = audioLangs,
                    isMultiAudio = isMulti,
                    isDirectFile = false,
                    stripDefaultReferer = true
                )
            }
        }
    }

    internal fun resolveAudioMetadata(
        audioLabel: String?,
        manifestLangs: List<String>,
        originalLanguage: String?
    ): Triple<String, List<String>, Boolean> {
        val langs = LinkedHashSet<String>()
        if (!audioLabel.isNullOrBlank()) {
            langs.add(AudioLanguageDetector.normalizeLanguageCode(audioLabel))
        }
        manifestLangs.forEach { code ->
            if (code.isNotBlank()) {
                langs.add(AudioLanguageDetector.normalizeLanguageCode(code))
            }
        }
        if (langs.isEmpty() && !originalLanguage.isNullOrBlank()) {
            langs.add(AudioLanguageDetector.normalizeLanguageCode(originalLanguage))
        }
        if (langs.isEmpty()) {
            return Triple("English", listOf("en"), false)
        }
        val list = langs.toList()
        val isMulti = list.size > 1
        val display = if (isMulti) {
            AudioLanguageDetector.buildAudioBadge(list, AudioLanguageDetector.getDisplayLanguage(list.first()))
        } else {
            audioLabel?.trim()?.takeIf { it.isNotBlank() && it.length <= 24 }
                ?: AudioLanguageDetector.getDisplayLanguage(list.first())
        }
        return Triple(display, list, isMulti)
    }

    private fun buildServerDisplayLabel(
        serverLabel: String,
        audioInfo: String,
        isMulti: Boolean,
        qualityChain: String,
        codecHint: String?
    ): String = buildString {
        append("BingeAPI ").append(serverLabel)
        if (!codecHint.isNullOrBlank() && codecHint.equals("h265", ignoreCase = true)) {
            append(" HEVC")
        }
        if (isMulti) {
            append(" (Multi-Audio)")
        } else if (audioInfo != "English" && audioInfo != "Original Audio") {
            append(" (").append(audioInfo).append(')')
        }
        if (qualityChain.isNotBlank() && qualityChain != "Auto") {
            append(" · ").append(qualityChain)
        }
    }

    private fun parseHeightFromLabel(label: String?): Int {
        if (label.isNullOrBlank()) return 0
        val low = label.lowercase(Locale.US)
        if (low.contains("4k") || low.contains("uhd") || low.contains("2160")) return 2160
        return Regex("""(\d{3,4})p?""").find(low)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun qualityBadgeFromHeight(height: Int): String = when {
        height >= 2000 -> "4K"
        height >= 1000 -> "1080p"
        height >= 700 -> "720p"
        height >= 450 -> "480p"
        height >= 320 -> "360p"
        else -> "Auto"
    }

    private fun extractDefaultAudioPlaylistUri(m3u: String, baseUrl: String): String? {
        var fallbackUri: String? = null
        for (match in MEDIA_URI_LINE_REGEX.findAll(m3u)) {
            val attrs = HlsManifestInspectHelper.parseAttributes(match.groupValues[1])
            if (!attrs["TYPE"].equals("AUDIO", ignoreCase = true)) continue
            val uri = attrs["URI"]?.let { HlsManifestInspectHelper.resolveRelativeUri(it, baseUrl) }
                ?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: continue
            if (attrs["DEFAULT"].equals("YES", ignoreCase = true)) return uri
            if (fallbackUri == null) fallbackUri = uri
        }
        return fallbackUri
    }

    private suspend fun warmDefaultAudioPlaylist(
        client: OkHttpClient,
        masterUrl: String,
        headers: Map<String, String>
    ) {
        val rewrittenMaster = rewriteObfPlaylistUrl(masterUrl)
        val masterBytes = getCachedPlaylist(rewrittenMaster) ?: return
        val audioUrl = extractDefaultAudioPlaylistUri(
            String(masterBytes, Charsets.UTF_8),
            rewrittenMaster
        )?.let { rewriteObfPlaylistUrl(it) } ?: return
        if (getCachedPlaylist(audioUrl) != null) return

        val fut = CompletableFuture<ByteArray?>()
        if (inFlightPlaylistPrefetches.putIfAbsent(audioUrl, fut) != null) return
        try {
            val res = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = audioUrl,
                headers = headers,
                timeoutMs = 8_000L,
                maxBodyBytes = MAX_CACHEABLE_PLAYLIST_BYTES
            )
            val decoded = if (res != null && res.code in 200..299) {
                val bytes = decodePlaylistBytesIfObfuscated(res.rawBytes)
                if (String(bytes, Charsets.UTF_8).contains("#EXTM3U")) {
                    cacheDecodedPlaylist(audioUrl, bytes)
                    bytes
                } else {
                    null
                }
            } else {
                null
            }
            fut.complete(decoded)
        } catch (_: Throwable) {
            fut.complete(null)
        } finally {
            inFlightPlaylistPrefetches.remove(audioUrl, fut)
        }
    }

    internal fun isNonEssentialWebAssetUrl(url: String): Boolean {
        val clean = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        if (clean.contains("scrapemaster.net")) return true
        return NON_ESSENTIAL_WEB_EXTENSIONS.any { clean.endsWith(it) }
    }

    private fun isSlowOriginUrl(url: String): Boolean {
        val low = url.lowercase(Locale.US)
        return low.contains("shedv455ess.com") || low.contains("lizer123.site")
    }

    internal fun buildEmbedHookJs(
        originalLanguage: String?,
        singleServerOnly: Boolean
    ): String {
        val normLang = originalLanguage?.trim()?.lowercase(Locale.US)
        val wantsIndianBackup = !singleServerOnly &&
            normLang != null &&
            (normLang in INDIAN_LANGUAGE_CODES || INDIAN_LANGUAGE_CODES.any { normLang.startsWith(it) })
        val priorityJson = priorityKeywordsForLanguage(originalLanguage)
            .joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        val maxFailoverProbes = if (singleServerOnly) 1 else 3

        return """
            (function() {
              if (window.__bbZenithHooked) return;
              window.__bbZenithHooked = true;

              var priorityOrder = $priorityJson;
              var singleServerOnly = $singleServerOnly;
              var wantsIndianBackup = $wantsIndianBackup;
              var maxFailoverProbes = $maxFailoverProbes;
              var knownServers = [];
              var resolvedServers = {};
              var failoverProbing = false;
              var extraBackupStarted = false;
              var sourcesSeen = false;
              var rateLimitedReported = false;
              var obfHostsSent = false;
              var probeCount = 0;

              function reportRateLimit(retrySec, reason) {
                if (rateLimitedReported) return;
                rateLimitedReported = true;
                try { window.__bingeBridge.onRateLimited(Number(retrySec || 0), String(reason || "rate_limit")); } catch (e) {}
              }

              function parseRetrySecFromText(text) {
                var m = /about\s+(\d+)\s*minute/i.exec(String(text || ""));
                return m ? Math.max(60, Number(m[1]) * 60) : 0;
              }

              function reportObfHosts() {
                if (obfHostsSent) return;
                try {
                  var cfg = window.__BB_PLAYER__;
                  if (cfg && Array.isArray(cfg.obfHosts) && cfg.obfHosts.length > 0) {
                    obfHostsSent = true;
                    window.__bingeBridge.onObfHosts(JSON.stringify(cfg.obfHosts));
                  }
                } catch (e) {}
              }

              function rankServer(srv) {
                var low = String((srv && (srv.label || srv.name || srv.id)) || "").toLowerCase();
                for (var i = 0; i < priorityOrder.length; i++) {
                  if (low.indexOf(priorityOrder[i]) !== -1) return i;
                }
                return 100;
              }

              function hasRegionalHint(label) {
                return /hindi|tamil|telugu|malayalam|kannada|indian|multi|dual|aldebaran|vega/i.test(String(label || ""));
              }

              async function resolveSequential(maxToTry, regionalFilterOnly) {
                if (failoverProbing || rateLimitedReported || window.__bbHasVerified && !regionalFilterOnly) return;
                failoverProbing = true;
                try {
                  var cfg = window.__BB_PLAYER__;
                  if (!cfg || typeof cfg.resolve !== "function") return;
                  var list = knownServers.slice();
                  var triedThisRun = 0;
                  for (var i = 0; i < list.length; i++) {
                    if (rateLimitedReported) break;
                    if (!regionalFilterOnly && window.__bbHasVerified) break;
                    if (triedThisRun >= maxToTry || probeCount >= maxFailoverProbes) break;
                    var srv = list[i];
                    var srvId = String((srv && (srv.id || srv.source_url || srv.label)) || i);
                    if (resolvedServers[srvId] || !srv || !srv.source_url) continue;
                    if (regionalFilterOnly && !hasRegionalHint(srv.label || srv.name || srv.id)) continue;
                    resolvedServers[srvId] = true;
                    probeCount++;
                    triedThisRun++;
                    try {
                      await cfg.resolve(srv, {});
                    } catch (eSrv) {
                      if (eSrv && (eSrv.rateLimited || eSrv.status === 429)) {
                        reportRateLimit(Number(eSrv.retryAfter || eSrv.retry_after || 0), "resolve_error");
                        break;
                      }
                    }
                  }
                } finally {
                  failoverProbing = false;
                  if (rateLimitedReported) return;
                  try { window.__bingeBridge.onAllProbesDone(); } catch (eDone) {}
                }
              }

              function wrapResolveIfReady() {
                try {
                  reportObfHosts();
                  if (window.Hls && !window.Hls.__zenithPatched) {
                    window.Hls.__zenithPatched = true;
                    try {
                      if (window.Hls.DefaultConfig) {
                        window.Hls.DefaultConfig.autoStartLoad = false;
                      }
                      if (window.Hls.prototype && typeof window.Hls.prototype.startLoad === "function") {
                        window.Hls.prototype.startLoad = function() {};
                      }
                    } catch (eHls) {}
                  }
                  var cfg = window.__BB_PLAYER__;
                  if (!cfg || typeof cfg.resolve !== "function" || cfg.__zenithResolveWrapped) return;
                  cfg.__zenithResolveWrapped = true;
                  var origResolve = cfg.resolve.bind(cfg);
                  cfg.resolve = function(server, info) {
                    var srvId = String((server && (server.id || server.source_url || server.label)) || "sirius");
                    var srvLabel = String((server && (server.label || server.name || server.id)) || "Sirius").trim();
                    resolvedServers[srvId] = true;
                    return origResolve(server, info).then(function(res) {
                      try {
                        if (res && (res.url || (Array.isArray(res.codecs) && res.codecs.length > 0) ||
                            (Array.isArray(res.audios) && res.audios.length > 0))) {
                          window.__bingeBridge.onServerResolved(srvId, srvLabel, JSON.stringify(res));
                          // Only look up at most 1 regional/Indian backup when primary lacks Indian/multi-audio support.
                          if (wantsIndianBackup && !extraBackupStarted && !hasRegionalHint(srvLabel) && knownServers.length > 1) {
                            extraBackupStarted = true;
                            setTimeout(function() { resolveSequential(1, true); }, 120);
                          }
                        } else if (!window.__bbHasVerified && knownServers.length > 1) {
                          setTimeout(function() { resolveSequential(maxFailoverProbes, false); }, 50);
                        }
                      } catch (eRes) {}
                      return res;
                    }, function(err) {
                      if (err && (err.rateLimited || err.status === 429)) {
                        reportRateLimit(Number(err.retryAfter || err.retry_after || 0), "resolve_429");
                      } else if (!window.__bbHasVerified && knownServers.length > 1) {
                        setTimeout(function() { resolveSequential(maxFailoverProbes, false); }, 50);
                      }
                      throw err;
                    });
                  };
                } catch (e) {}
              }

              function hookSecureFetch() {
                try {
                  if (typeof window.BBSecureFetch === "function" && !window.BBSecureFetch.__zenithWrapped) {
                    var origSF = window.BBSecureFetch;
                    var wrappedSF = function(path) {
                      var pStr = String(path || "");
                      if (pStr.indexOf("/api/player/sources") !== -1) {
                        sourcesSeen = true;
                      }
                      var prom = origSF.apply(this, arguments);
                      if (pStr.indexOf("/api/player/sources") !== -1 && prom && typeof prom.then === "function") {
                        prom.then(function(data) {
                          try {
                            if (data && data.status === 429) {
                              reportRateLimit(Number(data.retry_after || data.retryAfter || 0), "sources_429");
                              return;
                            }
                            if (data && Array.isArray(data.servers) && data.servers.length > 0) {
                              knownServers = data.servers.slice().sort(function(a, b) {
                                return rankServer(a) - rankServer(b);
                              });
                            }
                          } catch (eSrc) {}
                        }).catch(function() {});
                      }
                      return prom;
                    };
                    wrappedSF.__zenithWrapped = true;
                    window.BBSecureFetch = wrappedSF;
                  }
                  // Let player.bundle.min.js call /api/player/sources once on its own; only use fallback if idle > 2.5s.
                  if (!sourcesSeen && !window.__bbFallbackTimerSet &&
                      typeof window.BBSecureFetch === "function" &&
                      window.__BB_PLAYER__ && window.__BB_PLAYER__.sourcesUrl) {
                    window.__bbFallbackTimerSet = true;
                    setTimeout(function() {
                      if (!sourcesSeen && !rateLimitedReported && typeof window.BBSecureFetch === "function" &&
                          window.__BB_PLAYER__ && window.__BB_PLAYER__.sourcesUrl) {
                        sourcesSeen = true;
                        window.BBSecureFetch(window.__BB_PLAYER__.sourcesUrl);
                      }
                    }, 2500);
                  }
                } catch (eSF) {}
              }

              window.__bbAdvanceAfterFailure = function(failedId) {
                if (window.__bbHasVerified || rateLimitedReported) return;
                if (failedId) resolvedServers[String(failedId)] = true;
                if (knownServers.length > 0) {
                  setTimeout(function() { resolveSequential(maxFailoverProbes, false); }, 0);
                }
              };

              window.__bbTick = function() {
                try {
                  wrapResolveIfReady();
                  hookSecureFetch();
                  reportObfHosts();

                  if (document.querySelector('iframe[src*="challenges.cloudflare.com"], .cf-turnstile, iframe[src*="hcaptcha"], iframe[src*="recaptcha"]')) {
                    window.__bingeBridge.onBotCheckBlocked("turnstile_or_captcha");
                    return;
                  }

                  var bodyText = document.body ? String(document.body.innerText || "") : "";
                  if (/play limit reached/i.test(bodyText)) {
                    reportRateLimit(parseRetrySecFromText(bodyText), "dom_play_limit");
                    return;
                  }

                  document.querySelectorAll("video, audio").forEach(function(m) {
                    m.muted = true;
                    m.volume = 0;
                    if (window.__bbHasVerified) {
                      try { m.pause(); } catch (ep) {}
                    }
                  });

                  if (!window.__bbWelcomeClicked) {
                    var startBtn = document.querySelector('.pl-welcome-btn, button[data-welcome-play], .pl-center-btn');
                    if (startBtn && startBtn.offsetParent !== null) {
                      window.__bbWelcomeClicked = true;
                      try { startBtn.click(); } catch (ec) {}
                    }
                  }
                } catch (e) {}
              };

              window.__bbTick();
            })();
        """.trimIndent()
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private suspend fun collectSessionViaWebView(
        embedUrl: String,
        baseUrl: String,
        originalLanguage: String?,
        singleServerOnly: Boolean,
        onVerificationHandlerReady: ((verified: Boolean, serverId: String) -> Unit) -> Unit,
        onCookieObserved: (String?) -> Unit,
        onObfHostsObserved: (List<String>) -> Unit,
        onRateLimited: (retryAfterSec: Long, reason: String) -> Unit,
        onServerResolved: (serverId: String, serverLabel: String, payloadJson: String) -> Unit
    ) {
        val appContext = runCatching { ZenithApp.instance.applicationContext }.getOrNull() ?: return
        val mainHandler = Handler(Looper.getMainLooper())

        withTimeoutOrNull(WEBVIEW_TIMEOUT_MS) {
            suspendCancellableCoroutine<Unit> { cont ->
                val finished = AtomicBoolean(false)
                val verifiedStreamFound = AtomicBoolean(false)
                val settlePosted = AtomicBoolean(false)
                val hookInjected = AtomicBoolean(false)
                val installedServiceWorker = AtomicBoolean(false)
                val webViewHolder = arrayOfNulls<WebView>(1)
                val pollRunnableHolder = arrayOfNulls<Runnable>(1)

                fun cleanupAndResume() {
                    if (!finished.compareAndSet(false, true)) return
                    onVerificationHandlerReady { _, _ -> }
                    mainHandler.post {
                        pollRunnableHolder[0]?.let { mainHandler.removeCallbacks(it) }
                        if (installedServiceWorker.compareAndSet(true, false)) {
                            runCatching { ServiceWorkerController.getInstance().setServiceWorkerClient(null) }
                        }
                        runCatching {
                            webViewHolder[0]?.apply {
                                stopLoading()
                                loadUrl("about:blank")
                                removeAllViews()
                                destroy()
                            }
                        }
                        webViewHolder[0] = null
                    }
                    if (cont.isActive) cont.resume(Unit)
                }

                fun scheduleVerifiedSettleOnce() {
                    if (verifiedStreamFound.compareAndSet(false, true) &&
                        settlePosted.compareAndSet(false, true)
                    ) {
                        mainHandler.post {
                            if (!finished.get()) {
                                webViewHolder[0]?.evaluateJavascript(
                                    "try{window.__bbHasVerified=true;document.querySelectorAll('video,audio').forEach(function(m){m.muted=true;m.volume=0;m.pause();});}catch(e){}",
                                    null
                                )
                            }
                        }
                        mainHandler.postDelayed({ cleanupAndResume() }, SECONDARY_SETTLE_WINDOW_MS)
                    }
                }

                onVerificationHandlerReady { verified, serverId ->
                    if (finished.get()) return@onVerificationHandlerReady
                    if (verified) {
                        scheduleVerifiedSettleOnce()
                    } else if (!verifiedStreamFound.get()) {
                        val safeId = com.google.gson.Gson().toJson(serverId)
                        mainHandler.post {
                            if (!finished.get() && !verifiedStreamFound.get()) {
                                webViewHolder[0]?.evaluateJavascript(
                                    "try{window.__bbAdvanceAfterFailure && window.__bbAdvanceAfterFailure($safeId);}catch(e){}",
                                    null
                                )
                            }
                        }
                    }
                }

                val bridge = object {
                    @JavascriptInterface
                    fun onObfHosts(rawJson: String) {
                        if (finished.get() || rawJson.isBlank()) return
                        val hosts = runCatching {
                            JsonParser.parseString(rawJson).asJsonArray.mapNotNull {
                                it.takeIf { p -> p.isJsonPrimitive }?.asString?.trim()
                            }
                        }.getOrDefault(emptyList())
                        if (hosts.isNotEmpty()) {
                            onObfHostsObserved(hosts)
                        }
                    }

                    @JavascriptInterface
                    fun onServerResolved(serverId: String, serverLabel: String, payloadJson: String) {
                        if (finished.get() || payloadJson.isBlank()) return
                        onCookieObserved(runCatching { CookieManager.getInstance().getCookie(embedUrl) }.getOrNull())
                        onServerResolved(serverId, serverLabel, payloadJson)
                    }

                    @JavascriptInterface
                    fun onBotCheckBlocked(reason: String) {
                        Log.w(TAG, "BingeAPI blocked by challenge ($reason) at $embedUrl")
                        cleanupAndResume()
                    }

                    @JavascriptInterface
                    fun onRateLimited(retryAfterSec: Long, reason: String) {
                        onRateLimited(retryAfterSec, reason)
                        cleanupAndResume()
                    }

                    @JavascriptInterface
                    fun onAllProbesDone() {
                        if (verifiedStreamFound.get()) {
                            cleanupAndResume()
                        } else {
                            mainHandler.postDelayed({ cleanupAndResume() }, 1_000L)
                        }
                    }
                }

                val earlyHookJs = buildEmbedHookJs(originalLanguage, singleServerOnly)

                cont.invokeOnCancellation { cleanupAndResume() }

                fun handleInterceptRequest(request: WebResourceRequest?): WebResourceResponse? {
                    val url = request?.url?.toString().orEmpty()
                    if (isBlockedAdOrTrackerUrl(url) || isNonEssentialWebAssetUrl(url)) {
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            ByteArrayInputStream(ByteArray(0))
                        )
                    }
                    return null
                }

                mainHandler.post {
                    if (finished.get()) return@post
                    try {
                        val wv = WebView(appContext).apply {
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                mediaPlaybackRequiresUserGesture = false
                                cacheMode = WebSettings.LOAD_DEFAULT
                                userAgentString = CHROME_USER_AGENT
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                setSupportMultipleWindows(true)
                                javaScriptCanOpenWindowsAutomatically = false
                            }
                            measure(
                                android.view.View.MeasureSpec.makeMeasureSpec(1280, android.view.View.MeasureSpec.EXACTLY),
                                android.view.View.MeasureSpec.makeMeasureSpec(720, android.view.View.MeasureSpec.EXACTLY)
                            )
                            layout(0, 0, 1280, 720)
                            addJavascriptInterface(bridge, "__bingeBridge")
                            webChromeClient = object : WebChromeClient() {
                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: Message?
                                ): Boolean = false
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    return handleInterceptRequest(request) ?: super.shouldInterceptRequest(view, request)
                                }

                                override fun onPageStarted(
                                    view: WebView?,
                                    url: String?,
                                    favicon: android.graphics.Bitmap?
                                ) {
                                    super.onPageStarted(view, url, favicon)
                                    if (!finished.get() && hookInjected.compareAndSet(false, true)) {
                                        view?.evaluateJavascript(earlyHookJs, null)
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    if (!finished.get()) {
                                        view?.evaluateJavascript(earlyHookJs, null)
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    errorCode: Int,
                                    description: String?,
                                    failingUrl: String?
                                ) {
                                    if (failingUrl == embedUrl) {
                                        cleanupAndResume()
                                    }
                                }
                            }
                        }
                        webViewHolder[0] = wv

                        runCatching {
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
                        }

                        runCatching {
                            ServiceWorkerController.getInstance().setServiceWorkerClient(
                                object : ServiceWorkerClient() {
                                    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                                        return handleInterceptRequest(request)
                                    }
                                }
                            )
                            installedServiceWorker.set(true)
                        }

                        val pollRunnable = object : Runnable {
                            override fun run() {
                                if (finished.get()) return
                                webViewHolder[0]?.evaluateJavascript(
                                    "try{window.__bbTick && window.__bbTick();}catch(e){}",
                                    null
                                )
                                if (!finished.get()) {
                                    mainHandler.postDelayed(this, JS_POLL_INTERVAL_MS)
                                }
                            }
                        }
                        pollRunnableHolder[0] = pollRunnable
                        mainHandler.postDelayed(pollRunnable, JS_POLL_INTERVAL_MS)

                        wv.loadUrl(embedUrl, mapOf("Referer" to "${baseUrl.trimEnd('/')}/"))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "WebView init failed for BingeAPI ($embedUrl): ${e.message}")
                        cleanupAndResume()
                    }
                }
            }
        }
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return el.asString?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.intOrZero(key: String): Int {
        val el = get(key) ?: return 0
        if (!el.isJsonPrimitive) return 0
        return runCatching { el.asInt }.getOrDefault(0)
    }
}
