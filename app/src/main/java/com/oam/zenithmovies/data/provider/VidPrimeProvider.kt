package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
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
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Native direct-API provider for VidPrime (`https://vidprime.top`, formerly `vidsrc.pm`).
 *
 * Flow:
 * 1. Queries `/api/vidora/v1/movie/{tmdbId}?source={key}` or `/tv/{tmdbId}/{s}/{e}?source={key}`
 *    with `x-player-key`, prioritizing the proven primary lanes (`Echo`, `Nimbus`, `Quasar`) and
 *    falling back to remaining `Pb` servers only when needed. Automatically refreshes `x-player-key`
 *    and server definitions from the site's Vite bundle if an API request returns HTTP `401`.
 * 2. Unwraps `cd.lostareyou.lol/proxy?url=...&data=...` endpoints (decoding embedded `Origin`/`Referer`
 *    headers directly to the upstream HLS host) to bypass Cloudflare proxy blocks cleanly.
 * 3. Expands `sources[0].qualities[]` and parses multi-variant HLS manifests (`1080p`/`720p`/`360p`),
 *    verifying segment magic bytes (`0x47` MPEG-TS / ISO-BMFF) even when CDNs disguise video chunks
 *    as `text/html` or `image/jpeg`/`image/webp` — normalized on playback via [createMediaInterceptor].
 * 4. Merges native API `tracks[]`, embedded HLS captions, Stremio OpenSubtitles v3, and
 *    `rest.opensubtitles.org` subtitles using the IMDb ID supplied or returned by VidPrime.
 */
object VidPrimeProvider {

    private const val TAG = "VidPrimeProvider"
    const val PROVIDER_ID = "vidprime"
    const val PROVIDER_NAME = "VidPrime"

    internal const val DEFAULT_BASE_URL = "https://vidprime.top"
    internal const val DEFAULT_STREMIO_SUB_BASE = "https://opensubtitles-v3.strem.io"
    internal const val DEFAULT_OPENSUB_REST_BASE = "https://rest.opensubtitles.org"
    internal const val DEFAULT_PLAYER_KEY =
        "f3b72e73c80c9a996574379798703796a1936efa3516a7105cb0e43048b46b5a"
    private const val CHROME_USER_AGENT = UserAgent.MODERN_MOBILE_CHROME
    private const val VLSUB_USER_AGENT = "VLSub 0.10.2"
    private const val KEY_CACHE_TTL_MS = 30 * 60_000L

    internal data class ServerDef(
        val key: String,
        val label: String,
        val lang: String = "Original"
    )

    internal val DEFAULT_SERVERS = listOf(
        ServerDef("vjej", "Echo", "English"),
        ServerDef("x9pv", "Nimbus", "Original"),
        ServerDef("w7dn", "Quasar", "Original"),
        ServerDef("h5kq", "Pulse", "Original"),
        ServerDef("p9fx", "Vortex", "Original"),
        ServerDef("b4tz", "Ember", "Original"),
        ServerDef("c7hw", "Drift", "Original"),
        ServerDef("d2lx", "Flare", "Original")
    )

    private val PRIMARY_SERVER_KEYS = setOf("vjej", "x9pv", "w7dn")

    private val SCRIPT_ASSET_REGEX = Regex(
        """<script[^>]*src=["']([^"']*?/assets/[^"']+\.js(?:\?[^"']*)?)["']""",
        RegexOption.IGNORE_CASE
    )
    private val ANY_SCRIPT_REGEX = Regex(
        """<script[^>]*src=["']([^"']+\.js(?:\?[^"']*)?)["']""",
        RegexOption.IGNORE_CASE
    )
    private val PLAYER_KEY_REGEX = Regex("""\bux\s*=\s*[`"']([0-9a-fA-F]{32,128})[`"']""")
    private val PB_ARRAY_REGEX = Regex("""Pb=\[([^\]]+)\]""")
    private val SERVER_ENTRY_REGEX = Regex(
        """\{key:\s*[`"']([^`"']+)[`"']\s*,\s*label:\s*[`"']([^`"']+)[`"']\s*,\s*lang:\s*[`"']([^`"']+)[`"']"""
    )
    private val HTML_ERROR_REGEX = Regex("""^\s*<!doctype|^\s*<html\b""", RegexOption.IGNORE_CASE)
    private val PATH_RES_REGEX = Regex("""/(2160|1080|720|480|360)p?(?:/|$)""")

