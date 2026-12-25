package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import com.oam.zenithmovies.streaming.player.AudioLanguageDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume

/**
 * FMovies Dual-Backend Provider (`ww7-fmovies.com`):
 * Queries Vidnest (`promox.vidnest.fun`, 9 servers) and Vidrock (`vidrock.net/api`) in parallel
 * using native AES-256-GCM decryption, unwraps Cloudflare Worker HLS/MP4 relays on fallback,
 * probes first HLS segments to filter disguised PNG/HTML fakes, and aggregates VTT subtitles
 * from `sub.vdrk.site` and decrypted server envelopes.
 */
object FMoviesProvider {

    private const val TAG = "FMoviesProvider"
    internal const val PROVIDER_ID = "fmovies"
    internal const val PROVIDER_NAME = "FMovies"

    private const val DEFAULT_SITE_URL = "https://ww7-fmovies.com"
    private const val DEFAULT_VIDNEST_ORIGIN = "https://vidnest.fun"
    private const val DEFAULT_VIDNEST_API_BASE = "https://promox.vidnest.fun"
    private const val DEFAULT_VIDROCK_ORIGIN = "https://vidrock.net"
    private const val DEFAULT_VIDROCK_API_BASE = "https://vidrock.net/api"
    private const val DEFAULT_SUB_VDRK_URL = "https://sub.vdrk.site/v2"

    private const val VIDNEST_KEY_SALT = "|K3p8vQ2mX9rL5wZ0fN7bG1sH4tJ6dC9_y8S3wM1nQ5pL2"
    private const val VIDROCK_HEX_KEY =
        "7f3e9c2a8b5d1f4e6a9c3b7d2e5f8a1c4b6d9e2f5a8c1b4d7e9f2a5c8b1d4e7f"

    private val DEAD_HOST_REGEX =
        Regex("""vercetti\.org|ngcloud\.app|planetaryodyssey\.xyz|busycdn|rtmark|shortlink""", RegexOption.IGNORE_CASE)
    private val CLEAN_CDN_REGEX =
        Regex("""r2\.cloudflarestorage\.com|\.r2\.dev|googleusercontent\.com|googleapis\.com|s3\.amazonaws\.com""", RegexOption.IGNORE_CASE)
    private val RELATIVE_PROXY_REGEX = Regex("""^/(hls|sub)/([^/?#]+)""")
    private val FULL_HLS_PROXY_REGEX = Regex("""^https?://[^/]+/hls/([A-Za-z0-9_-]+)""")
    private val URL_QUALITY_REGEX = Regex("""/(2160|1440|1080|720|480|360)p?(?:/|_|\.)""", RegexOption.IGNORE_CASE)
    private val FIXED_SEGMENT_REGEX = Regex("""/(?:2160|1440|1080|720|480|360)/index""", RegexOption.IGNORE_CASE)
    private val RESOLUTION_REGEX = Regex("""RESOLUTION=(\d+)x(\d+)""", RegexOption.IGNORE_CASE)
    private val STREAM_INF_REGEX = Regex("""#EXT-X-STREAM-INF""")

    private val RANDOM = SecureRandom()

    private data class ServerSpec(val id: String, val label: String)

    private val VIDNEST_SERVERS = listOf(
        ServerSpec("flixhq", "FlixHQ"),
        ServerSpec("yflix", "YFlix"),
        ServerSpec("rogflix", "Rogflix"),
        ServerSpec("vidzee", "Vidzee"),
        ServerSpec("ophim", "Lamda"),
        ServerSpec("primesrc", "Prime"),
        ServerSpec("nextgencloudfabric", "Zeta"),
        ServerSpec("vidlink", "Hexa"),
        ServerSpec("allmovies", "AllMovies")
    )

    internal data class UnwrappedUrl(
        val url: String,
        val headers: Map<String, String>,
        val stripDefaultReferer: Boolean
    )

