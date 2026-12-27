package com.oam.zenithmovies.data.provider

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.media3.common.MimeTypes
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.oam.zenithmovies.ZenithApp
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import com.oam.zenithmovies.streaming.player.AudioLanguageDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLEncoder
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Native provider for VidRift (`https://vidrift.net/` / `https://embed.vidrift.net/`).
 *
 * Loads the VidRift embed page for movies (`/embed/movie/{tmdbId}`) and TV episodes
 * (`/embed/tv/{tmdbId}/{season}/{episode}`), extracts baked `embedMeta`, page-wide `subtitleTracks`,
 * and concurrently queries all VidRift source lanes (`polaris`, `bigbang`, `lyra`, `titan`, `atlas`,
 * `rigel`, `orion`, `hindi`) in the same-origin context, then verifies live adaptive HLS/MP4
 * manifests and media segments with multi-audio and subtitle tracking.
 */
object VidRiftProvider {

    private const val TAG = "VidRiftProvider"
    const val PROVIDER_ID = "vidrift"
    const val PROVIDER_NAME = "VidRift"

    internal const val DEFAULT_SITE_BASE_URL = "https://vidrift.net"
    internal const val DEFAULT_EMBED_BASE_URL = "https://embed.vidrift.net"
    internal const val DEFAULT_EMBED_MIRROR_URL = "https://embed.vidrift.in"
    private const val DEFAULT_SUB_VDRK_URL = "https://sub.vdrk.site/v2"
    internal const val CHROME_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

    private const val WEBVIEW_TIMEOUT_MS = 10_000L
    private const val HTTP_SESSION_TIMEOUT_MS = 3_000L
    private const val LANE_FETCH_TIMEOUT_MS = 3_000L
    private const val VDRK_SUB_TIMEOUT_MS = 1_500L
    private const val MAX_SUBS_PER_LANGUAGE = 3

    internal val EMBED_LANES = listOf(
        "polaris", "bigbang", "lyra", "titan", "atlas", "rigel", "orion", "hindi"
    )

