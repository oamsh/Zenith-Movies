package com.oam.zenithmovies.data.provider

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.webkit.JavascriptInterface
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.Source
import okio.buffer
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Native provider for VidSrc.mov (`https://vidsrc.mov` -> `https://vidsrc.sh`).
 *
 * Flow:
 * 1. Resolves the active wrapper host (`vidsrc.sh`, or discovers rotated iframe host from
 *    `vidsrc.mov/embed/...`) and calls `/vs_src.php` to obtain the landing player URL.
 * 2. Fetches landing `CFG` + `metaApi` + `playerUrl` `CONFIG` in parallel to collect
 *    `stream_urls_api_host`, single-use `apiToken`, `imdb_id`, `file_name`, and `default_subs`.
 * 3. Fetches `&stream_urls` and decrypts ChaCha20 WASM-protected payloads (`vs.wasm_url` / `vs.wasm`)
 *    inside a tiny, network-isolated offscreen WASM evaluator.
 * 4. Mints one `/generate.php` token per stream host, validates master/child HLS chains through
 *    [createMediaInterceptor] (which transparently stamps `?token=` and strips `/staticp/...jpg`
 *    prepended JPEG bytes on the fly), and merges embedded + Stremio/OpenSubtitles captions.
 */
object VidSrcMovProvider {

    private const val TAG = "VidSrcMovProvider"
    const val PROVIDER_ID = "vidsrc_mov"
    const val PROVIDER_NAME = "VidSrc.mov"

    internal const val DEFAULT_BASE_URL = "https://vidsrc.mov"
    internal const val DEFAULT_WRAPPER_URL = "https://vidsrc.sh"
    private const val DEFAULT_STREMIO_SUB_BASE = "https://opensubtitles-v3.strem.io"
    private const val CHROME_USER_AGENT = UserAgent.MODERN_MOBILE_CHROME

    private const val TOKEN_TTL_MS = 18 * 60_000L
    private const val POOL_HOST_CACHE_TTL_MS = 15 * 60_000L
    private const val WASM_CACHE_TTL_MS = 10 * 60_000L
    private const val MAX_WASM_CACHE = 4
    private const val MAX_PHOTO_OFFSET_BYTES = 50_000_000L
    private const val WASM_EVAL_TIMEOUT_MS = 6_000L
    private const val MAX_SUBS_PER_LANGUAGE = 3

    private val STATIC_PL_RE = Regex("""/pl/[A-Za-z0-9_-]{40,160}(?:/master\.m3u8)?/?$""")
    private val ADAPTIVE_PL_RE = Regex("""/pla/[A-Za-z0-9_-]{40,160}/master\.m3u8$""")
    private val PLP_RE = Regex("""/plp/[A-Za-z0-9_-]{40,160}(?:/[0-9a-fA-F]{32})?/?$""")
    private val STATICP_RE = Regex(
        """/staticp/([0-9a-f]{32})/[0-9a-f]{32}/[A-Za-z0-9_-]{22}-([0-9a-f]{1,10})\.jpg$""",
        RegexOption.IGNORE_CASE
    )
    private val SA_PATH_RE = Regex("""/sa/[A-Za-z0-9_-]{20,}/""")
    private val TOKEN_REQUIRED_CHILD_RE = Regex("""/(?:pl|pla|plp)/[A-Za-z0-9_-]{40,160}/""")

