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
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Signed MovieBox Mobile BFF client (`/wefeed-mobile-bff/...`) used when the H5 web gateway
 * rejects playback/detail requests (e.g., regional HTTP 403 blocks on `officialmoviebox.com`).
 *
 * Authenticates via standard guest `visitor-login` and queries official mobile search,
 * full-length direct resource mirrors (`resource/v2`), adaptive streams (`play-info/v2`),
 * and external captions (`get-ext-captions`).
 */
internal object MovieBoxMobileBff {

    private const val TAG = "MovieBoxMobileBff"
    private const val GATEWAY_SECRET_B64 = "76iRl07s0xSN9jqmEWAt79EBJZulIQIsV64FZr2O"
    private const val STOCK_CERT_SHA256 = "03d4b741632d136bc23e2de4c6adcdb7712f1980b619c183221801730bbd0410"
    private const val PACKAGE_NAME = "com.community.oneroom"
    private const val VERSION_NAME = "4.0.03.0930.03"
    private const val VERSION_CODE = 50020132
    private const val APP_ID = "4U01pxRu278GqCZKY9"
    private const val MOBILE_UA =
        "com.community.oneroom/50020132 (Linux; U; Android 13; en_US; 23078RKD5C; Build/TQ2A.230405.003; Cronet/135.0.7012.3)"
    private const val PLAYER_UA = "ExoPlayerLib/2.18.7"
    private const val STD_B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private val HOST_POOL = listOf(
        "https://apig.inmoviebox.com",
        "https://api6.aoneroom.com",
        "https://api.inmoviebox.com"
    )
    private val HEADER_TOKEN_REGEX = Regex("""^[!#$%&'*+\-.^_`|~0-9A-Za-z]+$""")

    private val httpClient by lazy {
        NetworkClient.buildBaseClient()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val activeHostIdx = AtomicInteger(0)
    private val authTokenRef = AtomicReference<String?>(null)
    private val authLock = Any()

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var hostOverrideForTest: String? = null

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        hostOverrideForTest = null
        authTokenRef.set(null)
        activeHostIdx.set(0)
    }

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: httpClient

    private fun activeHosts(): List<String> =
        hostOverrideForTest?.takeIf { it.isNotBlank() }?.let { listOf(it.trimEnd('/')) } ?: HOST_POOL

    internal data class MobileCandidate(
        val subjectId: String,
        val title: String,
        val subjectType: Int,
        val season: Int,
        val durationSeconds: Int
    )

    internal fun isPreviewOrTrapClip(
        url: String,
        durationSeconds: Int,
        expectedDurationSeconds: Int = 0
    ): Boolean {
        val lowerUrl = url.lowercase()
        if (lowerUrl.contains("/preview/")) return true
        // MovieBox occasionally returns short 20-90s promotional trap clips on legacy v1 routes
        if (durationSeconds in 1..120) {
            if (expectedDurationSeconds <= 0 || expectedDurationSeconds > 300) {
                return true
            }
        }
        return false
    }