    private val PLACEHOLDER_LANG_REGEX = Regex("""^x\d+$""", RegexOption.IGNORE_CASE)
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
        "ar" to 11,
        "ja" to 12,
        "ko" to 13
    )

    private val httpClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    internal data class CollectedEmbedSession(
        val embedHtml: String = "",
        val embedMetaJson: String = "",
        val subtitleTracksJson: String = "",
        val lanePayloads: Map<String, String> = emptyMap(),
        val laneSubtitleLists: Map<String, String> = emptyMap(),
        val cookie: String? = null,
        val userAgent: String = CHROME_USER_AGENT
    )

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var embedBaseUrlOverrideForTest: String? = null

    @Volatile
    internal var siteBaseUrlOverrideForTest: String? = null

    @Volatile
    internal var sessionCollectorOverrideForTest:
        (suspend (embedUrl: String, route: String) -> CollectedEmbedSession?)? = null

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    @Volatile
    internal var cookieProviderForTest: ((url: String) -> String?)? = null

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        embedBaseUrlOverrideForTest = null
        siteBaseUrlOverrideForTest = null
        sessionCollectorOverrideForTest = null
        extractionOverrideForTest = null
        cookieProviderForTest = null
    }

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: httpClient

    private fun activeEmbedBaseUrl(): String =
        (embedBaseUrlOverrideForTest
            ?: ProviderCloudSupport.getDynamicUrl(PROVIDER_ID, DEFAULT_EMBED_BASE_URL, activeClient()))
            .trimEnd('/')

    private fun activeSiteBaseUrl(): String =
        (siteBaseUrlOverrideForTest
            ?: ProviderCloudSupport.getDynamicUrl("vidrift_site", DEFAULT_SITE_BASE_URL, activeClient()))
            .trimEnd('/')

    internal data class ParsedEmbedMeta(
        val tmdbId: String,
        val type: String,
        val season: Int?,
        val episode: Int?,
        val playbackToken: String,
        val bigbangUrl: String,
        val bigbangSubtitles: List<SubtitleItem>,
        val evionUrl: String,
        val vexonUrl: String,
        val selfhostUrl: String
    ) {
        fun apiSourceRoute(): String {
            return if (type.equals("tv", ignoreCase = true) && season != null && episode != null) {
                "tv/$tmdbId/$season/$episode"
            } else {
                "movie/$tmdbId"
            }
        }
    }

    internal data class RawCandidate(
        val url: String,
        val serverDisplay: String,
        val mediaTypeHint: String,
        val audioHint: String,
        val declaredMaxHeight: Int,
        val isBaked: Boolean
    )

    internal fun extractBalancedJsonAfterMarker(text: String, marker: String): String? {
        val markerIdx = text.indexOf(marker)
        if (markerIdx < 0) return null
        var pos = markerIdx + marker.length
        while (pos < text.length && text[pos].isWhitespace()) pos++
        if (pos >= text.length) return null
        val openChar = text[pos]
        val closeChar = when (openChar) {
            '{' -> '}'
            '[' -> ']'
            else -> return null
        }
        var depth = 0
        var inString = false
        var escaped = false
        for (i in pos until text.length) {
            val ch = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (inString) {
                if (ch == '\\') escaped = true
                else if (ch == '"') inString = false
                continue
            }
            when (ch) {
                '"' -> inString = true
                openChar -> depth++
                closeChar -> {
                    depth--
                    if (depth == 0) {
                        return text.substring(pos, i + 1)
                    }
                }
            }
        }
        return null
    }

    internal fun parseEmbedMeta(jsonText: String?, embedBase: String): ParsedEmbedMeta? {
        val raw = jsonText?.takeIf { it.isNotBlank() } ?: return null
        val obj = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull() ?: return null
        val tmdbId = obj.stringOrNull("tmdbId").orEmpty()
        val type = obj.stringOrNull("type").orEmpty().ifBlank { "movie" }
        val season = obj.intOrNull("season")
        val episode = obj.intOrNull("episode")
        val token = obj.stringOrNull("playbackToken").orEmpty()
        val bigbangUrl = HlsManifestInspectHelper.resolveRelativeUri(obj.stringOrNull("bigbangUrl").orEmpty(), embedBase)
        val bigbangSubs = parseSubtitlesJsonArray(obj.get("bigbangSubtitles"), embedBase)
        val evionUrl = HlsManifestInspectHelper.resolveRelativeUri(obj.stringOrNull("evionUrl").orEmpty(), embedBase)
        val vexonUrl = HlsManifestInspectHelper.resolveRelativeUri(obj.stringOrNull("vexonUrl").orEmpty(), embedBase)
        val selfhostUrl = HlsManifestInspectHelper.resolveRelativeUri(obj.stringOrNull("selfhostUrl").orEmpty(), embedBase)

        return ParsedEmbedMeta(
            tmdbId = tmdbId,
            type = type,
            season = season,
            episode = episode,
            playbackToken = token,
            bigbangUrl = bigbangUrl,
            bigbangSubtitles = bigbangSubs,
            evionUrl = evionUrl,
            vexonUrl = vexonUrl,
            selfhostUrl = selfhostUrl
        )
    }

    internal fun parseSubtitlesJsonArray(element: JsonElement?, embedBase: String): List<SubtitleItem> {
        val arr = when {
            element == null || element.isJsonNull -> return emptyList()
            element.isJsonArray -> element.asJsonArray
            element.isJsonObject -> element.asJsonObject.get("tracks")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: element.asJsonObject.get("subtitles")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: return emptyList()
            else -> return emptyList()
        }
        return parseSubtitleEntries(arr, embedBase)
    }

    internal fun parseSubtitlesFromText(rawJson: String?, embedBase: String): List<SubtitleItem> {
        val trimmed = rawJson?.trim().orEmpty()
        if (trimmed.isBlank()) return emptyList()
        val el = runCatching { JsonParser.parseString(trimmed) }.getOrNull() ?: return emptyList()
        return parseSubtitlesJsonArray(el, embedBase)
    }

    private fun parseSubtitleEntries(arr: JsonArray, embedBase: String): List<SubtitleItem> {
        val seenUrls = HashSet<String>()
        val perLangCount = HashMap<String, Int>()
        val out = ArrayList<SubtitleItem>()

        for (entry in arr) {
            val obj = entry?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val rawUrl = obj.stringOrNull("url") ?: obj.stringOrNull("file") ?: continue
            val absUrl = HlsManifestInspectHelper.resolveRelativeUri(rawUrl, embedBase)
            if (!absUrl.startsWith("http", ignoreCase = true) || !seenUrls.add(absUrl)) continue

            val rawLang = obj.stringOrNull("lang")
            val rawLabel = obj.stringOrNull("label")
            val rawCode = obj.stringOrNull("code")
            val normLang = resolveSubtitleLanguageCode(rawLang, rawLabel, rawCode)
            val count = perLangCount.getOrDefault(normLang, 0)
            if (count >= MAX_SUBS_PER_LANGUAGE) continue
            perLangCount[normLang] = count + 1

            val displayBase = AudioLanguageDetector.getDisplayLanguage(normLang).takeIf {
                it.isNotBlank() && !it.equals(normLang, ignoreCase = true)
            } ?: rawLabel?.takeIf { it.isNotBlank() } ?: "English"

            val cleanLabel = when {
                !rawLabel.isNullOrBlank() && !PLACEHOLDER_LANG_REGEX.matches(rawLabel.trim()) -> {
                    if (count > 0 && !rawLabel.contains(Regex("""\d+"""))) {
                        "$rawLabel (${count + 1})"
                    } else {
                        rawLabel
                    }
                }
                count > 0 -> "$displayBase (${count + 1})"
                else -> displayBase
            }

            HlsManifestInspectHelper.buildSubtitleItem(
                url = absUrl,
                language = normLang,
                label = cleanLabel,
                source = SubtitleSource.SERVER
            )?.let { out.add(it) }
        }
        return rankSubtitles(out)
    }

    internal fun rankSubtitles(items: List<SubtitleItem>): List<SubtitleItem> {
        return items.distinctBy { it.url }.sortedWith(
            compareBy<SubtitleItem> { SUB_LANGUAGE_PRIORITY[it.language] ?: 50 }
                .thenBy { it.label?.lowercase(Locale.US).orEmpty() }
        )
    }

    private fun resolveSubtitleLanguageCode(rawLang: String?, rawLabel: String?, rawCode: String?): String {
        val candidate = listOf(rawLang, rawLabel, rawCode)
            .mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .firstOrNull { !PLACEHOLDER_LANG_REGEX.matches(it) && !it.startsWith("mb-", ignoreCase = true) }
            ?: rawLang
            ?: rawLabel
            ?: "en"
        val lower = candidate.lowercase(Locale.US)
        return when {
            lower.contains("indonesian") || lower.startsWith("indo") -> "id"
            lower.contains("vietnamese") -> "vi"
            lower.contains("turkish") -> "tr"
            lower.contains("arabic") -> "ar"
            lower.contains("persian") || lower.contains("farsi") -> "fa"
            lower.contains("urdu") -> "ur"
            lower.contains("polish") -> "pl"
            lower.contains("dutch") -> "nl"
            lower.contains("swedish") -> "sv"
            lower.contains("norwegian") -> "no"
            lower.contains("danish") -> "da"
            lower.contains("estonian") -> "et"
            lower.contains("bulgarian") -> "bg"
            lower.contains("croatian") -> "hr"
            lower.contains("serbian") -> "sr"
            lower.contains("slovenian") -> "sl"
            lower.contains("czech") -> "cs"
            lower.contains("romanian") -> "ro"
            lower.contains("greek") -> "el"
            lower.contains("hebrew") -> "he"
            lower.contains("malay") -> "ms"
            lower.contains("albanian") -> "sq"
            else -> AudioLanguageDetector.normalizeLanguageCode(candidate)
        }
    }

    internal fun parseLaneSourcePayload(
        laneKey: String,
        rawJson: String,
        embedBase: String
    ): Pair<List<RawCandidate>, List<SubtitleItem>> {
        val obj = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull()
            ?: return emptyList<RawCandidate>() to emptyList()
        if (obj.get("success")?.takeIf { it.isJsonPrimitive }?.asBoolean == false) {
            return emptyList<RawCandidate>() to emptyList()
        }

        val payloadProvider = obj.stringOrNull("provider").orEmpty().ifBlank { laneKey }
        val payloadMaxRes = obj.intOrNull("maxRes") ?: 0
        val laneSubs = parseSubtitlesJsonArray(obj.get("subtitles"), embedBase)
        val candidates = ArrayList<RawCandidate>()

        val streamsArr = obj.get("streams")?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
        for (el in streamsArr) {
            val stObj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val directUrl = stObj.stringOrNull("url").orEmpty()
            val proxyUrl = stObj.stringOrNull("proxyUrl").orEmpty()
            val chosenRaw = directUrl.ifBlank { proxyUrl }
            val absUrl = HlsManifestInspectHelper.resolveRelativeUri(chosenRaw, embedBase)
            if (!absUrl.startsWith("http", ignoreCase = true)) continue

            val providerLabel = (stObj.stringOrNull("provider") ?: payloadProvider)
                .trim()
                .replaceFirstChar { it.titlecase(Locale.US) }
            val nameHint = stObj.stringOrNull("name").orEmpty()
            val typeHint = stObj.stringOrNull("type").orEmpty().lowercase(Locale.US)
            var maxHeight = payloadMaxRes
            stObj.get("rungs")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { rungEl ->
                val h = rungEl?.takeIf { it.isJsonObject }?.asJsonObject?.intOrNull("height") ?: 0
                if (h > maxHeight) maxHeight = h
            }

            candidates.add(
                RawCandidate(
                    url = absUrl,
                    serverDisplay = providerLabel,
                    mediaTypeHint = typeHint,
                    audioHint = nameHint,
                    declaredMaxHeight = maxHeight,
                    isBaked = false
                )
            )
        }
        return candidates to laneSubs
    }

    internal fun buildMediaHeaders(
        streamUrl: String,
        embedBase: String,
        cookie: String? = null,
        userAgent: String = CHROME_USER_AGENT
    ): LinkedHashMap<String, String> {
        val lower = streamUrl.lowercase(Locale.US)
        if (lower.contains("hakunaymatata.com")) {
            return linkedMapOf() // Rigel MovieBox CDN rejects Referer headers with 429
        }
        val cleanEmbed = embedBase.trimEnd('/')
        val headers = linkedMapOf(
            "User-Agent" to userAgent,
            "Referer" to "$cleanEmbed/",
            "Sec-Fetch-Site" to "same-origin"
        )
        val embedHost = runCatching { URI(cleanEmbed).host?.lowercase(Locale.US) }.getOrNull()
        val targetHost = runCatching { URI(streamUrl).host?.lowercase(Locale.US) }.getOrNull()
        if (!cookie.isNullOrBlank() && embedHost != null && targetHost == embedHost) {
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
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (tmdbId <= 0) return@withContext emptyList()
        extractionOverrideForTest?.let { override ->
            val mocked = override(tmdbId, title, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        val client = activeClient()
        val embedBase = activeEmbedBaseUrl()
        val safeSeason = season.coerceAtLeast(1)
        val safeEpisode = episode.coerceAtLeast(1)
        val route = if (isTv) "tv/$tmdbId/$safeSeason/$safeEpisode" else "movie/$tmdbId"
        val embedUrl = "$embedBase/embed/$route"

        val subtitleLock = Any()
        val collectedSubs = ArrayList<SubtitleItem>()
        val verifiedLock = Any()
        val verifiedStreams = ArrayList<StreamItem>()
        val emittedUrls = ConcurrentHashMap.newKeySet<String>()
        val seenCandidateKeys = ConcurrentHashMap.newKeySet<String>()
        val seenCandidateUrls = ConcurrentHashMap.newKeySet<String>()
        val activeCookie = java.util.concurrent.atomic.AtomicReference<String?>(resolveStoredCookie(embedUrl))

        val vdrkSnapshotRef = java.util.concurrent.atomic.AtomicReference<List<SubtitleItem>>(emptyList())
        val vdrkDeferred = async {
            val fetched = fetchVdrkSubtitlesIfNeeded(client, tmdbId, isTv, safeSeason, safeEpisode)
            vdrkSnapshotRef.set(fetched)
            fetched
        }

        fun currentMergedSubtitles(): List<SubtitleItem> {
            val base = synchronized(subtitleLock) { collectedSubs.toList() }
            val vdrkSnapshot = vdrkSnapshotRef.get()
            val existingLangs = base.mapNotNullTo(HashSet()) { it.language }
            val filteredVdrk = vdrkSnapshot.filter { sub ->
                val norm = AudioLanguageDetector.normalizeLanguageCode(sub.language ?: sub.label)
                base.isEmpty() || !existingLangs.contains(norm)
            }
            return rankSubtitles(base + filteredVdrk)
        }

        fun addSubtitles(items: List<SubtitleItem>) {
            if (items.isEmpty()) return
            synchronized(subtitleLock) {
                collectedSubs.addAll(items)
            }
        }

        supervisorScope {
            val verificationScope = this

            fun dispatchCandidate(cand: RawCandidate) {
                if (!cand.url.startsWith("http", ignoreCase = true)) return
                val dedupKey = "${cand.url}|${cand.audioHint}"
                if (!seenCandidateKeys.add(dedupKey)) return
                seenCandidateUrls.add(cand.url)

                verificationScope.launch {
                    val sessionSnapshot = CollectedEmbedSession(
                        cookie = activeCookie.get(),
                        userAgent = CHROME_USER_AGENT
                    )
                    val built = verifyAndBuildStreamItem(
                        client = client,
                        cand = cand,
                        title = title,
                        embedBase = embedBase,
                        session = sessionSnapshot,
                        originalLanguage = originalLanguage,
                        allSubtitles = currentMergedSubtitles()
                    ) ?: return@launch

                    synchronized(verifiedLock) {
                        verifiedStreams.add(built)
                    }
                    if (emittedUrls.add(built.url)) {
                        onStreamFound(built)
                    }
                }
            }

            fun handleMetaChunk(
                embedHtml: String,
                embedMetaJson: String,
                subtitleTracksJson: String,
                cookie: String?
            ) {
                if (!cookie.isNullOrBlank()) {
                    activeCookie.set(cookie)
                }
                val metaJson = embedMetaJson.ifBlank {
                    extractBalancedJsonAfterMarker(embedHtml, "var embedMeta = ").orEmpty()
                }
                val pageMeta = parseEmbedMeta(metaJson, embedBase)
                val subsJson = subtitleTracksJson.ifBlank {
                    extractBalancedJsonAfterMarker(embedHtml, "var subtitleTracks = ").orEmpty()
                }
                addSubtitles(parseSubtitlesFromText(subsJson, embedBase))
                pageMeta?.bigbangSubtitles?.let { addSubtitles(it) }

                if (pageMeta != null) {
                    val bakedPairs = listOf(
                        Triple(pageMeta.bigbangUrl, "BigBang", "Original"),
                        Triple(pageMeta.evionUrl, "Evion", ""),
                        Triple(pageMeta.vexonUrl, "Vexon", ""),
                        Triple(pageMeta.selfhostUrl, "Selfhost", "")
                    )
                    for ((bakedUrl, srvName, audioHint) in bakedPairs) {
                        if (bakedUrl.startsWith("http", ignoreCase = true) && seenCandidateUrls.add(bakedUrl)) {
                            dispatchCandidate(
                                RawCandidate(
                                    url = bakedUrl,
                                    serverDisplay = srvName,
                                    mediaTypeHint = "",
                                    audioHint = audioHint,
                                    declaredMaxHeight = 0,
                                    isBaked = true
                                )
                            )
                        }
                    }
                }
            }

            fun handleLaneChunk(
                laneKey: String,
                rawJson: String,
                laneSubLists: Map<String, String>
            ) {
                laneSubLists.values.forEach { rawListJson ->
                    addSubtitles(parseSubtitlesFromText(rawListJson, embedBase))
                }
                val (laneCands, laneSubs) = parseLaneSourcePayload(laneKey, rawJson, embedBase)
                addSubtitles(laneSubs)
                laneCands.forEach { dispatchCandidate(it) }
            }

            val overrideCollector = sessionCollectorOverrideForTest
            if (overrideCollector != null) {
                val session = overrideCollector(embedUrl, route)
                if (session != null) {
                    handleMetaChunk(
                        embedHtml = session.embedHtml,
                        embedMetaJson = session.embedMetaJson,
                        subtitleTracksJson = session.subtitleTracksJson,
                        cookie = session.cookie
                    )
                    val allSubLists = session.laneSubtitleLists
                    var passedSubLists = false
                    session.lanePayloads.forEach { (laneKey, rawJson) ->
                        handleLaneChunk(
                            laneKey = laneKey,
                            rawJson = rawJson,
                            laneSubLists = if (!passedSubLists) {
                                passedSubLists = true
                                allSubLists
                            } else {
                                emptyMap()
                            }
                        )
                    }
                    if (!passedSubLists && allSubLists.isNotEmpty()) {
                        allSubLists.values.forEach { rawListJson ->
                            addSubtitles(parseSubtitlesFromText(rawListJson, embedBase))
                        }
                    }
                }
            } else {
                val fastCookie = activeCookie.get()
                val servedByFastHttp = !fastCookie.isNullOrBlank() && tryCollectEmbedSessionViaHttp(
                    client = client,
                    embedUrl = embedUrl,
                    route = route,
                    embedBase = embedBase,
                    initialCookie = fastCookie,
                    onMetaChunk = ::handleMetaChunk,
                    onLaneChunk = ::handleLaneChunk
                )
                if (!servedByFastHttp) {
                    collectEmbedSessionStreamingViaWebView(
                        embedUrl = embedUrl,
                        route = route,
                        onMetaChunk = ::handleMetaChunk,
                        onLaneChunk = ::handleLaneChunk
                    )
                }
            }
        }

        val finalAllSubtitles = run {
            val base = synchronized(subtitleLock) { collectedSubs.toList() }
            val hasEng = base.any { it.language == "en" }
            val hasHin = base.any { it.language == "hi" }
            val vdrkExtras = if (base.isNotEmpty() && hasEng && hasHin) {
                vdrkDeferred.cancel()
                emptyList()
            } else {
                withTimeoutOrNull(VDRK_SUB_TIMEOUT_MS) { vdrkDeferred.await() }.orEmpty()
            }
            val existingLangs = base.mapNotNullTo(HashSet()) { it.language }
            val filteredVdrk = vdrkExtras.filter { sub ->
                val norm = AudioLanguageDetector.normalizeLanguageCode(sub.language ?: sub.label)
                base.isEmpty() || !existingLangs.contains(norm)
            }
            rankSubtitles(base + filteredVdrk)
        }

        val sorted = synchronized(verifiedLock) {
            verifiedStreams.map { item ->
                if (finalAllSubtitles.size > item.subtitles.size) {
                    val mergedSubs = rankSubtitles(
                        HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
                            item.subtitles,
                            finalAllSubtitles
                        )
                    )
                    item.copy(subtitles = mergedSubs)
                } else {
                    item
                }
            }.sortedWith(
                compareByDescending<StreamItem> { if (it.isMultiAudio || it.audioLanguages.contains("hi")) 1 else 0 }
                    .thenByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
                    .thenByDescending { if (it.mediaType == StreamMediaType.HLS) 1 else 0 }
            )
        }

        if (sorted.isNotEmpty()) {
            Log.i(TAG, "Resolved ${sorted.size} VidRift stream(s) & ${finalAllSubtitles.size} subtitle(s) for $route")
        }
        sorted
    }

    private suspend fun fetchVdrkSubtitlesIfNeeded(
        client: OkHttpClient,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<SubtitleItem> {
        val vdrkBase = ProviderCloudSupport.getDynamicUrl("fmovies_sub_vdrk", DEFAULT_SUB_VDRK_URL, client).trimEnd('/')
        val vdrkUrl = if (isTv) "$vdrkBase/tv/$tmdbId/$season/$episode" else "$vdrkBase/movie/$tmdbId"
        val res = HlsManifestInspectHelper.executeHttp(client, vdrkUrl, timeoutMs = VDRK_SUB_TIMEOUT_MS)
            ?: return emptyList()
        if (res.code !in 200..299 || res.body.isBlank()) return emptyList()
        return FMoviesProvider.parseVdrkSubtitles(res.body)
    }

    private fun resolveStoredCookie(url: String): String? {
        cookieProviderForTest?.let { return it(url)?.takeIf { c -> c.isNotBlank() } }
        return runCatching { CookieManager.getInstance()?.getCookie(url) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    private fun mergeCookieHeader(existingCookie: String?, setCookieHeaders: List<String>): String {
        val jar = LinkedHashMap<String, String>()
        existingCookie.orEmpty().split(";").forEach { part ->
            val trimmed = part.trim()
            val eq = trimmed.indexOf('=')
            if (eq > 0) {
                jar[trimmed.substring(0, eq).trim()] = trimmed.substring(eq + 1).trim()
            }
        }
        setCookieHeaders.forEach { raw ->
            val pair = raw.substringBefore(';').trim()
            val eq = pair.indexOf('=')
            if (eq > 0) {
                jar[pair.substring(0, eq).trim()] = pair.substring(eq + 1).trim()
            }
        }
        return jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun isCloudflareChallengeHtml(body: String): Boolean {
        if (body.isBlank()) return true
        return body.contains("Attention Required! | Cloudflare", ignoreCase = true) ||
            body.contains("<title>Just a moment", ignoreCase = true) ||
            body.contains("cf-turnstile", ignoreCase = true) ||
            body.contains("challenges.cloudflare.com", ignoreCase = true)
    }

    private suspend fun tryCollectEmbedSessionViaHttp(
        client: OkHttpClient,
        embedUrl: String,
        route: String,
        embedBase: String,
        initialCookie: String,
        onMetaChunk: (embedHtml: String, embedMetaJson: String, subtitleTracksJson: String, cookie: String?) -> Unit,
        onLaneChunk: (laneKey: String, rawJson: String, laneSubLists: Map<String, String>) -> Unit
    ): Boolean {
        val fastHttpClient = client.newBuilder()
            .connectTimeout(HTTP_SESSION_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(HTTP_SESSION_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
        val refererSite = activeSiteBaseUrl().trimEnd('/') + "/"
        val htmlReq = Request.Builder()
            .url(embedUrl)
            .header("User-Agent", CHROME_USER_AGENT)
            .header("Referer", refererSite)
            .header("Cookie", initialCookie)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()

        val (htmlCode, htmlBody, setCookies) = runCatching {
            fastHttpClient.newCall(htmlReq).execute().use { resp ->
                Triple(resp.code, resp.body?.string().orEmpty(), resp.headers("Set-Cookie"))
            }
        }.getOrNull() ?: return false

        if (htmlCode !in 200..299 || isCloudflareChallengeHtml(htmlBody)) {
            return false
        }

        val mergedCookie = mergeCookieHeader(initialCookie, setCookies)
        val metaJson = extractBalancedJsonAfterMarker(htmlBody, "var embedMeta = ").orEmpty()
        val subsJson = extractBalancedJsonAfterMarker(htmlBody, "var subtitleTracks = ").orEmpty()
        val parsedMeta = parseEmbedMeta(metaJson, embedBase)
        val token = parsedMeta?.playbackToken?.takeIf { it.isNotBlank() }
            ?: Regex(""""playbackToken"\s*:\s*"([^"]+)"""").find(htmlBody)?.groupValues?.getOrNull(1).orEmpty()

        onMetaChunk(htmlBody, metaJson, subsJson, mergedCookie)

        var anyHit = parsedMeta != null && (
            parsedMeta.bigbangUrl.startsWith("http", ignoreCase = true) ||
                parsedMeta.evionUrl.startsWith("http", ignoreCase = true) ||
                parsedMeta.vexonUrl.startsWith("http", ignoreCase = true) ||
                parsedMeta.selfhostUrl.startsWith("http", ignoreCase = true)
            )

        if (token.isNotBlank()) {
            val encodedToken = runCatching { URLEncoder.encode(token, "UTF-8") }.getOrDefault(token)
            val apiRoute = parsedMeta?.apiSourceRoute() ?: route
            val laneHits = coroutineScope {
                EMBED_LANES.map { lane ->
                    async {
                        val apiUrl = "$embedBase/api/source/$apiRoute?token=$encodedToken&provider=$lane&parent="
                        val laneReq = Request.Builder()
                            .url(apiUrl)
                            .header("User-Agent", CHROME_USER_AGENT)
                            .header("Referer", embedUrl)
                            .header("Sec-Fetch-Site", "same-origin")
                            .apply {
                                if (mergedCookie.isNotBlank()) header("Cookie", mergedCookie)
                            }
                            .build()
                        val laneBody = runCatching {
                            fastHttpClient.newCall(laneReq).execute().use { resp ->
                                if (resp.code in 200..299) resp.body?.string().orEmpty() else ""
                            }
                        }.getOrDefault("")
                        if (laneBody.isBlank()) return@async false

                        val subLists = LinkedHashMap<String, String>()
                        val obj = runCatching { JsonParser.parseString(laneBody).asJsonObject }.getOrNull()
                        val streamsArr = obj?.get("streams")?.takeIf { it.isJsonArray }?.asJsonArray
                        streamsArr?.forEach { el ->
                            val sUrlRaw = el?.takeIf { it.isJsonObject }?.asJsonObject?.stringOrNull("subtitleListUrl")
                            if (!sUrlRaw.isNullOrBlank()) {
                                val absSubUrl = HlsManifestInspectHelper.resolveRelativeUri(sUrlRaw, embedBase)
                                val subReq = Request.Builder()
                                    .url(absSubUrl)
                                    .header("User-Agent", CHROME_USER_AGENT)
                                    .header("Referer", embedUrl)
                                    .header("Sec-Fetch-Site", "same-origin")
                                    .apply { if (mergedCookie.isNotBlank()) header("Cookie", mergedCookie) }
                                    .build()
                                val subBody = runCatching {
                                    fastHttpClient.newCall(subReq).execute().use { sr ->
                                        if (sr.code in 200..299) sr.body?.string().orEmpty() else ""
                                    }
                                }.getOrDefault("")
                                if (subBody.isNotBlank()) {
                                    subLists[sUrlRaw] = subBody
                                }
                            }
                        }
                        onLaneChunk(lane, laneBody, subLists)
                        true
                    }
                }.awaitAll()
            }
            if (laneHits.any { it }) anyHit = true
        }
        return anyHit
    }

    private suspend fun verifyAndBuildStreamItem(
        client: OkHttpClient,
        cand: RawCandidate,
        title: String,
        embedBase: String,
        session: CollectedEmbedSession,
        originalLanguage: String?,
        allSubtitles: List<SubtitleItem>
    ): StreamItem? {
        val headers = buildMediaHeaders(
            streamUrl = cand.url,
            embedBase = embedBase,
            cookie = session.cookie,
            userAgent = session.userAgent
        )

        val isProgressive = cand.mediaTypeHint == "mp4" ||
            cand.mediaTypeHint == "mkv" ||
            Regex("""\.(mp4|mkv)(\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(cand.url)

        if (isProgressive) {
            if (!HlsManifestInspectHelper.probeProgressivePlayable(client, cand.url, headers)) {
                return null
            }
            val (audioInfo, audioLangs, isMulti) = resolveAudioMetadata(
                audioHint = cand.audioHint,
                manifestLangs = emptyList(),
                originalLanguage = originalLanguage
            )
            val badge = qualityBadgeFromHeight(cand.declaredMaxHeight)
            val serverLabel = formatServerLabel(cand.serverDisplay, audioInfo, isMulti, badge)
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
                subtitles = allSubtitles,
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

        // VidRift CDNs frequently use wrapped .png/.jpg/.jpeg/.js extensions for valid MPEG-TS/fMP4 segments
        val manifest = HlsManifestInspectHelper.probeHlsStreamPlayable(
            client = client,
            streamUrl = cand.url,
            headers = headers,
            allowWrappedImageContentType = true
        ) ?: return null

        val mergedSubs = rankSubtitles(
            HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
                manifest.embeddedSubtitles,
                allSubtitles
            )
        )
        val (audioInfo, audioLangs, isMulti) = resolveAudioMetadata(
            audioHint = cand.audioHint,
            manifestLangs = manifest.audioLanguages,
            originalLanguage = originalLanguage
        )

        val qualityBadge = manifest.variants.firstOrNull()?.qualityLabel
            ?.takeUnless { it.equals("Auto", ignoreCase = true) }
            ?: qualityBadgeFromHeight(cand.declaredMaxHeight)

        val variantChain = manifest.variants.map { it.qualityLabel }.distinct().takeIf { it.size > 1 }
            ?.joinToString("/")
        val serverLabel = formatServerLabel(
            serverDisplay = cand.serverDisplay,
            audioInfo = audioInfo,
            isMulti = isMulti,
            qualityDetail = variantChain ?: qualityBadge
        )

        return StreamItem(
            url = cand.url,
            headers = headers,
            cookie = session.cookie?.takeIf {
                URI(cand.url).host.equals(URI(embedBase).host, ignoreCase = true)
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

    private fun formatServerLabel(
        serverDisplay: String,
        audioInfo: String,
        isMulti: Boolean,
        qualityDetail: String
    ): String = buildString {
        append("VidRift ").append(serverDisplay)
        if (audioInfo.isNotBlank() &&
            !audioInfo.equals("English", ignoreCase = true) &&
            !audioInfo.equals("Original Audio", ignoreCase = true)
        ) {
            append(" (").append(if (isMulti) "Multi-Audio" else audioInfo).append(')')
        }
        if (qualityDetail.isNotBlank() && !qualityDetail.equals("Auto", ignoreCase = true)) {
            append(" · ").append(qualityDetail)
        }
    }

    internal fun resolveAudioMetadata(
        audioHint: String?,
        manifestLangs: List<String>,
        originalLanguage: String?
    ): Triple<String, List<String>, Boolean> {
        val langs = LinkedHashSet<String>()
        val cleanHint = audioHint.orEmpty()
            .substringAfter("·", audioHint.orEmpty())
            .trim()
        val hintLower = cleanHint.lowercase(Locale.US)
        val explicitMulti = hintLower.contains("multi") || hintLower.contains("dual")

        if (cleanHint.isNotBlank() &&
            !explicitMulti &&
            !hintLower.equals("original") &&
            !hintLower.equals("original audio") &&
            !hintLower.equals("auto")
        ) {
            val normDirect = AudioLanguageDetector.normalizeLanguageCode(cleanHint)
            val explicitlyEnglish = hintLower.contains("english") ||
                hintLower.contains("eng") ||
                hintLower.contains("dual") ||
                Regex("""\ben\b""").containsMatchIn(hintLower)
            val detected = AudioLanguageDetector.detectLanguagesFromText(cleanHint)
                .filter { code -> code != "en" || explicitlyEnglish }
            if (detected.isNotEmpty()) {
                langs.addAll(detected)
            } else if (normDirect.length in 2..3 && normDirect != "und") {
                langs.add(normDirect)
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
            return if (explicitMulti) {
                Triple("Multi-Audio", listOf("hi", "en"), true)
            } else {
                Triple("English", listOf("en"), false)
            }
        }

        val list = langs.toList()
        val isMulti = explicitMulti || list.size > 1
        val display = if (isMulti) {
            AudioLanguageDetector.buildAudioBadge(list, if (list.size == 1) "Multi-Audio" else AudioLanguageDetector.getDisplayLanguage(list.first()))
        } else {
            AudioLanguageDetector.getDisplayLanguage(list.first())
        }
        return Triple(display, list, isMulti)
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private suspend fun collectEmbedSessionStreamingViaWebView(
        embedUrl: String,
        route: String,
        onMetaChunk: (embedHtml: String, embedMetaJson: String, subtitleTracksJson: String, cookie: String?) -> Unit,
        onLaneChunk: (laneKey: String, rawJson: String, laneSubLists: Map<String, String>) -> Unit
    ) {
        val appContext = runCatching { ZenithApp.instance.applicationContext }.getOrNull() ?: return
        val lanesArrayJson = EMBED_LANES.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        val mainHandler = Handler(Looper.getMainLooper())
        val refererSite = activeSiteBaseUrl().trimEnd('/') + "/"

        withTimeoutOrNull(WEBVIEW_TIMEOUT_MS) {
            suspendCancellableCoroutine<Unit> { cont ->
                val finished = AtomicBoolean(false)
                val pollScheduled = AtomicBoolean(false)
                val webViewHolder = arrayOfNulls<WebView>(1)

                fun cleanupAndResume() {
                    if (!finished.compareAndSet(false, true)) return
                    mainHandler.post {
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

                val bridge = object {
                    @JavascriptInterface
                    fun onMetaChunk(payloadJson: String) {
                        if (finished.get()) return
                        runCatching {
                            val obj = JsonParser.parseString(payloadJson).asJsonObject
                            val cookie = runCatching { CookieManager.getInstance().getCookie(embedUrl) }.getOrNull()
                            onMetaChunk(
                                obj.stringOrNull("html").orEmpty(),
                                obj.stringOrNull("embedMeta").orEmpty(),
                                obj.stringOrNull("subtitleTracks").orEmpty(),
                                cookie
                            )
                        }
                    }

                    @JavascriptInterface
                    fun onLaneChunk(laneKey: String, rawJson: String, subListsJson: String) {
                        if (finished.get() || rawJson.isBlank()) return
                        val subListsMap = LinkedHashMap<String, String>()
                        if (subListsJson.isNotBlank()) {
                            runCatching {
                                JsonParser.parseString(subListsJson).asJsonObject.entrySet().forEach { (k, v) ->
                                    val raw = if (v.isJsonPrimitive) v.asString else v.toString()
                                    if (raw.isNotBlank()) subListsMap[k] = raw
                                }
                            }
                        }
                        onLaneChunk(laneKey, rawJson, subListsMap)
                    }

                    @JavascriptInterface
                    fun onComplete() {
                        cleanupAndResume()
                    }
                }

                val collectorJs = """
                    (function() {
                      if (window.__vidriftStarted) return;
                      window.__vidriftStarted = true;
                      var tries = 0;

                      function inspectNow() {
                        try {
                          var title = (document.title || "").toLowerCase();
                          if (title.indexOf("attention required") !== -1 ||
                              document.querySelector('iframe[src*="challenges.cloudflare.com"], .cf-turnstile, iframe[src*="hcaptcha"], iframe[src*="recaptcha"]')) {
                            window.__vidriftBridge.onComplete();
                            return;
                          }
                          var html = document.documentElement ? document.documentElement.outerHTML : "";
                          var metaObj = null;
                          try { if (typeof embedMeta !== "undefined") metaObj = embedMeta; } catch (e) {}
                          var subsObj = null;
                          try { if (typeof subtitleTracks !== "undefined") subsObj = subtitleTracks; } catch (e) {}

                          var token = (metaObj && metaObj.playbackToken) ? String(metaObj.playbackToken) : "";
                          if (!token && html) {
                            var tm = html.match(/"playbackToken"\s*:\s*"([^"]+)"/);
                            if (tm) token = tm[1];
                          }

                          if (!metaObj && !token && tries < 36) {
                            tries++;
                            setTimeout(inspectNow, 80);
                            return;
                          }

                          var metaJsonStr = metaObj ? JSON.stringify(metaObj) : "";
                          var subsJsonStr = subsObj ? JSON.stringify(subsObj) : "";
                          window.__vidriftBridge.onMetaChunk(JSON.stringify({
                            embedMeta: metaJsonStr,
                            subtitleTracks: subsJsonStr,
                            html: metaJsonStr ? "" : html
                          }));

                          var laneNames = $lanesArrayJson;
                          if (!token || !laneNames.length) {
                            window.__vidriftBridge.onComplete();
                            return;
                          }

                          var remaining = laneNames.length;
                          function markDone() {
                            remaining--;
                            if (remaining <= 0) {
                              window.__vidriftBridge.onComplete();
                            }
                          }

                          laneNames.forEach(function(lane) {
                            (async function() {
                              try {
                                var ctrl = new AbortController();
                                var timer = setTimeout(function() { ctrl.abort(); }, $LANE_FETCH_TIMEOUT_MS);
                                var apiUrl = "/api/source/$route?token=" + encodeURIComponent(token) + "&provider=" + encodeURIComponent(lane) + "&parent=";
                                var resp = await fetch(apiUrl, { credentials: "include", signal: ctrl.signal });
                                clearTimeout(timer);
                                if (!resp.ok) return;
                                var txt = await resp.text();
                                if (!txt) return;
                                var subLists = {};
                                try {
                                  var j = JSON.parse(txt);
                                  if (j && Array.isArray(j.streams)) {
                                    var subUrls = [];
                                    for (var i = 0; i < j.streams.length; i++) {
                                      var sUrl = j.streams[i] && j.streams[i].subtitleListUrl;
                                      if (sUrl && subUrls.indexOf(sUrl) === -1) subUrls.push(sUrl);
                                    }
                                    await Promise.all(subUrls.map(async function(sUrl) {
                                      try {
                                        var sCtrl = new AbortController();
                                        var sTimer = setTimeout(function() { sCtrl.abort(); }, 1500);
                                        var sr = await fetch(sUrl, { credentials: "include", signal: sCtrl.signal });
                                        clearTimeout(sTimer);
                                        if (sr.ok) subLists[sUrl] = await sr.text();
                                      } catch (e3) {}
                                    }));
                                  }
                                } catch (e2) {}
                                window.__vidriftBridge.onLaneChunk(lane, txt, JSON.stringify(subLists));
                              } catch (e) {
                              } finally {
                                markDone();
                              }
                            })();
                          });
                        } catch (err) {
                          window.__vidriftBridge.onComplete();
                        }
                      }

                      inspectNow();
                    })();
                """.trimIndent()

                cont.invokeOnCancellation { cleanupAndResume() }

                mainHandler.post {
                    if (finished.get()) return@post
                    try {
                        val wv = WebView(appContext).apply {
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                                userAgentString = CHROME_USER_AGENT
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            }
                            addJavascriptInterface(bridge, "__vidriftBridge")
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val url = request?.url?.toString().orEmpty()
                                    val lower = url.lowercase(Locale.US)
                                    val isEssentialPath = lower.contains("/api/") || lower.contains("/cdn-cgi/")
                                    val isHeavyNonEssential = !isEssentialPath &&
                                        Regex("""\.(woff2?|ttf|otf|mp4|m3u8|ts)(\?|$)""").containsMatchIn(lower)
                                    if (isHeavyNonEssential || WebViewEmbedSniffer.isBlockedAdOrTrackerUrl(url)) {
                                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun onPageStarted(
                                    view: WebView?,
                                    url: String?,
                                    favicon: android.graphics.Bitmap?
                                ) {
                                    super.onPageStarted(view, url, favicon)
                                    if (!finished.get() && pollScheduled.compareAndSet(false, true)) {
                                        mainHandler.postDelayed({
                                            if (!finished.get()) {
                                                view?.evaluateJavascript(collectorJs, null)
                                            }
                                        }, 140L)
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    if (!finished.get()) {
                                        view?.evaluateJavascript(collectorJs, null)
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
                        wv.loadUrl(embedUrl, mapOf("Referer" to refererSite))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "WebView init failed for VidRift ($embedUrl): ${e.message}")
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

    private fun JsonObject.intOrNull(key: String): Int? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return runCatching { el.asInt }.getOrNull()
    }
}
