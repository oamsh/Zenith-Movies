package com.oam.zenithmovies.data.provider

import android.util.Base64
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
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Bingr Direct Edge HLS Provider (`bingr.st` / `bingr.ac`):
 * Extracts sealed `v1.` payloads and multi-server `/api/sources` streams (`4K`, `1080p`, `720p`)
 * supporting English, Hindi, and Multi-Audio tracks across movies and TV shows.
 */
object BingrProvider {

    private const val TAG = "BingrProvider"
    private const val DEFAULT_BASE_URL = "https://bingr.st"
    private val FALLBACK_BASES = listOf("https://bingr.st", "https://bingr.ac")
    private const val PAYLOAD_KEY = "vY7#qL2!mZ9@wK4$"
    private val EDGE_SERVERS = listOf("orbit", "zephyr", "nimbus", "flux", "citadel", "comet", "ember", "prism")

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        extractionOverrideForTest = null
    }

    private val client by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private fun candidateBases(): List<String> {
        val dynamic = ProviderCloudSupport.getDynamicUrl("bingr", DEFAULT_BASE_URL).trimEnd('/')
        return (listOf(dynamic) + FALLBACK_BASES).distinct()
    }

    internal fun decodeSealedPayload(payload: String): String? {
        if (!payload.startsWith("v1.")) return null
        val b64 = payload.removePrefix("v1.").replace('-', '+').replace('_', '/')
        val padded = b64 + "=".repeat((4 - b64.length % 4) % 4)
        val raw = runCatching { Base64.decode(padded, Base64.DEFAULT) }.getOrNull() ?: return null
        if (raw.size < 13) return null

        val nonce = raw.copyOfRange(0, 12)
        val data = raw.copyOfRange(12, raw.size)
        val st = IntArray(4)
        for (n in 0 until 4) {
            var acc = (0x811c9dc5.toInt()) xor (0x9e3779b9.toInt() * n)
            for (ch in PAYLOAD_KEY) {
                acc = (acc xor ch.code) * 0x1000193
            }
            for (b in nonce) {
                acc = (acc xor (b.toInt() and 0xFF)) * 0x1000193
            }
            st[n] = acc
        }

        var s0 = st[0]
        var s1 = st[1]
        var s2 = st[2]
        var s3 = st[3]
        var r = 0
        for (t in data.indices) {
            if ((t and 3) == 0) {
                val e0 = s0 + s1
                s0 = s1 xor (s1 ushr 9)
                s1 = s2 + (s2 shl 3)
                s2 = (s2 shl 21) or (s2 ushr 11)
                s3 += 1
                val e = e0 + s3
                s2 += e
                r = e
            }
            val mask = (r ushr ((t and 3) * 8)) and 0xFF
            data[t] = (data[t].toInt() xor mask).toByte()
        }
        return runCatching { String(data, Charsets.UTF_8) }.getOrNull()
    }

    internal fun parseDecodedPayload(
        jsonText: String,
        watchBase: String,
        title: String,
        defaultServerLabel: String = "Edge"
    ): List<StreamItem> {
        val obj = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return emptyList()
        val streamsArr = obj.getAsJsonArray("streams") ?: return emptyList()
        val providerLabel = obj.getAsJsonObject("provider")
            ?.get("label")?.takeIf { !it.isJsonNull }?.asString?.trim()
            ?: defaultServerLabel

        val out = ArrayList<StreamItem>()
        for (el in streamsArr) {
            if (!el.isJsonObject) continue
            val src = el.asJsonObject
            val url = src.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (!url.startsWith("http", true)) continue

            val quality = normalizeQuality(
                src.get("quality")?.takeIf { !it.isJsonNull }?.asString
                    ?: src.getAsJsonArray("qualities")?.firstOrNull()?.asString
                    ?: ""
            )
            val label = src.get("label")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                .ifBlank { providerLabel }
            val audioTokens = listOfNotNull(
                src.get("language")?.takeIf { !it.isJsonNull }?.asString,
                src.get("audio")?.takeIf { !it.isJsonNull }?.asString,
                label
            ).flatMap { it.split(Regex("""[,;/\s]+""")) }
                .filter { it.isNotBlank() }
                .joinToString(" ") { token ->
                    if (token.length <= 3) AudioLanguageDetector.getDisplayLanguage(token) else token
                }
            val detectedLangs = AudioLanguageDetector.detectLanguagesFromText(audioTokens)
            val audioBadge = AudioLanguageDetector.buildAudioBadge(detectedLangs, audioTokens)
            val isMulti = detectedLangs.size > 1 || audioTokens.contains("multi", true)

            val subs = ArrayList<SubtitleItem>()
            src.getAsJsonArray("subtitles")?.forEach { subEl ->
                if (!subEl.isJsonObject) return@forEach
                val subObj = subEl.asJsonObject
                val sUrl = subObj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                if (!sUrl.startsWith("http", true)) return@forEach
                val sLang = subObj.get("label")?.takeIf { !it.isJsonNull }?.asString
                    ?: subObj.get("lang")?.takeIf { !it.isJsonNull }?.asString
                    ?: "English"
                subs.add(
                    SubtitleItem(
                        url = sUrl,
                        language = sLang.lowercase(),
                        label = sLang,
                        mimeType = if (sUrl.contains(".srt", true)) MimeTypes.APPLICATION_SUBRIP else MimeTypes.TEXT_VTT,
                        source = SubtitleSource.SERVER
                    )
                )
            }

            val isHls = src.get("type")?.takeIf { !it.isJsonNull }?.asString.equals("hls", true) ||
                url.contains(".m3u8", true)
            val headers = if (CLEAN_CDN_REGEX.containsMatchIn(url)) {
                mapOf("User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT)
            } else {
                mapOf(
                    "User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT,
                    "Referer" to "${watchBase.trimEnd('/')}/",
                    "Origin" to watchBase.trimEnd('/')
                )
            }
            out.add(
                StreamItem(
                    url = url,
                    headers = headers,
                    mediaType = if (isHls) StreamMediaType.HLS else StreamMediaType.PROGRESSIVE,
                    mimeType = if (isHls) MimeTypes.APPLICATION_M3U8 else MimeTypes.VIDEO_MP4,
                    title = title,
                    subtitles = subs.distinctBy { it.url },
                    providerId = "bingr",
                    providerName = "Bingr Edge",
                    serverName = "Bingr $label $quality".trim(),
                    qualityBadge = quality,
                    audioInfo = audioBadge,
                    audioLanguages = detectedLangs,
                    isMultiAudio = isMulti,
                    isDirectFile = !isHls
                )
            )
        }
        return out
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

        val sNum = season.coerceAtLeast(1)
        val eNum = episode.coerceAtLeast(1)
        val kind = if (isTv) "tv" else "movie"
        val watchPath = if (isTv) "/watch/tv/$tmdbId/$sNum/$eNum" else "/watch/movie/$tmdbId"

        var watchHtml = ""
        var activeBase = DEFAULT_BASE_URL
        for (base in candidateBases()) {
            val html = runCatching {
                val req = Request.Builder()
                    .url("$base$watchPath")
                    .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                    .header("Referer", "$base/")
                    .header("Origin", base)
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
                }
            }.getOrDefault("")
            if (html.contains("v1.") || html.contains("rousav.tech")) {
                watchHtml = html
                activeBase = base
                break
            }
        }
        if (watchHtml.isBlank()) return@withContext emptyList()

        val collected = ArrayList<StreamItem>()
        val seenInitialServerIds = HashSet<String>()
        val sealedRegex = Regex("""\\?"(v1\.[A-Za-z0-9_-]{30,})\\?"""")
        for (match in sealedRegex.findAll(watchHtml)) {
            val decoded = decodeSealedPayload(match.groupValues[1]) ?: continue
            runCatching {
                val provId = JsonParser.parseString(decoded).asJsonObject
                    .getAsJsonObject("provider")?.get("id")?.asString.orEmpty()
                if (provId.isNotBlank()) seenInitialServerIds.add(provId)
            }
            collected.addAll(parseDecodedPayload(decoded, activeBase, title))
        }

        val token = Regex("""\\?"token\\?"\s*:\s*\\?"([^"\\]+\.[^"\\]+)\\?"""")
            .find(watchHtml)?.groupValues?.get(1).orEmpty()

        val pageSubs = ArrayList<SubtitleItem>()
        if (token.isNotBlank()) {
            val extra = coroutineScope {
                val subDeferred = async { fetchBingrSubtitles(activeBase, kind, tmdbId, sNum, eNum) }
                val sourceJobs = EDGE_SERVERS.filter { it !in seenInitialServerIds }.map { srv ->
                    async { fetchEdgeServer(activeBase, kind, srv, token, tmdbId, sNum, eNum, title) }
                }
                pageSubs.addAll(subDeferred.await())
                sourceJobs.awaitAll().flatten()
            }
            collected.addAll(extra)
        }

        val distinct = collected.distinctBy { it.url }.map { item ->
            val mergedSubs = (item.subtitles + pageSubs).distinctBy { it.url }
            if (mergedSubs.size != item.subtitles.size) item.copy(subtitles = mergedSubs) else item
        }
        if (distinct.isNotEmpty()) {
            Log.i(TAG, "Resolved ${distinct.size} stream(s) for tmdb=$tmdbId from Bingr")
        }
        distinct.forEach(onStreamFound)
        distinct
    }

    private fun fetchBingrSubtitles(
        base: String,
        kind: String,
        tmdbId: Int,
        season: Int,
        episode: Int
    ): List<SubtitleItem> {
        val tvSuffix = if (kind == "tv") "&s=$season&e=$episode" else ""
        val url = "$base/api/subtitles?kind=$kind&tmdb=$tmdbId$tvSuffix"
        val body = runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Referer", "$base/")
                .header("Origin", base)
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull() ?: return emptyList()

        val arr = runCatching { JsonParser.parseString(body).asJsonObject.getAsJsonArray("subtitles") }
            .getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val sUrl = obj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (!sUrl.startsWith("http", true)) return@mapNotNull null
            val label = obj.get("label")?.takeIf { !it.isJsonNull }?.asString
                ?: obj.get("lang")?.takeIf { !it.isJsonNull }?.asString
                ?: "English"
            SubtitleItem(
                url = sUrl,
                language = label.lowercase(),
                label = label,
                mimeType = if (sUrl.contains(".srt", true)) MimeTypes.APPLICATION_SUBRIP else MimeTypes.TEXT_VTT,
                source = SubtitleSource.SERVER
            )
        }
    }

    private fun fetchEdgeServer(
        base: String,
        kind: String,
        serverId: String,
        token: String,
        tmdbId: Int,
        season: Int,
        episode: Int,
        title: String
    ): List<StreamItem> {
        val tvSuffix = if (kind == "tv") "&s=$season&e=$episode" else ""
        val url = "$base/api/sources?kind=$kind&provider=$serverId&t=${java.net.URLEncoder.encode(token, "UTF-8")}&tmdb=$tmdbId$tvSuffix"
        val body = runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Referer", "$base/")
                .header("Origin", base)
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull() ?: return emptyList()

        val decoded: String = (if (body.trimStart().startsWith("{")) {
            val obj = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
            val sealed = obj?.get("data")?.takeIf { it.isJsonPrimitive }?.asString
                ?: obj?.get("payload")?.takeIf { it.isJsonNull.not() && it.isJsonPrimitive }?.asString
            if (sealed != null && sealed.startsWith("v1.")) decodeSealedPayload(sealed) else body
        } else if (body.trimStart().startsWith("v1.")) {
            decodeSealedPayload(body.trim())
        } else {
            null
        }) ?: return emptyList()

        return parseDecodedPayload(decoded, base, title, defaultServerLabel = serverId.replaceFirstChar { it.uppercase() })
    }

    private fun normalizeQuality(raw: String): String {
        val lower = raw.lowercase()
        return when {
            lower.contains("2160") || lower.contains("4k") -> "4K"
            lower.contains("1080") -> "1080p"
            lower.contains("720") -> "720p"
            lower.contains("480") -> "480p"
            lower.contains("360") -> "360p"
            else -> "HD"
        }
    }

    private val CLEAN_CDN_REGEX = Regex(
        """r2\.cloudflarestorage\.com|\.r2\.dev|googleusercontent\.com|googleapis\.com|s3\.amazonaws\.com""",
        RegexOption.IGNORE_CASE
    )
}