    private val CFG_JSON_REGEX = Regex("""window\.CFG\s*=\s*(\{[\s\S]*?\})\s*;""")
    private val CONFIG_JSON_REGEX = Regex("""window\.CONFIG\s*=\s*(\{[\s\S]*?\})\s*;""")
    private val IFRAME_SRC_REGEX = Regex("""<iframe[^>]+src=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)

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

    internal data class HostTokenEntry(
        val token: String,
        val genToken: String,
        val playerOrigin: String,
        val obtainedAtMs: Long
    )

    private data class CachedWasmBytes(
        val bytes: ByteArray,
        val cachedAtMs: Long
    )

    private val hostTokens = ConcurrentHashMap<String, HostTokenEntry>()
    private val wasmCache = ConcurrentHashMap<String, CachedWasmBytes>()
    private val knownVidSrcHosts = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var discoveredWrapperUrl: String? = null

    @Volatile
    private var cachedPoolApiHost: String? = null

    @Volatile
    private var cachedPoolApiHostAtMs: Long = 0L

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var baseUrlOverrideForTest: String? = null

    @Volatile
    internal var wrapperUrlOverrideForTest: String? = null

    @Volatile
    internal var stremioSubBaseOverrideForTest: String? = null

    @Volatile
    internal var wasmDecryptOverrideForTest:
        (suspend (windowKey: String, wasmBytes: ByteArray, encryptedBase64: String) -> List<String>)? = null

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        baseUrlOverrideForTest = null
        wrapperUrlOverrideForTest = null
        stremioSubBaseOverrideForTest = null
        wasmDecryptOverrideForTest = null
        extractionOverrideForTest = null
        discoveredWrapperUrl = null
        cachedPoolApiHost = null
        cachedPoolApiHostAtMs = 0L
        hostTokens.clear()
        wasmCache.clear()
        knownVidSrcHosts.clear()
    }

    internal fun isKnownVidSrcHost(host: String?): Boolean {
        val clean = host?.trim()?.lowercase(Locale.US).orEmpty()
        return clean.isNotBlank() && knownVidSrcHosts.contains(clean)
    }

    private fun activePoolHostOrNull(): String? {
        val host = cachedPoolApiHost ?: return null
        if (System.currentTimeMillis() - cachedPoolApiHostAtMs > POOL_HOST_CACHE_TTL_MS) {
            cachedPoolApiHost = null
            return null
        }
        return host
    }

    private fun recordPoolHost(host: String?) {
        val clean = host?.trim()?.takeIf { it.isNotBlank() } ?: return
        cachedPoolApiHost = clean
        cachedPoolApiHostAtMs = System.currentTimeMillis()
        knownVidSrcHosts.add(clean.lowercase(Locale.US))
    }

    private val httpClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .dns(com.oam.zenithmovies.core.network.AntiCensorshipDns.dualStackIpv6FirstDns)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(createMediaInterceptor())
            .build()
    }

    private val tokenRefreshClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .dns(com.oam.zenithmovies.core.network.AntiCensorshipDns.dualStackIpv6FirstDns)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: httpClient

    private fun activeSiteBaseUrl(): String =
        (baseUrlOverrideForTest
            ?: ProviderCloudSupport.getDynamicUrl(PROVIDER_ID, DEFAULT_BASE_URL, activeClient()))
            .trimEnd('/')

    private fun activeWrapperBaseUrl(): String =
        (wrapperUrlOverrideForTest
            ?: discoveredWrapperUrl
            ?: ProviderCloudSupport.getDynamicUrl("vidsrc_mov_wrapper", DEFAULT_WRAPPER_URL, activeClient()))
            .trimEnd('/')

    internal fun buildSiteEmbedUrl(
        siteBase: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): String {
        val clean = siteBase.trimEnd('/')
        return if (isTv) {
            "$clean/embed/tv/$tmdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}"
        } else {
            "$clean/embed/movie/$tmdbId"
        }
    }

    internal fun buildVsSrcApiUrl(
        wrapperBase: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): String {
        val clean = wrapperBase.trimEnd('/')
        return if (isTv) {
            "$clean/vs_src.php?type=tv&id=$tmdbId&season=${season.coerceAtLeast(1)}&episode=${episode.coerceAtLeast(1)}"
        } else {
            "$clean/vs_src.php?type=movie&id=$tmdbId"
        }
    }

    /**
     * Parses prepended JPEG byte count from VidSrc `/staticp/<ck>/<q>/<code>-<hex>.jpg` paths
     * matching `parseInt(hex, 16) - parseInt(ck.slice(0, 7), 16)`.
     */
    internal fun parsePhotoOffsetBytes(urlOrPath: String): Long {
        val cleanPath = urlOrPath.substringBefore('?').substringBefore('#')
        val m = STATICP_RE.find(cleanPath) ?: return 0L
        val ckPrefix = m.groupValues[1].take(7).toLongOrNull(16) ?: return 0L
        val encodedLen = m.groupValues[2].toLongOrNull(16) ?: return 0L
        val cut = encodedLen - ckPrefix
        return if (cut in 1L until MAX_PHOTO_OFFSET_BYTES) cut else 0L
    }

    internal fun isVidSrcTokenizedPath(urlOrPath: String): Boolean {
        val path = urlOrPath.substringBefore('?').substringBefore('#')
        return STATIC_PL_RE.containsMatchIn(path) ||
            ADAPTIVE_PL_RE.containsMatchIn(path) ||
            PLP_RE.containsMatchIn(path) ||
            STATICP_RE.containsMatchIn(path) ||
            TOKEN_REQUIRED_CHILD_RE.containsMatchIn(path) ||
            SA_PATH_RE.containsMatchIn(path)
    }

    internal fun stampTokenOnUrl(url: String, token: String, overwrite: Boolean = false): String {
        if (token.isBlank()) return url
        val parsed = url.toHttpUrlOrNull() ?: return url
        if (!overwrite && (!parsed.queryParameter("token").isNullOrBlank() ||
            !parsed.queryParameter("cast_token").isNullOrBlank())
        ) {
            return url
        }
        return parsed.newBuilder()
            .setQueryParameter("token", token)
            .build()
            .toString()
    }

    internal fun originOf(url: String): String? {
        val http = url.toHttpUrlOrNull() ?: return null
        val portSuffix = if ((http.scheme == "http" && http.port != 80) ||
            (http.scheme == "https" && http.port != 443)
        ) {
            ":${http.port}"
        } else {
            ""
        }
        return "${http.scheme}://${http.host.lowercase(Locale.US)}$portSuffix"
    }

    internal fun registerHostToken(
        streamOrigin: String,
        token: String,
        genToken: String,
        playerOrigin: String
    ) {
        if (streamOrigin.isBlank() || token.isBlank()) return
        streamOrigin.toHttpUrlOrNull()?.host?.lowercase(Locale.US)?.let { knownVidSrcHosts.add(it) }
        hostTokens[streamOrigin.lowercase(Locale.US)] = HostTokenEntry(
            token = token,
            genToken = genToken,
            playerOrigin = playerOrigin,
            obtainedAtMs = System.currentTimeMillis()
        )
    }

    private fun refreshHostTokenSync(origin: String, entry: HostTokenEntry): String? {
        if (entry.genToken.isBlank()) return null
        val url = "$origin/generate.php?api_token=${URLEncoder.encode(entry.genToken, "UTF-8")}"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", CHROME_USER_AGENT)
            .apply {
                if (entry.playerOrigin.isNotBlank()) {
                    header("Origin", entry.playerOrigin)
                    header("Referer", "${entry.playerOrigin}/")
                }
            }
            .build()
        return runCatching {
            tokenRefreshClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val raw = resp.body?.string().orEmpty()
                parseGenerateTokenResponse(raw)?.also { fresh ->
                    registerHostToken(origin, fresh, entry.genToken, entry.playerOrigin)
                }
            }
        }.getOrNull()
    }

    private fun parseByteRangeHeader(rawRange: String?): Pair<Long, Long?>? {
        val raw = rawRange?.trim() ?: return null
        val m = Regex("""^bytes=(\d+)-(\d*)$""", RegexOption.IGNORE_CASE).matchEntire(raw) ?: return null
        val start = m.groupValues[1].toLongOrNull() ?: return null
        val end = m.groupValues[2].takeIf { it.isNotEmpty() }?.toLongOrNull()
        if (end != null && end < start) return null
        return start to end
    }

    private fun rewriteShiftedContentRange(rawHeader: String?, cut: Long): String? {
        val raw = rawHeader?.trim() ?: return null
        val m = Regex("""^bytes\s+(\d+)-(\d+)/(\d+|\*)$""", RegexOption.IGNORE_CASE).matchEntire(raw)
            ?: return null
        val start = ((m.groupValues[1].toLongOrNull() ?: return null) - cut).coerceAtLeast(0L)
        val end = ((m.groupValues[2].toLongOrNull() ?: return null) - cut).coerceAtLeast(start)
        val totalStr = m.groupValues[3]
        val newTotal = if (totalStr == "*") {
            "*"
        } else {
            val t = totalStr.toLongOrNull() ?: return null
            ((t - cut).coerceAtLeast(end + 1L)).toString()
        }
        return "bytes $start-$end/$newTotal"
    }

    private class LeadingByteStripSource(
        delegate: Source,
        private var bytesToSkip: Long
    ) : ForwardingSource(delegate) {
        private val discardBuf = Buffer()

        override fun read(sink: Buffer, byteCount: Long): Long {
            while (bytesToSkip > 0L) {
                discardBuf.clear()
                val step = min(bytesToSkip, 32768L)
                val skipped = super.read(discardBuf, step)
                if (skipped == -1L) return -1L
                bytesToSkip -= skipped
            }
            return super.read(sink, byteCount)
        }
    }

    /**
     * Streaming OkHttp interceptor shared between [VidSrcMovProvider] probing and
     * [com.oam.zenithmovies.streaming.player.NativePlayerEngine] / download playback:
     * 1. Stamps active `/generate.php` `?token=` onto token-less `/plp/`, `/pla/`, `/pl/`, `/sa/`,
     *    and `/staticp/` requests (and transparently refreshes once on `403` when `genToken` is held).
     * 2. Strips the leading JPEG photo header bytes (`parsePhotoOffsetBytes`) from `/staticp/...jpg`
     *    TS segments on the fly via [LeadingByteStripSource] or shifted `Range` offsets so Media3
     *    sees clean `0x47` MPEG-TS bytes and accurate `video/mp2t` / `Content-Length` headers.
     */
    fun createMediaInterceptor(): Interceptor = Interceptor { chain ->
        val origReq = chain.request()
        val origUrl = origReq.url.toString()
        val origin = originOf(origUrl)
        val isTokenPath = isVidSrcTokenizedPath(origUrl)
        val cut = parsePhotoOffsetBytes(origUrl)

        var effectiveUrl = origUrl
        if (isTokenPath && origin != null) {
            val entry = hostTokens[origin]
            if (entry != null) {
                val now = System.currentTimeMillis()
                val activeToken = if (now - entry.obtainedAtMs > TOKEN_TTL_MS &&
                    httpClientOverrideForTest == null
                ) {
                    refreshHostTokenSync(origin, entry) ?: entry.token
                } else {
                    entry.token
                }
                effectiveUrl = stampTokenOnUrl(origUrl, activeToken, overwrite = true)
            }
        }

        val parsedRange = if (cut > 0L) parseByteRangeHeader(origReq.header("Range")) else null
        fun buildTargetRequest(targetUrl: String): Request {
            val needModify = targetUrl != origUrl || parsedRange != null
            if (!needModify) return origReq
            val b = origReq.newBuilder().url(targetUrl)
            if (parsedRange != null) {
                val (reqStart, reqEnd) = parsedRange
                val shiftedStart = cut + reqStart
                val shiftedRange = if (reqEnd != null) {
                    "bytes=$shiftedStart-${cut + reqEnd}"
                } else {
                    "bytes=$shiftedStart-"
                }
                b.header("Range", shiftedRange)
            }
            return b.build()
        }

        var response = chain.proceed(buildTargetRequest(effectiveUrl))
        if ((response.code == 401 || response.code == 403) &&
            isTokenPath &&
            origin != null &&
            httpClientOverrideForTest == null
        ) {
            val entry = hostTokens[origin]
            val refreshed = entry?.let { refreshHostTokenSync(origin, it) }
            if (!refreshed.isNullOrBlank()) {
                val retriedBase = origReq.url.newBuilder().removeAllQueryParameters("token").build().toString()
                val retriedUrl = stampTokenOnUrl(retriedBase, refreshed, overwrite = true)
                if (retriedUrl != effectiveUrl) {
                    response.close()
                    response = chain.proceed(buildTargetRequest(retriedUrl))
                }
            }
        }

        if (cut <= 0L || !response.isSuccessful) {
            return@Interceptor response
        }

        val body = response.body ?: return@Interceptor response
        val tsMime = "video/mp2t".toMediaType()
        if (parsedRange != null && response.code == 206) {
            val shiftedContentRange = rewriteShiftedContentRange(response.header("Content-Range"), cut)
            val b = response.newBuilder()
                .header("Content-Type", "video/mp2t")
                .body(body.source().asResponseBody(tsMime, body.contentLength()))
            if (shiftedContentRange != null) {
                b.header("Content-Range", shiftedContentRange)
            }
            return@Interceptor b.build()
        }

        val skipAmount = cut + (parsedRange?.first ?: 0L)
        val origLen = body.contentLength()
        val strippedLen = if (origLen >= skipAmount) origLen - skipAmount else -1L
        val strippedSource = LeadingByteStripSource(body.source(), skipAmount).buffer()
        val b = response.newBuilder()
            .header("Content-Type", "video/mp2t")
            .body(strippedSource.asResponseBody(tsMime, strippedLen))
        if (strippedLen >= 0L) {
            b.header("Content-Length", strippedLen.toString())
        } else {
            b.removeHeader("Content-Length")
        }
        b.build()
    }

    internal fun parseGenerateTokenResponse(rawText: String): String? {
        val trimmed = rawText.trim()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            val el = runCatching { JsonParser.parseString(trimmed) }.getOrNull() ?: return null
            if (el.isJsonPrimitive) return el.asString?.trim()?.takeIf { it.isNotEmpty() }
            if (el.isJsonObject) {
                val obj = el.asJsonObject
                for (k in listOf("token", "data", "string", "result")) {
                    obj.stringOrNull(k)?.let { return it }
                }
            }
            return null
        }
        return if (!trimmed.startsWith("<")) trimmed else null
    }

    internal fun parseCfgJson(landingHtml: String): JsonObject? {
        val match = CFG_JSON_REGEX.find(landingHtml) ?: return null
        return runCatching { JsonParser.parseString(match.groupValues[1]).asJsonObject }.getOrNull()
    }

    internal fun parsePlayerConfigJson(playerHtml: String): JsonObject? {
        val match = CONFIG_JSON_REGEX.find(playerHtml) ?: return null
        return runCatching { JsonParser.parseString(match.groupValues[1]).asJsonObject }.getOrNull()
    }

    internal fun buildStreamApiUrl(
        configObj: JsonObject,
        poolHost: String?,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): String? {
        val directApi = configObj.stringOrNull("api")
        val rawUrl = when {
            !directApi.isNullOrBlank() -> directApi
            else -> {
                val base = configObj.stringOrNull("streamBase") ?: return null
                val sep = if (base.contains('?')) '&' else '?'
                if (isTv) {
                    "$base${sep}season=${season.coerceAtLeast(1)}&episode=${episode.coerceAtLeast(1)}&stream_urls"
                } else {
                    "$base${sep}stream_urls"
                }
            }
        }
        val parsed = rawUrl.toHttpUrlOrNull() ?: return null
        val builder = parsed.newBuilder()
        if (!poolHost.isNullOrBlank()) {
            builder.host(poolHost.trim())
        }
        configObj.stringOrNull("apiToken")?.let { token ->
            builder.setQueryParameter("api_token", token)
        }
        return builder.build().toString()
    }

    internal fun swapUrlHost(url: String, targetHost: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return url
        return parsed.newBuilder().host(targetHost.trim()).build().toString()
    }

    internal fun parseDefaultSubtitles(root: JsonObject?, baseOrigin: String): List<SubtitleItem> {
        if (root == null) return emptyList()
        val arr = (root.get("default_subs")
            ?: root.getAsJsonObject("data")?.get("default_subs"))
            ?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val out = ArrayList<SubtitleItem>()
        for (el in arr) {
            when {
                el.isJsonPrimitive -> {
                    val u = HlsManifestInspectHelper.resolveRelativeUri(el.asString.orEmpty(), baseOrigin)
                    HlsManifestInspectHelper.buildSubtitleItem(
                        url = u,
                        language = "en",
                        label = "Default Subtitle",
                        source = SubtitleSource.SERVER
                    )?.let(out::add)
                }
                el.isJsonObject -> {
                    val obj = el.asJsonObject
                    val rawUrl = obj.stringOrNull("url")
                        ?: obj.stringOrNull("file")
                        ?: obj.stringOrNull("src")
                        ?: obj.stringOrNull("vtt")
                        ?: continue
                    val absUrl = HlsManifestInspectHelper.resolveRelativeUri(rawUrl, baseOrigin)
                    val lang = obj.stringOrNull("srclang")
                        ?: obj.stringOrNull("lang")
                        ?: obj.stringOrNull("language")
                        ?: obj.stringOrNull("label")
                        ?: obj.stringOrNull("name")
                        ?: "en"
                    val label = obj.stringOrNull("label")
                        ?: obj.stringOrNull("name")
                        ?: obj.stringOrNull("display")
                        ?: lang
                    HlsManifestInspectHelper.buildSubtitleItem(
                        url = absUrl,
                        language = lang,
                        label = label,
                        source = SubtitleSource.SERVER
                    )?.let(out::add)
                }
            }
        }
        return rankSubtitles(out)
    }

    internal fun parseStremioSubtitles(rawJson: String?): List<SubtitleItem> {
        if (rawJson.isNullOrBlank()) return emptyList()
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val arr = root.getAsJsonArray("subtitles") ?: return emptyList()
        val out = ArrayList<SubtitleItem>()
        for (el in arr) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val url = obj.stringOrNull("url") ?: continue
            if (!url.startsWith("http", ignoreCase = true)) continue
            val rawLang = obj.stringOrNull("lang") ?: "eng"
            val normLang = normalizeLangCode(rawLang)
            val display = AudioLanguageDetector.getDisplayLanguage(normLang).ifBlank { normLang.uppercase(Locale.US) }
            val extraLabel = obj.stringOrNull("MovieReleaseName")
                ?: obj.stringOrNull("SubFileName")
            val fullLabel = if (!extraLabel.isNullOrBlank() && !display.equals(extraLabel, ignoreCase = true)) {
                "$display · ${extraLabel.take(40)}"
            } else {
                display
            }
            out.add(
                SubtitleItem(
                    url = url,
                    language = normLang,
                    label = fullLabel,
                    mimeType = HlsManifestInspectHelper.inferSubtitleMimeType(url),
                    source = SubtitleSource.SERVER
                )
            )
        }
        return rankSubtitles(out)
    }

    internal fun normalizeLangCode(raw: String): String {
        val clean = raw.trim().lowercase(Locale.US)
        val extra = when (clean) {
            "eng" -> "en"
            "hin" -> "hi"
            "tam" -> "ta"
            "tel" -> "te"
            "mal" -> "ml"
            "kan" -> "kn"
            "ben" -> "bn"
            "pan" -> "pa"
            "mar" -> "mr"
            "fre", "fra" -> "fr"
            "ger", "deu" -> "de"
            "spa" -> "es"
            "por", "pob" -> "pt"
            "ita" -> "it"
            "ara" -> "ar"
            "rus" -> "ru"
            "jpn" -> "ja"
            "kor" -> "ko"
            "chi", "zho", "zht" -> "zh"
            "ind" -> "id"
            "tur" -> "tr"
            "vie" -> "vi"
            else -> null
        }
        return extra ?: AudioLanguageDetector.normalizeLanguageCode(clean)
    }

    internal fun rankSubtitles(items: List<SubtitleItem>): List<SubtitleItem> {
        if (items.isEmpty()) return emptyList()
        val sorted = items.distinctBy { it.url }.sortedWith(
            compareBy<SubtitleItem> { SUB_LANGUAGE_PRIORITY[it.language.orEmpty()] ?: 50 }
                .thenBy { it.label?.lowercase(Locale.US).orEmpty() }
        )
        val perLangCount = HashMap<String, Int>()
        return sorted.filter { sub ->
            val langKey = sub.language ?: "und"
            val count = perLangCount.getOrDefault(langKey, 0)
            if (count >= MAX_SUBS_PER_LANGUAGE) false
            else {
                perLangCount[langKey] = count + 1
                true
            }
        }
    }

    internal fun resolveAudioMetadata(
        manifestLangs: List<String>,
        fileNameHint: String?,
        originalLanguage: String?
    ): Triple<String, List<String>, Boolean> {
        val langs = LinkedHashSet<String>()
        manifestLangs.forEach { code ->
            if (code.isNotBlank()) langs.add(AudioLanguageDetector.normalizeLanguageCode(code))
        }
        if (!fileNameHint.isNullOrBlank()) {
            AudioLanguageDetector.detectLanguages(fileNameHint).forEach { langs.add(it) }
        }
        val origNorm = originalLanguage?.trim()?.takeIf { it.isNotBlank() }?.let {
            AudioLanguageDetector.normalizeLanguageCode(it)
        }
        val hasDualKeyword = !fileNameHint.isNullOrBlank() && AudioLanguageDetector.isMultiAudio(fileNameHint)
        if (langs.isEmpty() && origNorm != null) {
            langs.add(origNorm)
        }
        if (langs.isEmpty()) langs.add("en")
        val langList = langs.toList()
        val isMulti = langList.size > 1 || hasDualKeyword
        val audioInfo = if (isMulti) {
            AudioLanguageDetector.buildAudioBadge(langList, fileNameHint.orEmpty())
        } else {
            AudioLanguageDetector.getDisplayLanguage(langList.first())
        }
        return Triple(audioInfo, langList, isMulti)
    }

    private object WasmDecryptor {
        private const val ORIGIN = "https://vidsrc-wasm.invalid/"
        private val initMutex = Mutex()
        private val mainHandler = Handler(Looper.getMainLooper())
        private val pending = ConcurrentHashMap<String, CompletableDeferred<String>>()

        @Volatile
        private var webView: WebView? = null

        @Volatile
        private var readyDeferred: CompletableDeferred<Unit> = CompletableDeferred()

        private val HTML = """
            <!DOCTYPE html><html><head><meta charset="utf-8">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline' 'unsafe-eval' 'wasm-unsafe-eval'; connect-src 'none';">
            </head><body><script>
            (function(){
              var mods = {};
              function b64ToU8(b64){
                var bin = atob(b64), u = new Uint8Array(bin.length);
                for (var i = 0; i < bin.length; i++) u[i] = bin.charCodeAt(i);
                return u;
              }
              window.__vsWasmDecrypt = async function(reqId, wKey, wasmB64, encB64){
                try {
                  var mod = mods[wKey];
                  if (!mod) {
                    var bytes = b64ToU8(wasmB64);
                    mod = await WebAssembly.compile(bytes);
                    mods[wKey] = mod;
                  }
                  var inst = await WebAssembly.instantiate(mod, {});
                  var ex = inst.exports;
                  var enc = b64ToU8(encB64);
                  var ptr = ex.alloc(enc.length);
                  new Uint8Array(ex.memory.buffer, ptr, enc.length).set(enc);
                  var outLen = ex.decrypt(ptr, enc.length);
                  var txt = new TextDecoder().decode(new Uint8Array(ex.memory.buffer, ptr + 12, outLen));
                  window.__vsWasmBridge.onResult(reqId, txt, "");
                } catch (e) {
                  window.__vsWasmBridge.onResult(reqId, "", String((e && e.message) || e || "wasm_error"));
                }
              };
              try { window.__vsWasmBridge.onReady(); } catch(e){}
            })();
            </script></body></html>
        """.trimIndent()

        private class Bridge {
            @JavascriptInterface
            fun onReady() {
                readyDeferred.complete(Unit)
            }

            @JavascriptInterface
            fun onResult(reqId: String, plainText: String, errorMsg: String) {
                val def = pending.remove(reqId) ?: return
                if (errorMsg.isNotBlank()) {
                    def.completeExceptionally(IllegalStateException(errorMsg))
                } else {
                    def.complete(plainText)
                }
            }
        }

        @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
        fun prewarmAsync() {
            if (webView != null && readyDeferred.isCompleted) return
            runCatching {
                val ctx = ZenithApp.instance.applicationContext
                mainHandler.post {
                    if (webView != null) return@post
                    try {
                        val newReady = CompletableDeferred<Unit>()
                        readyDeferred = newReady
                        val wv = WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            addJavascriptInterface(Bridge(), "__vsWasmBridge")
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val u = request?.url?.toString().orEmpty()
                                    return if (u == ORIGIN) null
                                    else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                }
                            }
                        }
                        webView = wv
                        wv.loadDataWithBaseURL(ORIGIN, HTML, "text/html", "utf-8", null)
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
        private suspend fun ensureReady() {
            if (webView != null && readyDeferred.isCompleted) return
            initMutex.withLock {
                if (webView != null && readyDeferred.isCompleted) return@withLock
                val ctx = ZenithApp.instance.applicationContext
                val newReady = CompletableDeferred<Unit>()
                readyDeferred = newReady
                val created = CompletableDeferred<Unit>()
                mainHandler.post {
                    try {
                        webView?.destroy()
                        val wv = WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            addJavascriptInterface(Bridge(), "__vsWasmBridge")
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val u = request?.url?.toString().orEmpty()
                                    return if (u == ORIGIN) null
                                    else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                }
                            }
                        }
                        webView = wv
                        wv.loadDataWithBaseURL(ORIGIN, HTML, "text/html", "utf-8", null)
                        created.complete(Unit)
                    } catch (t: Throwable) {
                        created.completeExceptionally(t)
                    }
                }
                created.await()
                withTimeout(WASM_EVAL_TIMEOUT_MS) { newReady.await() }
            }
        }

        suspend fun decrypt(windowKey: String, wasmBytes: ByteArray, encryptedBase64: String): List<String> {
            ensureReady()
            val reqId = UUID.randomUUID().toString().replace("-", "")
            val def = CompletableDeferred<String>()
            pending[reqId] = def
            val gson = com.google.gson.Gson()
            val wasmB64 = Base64.encodeToString(wasmBytes, Base64.NO_WRAP)
            val jsCall = buildString {
                append("window.__vsWasmDecrypt(")
                append(gson.toJson(reqId)).append(',')
                append(gson.toJson(windowKey)).append(',')
                append(gson.toJson(wasmB64)).append(',')
                append(gson.toJson(encryptedBase64))
                append(");")
            }
            mainHandler.post {
                val wv = webView
                if (wv == null) {
                    pending.remove(reqId)?.completeExceptionally(IllegalStateException("WASM WebView destroyed"))
                } else {
                    wv.evaluateJavascript(jsCall, null)
                }
            }
            return try {
                val txt = withTimeout(WASM_EVAL_TIMEOUT_MS) { def.await() }
                txt.lineSequence().map { it.trim() }.filter { it.startsWith("http", ignoreCase = true) }.toList()
            } finally {
                pending.remove(reqId)
            }
        }
    }

    private suspend fun getWasmBytes(client: OkHttpClient, windowKey: String, wasmUrl: String): ByteArray? {
        val now = System.currentTimeMillis()
        wasmCache[windowKey]?.let { entry ->
            if (now - entry.cachedAtMs <= WASM_CACHE_TTL_MS) return entry.bytes
            wasmCache.remove(windowKey)
        }
        val res = HlsManifestInspectHelper.executeHttp(
            client = client,
            url = wasmUrl,
            headers = mapOf("User-Agent" to CHROME_USER_AGENT),
            timeoutMs = 5_000L,
            maxBodyBytes = 256 * 1024
        ) ?: return null
        if (res.code !in 200..299 || res.rawBytes.size < 8) return null
        if (wasmCache.size >= MAX_WASM_CACHE) {
            wasmCache.keys.firstOrNull()?.let { wasmCache.remove(it) }
        }
        wasmCache[windowKey] = CachedWasmBytes(res.rawBytes, now)
        return res.rawBytes
    }

    private suspend fun decryptStreamUrls(
        client: OkHttpClient,
        apiJson: JsonObject
    ): List<String> {
        val dataObj = apiJson.getAsJsonObject("data") ?: return emptyList()
        val rawEl = dataObj.get("stream_urls") ?: return emptyList()
        if (rawEl.isJsonArray) {
            return rawEl.asJsonArray.mapNotNull { el ->
                el.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
            }
        }
        if (!rawEl.isJsonPrimitive) return emptyList()
        val encB64 = rawEl.asString?.trim().orEmpty()
        if (encB64.isBlank()) return emptyList()

        val vsObj = apiJson.getAsJsonObject("vs") ?: return emptyList()
        val wKey = vsObj.get("w")?.takeIf { it.isJsonPrimitive }?.asString ?: "default"
        val inlineWasm = vsObj.stringOrNull("wasm")
        val wasmUrl = vsObj.stringOrNull("wasm_url")
        val wasmBytes = when {
            !inlineWasm.isNullOrBlank() -> runCatching { Base64.decode(inlineWasm, Base64.DEFAULT) }.getOrNull()
            !wasmUrl.isNullOrBlank() -> getWasmBytes(client, wKey, wasmUrl)
            else -> null
        } ?: return emptyList()

        return runCatching {
            val override = wasmDecryptOverrideForTest
            if (override != null) {
                override(wKey, wasmBytes, encB64)
            } else {
                WasmDecryptor.decrypt(wKey, wasmBytes, encB64)
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            Log.w(TAG, "Failed decrypting stream_urls via WASM: ${err.message}")
        }.getOrDefault(emptyList())
    }

    private suspend fun fetchLandingSrc(
        client: OkHttpClient,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): Pair<String, String>? {
        val wrapper = activeWrapperBaseUrl()
        val primaryApi = buildVsSrcApiUrl(wrapper, tmdbId, isTv, season, episode)
        val primaryHeaders = mapOf(
            "User-Agent" to CHROME_USER_AGENT,
            "Referer" to "$wrapper/"
        )
        val r1 = HlsManifestInspectHelper.executeHttp(
            client = client,
            url = primaryApi,
            headers = primaryHeaders,
            timeoutMs = 5_000L
        )
        val primarySrc = r1?.takeIf { it.code in 200..299 }?.body?.let { body ->
            runCatching { JsonParser.parseString(body).asJsonObject.stringOrNull("src") }.getOrNull()
        }
        if (!primarySrc.isNullOrBlank()) {
            return primarySrc to wrapper
        }

        // Wrapper domain rotated? Discover current iframe host directly from vidsrc.mov/embed/...
        val siteBase = activeSiteBaseUrl()
        val siteUrl = buildSiteEmbedUrl(siteBase, tmdbId, isTv, season, episode)
        val siteRes = HlsManifestInspectHelper.executeHttp(
            client = client,
            url = siteUrl,
            headers = mapOf("User-Agent" to CHROME_USER_AGENT, "Referer" to "$siteBase/"),
            timeoutMs = 5_000L
        ) ?: return null
        val iframeUrl = IFRAME_SRC_REGEX.find(siteRes.body)?.groupValues?.getOrNull(1) ?: return null
        val discoveredOrigin = originOf(iframeUrl) ?: return null
        if (!discoveredOrigin.equals(wrapper, ignoreCase = true) && wrapperUrlOverrideForTest == null) {
            discoveredWrapperUrl = discoveredOrigin
        }
        val retryApi = buildVsSrcApiUrl(discoveredOrigin, tmdbId, isTv, season, episode)
        val retryRes = HlsManifestInspectHelper.executeHttp(
            client = client,
            url = retryApi,
            headers = mapOf("User-Agent" to CHROME_USER_AGENT, "Referer" to iframeUrl),
            timeoutMs = 5_000L
        ) ?: return null
        val retrySrc = runCatching {
            JsonParser.parseString(retryRes.body).asJsonObject.stringOrNull("src")
        }.getOrNull() ?: return null
        return retrySrc to discoveredOrigin
    }

    suspend fun extractStreams(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        imdbId: String? = null,
        originalLanguage: String? = null,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (tmdbId <= 0) return@withContext emptyList()
        extractionOverrideForTest?.let { override ->
            val mocked = override(tmdbId, title, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        val client = activeClient()
        val safeSeason = season.coerceAtLeast(1)
        val safeEpisode = episode.coerceAtLeast(1)
        val suppliedImdb = imdbId?.trim()?.takeIf { it.startsWith("tt") }

        if (wasmDecryptOverrideForTest == null) {
            WasmDecryptor.prewarmAsync()
        }

        coroutineScope {
            val earlyStremioJob = if (!suppliedImdb.isNullOrBlank()) {
                async {
                    fetchStremioSubtitles(client, suppliedImdb, isTv, safeSeason, safeEpisode)
                }
            } else {
                null
            }

            val (landingUrl, wrapperOrigin) = fetchLandingSrc(client, tmdbId, isTv, safeSeason, safeEpisode)
                ?: return@coroutineScope emptyList()
            val playerOrigin = originOf(landingUrl) ?: return@coroutineScope emptyList()

            val landRes = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = landingUrl,
                headers = mapOf("User-Agent" to CHROME_USER_AGENT, "Referer" to "$wrapperOrigin/"),
                timeoutMs = 5_000L
            ) ?: return@coroutineScope emptyList()
            val cfgObj = parseCfgJson(landRes.body) ?: return@coroutineScope emptyList()
            val metaApi = cfgObj.stringOrNull("metaApi")
            val playerRel = cfgObj.stringOrNull("playerUrl") ?: return@coroutineScope emptyList()
            val playerUrl = HlsManifestInspectHelper.resolveRelativeUri(playerRel, playerOrigin)

            val metaDef = async {
                if (metaApi.isNullOrBlank()) {
                    null
                } else {
                    HlsManifestInspectHelper.executeHttp(
                        client = client,
                        url = metaApi,
                        headers = mapOf(
                            "User-Agent" to CHROME_USER_AGENT,
                            "Origin" to playerOrigin,
                            "Referer" to "$playerOrigin/"
                        ),
                        timeoutMs = 3_500L
                    )
                }
            }
            val playerDef = async {
                HlsManifestInspectHelper.executeHttp(
                    client = client,
                    url = playerUrl,
                    headers = mapOf("User-Agent" to CHROME_USER_AGENT, "Referer" to landingUrl),
                    timeoutMs = 5_000L
                )
            }

            val playerRes = playerDef.await()
            val warmPoolHost = activePoolHostOrNull()
            val metaWaitCapMs = if (warmPoolHost != null && !suppliedImdb.isNullOrBlank()) 1_400L else 3_200L
            val metaRes = withTimeoutOrNull(metaWaitCapMs) { metaDef.await() }

            val metaJson = metaRes?.takeIf { it.code in 200..299 }?.body?.let {
                runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull()
            }
            val metaData = metaJson?.getAsJsonObject("data")
            val resolvedImdbId = suppliedImdb
                ?: metaData?.stringOrNull("imdb_id")?.takeIf { it.startsWith("tt") }
                ?: ""
            val fileNameHint = metaData?.stringOrNull("file_name")
            val discoveredPoolHost = metaData?.stringOrNull("stream_urls_api_host")
            if (discoveredPoolHost != null) recordPoolHost(discoveredPoolHost)
            val poolHost = discoveredPoolHost ?: warmPoolHost
            val metaSubs = parseDefaultSubtitles(metaJson, playerOrigin)

            val playerHtml = playerRes?.takeIf { it.code in 200..299 }?.body ?: return@coroutineScope emptyList()
            val configObj = parsePlayerConfigJson(playerHtml) ?: return@coroutineScope emptyList()
            if (configObj.get("rateLimited")?.takeIf { it.isJsonPrimitive }?.asBoolean == true) {
                Log.w(TAG, "VidSrc.mov player reported rateLimited=true for tmdb=$tmdbId")
                return@coroutineScope emptyList()
            }
            if (configObj.stringOrNull("apiToken").isNullOrBlank() &&
                (configObj.has("turnstile") || configObj.has("cstCaptcha"))
            ) {
                Log.w(TAG, "VidSrc.mov player gated by interactive challenge for tmdb=$tmdbId")
                return@coroutineScope emptyList()
            }

            val stremioSubsJob = earlyStremioJob ?: async {
                if (resolvedImdbId.isBlank()) emptyList()
                else fetchStremioSubtitles(client, resolvedImdbId, isTv, safeSeason, safeEpisode)
            }

            var apiUrl = buildStreamApiUrl(configObj, poolHost, isTv, safeSeason, safeEpisode)
                ?: return@coroutineScope emptyList()
            val apiHeaders = mapOf(
                "User-Agent" to CHROME_USER_AGENT,
                "Origin" to playerOrigin,
                "Referer" to "$playerOrigin/"
            )
            var apiRes = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = apiUrl,
                headers = apiHeaders,
                timeoutMs = 4_800L,
                maxBodyBytes = 512 * 1024
            )
            var apiJson = apiRes?.takeIf { it.code in 200..299 }?.body?.let {
                runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull()
            }
            if ((apiJson == null || apiJson.stringOrNull("status_code") != "200") && !poolHost.isNullOrBlank()) {
                // Pool host failed; drop cached pool host, refresh apiToken once, and retry direct host
                cachedPoolApiHost = null
                val refreshPlayerRes = HlsManifestInspectHelper.executeHttp(
                    client = client,
                    url = playerUrl,
                    headers = mapOf("User-Agent" to CHROME_USER_AGENT, "Referer" to landingUrl),
                    timeoutMs = 4_500L
                )
                val refreshedConfig = refreshPlayerRes?.takeIf { it.code in 200..299 }?.body?.let(::parsePlayerConfigJson)
                if (refreshedConfig != null) {
                    apiUrl = buildStreamApiUrl(refreshedConfig, null, isTv, safeSeason, safeEpisode) ?: apiUrl
                    apiRes = HlsManifestInspectHelper.executeHttp(
                        client = client,
                        url = apiUrl,
                        headers = apiHeaders,
                        timeoutMs = 5_000L,
                        maxBodyBytes = 512 * 1024
                    )
                    apiJson = apiRes?.takeIf { it.code in 200..299 }?.body?.let {
                        runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull()
                    }
                }
            }

            if (apiJson == null || apiJson.stringOrNull("status_code") != "200") {
                return@coroutineScope emptyList()
            }

            val apiDataObj = apiJson.getAsJsonObject("data")
            recordPoolHost(apiDataObj?.stringOrNull("stream_urls_api_host"))
            val apiFileName = apiDataObj?.stringOrNull("file_name") ?: fileNameHint
            val genToken = apiJson.stringOrNull("gen_token")
                ?: apiDataObj?.stringOrNull("gen_token")
                ?: configObj.stringOrNull("apiToken").orEmpty()
            val apiSubs = parseDefaultSubtitles(apiJson, playerOrigin)

            val decryptedUrls = decryptStreamUrls(client, apiJson)
            if (decryptedUrls.isEmpty()) return@coroutineScope emptyList()

            // Mint one /generate.php token per distinct stream origin concurrently
            val origins = decryptedUrls.mapNotNull(::originOf).distinct()
            origins.forEach { o ->
                o.toHttpUrlOrNull()?.host?.lowercase(Locale.US)?.let { knownVidSrcHosts.add(it) }
            }
            origins.map { sOrigin ->
                async {
                    val existing = hostTokens[sOrigin]
                    val freshValid = existing != null &&
                        (System.currentTimeMillis() - existing.obtainedAtMs) < TOKEN_TTL_MS &&
                        existing.genToken == genToken
                    if (!freshValid && genToken.isNotBlank()) {
                        val tokUrl = "$sOrigin/generate.php?api_token=${URLEncoder.encode(genToken, "UTF-8")}"
                        val tokRes = HlsManifestInspectHelper.executeHttp(
                            client = client,
                            url = tokUrl,
                            headers = apiHeaders,
                            timeoutMs = 4_500L
                        )
                        val parsedTok = tokRes?.takeIf { it.code in 200..299 }?.body?.let(::parseGenerateTokenResponse)
                        if (!parsedTok.isNullOrBlank()) {
                            registerHostToken(sOrigin, parsedTok, genToken, playerOrigin)
                        }
                    }
                }
            }.awaitAll()

            // Probe all server master playlists concurrently (fast #EXTM3U validation without downloading
            // multi-hundred KB child playlists or Range-ignored 1.4MB /staticp/ segments during search).
            val verifiedWithLatency = decryptedUrls.mapIndexed { idx, rawStreamUrl ->
                async {
                    val sOrigin = originOf(rawStreamUrl)
                    val activeToken = sOrigin?.let { hostTokens[it]?.token }.orEmpty()
                    val probeUrl = stampTokenOnUrl(rawStreamUrl, activeToken, overwrite = true)
                    val streamHeaders = mapOf(
                        "User-Agent" to CHROME_USER_AGENT,
                        "Origin" to playerOrigin,
                        "Referer" to "$playerOrigin/"
                    )
                    val tStartNs = System.nanoTime()
                    val manifest = probeMasterManifestPlayable(
                        client = client,
                        streamUrl = probeUrl,
                        headers = streamHeaders
                    ) ?: return@async null
                    val probeMs = TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - tStartNs).coerceAtLeast(0L))

                    val externalSubs = withTimeoutOrNull(700L) { stremioSubsJob.await() }.orEmpty()
                    val baseSubs = rankSubtitles(
                        HlsManifestInspectHelper.mergeAndNormalizeSubtitles(apiSubs, metaSubs, externalSubs)
                    )
                    val mergedSubs = rankSubtitles(
                        HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
                            manifest.embeddedSubtitles,
                            baseSubs
                        )
                    )
                    val (audioInfo, audioLangs, isMulti) = resolveAudioMetadata(
                        manifestLangs = manifest.audioLanguages,
                        fileNameHint = apiFileName,
                        originalLanguage = originalLanguage
                    )
                    val topQuality = manifest.variants.firstOrNull()?.qualityLabel
                        ?.takeUnless { it.equals("Auto", ignoreCase = true) }
                        ?: "Auto"
                    val qualityChain = manifest.variants.map { it.qualityLabel }.distinct()
                        .takeIf { it.isNotEmpty() }?.joinToString("/") ?: topQuality
                    val serverLabel = buildString {
                        append("VidSrc.mov Server ").append(idx + 1)
                        if (isMulti) {
                            append(" (Multi-Audio)")
                        } else if (audioInfo != "English" && audioInfo != "Original Audio") {
                            append(" (").append(audioInfo).append(')')
                        }
                        if (qualityChain != "Auto") {
                            append(" · ").append(qualityChain)
                        }
                    }

                    val item = StreamItem(
                        url = probeUrl,
                        headers = streamHeaders,
                        mediaType = StreamMediaType.HLS,
                        mimeType = MimeTypes.APPLICATION_M3U8,
                        title = title,
                        subtitles = mergedSubs,
                        providerId = PROVIDER_ID,
                        providerName = PROVIDER_NAME,
                        serverName = serverLabel,
                        qualityBadge = topQuality,
                        audioInfo = audioInfo,
                        audioLanguages = audioLangs,
                        isMultiAudio = isMulti,
                        isDirectFile = false,
                        stripDefaultReferer = true
                    ).also(onStreamFound)
                    probeMs to item
                }
            }.awaitAll().filterNotNull().sortedBy { it.first }

            val verified = verifiedWithLatency.map { it.second }
            if (verified.isNotEmpty()) {
                Log.i(TAG, "Resolved ${verified.size} VidSrc.mov stream(s) (fastest=${verifiedWithLatency.first().first}ms) for tmdb=$tmdbId")
            }
            verified
        }
    }

    private suspend fun fetchStremioSubtitles(
        client: OkHttpClient,
        imdbId: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<SubtitleItem> {
        val subBase = (stremioSubBaseOverrideForTest ?: DEFAULT_STREMIO_SUB_BASE).trimEnd('/')
        val subUrl = if (isTv) {
            "$subBase/subtitles/series/$imdbId:$season:$episode.json"
        } else {
            "$subBase/subtitles/movie/$imdbId.json"
        }
        val subRes = HlsManifestInspectHelper.executeHttp(
            client = client,
            url = subUrl,
            headers = mapOf("User-Agent" to CHROME_USER_AGENT),
            timeoutMs = 2_200L,
            maxBodyBytes = 256 * 1024
        )
        return parseStremioSubtitles(subRes?.takeIf { it.code in 200..299 }?.body)
    }

    private suspend fun probeMasterManifestPlayable(
        client: OkHttpClient,
        streamUrl: String,
        headers: Map<String, String>
    ): HlsManifestInspectHelper.MasterManifestInfo? {
        val masterBody = HlsManifestInspectHelper.executeHttp(
            client = client,
            url = streamUrl,
            headers = headers,
            timeoutMs = 4_500L,
            maxBodyBytes = 64 * 1024
        ) ?: return null
        if (masterBody.code !in 200..299 || !masterBody.body.contains("#EXTM3U")) return null
        val effectiveUrl = masterBody.finalUrl.ifBlank { streamUrl }
        val manifest = HlsManifestInspectHelper.parseManifest(masterBody.body, effectiveUrl)
        if (manifest.isMaster && manifest.variants.isNotEmpty()) return manifest
        if (HlsManifestInspectHelper.extractFirstProbeTarget(masterBody.body, effectiveUrl) != null) return manifest
        return null
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return el.asString?.trim()?.takeIf { it.isNotEmpty() }
    }
}
