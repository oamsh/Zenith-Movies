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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream
import java.net.URI
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Native provider for CineSrc (`https://cinesrc.st/`).
 *
 * Supports movies (`/embed/movie/{tmdbId}`) and TV episodes (`/embed/tv/{tmdbId}?s={s}&e={e}`):
 * - Runs the page's built-in WASM/challenge & ECDH/AES-GCM server resolver in an ad-blocked
 *   off-screen [WebView] while hooking decrypted `/api/q0sbvslkjwk6` payloads incrementally.
 * - Fetches multi-language external `.srt` subtitles directly from `https://subs.bright67.online/search`
 *   in parallel and merges them with built-in server captions and `/api/subtitles/search`.
 * - Verifies multi-resolution HLS (`1080p`/`720p`, including wrapped `.jpg`/`.png`/`.jpeg` segments
 *   and `init.mp4` fMP4 maps) and progressive streams, plus multi-audio/regional servers
 *   (`Nebula`, `Light`, `Thunder`, `Paris (FR&ENG)`, `Brisa (ES/LAT)`).
 */
object CineSrcProvider {

    private const val TAG = "CineSrcProvider"
    const val PROVIDER_ID = "cinesrc"
    const val PROVIDER_NAME = "CineSrc"

    internal const val DEFAULT_BASE_URL = "https://cinesrc.st"
    internal const val DEFAULT_SUB_BASE_URL = "https://subs.bright67.online"
    internal const val CHROME_USER_AGENT = UserAgent.MODERN_MOBILE_CHROME

    private const val WEBVIEW_TIMEOUT_MS = 26_000L
    private const val SECONDARY_SETTLE_WINDOW_MS = 2_800L
    private const val JS_POLL_INTERVAL_MS = 250L
    private const val SUBTITLE_HTTP_TIMEOUT_MS = 2_200L
    private const val MAX_SUBS_PER_LANGUAGE = 3

    internal val EXTRA_PROBE_SERVERS = listOf(
        "light", "thunder", "erebus", "ember", "comet", "frost",
        "wave", "aurora", "storm", "river", "surge", "mist",
        "tempest", "blizzard", "paris", "brisa"
    )

    private val SERVER_URL_KEYWORDS = listOf(
        "nebula", "light", "thunder", "erebus", "ember", "comet",
        "frost", "wave", "aurora", "storm", "river", "surge",
        "mist", "tempest", "blizzard", "paris", "brisa", "nova"
    )

    private val BLOCKED_HOST_MARKERS = listOf(
        "cineflix.st",
        "dafapromo.com",
        "ajio.com",
        "adexchangerapid",
        "profiton",
        "doubleclick",
        "googlesyndication",
        "popads",
        "onclick"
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

    private val httpClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    internal data class SourceCandidate(
        val url: String,
        val sourceLabel: String,
        val serverId: String,
        val declaredHeight: Int
    )

    internal data class DecryptedProviderPayload(
        val serverId: String,
        val sources: List<SourceCandidate>,
        val captions: List<SubtitleItem>
    )

    internal data class CollectedCineSrcSession(
        val payloads: List<DecryptedProviderPayload> = emptyList(),
        val subtitleJsons: List<String> = emptyList(),
        val cookie: String? = null,
        val userAgent: String = CHROME_USER_AGENT
    )

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var baseUrlOverrideForTest: String? = null

    @Volatile
    internal var subtitleBaseUrlOverrideForTest: String? = null

    @Volatile
    internal var sessionCollectorOverrideForTest:
        (suspend (embedUrl: String, isTv: Boolean, season: Int, episode: Int) -> CollectedCineSrcSession?)? = null

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        baseUrlOverrideForTest = null
        subtitleBaseUrlOverrideForTest = null
        sessionCollectorOverrideForTest = null
        extractionOverrideForTest = null
    }

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: httpClient

    private fun activeBaseUrl(): String =
        (baseUrlOverrideForTest
            ?: ProviderCloudSupport.getDynamicUrl(PROVIDER_ID, DEFAULT_BASE_URL, activeClient()))
            .trimEnd('/')

    private fun activeSubtitleBaseUrl(): String =
        (subtitleBaseUrlOverrideForTest
            ?: ProviderCloudSupport.getDynamicUrl("cinesrc_sub", DEFAULT_SUB_BASE_URL, activeClient()))
            .trimEnd('/')

    internal fun buildEmbedUrl(baseUrl: String, tmdbId: Int, isTv: Boolean, season: Int, episode: Int): String {
        val clean = baseUrl.trimEnd('/')
        return if (isTv) {
            "$clean/embed/tv/$tmdbId?s=${season.coerceAtLeast(1)}&e=${episode.coerceAtLeast(1)}"
        } else {
            "$clean/embed/movie/$tmdbId"
        }
    }

    internal fun isBlockedAdOrTrackerUrl(url: String): Boolean {
        if (WebViewEmbedSniffer.isBlockedAdOrTrackerUrl(url)) return true
        val lower = url.lowercase(Locale.US)
        return BLOCKED_HOST_MARKERS.any { lower.contains(it) }
    }

    internal fun isCapturableStreamNetworkUrl(url: String): Boolean {
        if (url.isBlank() || isBlockedAdOrTrackerUrl(url)) return false
        val lower = url.lowercase(Locale.US)
        val rawPath = runCatching { URI(lower).path }.getOrNull()
            ?: lower.substringBefore('?').substringBefore('#')
        if (rawPath.contains("/audio/") ||
            rawPath.contains("/audio-") ||
            rawPath.endsWith("/audio.m3u8") ||
            rawPath.contains("/init.") ||
            rawPath.contains("/init-") ||
            rawPath.contains("/seg-")
        ) {
            return false
        }
        return WebViewEmbedSniffer.classifyStreamUrl(url) != null ||
            rawPath.endsWith("/m3u8") ||
            rawPath.contains("/stream/m3u8")
    }

