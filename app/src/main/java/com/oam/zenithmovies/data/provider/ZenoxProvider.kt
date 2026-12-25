package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonArray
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
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Direct multi-backend API provider integrating Zenox (`https://zenox.pw`) clean,
 * ungated streaming sources across both Movies and TV Series:
 * - StreamStart (`Arke`, `Iris`): 4K/1080p/720p/360p fMP4 & AES-128 HLS, multi-audio & subtitles
 * - PlayAPI (`CastleTV`): Fast Hindi/Tamil/Telugu/English multi-audio HLS + VTT subtitles (strong for Indian/Asian TV series)
 * - Movenerds: Proxied multi-provider HLS (VidZee Hindi, VidRock, CineJoy Ultra) + subtitles
 * - Anigato (`Orion`, `Vega`, `Server 1`, `Nova`, `Flash`): Hindi/Telugu/Tamil/English HLS & MP4 + rich subtitles
 * - Cyneva: multi-mirror HLS + multi-language VTT captions
 * - Movix Purstream: multi-audio (French/English) MPEG-TS HLS + VTT subtitles
 *
 * Uses direct native endpoints only; never attempts to solve or bypass Turnstile gates.
 */
object ZenoxProvider {

    private const val TAG = "ZenoxProvider"
    const val PROVIDER_ID = "zenox"
    const val PROVIDER_NAME = "Zenox"

    internal const val DEFAULT_BASE_URL = "https://zenox.pw"
    internal const val DEFAULT_STREAMSTART_URL = "https://streamstart.cfd"
    internal const val DEFAULT_ANIGATO_URL = "https://anigato.lol"
    internal const val DEFAULT_CYNEVA_URL = "https://api.cyneva.space"
    internal const val DEFAULT_CYNEVA_ORIGIN = "https://cyneva.space"
    internal const val DEFAULT_MOVIX_URL = "https://api.movix.tokyo"
    internal const val DEFAULT_PURSTREAM_ORIGIN = "https://purstream.ad"
    internal const val DEFAULT_PLAYAPI_URL = "https://tmdb-embed-api.stayawayx.workers.dev"
    internal const val DEFAULT_MOVENERDS_URL = "https://api.movenerds.space"
    private const val DEFAULT_SUB_VDRK_URL = "https://sub.vdrk.site/v2"
    private const val MAX_ANIGATO_SUBTITLES = 60

    private val httpClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var streamStartBaseUrlOverrideForTest: String? = null

    @Volatile
    internal var anigatoBaseUrlOverrideForTest: String? = null

    @Volatile
    internal var cynevaBaseUrlOverrideForTest: String? = null

    @Volatile
    internal var movixBaseUrlOverrideForTest: String? = null

    @Volatile
    internal var playApiBaseUrlOverrideForTest: String? = null