    suspend fun extractStreams(
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        try {
            if (!ensureGuestToken()) {
                Log.w(TAG, "MovieBox Mobile BFF guest login failed")
                return@withContext emptyList()
            }
            val candidates = searchCandidates(title, isTv, season)
            if (candidates.isEmpty()) return@withContext emptyList()

            val collected = mutableListOf<StreamItem>()
            val seenUrls = mutableSetOf<String>()

            for (candidate in candidates.take(3)) {
                val streams = fetchStreamsForCandidate(candidate, isTv, season, episode)
                for (stream in streams) {
                    if (seenUrls.add(stream.url)) {
                        collected.add(stream)
                        onStreamFound(stream)
                    }
                }
                if (collected.isNotEmpty()) break
            }
            collected
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "MovieBox Mobile BFF error for '$title': ${e.message}")
            emptyList()
        }
    }

    private fun ensureGuestToken(forceRefresh: Boolean = false): Boolean {
        if (!forceRefresh && !authTokenRef.get().isNullOrBlank()) return true
        synchronized(authLock) {
            if (!forceRefresh && !authTokenRef.get().isNullOrBlank()) return true
            if (forceRefresh) authTokenRef.set(null)
            val (code, root) = executeSignedRequest(
                method = "POST",
                endpoint = "/wefeed-mobile-bff/user-api/visitor-login",
                body = "{}",
                allowAuthRetry = false
            )
            if (code == 200 && root != null && root.get("code")?.asInt == 0) {
                val tok = root.getAsJsonObject("data")
                    ?.get("token")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (tok.isNotBlank()) {
                    authTokenRef.set(tok)
                    return true
                }
            }
            return !authTokenRef.get().isNullOrBlank()
        }
    }

    private suspend fun searchCandidates(
        title: String,
        isTv: Boolean,
        targetSeason: Int
    ): List<MobileCandidate> = withContext(Dispatchers.IO) {
        val cleanQuery = title.trim()
            .replace(Regex("""[:\-–_]"""), " ")
            .replace(Regex("""\s+"""), " ")
        if (cleanQuery.isBlank()) return@withContext emptyList()

        val desiredType = if (isTv) 2 else 1
        val rawSubjects = querySearchSubjects(cleanQuery, desiredType).ifEmpty {
            querySearchSubjects(cleanQuery, 0)
        }
        if (rawSubjects.isEmpty()) return@withContext emptyList()

        val cleanNormQuery = cleanQuery.lowercase().replace(Regex("[^a-z0-9]"), "")
        val scored = mutableListOf<Pair<MobileCandidate, Int>>()

        for (candidate in rawSubjects.distinctBy { it.subjectId }) {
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
                if (candidateTitle.contains("[Hindi]", true)) score += 15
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

    private fun querySearchSubjects(keyword: String, subjectType: Int): List<MobileCandidate> {
        val payload = JsonObject().apply {
            addProperty("keyword", keyword)
            addProperty("page", 1)
            addProperty("perPage", 15)
            addProperty("subjectType", subjectType)
        }.toString()
        val (code, root) = executeSignedRequest(
            method = "POST",
            endpoint = "/wefeed-mobile-bff/subject-api/search/v2",
            body = payload
        )
        if (code != 200 || root == null || root.get("code")?.asInt != 0) return emptyList()
        val results = root.getAsJsonObject("data")?.getAsJsonArray("results") ?: return emptyList()
        val candidates = mutableListOf<MobileCandidate>()
        for (resElem in results) {
            val resObj = resElem.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val subjects = resObj.getAsJsonArray("subjects") ?: continue
            for (subElem in subjects) {
                val sub = subElem.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                if (sub.get("hasResource")?.takeIf { it.isJsonPrimitive }?.asBoolean == false) continue
                val sid = sub.get("subjectId")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val title = sub.get("title")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (sid.isBlank() || title.isBlank()) continue
                val stype = sub.get("subjectType")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                val season = sub.get("season")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                val dur = sub.get("durationSeconds")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                candidates.add(MobileCandidate(sid, title, stype, season, dur))
            }
        }
        return candidates
    }

    private suspend fun fetchStreamsForCandidate(
        candidate: MobileCandidate,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<StreamItem> = supervisorScope {
        val targetSeason = if (isTv) (if (season > 0) season else if (candidate.season > 0) candidate.season else 1) else 0
        val targetEpisode = if (isTv) (if (episode > 0) episode else 1) else 0

        val resParams = linkedMapOf(
            "subjectId" to candidate.subjectId,
            "page" to "1",
            "perPage" to "15",
            "all" to "0",
            "startPosition" to "1",
            "endPosition" to "1",
            "pagerMode" to "2",
            "resolution" to "0"
        )
        if (isTv) {
            resParams["se"] = targetSeason.toString()
            resParams["epFrom"] = targetEpisode.toString()
            resParams["epTo"] = targetEpisode.toString()
        }

        val playParams = linkedMapOf("subjectId" to candidate.subjectId)
        if (isTv) {
            playParams["se"] = targetSeason.toString()
            playParams["ep"] = targetEpisode.toString()
        }

        val resDeferred = async {
            executeSignedRequest("GET", "/wefeed-mobile-bff/subject-api/resource/v2", params = resParams)
        }
        val playDeferred = async {
            executeSignedRequest("GET", "/wefeed-mobile-bff/subject-api/play-info/v2", params = playParams)
        }

        val (_, resRoot) = resDeferred.await()
        val (_, playRoot) = playDeferred.await()

        val language = if (candidate.title.contains("Hindi", ignoreCase = true)) "Hindi" else "Original Audio"
        val audioLangs = if (language == "Hindi") listOf("hi") else listOf("en")

        val listItems = resRoot?.takeIf { it.get("code")?.asInt == 0 }
            ?.getAsJsonObject("data")?.getAsJsonArray("list") ?: JsonArray()

        val inlineCaptions = mutableListOf<SubtitleItem>()
        var firstResourceId = ""
        val streams = mutableListOf<StreamItem>()

        for (elem in listItems) {
            val item = elem.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val rid = item.get("resourceId")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (firstResourceId.isBlank() && rid.isNotBlank() && rid != "0") {
                firstResourceId = rid
            }
            parseCaptionsArray(item.getAsJsonArray("extCaptions"), inlineCaptions)

            val link = item.get("resourceLink")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
            if (!link.startsWith("http", ignoreCase = true)) continue
            val dur = item.get("duration")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
            if (isPreviewOrTrapClip(link, dur, candidate.durationSeconds)) continue

            val resNum = item.get("resolution")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
            val qualityBadge = when {
                resNum >= 2160 -> "4K"
                resNum >= 1080 -> "1080p"
                resNum >= 720 -> "720p"
                resNum >= 480 -> "480p"
                resNum > 0 -> "${resNum}p"
                else -> "Auto"
            }
            val (mediaType, mimeType) = detectMediaFormat(link, format = "")
            streams.add(
                StreamItem(
                    url = link,
                    headers = linkedMapOf("User-Agent" to PLAYER_UA),
                    mediaType = mediaType,
                    mimeType = mimeType,
                    title = candidate.title,
                    subtitles = emptyList(),
                    providerId = "moviebox_web",
                    providerName = "MovieBox Web",
                    serverName = "$language ${if (resNum > 0) "${resNum}p" else "MP4"}".trim(),
                    qualityBadge = qualityBadge,
                    audioInfo = language,
                    audioLanguages = audioLangs,
                    isMultiAudio = false,
                    isDirectFile = mediaType == StreamMediaType.PROGRESSIVE
                )
            )
        }

        val playData = playRoot?.takeIf { it.get("code")?.asInt == 0 }?.getAsJsonObject("data")
        val playSubs = mutableListOf<SubtitleItem>()
        parseCaptionsArray(playData?.getAsJsonArray("subTitleList"), playSubs)

        val playStreams = playData?.getAsJsonArray("streams") ?: JsonArray()
        for (elem in playStreams) {
            val s = elem.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val url = s.get("url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
            if (!url.startsWith("http", ignoreCase = true)) continue
            val dur = s.get("duration")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
            if (isPreviewOrTrapClip(url, dur, candidate.durationSeconds)) continue

            val format = s.get("format")?.takeIf { it.isJsonPrimitive }?.asString?.uppercase().orEmpty()
            val resolutions = s.get("resolutions")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val signCookie = s.get("signCookie")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val signHeaderKey = s.get("signHeaderKey")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

            val qualityBadge = when {
                resolutions.contains("2160") || resolutions.contains("4K", true) -> "4K"
                resolutions.contains("1080") -> "1080p"
                resolutions.contains("720") -> "720p"
                resolutions.contains("480") -> "480p"
                resolutions.contains("360") -> "360p"
                else -> "Auto"
            }
            val (mediaType, mimeType) = detectMediaFormat(url, format)
            val headers = linkedMapOf("User-Agent" to PLAYER_UA)
            val cookieVal = if (signHeaderKey.isNotBlank() && signCookie.isNotBlank() &&
                HEADER_TOKEN_REGEX.matches(signHeaderKey)
            ) {
                headers[signHeaderKey] = signCookie
                null
            } else if (signCookie.isNotBlank()) {
                headers["Cookie"] = signCookie
                signCookie
            } else {
                null
            }

            streams.add(
                StreamItem(
                    url = url,
                    headers = headers,
                    cookie = cookieVal,
                    mediaType = mediaType,
                    mimeType = mimeType,
                    title = candidate.title,
                    subtitles = emptyList(),
                    providerId = "moviebox_web",
                    providerName = "MovieBox Web",
                    serverName = "$language ${resolutions.ifBlank { format }.ifBlank { "Stream" }}".trim(),
                    qualityBadge = qualityBadge,
                    audioInfo = language,
                    audioLanguages = audioLangs,
                    isMultiAudio = false,
                    isDirectFile = mediaType == StreamMediaType.PROGRESSIVE
                )
            )
        }

        if (streams.isEmpty()) return@supervisorScope emptyList()

        val extCaptions = if (firstResourceId.isNotBlank()) {
            fetchExternalCaptions(candidate.subjectId, firstResourceId, targetEpisode)
        } else {
            emptyList()
        }
        val mergedSubs = (inlineCaptions + playSubs + extCaptions).distinctBy { it.url }

        streams.distinctBy { it.url }
            .sortedWith(
                compareByDescending<StreamItem> { qualityRank(it.qualityBadge) }
                    .thenByDescending { it.isDirectFile }
            )
            .map { if (mergedSubs.isNotEmpty()) it.copy(subtitles = mergedSubs) else it }
    }

    private fun fetchExternalCaptions(
        subjectId: String,
        resourceId: String,
        episode: Int
    ): List<SubtitleItem> {
        val (code, root) = executeSignedRequest(
            method = "GET",
            endpoint = "/wefeed-mobile-bff/subject-api/get-ext-captions",
            params = mapOf(
                "subjectId" to subjectId,
                "resourceId" to resourceId,
                "episode" to episode.toString()
            )
        )
        if (code != 200 || root == null || root.get("code")?.asInt != 0) return emptyList()
        val arr = root.getAsJsonObject("data")?.getAsJsonArray("extCaptions") ?: return emptyList()
        val out = mutableListOf<SubtitleItem>()
        parseCaptionsArray(arr, out)
        return out
    }

    private fun parseCaptionsArray(arr: JsonArray?, out: MutableList<SubtitleItem>) {
        if (arr == null) return
        for (elem in arr) {
            val obj = elem.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val url = obj.get("url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
            if (!url.startsWith("http", ignoreCase = true)) continue
            val lan = obj.get("lan")?.takeIf { it.isJsonPrimitive }?.asString ?: "und"
            val lanName = obj.get("lanName")?.takeIf { it.isJsonPrimitive }?.asString ?: lan
            val mime = if (url.contains(".vtt", true)) "text/vtt" else "application/x-subrip"
            out.add(
                SubtitleItem(
                    url = url,
                    language = lan,
                    label = lanName,
                    mimeType = mime,
                    source = SubtitleSource.SERVER
                )
            )
        }
    }

    private fun detectMediaFormat(url: String, format: String): Pair<StreamMediaType, String> = when {
        format == "HLS" || url.contains(".m3u8", ignoreCase = true) ->
            StreamMediaType.HLS to "application/vnd.apple.mpegurl"
        format == "DASH" || url.contains(".mpd", ignoreCase = true) ->
            StreamMediaType.DASH to "application/dash+xml"
        else ->
            StreamMediaType.PROGRESSIVE to "video/mp4"
    }

    private fun qualityRank(badge: String): Int = when (badge) {
        "4K" -> 5
        "1080p" -> 4
        "720p" -> 3
        "480p" -> 2
        "360p" -> 1
        else -> 0
    }

    private fun executeSignedRequest(
        method: String,
        endpoint: String,
        params: Map<String, String> = emptyMap(),
        body: String = "",
        allowAuthRetry: Boolean = true
    ): Pair<Int, JsonObject?> {
        val hosts = activeHosts()
        val startIdx = activeHostIdx.get().coerceIn(0, hosts.lastIndex)
        var lastCode = 0
        var lastJson: JsonObject? = null

        for (offset in hosts.indices) {
            val idx = (startIdx + offset) % hosts.size
            val baseUrl = hosts[idx]
            val host = baseUrl.removePrefix("https://").removePrefix("http://").substringBefore("/")
            val allParams = linkedMapOf("host" to host).apply { putAll(params) }
            val tsMs = System.currentTimeMillis()
            val buildTag = buildClientBuild(tsMs)
            val clientInfo =
                """{"package_name":"$PACKAGE_NAME","version_name":"$VERSION_NAME","version_code":$VERSION_CODE,"os":"android","os_version":"13","install_ch":"ps","device_id":"0123456789abcdef0123456789abcdef","install_store":"ps","gaid":"00000000-0000-0000-0000-000000000000","brand":"Redmi","model":"23078RKD5C","system_language":"en","net":"NETWORK_WIFI","region":"IN","timezone":"Asia/Kolkata","sp_code":"40401","X-Play-Mode":"2","X-Client-Build":"$buildTag"}"""
            val qs = allParams.entries.sortedBy { it.key }.joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
            val url = "$baseUrl$endpoint?$qs"
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", MOBILE_UA)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json;charset=UTF-8")
                .header("X-M-Version", VERSION_NAME)
                .header("Referer", "$baseUrl/")
                .header("X-Sign-Version", "2.0")
                .header("X-Client-Token", buildClientToken(tsMs))
                .header("X-Client-Build", buildTag)
                .header("X-Client-Info", clientInfo)
                .header("X-Client-Status", "0")
                .header("X-Play-Mode", "2")
                .header("appid", APP_ID)
                .header("region", "IN")
                .header("lang", "en")
                .header("os", "android")
                .header("X-Timestamp", tsMs.toString())
                .header("x-tr-signature", buildTrSignature(method, endpoint, allParams, body, tsMs))

            authTokenRef.get()?.takeIf { it.isNotBlank() }?.let { tok ->
                reqBuilder.header("Authorization", "Bearer $tok")
            }

            if (method.equals("POST", ignoreCase = true)) {
                reqBuilder.post(body.toRequestBody("application/json;charset=UTF-8".toMediaType()))
            } else {
                reqBuilder.get()
            }

            try {
                activeClient().newCall(reqBuilder.build()).execute().use { resp ->
                    resp.header("x-user")?.let { raw ->
                        runCatching { JsonParser.parseString(raw).asJsonObject.get("token")?.asString }
                            .getOrNull()?.takeIf { it.isNotBlank() }?.let { authTokenRef.set(it) }
                    }
                    lastCode = resp.code
                    val rawBody = resp.body?.string().orEmpty()
                    lastJson = runCatching { JsonParser.parseString(rawBody).asJsonObject }.getOrNull()

                    if (resp.code == 401 || resp.code == 403 || resp.code == 429 || resp.code >= 500) {
                        activeHostIdx.set((idx + 1) % hosts.size)
                        continue
                    }
                    activeHostIdx.set(idx)
                    return resp.code to lastJson
                }
            } catch (_: Exception) {
                activeHostIdx.set((idx + 1) % hosts.size)
            }
        }

        if ((lastCode == 401 || lastCode == 403) && allowAuthRetry && !endpoint.contains("visitor-login")) {
            if (ensureGuestToken(forceRefresh = true)) {
                return executeSignedRequest(method, endpoint, params, body, allowAuthRetry = false)
            }
        }
        return lastCode to lastJson
    }

    internal fun buildClientToken(tsMs: Long = System.currentTimeMillis()): String {
        val ts = tsMs.toString()
        return "$ts,${md5Hex(ts.reversed().toByteArray(StandardCharsets.UTF_8))}"
    }

    internal fun buildClientBuild(tsMs: Long = System.currentTimeMillis()): String {
        val suffix = (tsMs % 1000L).toString().padStart(3, '0')
        val stamp = "${tsMs / 1000L}${suffix}000456"
        return "$stamp.${md5Hex("${STOCK_CERT_SHA256}oneroom$stamp".toByteArray(StandardCharsets.UTF_8))}"
    }

    internal fun buildTrSignature(
        method: String,
        path: String,
        params: Map<String, String>,
        body: String,
        tsMs: Long
    ): String {
        val resource = if (params.isEmpty()) {
            path
        } else {
            val qs = params.entries.sortedBy { it.key }.joinToString("&") { "${it.key}=${it.value}" }
            "$path?$qs"
        }
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val bodyMd5 = if (bodyBytes.isEmpty()) "" else md5Hex(bodyBytes.copyOfRange(0, minOf(bodyBytes.size, 102_400)))
        val contentLength = if (bodyBytes.isEmpty()) "" else bodyBytes.size.toString()
        val canonical = listOf(
            method.uppercase(),
            "application/json",
            "application/json;charset=UTF-8",
            contentLength,
            tsMs.toString(),
            bodyMd5,
            resource
        ).joinToString("\n")
        val key = b64Decode(GATEWAY_SECRET_B64)
        val mac = Mac.getInstance("HmacMD5").apply { init(SecretKeySpec(key, "HmacMD5")) }
        val sigB64 = b64Encode(mac.doFinal(canonical.toByteArray(StandardCharsets.UTF_8)))
        return "$tsMs|2|$sigB64"
    }

    private fun md5Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun b64Encode(input: ByteArray): String {
        val sb = StringBuilder(((input.size + 2) / 3) * 4)
        var i = 0
        while (i < input.size) {
            val b0 = input[i++].toInt() and 0xFF
            val hasB1 = i < input.size
            val b1 = if (hasB1) input[i++].toInt() and 0xFF else 0
            val hasB2 = i < input.size
            val b2 = if (hasB2) input[i++].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(STD_B64[(triple ushr 18) and 0x3F])
            sb.append(STD_B64[(triple ushr 12) and 0x3F])
            sb.append(if (hasB1) STD_B64[(triple ushr 6) and 0x3F] else '=')
            sb.append(if (hasB2) STD_B64[triple and 0x3F] else '=')
        }
        return sb.toString()
    }

    private fun b64Decode(input: String): ByteArray {
        val clean = input.trim().replace("=", "")
        val out = java.io.ByteArrayOutputStream((clean.length * 3) / 4)
        var acc = 0
        var bits = 0
        for (ch in clean) {
            val v = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in 'a'..'z' -> ch - 'a' + 26
                in '0'..'9' -> ch - '0' + 52
                '+' -> 62
                '/' -> 63
                else -> continue
            }
            acc = (acc shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((acc ushr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}
