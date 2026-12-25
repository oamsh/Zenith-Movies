package com.oam.zenithmovies.data.provider

import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Native Kotlin implementation of the MovieBox Web provider from the Vega ecosystem.
 *
 * Scrapes MovieBox Web API (https://officialmoviebox.com) and extracts fast streaming CDN
 * sources across multiple audio feeds and resolutions (e.g. "Original Audio 360", "Original Audio 720",
 * "Hindi 720", "Original Audio 1080").
 *
 * Serves as the high-speed smart fallback for titles that lack HubCloud lockers on VegaMovies
 * (e.g., Mirzapur, Sacred Games, Panchayat, and popular Indian web series).
 */
object MovieBoxWebProvider {

    private const val TAG = "MovieBoxWebProvider"
    private const val BASE_URL = "https://officialmoviebox.com"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val CLIENT_INFO = """{"timezone":"Asia/Colombo"}"""
    private val HEADER_TOKEN_REGEX = Regex("""^[!#$%&'*+\-.^_`|~0-9A-Za-z]+$""")
    private val URL_RESOLUTION_REGEX = Regex("""(?i)/(?:low/)?(2160|1080|720|480|360)p(?:/|$|[?#])""")
    private const val H5_FORBIDDEN_COOLDOWN_MS = 15 * 60 * 1000L

    private val httpClient by lazy {
        NetworkClient.buildBaseClient()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val playV2SessionRef = AtomicReference<MovieBoxPlayV2Crypto.DerivedSession?>(null)
    private val sessionLock = Any()
    private val h5TokenRef = AtomicReference<String>("")
    private val h5TokenLock = Any()

    @Volatile
    private var h5BlockedUntilMs: Long = 0L

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var baseUrlOverrideForTest: String? = null

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        baseUrlOverrideForTest = null
        h5BlockedUntilMs = 0L
        playV2SessionRef.set(null)
        h5TokenRef.set("")
        MovieBoxMobileBff.resetForTest()
    }

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: httpClient

    private fun activeBaseUrl(): String =
        (baseUrlOverrideForTest ?: ProviderCloudSupport.getDynamicUrl("moviebox", BASE_URL)).trimEnd('/')

    data class MovieBoxCandidate(
        val subjectId: String,
        val detailPath: String,
        val title: String,
        val season: Int,
        val subjectType: Int,
        val fallbackSubjectId: String = "",
        val fallbackDetailPath: String = ""
    )

    private sealed class PlayResponse {
        data class Success(val root: JsonObject) : PlayResponse()
        data object RateLimited : PlayResponse()
        data object Forbidden : PlayResponse()
        data object Empty : PlayResponse()
    }

    private fun buildWatchReferer(
        baseUrl: String,
        subjectId: String,
        detailPath: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): String {
        val detailSe = if (isTv && season > 0) season.toString() else ""
        val detailEp = if (isTv && episode > 0) episode.toString() else ""
        val query = listOf(
            "id" to subjectId,
            "type" to "/movie/detail",
            "detailSe" to detailSe,
            "detailEp" to detailEp,
            "lang" to "en"
        ).joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return "$baseUrl/movies/$detailPath?$query"
    }

    /**
     * Resolves the real stream quality badge by prioritizing explicit URL path resolution markers
     * (e.g. `/low/480p/.../index.mpd` -> `"480p"`) over MovieBox's catalog `resolutions` field
     * (which often lists `"1080,720,480"` even when serving a `/low/480p/` guest stream).
     */
    internal fun resolveActualQualityBadge(url: String, declaredResolutions: String): String {
        val urlMatch = URL_RESOLUTION_REGEX.find(url)?.groupValues?.getOrNull(1)
        if (urlMatch != null) {
            return when (urlMatch) {
                "2160" -> "4K"
                else -> "${urlMatch}p"
            }
        }
        return when {
            declaredResolutions.contains("2160") || declaredResolutions.contains("4K", true) -> "4K"
            declaredResolutions.contains("1080") -> "1080p"
            declaredResolutions.contains("720") -> "720p"
            declaredResolutions.contains("480") -> "480p"
            declaredResolutions.contains("360") -> "360p"
            else -> "Auto"
        }
    }

    internal fun resolveCleanServerResolution(
        url: String,
        declaredResolutions: String,
        format: String
    ): String {
        val urlMatch = URL_RESOLUTION_REGEX.find(url)?.groupValues?.getOrNull(1)
        if (urlMatch != null) {
            val badge = if (urlMatch == "2160") "4K" else "${urlMatch}p"
            return if (format.isNotBlank() && (format == "DASH" || format == "HLS")) {
                "$badge $format"
            } else {
                badge
            }
        }
        return declaredResolutions.ifBlank { format }.ifBlank { "Stream" }
    }

    private fun qualityRank(badge: String): Int = when (badge) {
        "4K" -> 5
        "1080p" -> 4
        "720p" -> 3
        "480p" -> 2
        "360p" -> 1
        else -> 0
    }

    private fun buildClientToken(epochSec: Long = System.currentTimeMillis() / 1000L): String {
        val reversed = epochSec.toString().reversed()
        val digest = MessageDigest.getInstance("MD5").digest(reversed.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(Locale.US, it) }
        return "$epochSec,$hex"
    }

    private fun ensureH5Token(forceRefresh: Boolean = false): String {
        if (httpClientOverrideForTest != null) return h5TokenRef.get()
        if (!forceRefresh && h5TokenRef.get().isNotBlank()) return h5TokenRef.get()
        synchronized(h5TokenLock) {
            if (!forceRefresh && h5TokenRef.get().isNotBlank()) return h5TokenRef.get()
            if (forceRefresh) h5TokenRef.set("")
            val baseUrl = activeBaseUrl()
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/wefeed-h5api-bff/country-code")
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .header("Origin", baseUrl)
                    .header("Referer", "$baseUrl/")
                    .header("x-client-info", CLIENT_INFO)
                    .header("X-Request-Lang", "en")
                    .header("X-Client-Token", buildClientToken())
                    .build()
                activeClient().newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val xUser = resp.header("x-user").orEmpty()
                    val jsonTok = runCatching {
                        JsonParser.parseString(xUser).asJsonObject.get("token")?.asString
                    }.getOrNull().orEmpty()
                    val cookieTok = resp.headers("Set-Cookie").firstNotNullOfOrNull { sc ->
                        Regex("""token=([^;]+)""").find(sc)?.groupValues?.getOrNull(1)
                    }.orEmpty()
                    val resolved = jsonTok.ifBlank { cookieTok }
                    if (resolved.isNotBlank()) h5TokenRef.set(resolved)
                }
            }
            return h5TokenRef.get()
        }
    }

    private fun buildApiRequest(url: String, referer: String? = null, isHtml: Boolean = false): Request {
        val tok = h5TokenRef.get()
        return Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("x-client-info", CLIENT_INFO)
            .header("x-source", "")
            .apply {
                if (isHtml) {
                    header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                } else {
                    header("Accept", "application/json")
                    header("Cookie", if (tok.isNotBlank()) "token=$tok" else "token=")
                    if (tok.isNotBlank()) {
                        header("Authorization", "Bearer $tok")
                    }
                    header("Origin", activeBaseUrl())
                    header("X-Request-Lang", "en")
                }
                if (!referer.isNullOrBlank()) {
                    header("Referer", referer)
                }
            }
            .build()
    }

    /**
     * Extracts streams for a given title, falling back from season-specific subjects to general subjects.
     */
    suspend fun extractStreams(
        imdbId: String?,
        title: String,
        year: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        try {
            Log.i(TAG, "Searching MovieBox Web for '$title' (isTv=$isTv, S${season}E${episode})...")
            val canUseMobileFallback = httpClientOverrideForTest == null || MovieBoxMobileBff.httpClientOverrideForTest != null
            val skipBlockedH5 = httpClientOverrideForTest == null &&
                baseUrlOverrideForTest == null &&
                System.currentTimeMillis() < h5BlockedUntilMs

            val collected = mutableListOf<StreamItem>()
            val seenUrls = mutableSetOf<String>()

            if (!skipBlockedH5) {
                val candidates = searchCandidates(title, isTv, season)
                println("[MovieBoxWebProvider] Found ${candidates.size} matching candidates for '$title': ${candidates.map { "${it.title} (se=${it.season})" }}")

                // Fetch top distinct candidates (e.g. both Original & Hindi dub so 1080p isn't starved by a 480p-only dub)
                for (candidate in candidates.take(3)) {
                    println("[MovieBoxWebProvider] Fetching streams for candidate: ${candidate.title}")
                    val (streams, stopH5) = fetchStreamsForCandidate(candidate, isTv, season, episode)
                    println("[MovieBoxWebProvider] Candidate ${candidate.title} yielded ${streams.size} streams")
                    for (stream in streams) {
                        if (seenUrls.add(stream.url)) {
                            collected.add(stream)
                            onStreamFound(stream)
                        }
                    }
                    if (stopH5) {
                        break
                    }
                    val hasHd = collected.any { qualityRank(it.qualityBadge) >= 4 }
                    val hasHindiAndOriginal = collected.any { it.audioLanguages.contains("hi") } &&
                        collected.any { !it.audioLanguages.contains("hi") }
                    if (hasHd && (hasHindiAndOriginal || candidates.size == 1)) {
                        break
                    }
                }
            }

            if (collected.isEmpty() && canUseMobileFallback) {
                Log.i(TAG, "Falling back to MovieBox Mobile BFF for '$title'...")
                val mobileStreams = MovieBoxMobileBff.extractStreams(
                    title = title,
                    isTv = isTv,
                    season = season,
                    episode = episode,
                    onStreamFound = { stream ->
                        if (seenUrls.add(stream.url)) {
                            collected.add(stream)
                            onStreamFound(stream)
                        }
                    }
                )
                for (stream in mobileStreams) {
                    if (seenUrls.add(stream.url)) {
                        collected.add(stream)
                        onStreamFound(stream)
                    }
                }
            }

            val finalSorted = collected.sortedWith(
                compareByDescending<StreamItem> { qualityRank(it.qualityBadge) }
                    .thenByDescending { it.isDirectFile }
            )
            Log.i(TAG, "MovieBox Web extraction finished: found ${finalSorted.size} streams for '$title'")
            finalSorted
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "Error resolving MovieBox Web streams for '$title': ${e.message}")
            emptyList()
        }
    }

    /**
     * Queries MovieBox Web search and decodes Nuxt 3 data to find matching subjects.
     */
    private suspend fun searchCandidates(
        title: String,
        isTv: Boolean,
        targetSeason: Int
    ): List<MovieBoxCandidate> = withContext(Dispatchers.IO) {
        val cleanQuery = title.trim()
            .replace(Regex("""[:\-–_]"""), " ")
            .replace(Regex("""\s+"""), " ")
        val encodedQuery = URLEncoder.encode(cleanQuery, "UTF-8")
        val allCandidates = if (httpClientOverrideForTest != null) {
            searchCandidatesViaHtml(cleanQuery, "/newWeb/searchResult?keyword=$encodedQuery")
                .ifEmpty { searchCandidatesViaApi(cleanQuery, isTv) }
        } else {
            ensureH5Token()
            searchCandidatesViaApi(cleanQuery, isTv).ifEmpty {
                searchCandidatesViaHtml(cleanQuery, "/web/searchResult?keyword=$encodedQuery")
                    .ifEmpty { searchCandidatesViaHtml(cleanQuery, "/newWeb/searchResult?keyword=$encodedQuery") }
            }
        }

        println("[MovieBoxWebProvider] Total raw candidates extracted: ${allCandidates.size}")

        val distinctCandidates = allCandidates.distinctBy { it.subjectId }
        val scored = mutableListOf<Pair<MovieBoxCandidate, Int>>()
        val cleanNormQuery = cleanQuery.lowercase().replace(Regex("[^a-z0-9]"), "")

        for (candidate in distinctCandidates) {
            val candidateTitle = candidate.title
            if (TitleMatcher.isTrailerOrClip(candidateTitle)) continue

            val isMatch = TitleMatcher.isTitleMatch(cleanQuery, candidateTitle, isTv) ||
                candidateTitle.lowercase().replace(Regex("[^a-z0-9]"), "").contains(cleanNormQuery)

            if (!isMatch) continue

            var score = 10
            if (isTv) {
                if (candidate.subjectType == 2) score += 20
                val sePattern = Regex("""(?i)\bS0*""" + targetSeason + """\b|Season\s*0*""" + targetSeason + """\b""")
                if (sePattern.containsMatchIn(candidateTitle) || candidate.season == targetSeason) {
                    score += 50
                }
                if (candidateTitle.contains("[Hindi]", true)) {
                    score += 15
                }
            } else {
                if (candidate.subjectType == 1) score += 30
                if (candidateTitle.contains("S1", true) || candidateTitle.contains("Season", true)) {
                    score -= 50
                }
            }
            scored.add(candidate to score)
        }

        scored.sortedByDescending { it.second }.map { it.first }
    }

    private fun searchCandidatesViaApi(cleanQuery: String, isTv: Boolean): List<MovieBoxCandidate> {
        val baseUrl = activeBaseUrl()
        val desiredType = if (isTv) 2 else 1
        for (stype in listOf(desiredType, 0).distinct()) {
            val payload = JsonObject().apply {
                addProperty("keyword", cleanQuery)
                addProperty("page", 1)
                addProperty("perPage", 12)
                addProperty("subjectType", stype)
            }.toString()
            val req = buildApiRequest("$baseUrl/wefeed-h5api-bff/subject/search", referer = "$baseUrl/")
                .newBuilder()
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            val items = runCatching {
                activeClient().newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val root = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                    if (root.get("code")?.asInt != 0) return@use emptyList()
                    val arr = root.getAsJsonObject("data")?.getAsJsonArray("items") ?: return@use emptyList()
                    arr.mapNotNull { el ->
                        val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                        if (obj.get("hasResource")?.takeIf { it.isJsonPrimitive }?.asBoolean == false) {
                            return@mapNotNull null
                        }
                        val sid = obj.get("subjectId")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                        val dp = obj.get("detailPath")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                        val title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                        if (sid.isBlank() || dp.isBlank() || title.isBlank()) return@mapNotNull null
                        val se = obj.get("season")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                        val st = obj.get("subjectType")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                        MovieBoxCandidate(
                            subjectId = sid,
                            detailPath = dp,
                            title = title,
                            season = se,
                            subjectType = st
                        )
                    }
                }
            }.getOrDefault(emptyList())
            if (items.isNotEmpty()) return items
        }
        return emptyList()
    }

    private fun searchCandidatesViaHtml(cleanQuery: String, pathAndQuery: String): List<MovieBoxCandidate> {
        val searchUrl = "${activeBaseUrl()}$pathAndQuery"
        val html = try {
            activeClient().newCall(buildApiRequest(searchUrl, isHtml = true)).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                resp.body?.string().orEmpty()
            }
        } catch (e: Exception) {
            Log.w(TAG, "MovieBox Web search HTTP error: ${e.message}")
            return emptyList()
        }

        val data = extractNuxtDataArray(html) ?: return emptyList()
        val allCandidates = mutableListOf<MovieBoxCandidate>()
        for (i in 0 until data.size()) {
            val elem = data.get(i)
            if (!elem.isJsonObject) continue
            val item = elem.asJsonObject

            if (item.has("subjectId") && item.has("detailPath")) {
                val sidVal = readNuxtString(data, item, "subjectId")
                val pathVal = readNuxtString(data, item, "detailPath")
                if (sidVal.isBlank() || pathVal.isBlank()) continue

                allCandidates.add(
                    MovieBoxCandidate(
                        subjectId = sidVal,
                        detailPath = pathVal,
                        title = readNuxtString(data, item, "title"),
                        season = readNuxtInt(data, item, "season"),
                        subjectType = readNuxtInt(data, item, "subjectType"),
                        fallbackSubjectId = readNuxtString(data, item, "fallbackSubjectId"),
                        fallbackDetailPath = readNuxtString(data, item, "fallbackDetailPath")
                    )
                )
            }
        }
        return allCandidates
    }

    internal fun extractNuxtDataArray(html: String): JsonArray? {
        val idMarker = """id="__NUXT_DATA__""""
        val idIdx = html.indexOf(idMarker)
        if (idIdx == -1) return null
        val tagCloseIdx = html.indexOf('>', idIdx)
        if (tagCloseIdx == -1) return null
        val scriptEndIdx = html.indexOf("</script>", tagCloseIdx)
        if (scriptEndIdx == -1) return null
        val jsonStr = html.substring(tagCloseIdx + 1, scriptEndIdx).trim()
        if (jsonStr.isBlank()) return null
        return runCatching { JsonParser.parseString(jsonStr).asJsonArray }.getOrNull()
    }

    private fun readNuxtString(data: JsonArray, item: JsonObject, key: String): String {
        val prop = item.get(key) ?: return ""
        if (!prop.isJsonPrimitive) return ""
        val prim = prop.asJsonPrimitive
        return when {
            prim.isString -> prim.asString
            prim.isNumber -> {
                val idx = prim.asInt
                if (idx in 0 until data.size() && data.get(idx).isJsonPrimitive) {
                    data.get(idx).asString
                } else ""
            }
            else -> ""
        }
    }

    private fun readNuxtInt(data: JsonArray, item: JsonObject, key: String): Int {
        val prop = item.get(key) ?: return 0
        if (!prop.isJsonPrimitive) return 0
        val prim = prop.asJsonPrimitive
        if (!prim.isNumber) return 0
        val idx = prim.asInt
        if (idx !in 0 until data.size()) return 0
        val target = data.get(idx)
        return if (target.isJsonPrimitive && target.asJsonPrimitive.isNumber) {
            target.asInt
        } else {
            0
        }
    }

    private fun getOrCreatePlayV2Session(
        forceRefresh: Boolean = false,
        referer: String = "${activeBaseUrl()}/"
    ): MovieBoxPlayV2Crypto.DerivedSession? {
        val cached = playV2SessionRef.get()
        if (!forceRefresh && cached != null && !cached.isExpired()) {
            return cached
        }
        synchronized(sessionLock) {
            val rechecked = playV2SessionRef.get()
            if (!forceRefresh && rechecked != null && !rechecked.isExpired()) {
                return rechecked
            }
            if (forceRefresh) {
                playV2SessionRef.set(null)
            }
            return try {
                val clientKp = MovieBoxPlayV2Crypto.generateClientKeyPair()
                val reqJson = JsonObject().apply {
                    addProperty("v", 1)
                    addProperty("client_public_key", clientKp.publicKeyBase64Url)
                }
                val sessionReq = Request.Builder()
                    .url("${activeBaseUrl()}/wefeed-h5api-bff/play/crypto/session")
                    .post(reqJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .header("User-Agent", USER_AGENT)
                    .header("x-client-info", CLIENT_INFO)
                    .header("x-source", "")
                    .header("Accept", "application/json")
                    .header("Cookie", "token=")
                    .header("Origin", activeBaseUrl())
                    .header("X-Request-Lang", "en")
                    .header("Referer", referer.ifBlank { "${activeBaseUrl()}/" })
                    .build()

                activeClient().newCall(sessionReq).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Log.w(TAG, "MovieBox play/crypto/session failed: HTTP ${resp.code}")
                        return null
                    }
                    val body = resp.body?.string().orEmpty()
                    val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
                        ?: return null
                    val cryptoObj = root.getAsJsonObject("crypto") ?: return null
                    if (cryptoObj.get("status")?.takeIf { it.isJsonPrimitive }?.asString != "ok") {
                        return null
                    }
                    val derived = MovieBoxPlayV2Crypto.deriveSession(clientKp, cryptoObj)
                    playV2SessionRef.set(derived)
                    derived
                }
            } catch (e: Exception) {
                Log.w(TAG, "MovieBox crypto session error: ${e.message}")
                null
            }
        }
    }

    private fun parsePlayDataObject(dataObj: JsonObject, subjectId: String): PlayResponse {
        if (dataObj.get("limited")?.takeIf { it.isJsonPrimitive }?.asBoolean == true) {
            Log.w(TAG, "MovieBox playback temporarily limited for subject=$subjectId")
            return PlayResponse.RateLimited
        }
        if (dataObj.get("hasResource")?.takeIf { it.isJsonPrimitive }?.asBoolean == false) {
            return PlayResponse.Empty
        }
        val wrapper = JsonObject().apply { add("data", dataObj) }
        return PlayResponse.Success(wrapper)
    }

    private fun executePlayV2Call(
        subjectId: String,
        detailPath: String,
        referer: String,
        season: Int?,
        episode: Int?,
        forceRefreshSession: Boolean = false
    ): Pair<PlayResponse, Boolean> {
        val session = getOrCreatePlayV2Session(forceRefresh = forceRefreshSession, referer = referer)
            ?: return PlayResponse.Empty to false

        val params = linkedMapOf(
            "subjectId" to subjectId,
            "detailPath" to detailPath,
            "streamSignType" to "1"
        )
        if (season != null && episode != null) {
            params["se"] = season.toString()
            params["ep"] = episode.toString()
        }

        val query = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val url = "${activeBaseUrl()}/wefeed-h5api-bff/subject/play/v2?$query"
        val requestId = MovieBoxPlayV2Crypto.generateRequestId()
        val signHeaders = MovieBoxPlayV2Crypto.buildSignHeaders(
            session = session,
            queryParams = params,
            requestId = requestId,
            pageUrl = referer.ifBlank { activeBaseUrl() }
        )

        val reqBuilder = buildApiRequest(url, referer = referer).newBuilder()
        signHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }

        return try {
            activeClient().newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 429) {
                    Log.w(TAG, "MovieBox play/v2 API rate-limited (HTTP 429)")
                    return PlayResponse.RateLimited to false
                }
                if (resp.code == 403) {
                    Log.w(TAG, "MovieBox H5 play/v2 returned HTTP 403 Forbidden; switching to Mobile BFF")
                    h5BlockedUntilMs = System.currentTimeMillis() + H5_FORBIDDEN_COOLDOWN_MS
                    return PlayResponse.Forbidden to false
                }
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return PlayResponse.Empty to false
                val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
                    ?: return PlayResponse.Empty to false

                val apiCode = root.get("code")?.takeIf { it.isJsonPrimitive }?.asInt ?: resp.code
                val reason = root.get("reason")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val message = root.get("message")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (!resp.isSuccessful || apiCode != 0) {
                    val retryToken = reason.ifBlank { message }
                    val shouldRetrySession = !forceRefreshSession && (
                        retryToken.contains("KEY", true) ||
                            retryToken.contains("EXPIRED", true) ||
                            retryToken.contains("SIGNATURE", true) ||
                            retryToken.contains("IP_MISMATCH", true) ||
                            retryToken.contains("TIMESTAMP", true)
                        )
                    return PlayResponse.Empty to shouldRetrySession
                }

                val dataObj = root.getAsJsonObject("data") ?: return PlayResponse.Empty to false
                val ciphertext = dataObj.get("ciphertext")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val iv = dataObj.get("iv")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

                val resolvedData = if (ciphertext.isNotBlank() && iv.isNotBlank()) {
                    val decryptedStr = MovieBoxPlayV2Crypto.decryptPayload(session, requestId, iv, ciphertext)
                    runCatching { JsonParser.parseString(decryptedStr).asJsonObject }.getOrNull()
                        ?: return PlayResponse.Empty to false
                } else {
                    dataObj
                }
                parsePlayDataObject(resolvedData, subjectId) to false
            }
        } catch (e: Exception) {
            Log.w(TAG, "MovieBox play/v2 request error: ${e.message}")
            PlayResponse.Empty to false
        }
    }

    private fun executePlayCall(
        subjectId: String,
        detailPath: String,
        referer: String,
        season: Int?,
        episode: Int?
    ): PlayResponse {
        val (v2Res, retryWithFreshSession) = executePlayV2Call(
            subjectId = subjectId,
            detailPath = detailPath,
            referer = referer,
            season = season,
            episode = episode,
            forceRefreshSession = false
        )
        if (retryWithFreshSession) {
            val (retried, _) = executePlayV2Call(
                subjectId = subjectId,
                detailPath = detailPath,
                referer = referer,
                season = season,
                episode = episode,
                forceRefreshSession = true
            )
            return retried
        }
        if (v2Res !is PlayResponse.Empty) {
            return v2Res
        }

        val url = if (season != null && episode != null) {
            "${activeBaseUrl()}/wefeed-h5api-bff/subject/play?subjectId=$subjectId&detailPath=$detailPath&se=$season&ep=$episode"
        } else {
            "${activeBaseUrl()}/wefeed-h5api-bff/subject/play?subjectId=$subjectId&detailPath=$detailPath"
        }
        return try {
            activeClient().newCall(buildApiRequest(url, referer = referer)).execute().use { resp ->
                if (resp.code == 429) {
                    Log.w(TAG, "MovieBox play API rate-limited (HTTP 429)")
                    return PlayResponse.RateLimited
                }
                if (resp.code == 403) {
                    Log.w(TAG, "MovieBox H5 play API returned HTTP 403 Forbidden")
                    h5BlockedUntilMs = System.currentTimeMillis() + H5_FORBIDDEN_COOLDOWN_MS
                    return PlayResponse.Forbidden
                }
                if (resp.code == 406 || !resp.isSuccessful) {
                    return PlayResponse.Empty
                }
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return PlayResponse.Empty
                val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
                    ?: return PlayResponse.Empty
                if (root.get("code")?.asInt != 0) return PlayResponse.Empty
                val dataObj = root.getAsJsonObject("data") ?: return PlayResponse.Empty
                parsePlayDataObject(dataObj, subjectId)
            }
        } catch (e: Exception) {
            Log.w(TAG, "MovieBox play API request error: ${e.message}")
            PlayResponse.Empty
        }
    }

    private fun hasAnyPlayableSources(root: JsonObject): Boolean {
        val dataObj = root.getAsJsonObject("data") ?: return false
        val count = (dataObj.getAsJsonArray("streams")?.size() ?: 0) +
            (dataObj.getAsJsonArray("hls")?.size() ?: 0) +
            (dataObj.getAsJsonArray("dash")?.size() ?: 0)
        return count > 0
    }

    /**
     * Calls MovieBox Web's play API for the candidate to extract playable streams and subtitles.
     */
    private suspend fun fetchStreamsForCandidate(
        candidate: MovieBoxCandidate,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): Pair<List<StreamItem>, Boolean> = withContext(Dispatchers.IO) {
        val targetSeason = if (season > 0) season else (if (candidate.season > 0) candidate.season else 1)
        val targetEpisode = if (episode > 0) episode else 1

        var activeSubjectId = candidate.subjectId
        var activeDetailPath = candidate.detailPath
        val baseUrl = activeBaseUrl()
        val referer = buildWatchReferer(baseUrl, activeSubjectId, activeDetailPath, isTv, targetSeason, targetEpisode)

        val language = if (candidate.title.contains("[Hindi]", true) || candidate.title.contains("Hindi", true)) {
            "Hindi"
        } else {
            "Original Audio"
        }

        val dlSe = if (isTv) targetSeason else 0
        val dlEp = if (isTv) targetEpisode else 0
        val downloadStreamsDeferred = async {
            fetchDownloadStreams(
                candidate = candidate,
                subjectId = activeSubjectId,
                detailPath = activeDetailPath,
                referer = referer,
                se = dlSe,
                ep = dlEp,
                language = language
            )
        }

        var result = executePlayCall(
            subjectId = activeSubjectId,
            detailPath = activeDetailPath,
            referer = referer,
            season = if (isTv) targetSeason else null,
            episode = if (isTv) targetEpisode else null
        )

        val primaryDownloads = downloadStreamsDeferred.await()
        if (primaryDownloads.isNotEmpty()) {
            h5BlockedUntilMs = 0L
        }

        if (result is PlayResponse.RateLimited || result is PlayResponse.Forbidden) {
            if (primaryDownloads.isNotEmpty()) {
                return@withContext primaryDownloads to false
            }
            return@withContext emptyList<StreamItem>() to true
        }

        // Fallback 1: Try fallbackSubjectId / fallbackDetailPath when present and primary returned empty
        val primaryEmpty = result !is PlayResponse.Success || !hasAnyPlayableSources(result.root)
        var extraDownloads = primaryDownloads
        if (primaryEmpty && candidate.fallbackSubjectId.isNotBlank() && candidate.fallbackDetailPath.isNotBlank()) {
            activeSubjectId = candidate.fallbackSubjectId
            activeDetailPath = candidate.fallbackDetailPath
            val fallbackReferer = buildWatchReferer(baseUrl, activeSubjectId, activeDetailPath, isTv, targetSeason, targetEpisode)
            val fbDlDeferred = async {
                fetchDownloadStreams(
                    candidate = candidate,
                    subjectId = activeSubjectId,
                    detailPath = activeDetailPath,
                    referer = fallbackReferer,
                    se = dlSe,
                    ep = dlEp,
                    language = language
                )
            }
            val fbRes = executePlayCall(
                subjectId = activeSubjectId,
                detailPath = activeDetailPath,
                referer = fallbackReferer,
                season = if (isTv) targetSeason else null,
                episode = if (isTv) targetEpisode else null
            )
            extraDownloads = (primaryDownloads + fbDlDeferred.await()).distinctBy { it.url }
            if (fbRes is PlayResponse.RateLimited) {
                if (extraDownloads.isNotEmpty()) {
                    return@withContext extraDownloads to false
                }
                return@withContext emptyList<StreamItem>() to true
            }
            if (fbRes is PlayResponse.Success && hasAnyPlayableSources(fbRes.root)) {
                result = fbRes
            }
        }

        // Fallback 2: If TV with se/ep returned no content, retry without se/ep
        val stillEmpty = result !is PlayResponse.Success || !hasAnyPlayableSources(result.root)
        if (stillEmpty && isTv) {
            val noEpRes = executePlayCall(
                subjectId = candidate.subjectId,
                detailPath = candidate.detailPath,
                referer = referer,
                season = null,
                episode = null
            )
            if (noEpRes is PlayResponse.RateLimited) {
                if (extraDownloads.isNotEmpty()) {
                    return@withContext extraDownloads to false
                }
                return@withContext emptyList<StreamItem>() to true
            }
            if (noEpRes is PlayResponse.Success && hasAnyPlayableSources(noEpRes.root)) {
                activeSubjectId = candidate.subjectId
                activeDetailPath = candidate.detailPath
                result = noEpRes
            }
        }

        val dataObj = (result as? PlayResponse.Success)?.root?.getAsJsonObject("data")
        val allSources = mutableListOf<JsonObject>()
        dataObj?.getAsJsonArray("streams")?.forEach { if (it.isJsonObject) allSources.add(it.asJsonObject) }
        dataObj?.getAsJsonArray("hls")?.forEach { if (it.isJsonObject) allSources.add(it.asJsonObject) }
        dataObj?.getAsJsonArray("dash")?.forEach { if (it.isJsonObject) allSources.add(it.asJsonObject) }

        val validSources = allSources.filter { source ->
            val vipLocked = source.get("vipLocked")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            val rawUrl = source.get("url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val dur = source.get("duration")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
            !vipLocked && rawUrl.isNotBlank() && !MovieBoxMobileBff.isPreviewOrTrapClip(rawUrl, dur)
        }
        if (validSources.isEmpty() && extraDownloads.isEmpty()) {
            return@withContext emptyList<StreamItem>() to false
        }

        val resultStreams = supervisorScope {
            validSources.map { source ->
                async {
                    val rawUrl = source.get("url").asString
                    val format = source.get("format")?.takeIf { it.isJsonPrimitive }?.asString?.uppercase().orEmpty()
                    val resolutions = source.get("resolutions")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                    val streamId = source.get("id")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

                    val qualityBadge = resolveActualQualityBadge(rawUrl, resolutions)
                    val resolutionOrFormat = resolveCleanServerResolution(rawUrl, resolutions, format)
                    val serverName = "$language $resolutionOrFormat".trim()

                    val (mediaType, mimeType) = when {
                        format == "HLS" || rawUrl.contains(".m3u8", true) ->
                            StreamMediaType.HLS to "application/vnd.apple.mpegurl"
                        format == "DASH" || rawUrl.contains(".mpd", true) ->
                            StreamMediaType.DASH to "application/dash+xml"
                        else ->
                            StreamMediaType.PROGRESSIVE to "video/mp4"
                    }

                    val captions = if (streamId.isNotBlank() && format.isNotBlank()) {
                        fetchCaptions(activeSubjectId, activeDetailPath, streamId, format)
                    } else {
                        emptyList()
                    }

                    val streamHeaders = linkedMapOf(
                        "User-Agent" to USER_AGENT,
                        "Referer" to "${activeBaseUrl()}/",
                        "Origin" to activeBaseUrl()
                    )
                    val signHeaderKey = source.get("signHeaderKey")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                    val signCookie = source.get("signCookie")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                    val resolvedCookie = if (signHeaderKey.isNotBlank() && signCookie.isNotBlank() &&
                        HEADER_TOKEN_REGEX.matches(signHeaderKey)
                    ) {
                        streamHeaders[signHeaderKey] = signCookie
                        null
                    } else if (signCookie.isNotBlank()) {
                        streamHeaders["Cookie"] = signCookie
                        signCookie
                    } else {
                        null
                    }

                    StreamItem(
                        url = rawUrl,
                        headers = streamHeaders,
                        cookie = resolvedCookie,
                        mediaType = mediaType,
                        mimeType = mimeType,
                        title = candidate.title,
                        subtitles = captions,
                        providerId = "moviebox_web",
                        providerName = "MovieBox Web",
                        serverName = serverName,
                        qualityBadge = qualityBadge,
                        audioInfo = language,
                        audioLanguages = if (language.contains("Hindi", true)) listOf("hi") else listOf("en"),
                        isMultiAudio = false,
                        isDirectFile = mediaType == StreamMediaType.PROGRESSIVE
                    )
                }
            }.awaitAll()
        }

        val combined = (extraDownloads + resultStreams)
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<StreamItem> { qualityRank(it.qualityBadge) }
                    .thenByDescending { it.isDirectFile }
            )
        combined to false
    }

    private fun fetchDownloadStreams(
        candidate: MovieBoxCandidate,
        subjectId: String,
        detailPath: String,
        referer: String,
        se: Int,
        ep: Int,
        language: String
    ): List<StreamItem> {
        val baseUrl = activeBaseUrl()
        val encodedPath = URLEncoder.encode(detailPath, "UTF-8")
        val dlUrl = "$baseUrl/wefeed-h5api-bff/subject/download?subjectId=$subjectId&detailPath=$encodedPath&se=$se&ep=$ep"
        return runCatching {
            activeClient().newCall(buildApiRequest(dlUrl, referer = referer)).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@use emptyList()
                val root = JsonParser.parseString(body).asJsonObject
                if (root.get("code")?.asInt != 0) return@use emptyList()
                val dataObj = root.getAsJsonObject("data") ?: return@use emptyList()

                val captions = mutableListOf<SubtitleItem>()
                dataObj.getAsJsonArray("captions")?.forEach { elem ->
                    val capObj = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                    val capUrl = capObj.get("url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
                    if (!capUrl.startsWith("http", true)) return@forEach
                    val lan = capObj.get("lan")?.takeIf { it.isJsonPrimitive }?.asString ?: "und"
                    val lanName = capObj.get("lanName")?.takeIf { it.isJsonPrimitive }?.asString ?: lan
                    val mime = if (capUrl.contains(".vtt", true)) "text/vtt" else "application/x-subrip"
                    captions.add(
                        SubtitleItem(
                            url = capUrl,
                            language = lan,
                            label = lanName,
                            mimeType = mime,
                            source = SubtitleSource.SERVER
                        )
                    )
                }

                val downloads = dataObj.getAsJsonArray("downloads") ?: return@use emptyList()
                val out = mutableListOf<StreamItem>()
                for (elem in downloads) {
                    val dlObj = elem.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val vipLocked = dlObj.get("vipLocked")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
                    val rawUrl = dlObj.get("url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
                    val dur = dlObj.get("duration")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                    if (vipLocked || !rawUrl.startsWith("http", true) || MovieBoxMobileBff.isPreviewOrTrapClip(rawUrl, dur)) {
                        continue
                    }

                    val resNum = dlObj.get("resolution")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                    val declared = if (resNum > 0) "${resNum}p" else ""
                    val qualityBadge = resolveActualQualityBadge(rawUrl, declared)
                    val format = dlObj.get("format")?.takeIf { it.isJsonPrimitive }?.asString?.uppercase().orEmpty()
                    val (mediaType, mimeType) = when {
                        format == "HLS" || rawUrl.contains(".m3u8", true) ->
                            StreamMediaType.HLS to "application/vnd.apple.mpegurl"
                        format == "DASH" || rawUrl.contains(".mpd", true) ->
                            StreamMediaType.DASH to "application/dash+xml"
                        else ->
                            StreamMediaType.PROGRESSIVE to "video/mp4"
                    }

                    out.add(
                        StreamItem(
                            url = rawUrl,
                            headers = linkedMapOf(
                                "User-Agent" to USER_AGENT,
                                "Referer" to "$baseUrl/",
                                "Origin" to baseUrl
                            ),
                            mediaType = mediaType,
                            mimeType = mimeType,
                            title = candidate.title,
                            subtitles = captions,
                            providerId = "moviebox_web",
                            providerName = "MovieBox Web",
                            serverName = "$language $qualityBadge".trim(),
                            qualityBadge = qualityBadge,
                            audioInfo = language,
                            audioLanguages = if (language.contains("Hindi", true)) listOf("hi") else listOf("en"),
                            isMultiAudio = false,
                            isDirectFile = mediaType == StreamMediaType.PROGRESSIVE
                        )
                    )
                }
                out.sortedByDescending { qualityRank(it.qualityBadge) }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Fetches subtitles from MovieBox Web caption endpoint.
     */
    private suspend fun fetchCaptions(
        subjectId: String,
        detailPath: String,
        streamId: String,
        format: String
    ): List<SubtitleItem> = withContext(Dispatchers.IO) {
        try {
            val baseUrl = activeBaseUrl()
            val captionUrl = "$baseUrl/wefeed-h5api-bff/subject/caption?format=$format&id=$streamId&subjectId=$subjectId&detailPath=$detailPath"
            val req = buildApiRequest(captionUrl, referer = "$baseUrl/movies/$detailPath")

            activeClient().newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@withContext emptyList()

                val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
                    ?: return@withContext emptyList()
                val dataObj = root.getAsJsonObject("data") ?: return@withContext emptyList()
                val captionsArray = dataObj.getAsJsonArray("captions") ?: return@withContext emptyList()

                val subs = mutableListOf<SubtitleItem>()
                for (elem in captionsArray) {
                    if (!elem.isJsonObject) continue
                    val capObj = elem.asJsonObject
                    val capUrl = capObj.get("url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                    if (capUrl.isBlank()) continue

                    val lan = capObj.get("lan")?.takeIf { it.isJsonPrimitive }?.asString ?: "und"
                    val lanName = capObj.get("lanName")?.takeIf { it.isJsonPrimitive }?.asString ?: lan
                    val mime = if (capUrl.contains(".vtt", true)) "text/vtt" else "application/x-subrip"

                    subs.add(
                        SubtitleItem(
                            url = capUrl,
                            language = lan,
                            label = lanName,
                            mimeType = mime,
                            source = SubtitleSource.SERVER
                        )
                    )
                }
                subs
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