    @Volatile
    internal var movenerdsBaseUrlOverrideForTest: String? = null

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        streamStartBaseUrlOverrideForTest = null
        anigatoBaseUrlOverrideForTest = null
        cynevaBaseUrlOverrideForTest = null
        movixBaseUrlOverrideForTest = null
        playApiBaseUrlOverrideForTest = null
        movenerdsBaseUrlOverrideForTest = null
        extractionOverrideForTest = null
    }

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: httpClient

    private fun activeStreamStartBaseUrl(): String =
        (streamStartBaseUrlOverrideForTest ?: ProviderCloudSupport.getDynamicUrl("zenox_streamstart", DEFAULT_STREAMSTART_URL, activeClient())).trimEnd('/')

    private fun activeAnigatoBaseUrl(): String =
        (anigatoBaseUrlOverrideForTest ?: ProviderCloudSupport.getDynamicUrl("zenox_anigato", DEFAULT_ANIGATO_URL, activeClient())).trimEnd('/')

    private fun activeCynevaBaseUrl(): String =
        (cynevaBaseUrlOverrideForTest ?: ProviderCloudSupport.getDynamicUrl("zenox_cyneva", DEFAULT_CYNEVA_URL, activeClient())).trimEnd('/')

    private fun activeMovixBaseUrl(): String =
        (movixBaseUrlOverrideForTest ?: ProviderCloudSupport.getDynamicUrl("zenox_movix", DEFAULT_MOVIX_URL, activeClient())).trimEnd('/')

    private fun activePlayApiBaseUrl(): String =
        (playApiBaseUrlOverrideForTest ?: ProviderCloudSupport.getDynamicUrl("zenox_playapi", DEFAULT_PLAYAPI_URL, activeClient())).trimEnd('/')

    private fun activeMovenerdsBaseUrl(): String =
        (movenerdsBaseUrlOverrideForTest ?: ProviderCloudSupport.getDynamicUrl("zenox_movenerds", DEFAULT_MOVENERDS_URL, activeClient())).trimEnd('/')

    internal data class CandidateStream(
        val url: String,
        val serverName: String,
        val qualityHint: String,
        val audioHint: String?,
        val headers: Map<String, String>,
        val subtitles: List<SubtitleItem>,
        val isProgressive: Boolean = false
    )

    suspend fun extractStreams(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int = 1,
        episode: Int = 1,
        year: String = "",
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        extractionOverrideForTest?.let { override ->
            val mocked = override(tmdbId, title, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        if (tmdbId <= 0) return@withContext emptyList()
        val client = activeClient()
        val s = season.coerceAtLeast(1)
        val e = episode.coerceAtLeast(1)

        val streamStartBase = activeStreamStartBaseUrl()
        val anigatoBase = activeAnigatoBaseUrl()
        val cynevaBase = activeCynevaBaseUrl()
        val movixBase = activeMovixBaseUrl()
        val playApiBase = activePlayApiBaseUrl()
        val movenerdsBase = activeMovenerdsBaseUrl()

        val allVerified = coroutineScope {
            val arkeDef = async {
                fetchAndVerifyStreamStart(client, streamStartBase, "Arke", tmdbId, title, isTv, s, e)
            }
            val irisDef = async {
                fetchAndVerifyStreamStart(client, streamStartBase, "Iris", tmdbId, title, isTv, s, e)
            }
            val playApiDef = async {
                fetchAndVerifyPlayApiCastleTv(client, playApiBase, tmdbId, title, isTv, s, e)
            }
            val movenerdsHiDef = async {
                fetchAndVerifyMovenerds(client, movenerdsBase, tmdbId, title, year, isTv, s, e, langParam = "hi")
            }
            val movenerdsEnDef = async {
                fetchAndVerifyMovenerds(client, movenerdsBase, tmdbId, title, year, isTv, s, e, langParam = "en")
            }
            val anigatoDef = async {
                fetchAndVerifyAnigato(client, anigatoBase, tmdbId, title, isTv, s, e)
            }
            val cynevaDef = async {
                fetchAndVerifyCyneva(client, cynevaBase, tmdbId, title, isTv, s, e)
            }
            val movixDef = async {
                fetchAndVerifyMovixPurstream(client, movixBase, tmdbId, title, isTv, s, e)
            }
            listOf(arkeDef, irisDef, playApiDef, movenerdsHiDef, movenerdsEnDef, anigatoDef, cynevaDef, movixDef).awaitAll().flatten()
        }

        if (allVerified.isEmpty()) return@withContext emptyList()

        // If any surviving stream lacks subtitles, enrich ONLY those streams lazily from vdrk
        val needsFallbackSubs = allVerified.any { it.subtitles.isEmpty() }
        val vdrkSubs = if (needsFallbackSubs) {
            val vdrkBase = ProviderCloudSupport.getDynamicUrl("fmovies_sub_vdrk", DEFAULT_SUB_VDRK_URL, client).trimEnd('/')
            val vdrkUrl = if (isTv) "$vdrkBase/tv/$tmdbId/$s/$e" else "$vdrkBase/movie/$tmdbId"
            val vdrkRes = HlsManifestInspectHelper.executeHttp(client, vdrkUrl, timeoutMs = 2_500L)
            if (vdrkRes != null && vdrkRes.code in 200..299 && vdrkRes.body.isNotBlank()) {
                FMoviesProvider.parseVdrkSubtitles(vdrkRes.body)
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }

        val enriched = if (vdrkSubs.isEmpty()) {
            allVerified
        } else {
            allVerified.map { item ->
                if (item.subtitles.isEmpty()) item.copy(subtitles = vdrkSubs) else item
            }
        }

        val sorted = enriched.sortedWith(
            compareByDescending<StreamItem> { ProviderCloudSupport.qualityRank(it.qualityBadge) }
                .thenByDescending { if (it.isMultiAudio) 2 else if (it.audioLanguages.contains("hi") || it.audioLanguages.contains("en")) 1 else 0 }
                .thenByDescending { if (it.subtitles.isNotEmpty()) 1 else 0 }
        )

        val emitted = ArrayList<StreamItem>(sorted.size)
        val seenUrls = HashSet<String>()
        for (item in sorted) {
            if (seenUrls.add(item.url)) {
                emitted.add(item)
                onStreamFound(item)
            }
        }

        if (emitted.isNotEmpty()) {
            Log.i(TAG, "Resolved ${emitted.size} playable Zenox stream(s) for tmdb=$tmdbId (isTv=$isTv S${s}E${e})")
        }
        emitted
    }

    private suspend fun fetchAndVerifyStreamStart(
        client: OkHttpClient,
        baseUrl: String,
        nodeName: String,
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<StreamItem> {
        val url = if (isTv) {
            "$baseUrl/$nodeName/tv/$tmdbId/$season/$episode"
        } else {
            "$baseUrl/$nodeName/movie/$tmdbId"
        }
        val headers = mapOf(
            "Origin" to baseUrl,
            "Referer" to "$baseUrl/"
        )
        val res = HlsManifestInspectHelper.executeHttp(client, url, headers = headers, timeoutMs = 8_000L)
            ?: return emptyList()
        if (res.code !in 200..299 || res.body.isBlank()) return emptyList()

        val candidates = parseStreamStartPayload(res.body, nodeName, headers)
        if (candidates.isEmpty()) return emptyList()

        return verifyCandidatesParallel(client, candidates, title)
    }

    internal fun parseStreamStartPayload(
        rawJson: String,
        nodeName: String,
        headers: Map<String, String>
    ): List<CandidateStream> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val subs = parseGenericSubtitles(root.get("subtitles"), baseUrl = headers["Origin"].orEmpty())
        val providers = root.get("providers")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()

        val out = ArrayList<CandidateStream>()
        for (pEl in providers) {
            val pObj = pEl?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val sources = pObj.get("sources")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
            for ((idx, sEl) in sources.withIndex()) {
                val sObj = sEl?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val streamUrl = sObj.stringOrNull("url")
                    ?.takeIf { it.startsWith("http", ignoreCase = true) }
                    ?: continue
                val rawType = sObj.stringOrNull("type")?.lowercase(Locale.US) ?: ""
                val isProgressive = rawType == "mp4" || rawType == "file" ||
                    Regex("""\.(mp4|mkv|webm)(?:$|[?#])""", RegexOption.IGNORE_CASE).containsMatchIn(streamUrl)
                val q = sObj.stringOrNull("quality")?.let { normalizeQualityHint(it) } ?: "1080p"
                val lang = sObj.stringOrNull("language")
                val suffix = if (idx == 0) "" else " #${idx + 1}"
                out.add(
                    CandidateStream(
                        url = streamUrl,
                        serverName = "Zenox $nodeName$suffix",
                        qualityHint = q,
                        audioHint = lang,
                        headers = headers,
                        subtitles = subs,
                        isProgressive = isProgressive
                    )
                )
            }
        }
        return out
    }

    private suspend fun fetchAndVerifyAnigato(
        client: OkHttpClient,
        baseUrl: String,
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<StreamItem> {
        val streamUrl = if (isTv) {
            "$baseUrl/api/cinema/stream/tmdb-$tmdbId?type=series&season=$season&episode=$episode"
        } else {
            "$baseUrl/api/cinema/stream/tmdb-$tmdbId?type=movie"
        }
        val subsUrl = if (isTv) {
            "$baseUrl/api/cinema/subtitles/tmdb-$tmdbId?type=series&season=$season&episode=$episode"
        } else {
            "$baseUrl/api/cinema/subtitles/tmdb-$tmdbId?type=movie"
        }
        val headers = mapOf(
            "Origin" to baseUrl,
            "Referer" to "$baseUrl/"
        )

        val (streamRes, subsRes) = coroutineScope {
            val sDef = async { HlsManifestInspectHelper.executeHttp(client, streamUrl, headers, timeoutMs = 8_500L) }
            val subDef = async { HlsManifestInspectHelper.executeHttp(client, subsUrl, headers, timeoutMs = 5_000L) }
            sDef.await() to subDef.await()
        }
        if (streamRes == null || streamRes.code !in 200..299 || streamRes.body.isBlank()) return emptyList()

        val sharedSubs = if (subsRes != null && subsRes.code in 200..299 && subsRes.body.isNotBlank()) {
            parseAnigatoSubtitles(subsRes.body, baseUrl)
        } else {
            emptyList()
        }

        val candidates = parseAnigatoStreamsPayload(streamRes.body, baseUrl, headers, sharedSubs)
        if (candidates.isEmpty()) return emptyList()

        return verifyCandidatesParallel(client, candidates, title)
    }

    internal fun parseAnigatoStreamsPayload(
        rawJson: String,
        baseUrl: String,
        headers: Map<String, String>,
        sharedSubs: List<SubtitleItem>
    ): List<CandidateStream> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val streamsArr = root.get("streams")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val out = ArrayList<CandidateStream>()

        for (el in streamsArr) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val rawUrl = obj.stringOrNull("url") ?: continue
            val resolvedUrl = HlsManifestInspectHelper.resolveRelativeUri(rawUrl, baseUrl)
            if (!resolvedUrl.startsWith("http", ignoreCase = true)) continue

            val serverLabel = obj.stringOrNull("serverName") ?: obj.stringOrNull("name") ?: "Mirror"
            val inlineSubs = parseGenericSubtitles(obj.get("subtitles"), baseUrl)
            val mergedSubs = HlsManifestInspectHelper.mergeAndNormalizeSubtitles(inlineSubs, sharedSubs, maxTotal = MAX_ANIGATO_SUBTITLES)
            val isM3u8 = obj.booleanOrNull("isM3U8") == true ||
                resolvedUrl.contains(".m3u8", ignoreCase = true) ||
                resolvedUrl.contains("/playlist", ignoreCase = true) ||
                resolvedUrl.contains("/proxy", ignoreCase = true)

            val audioHint = detectAnigatoAudioHint(resolvedUrl, serverLabel, obj.stringOrNull("type"))
            val qualitiesArr = obj.get("qualities")?.takeIf { it.isJsonArray }?.asJsonArray

            if (!isM3u8 && qualitiesArr != null && qualitiesArr.size() > 0) {
                for (qEl in qualitiesArr) {
                    val qObj = qEl?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val qUrl = qObj.stringOrNull("url")?.let { HlsManifestInspectHelper.resolveRelativeUri(it, baseUrl) }
                        ?.takeIf { it.startsWith("http", ignoreCase = true) }
                        ?: continue
                    val qLabel = qObj.stringOrNull("label")?.let { normalizeQualityHint(it) } ?: "720p"
                    out.add(
                        CandidateStream(
                            url = qUrl,
                            serverName = "Zenox $serverLabel",
                            qualityHint = qLabel,
                            audioHint = audioHint,
                            headers = headers,
                            subtitles = mergedSubs,
                            isProgressive = true
                        )
                    )
                }
            } else {
                val q = obj.stringOrNull("quality")?.let { normalizeQualityHint(it) } ?: "1080p"
                out.add(
                    CandidateStream(
                        url = resolvedUrl,
                        serverName = "Zenox $serverLabel",
                        qualityHint = q,
                        audioHint = audioHint,
                        headers = headers,
                        subtitles = mergedSubs,
                        isProgressive = !isM3u8 && Regex("""\.(mp4|mkv|webm)(?:$|[?#])""", RegexOption.IGNORE_CASE).containsMatchIn(resolvedUrl)
                    )
                )
            }
        }
        val priority = listOf("orion", "vega", "server 1", "main", "polaris", "flash", "nova", "atlas")
        return out.sortedBy { cand ->
            val idx = priority.indexOfFirst { cand.serverName.contains(it, ignoreCase = true) }
            if (idx >= 0) idx else priority.size
        }.take(6)
    }

    internal fun parseAnigatoSubtitles(rawJson: String, baseUrl: String): List<SubtitleItem> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val arr = root.get("subtitles")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val picked = ArrayList<SubtitleItem>(MAX_ANIGATO_SUBTITLES)
        val perLangCounts = HashMap<String, Int>()
        val seenUrls = HashSet<String>()

        // Round-robin prioritize popular languages while capping per-language noise (e.g. 900 opensubs variants)
        val priorityLangs = setOf("en", "hi", "es", "fr", "de", "ar", "pt", "it", "ja", "ko", "ta", "te", "tr", "ru", "id")

        fun tryAdd(el: JsonElement?, requirePriority: Boolean) {
            if (picked.size >= MAX_ANIGATO_SUBTITLES) return
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: return
            val rawUrl = obj.stringOrNull("url") ?: return
            val resolvedUrl = HlsManifestInspectHelper.resolveRelativeUri(rawUrl, baseUrl)
            if (!resolvedUrl.startsWith("http", ignoreCase = true) || !seenUrls.add(resolvedUrl)) return

            val rawLang = obj.stringOrNull("lang") ?: obj.stringOrNull("label") ?: "en"
            val normLang = resolveSubtitleLangCode(rawLang, obj.stringOrNull("label"))
            if (requirePriority && normLang !in priorityLangs) return

            val limit = if (normLang == "en" || normLang == "hi") 6 else 2
            val current = perLangCounts[normLang] ?: 0
            if (current >= limit) {
                seenUrls.remove(resolvedUrl)
                return
            }

            // Note: /api/cinema/subtitle-file converts SRT to WEBVTT dynamically on the server
            val format = if (resolvedUrl.contains("/api/cinema/subtitle-file", ignoreCase = true)) {
                "vtt"
            } else {
                obj.stringOrNull("type") ?: obj.stringOrNull("format")
            }
            val item = HlsManifestInspectHelper.buildSubtitleItem(
                url = resolvedUrl,
                language = normLang,
                label = obj.stringOrNull("label"),
                format = format,
                source = SubtitleSource.SERVER
            ) ?: return
            perLangCounts[normLang] = current + 1
            picked.add(item)
        }

        for (el in arr) tryAdd(el, requirePriority = true)
        for (el in arr) tryAdd(el, requirePriority = false)
        return picked
    }

    private suspend fun fetchAndVerifyCyneva(
        client: OkHttpClient,
        baseUrl: String,
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<StreamItem> {
        val url = if (isTv) {
            "$baseUrl/api/v1/streams/tv/$tmdbId?season=$season&episode=$episode"
        } else {
            "$baseUrl/api/v1/streams/movie/$tmdbId"
        }
        val headers = mapOf(
            "Origin" to DEFAULT_CYNEVA_ORIGIN,
            "Referer" to "$DEFAULT_CYNEVA_ORIGIN/"
        )
        val res = HlsManifestInspectHelper.executeHttp(client, url, headers = headers, timeoutMs = 8_000L)
            ?: return emptyList()
        if (res.code !in 200..299 || res.body.isBlank()) return emptyList()

        val candidates = parseCynevaPayload(res.body, baseUrl, headers)
        if (candidates.isEmpty()) return emptyList()

        return verifyCandidatesParallel(client, candidates, title)
    }

    internal fun parseCynevaPayload(
        rawJson: String,
        baseUrl: String,
        headers: Map<String, String>
    ): List<CandidateStream> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val subs = parseGenericSubtitles(root.get("subtitles"), baseUrl)
        val sources = root.get("sources")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val preferredOrder = listOf("vpn84", "meowtv", "cinejoy_ultra", "vidrock")

        val candidates = ArrayList<CandidateStream>()
        for (el in sources) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val rawUrl = obj.stringOrNull("url") ?: continue
            val resolvedUrl = HlsManifestInspectHelper.resolveRelativeUri(rawUrl, baseUrl)
            if (!resolvedUrl.startsWith("http", ignoreCase = true)) continue
            val serverLabel = obj.stringOrNull("serverName") ?: obj.stringOrNull("providerId") ?: "Cloud"
            val q = obj.stringOrNull("quality")?.let { normalizeQualityHint(it) } ?: "1080p"
            val inlineSubs = parseGenericSubtitles(obj.get("subtitles"), baseUrl)
            val merged = HlsManifestInspectHelper.mergeAndNormalizeSubtitles(inlineSubs, subs)

            candidates.add(
                CandidateStream(
                    url = resolvedUrl,
                    serverName = "Zenox $serverLabel",
                    qualityHint = q,
                    audioHint = obj.stringOrNull("language"),
                    headers = headers,
                    subtitles = merged,
                    isProgressive = obj.stringOrNull("type").equals("mp4", ignoreCase = true)
                )
            )
        }
        return candidates.sortedBy { cand ->
            val idx = preferredOrder.indexOfFirst { cand.serverName.contains(it, ignoreCase = true) }
            if (idx >= 0) idx else preferredOrder.size
        }.take(5)
    }

    private suspend fun fetchAndVerifyMovixPurstream(
        client: OkHttpClient,
        baseUrl: String,
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<StreamItem> {
        val url = if (isTv) {
            "$baseUrl/api/purstream/tv/$tmdbId/stream?season=$season&episode=$episode"
        } else {
            "$baseUrl/api/purstream/movie/$tmdbId/stream"
        }
        val res = HlsManifestInspectHelper.executeHttp(client, url, timeoutMs = 8_000L) ?: return emptyList()
        if (res.code !in 200..299 || res.body.isBlank()) return emptyList()

        val candidates = parseMovixPurstreamPayload(res.body)
        if (candidates.isEmpty()) return emptyList()
        return verifyCandidatesParallel(client, candidates, title)
    }

    private suspend fun fetchAndVerifyPlayApiCastleTv(
        client: OkHttpClient,
        baseUrl: String,
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<StreamItem> {
        val url = if (isTv) {
            "$baseUrl/api/streams/castletv/tv/$tmdbId?season=$season&episode=$episode"
        } else {
            "$baseUrl/api/streams/castletv/movie/$tmdbId"
        }
        val res = HlsManifestInspectHelper.executeHttp(client, url, timeoutMs = 8_000L) ?: return emptyList()
        if (res.code !in 200..299 || res.body.isBlank()) return emptyList()

        val candidates = parsePlayApiCastlePayload(res.body)
        if (candidates.isEmpty()) return emptyList()
        return verifyCandidatesParallel(client, candidates, title)
    }

    internal fun parsePlayApiCastlePayload(rawJson: String): List<CandidateStream> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val streams = root.get("streams")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val out = ArrayList<CandidateStream>()
        for (el in streams) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val streamUrl = obj.stringOrNull("url")
                ?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: continue
            val rawName = obj.stringOrNull("name") ?: "CastleTV"
            val langTag = Regex("""\[([^\]]+)]""").find(rawName)?.groupValues?.get(1)?.trim()
            val qualityHint = when {
                streamUrl.contains("/2160/") -> "4K"
                streamUrl.contains("/1080/") -> "1080p"
                streamUrl.contains("/720/") -> "720p"
                streamUrl.contains("/480/") -> "480p"
                streamUrl.contains("/360/") -> "360p"
                else -> obj.stringOrNull("quality")?.let { normalizeQualityHint(it) } ?: "720p"
            }
            val headers = LinkedHashMap<String, String>()
            obj.get("headers")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (k, v) ->
                if (v.isJsonPrimitive) {
                    headers[k] = v.asString
                }
            }
            val subs = parseGenericSubtitles(obj.get("subtitles"), baseUrl = "")
            val serverName = if (!langTag.isNullOrBlank()) "Zenox Castle ($langTag)" else "Zenox Castle"
            out.add(
                CandidateStream(
                    url = streamUrl,
                    serverName = serverName,
                    qualityHint = qualityHint,
                    audioHint = langTag,
                    headers = headers,
                    subtitles = subs,
                    isProgressive = false
                )
            )
        }
        return out.take(6)
    }

    private suspend fun fetchAndVerifyMovenerds(
        client: OkHttpClient,
        baseUrl: String,
        tmdbId: Int,
        title: String,
        year: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        langParam: String
    ): List<StreamItem> {
        val cleanTitle = title.replace(Regex("""\s*-\s*S\d+E\d+.*"""), "")
            .replace(Regex("""\s*\([S\d:E\d\s-]+\).*"""), "")
            .trim()
        val encodedTitle = URLEncoder.encode(cleanTitle.ifEmpty { title }, "UTF-8")
        val cleanYear = year.trim().take(4).takeIf { it.length == 4 && it.all(Char::isDigit) }.orEmpty()
        val q = StringBuilder("$baseUrl/api/stream?tmdbId=$tmdbId&type=${if (isTv) "tv" else "movie"}&title=$encodedTitle&language=$langParam")
        if (cleanYear.isNotEmpty()) q.append("&year=").append(cleanYear)
        if (isTv) q.append("&season=").append(season).append("&episode=").append(episode)

        val res = HlsManifestInspectHelper.executeHttp(client, q.toString(), timeoutMs = 8_500L) ?: return emptyList()
        if (res.code !in 200..299 || res.body.isBlank()) return emptyList()

        val candidates = parseMovenerdsPayload(res.body, baseUrl)
        if (candidates.isEmpty()) return emptyList()
        return verifyCandidatesParallel(client, candidates, title)
    }

    internal fun parseMovenerdsPayload(rawJson: String, baseUrl: String): List<CandidateStream> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val subs = parseMovenerdsSubtitles(root.get("subtitles"), baseUrl)
        val rawLanguage = root.stringOrNull("language")
        val seenUrls = HashSet<String>()
        val out = ArrayList<CandidateStream>()

        fun collectArray(arr: JsonArray?) {
            if (arr == null) return
            for (el in arr) {
                val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val rawUrl = obj.stringOrNull("url") ?: continue
                val resolvedUrl = HlsManifestInspectHelper.resolveRelativeUri(rawUrl, baseUrl)
                if (!resolvedUrl.startsWith("http", ignoreCase = true) || !seenUrls.add(resolvedUrl)) continue

                val rawName = obj.stringOrNull("name") ?: obj.stringOrNull("providerName") ?: "Stream"
                val isHindi = obj.stringOrNull("language").equals("hi", ignoreCase = true) ||
                    obj.stringOrNull("id")?.contains("hindi", ignoreCase = true) == true ||
                    rawName.contains("hindi", ignoreCase = true) ||
                    rawLanguage.equals("hi", ignoreCase = true)
                val quality = normalizeQualityHint(obj.stringOrNull("quality") ?: rawName)
                val cleanProvider = obj.stringOrNull("providerName")?.takeIf { it.isNotBlank() } ?: "Edge"
                val serverName = if (isHindi) "Zenox $cleanProvider (Hindi)" else "Zenox $cleanProvider"

                out.add(
                    CandidateStream(
                        url = resolvedUrl,
                        serverName = serverName,
                        qualityHint = quality,
                        audioHint = if (isHindi) "Hindi" else obj.stringOrNull("language"),
                        // api.movenerds.space proxy links embed their own upstream Referer/Origin query args
                        headers = emptyMap(),
                        subtitles = subs,
                        isProgressive = obj.stringOrNull("type").equals("mp4", ignoreCase = true)
                    )
                )
            }
        }

        collectArray(root.get("primarySources")?.takeIf { it.isJsonArray }?.asJsonArray)
        root.get("allProviders")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (_, v) ->
            collectArray(v?.takeIf { it.isJsonArray }?.asJsonArray)
        }
        return out.take(6)
    }

    private fun parseMovenerdsSubtitles(el: JsonElement?, baseUrl: String): List<SubtitleItem> {
        val arr = el?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val out = ArrayList<SubtitleItem>(arr.size())
        for (itemEl in arr) {
            val obj = itemEl?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val rawUrl = obj.stringOrNull("url") ?: continue
            val resolved = HlsManifestInspectHelper.resolveRelativeUri(rawUrl, baseUrl)
            val rawLang = obj.stringOrNull("language")
            val rawLabel = obj.stringOrNull("label")
            val fileStem = runCatching {
                URI(resolved).path.substringAfterLast('/').substringBeforeLast('.')
                    .replace('_', ' ').replace('-', ' ').trim()
            }.getOrNull().orEmpty()
            val effectiveLabel = if (rawLabel.isNullOrBlank() || rawLabel.equals("UND", ignoreCase = true)) {
                fileStem.replaceFirstChar { it.titlecase(Locale.US) }.ifBlank { rawLabel }
            } else {
                rawLabel
            }
            val effectiveCode = if (rawLang.isNullOrBlank() || rawLang.equals("und", ignoreCase = true)) {
                resolveSubtitleLangCode(null, effectiveLabel)
            } else {
                resolveSubtitleLangCode(rawLang, effectiveLabel)
            }
            HlsManifestInspectHelper.buildSubtitleItem(
                url = resolved,
                language = effectiveCode,
                label = effectiveLabel,
                format = obj.stringOrNull("format"),
                source = SubtitleSource.SERVER
            )?.let { out.add(it) }
        }
        return out.distinctBy { it.url }
    }

    internal fun parseMovixPurstreamPayload(rawJson: String): List<CandidateStream> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val sources = root.get("sources")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val headers = mapOf("Referer" to "$DEFAULT_PURSTREAM_ORIGIN/")
        val out = ArrayList<CandidateStream>()
        for (el in sources) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val streamUrl = obj.stringOrNull("url")
                ?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: continue
            val name = obj.stringOrNull("name") ?: "Pulse"
            out.add(
                CandidateStream(
                    url = streamUrl,
                    serverName = "Zenox Pulse",
                    qualityHint = normalizeQualityHint(name),
                    audioHint = if (name.contains("multi", ignoreCase = true)) "Multi-Audio" else null,
                    headers = headers,
                    subtitles = emptyList(),
                    isProgressive = obj.stringOrNull("format").equals("mp4", ignoreCase = true)
                )
            )
        }
        return out
    }

    private suspend fun verifyCandidatesParallel(
        client: OkHttpClient,
        candidates: List<CandidateStream>,
        title: String
    ): List<StreamItem> = coroutineScope {
        candidates.map { candidate ->
            async {
                verifySingleCandidate(client, candidate, title)
            }
        }.awaitAll().flatten()
    }

    private suspend fun verifySingleCandidate(
        client: OkHttpClient,
        candidate: CandidateStream,
        title: String
    ): List<StreamItem> {
        if (candidate.isProgressive) {
            if (!HlsManifestInspectHelper.probeProgressivePlayable(client, candidate.url, candidate.headers)) {
                return emptyList()
            }
            val langs = detectAudioLanguages(emptyList(), candidate.audioHint, candidate.serverName)
            val isMulti = langs.size > 1
            return listOf(
                StreamItem(
                    url = candidate.url,
                    headers = candidate.headers,
                    mediaType = StreamMediaType.PROGRESSIVE,
                    mimeType = MimeTypes.VIDEO_MP4,
                    title = title,
                    subtitles = candidate.subtitles,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME,
                    serverName = candidate.serverName,
                    qualityBadge = candidate.qualityHint,
                    audioInfo = buildAudioBadge(langs, candidate.audioHint),
                    audioLanguages = langs,
                    isMultiAudio = isMulti,
                    isDirectFile = true,
                    stripDefaultReferer = true
                )
            )
        }

        val manifest = HlsManifestInspectHelper.probeHlsStreamPlayable(
            client = client,
            streamUrl = candidate.url,
            headers = candidate.headers,
            allowWrappedImageContentType = false
        ) ?: return emptyList()

        val subsMerged = HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
            manifest.embeddedSubtitles,
            candidate.subtitles
        )
        val audioLangs = detectAudioLanguages(manifest.audioLanguages, candidate.audioHint, candidate.serverName)
        val isMulti = audioLangs.size > 1 || manifest.hasSeparateAudioMedia
        val audioInfo = buildAudioBadge(audioLangs, candidate.audioHint)

        // Preserve master playlist whenever audio is in separate #EXT-X-MEDIA tracks so ExoPlayer loads all audio, subtitle, & quality tracks
        if (manifest.isMaster && !manifest.hasSeparateAudioMedia && manifest.variants.size > 1) {
            return manifest.variants.distinctBy { it.qualityLabel }.map { variant ->
                StreamItem(
                    url = variant.playlistUrl,
                    headers = candidate.headers,
                    mediaType = StreamMediaType.HLS,
                    mimeType = MimeTypes.APPLICATION_M3U8,
                    title = title,
                    subtitles = subsMerged,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME,
                    serverName = candidate.serverName,
                    qualityBadge = variant.qualityLabel,
                    audioInfo = audioInfo,
                    audioLanguages = audioLangs,
                    isMultiAudio = isMulti,
                    isDirectFile = false,
                    stripDefaultReferer = true
                )
            }
        }

        val topQuality = manifest.variants.firstOrNull()?.qualityLabel ?: candidate.qualityHint
        return listOf(
            StreamItem(
                url = candidate.url,
                headers = candidate.headers,
                mediaType = StreamMediaType.HLS,
                mimeType = MimeTypes.APPLICATION_M3U8,
                title = title,
                subtitles = subsMerged,
                providerId = PROVIDER_ID,
                providerName = PROVIDER_NAME,
                serverName = candidate.serverName,
                qualityBadge = topQuality,
                audioInfo = audioInfo,
                audioLanguages = audioLangs,
                isMultiAudio = isMulti,
                isDirectFile = false,
                stripDefaultReferer = true
            )
        )
    }

    internal fun parseGenericSubtitles(el: JsonElement?, baseUrl: String): List<SubtitleItem> {
        val arr = el?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val out = ArrayList<SubtitleItem>(arr.size())
        for (itemEl in arr) {
            val obj = itemEl?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val rawUrl = obj.stringOrNull("url") ?: obj.stringOrNull("file") ?: continue
            val resolved = if (baseUrl.isNotBlank()) {
                HlsManifestInspectHelper.resolveRelativeUri(rawUrl, baseUrl)
            } else {
                rawUrl
            }
            val rawLang = obj.stringOrNull("langCode")
                ?: obj.stringOrNull("lang")
                ?: obj.stringOrNull("language_code")
                ?: obj.stringOrNull("language")
                ?: obj.stringOrNull("srclang")
            val rawLabel = obj.stringOrNull("label") ?: obj.stringOrNull("name")
            val resolvedCode = resolveSubtitleLangCode(rawLang, rawLabel)
            HlsManifestInspectHelper.buildSubtitleItem(
                url = resolved,
                language = resolvedCode,
                label = rawLabel,
                format = obj.stringOrNull("format") ?: obj.stringOrNull("type"),
                source = SubtitleSource.SERVER
            )?.let { out.add(it) }
        }
        return out.distinctBy { it.url }
    }

    private val ISO_LABEL_CODES = mapOf(
        "albanian" to "sq",
        "arabic" to "ar",
        "bosnian" to "bs",
        "bulgarian" to "bg",
        "chinese" to "zh",
        "croatian" to "hr",
        "czech" to "cs",
        "danish" to "da",
        "dutch" to "nl",
        "english" to "en",
        "finnish" to "fi",
        "french" to "fr",
        "german" to "de",
        "greek" to "el",
        "hindi" to "hi",
        "hungarian" to "hu",
        "indonesian" to "id",
        "italian" to "it",
        "japanese" to "ja",
        "korean" to "ko",
        "malay" to "ms",
        "norwegian" to "no",
        "persian" to "fa",
        "polish" to "pl",
        "portuguese" to "pt",
        "romanian" to "ro",
        "russian" to "ru",
        "serbian" to "sr",
        "slovak" to "sk",
        "slovenian" to "sl",
        "spanish" to "es",
        "swedish" to "sv",
        "tagalog" to "tl",
        "tamil" to "ta",
        "telugu" to "te",
        "thai" to "th",
        "turkish" to "tr",
        "ukrainian" to "uk",
        "vietnamese" to "vi"
    )

    /**
     * Fixes APIs (such as Cyneva) that emit `lang="en"` even when `label` names a non-English language.
     */
    internal fun resolveSubtitleLangCode(rawLang: String?, rawLabel: String?): String {
        val label = rawLabel?.trim().orEmpty()
        val lang = rawLang?.trim().orEmpty()
        if (label.isNotEmpty() && (lang.isEmpty() || lang.equals("en", ignoreCase = true) || lang.equals("eng", ignoreCase = true))) {
            val cleanLabel = label.substringBefore('#').substringBefore('(').trim()
            if (cleanLabel.isNotEmpty() && !cleanLabel.equals("English", ignoreCase = true)) {
                ISO_LABEL_CODES[cleanLabel.lowercase(Locale.US)]?.let { return it }
                val mapped = AudioLanguageDetector.normalizeLanguageCode(cleanLabel)
                if (mapped.length in 2..3 && !mapped.equals("en", ignoreCase = true)) {
                    return mapped
                }
            }
        }
        return AudioLanguageDetector.normalizeLanguageCode(lang.ifEmpty { label.ifEmpty { "en" } })
    }

    internal fun detectAnigatoAudioHint(url: String, serverLabel: String, type: String?): String? {
        val decoded = runCatching { URLDecoder.decode(url, "UTF-8") }.getOrDefault(url).lowercase(Locale.US)
        val combined = "$decoded $serverLabel ${type.orEmpty()}".lowercase(Locale.US)
        return when {
            combined.contains("audio=hi") || combined.contains("hindi") -> "Hindi"
            combined.contains("audio=ta") || combined.contains("tamil") -> "Tamil"
            combined.contains("audio=te") || combined.contains("telugu") -> "Telugu"
            combined.contains("dub") -> "Dubbed"
            else -> null
        }
    }

    private fun detectAudioLanguages(
        manifestLangs: List<String>,
        audioHint: String?,
        serverName: String
    ): List<String> {
        val out = LinkedHashSet<String>()
        out.addAll(manifestLangs.filter { it.isNotBlank() && it != "und" })
        val hintText = listOfNotNull(audioHint, serverName).joinToString(" ")
        if (hintText.isNotBlank()) {
            val lower = hintText.lowercase(Locale.US)
            if (lower.contains("hindi")) out.add("hi")
            if (lower.contains("italian")) out.add("it")
            if (lower.contains("french") || lower.contains("français")) out.add("fr")
            if (lower.contains("tamil")) out.add("ta")
            if (lower.contains("telugu")) out.add("te")
            if (lower.contains("spanish")) out.add("es")
            if (lower.contains("english")) out.add("en")
        }
        if (out.isEmpty()) out.add("en")
        return out.toList()
    }

    private fun buildAudioBadge(langs: List<String>, rawHint: String?): String {
        if (langs.size > 1) return AudioLanguageDetector.buildAudioBadge(langs, rawHint.orEmpty())
        val first = langs.firstOrNull() ?: return rawHint?.takeIf { it.isNotBlank() } ?: "Original Audio"
        return if (first == "en") "English" else AudioLanguageDetector.getDisplayLanguage(first)
    }

    internal fun normalizeQualityHint(raw: String): String {
        val lower = raw.lowercase(Locale.US)
        return when {
            lower.contains("2160") || lower.contains("4k") || lower.contains("uhd") -> "4K"
            lower.contains("1440") -> "1440p"
            lower.contains("1080") -> "1080p"
            lower.contains("720") -> "720p"
            lower.contains("480") -> "480p"
            lower.contains("360") -> "360p"
            else -> "1080p"
        }
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return el.asString?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private fun JsonObject.booleanOrNull(key: String): Boolean? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return runCatching { el.asBoolean }.getOrNull()
    }
}