    private data class FetchResult(
        val code: Int,
        val finalUrl: String,
        val contentType: String,
        val contentLength: Long,
        val body: String
    )

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        extractionOverrideForTest = null
    }

    private val defaultClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: defaultClient

    private val vidrockSecretKey: SecretKeySpec by lazy {
        SecretKeySpec(hexToBytes(VIDROCK_HEX_KEY), "AES")
    }

    internal fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    internal fun generateNonceBase64Url(): String {
        val bytes = ByteArray(16)
        RANDOM.nextBytes(bytes)
        return MovieBoxPlayV2Crypto.b64UrlEncode(bytes)
    }

    internal fun decryptVidnestPayload(dBase64Url: String, nonce: String): String? = runCatching {
        val keyBytes = MessageDigest.getInstance("SHA-256")
            .digest((nonce + VIDNEST_KEY_SALT).toByteArray(Charsets.UTF_8))
        val raw = MovieBoxPlayV2Crypto.b64UrlDecode(dBase64Url)
        if (raw.size <= 12) return null
        val iv = raw.copyOfRange(0, 12)
        val ciphertext = raw.copyOfRange(12, raw.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }.getOrNull()

    internal fun decryptVidrockUrl(encryptedUrl: String): String? = runCatching {
        val raw = MovieBoxPlayV2Crypto.b64UrlDecode(encryptedUrl)
        if (raw.size <= 12) return null
        val iv = raw.copyOfRange(0, 12)
        val ciphertext = raw.copyOfRange(12, raw.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, vidrockSecretKey, GCMParameterSpec(128, iv))
        String(cipher.doFinal(ciphertext), Charsets.UTF_8).trim()
    }.getOrNull()

    internal fun unwrapProxyPayload(
        rawUrl: String,
        apiBase: String,
        fallbackHeaders: Map<String, String>
    ): UnwrappedUrl {
        val clean = rawUrl.trim()
        val relMatch = RELATIVE_PROXY_REGEX.find(clean)
        val resolvedUrl: String
        val mergedHeaders = LinkedHashMap<String, String>().apply {
            put("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
            putAll(fallbackHeaders)
        }

        if (relMatch != null) {
            val decoded = decodeProxyToken(relMatch.groupValues[2], mergedHeaders)
            resolvedUrl = decoded ?: "${apiBase.trimEnd('/')}$clean"
        } else if (clean.startsWith("/")) {
            resolvedUrl = "${apiBase.trimEnd('/')}$clean"
        } else {
            resolvedUrl = clean
        }

        return sanitizeCdnHeaders(resolvedUrl, mergedHeaders)
    }

    internal fun unwrapFullProxyFallback(
        proxyUrl: String,
        baseHeaders: Map<String, String>
    ): UnwrappedUrl? {
        val m = FULL_HLS_PROXY_REGEX.find(proxyUrl.trim()) ?: return null
        val merged = LinkedHashMap<String, String>().apply {
            put("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
            putAll(baseHeaders)
        }
        val innerUrl = decodeProxyToken(m.groupValues[1], merged) ?: return null
        return sanitizeCdnHeaders(innerUrl, merged)
    }

    private fun decodeProxyToken(token: String, targetHeaders: MutableMap<String, String>): String? {
        val jsonStr = runCatching {
            String(MovieBoxPlayV2Crypto.b64UrlDecode(token), Charsets.UTF_8)
        }.getOrNull() ?: return null
        val obj = runCatching { JsonParser.parseString(jsonStr).asJsonObject }.getOrNull() ?: return null
        val innerUrl = obj.stringOrNull("u")?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return null
        obj.get("h")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (k, v) ->
            if (k.isNotBlank() && v != null && !v.isJsonNull && v.isJsonPrimitive) {
                targetHeaders[k] = v.asString
            }
        }
        return innerUrl
    }

    private fun sanitizeCdnHeaders(url: String, headers: Map<String, String>): UnwrappedUrl {
        val isCleanCdn = CLEAN_CDN_REGEX.containsMatchIn(url)
        val finalHeaders = LinkedHashMap<String, String>(headers)
        if (isCleanCdn) {
            finalHeaders.keys.removeAll {
                it.equals("Referer", ignoreCase = true) || it.equals("Origin", ignoreCase = true)
            }
        }
        return UnwrappedUrl(url = url, headers = finalHeaders, stripDefaultReferer = isCleanCdn)
    }

    internal fun normalizeQualityLabel(raw: String): String {
        val q = raw.trim()
        if (q.isBlank() || q.equals("auto", ignoreCase = true)) return "Auto"
        return when {
            q.contains("2160") || q.contains("4k", ignoreCase = true) || q.contains("uhd", ignoreCase = true) -> "4K"
            q.contains("1440") || q.contains("2k", ignoreCase = true) -> "1440p"
            q.contains("1080") -> "1080p"
            q.contains("720") -> "720p"
            q.contains("480") || q.contains("576") -> "480p"
            q.contains("360") -> "360p"
            Regex("""^\d{3,4}$""").matches(q) -> "${q}p"
            else -> ProviderCloudSupport.normalizeQualityBadge(q)
        }
    }

    internal fun inferQualityFromUrl(url: String, fallback: String): String {
        val m = URL_QUALITY_REGEX.find(url)
        if (m != null) return normalizeQualityLabel(m.groupValues[1])
        return normalizeQualityLabel(fallback)
    }

    internal fun bucketResolution(width: Int, height: Int): String = when {
        width >= 3500 || height >= 2000 -> "4K"
        width >= 2300 || height >= 1300 -> "1440p"
        width >= 1700 || height >= 950 -> "1080p"
        width >= 1100 || height >= 600 -> "720p"
        width >= 700 || height >= 420 -> "480p"
        else -> "360p"
    }

    internal fun parseVidnestEnvelope(
        decryptedJson: String,
        serverLabel: String,
        title: String,
        apiBase: String,
        vidnestOrigin: String
    ): Pair<List<StreamItem>, List<SubtitleItem>> {
        val root = runCatching { JsonParser.parseString(decryptedJson).asJsonObject }.getOrNull()
            ?: return emptyList<StreamItem>() to emptyList()
        val apiHeaders = mapOf(
            "User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT,
            "Referer" to "${vidnestOrigin.trimEnd('/')}/",
            "Origin" to vidnestOrigin.trimEnd('/')
        )

        val subs = ArrayList<SubtitleItem>()
        collectSubtitles(root.get("subtitles"), apiBase, apiHeaders, subs)

        val decHeaders = extractHeaderMap(root.get("headers"))
        val rawEntries = ArrayList<JsonObject>()

        collectObjectArray(root.get("streams"), rawEntries)
        collectObjectArray(root.get("sources"), rawEntries)

        val dataStream = root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
            ?.get("stream")?.takeIf { it.isJsonObject }?.asJsonObject
        if (dataStream != null) {
            collectSubtitles(dataStream.get("captions"), apiBase, apiHeaders, subs)
            dataStream.stringOrNull("playlist")?.let { playlistUrl ->
                rawEntries.add(JsonObject().apply {
                    addProperty("url", playlistUrl)
                    addProperty("quality", "Auto")
                    addProperty("type", if (playlistUrl.contains(".mp4", ignoreCase = true)) "mp4" else "hls")
                })
            }
            val qualitiesEl = dataStream.get("qualities")
            if (qualitiesEl != null && qualitiesEl.isJsonArray) {
                collectObjectArray(qualitiesEl, rawEntries)
            } else if (qualitiesEl != null && qualitiesEl.isJsonObject) {
                qualitiesEl.asJsonObject.entrySet().forEach { (qKey, qVal) ->
                    if (qVal != null && qVal.isJsonPrimitive) {
                        val u = qVal.asString.trim()
                        if (u.isNotBlank()) {
                            rawEntries.add(JsonObject().apply {
                                addProperty("url", u)
                                addProperty("quality", qKey)
                                addProperty("type", if (u.contains(".m3u8", ignoreCase = true)) "hls" else "mp4")
                            })
                        }
                    } else if (qVal != null && qVal.isJsonObject) {
                        val copy = qVal.asJsonObject.deepCopy()
                        if (!copy.has("quality")) copy.addProperty("quality", qKey)
                        rawEntries.add(copy)
                    }
                }
            }
        }

        root.stringOrNull("url")?.let { topUrl ->
            if (rawEntries.isEmpty()) {
                rawEntries.add(JsonObject().apply {
                    addProperty("url", topUrl)
                    addProperty("quality", root.stringOrNull("quality") ?: "Auto")
                    addProperty("type", root.stringOrNull("type") ?: "hls")
                    root.stringOrNull("language")?.let { addProperty("language", it) }
                })
            }
        }

        val streams = ArrayList<StreamItem>(rawEntries.size)
        for (entry in rawEntries) {
            val rawUrl = entry.stringOrNull("url") ?: continue
            if (DEAD_HOST_REGEX.containsMatchIn(rawUrl)) continue

            val playHeaders = LinkedHashMap<String, String>().apply {
                put("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                putAll(decHeaders)
                putAll(extractHeaderMap(entry.get("headers")))
            }
            val unwrapped = unwrapProxyPayload(rawUrl, apiBase, playHeaders)
            if (!unwrapped.url.startsWith("http", ignoreCase = true)) continue

            val lowerUrl = unwrapped.url.lowercase(Locale.US)
            val rawType = entry.stringOrNull("type")?.lowercase(Locale.US).orEmpty()
            val isMkv = rawType == "mkv" || Regex("""\.mkv(?:\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(lowerUrl)
            val isDash = rawType == "dash" || rawType == "mpd" || Regex("""\.mpd(?:\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(lowerUrl)
            val isHls = !isMkv && !isDash && (
                rawType == "hls" ||
                    lowerUrl.contains(".m3u8") ||
                    lowerUrl.contains("master.txt") ||
                    lowerUrl.contains("/hls/")
                )

            val (mediaType, mimeType) = when {
                isDash -> StreamMediaType.DASH to MimeTypes.APPLICATION_MPD
                isMkv -> StreamMediaType.PROGRESSIVE to MimeTypes.VIDEO_MATROSKA
                isHls -> StreamMediaType.HLS to MimeTypes.APPLICATION_M3U8
                else -> StreamMediaType.PROGRESSIVE to MimeTypes.VIDEO_MP4
            }

            val fallbackQ = if (isHls || isDash) "Auto" else "1080p"
            val qualityBadge = normalizeQualityLabel(entry.stringOrNull("quality") ?: fallbackQ)
            val langRaw = entry.stringOrNull("language").orEmpty()
            val (langs, audioBadge, isMulti) = resolveAudioInfo(langRaw)

            streams.add(
                StreamItem(
                    url = unwrapped.url,
                    headers = unwrapped.headers,
                    mediaType = mediaType,
                    mimeType = mimeType,
                    title = title,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME,
                    serverName = "FMovies $serverLabel",
                    qualityBadge = qualityBadge,
                    audioInfo = audioBadge,
                    audioLanguages = langs,
                    isMultiAudio = isMulti,
                    isDirectFile = mediaType == StreamMediaType.PROGRESSIVE,
                    stripDefaultReferer = unwrapped.stripDefaultReferer
                )
            )
        }
        return streams to subs.distinctBy { it.url }
    }

    internal fun parseVidrockResponse(
        rawJson: String,
        title: String,
        vidrockOrigin: String
    ): List<StreamItem> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val originSlash = "${vidrockOrigin.trimEnd('/')}/"
        val headers = mapOf(
            "User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT,
            "Referer" to originSlash
        )

        val out = ArrayList<StreamItem>()
        for ((srvName, el) in root.entrySet()) {
            val entry = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val encUrl = entry.stringOrNull("url") ?: continue
            val decryptedUrl = decryptVidrockUrl(encUrl) ?: continue
            if (!decryptedUrl.startsWith("http", ignoreCase = true) || DEAD_HOST_REGEX.containsMatchIn(decryptedUrl)) {
                continue
            }

            val sanitized = sanitizeCdnHeaders(decryptedUrl, headers)
            val rawType = entry.stringOrNull("type")?.lowercase(Locale.US).orEmpty()
            val isHls = rawType == "hls" || sanitized.url.contains(".m3u8", ignoreCase = true)
            val qualityBadge = inferQualityFromUrl(sanitized.url, "720p")
            val langRaw = entry.stringOrNull("language").orEmpty()
            val (langs, audioBadge, isMulti) = resolveAudioInfo(langRaw)

            out.add(
                StreamItem(
                    url = sanitized.url,
                    headers = sanitized.headers,
                    mediaType = if (isHls) StreamMediaType.HLS else StreamMediaType.PROGRESSIVE,
                    mimeType = if (isHls) MimeTypes.APPLICATION_M3U8 else MimeTypes.VIDEO_MP4,
                    title = title,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME,
                    serverName = "FMovies Vidrock $srvName",
                    qualityBadge = qualityBadge,
                    audioInfo = audioBadge,
                    audioLanguages = langs,
                    isMultiAudio = isMulti,
                    isDirectFile = !isHls,
                    stripDefaultReferer = sanitized.stripDefaultReferer
                )
            )
        }
        return out
    }

    private fun resolveAudioInfo(langRaw: String): Triple<List<String>, String, Boolean> {
        val clean = langRaw.trim()
        val lower = clean.lowercase(Locale.US)
        if (lower.isBlank() || lower.contains("original") || lower == "unknown" || lower == "und") {
            return Triple(listOf("en"), "English", false)
        }
        val isMultiExplicit = lower.contains("multi") || lower.contains("dual")
        val textLangs = AudioLanguageDetector.detectLanguagesFromText(clean)
        val hasExplicitEnglish = lower.contains("english") || lower.contains("eng") || lower == "en"
        val normalizedCode = AudioLanguageDetector.normalizeLanguageCode(clean)
        val combined = LinkedHashSet<String>()
        if (clean.length <= 4 && normalizedCode != "en") {
            combined.add(normalizedCode)
        } else {
            textLangs.forEach { code ->
                if (code != "en" || hasExplicitEnglish) combined.add(code)
            }
            if (combined.isEmpty()) combined.add(normalizedCode)
        }
        val langs = combined.toList().ifEmpty { listOf("en") }
        val isMulti = isMultiExplicit || langs.size > 1
        val badge = if (!isMulti && langs.size == 1) {
            AudioLanguageDetector.getDisplayLanguage(langs.first())
        } else {
            AudioLanguageDetector.buildAudioBadge(langs, clean)
        }
        return Triple(langs, badge, isMulti)
    }

    internal fun parseVdrkSubtitles(rawJson: String): List<SubtitleItem> {
        val arr = runCatching { JsonParser.parseString(rawJson).asJsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val url = (obj.stringOrNull("file") ?: obj.stringOrNull("url"))
                ?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return@mapNotNull null
            val label = obj.stringOrNull("label") ?: obj.stringOrNull("lang") ?: "English"
            val mime = if (url.contains(".srt", ignoreCase = true)) MimeTypes.APPLICATION_SUBRIP else MimeTypes.TEXT_VTT
            SubtitleItem(
                url = url,
                language = label.lowercase(Locale.US).take(16),
                label = label,
                mimeType = mime,
                source = SubtitleSource.SERVER
            )
        }.distinctBy { it.url }
    }

    suspend fun extractStreams(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (tmdbId <= 0) return@withContext emptyList()
        extractionOverrideForTest?.let { override ->
            val mocked = override(tmdbId, title, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        val siteBase = ProviderCloudSupport.getDynamicUrl(PROVIDER_ID, DEFAULT_SITE_URL, activeClient()).trimEnd('/')
        val vidnestOrigin = ProviderCloudSupport.getDynamicUrl("fmovies_vidnest_origin", DEFAULT_VIDNEST_ORIGIN, activeClient()).trimEnd('/')
        val vidnestApi = ProviderCloudSupport.getDynamicUrl("fmovies_vidnest_api", DEFAULT_VIDNEST_API_BASE, activeClient()).trimEnd('/')
        val vidrockOrigin = ProviderCloudSupport.getDynamicUrl("fmovies_vidrock_origin", DEFAULT_VIDROCK_ORIGIN, activeClient()).trimEnd('/')
        val vidrockApi = ProviderCloudSupport.getDynamicUrl("fmovies_vidrock_api", DEFAULT_VIDROCK_API_BASE, activeClient()).trimEnd('/')
        val subVdrkBase = ProviderCloudSupport.getDynamicUrl("fmovies_sub_vdrk", DEFAULT_SUB_VDRK_URL, activeClient()).trimEnd('/')

        val (vidnestResult, vidrockStreams, vdrkSubs) = coroutineScope {
            val vidnestDef = async { queryVidnest(tmdbId, title, isTv, season, episode, vidnestApi, vidnestOrigin) }
            val vidrockDef = async { queryVidrock(tmdbId, title, isTv, season, episode, vidrockApi, vidrockOrigin) }
            val subsDef = async { queryVdrkSubtitles(tmdbId, isTv, season, episode, subVdrkBase) }
            Triple(vidnestDef.await(), vidrockDef.await(), subsDef.await())
        }

        val mergedSubs = LinkedHashMap<String, SubtitleItem>()
        fun addSub(s: SubtitleItem) {
            mergedSubs.putIfAbsent("${s.language}|${s.url}", s)
        }
        vidnestResult.second.forEach(::addSub)
        vdrkSubs.forEach(::addSub)
        val aggregatedSubs = mergedSubs.values.toList()

        val rawCandidates = ArrayList<StreamItem>()
        val seenUrls = HashSet<String>()
        for (st in vidnestResult.first + vidrockStreams) {
            if (seenUrls.add(st.url)) {
                rawCandidates.add(st)
            }
        }
        if (rawCandidates.isEmpty()) return@withContext emptyList()

        val healthy = ArrayList<StreamItem>()
        for (batch in rawCandidates.chunked(5)) {
            val verifiedBatch = coroutineScope {
                batch.map { candidate ->
                    async { verifyAndNormalizeStream(candidate, aggregatedSubs) }
                }.awaitAll().filterNotNull()
            }
            for (verified in verifiedBatch) {
                healthy.add(verified)
                onStreamFound(verified)
            }
        }

        val sorted = healthy.sortedWith(
            compareByDescending<StreamItem> { if (it.audioLanguages.contains("hi")) 1 else 0 }
                .thenByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
                .thenByDescending { if (it.qualityBadge.equals("Auto", ignoreCase = true)) 1 else 0 }
        )
        if (sorted.isNotEmpty()) {
            Log.i(TAG, "Resolved ${sorted.size} healthy stream(s) for tmdb=$tmdbId ($siteBase)")
        }
        sorted
    }

    private suspend fun queryVidnest(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        apiBase: String,
        origin: String
    ): Pair<List<StreamItem>, List<SubtitleItem>> = coroutineScope {
        val pathTail = if (isTv) {
            "/tv/$tmdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}"
        } else {
            "/movie/$tmdbId"
        }
        val headers = mapOf(
            "User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT,
            "Referer" to "$origin/",
            "Origin" to origin,
            "Accept" to "application/json, text/plain, */*"
        )
        val results = VIDNEST_SERVERS.map { srv ->
            async {
                val nonce = URLEncoder.encode(generateNonceBase64Url(), "UTF-8")
                val reqUrl = "$apiBase/${srv.id}$pathTail?_n=$nonce"
                val fetched = withTimeoutOrNull(3_800L) {
                    fetchWithHeaders(reqUrl, headers)
                } ?: return@async null
                if (fetched.code !in 200..299 || fetched.body.isBlank()) return@async null
                val bodyObj = runCatching { JsonParser.parseString(fetched.body).asJsonObject }.getOrNull()
                    ?: return@async null
                val d = bodyObj.stringOrNull("d") ?: return@async null
                val n = bodyObj.stringOrNull("n") ?: return@async null
                val decJson = decryptVidnestPayload(d, n) ?: return@async null
                parseVidnestEnvelope(decJson, srv.label, title, apiBase, origin)
            }
        }.awaitAll().filterNotNull()

        val allStreams = ArrayList<StreamItem>()
        val allSubs = ArrayList<SubtitleItem>()
        for ((streams, subs) in results) {
            allStreams.addAll(streams)
            allSubs.addAll(subs)
        }
        allStreams to allSubs
    }

    private suspend fun queryVidrock(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        apiBase: String,
        origin: String
    ): List<StreamItem> {
        val url = if (isTv) {
            "$apiBase/tv/$tmdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}"
        } else {
            "$apiBase/movie/$tmdbId"
        }
        val headers = mapOf(
            "User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT,
            "Referer" to "$origin/",
            "Accept" to "application/json, text/plain, */*"
        )
        val fetched = withTimeoutOrNull(6_000L) {
            fetchWithHeaders(url, headers)
        } ?: return emptyList()
        if (fetched.code !in 200..299 || fetched.body.isBlank()) return emptyList()
        return parseVidrockResponse(fetched.body, title, origin)
    }

    private suspend fun queryVdrkSubtitles(
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int,
        subBase: String
    ): List<SubtitleItem> {
        val url = if (isTv) {
            "$subBase/tv/$tmdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}"
        } else {
            "$subBase/movie/$tmdbId"
        }
        val fetched = withTimeoutOrNull(2_500L) {
            fetchWithHeaders(url, mapOf("User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT))
        } ?: return emptyList()
        if (fetched.code !in 200..299 || fetched.body.isBlank()) return emptyList()
        return parseVdrkSubtitles(fetched.body)
    }

    private suspend fun verifyAndNormalizeStream(
        candidate: StreamItem,
        subtitles: List<SubtitleItem>
    ): StreamItem? {
        var current = candidate
        var reqHeaders = LinkedHashMap(current.headers)
        if (current.mediaType == StreamMediaType.PROGRESSIVE) {
            reqHeaders["Range"] = "bytes=0-1023"
        }

        var res = fetchWith429Retry(current.url, reqHeaders, 4_500L) ?: return null
        if (res.code != 200 && res.code != 206) {
            val fallback = unwrapFullProxyFallback(current.url, current.headers) ?: return null
            val fbLower = fallback.url.lowercase(Locale.US)
            val (fbMediaType, fbMime, fbDirect) = when {
                Regex("""\.mpd(?:\?|$)""").containsMatchIn(fbLower) ->
                    Triple(StreamMediaType.DASH, MimeTypes.APPLICATION_MPD, false)
                Regex("""\.mkv(?:\?|$)""").containsMatchIn(fbLower) ->
                    Triple(StreamMediaType.PROGRESSIVE, MimeTypes.VIDEO_MATROSKA, true)
                Regex("""\.mp4(?:\?|$)""").containsMatchIn(fbLower) ->
                    Triple(StreamMediaType.PROGRESSIVE, MimeTypes.VIDEO_MP4, true)
                else ->
                    Triple(current.mediaType, current.mimeType, current.isDirectFile)
            }
            current = current.copy(
                url = fallback.url,
                headers = fallback.headers,
                mediaType = fbMediaType,
                mimeType = fbMime,
                isDirectFile = fbDirect,
                stripDefaultReferer = fallback.stripDefaultReferer
            )
            reqHeaders = LinkedHashMap(current.headers)
            if (current.mediaType == StreamMediaType.PROGRESSIVE) {
                reqHeaders["Range"] = "bytes=0-1023"
            }
            res = fetchWith429Retry(current.url, reqHeaders, 4_500L) ?: return null
            if (res.code != 200 && res.code != 206) return null
        }

        val ct = res.contentType.lowercase(Locale.US)
        if (current.mediaType == StreamMediaType.DASH || ct.contains("dash+xml") ||
            Regex("""\.mpd(?:\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(current.url)
        ) {
            if (!res.body.contains("<MPD")) return null
            return current.copy(
                mediaType = StreamMediaType.DASH,
                mimeType = MimeTypes.APPLICATION_MPD,
                isDirectFile = false,
                subtitles = subtitles
            )
        }

        if (current.mediaType == StreamMediaType.PROGRESSIVE) {
            if (ct.contains("text/html") && !res.body.trimStart().startsWith("#EXTM3U")) {
                return null
            }
            return current.copy(subtitles = subtitles)
        }

        if (current.mediaType == StreamMediaType.HLS || ct.contains("mpegurl") || res.body.contains("#EXTM3U")) {
            val m3u = res.body
            if (!m3u.contains("#EXTM3U")) return null

            val variantCount = STREAM_INF_REGEX.findAll(m3u).count()
            val updatedQuality = if (current.qualityBadge.equals("Auto", ignoreCase = true)) {
                val maxMatch = RESOLUTION_REGEX.findAll(m3u).maxByOrNull { match ->
                    val w = match.groupValues[1].toIntOrNull() ?: 0
                    val h = match.groupValues[2].toIntOrNull() ?: 0
                    maxOf(h, w)
                }
                if (maxMatch != null) {
                    bucketResolution(
                        maxMatch.groupValues[1].toIntOrNull() ?: 0,
                        maxMatch.groupValues[2].toIntOrNull() ?: 0
                    )
                } else {
                    current.qualityBadge
                }
            } else {
                current.qualityBadge
            }

            val nextEntry = firstHlsEntry(m3u) ?: return null
            var nextUrl = resolveRelativeUri(nextEntry, res.finalUrl.ifBlank { current.url })
            if (variantCount > 0) {
                val variantRes = fetchWith429Retry(nextUrl, current.headers, 3_500L) ?: return null
                if (variantRes.code !in 200..299 || !variantRes.body.contains("#EXTM3U")) return null
                val segEntry = firstHlsEntry(variantRes.body) ?: return null
                nextUrl = resolveRelativeUri(segEntry, variantRes.finalUrl.ifBlank { nextUrl })
            }

            val segHeaders = LinkedHashMap(current.headers).apply { put("Range", "bytes=0-127") }
            val segRes = fetchWith429Retry(nextUrl, segHeaders, 4_000L) ?: return null
            if (segRes.code !in 200..399) return null
            val segCt = segRes.contentType.lowercase(Locale.US)
            if (segCt.contains("image/png") || segCt.contains("text/html") || segCt.contains("application/json")) {
                return null
            }
            val head = segRes.body.take(64)
            if ((head.contains("PNG") && head.contains("IHDR")) ||
                Regex("""<(?:!doctype|html)\b""", RegexOption.IGNORE_CASE).containsMatchIn(head)
            ) {
                return null
            }

            return current.copy(
                mediaType = StreamMediaType.HLS,
                mimeType = MimeTypes.APPLICATION_M3U8,
                qualityBadge = updatedQuality,
                isDirectFile = false,
                subtitles = subtitles
            )
        }

        if (ct.contains("text/html") && !res.body.trimStart().startsWith("#EXTM3U")) {
            return null
        }
        return current.copy(subtitles = subtitles)
    }

    private suspend fun fetchWith429Retry(
        url: String,
        headers: Map<String, String>,
        timeoutMs: Long
    ): FetchResult? {
        val first = withTimeoutOrNull(timeoutMs) { fetchWithHeaders(url, headers, maxBodyBytes = 256 * 1024) }
        if (first != null && first.code == 429) {
            delay(350L)
            return withTimeoutOrNull(timeoutMs) { fetchWithHeaders(url, headers, maxBodyBytes = 256 * 1024) }
        }
        return first
    }

    private suspend fun fetchWithHeaders(
        url: String,
        headers: Map<String, String>,
        maxBodyBytes: Int = 2 * 1024 * 1024
    ): FetchResult? = suspendCancellableCoroutine { cont ->
        val reqBuilder = Request.Builder().url(url)
        headers.forEach { (k, v) ->
            if (k.isNotBlank()) reqBuilder.header(k, v)
        }
        val call = activeClient().newCall(reqBuilder.build())
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                val result = response.use { resp ->
                    val ct = resp.header("Content-Type").orEmpty()
                    val len = resp.header("Content-Length")?.toLongOrNull() ?: 0L
                    val bodyStr = runCatching {
                        val source = resp.body?.source() ?: return@runCatching ""
                        source.request(maxBodyBytes.toLong())
                        val size = minOf(source.buffer.size, maxBodyBytes.toLong()).toInt()
                        val bytes = source.buffer.readByteArray(size.toLong())
                        String(bytes, Charsets.UTF_8)
                    }.getOrDefault("")
                    FetchResult(
                        code = resp.code,
                        finalUrl = resp.request.url.toString(),
                        contentType = ct,
                        contentLength = len,
                        body = bodyStr
                    )
                }
                if (cont.isActive) cont.resume(result)
            }
        })
    }

    private fun firstHlsEntry(m3u: String): String? {
        for (rawLine in m3u.lineSequence()) {
            val line = rawLine.trim()
            if (line.isNotEmpty() && !line.startsWith("#")) return line
        }
        return null
    }

    private fun resolveRelativeUri(rel: String, base: String): String {
        val clean = rel.trim()
        if (clean.startsWith("http", ignoreCase = true)) return clean
        return runCatching { URI(base).resolve(clean).toString() }.getOrElse { clean }
    }

    private fun collectSubtitles(
        el: JsonElement?,
        apiBase: String,
        apiHeaders: Map<String, String>,
        out: MutableList<SubtitleItem>
    ) {
        if (el == null || !el.isJsonArray) return
        for (item in el.asJsonArray) {
            val obj = item?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val rawUrl = obj.stringOrNull("url") ?: continue
            val unwrapped = unwrapProxyPayload(rawUrl, apiBase, apiHeaders)
            if (!unwrapped.url.startsWith("http", ignoreCase = true)) continue
            val label = obj.stringOrNull("language") ?: obj.stringOrNull("lang") ?: obj.stringOrNull("label") ?: "English"
            val mime = if (unwrapped.url.contains(".srt", ignoreCase = true)) MimeTypes.APPLICATION_SUBRIP else MimeTypes.TEXT_VTT
            out.add(
                SubtitleItem(
                    url = unwrapped.url,
                    language = label.lowercase(Locale.US).take(16),
                    label = label,
                    mimeType = mime,
                    source = SubtitleSource.SERVER
                )
            )
        }
    }

    private fun collectObjectArray(el: JsonElement?, out: MutableList<JsonObject>) {
        if (el == null || !el.isJsonArray) return
        for (item in el.asJsonArray) {
            if (item != null && item.isJsonObject) {
                out.add(item.asJsonObject)
            }
        }
    }

    private fun extractHeaderMap(el: JsonElement?): Map<String, String> {
        if (el == null || !el.isJsonObject) return emptyMap()
        val map = LinkedHashMap<String, String>()
        el.asJsonObject.entrySet().forEach { (k, v) ->
            if (k.isNotBlank() && v != null && !v.isJsonNull && v.isJsonPrimitive) {
                map[k] = v.asString
            }
        }
        return map
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return el.asString?.trim()?.takeIf { it.isNotEmpty() }
    }
}