    internal fun isChildVariantPlaylistUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        val rawPath = runCatching { URI(lower).path }.getOrNull()
            ?: lower.substringBefore('?').substringBefore('#')
        return Regex("""/(?:\d{3,4}p|v)/[^/]+\.m3u8$""").containsMatchIn(rawPath)
    }

    internal fun inferServerIdFromStreamUrl(url: String): String {
        val lower = url.lowercase(Locale.US)
        return SERVER_URL_KEYWORDS.firstOrNull { lower.contains(it) } ?: "nebula"
    }

    internal fun parseDecryptedProviderJson(
        serverId: String,
        payloadJson: String,
        baseUrl: String
    ): DecryptedProviderPayload? {
        if (payloadJson.isBlank()) return null
        val root = runCatching { JsonParser.parseString(payloadJson).asJsonObject }.getOrNull() ?: return null
        val urlArr = root.get("url")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null

        val sources = ArrayList<SourceCandidate>()
        for (el in urlArr) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val rawUrl = obj.get("url")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val absUrl = HlsManifestInspectHelper.resolveRelativeUri(rawUrl, baseUrl)
            if (!absUrl.startsWith("http", ignoreCase = true)) continue

            val sourceLabel = obj.get("source")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val labelText = obj.get("label")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val heightFromField = obj.get("height")?.takeIf { it.isJsonPrimitive }
                ?.let { runCatching { it.asInt }.getOrNull() } ?: 0
            val heightFromLabel = Regex("""(\d{3,4})\s*p?""", RegexOption.IGNORE_CASE)
                .find("$labelText $sourceLabel")
                ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            sources.add(
                SourceCandidate(
                    url = absUrl,
                    sourceLabel = sourceLabel.ifBlank { labelText },
                    serverId = serverId.ifBlank { "nebula" },
                    declaredHeight = maxOf(heightFromField, heightFromLabel)
                )
            )
        }
        val captions = parseSubtitleJsonArray(root.get("captions"), baseUrl)
        if (sources.isEmpty() && captions.isEmpty()) return null
        return DecryptedProviderPayload(
            serverId = serverId.ifBlank { "nebula" },
            sources = sources,
            captions = captions
        )
    }

    internal fun parseSubtitleJsonResponse(rawJson: String?, baseUrl: String): List<SubtitleItem> {
        val trimmed = rawJson?.trim().orEmpty()
        if (trimmed.isBlank()) return emptyList()
        val parsed = runCatching { JsonParser.parseString(trimmed) }.getOrNull() ?: return emptyList()
        return parseSubtitleJsonArray(parsed, baseUrl)
    }

    internal fun parseSubtitleJsonArray(element: JsonElement?, baseUrl: String): List<SubtitleItem> {
        val arr = when {
            element == null || element.isJsonNull -> return emptyList()
            element.isJsonArray -> element.asJsonArray
            element.isJsonObject -> element.asJsonObject.get("subtitles")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: element.asJsonObject.get("captions")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: return emptyList()
            else -> return emptyList()
        }

        val seenUrls = HashSet<String>()
        val perLangCount = HashMap<String, Int>()
        val out = ArrayList<SubtitleItem>()

        for (el in arr) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val rawUrl = obj.get("url")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                ?: obj.get("r2Url")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                ?: continue
            val absUrl = HlsManifestInspectHelper.resolveRelativeUri(rawUrl, baseUrl)
            if (!absUrl.startsWith("http", ignoreCase = true) || !seenUrls.add(absUrl)) continue

            val rawLang = obj.get("language")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
            val rawDisplay = obj.get("display")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                ?: obj.get("languageName")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
            val normLang = normalizeSubtitleLang(rawLang, rawDisplay)
            val count = perLangCount.getOrDefault(normLang, 0)
            if (count >= MAX_SUBS_PER_LANGUAGE) continue
            perLangCount[normLang] = count + 1

            val baseDisplay = AudioLanguageDetector.getDisplayLanguage(normLang).takeIf {
                it.isNotBlank() && !it.equals(normLang, ignoreCase = true)
            } ?: rawDisplay?.takeIf { it.isNotBlank() } ?: "English"

            val forced = obj.get("forced")?.takeIf { it.isJsonPrimitive }
                ?.let { runCatching { it.asBoolean }.getOrDefault(false) } == true ||
                obj.get("isForced")?.takeIf { it.isJsonPrimitive }
                    ?.let { runCatching { it.asBoolean }.getOrDefault(false) } == true

            val cleanLabel = buildString {
                if (!rawDisplay.isNullOrBlank()) {
                    append(rawDisplay)
                } else {
                    append(baseDisplay)
                }
                if (forced && !rawDisplay.orEmpty().contains("forced", ignoreCase = true)) {
                    append(" · Forced")
                }
                if (count > 0) {
                    append(" (").append(count + 1).append(')')
                }
            }

            HlsManifestInspectHelper.buildSubtitleItem(
                url = absUrl,
                language = normLang,
                label = cleanLabel,
                source = SubtitleSource.SERVER
            )?.let { item ->
                val formatHint = obj.get("format")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.lowercase(Locale.US)
                val mime = when (formatHint) {
                    "srt" -> MimeTypes.APPLICATION_SUBRIP
                    "vtt" -> MimeTypes.TEXT_VTT
                    "ass", "ssa" -> MimeTypes.TEXT_SSA
                    else -> item.mimeType
                }
                out.add(item.copy(mimeType = mime))
            }
        }

        return rankSubtitles(out)
    }

    private fun normalizeSubtitleLang(rawLang: String?, rawDisplay: String?): String {
        val candidate = listOf(rawLang, rawDisplay)
            .mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .firstOrNull { !it.equals("und", ignoreCase = true) && !it.equals("ea", ignoreCase = true) }
            ?: rawLang
            ?: rawDisplay
            ?: "en"
        val lower = candidate.lowercase(Locale.US)
        return when {
            lower.contains("chinese") -> "zh"
            lower.contains("indonesian") -> "id"
            lower.contains("vietnamese") -> "vi"
            lower.contains("turkish") -> "tr"
            lower.contains("arabic") -> "ar"
            lower.contains("persian") || lower.contains("farsi") -> "fa"
            lower.contains("danish") -> "da"
            lower.contains("greek") -> "el"
            lower.contains("polish") -> "pl"
            lower.contains("dutch") -> "nl"
            lower.contains("swedish") -> "sv"
            lower.contains("norwegian") -> "no"
            lower.contains("romanian") -> "ro"
            lower.contains("ukrainian") -> "uk"
            else -> AudioLanguageDetector.normalizeLanguageCode(candidate)
        }
    }

    internal fun rankSubtitles(items: List<SubtitleItem>): List<SubtitleItem> {
        return items.distinctBy { it.url }.sortedWith(
            compareBy<SubtitleItem> { SUB_LANGUAGE_PRIORITY[it.language] ?: 50 }
                .thenBy { it.label?.lowercase(Locale.US).orEmpty() }
        )
    }

    internal fun buildMediaHeaders(
        streamUrl: String,
        baseUrl: String,
        cookie: String? = null,
        userAgent: String = CHROME_USER_AGENT
    ): LinkedHashMap<String, String> {
        val cleanBase = baseUrl.trimEnd('/')
        val headers = linkedMapOf(
            "User-Agent" to userAgent,
            "Origin" to cleanBase,
            "Referer" to "$cleanBase/"
        )
        val baseHost = runCatching { URI(cleanBase).host?.lowercase(Locale.US) }.getOrNull()
        val targetHost = runCatching { URI(streamUrl).host?.lowercase(Locale.US) }.getOrNull()
        if (!cookie.isNullOrBlank() && baseHost != null && targetHost == baseHost) {
            headers["Cookie"] = cookie
        }
        return headers
    }

    internal fun resolveServerAudioMetadata(
        serverId: String,
        manifestLangs: List<String>,
        originalLanguage: String?
    ): Triple<String, List<String>, Boolean> {
        val langs = LinkedHashSet<String>()
        when (serverId.trim().lowercase(Locale.US)) {
            "paris" -> {
                langs.add("fr")
                langs.add("en")
            }
            "brisa" -> {
                langs.add("es")
            }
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
            AudioLanguageDetector.getDisplayLanguage(list.first())
        }
        return Triple(display, list, isMulti)
    }

    internal fun formatServerDisplayName(serverId: String): String {
        return when (serverId.trim().lowercase(Locale.US)) {
            "nebula" -> "Nebula"
            "paris" -> "Paris (FR & ENG)"
            "brisa" -> "Brisa (ES/LAT)"
            "" -> "Nebula"
            else -> serverId.trim().replaceFirstChar { it.titlecase(Locale.US) }
        }
    }

    suspend fun extractStreams(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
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
        val embedUrl = buildEmbedUrl(baseUrl, tmdbId, isTv, safeSeason, safeEpisode)

        val subtitleLock = Any()
        val collectedSubs = ArrayList<SubtitleItem>()
        val verifiedLock = Any()
        val verifiedStreams = ArrayList<StreamItem>()
        val seenStreamUrls = ConcurrentHashMap.newKeySet<String>()
        val emittedStreamUrls = ConcurrentHashMap.newKeySet<String>()
        val activeCookieRef = java.util.concurrent.atomic.AtomicReference<String?>(null)

        fun addSubtitles(items: List<SubtitleItem>) {
            if (items.isEmpty()) return
            synchronized(subtitleLock) {
                collectedSubs.addAll(items)
            }
        }

        fun snapshotSubtitles(): List<SubtitleItem> = synchronized(subtitleLock) {
            rankSubtitles(collectedSubs)
        }

        // Parallel direct subtitle query (https://subs.bright67.online/search?id=...&season=...&episode=...)
        val externalSubJob = async {
            val subs = fetchDirectBrightSubtitles(client, tmdbId, isTv, safeSeason, safeEpisode)
            addSubtitles(subs)
            subs
        }

        supervisorScope {
            val verifyScope = this
            val verificationCallbackRef =
                java.util.concurrent.atomic.AtomicReference<((verified: Boolean, serverId: String) -> Unit)?>(null)

            fun dispatchPayload(payload: DecryptedProviderPayload) {
                addSubtitles(payload.captions)
                for (cand in payload.sources) {
                    if (!seenStreamUrls.add(cand.url)) continue
                    verifyScope.launch {
                        val item = verifyAndBuildStreamItem(
                            client = client,
                            cand = cand,
                            title = title,
                            baseUrl = baseUrl,
                            cookie = activeCookieRef.get(),
                            originalLanguage = originalLanguage,
                            currentSubtitles = snapshotSubtitles()
                        )
                        if (item == null) {
                            verificationCallbackRef.get()?.invoke(false, cand.serverId)
                            return@launch
                        }

                        synchronized(verifiedLock) {
                            verifiedStreams.add(item)
                        }
                        if (emittedStreamUrls.add(item.url)) {
                            onStreamFound(item)
                        }
                        verificationCallbackRef.get()?.invoke(true, cand.serverId)
                    }
                }
            }

            val overrideCollector = sessionCollectorOverrideForTest
            if (overrideCollector != null) {
                val session = overrideCollector(embedUrl, isTv, safeSeason, safeEpisode)
                if (session != null) {
                    activeCookieRef.set(session.cookie)
                    session.subtitleJsons.forEach { rawJson ->
                        addSubtitles(parseSubtitleJsonResponse(rawJson, baseUrl))
                    }
                    session.payloads.forEach { payload ->
                        dispatchPayload(payload)
                    }
                }
            } else {
                collectSessionViaWebView(
                    embedUrl = embedUrl,
                    baseUrl = baseUrl,
                    tmdbId = tmdbId,
                    isTv = isTv,
                    season = safeSeason,
                    episode = safeEpisode,
                    onVerificationHandlerReady = { handler -> verificationCallbackRef.set(handler) },
                    onCookieObserved = { cookie ->
                        if (!cookie.isNullOrBlank()) activeCookieRef.set(cookie)
                    },
                    onSubtitleJsonObserved = { rawJson ->
                        addSubtitles(parseSubtitleJsonResponse(rawJson, baseUrl))
                    },
                    onProviderPayloadObserved = { serverId, rawPayloadJson ->
                        val parsed = parseDecryptedProviderJson(serverId, rawPayloadJson, baseUrl)
                        if (parsed != null) {
                            dispatchPayload(parsed)
                        }
                    }
                )
            }
        }

        withTimeoutOrNull(800L) { externalSubJob.await() }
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
                compareByDescending<StreamItem> { if (it.serverName.contains("Nebula", ignoreCase = true)) 1 else 0 }
                    .thenByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
                    .thenByDescending { if (it.isMultiAudio) 1 else 0 }
                    .thenByDescending { if (it.mediaType == StreamMediaType.HLS) 1 else 0 }
            )
        }

        if (sorted.isNotEmpty()) {
            Log.i(TAG, "Resolved ${sorted.size} CineSrc stream(s) & ${finalAllSubtitles.size} subtitle(s) for tmdb=$tmdbId")
        }
        sorted
    }

    private suspend fun fetchDirectBrightSubtitles(
        client: OkHttpClient,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<SubtitleItem> {
        val subBase = activeSubtitleBaseUrl()
        val url = if (isTv) {
            "$subBase/search?id=$tmdbId&season=$season&episode=$episode"
        } else {
            "$subBase/search?id=$tmdbId"
        }
        val res = HlsManifestInspectHelper.executeHttp(
            client = client,
            url = url,
            headers = mapOf("User-Agent" to CHROME_USER_AGENT),
            timeoutMs = SUBTITLE_HTTP_TIMEOUT_MS,
            maxBodyBytes = 512 * 1024
        ) ?: return emptyList()
        if (res.code !in 200..299 || res.body.isBlank()) return emptyList()
        return parseSubtitleJsonResponse(res.body, subBase)
    }

    private suspend fun verifyAndBuildStreamItem(
        client: OkHttpClient,
        cand: SourceCandidate,
        title: String,
        baseUrl: String,
        cookie: String?,
        originalLanguage: String?,
        currentSubtitles: List<SubtitleItem>
    ): StreamItem? {
        val headers = buildMediaHeaders(cand.url, baseUrl, cookie)
        val isHls = cand.sourceLabel.contains("hls", ignoreCase = true) ||
            cand.url.contains(".m3u8", ignoreCase = true) ||
            cand.url.contains("m3u8", ignoreCase = true)

        val srvName = formatServerDisplayName(cand.serverId)

        if (!isHls) {
            if (!HlsManifestInspectHelper.probeProgressivePlayable(client, cand.url, headers)) {
                return null
            }
            val (audioInfo, audioLangs, isMulti) = resolveServerAudioMetadata(
                serverId = cand.serverId,
                manifestLangs = emptyList(),
                originalLanguage = originalLanguage
            )
            val badge = qualityBadgeFromHeight(cand.declaredHeight)
            val serverLabel = buildString {
                append("CineSrc ").append(srvName)
                if (badge != "Auto") append(" · ").append(badge)
            }
            return StreamItem(
                url = cand.url,
                headers = headers,
                mediaType = StreamMediaType.PROGRESSIVE,
                mimeType = if (cand.url.contains(".mkv", ignoreCase = true)) {
                    MimeTypes.VIDEO_MATROSKA
                } else {
                    MimeTypes.VIDEO_MP4
                },
                title = title,
                subtitles = currentSubtitles,
                providerId = PROVIDER_ID,
                providerName = PROVIDER_NAME,
                serverName = serverLabel,
                qualityBadge = badge,
                audioInfo = audioInfo,
                audioLanguages = audioLangs,
                isMultiAudio = isMulti,
                isDirectFile = true,
                stripDefaultReferer = true
            )
        }

        // Bright67 Nebula & CineSrc CDNs serve valid HLS manifests and segments under wrapped .jpg/.png/.jpeg URLs
        val manifest = HlsManifestInspectHelper.probeHlsStreamPlayable(
            client = client,
            streamUrl = cand.url,
            headers = headers,
            allowWrappedImageContentType = true
        ) ?: return null

        val mergedSubs = rankSubtitles(
            HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
                manifest.embeddedSubtitles,
                currentSubtitles
            )
        )
        val (audioInfo, audioLangs, isMulti) = resolveServerAudioMetadata(
            serverId = cand.serverId,
            manifestLangs = manifest.audioLanguages,
            originalLanguage = originalLanguage
        )
        val qualityBadge = manifest.variants.firstOrNull()?.qualityLabel
            ?.takeUnless { it.equals("Auto", ignoreCase = true) }
            ?: qualityBadgeFromHeight(cand.declaredHeight)
        val variantChain = manifest.variants.map { it.qualityLabel }.distinct()
            .takeIf { it.size > 1 }?.joinToString("/") ?: qualityBadge

        val serverLabel = buildString {
            append("CineSrc ").append(srvName)
            if (isMulti) {
                append(" (Multi-Audio)")
            } else if (audioInfo != "English" && audioInfo != "Original Audio") {
                append(" (").append(audioInfo).append(')')
            }
            if (variantChain != "Auto") {
                append(" · ").append(variantChain)
            }
        }

        return StreamItem(
            url = cand.url,
            headers = headers,
            cookie = cookie?.takeIf {
                URI(cand.url).host.equals(URI(baseUrl).host, ignoreCase = true)
            },
            mediaType = StreamMediaType.HLS,
            mimeType = MimeTypes.APPLICATION_M3U8,
            title = title,
            subtitles = mergedSubs,
            providerId = PROVIDER_ID,
            providerName = PROVIDER_NAME,
            serverName = serverLabel,
            qualityBadge = qualityBadge,
            audioInfo = audioInfo,
            audioLanguages = audioLangs,
            isMultiAudio = isMulti,
            isDirectFile = false,
            stripDefaultReferer = true
        )
    }

    private fun qualityBadgeFromHeight(height: Int): String = when {
        height >= 2000 -> "4K"
        height >= 1000 -> "1080p"
        height >= 700 -> "720p"
        height >= 450 -> "480p"
        height >= 320 -> "360p"
        else -> "Auto"
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private suspend fun collectSessionViaWebView(
        embedUrl: String,
        baseUrl: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onVerificationHandlerReady: ((verified: Boolean, serverId: String) -> Unit) -> Unit,
        onCookieObserved: (String?) -> Unit,
        onSubtitleJsonObserved: (String) -> Unit,
        onProviderPayloadObserved: (serverId: String, payloadJson: String) -> Unit
    ) {
        val appContext = runCatching { ZenithApp.instance.applicationContext }.getOrNull() ?: return
        val mainHandler = Handler(Looper.getMainLooper())
        val extraServersJson = EXTRA_PROBE_SERVERS.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        val apiType = if (isTv) "show" else "movie"

        withTimeoutOrNull(WEBVIEW_TIMEOUT_MS) {
            suspendCancellableCoroutine<Unit> { cont ->
                val finished = AtomicBoolean(false)
                val verifiedStreamFound = AtomicBoolean(false)
                val settlePosted = AtomicBoolean(false)
                val hookInjected = AtomicBoolean(false)
                val installedServiceWorker = AtomicBoolean(false)
                val seenNetworkUrls = ConcurrentHashMap.newKeySet<String>()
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
                                    "try{window.__cinesrcHasVerified=true;document.querySelectorAll('video,audio').forEach(function(m){m.muted=true;m.volume=0;m.pause();});}catch(e){}",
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
                                    "try{window.__cinesrcAdvanceNextServer && window.__cinesrcAdvanceNextServer($safeId);}catch(e){}",
                                    null
                                )
                            }
                        }
                    }
                }

                fun handleProviderPayload(serverId: String, payloadJson: String) {
                    if (finished.get() || payloadJson.isBlank()) return
                    onCookieObserved(runCatching { CookieManager.getInstance().getCookie(embedUrl) }.getOrNull())
                    onProviderPayloadObserved(serverId, payloadJson)
                }

                fun dispatchNetworkStreamUrl(rawUrl: String, sourceTag: String, serverHint: String? = null) {
                    if (finished.get() || !isCapturableStreamNetworkUrl(rawUrl)) return
                    if (isChildVariantPlaylistUrl(rawUrl) && seenNetworkUrls.any { it.contains("master.m3u8", ignoreCase = true) }) {
                        return
                    }
                    if (!seenNetworkUrls.add(rawUrl)) return
                    val cleanHint = serverHint?.trim()?.lowercase(Locale.US)?.takeIf {
                        it.isNotBlank() && it != "unknown"
                    }
                    val resolvedServer = cleanHint ?: inferServerIdFromStreamUrl(rawUrl)
                    val lower = rawUrl.lowercase(Locale.US)
                    val isHls = WebViewEmbedSniffer.classifyStreamUrl(rawUrl)?.first == StreamMediaType.HLS ||
                        lower.contains("/m3u8")
                    val sourceLabel = if (isHls) "HLS" else "MP4"
                    Log.i(TAG, "Captured CineSrc stream via $sourceTag ($resolvedServer): $rawUrl")
                    val synthetic = """{"url":[{"source":"$sourceLabel","url":${com.google.gson.Gson().toJson(rawUrl)}}]}"""
                    handleProviderPayload(resolvedServer, synthetic)
                }

                val bridge = object {
                    @JavascriptInterface
                    fun onSubtitleSearchJson(rawJson: String) {
                        if (finished.get() || rawJson.isBlank()) return
                        onSubtitleJsonObserved(rawJson)
                    }

                    @JavascriptInterface
                    fun onProviderDecrypted(serverId: String, payloadJson: String) {
                        handleProviderPayload(serverId, payloadJson)
                    }

                    @JavascriptInterface
                    fun onFallbackStreamUrl(url: String, serverHint: String?) {
                        dispatchNetworkStreamUrl(url, "JsHook", serverHint)
                    }

                    @JavascriptInterface
                    fun onAllProbesDone() {
                        if (verifiedStreamFound.get()) {
                            cleanupAndResume()
                        }
                    }

                    @JavascriptInterface
                    fun onDomServersExhausted() {
                        if (!verifiedStreamFound.get()) {
                            mainHandler.postDelayed({ cleanupAndResume() }, 1_200L)
                        } else {
                            cleanupAndResume()
                        }
                    }
                }

                val earlyHookJs = """
                    (function() {
                      if (window.__cinesrcZenithHooked) return;
                      window.__cinesrcZenithHooked = true;

                      var capturedHp = null;
                      var pendingProviders = [];
                      var extraProbeTriggered = false;
                      var seenUrls = {};
                      var triedDomServers = {};
                      var lastObservedProvider = "";
                      var lastActivityAt = Date.now();
                      var lastAdvanceAt = 0;

                      function toAbsUrl(u) {
                        try { return new URL(String(u || ""), window.location.href).href; } catch (e) { return String(u || ""); }
                      }

                      function normalizeServerName(raw) {
                        var s = String(raw || "")
                          .replace(/\b(Playing|Unavailable|Loading|Retry|Recommended)\b/gi, " ")
                          .replace(/[^\w\s(&)\/-]/g, " ")
                          .trim()
                          .toLowerCase();
                        if (s.indexOf("paris") !== -1) return "paris";
                        if (s.indexOf("brisa") !== -1) return "brisa";
                        var tok = s.split(/\s+/)[0] || "";
                        return tok.replace(/[^a-z0-9_-]/g, "");
                      }

                      function removeClickHijacks() {
                        try {
                          var df = document.getElementById("dontfoid");
                          if (df && df.parentNode) df.parentNode.removeChild(df);
                          document.querySelectorAll('div[style*="2147483647"]').forEach(function(el) {
                            if (!el.closest('[role="menu"]') && !el.querySelector('video')) {
                              if (el.parentNode) el.parentNode.removeChild(el);
                            }
                          });
                        } catch (e) {}
                      }

                      function syncActiveServerFromDom() {
                        try {
                          var activeRow = document.querySelector('[data-active-server="true"]');
                          if (activeRow) {
                            var nm = normalizeServerName(activeRow.textContent || "");
                            if (nm) lastObservedProvider = nm;
                          }
                        } catch (e) {}
                      }

                      function maybeReportUrl(raw) {
                        var abs = toAbsUrl(raw);
                        if (!abs || abs.indexOf("http") !== 0 || seenUrls[abs]) return;
                        var lower = abs.toLowerCase();
                        if (lower.indexOf("/audio/") !== -1 || lower.indexOf("/audio-") !== -1 ||
                            lower.indexOf("/init.") !== -1 || lower.indexOf("/init-") !== -1 ||
                            lower.indexOf("/seg-") !== -1) {
                          return;
                        }
                        if (lower.indexOf(".m3u8") !== -1 ||
                            lower.indexOf("/m3u8") !== -1 ||
                            lower.indexOf(".mpd") !== -1 ||
                            lower.indexOf(".mp4") !== -1 ||
                            lower.indexOf(".mkv") !== -1) {
                          seenUrls[abs] = true;
                          lastActivityAt = Date.now();
                          syncActiveServerFromDom();
                          try { window.__cinesrcBridge.onFallbackStreamUrl(abs, lastObservedProvider || ""); } catch (e) {}
                        }
                      }

                      function wrapHp(hpObj) {
                        if (!hpObj || hpObj.__zenithWrapped) return;
                        hpObj.__zenithWrapped = true;
                        capturedHp = hpObj;
                        if (typeof hpObj.dr === "function") {
                          var origDr = hpObj.dr.bind(hpObj);
                          hpObj.dr = async function(rawText) {
                            var res = await origDr(rawText);
                            try {
                              var srv = pendingProviders.shift() || lastObservedProvider || "nebula";
                              lastActivityAt = Date.now();
                              if (res && res.url && res.url.length > 0) {
                                window.__cinesrcBridge.onProviderDecrypted(srv, JSON.stringify(res));
                                if (!extraProbeTriggered) {
                                  extraProbeTriggered = true;
                                  setTimeout(probeExtraServers, 60);
                                }
                              }
                            } catch (e) {}
                            return res;
                          };
                        }
                      }

                      // Hook SubtleCrypto.decrypt to capture dynamic CineSrc /api/x7nqp3vd0hra server list
                      try {
                        if (typeof crypto !== "undefined" && crypto.subtle && typeof crypto.subtle.decrypt === "function") {
                          var origDecrypt = crypto.subtle.decrypt.bind(crypto.subtle);
                          crypto.subtle.decrypt = async function(alg, key, data) {
                            var buf = await origDecrypt(alg, key, data);
                            try {
                              if (alg && alg.additionalData) {
                                var ad = new TextDecoder().decode(alg.additionalData);
                                if (ad.indexOf("s1|") === 0) {
                                  var txt = new TextDecoder().decode(buf);
                                  var parsed = JSON.parse(txt);
                                  if (Array.isArray(parsed) && parsed.length > 0 && parsed[0] && parsed[0].id) {
                                    window.__cinesrcServerOrder = parsed.map(function(it) { return String(it.id).toLowerCase(); });
                                  }
                                }
                              }
                            } catch (eDec) {}
                            return buf;
                          };
                        }
                      } catch (eCrypto) {}

                      // Capture _cs event carrying window[key] = { gc, dr } on both window and EventTarget
                      var origEtDispatch = EventTarget.prototype.dispatchEvent;
                      EventTarget.prototype.dispatchEvent = function(ev) {
                        try {
                          if (ev && ev.type === "_cs" && ev.detail && window[ev.detail]) {
                            wrapHp(window[ev.detail]);
                          }
                        } catch (e) {}
                        return origEtDispatch.apply(this, arguments);
                      };
                      var origDispatch = window.dispatchEvent.bind(window);
                      window.dispatchEvent = function(ev) {
                        try {
                          if (ev && ev.type === "_cs" && ev.detail && window[ev.detail]) {
                            wrapHp(window[ev.detail]);
                          }
                        } catch (e) {}
                        return origDispatch(ev);
                      };

                      window.__cinesrcAdvanceNextServer = function(failedServerId) {
                        if (window.__cinesrcHasVerified) return false;
                        if (capturedHp && !extraProbeTriggered) {
                          extraProbeTriggered = true;
                          setTimeout(probeExtraServers, 0);
                        }
                        var now = Date.now();
                        if (now - lastAdvanceAt < 900) return false;
                        lastAdvanceAt = now;
                        removeClickHijacks();
                        syncActiveServerFromDom();
                        if (failedServerId) {
                          triedDomServers[normalizeServerName(failedServerId)] = true;
                        }
                        if (lastObservedProvider) {
                          triedDomServers[normalizeServerName(lastObservedProvider)] = true;
                        }

                        var menu = document.querySelector('[role="menu"]');
                        if (!menu) {
                          var chooseBtn = null;
                          document.querySelectorAll("button").forEach(function(b) {
                            var t = (b.textContent || "").toLowerCase();
                            if (!chooseBtn && t.indexOf("choose server") !== -1) chooseBtn = b;
                          });
                          if (!chooseBtn) {
                            var subBtn = document.querySelector('button[aria-label="Subtitle settings"]');
                            if (subBtn && subBtn.previousElementSibling && subBtn.previousElementSibling.tagName === "BUTTON") {
                              chooseBtn = subBtn.previousElementSibling;
                            }
                          }
                          if (chooseBtn) {
                            chooseBtn.click();
                          }
                        }

                        setTimeout(function() {
                          try {
                            removeClickHijacks();
                            var m = document.querySelector('[role="menu"]');
                            if (!m) return;
                            var rows = m.querySelectorAll('.custom-scrollbar .group, [data-active-server], div.group');
                            var candidateBtn = null;
                            var candidateId = "";
                            for (var i = 0; i < rows.length; i++) {
                              var row = rows[i];
                              var btns = row.querySelectorAll('button[type="button"], button');
                              var srvBtn = null;
                              for (var j = 0; j < btns.length; j++) {
                                var lbl = (btns[j].getAttribute("aria-label") || "");
                                if (lbl.indexOf("Move ") === 0) continue;
                                srvBtn = btns[j];
                                break;
                              }
                              if (!srvBtn) continue;
                              var txt = (srvBtn.textContent || "").trim();
                              var low = txt.toLowerCase();
                              var id = normalizeServerName(txt);
                              if (!id) continue;
                              if (low.indexOf("unavailable") !== -1) {
                                triedDomServers[id] = true;
                                continue;
                              }
                              if (row.getAttribute("data-active-server") === "true" &&
                                  (failedServerId && normalizeServerName(failedServerId) === id)) {
                                triedDomServers[id] = true;
                                continue;
                              }
                              if (!triedDomServers[id]) {
                                candidateBtn = srvBtn;
                                candidateId = id;
                                break;
                              }
                            }
                            if (candidateBtn && candidateId) {
                              triedDomServers[candidateId] = true;
                              lastObservedProvider = candidateId;
                              lastActivityAt = Date.now();
                              candidateBtn.click();
                            } else if (rows.length > 0) {
                              try { window.__cinesrcBridge.onDomServersExhausted(); } catch (eEx) {}
                            }
                          } catch (eMenu) {}
                        }, 160);
                        return true;
                      };

                      window.__cinesrcScanAndMute = function() {
                        try {
                          removeClickHijacks();
                          syncActiveServerFromDom();
                          document.querySelectorAll("video, audio").forEach(function(m) {
                            m.muted = true;
                            m.volume = 0;
                            if (window.__cinesrcHasVerified) {
                              try { m.pause(); } catch (ep) {}
                            }
                            var src = m.currentSrc || m.src || "";
                            if (src && src.indexOf("blob:") !== 0) maybeReportUrl(src);
                          });
                          if (window.__cinesrcHls && window.__cinesrcHls.url) {
                            maybeReportUrl(window.__cinesrcHls.url);
                          }
                          if (window.__cinesrcVideo && window.__cinesrcVideo.currentSrc) {
                            maybeReportUrl(window.__cinesrcVideo.currentSrc);
                          }
                          if (typeof performance !== "undefined" && performance.getEntriesByType) {
                            var entries = performance.getEntriesByType("resource") || [];
                            for (var i = 0; i < entries.length; i++) {
                              var n = entries[i] && entries[i].name;
                              if (n) maybeReportUrl(n);
                            }
                          }
                          if (!window.__cinesrcHasVerified) {
                            var bodyText = (document.body && document.body.innerText || "").toLowerCase();
                            var activeRow = document.querySelector('[data-active-server="true"]');
                            var activeFailed = activeRow && (activeRow.textContent || "").toLowerCase().indexOf("unavailable") !== -1;
                            var serverDownBanner = bodyText.indexOf("unavailable on every server") !== -1 ||
                              bodyText.indexOf("playback failed") !== -1 ||
                              bodyText.indexOf("choose server") !== -1;
                            if (activeFailed || serverDownBanner || (Date.now() - lastActivityAt > 4500)) {
                              window.__cinesrcAdvanceNextServer(lastObservedProvider || "");
                            }
                          }
                        } catch (e) {}
                      };

                      // Intercept XMLHttpRequest (hls.js uses XHR rather than fetch)
                      var origXhrOpen = XMLHttpRequest.prototype.open;
                      XMLHttpRequest.prototype.open = function(method, url) {
                        try {
                          this.__zUrl = toAbsUrl(url);
                          maybeReportUrl(this.__zUrl);
                          if (this.__zUrl.indexOf("/api/subtitles/search") !== -1) {
                            this.addEventListener("load", function() {
                              try {
                                if (this.status >= 200 && this.status < 300 && this.responseText) {
                                  window.__cinesrcBridge.onSubtitleSearchJson(this.responseText);
                                }
                              } catch (e) {}
                            });
                          }
                        } catch (e) {}
                        return origXhrOpen.apply(this, arguments);
                      };

                      // Intercept fetch for stream provider tracking, subtitle responses & fallback m3u8 URLs
                      var origFetch = window.fetch.bind(window);
                      window.fetch = async function(input, init) {
                        var urlStr = "";
                        try {
                          urlStr = (typeof input === "string" || input instanceof URL) ? String(input) : (input && input.url ? String(input.url) : "");
                        } catch (e) {}

                        if (urlStr.indexOf("/api/q0sbvslkjwk6") !== -1 && init && init.body) {
                          try {
                            var parsedBody = JSON.parse(String(init.body));
                            if (parsedBody && parsedBody.provider) {
                              var prov = String(parsedBody.provider).toLowerCase();
                              pendingProviders.push(prov);
                              lastObservedProvider = prov;
                              triedDomServers[normalizeServerName(prov)] = true;
                              lastActivityAt = Date.now();
                            }
                          } catch (e) {}
                        }
                        maybeReportUrl(urlStr);

                        var resp = await origFetch(input, init);
                        if (urlStr.indexOf("/api/subtitles/search") !== -1 && resp && resp.ok) {
                          try {
                            resp.clone().text().then(function(txt) {
                              if (txt) window.__cinesrcBridge.onSubtitleSearchJson(txt);
                            }).catch(function() {});
                          } catch (e) {}
                        }
                        return resp;
                      };

                      window.__cinesrcScanAndMute();

                      async function generateChallengeForExtra() {
                        if (!capturedHp || typeof capturedHp.gc !== "function" ||
                            !window.__ss2_challenge || typeof window.__ss2_challenge.gc !== "function") {
                          return null;
                        }
                        var routePath = window.location.pathname.match(/^\/embed\/(movie|tv)\/([^/]+)\/?$/);
                        if (!routePath) return null;
                        var sp = new URLSearchParams(window.location.search);
                        var sParam = sp.get("s") || sp.get("season");
                        var eParam = sp.get("e") || sp.get("episode");
                        var qBytes = new TextEncoder().encode(JSON.stringify([routePath[1], decodeURIComponent(routePath[2]), sParam, eParam]));
                        var qBin = "";
                        for (var i = 0; i < qBytes.length; i++) qBin += String.fromCharCode(qBytes[i]);
                        var qHdr = btoa(qBin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
                        var bootResp = await origFetch("/api/c/bootstrap", {
                          method: "POST",
                          headers: { "x-cs-q": qHdr },
                          credentials: "include",
                          cache: "no-store"
                        });
                        if (!bootResp.ok) return null;
                        var bootJson = await bootResp.json();
                        if (!bootJson || !bootJson.r || !bootJson.p) return null;

                        var savedFetch = window.fetch;
                        window.fetch = function(inp, inits) {
                          var u = (typeof inp === "string" || inp instanceof URL) ? String(inp) : (inp && inp.url ? String(inp.url) : "");
                          try {
                            var resolved = new URL(u, window.location.href);
                            if (resolved.origin === window.location.origin &&
                                (resolved.pathname === "/api/c/issue" || resolved.pathname === "/api/c/stage2/issue")) {
                              var h = new Headers((inp instanceof Request ? inp.headers : undefined) || (inits && inits.headers));
                              if (inits && inits.headers) {
                                new Headers(inits.headers).forEach(function(v, k) { h.set(k, v); });
                              }
                              h.set("x-cs-r", bootJson.r);
                              h.set("x-cs-q", qHdr);
                              if (resolved.pathname === "/api/c/issue") h.set("x-cs-p", bootJson.p);
                              return (inp instanceof Request)
                                ? origFetch(new Request(inp, Object.assign({}, inits || {}, { headers: h })))
                                : origFetch(inp, Object.assign({}, inits || {}, { headers: h }));
                            }
                          } catch (err) {}
                          return origFetch(inp, inits);
                        };
                        try {
                          var pair = await Promise.all([capturedHp.gc(), window.__ss2_challenge.gc()]);
                          return pair[0] + "::c2::" + pair[1] + "::c3::" + bootJson.r;
                        } finally {
                          window.fetch = savedFetch;
                        }
                      }

                      async function probeExtraServers() {
                        try {
                          var dynamicList = (Array.isArray(window.__cinesrcServerOrder) && window.__cinesrcServerOrder.length > 0)
                            ? window.__cinesrcServerOrder
                            : $extraServersJson;
                          var servers = dynamicList.filter(function(s) {
                            var k = normalizeServerName(s);
                            return k && !triedDomServers[k];
                          });
                          var probedAfterVerified = 0;
                          for (var idx = 0; idx < servers.length; idx++) {
                            if (window.__cinesrcHasVerified) {
                              probedAfterVerified++;
                              if (probedAfterVerified > 4) break;
                            }
                            var srv = servers[idx];
                            try {
                              var ch = await generateChallengeForExtra();
                              if (!ch) continue;
                              var bodyObj = {
                                id: "$tmdbId",
                                type: "$apiType",
                                challenge: ch,
                                provider: srv
                              };
                              if ("$apiType" === "show") {
                                bodyObj.season = "$season";
                                bodyObj.episode = "$episode";
                              }
                              triedDomServers[normalizeServerName(srv)] = true;
                              lastObservedProvider = normalizeServerName(srv);
                              var resp = await origFetch("/api/q0sbvslkjwk6", {
                                method: "POST",
                                headers: { "Content-Type": "application/json" },
                                body: JSON.stringify(bodyObj),
                                cache: "no-store",
                                credentials: "same-origin"
                              });
                              if (!resp.ok) continue;
                              var rawTxt = await resp.text();
                              if (!rawTxt || rawTxt.indexOf("e1:") === 0) continue;
                              pendingProviders.push(srv);
                              if (capturedHp && typeof capturedHp.dr === "function") {
                                await capturedHp.dr(rawTxt);
                              }
                            } catch (eSrv) {}
                          }
                        } finally {
                          try { window.__cinesrcBridge.onAllProbesDone(); } catch (eDone) {}
                        }
                      }
                    })();
                """.trimIndent()

                cont.invokeOnCancellation { cleanupAndResume() }

                fun inspectInterceptRequest(request: WebResourceRequest?): WebResourceResponse? {
                    val url = request?.url?.toString().orEmpty()
                    if (isBlockedAdOrTrackerUrl(url)) {
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            ByteArrayInputStream(ByteArray(0))
                        )
                    }
                    if (!finished.get() && url.isNotBlank()) {
                        dispatchNetworkStreamUrl(url, "WebViewNetwork")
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
                            addJavascriptInterface(bridge, "__cinesrcBridge")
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
                                    return inspectInterceptRequest(request) ?: super.shouldInterceptRequest(view, request)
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
                                        return inspectInterceptRequest(request)
                                    }
                                }
                            )
                            installedServiceWorker.set(true)
                        }

                        val pollRunnable = object : Runnable {
                            override fun run() {
                                if (finished.get()) return
                                webViewHolder[0]?.evaluateJavascript(
                                    "try{window.__cinesrcScanAndMute && window.__cinesrcScanAndMute();}catch(e){}",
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
                        Log.w(TAG, "WebView init failed for CineSrc ($embedUrl): ${e.message}")
                        cleanupAndResume()
                    }
                }
            }
        }
    }
}
