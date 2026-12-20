package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Freekz StreamHub Native Provider (`h5-api.aoneroom.com/wefeed-h5api-bff`):
 * High-speed direct MP4 CDN extractor supporting 2160p/1080p/720p/480p across
 * Hollywood, TV series, and Hindi/regional dubs with native VTT/SRT captions.
 */
object FreekzProvider {

    private const val TAG = "FreekzProvider"
    private const val DEFAULT_API_BASE = "https://h5-api.aoneroom.com/wefeed-h5api-bff"
    private const val DEFAULT_HOST = "mzfi.me"
    private const val TOKEN_TTL_MS = 50L * 60L * 1000L

    @Volatile
    private var cachedToken: String = ""
    @Volatile
    private var tokenExpiresAtMs: Long = 0L

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (title: String, year: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        extractionOverrideForTest = null
        cachedToken = ""
        tokenExpiresAtMs = 0L
    }

    private fun apiBase(): String =
        ProviderCloudSupport.getDynamicUrl("freekz_api", DEFAULT_API_BASE).trimEnd('/')

    private fun nativeHost(): String =
        ProviderCloudSupport.getDynamicUrl("freekz_host", DEFAULT_HOST)
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')

    private val client by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    internal fun generateClientToken(epochSeconds: Long = System.currentTimeMillis() / 1000L): String {
        val reversed = epochSeconds.toString().reversed()
        val digest = MessageDigest.getInstance("MD5").digest(reversed.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(Locale.US, it) }
        return "$epochSeconds,$hex"
    }

    internal data class SubjectCandidate(
        val subjectId: String,
        val title: String,
        val detailPath: String,
        val subjectType: Int,
        val releaseDate: String,
        val corner: String,
        val hasResource: Boolean
    )

