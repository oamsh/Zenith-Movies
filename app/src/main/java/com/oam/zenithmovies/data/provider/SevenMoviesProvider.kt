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
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 7Movies & Cinezo Provider (`7movies.mn` + `punkflix.net`):
 * Combines 7Movies Google CDN / 4KHDHub downloads (`/api/downloads`) with
 * Cinezo adaptive 4K HLS and multi-audio direct MKV/MP4 endpoints.
 */
object SevenMoviesProvider {

    private const val TAG = "SevenMoviesProvider"
    private val BASE_URLS = listOf("https://7movies.mn", "https://7movies.la", "https://7movies.ws")
    private const val DEFAULT_PUNKFLIX_BASE = "https://punkflix.net"
    private const val CINEZO_REFERER = "https://player.cinezo.live/"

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

    private val noRedirectClient by lazy {
        client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private fun punkflixBase(): String =
        ProviderCloudSupport.getDynamicUrl("cinezo_punkflix", DEFAULT_PUNKFLIX_BASE).trimEnd('/')

    private fun candidateDownloadBases(): List<String> {
        val dynamic = ProviderCloudSupport.getDynamicUrl("seven_movies", BASE_URLS.first()).trimEnd('/')
        return (listOf(dynamic) + BASE_URLS).distinct()
    }

    internal fun parseCinezoPayload(rawJson: String, title: String): List<StreamItem> {
        val data = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val subs = ArrayList<SubtitleItem>()
        data.getAsJsonArray("subtitles")?.forEach { sEl ->
            val sObj = sEl.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val sUrl = sObj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (!sUrl.startsWith("http", true)) return@forEach
            val lang = sObj.get("language")?.takeIf { !it.isJsonNull }?.asString
                ?: sObj.get("lang")?.takeIf { !it.isJsonNull }?.asString
                ?: "en"
            val label = sObj.get("label")?.takeIf { !it.isJsonNull }?.asString
                ?: sObj.get("title")?.takeIf { !it.isJsonNull }?.asString
                ?: lang
            subs.add(
                SubtitleItem(
                    url = sUrl,
                    language = lang.lowercase(),
                    label = label,
                    mimeType = if (sUrl.contains(".srt", true)) MimeTypes.APPLICATION_SUBRIP else MimeTypes.TEXT_VTT,
                    source = SubtitleSource.SERVER
                )
            )
        }

        val audioLangs = data.getAsJsonArray("audio")
            ?.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject?.get("language")?.takeIf { l -> !l.isJsonNull }?.asString }
            ?.filter { it.isNotBlank() && !it.equals("und", true) }
            ?.map { AudioLanguageDetector.getDisplayLanguage(it.trim()) }
            ?.distinct()
            .orEmpty()
        val detected = if (audioLangs.isNotEmpty()) {
            AudioLanguageDetector.detectLanguagesFromText(audioLangs.joinToString(" "))
        } else {
            listOf("en")
        }
        val audioBadge = AudioLanguageDetector.buildAudioBadge(detected, "")
        val isMulti = detected.size > 1

        val rawQuality = data.getAsJsonObject("quality")?.get("resolution")?.takeIf { !it.isJsonNull }?.asString ?: "1080p"
        val quality = ProviderCloudSupport.normalizeQualityBadge(rawQuality)
        val headers = mapOf(
            "User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT,
            "Referer" to CINEZO_REFERER
        )
        val streamObj = data.getAsJsonObject("stream")
        val out = ArrayList<StreamItem>()
        val dedupSubs = subs.distinctBy { it.url }

        val hlsUrl = streamObj?.get("hls")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (hlsUrl.startsWith("http", true)) {
            out.add(
                StreamItem(
                    url = hlsUrl,
                    headers = headers,
                    mediaType = StreamMediaType.HLS,
                    mimeType = MimeTypes.APPLICATION_M3U8,
                    title = title,
                    subtitles = dedupSubs,
                    providerId = "seven_movies",
                    providerName = "7Movies & Cinezo",
                    serverName = "Cinezo $quality",
                    qualityBadge = quality,
                    audioInfo = audioBadge,
                    audioLanguages = detected,
                    isMultiAudio = isMulti,
                    isDirectFile = false
                )
            )
        }

        val directUrl = listOf("remux", "original", "direct")
            .firstNotNullOfOrNull { key -> streamObj?.get(key)?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.startsWith("http", true) } }
            ?: data.get("directUrl")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.startsWith("http", true) }
            .orEmpty()
        if (directUrl.isNotBlank() && directUrl != hlsUrl) {
            val isMkv = data.get("container")?.takeIf { !it.isJsonNull }?.asString.equals("mkv", true) ||
                directUrl.contains(".mkv", true)
            out.add(
                StreamItem(
                    url = directUrl,
                    headers = headers,
                    mediaType = StreamMediaType.PROGRESSIVE,
                    mimeType = if (isMkv) MimeTypes.VIDEO_MATROSKA else MimeTypes.VIDEO_MP4,
                    title = title,
                    subtitles = dedupSubs,
                    providerId = "seven_movies",
                    providerName = "7Movies & Cinezo",
                    serverName = "Cinezo Direct $quality",
                    qualityBadge = quality,
                    audioInfo = audioBadge,
                    audioLanguages = detected,
                    isMultiAudio = isMulti,
                    isDirectFile = true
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
        val combined = coroutineScope {
            val dlJob = async { fetchDownloadsStreams(tmdbId, title, isTv, sNum, eNum) }
            val cinezoJob = async { fetchCinezoStreams(tmdbId, title, isTv, sNum, eNum) }
            (cinezoJob.await() + dlJob.await()).distinctBy { it.url }
        }
        if (combined.isNotEmpty()) {
            Log.i(TAG, "Resolved ${combined.size} stream(s) for tmdb=$tmdbId from 7Movies & Cinezo")
        }
        combined.forEach(onStreamFound)
        combined
    }

    private fun fetchCinezoStreams(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<StreamItem> {
        val url = if (isTv) {
            "${punkflixBase()}/tv/$tmdbId/$season/$episode.json"
        } else {
            "${punkflixBase()}/movie/$tmdbId.json"
        }
        val raw = runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Referer", CINEZO_REFERER)
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull() ?: return emptyList()
        return parseCinezoPayload(raw, title)
    }

    private suspend fun fetchDownloadsStreams(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<StreamItem> {
        val tail = if (isTv) {
            "/api/downloads?type=tv&id=$tmdbId&season=$season&episode=$episode"
        } else {
            "/api/downloads?type=movie&id=$tmdbId"
        }
        var activeBase = BASE_URLS.first()
        var jsonRaw: String? = null
        for (base in candidateDownloadBases()) {
            val body = runCatching {
                val req = Request.Builder()
                    .url("$base$tail")
                    .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                    .header("Referer", "$base/")
                    .header("Origin", base)
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            }.getOrNull()
            if (!body.isNullOrBlank()) {
                activeBase = base
                jsonRaw = body
                break
            }
        }
        val rows = runCatching {
            JsonParser.parseString(jsonRaw ?: return emptyList()).asJsonObject.getAsJsonArray("rows")
        }.getOrNull() ?: return emptyList()

        val candidates = rows.mapNotNull { el ->
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val token = obj.get("token")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val file = obj.get("file")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val quality = obj.get("quality")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val source = obj.get("source")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty().ifBlank { "Google CDN" }
            if (token.isBlank() || CAM_REGEX.containsMatchIn("$file $quality")) return@mapNotNull null
            val langs = obj.getAsJsonArray("languages")
                ?.mapNotNull { it.takeIf { l -> l.isJsonPrimitive }?.asString }
                ?.joinToString(" ")
                .orEmpty()
            Triple(token, "$file $quality $langs", source)
        }.take(4)

        if (candidates.isEmpty()) return emptyList()

        return coroutineScope {
            candidates.map { (token, descriptor, source) ->
                async {
                    val tokUrl = "$activeBase/api/downloads/file?t=${URLEncoder.encode(token, "UTF-8")}"
                    val directUrl = runCatching {
                        val req = Request.Builder()
                            .url(tokUrl)
                            .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                            .header("Referer", "$activeBase/")
                            .header("Origin", activeBase)
                            .build()
                        noRedirectClient.newCall(req).execute().use { resp ->
                            if (resp.code in 301..308) {
                                resp.header("Location")
                            } else if (resp.isSuccessful) {
                                val text = resp.body?.string().orEmpty()
                                val obj = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
                                obj?.get("url")?.takeIf { !it.isJsonNull }?.asString
                                    ?: obj?.get("downloadUrl")?.takeIf { !it.isJsonNull }?.asString
                                    ?: obj?.get("link")?.takeIf { !it.isJsonNull }?.asString
                            } else {
                                null
                            }
                        }
                    }.getOrNull()
                    if (directUrl.isNullOrBlank() || !directUrl.startsWith("http", true)) return@async null
                    val qBadge = ProviderCloudSupport.normalizeQualityBadge(descriptor)
                    ProviderCloudSupport.buildDirectStream(
                        url = directUrl,
                        serverName = "7Movies $source $qBadge",
                        title = "$title $descriptor".trim(),
                        qualityBadge = qBadge,
                        providerId = "seven_movies",
                        providerName = "7Movies & Cinezo",
                        headers = mapOf("User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT)
                    )
                }
            }.awaitAll().filterNotNull()
        }
    }

    private val CAM_REGEX = Regex("""\b(?:cam|hdcam|hdts|telesync|telecine|screener|camrip)\b""", RegexOption.IGNORE_CASE)
}