    internal data class UnwrappedTarget(
        val url: String,
        val headers: Map<String, String>
    )

    internal data class QualityFeed(
        val url: String,
        val qualityLabel: String,
        val sortHeight: Int
    )

    internal data class VidPrimeApiPayload(
        val imdbId: String?,
        val primaryUrl: String,
        val qualities: List<QualityFeed>,
        val tracks: List<SubtitleItem>
    )

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var baseUrlOverrideForTest: String? = null

    @Volatile
    internal var stremioSubBaseOverrideForTest: String? = null

    @Volatile
    internal var openSubRestBaseOverrideForTest: String? = null

    @Volatile
    internal var playerKeyOverrideForTest: String? = null

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    @Volatile
    private var cachedPlayerKey: String = DEFAULT_PLAYER_KEY

    @Volatile
    private var cachedPlayerKeyAtMs: Long = 0L

    @Volatile
    private var cachedServers: List<ServerDef> = DEFAULT_SERVERS

    private val keyRefreshMutex = Mutex()

    private val httpClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(createMediaInterceptor())
            .build()
    }

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        baseUrlOverrideForTest = null
        stremioSubBaseOverrideForTest = null
        openSubRestBaseOverrideForTest = null
        playerKeyOverrideForTest = null
        extractionOverrideForTest = null
        cachedPlayerKey = DEFAULT_PLAYER_KEY
        cachedPlayerKeyAtMs = 0L
        cachedServers = DEFAULT_SERVERS
    }

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: httpClient

    private fun activeBaseUrl(): String =
        (baseUrlOverrideForTest
            ?: ProviderCloudSupport.getDynamicUrl(PROVIDER_ID, DEFAULT_BASE_URL, activeClient()))
            .trimEnd('/')

    private fun activePlayerKey(): String =
        playerKeyOverrideForTest ?: cachedPlayerKey

    internal fun buildApiUrl(
        baseUrl: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int,
        sourceKey: String
    ): String {
        val clean = baseUrl.trimEnd('/')
        val path = if (isTv) {
            "/api/vidora/v1/tv/$tmdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}"
        } else {
            "/api/vidora/v1/movie/$tmdbId"
        }
        return "$clean$path?source=$sourceKey"
    }

    internal fun buildPageUrl(
        baseUrl: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): String {
        val clean = baseUrl.trimEnd('/')
        return if (isTv) {
            "$clean/tv/$tmdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}"
        } else {
            "$clean/movie/$tmdbId"
        }
    }

    /**
     * Unwraps VidPrime proxy URLs (`.../proxy?url=<target>&data=<base64_headers>`) into the direct
     * upstream URL and its decoded Origin/Referer headers.
     */
    internal fun unwrapProxyTarget(
        rawUrl: String,
        fallbackBaseUrl: String
    ): UnwrappedTarget {
        val parsed = rawUrl.toHttpUrlOrNull()
        val baseOrigin = originOf(fallbackBaseUrl) ?: fallbackBaseUrl.trimEnd('/')
        if (parsed != null &&
            (parsed.host.contains("lostareyou.lol", ignoreCase = true) || parsed.encodedPath.endsWith("/proxy"))
        ) {
            val innerUrl = parsed.queryParameter("url")?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
            if (innerUrl != null) {
                val headers = LinkedHashMap<String, String>()
                headers["User-Agent"] = CHROME_USER_AGENT
                val dataParam = parsed.queryParameter("data")
                if (!dataParam.isNullOrBlank()) {
                    decodeBase64Utf8(dataParam)?.split('|')?.forEach { pair ->
                        val eqIdx = pair.indexOf('=')
                        if (eqIdx > 0) {
                            val k = pair.substring(0, eqIdx).trim()
                            val v = pair.substring(eqIdx + 1).trim()
                            if (k.equals("Origin", ignoreCase = true) && v.isNotBlank()) {
                                headers["Origin"] = v.trimEnd('/')
                            } else if (k.equals("Referer", ignoreCase = true) && v.isNotBlank()) {
                                headers["Referer"] = v
                            }
                        }
                    }
                }
                if (!headers.containsKey("Referer")) {
                    headers["Referer"] = "$baseOrigin/"
                }
                if (!headers.containsKey("Origin")) {
                    originOf(headers["Referer"] ?: "")?.let { headers["Origin"] = it }
                }
                return UnwrappedTarget(url = innerUrl, headers = headers)
            }
        }
        return UnwrappedTarget(
            url = rawUrl,
            headers = mapOf(
                "User-Agent" to CHROME_USER_AGENT,
                "Origin" to baseOrigin,
                "Referer" to "$baseOrigin/"
            )
        )
    }

    private fun decodeBase64Utf8(encoded: String): String? {
        val clean = encoded.trim()
        if (clean.isBlank()) return null
        val urlSafeNormalized = clean.replace('-', '+').replace('_', '/')
        val padded = urlSafeNormalized.padEnd(((urlSafeNormalized.length + 3) / 4) * 4, '=')
        return runCatching {
            String(Base64.getDecoder().decode(padded), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    internal fun parsePlayerKeyAndServersFromJs(jsText: String): Pair<String?, List<ServerDef>> {
        val key = PLAYER_KEY_REGEX.find(jsText)?.groupValues?.getOrNull(1)?.trim()
        val pbRaw = PB_ARRAY_REGEX.find(jsText)?.groupValues?.getOrNull(1)
        val parsedServers = if (!pbRaw.isNullOrBlank()) {
            SERVER_ENTRY_REGEX.findAll(pbRaw).map { m ->
                ServerDef(
                    key = m.groupValues[1].trim(),
                    label = m.groupValues[2].trim(),
                    lang = m.groupValues[3].trim()
                )
            }.toList()
        } else {
            emptyList()
        }
        return key to parsedServers
    }

    internal fun parseVidoraApiPayload(
        rawJson: String,
        baseUrl: String
    ): VidPrimeApiPayload? {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return null
        val ok = root.get("result")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
        if (!ok) return null
        val sources = root.getAsJsonArray("sources") ?: return null
        val firstSource = sources.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val primaryUrl = firstSource.stringOrNull("url")
            ?: firstSource.stringOrNull("file")
            ?: return null
        val imdbId = root.stringOrNull("imdb_id")?.takeIf { it.startsWith("tt", ignoreCase = true) }

        val qualities = ArrayList<QualityFeed>()
        val qualArr = firstSource.get("qualities")?.takeIf { it.isJsonArray }?.asJsonArray
        if (qualArr != null) {
            for (el in qualArr) {
                val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val qUrl = obj.stringOrNull("url") ?: obj.stringOrNull("file") ?: continue
                if (!qUrl.startsWith("http", ignoreCase = true)) continue
                val height = obj.intOrNull("height") ?: obj.intOrNull("res") ?: 0
                val rawLabel = obj.stringOrNull("label") ?: obj.stringOrNull("quality")
                val label = normalizeQualityLabel(rawLabel, height, qUrl)
                qualities.add(QualityFeed(url = qUrl, qualityLabel = label, sortHeight = height))
            }
        }

        val tracks = parseTracksArray(firstSource.getAsJsonArray("tracks"), baseUrl)
        return VidPrimeApiPayload(
            imdbId = imdbId,
            primaryUrl = primaryUrl,
            qualities = qualities.distinctBy { it.url }.sortedByDescending { it.sortHeight },
            tracks = tracks
        )
    }

    internal fun parseTracksArray(tracksArr: JsonArray?, baseOrigin: String): List<SubtitleItem> {
        if (tracksArr == null || tracksArr.size() == 0) return emptyList()
        val out = ArrayList<SubtitleItem>()
        for (el in tracksArr) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val rawUrl = obj.stringOrNull("file")
                ?: obj.stringOrNull("url")
                ?: obj.stringOrNull("src")
                ?: continue
            val absUrl = HlsManifestInspectHelper.resolveRelativeUri(rawUrl, baseOrigin)
            val label = obj.stringOrNull("label") ?: obj.stringOrNull("lang") ?: "English"
            val lang = obj.stringOrNull("language") ?: obj.stringOrNull("lang") ?: label
            val normLang = VidSrcMovProvider.normalizeLangCode(lang)
            HlsManifestInspectHelper.buildSubtitleItem(
                url = absUrl,
                language = normLang,
                label = label,
                source = SubtitleSource.SERVER
            )?.let(out::add)
        }
        return out
    }

    internal fun parseRestOpenSubtitlesJson(rawJson: String?): List<SubtitleItem> {
        if (rawJson.isNullOrBlank()) return emptyList()
        val arr = runCatching { JsonParser.parseString(rawJson).asJsonArray }.getOrNull() ?: return emptyList()
        val seenLangs = HashMap<String, Int>()
        val out = ArrayList<SubtitleItem>()
        for (el in arr) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val dlRaw = obj.stringOrNull("SubDownloadLink") ?: continue
            val fixedUrl = dlRaw
                .replace(".gz", "", ignoreCase = true)
                .replace("download/", "download/subencoding-utf8/", ignoreCase = true)
            if (!fixedUrl.startsWith("http", ignoreCase = true)) continue
            val rawLang = obj.stringOrNull("LanguageName")
                ?: obj.stringOrNull("SubLanguageID")
                ?: continue
            val normLang = VidSrcMovProvider.normalizeLangCode(rawLang)
            val count = seenLangs.getOrDefault(normLang, 0)
            if (count >= 2) continue
            seenLangs[normLang] = count + 1
            val display = AudioLanguageDetector.getDisplayLanguage(normLang).ifBlank { rawLang }
            val release = obj.stringOrNull("MovieReleaseName") ?: obj.stringOrNull("SubFileName")
            val label = if (!release.isNullOrBlank()) "$display · ${release.take(36)}" else display
            out.add(
                SubtitleItem(
                    url = fixedUrl,
                    language = normLang,
                    label = label,
                    mimeType = MimeTypes.APPLICATION_SUBRIP,
                    source = SubtitleSource.SERVER
                )
            )
        }
        return VidSrcMovProvider.rankSubtitles(out)
    }

    /**
     * Normalizes disguised `text/html` or `image` responses whose bytes are actually MPEG-TS (`0x47`)
     * or ISO-BMFF (`ftyp`/`moof`/`moov`) so Media3 and `HlsDownloadEngine` treat them as video chunks.
     */
    fun createMediaInterceptor(): Interceptor = Interceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        if (!response.isSuccessful) return@Interceptor response
        val contentType = response.header("Content-Type").orEmpty().lowercase(Locale.US)
        val path = request.url.encodedPath.lowercase(Locale.US)
        if (!contentType.contains("text/html") && !contentType.startsWith("image/") && !path.endsWith(".html")) {
            return@Interceptor response
        }
        val peek = runCatching { response.peekBody(16).bytes() }.getOrNull()
        if (peek != null && peek.isNotEmpty() && HlsManifestInspectHelper.isMpegTsOrIsobmffHeader(peek)) {
            val fixedMime = if (peek[0] == 0x47.toByte()) "video/mp2t" else "video/mp4"
            return@Interceptor response.newBuilder()
                .header("Content-Type", fixedMime)
                .build()
        }
        response
    }

    private suspend fun refreshPlayerConfig(
        client: OkHttpClient,
        baseUrl: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): Boolean {
        val now = System.currentTimeMillis()
        if (now - cachedPlayerKeyAtMs < 60_000L && cachedPlayerKey.isNotBlank()) return false
        return keyRefreshMutex.withLock {
            val recheckNow = System.currentTimeMillis()
            if (recheckNow - cachedPlayerKeyAtMs < 60_000L && cachedPlayerKey.isNotBlank()) return@withLock false
            val pageUrl = buildPageUrl(baseUrl, tmdbId, isTv, season, episode)
            val pageRes = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = pageUrl,
                headers = mapOf("User-Agent" to CHROME_USER_AGENT),
                timeoutMs = 5_000L,
                maxBodyBytes = 256 * 1024
            ) ?: return@withLock false
            val scriptRel = (SCRIPT_ASSET_REGEX.find(pageRes.body) ?: ANY_SCRIPT_REGEX.find(pageRes.body))
                ?.groupValues?.getOrNull(1) ?: return@withLock false
            val jsUrl = HlsManifestInspectHelper.resolveRelativeUri(scriptRel, baseUrl)
            val jsRes = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = jsUrl,
                headers = mapOf("User-Agent" to CHROME_USER_AGENT, "Referer" to pageUrl),
                timeoutMs = 6_000L,
                maxBodyBytes = 2 * 1024 * 1024
            ) ?: return@withLock false
            val (newKey, newServers) = parsePlayerKeyAndServersFromJs(jsRes.body)
            var updated = false
            if (!newKey.isNullOrBlank()) {
                cachedPlayerKey = newKey
                cachedPlayerKeyAtMs = System.currentTimeMillis()
                updated = true
            }
            if (newServers.isNotEmpty()) {
                cachedServers = newServers
            }
            updated
        }
    }

    private suspend fun fetchServerPayload(
        client: OkHttpClient,
        baseUrl: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int,
        serverKey: String
    ): VidPrimeApiPayload? {
        val apiUrl = buildApiUrl(baseUrl, tmdbId, isTv, season, episode, serverKey)
        val firstHeaders = mapOf(
            "User-Agent" to CHROME_USER_AGENT,
            "Referer" to "$baseUrl/",
            "x-player-key" to activePlayerKey()
        )
        var res = HlsManifestInspectHelper.executeHttp(
            client = client,
            url = apiUrl,
            headers = firstHeaders,
            timeoutMs = 4_000L,
            maxBodyBytes = 256 * 1024
        ) ?: return null

        if (res.code == 401 && playerKeyOverrideForTest == null) {
            val refreshed = refreshPlayerConfig(client, baseUrl, tmdbId, isTv, season, episode)
            if (refreshed) {
                val retryHeaders = firstHeaders.toMutableMap().apply {
                    put("x-player-key", activePlayerKey())
                }
                res = HlsManifestInspectHelper.executeHttp(
                    client = client,
                    url = apiUrl,
                    headers = retryHeaders,
                    timeoutMs = 4_000L,
                    maxBodyBytes = 256 * 1024
                ) ?: return null
            }
        }
        if (res.code !in 200..299) return null
        return parseVidoraApiPayload(res.body, baseUrl)
    }

    private suspend fun verifyVidPrimeStream(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>
    ): HlsManifestInspectHelper.MasterManifestInfo? {
        val headRes = HlsManifestInspectHelper.executeHttp(
            client = client,
            url = url,
            headers = headers,
            timeoutMs = 4_200L,
            maxBodyBytes = 64 * 1024
        ) ?: return null
        if (headRes.code !in 200..299) return null
        val effectiveUrl = headRes.finalUrl.ifBlank { url }
        val ct = headRes.contentType.lowercase(Locale.US)

        if (!headRes.body.contains("#EXTM3U")) {
            val isDirectVideo = ct.startsWith("video/") ||
                url.substringBefore('?').endsWith(".mp4", ignoreCase = true) ||
                url.substringBefore('?').endsWith(".mkv", ignoreCase = true) ||
                HlsManifestInspectHelper.isMpegTsOrIsobmffHeader(headRes.rawBytes)
            return if (isDirectVideo) {
                HlsManifestInspectHelper.MasterManifestInfo(
                    isMaster = false,
                    variants = emptyList(),
                    hasSeparateAudioMedia = false,
                    audioLanguages = emptyList(),
                    embeddedSubtitles = emptyList()
                )
            } else {
                null
            }
        }

        val manifest = HlsManifestInspectHelper.parseManifest(headRes.body, effectiveUrl)
        val childBody: String
        val childBaseUrl: String
        if (manifest.isMaster) {
            val childUrl = manifest.variants.firstOrNull()?.playlistUrl ?: return null
            val childRes = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = childUrl,
                headers = headers,
                timeoutMs = 5_000L,
                maxBodyBytes = 128 * 1024
            ) ?: return null
            if (childRes.code !in 200..299 || !childRes.body.contains("#EXTM3U")) return null
            childBody = childRes.body
            childBaseUrl = childRes.finalUrl.ifBlank { childUrl }
        } else {
            childBody = headRes.body
            childBaseUrl = effectiveUrl
        }

        val probeTarget = HlsManifestInspectHelper.extractFirstProbeTarget(childBody, childBaseUrl) ?: return null
        val segHeaders = LinkedHashMap(headers).apply { put("Range", probeTarget.rangeHeader) }
        val segRes = HlsManifestInspectHelper.executeHttp(
            client = client,
            url = probeTarget.url,
            headers = segHeaders,
            timeoutMs = 3_500L,
            maxBodyBytes = 1024
        ) ?: return null
        if (segRes.code !in 200..399 || segRes.rawBytes.isEmpty()) return null
        val headText = segRes.body.take(64).trimStart()
        if (headText.startsWith("{") || HTML_ERROR_REGEX.containsMatchIn(headText)) return null
        // Disguised text/html or image/jpeg/webp CDNs still deliver valid MPEG-TS (0x47) or ISO-BMFF magic bytes.
        if (HlsManifestInspectHelper.isMpegTsOrIsobmffHeader(segRes.rawBytes)) return manifest
        val segCt = segRes.contentType.lowercase(Locale.US)
        return if (segCt.startsWith("video/") || segCt.contains("octet-stream")) manifest else null
    }

    private suspend fun fetchExternalSubtitles(
        client: OkHttpClient,
        imdbId: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<SubtitleItem> = coroutineScope {
        val cleanImdb = imdbId.trim().takeIf { it.startsWith("tt", ignoreCase = true) } ?: return@coroutineScope emptyList()
        val stremioBase = (stremioSubBaseOverrideForTest ?: DEFAULT_STREMIO_SUB_BASE).trimEnd('/')
        val restBase = (openSubRestBaseOverrideForTest ?: DEFAULT_OPENSUB_REST_BASE).trimEnd('/')

        val stremioDef = async {
            val stremioUrl = if (isTv) {
                "$stremioBase/subtitles/series/$cleanImdb:$season:$episode.json"
            } else {
                "$stremioBase/subtitles/movie/$cleanImdb.json"
            }
            val res = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = stremioUrl,
                headers = mapOf("User-Agent" to CHROME_USER_AGENT),
                timeoutMs = 2_600L,
                maxBodyBytes = 768 * 1024
            )
            VidSrcMovProvider.parseStremioSubtitles(res?.takeIf { it.code in 200..299 }?.body)
        }
        val restDef = async {
            val numId = cleanImdb.removePrefix("tt")
            val restUrl = if (isTv) {
                "$restBase/search/episode-$episode/imdbid-$numId/season-$season"
            } else {
                "$restBase/search/imdbid-$numId"
            }
            val res = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = restUrl,
                headers = mapOf("X-User-Agent" to VLSUB_USER_AGENT),
                timeoutMs = 2_600L,
                maxBodyBytes = 768 * 1024
            )
            parseRestOpenSubtitlesJson(res?.takeIf { it.code in 200..299 }?.body)
        }

        val stremioSubs = stremioDef.await()
        val restSubs = restDef.await()
        VidSrcMovProvider.rankSubtitles(
            HlsManifestInspectHelper.mergeAndNormalizeSubtitles(stremioSubs, restSubs, maxTotal = 80)
        )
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
        val baseUrl = activeBaseUrl()
        val safeSeason = season.coerceAtLeast(1)
        val safeEpisode = episode.coerceAtLeast(1)
        val suppliedImdb = imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }

        val imdbSignal = CompletableDeferred<String?>()
        if (suppliedImdb != null) {
            imdbSignal.complete(suppliedImdb)
        }

        coroutineScope {
            val externalSubsJob = async {
                val resolvedImdb = withTimeoutOrNull(6_500L) { imdbSignal.await() }
                if (resolvedImdb.isNullOrBlank()) emptyList()
                else fetchExternalSubtitles(client, resolvedImdb, isTv, safeSeason, safeEpisode)
            }

            val allServers = cachedServers.ifEmpty { DEFAULT_SERVERS }
            val primaryServers = allServers.filter { it.key in PRIMARY_SERVER_KEYS }.ifEmpty { allServers.take(3) }
            val fallbackServers = allServers.filter { it.key !in PRIMARY_SERVER_KEYS }

            suspend fun probeServerBatch(batch: List<ServerDef>): List<Pair<Long, StreamItem>> = coroutineScope {
                batch.map { server ->
                    async {
                        val tStartNs = System.nanoTime()
                        val payload = fetchServerPayload(
                            client = client,
                            baseUrl = baseUrl,
                            tmdbId = tmdbId,
                            isTv = isTv,
                            season = safeSeason,
                            episode = safeEpisode,
                            serverKey = server.key
                        ) ?: return@async emptyList<Pair<Long, StreamItem>>()

                        if (!payload.imdbId.isNullOrBlank() && !imdbSignal.isCompleted) {
                            imdbSignal.complete(payload.imdbId)
                        }

                        val builtItems = ArrayList<Pair<Long, StreamItem>>()
                        // When VidPrime provides discrete qualities[] (height > 0), emit each verified feed.
                        if (payload.qualities.size > 1) {
                            val discreteVerified = payload.qualities.map { feed ->
                                async {
                                    val target = unwrapProxyTarget(feed.url, baseUrl)
                                    val manifest = verifyVidPrimeStream(client, target.url, target.headers)
                                        ?: return@async null
                                    val probeMs = TimeUnit.NANOSECONDS.toMillis(
                                        (System.nanoTime() - tStartNs).coerceAtLeast(0L)
                                    )
                                    val externalSubs = withTimeoutOrNull(2_200L) { externalSubsJob.await() }.orEmpty()
                                    val mergedSubs = VidSrcMovProvider.rankSubtitles(
                                        HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
                                            manifest.embeddedSubtitles,
                                            payload.tracks,
                                            externalSubs
                                        )
                                    )
                                    val item = buildStreamItem(
                                        streamUrl = target.url,
                                        headers = target.headers,
                                        manifest = manifest,
                                        server = server,
                                        explicitQuality = feed.qualityLabel,
                                        title = title,
                                        subtitles = mergedSubs,
                                        originalLanguage = originalLanguage
                                    )
                                    probeMs to item
                                }
                            }.awaitAll().filterNotNull()
                            builtItems.addAll(discreteVerified)
                        }

                        if (builtItems.isEmpty()) {
                            val target = unwrapProxyTarget(payload.primaryUrl, baseUrl)
                            val manifest = verifyVidPrimeStream(client, target.url, target.headers)
                            if (manifest != null) {
                                val probeMs = TimeUnit.NANOSECONDS.toMillis(
                                    (System.nanoTime() - tStartNs).coerceAtLeast(0L)
                                )
                                val externalSubs = withTimeoutOrNull(2_200L) { externalSubsJob.await() }.orEmpty()
                                val mergedSubs = VidSrcMovProvider.rankSubtitles(
                                    HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
                                        manifest.embeddedSubtitles,
                                        payload.tracks,
                                        externalSubs
                                    )
                                )
                                val item = buildStreamItem(
                                    streamUrl = target.url,
                                    headers = target.headers,
                                    manifest = manifest,
                                    server = server,
                                    explicitQuality = null,
                                    title = title,
                                    subtitles = mergedSubs,
                                    originalLanguage = originalLanguage
                                )
                                builtItems.add(probeMs to item)
                            }
                        }

                        builtItems.forEach { (_, item) -> onStreamFound(item) }
                        builtItems
                    }
                }.awaitAll().flatten()
            }

            var collected = probeServerBatch(primaryServers)
            if (collected.isEmpty() && fallbackServers.isNotEmpty()) {
                collected = probeServerBatch(fallbackServers)
            }
            if (!imdbSignal.isCompleted) {
                imdbSignal.complete(null)
            }

            val sorted = collected
                .distinctBy { it.second.url }
                .sortedWith(
                    compareByDescending<Pair<Long, StreamItem>> {
                        qualityRank(it.second.qualityBadge)
                    }.thenBy { it.first }
                )
                .map { it.second }

            if (sorted.isNotEmpty()) {
                Log.i(TAG, "Resolved ${sorted.size} VidPrime stream(s) for tmdb=$tmdbId")
            }
            sorted
        }
    }

    private fun buildStreamItem(
        streamUrl: String,
        headers: Map<String, String>,
        manifest: HlsManifestInspectHelper.MasterManifestInfo,
        server: ServerDef,
        explicitQuality: String?,
        title: String,
        subtitles: List<SubtitleItem>,
        originalLanguage: String?
    ): StreamItem {
        val inferredFromUrl = PATH_RES_REGEX.find(streamUrl)?.groupValues?.getOrNull(1)?.let { "${it}p" }
        val topQuality = explicitQuality?.takeUnless { it.equals("Auto", ignoreCase = true) }
            ?: manifest.variants.firstOrNull()?.qualityLabel?.takeUnless { it.equals("Auto", ignoreCase = true) }
            ?: inferredFromUrl
            ?: "Auto"
        val qualityChain = manifest.variants.map { it.qualityLabel }.distinct()
            .takeIf { it.isNotEmpty() }?.joinToString("/") ?: topQuality

        val (audioInfo, audioLangs, isMulti) = resolveAudioMetadata(
            manifestLangs = manifest.audioLanguages,
            serverLang = server.lang,
            originalLanguage = originalLanguage
        )
        val serverLabel = buildString {
            append("VidPrime ").append(server.label)
            if (isMulti) {
                append(" (Multi-Audio)")
            } else if (audioInfo != "English" && audioInfo != "Original Audio") {
                append(" (").append(audioInfo).append(')')
            }
            if (qualityChain != "Auto") {
                append(" · ").append(qualityChain)
            }
        }
        val cleanPath = streamUrl.substringBefore('?').lowercase(Locale.US)
        val isMp4 = cleanPath.endsWith(".mp4") || cleanPath.endsWith(".mkv")
        return StreamItem(
            url = streamUrl,
            headers = headers,
            mediaType = if (isMp4) StreamMediaType.PROGRESSIVE else StreamMediaType.HLS,
            mimeType = if (isMp4) MimeTypes.VIDEO_MP4 else MimeTypes.APPLICATION_M3U8,
            title = title,
            subtitles = subtitles,
            providerId = PROVIDER_ID,
            providerName = PROVIDER_NAME,
            serverName = serverLabel,
            qualityBadge = topQuality,
            audioInfo = audioInfo,
            audioLanguages = audioLangs,
            isMultiAudio = isMulti,
            isDirectFile = isMp4,
            stripDefaultReferer = true
        )
    }

    private fun resolveAudioMetadata(
        manifestLangs: List<String>,
        serverLang: String,
        originalLanguage: String?
    ): Triple<String, List<String>, Boolean> {
        val detected = LinkedHashSet<String>()
        manifestLangs.mapTo(detected) { AudioLanguageDetector.normalizeLanguageCode(it) }
        if (detected.isEmpty()) {
            when {
                serverLang.equals("English", ignoreCase = true) -> detected.add("en")
                !originalLanguage.isNullOrBlank() -> detected.add(AudioLanguageDetector.normalizeLanguageCode(originalLanguage))
                else -> detected.add("en")
            }
        }
        val langs = detected.toList()
        val isMulti = langs.size > 1
        val info = when {
            isMulti -> langs.joinToString(" + ") { AudioLanguageDetector.getDisplayLanguage(it) }
            langs.size == 1 -> AudioLanguageDetector.getDisplayLanguage(langs.first()).ifBlank { "English" }
            else -> "Original Audio"
        }
        return Triple(info, langs, isMulti)
    }

    private fun normalizeQualityLabel(rawLabel: String?, height: Int, url: String): String {
        val label = rawLabel?.trim().orEmpty()
        return when {
            height >= 2160 || label.contains("2160") || label.equals("4K", ignoreCase = true) -> "4K"
            height >= 1080 || label.contains("1080") -> "1080p"
            height >= 720 || label.contains("720") -> "720p"
            height >= 480 || label.contains("480") -> "480p"
            height >= 360 || label.contains("360") -> "360p"
            height > 0 -> "${height}p"
            else -> PATH_RES_REGEX.find(url)?.groupValues?.getOrNull(1)?.let { "${it}p" } ?: "Auto"
        }
    }

    private fun qualityRank(badge: String): Int = when {
        badge.contains("4K", ignoreCase = true) || badge.contains("2160") -> 2160
        badge.contains("1080") -> 1080
        badge.contains("720") -> 720
        badge.contains("480") -> 480
        badge.contains("360") -> 360
        else -> 0
    }

    private fun originOf(url: String): String? = runCatching {
        val u = URI(url)
        if (u.scheme != null && u.host != null) {
            val portPart = if (u.port > 0 && u.port != 80 && u.port != 443) ":${u.port}" else ""
            "${u.scheme}://${u.host}$portPart"
        } else null
    }.getOrNull()

    private fun JsonObject.stringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return el.asString?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.intOrNull(key: String): Int? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return runCatching { el.asInt }.getOrNull()
    }
}