    internal fun parseSearchResponse(rawJson: String): List<SubjectCandidate> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val items = root.getAsJsonObject("data")?.getAsJsonArray("items") ?: return emptyList()
        val out = ArrayList<SubjectCandidate>(items.size())
        for (el in items) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val id = obj.get("subjectId")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val title = obj.get("title")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (id.isBlank() || title.isBlank()) continue
            out.add(
                SubjectCandidate(
                    subjectId = id,
                    title = title,
                    detailPath = obj.get("detailPath")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty(),
                    subjectType = obj.get("subjectType")?.takeIf { !it.isJsonNull }?.asInt ?: 0,
                    releaseDate = obj.get("releaseDate")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty(),
                    corner = obj.get("corner")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty(),
                    hasResource = obj.get("hasResource")?.takeIf { !it.isJsonNull }?.asBoolean ?: true
                )
            )
        }
        return out
    }

    internal fun selectBestCandidates(
        items: List<SubjectCandidate>,
        targetTitle: String,
        targetYear: String,
        isTv: Boolean,
        season: Int
    ): List<SubjectCandidate> {
        if (items.isEmpty() || targetTitle.isBlank()) return emptyList()
        val cleanTarget = cleanWords(targetTitle)
        val targetWords = cleanTarget.split(' ').filter { it.length > 1 }
        val targetSeq = extractSequelToken(cleanTarget)
        val metaYear = targetYear.trim().take(4).toIntOrNull() ?: 0

        val originals = mutableListOf<Pair<SubjectCandidate, Int>>()
        val dubs = mutableListOf<Pair<SubjectCandidate, Int>>()

        for (item in items) {
            if (item.subjectType == 6) continue
            val stripped = cleanWords(stripTags(item.title))
            val candClean = stripped.ifBlank { cleanWords(item.title) }
            val candSeq = extractSequelToken(stripped)
            if (targetSeq != null && candSeq != null && targetSeq != candSeq) continue
            if (targetSeq != null && candSeq == null && targetSeq != "1") continue
            if (targetSeq == null && candSeq != null && candSeq != "1") continue

            var score = 0
            if (isTv) {
                score += when (item.subjectType) {
                    2 -> 400
                    1 -> -500
                    else -> 0
                }
                val sNum = season.coerceAtLeast(1)
                val rangeMatch = Regex("""\bs0*(\d+)\s*-\s*s?0*(\d+)\b""", RegexOption.IGNORE_CASE).find(item.title)
                    ?: Regex("""\bseason\s*0*(\d+)\s*(?:-|to)\s*0*(\d+)\b""", RegexOption.IGNORE_CASE).find(item.title)
                val sRegex = Regex("""\b(?:s0*$sNum|season\s*0*$sNum)\b""", RegexOption.IGNORE_CASE)
                score += when {
                    rangeMatch != null -> {
                        val rs = rangeMatch.groupValues[1].toIntOrNull() ?: 0
                        val re = rangeMatch.groupValues[2].toIntOrNull() ?: 0
                        if (sNum in rs..re) 320 else -500
                    }
                    sRegex.containsMatchIn(item.title) -> 350
                    Regex("""\bs\d+\b""", RegexOption.IGNORE_CASE).containsMatchIn(item.title) -> -400
                    else -> 0
                }
            } else {
                score += when (item.subjectType) {
                    1 -> 400
                    2 -> -500
                    else -> 0
                }
                val itemYear = item.releaseDate.take(4).toIntOrNull()
                if (metaYear > 0 && itemYear != null) {
                    score += if (abs(itemYear - metaYear) <= 1) 250 else -650
                }
            }

            if (candClean == cleanTarget) {
                score += 650
            } else if (candClean.startsWith(cleanTarget)) {
                score += 320
            } else {
                val matched = targetWords.count { w -> Regex("""\b${Regex.escape(w)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(candClean) }
                if (targetWords.isNotEmpty() && matched.toDouble() / targetWords.size >= 0.6) {
                    score += matched * 60
                    val candCount = candClean.split(' ').count { it.isNotBlank() }
                    if (candCount > targetWords.size + 1) {
                        score -= ((candCount - targetWords.size) * 60).coerceAtMost(320)
                    }
                } else {
                    continue
                }
            }

            if (item.hasResource) score += 100
            if (score <= 0) continue

            val dubText = "${item.title} ${item.corner}"
            if (DUB_HINT_REGEX.containsMatchIn(dubText)) {
                dubs.add(item to score)
            } else {
                originals.add(item to score)
            }
        }

        originals.sortByDescending { it.second }
        dubs.sortByDescending { it.second }

        val out = ArrayList<SubjectCandidate>(2)
        originals.firstOrNull()?.let { out.add(it.first) }
        dubs.firstOrNull()?.let { (dubItem, _) ->
            val dubClean = cleanWords(stripTags(dubItem.title))
            if (out.isEmpty() || dubClean == cleanTarget || dubClean.startsWith(cleanTarget)) {
                if (out.none { it.subjectId == dubItem.subjectId }) out.add(dubItem)
            }
        }
        return out
    }

    suspend fun extractStreams(
        title: String,
        year: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext emptyList()
        extractionOverrideForTest?.let { override ->
            val mocked = override(title, year, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        val token = fetchSessionToken()
        val items = searchSubjects(title, token)
        val selected = selectBestCandidates(items, title, year, isTv, season)
        if (selected.isEmpty()) return@withContext emptyList()

        val allStreams = coroutineScope {
            selected.map { cand ->
                async {
                    fetchCandidateStreams(cand, token, title, year, isTv, season, episode)
                }
            }.awaitAll().flatten()
        }.distinctBy { it.url }

        allStreams.forEach(onStreamFound)
        allStreams
    }

    private fun fetchSessionToken(): String {
        val now = System.currentTimeMillis()
        if (cachedToken.isNotBlank() && tokenExpiresAtMs > now + 60_000L) {
            return cachedToken
        }
        val host = nativeHost()
        return runCatching {
            val req = Request.Builder()
                .url("${apiBase()}/home?host=$host")
                .header("Accept", "application/json, text/plain, */*")
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Referer", "https://$host/")
                .header("Origin", "https://$host")
                .header("X-Client-Info", """{"timezone":"Asia/Manila"}""")
                .header("X-Request-Lang", "en")
                .header("X-Client-Token", generateClientToken())
                .header("X-No-High-Risk-Restrict", "0")
                .header("X-Vip-Restrict", "0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                val xUser = resp.header("x-user").orEmpty()
                if (xUser.isBlank()) return@use ""
                val parsed = JSONObject(xUser).optString("token")
                if (parsed.isNotBlank()) {
                    cachedToken = parsed
                    tokenExpiresAtMs = now + TOKEN_TTL_MS
                }
                parsed
            }
        }.getOrDefault("")
    }

    private fun searchSubjects(query: String, token: String): List<SubjectCandidate> {
        val host = nativeHost()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val body = JSONObject()
            .put("keyword", query)
            .put("page", 1)
            .put("perPage", 15)
            .put("subjectType", 0)
            .toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())

        val req = Request.Builder()
            .url("${apiBase()}/subject/search")
            .post(body)
            .header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
            .header("Referer", "https://$host/search-result?keyword=$encoded")
            .header("Origin", "https://$host")
            .header("X-Client-Info", """{"timezone":"Asia/Manila"}""")
            .header("X-Request-Lang", "en")
            .header("X-No-High-Risk-Restrict", "0")
            .header("X-Vip-Restrict", "0")
            .apply { if (token.isNotBlank()) header("Authorization", "Bearer $token") }
            .build()

        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                parseSearchResponse(resp.body?.string().orEmpty())
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun fetchCandidateStreams(
        cand: SubjectCandidate,
        token: String,
        mediaTitle: String,
        releaseYear: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<StreamItem> = coroutineScope {
        val host = nativeHost()
        val se = if (isTv) season.coerceAtLeast(1) else 0
        val ep = if (isTv) episode.coerceAtLeast(1) else 0
        val dp = if (cand.detailPath.isNotBlank()) "&detailPath=${URLEncoder.encode(cand.detailPath, "UTF-8")}" else ""
        val playUrl = "${apiBase()}/subject/play?subjectId=${cand.subjectId}&se=$se&ep=$ep$dp"
        val dlUrl = "${apiBase()}/subject/download?subjectId=${cand.subjectId}&se=$se&ep=$ep$dp"
        val referer = "https://$host/spa/videoPlayPage/movies/${cand.detailPath.ifBlank { "item" }}?id=${cand.subjectId}&type=/movie/detail"

        fun executeGet(url: String): String? {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json, text/plain, */*")
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Referer", referer)
                .header("Origin", "https://$host")
                .header("X-Client-Info", """{"timezone":"Asia/Manila"}""")
                .header("X-Request-Lang", "en")
                .header("X-No-High-Risk-Restrict", "0")
                .header("X-Vip-Restrict", "0")
                .apply { if (token.isNotBlank()) header("Authorization", "Bearer $token") }
                .build()
            return runCatching {
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            }.getOrNull()
        }

        val playDeferred = async { executeGet(playUrl) }
        val dlDeferred = async { executeGet(dlUrl) }
        val playRaw = playDeferred.await()
        val dlRaw = dlDeferred.await()

        val playbackHeaders = mapOf(
            "User-Agent" to "libmpv",
            "Referer" to "https://$host/"
        )
        val subtitles = ArrayList<SubtitleItem>()
        val streams = ArrayList<StreamItem>()
        val seenUrls = HashSet<String>()

        if (!dlRaw.isNullOrBlank()) {
            runCatching {
                val dlData = JsonParser.parseString(dlRaw).asJsonObject.getAsJsonObject("data")
                dlData?.getAsJsonArray("captions")?.forEach { cEl ->
                    if (!cEl.isJsonObject) return@forEach
                    val c = cEl.asJsonObject
                    val subUrl = c.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                    if (!subUrl.startsWith("http", true)) return@forEach
                    val lang = c.get("lanName")?.takeIf { !it.isJsonNull }?.asString
                        ?: c.get("lan")?.takeIf { !it.isJsonNull }?.asString
                        ?: "en"
                    subtitles.add(
                        SubtitleItem(
                            url = subUrl,
                            language = lang.trim().lowercase(),
                            label = lang.trim(),
                            mimeType = if (subUrl.contains(".vtt", true)) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP,
                            source = SubtitleSource.SERVER
                        )
                    )
                }
            }
        }

        val epTag = if (isTv) "S%02dE%02d".format(Locale.US, se, ep) else ""
        val labelBase = if (isTv) "$mediaTitle $epTag" else "$mediaTitle ($releaseYear)"
        val audioSourceText = "${cand.title} ${cand.corner}"
        val detectedLangs = AudioLanguageDetector.detectLanguagesFromText(audioSourceText)
        val isMulti = detectedLangs.size > 1 ||
            audioSourceText.contains("multi", true) ||
            audioSourceText.contains("dual", true)
        val audioBadge = AudioLanguageDetector.buildAudioBadge(detectedLangs, audioSourceText)

        fun appendStream(url: String, resolution: Int, serverLabel: String) {
            if (!url.startsWith("http", true) || !seenUrls.add(url)) return
            val quality = when {
                resolution >= 2160 -> "4K"
                resolution > 0 -> "${resolution}p"
                else -> "1080p"
            }
            streams.add(
                StreamItem(
                    url = url,
                    headers = playbackHeaders,
                    mediaType = StreamMediaType.PROGRESSIVE,
                    mimeType = MimeTypes.VIDEO_MP4,
                    title = "$labelBase ${cand.title} [$quality]",
                    subtitles = subtitles.distinctBy { it.url },
                    providerId = "freekz",
                    providerName = "Freekz StreamHub",
                    serverName = "$serverLabel $quality",
                    qualityBadge = quality,
                    audioInfo = audioBadge,
                    audioLanguages = detectedLangs,
                    isMultiAudio = isMulti,
                    isDirectFile = true
                )
            )
        }

        if (!playRaw.isNullOrBlank()) {
            runCatching {
                val arr = JsonParser.parseString(playRaw).asJsonObject
                    .getAsJsonObject("data")
                    ?.getAsJsonArray("streams")
                arr?.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
                    ?.sortedByDescending { it.get("resolutions")?.takeIf { r -> !r.isJsonNull }?.asInt ?: 0 }
                    ?.forEach { obj ->
                        val url = obj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                        val res = obj.get("resolutions")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                        appendStream(url, res, "StreamHub")
                    }
            }
        }

        if (!dlRaw.isNullOrBlank()) {
            runCatching {
                val arr = JsonParser.parseString(dlRaw).asJsonObject
                    .getAsJsonObject("data")
                    ?.getAsJsonArray("downloads")
                arr?.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
                    ?.sortedByDescending { it.get("resolution")?.takeIf { r -> !r.isJsonNull }?.asInt ?: 0 }
                    ?.forEach { obj ->
                        val url = obj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                        val res = obj.get("resolution")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                        appendStream(url, res, "Fast-DL")
                    }
            }
        }

        if (streams.isNotEmpty()) {
            Log.i(TAG, "Resolved ${streams.size} stream(s) for '$mediaTitle' from Freekz StreamHub")
        }
        streams
    }

    private fun cleanWords(input: String): String =
        input.lowercase(Locale.US).replace(Regex("""[^a-z0-9]"""), " ").replace(Regex("""\s+"""), " ").trim()

    private fun stripTags(input: String): String = input
        .replace(Regex("""\[[^\]]*]"""), " ")
        .replace(Regex("""\([^)]*\)"""), " ")
        .replace(
            Regex(
                """\b(?:s\d{1,2}(?:-s?\d{1,2})?|season\s*\d+(?:\s*-\s*\d+)?|hindi|dub|dubbed|tamil|telugu|malayalam|kannada|english|multi|dual)\b""",
                RegexOption.IGNORE_CASE
            ),
            " "
        )

    private fun extractSequelToken(cleaned: String): String? {
        val m = Regex("""\b(2|3|4|5|6|ii|iii|iv|v|part\s*\d+|part\s*(?:one|two|three|four|five)|chapter\s*\d+)\b""", RegexOption.IGNORE_CASE)
            .find(cleaned) ?: return null
        return when (val tok = m.value.lowercase(Locale.US).replace(Regex("""\s+"""), "")) {
            "one", "partone", "part1" -> "1"
            "two", "ii", "parttwo", "part2" -> "2"
            "three", "iii", "partthree", "part3" -> "3"
            "four", "iv", "partfour", "part4" -> "4"
            "five", "v", "partfive", "part5" -> "5"
            else -> tok.removePrefix("part").removePrefix("chapter")
        }
    }

    private val DUB_HINT_REGEX = Regex(
        """hindi|dub|tamil|telugu|malayalam|kannada|bengali|marathi|punjabi|multi|dual|latino|spanish|french|arabic|russian""",
        RegexOption.IGNORE_CASE
    )
}
