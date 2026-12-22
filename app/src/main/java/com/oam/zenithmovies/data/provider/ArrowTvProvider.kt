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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * ArrowTV VidCine Provider (`player.vidcine.net` backends):
 * Fast parallel resolver across VidCine's active API endpoints (`punkflix.net`,
 * `proxy.yenime.net`, `q.vidgold.vip`, and `proxy1.flikhub.net` fallback) supporting
 * 4K/1080p adaptive HLS, DASH, and multi-audio streams with VTT subtitles.
 */
object ArrowTvProvider {

    private const val TAG = "ArrowTvProvider"
    private const val DEFAULT_PUNKFLIX_BASE = "https://punkflix.net"
    private const val DEFAULT_YENIME_BASE = "https://proxy.yenime.net"
    private const val DEFAULT_VIDGOLD_BASE = "https://q.vidgold.vip"
    private const val DEFAULT_FLIKHUB_BASE = "https://proxy1.flikhub.net"
    private const val VIDCINE_REFERER = "https://player.vidcine.net/"
    private const val VIDCINE_ORIGIN = "https://player.vidcine.net"
    private val PRIMARY_SOURCES = listOf("jennifer" to "Argon", "anne" to "Anne")
    private val FALLBACK_SOURCES = listOf("zendaya" to "Zendaya", "scarlet" to "Scarlet", "berlin" to "Berlin", "cinefreak" to "Cinefreak")
    private val AD_BLACKLIST = Regex("""busycdn|rtmark|redirect|advert|shortlink|clk""", RegexOption.IGNORE_CASE)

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

    private fun punkflixBase(): String =
        ProviderCloudSupport.getDynamicUrl("arrowtv_punkflix", DEFAULT_PUNKFLIX_BASE).trimEnd('/')

    private fun yenimeBase(): String =
        ProviderCloudSupport.getDynamicUrl("arrowtv_yenime", DEFAULT_YENIME_BASE).trimEnd('/')

    private fun vidgoldBase(): String =
        ProviderCloudSupport.getDynamicUrl("arrowtv_vidgold", DEFAULT_VIDGOLD_BASE).trimEnd('/')

    private fun flikhubBase(): String =
        ProviderCloudSupport.getDynamicUrl("arrowtv_flikhub", DEFAULT_FLIKHUB_BASE).trimEnd('/')

    internal fun buildEndpointUrl(
        sourceId: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): String {
        val sNum = season.coerceAtLeast(1)
        val eNum = episode.coerceAtLeast(1)
        return when (sourceId) {
            "jennifer" -> if (isTv) {
                "${punkflixBase()}/tv/$tmdbId/$sNum/$eNum.json"
            } else {
                "${punkflixBase()}/movie/$tmdbId.json"
            }
            "zendaya" -> if (isTv) {
                "${yenimeBase()}/tv?id=$tmdbId&season=$sNum&episode=$eNum&mode=json&sources=zendaya&hevc=1"
            } else {
                "${yenimeBase()}/movie?id=$tmdbId&mode=json&sources=zendaya&hevc=1"
            }
            "scarlet" -> if (isTv) {
                "${yenimeBase()}/tv?id=$tmdbId&season=$sNum&episode=$eNum&mode=json&sources=scarlet"
            } else {
                "${yenimeBase()}/movie?id=$tmdbId&mode=json&sources=scarlet"
            }
            "anne" -> if (isTv) {
                "${vidgoldBase()}/tv?id=$tmdbId&season=$sNum&episode=$eNum&mode=json&sources=s1"
            } else {
                "${vidgoldBase()}/movie?id=$tmdbId&mode=json&sources=s1"
            }
            else -> if (isTv) {
                "${flikhubBase()}/tv?id=$tmdbId&season=$sNum&episode=$eNum&mode=json&sources=$sourceId&hevc=1"
            } else {
                "${flikhubBase()}/movie?id=$tmdbId&mode=json&sources=$sourceId&hevc=1"
            }
        }
    }

    internal fun parseSourceJson(rawJson: String, fallbackLabel: String, title: String): List<StreamItem> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        if (root.get("stream")?.isJsonObject == true && root.get("source")?.isJsonObject != true) {
            return parsePunkflixJson(rawJson, fallbackLabel, title)
        }
        val item = root.get("source")?.takeIf { it.isJsonObject }?.asJsonObject ?: return emptyList()
        val rawUrl = item.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (!rawUrl.startsWith("http", true) || AD_BLACKLIST.containsMatchIn(rawUrl)) return emptyList()

        val label = item.get("label")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty().ifBlank { fallbackLabel }
        val itemType = item.get("type")?.takeIf { !it.isJsonNull }?.asString.orEmpty().lowercase()
        val headers = mapOf(
            "User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT,
            "Referer" to VIDCINE_REFERER,
            "Origin" to VIDCINE_ORIGIN
        )

        val out = ArrayList<StreamItem>()
        if (rawUrl.contains(".mpd", true) || itemType == "dash" || itemType == "mpd") {
            val quality = ProviderCloudSupport.normalizeQualityBadge(
                item.get("defaultQuality")?.takeIf { !it.isJsonNull }?.asString ?: "1080p"
            )
            out.add(
                StreamItem(
                    url = rawUrl,
                    headers = headers,
                    mediaType = StreamMediaType.DASH,
                    mimeType = MimeTypes.APPLICATION_MPD,
                    title = title,
                    providerId = "arrow_tv",
                    providerName = "ArrowTV VidCine",
                    serverName = "VidCine $label",
                    qualityBadge = quality,
                    audioInfo = "Original Audio",
                    audioLanguages = listOf("en"),
                    isMultiAudio = false,
                    isDirectFile = false
                )
            )
            return out
        }

        val qualitiesObj = item.getAsJsonObject("qualities")
        if (qualitiesObj != null && qualitiesObj.size() > 0) {
            for ((qKey, qEl) in qualitiesObj.entrySet()) {
                val qUrl = when {
                    qEl.isJsonPrimitive -> qEl.asString
                    qEl.isJsonObject -> qEl.asJsonObject.get("url")?.takeIf { !it.isJsonNull }?.asString
                    else -> null
                }?.trim().orEmpty()
                if (!qUrl.startsWith("http", true) || AD_BLACKLIST.containsMatchIn(qUrl)) continue
                val badge = ProviderCloudSupport.normalizeQualityBadge(qKey)
                out.add(
                    ProviderCloudSupport.buildDirectStream(
                        url = qUrl,
                        serverName = "VidCine $label $badge",
                        title = title,
                        qualityBadge = badge,
                        providerId = "arrow_tv",
                        providerName = "ArrowTV VidCine",
                        headers = headers
                    )
                )
            }
        } else {
            val defQ = ProviderCloudSupport.normalizeQualityBadge(
                item.get("defaultQuality")?.takeIf { !it.isJsonNull }?.asString ?: "1080p"
            )
            out.add(
                ProviderCloudSupport.buildDirectStream(
                    url = rawUrl,
                    serverName = "VidCine $label $defQ",
                    title = title,
                    qualityBadge = defQ,
                    providerId = "arrow_tv",
                    providerName = "ArrowTV VidCine",
                    headers = headers
                )
            )
        }
        return out
    }

    internal fun parsePunkflixJson(rawJson: String, fallbackLabel: String, title: String): List<StreamItem> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val streamObj = root.get("stream")?.takeIf { it.isJsonObject }?.asJsonObject ?: return emptyList()

        val resolutionRaw = root.get("quality")?.takeIf { it.isJsonObject }?.asJsonObject
            ?.get("resolution")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        val qualityBadge = ProviderCloudSupport.normalizeQualityBadge(
            when {
                resolutionRaw.contains("3840") || resolutionRaw.contains("2160") -> "4K"
                resolutionRaw.contains("1920") || resolutionRaw.contains("1080") -> "1080p"
                resolutionRaw.contains("1280") || resolutionRaw.contains("720") -> "720p"
                else -> resolutionRaw.ifBlank { "1080p" }
            }
        )

        val audioLangs = LinkedHashSet<String>()
        root.getAsJsonArray("audio")?.forEach { aEl ->
            val aObj = aEl.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val lang = aObj.get("language")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val desc = aObj.get("title")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val displayLang = if (lang.isNotBlank() && !lang.equals("und", true)) {
                AudioLanguageDetector.getDisplayLanguage(lang)
            } else ""
            audioLangs.addAll(AudioLanguageDetector.detectLanguagesFromText("$displayLang $desc"))
        }
        val langsList = audioLangs.toList().ifEmpty { listOf("en") }
        val audioBadge = AudioLanguageDetector.buildAudioBadge(langsList, "")
        val isMulti = langsList.size > 1

        val subtitles = ArrayList<SubtitleItem>()
        root.getAsJsonArray("subtitles")?.forEach { sEl ->
            val sObj = sEl.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val sUrl = sObj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (!sUrl.startsWith("http", true)) return@forEach
            val lang = sObj.get("language")?.takeIf { !it.isJsonNull }?.asString.orEmpty().ifBlank { "en" }
            val subTitle = sObj.get("title")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val label = if (subTitle.isNotBlank()) "${lang.uppercase()} ($subTitle)" else lang.uppercase()
            subtitles.add(
                SubtitleItem(
                    url = sUrl,
                    language = lang.lowercase(),
                    label = label,
                    mimeType = if (sUrl.contains(".srt", true)) MimeTypes.APPLICATION_SUBRIP else MimeTypes.TEXT_VTT,
                    source = SubtitleSource.SERVER
                )
            )
        }

        val headers = mapOf(
            "User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT,
            "Referer" to VIDCINE_REFERER,
            "Origin" to VIDCINE_ORIGIN
        )

        val out = ArrayList<StreamItem>()
        val hlsUrl = streamObj.get("hls")?.takeIf { !it.isJsonNull }?.asString?.trim()
            ?.takeIf { it.startsWith("http", true) && !AD_BLACKLIST.containsMatchIn(it) }
            ?: streamObj.get("original")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?.takeIf { it.startsWith("http", true) && !AD_BLACKLIST.containsMatchIn(it) }
        if (!hlsUrl.isNullOrBlank()) {
            out.add(
                StreamItem(
                    url = hlsUrl,
                    headers = headers,
                    mediaType = StreamMediaType.HLS,
                    mimeType = MimeTypes.APPLICATION_M3U8,
                    title = title,
                    subtitles = subtitles,
                    providerId = "arrow_tv",
                    providerName = "ArrowTV VidCine",
                    serverName = "VidCine $fallbackLabel HLS",
                    qualityBadge = qualityBadge,
                    audioInfo = audioBadge,
                    audioLanguages = langsList,
                    isMultiAudio = isMulti,
                    isDirectFile = false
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

        val seenUrls = java.util.Collections.synchronizedSet(HashSet<String>())

        suspend fun awaitJson(req: Request): String? = suspendCancellableCoroutine { cont ->
            val call = client.newCall(req)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val body = response.use { resp ->
                        if (resp.isSuccessful) resp.body?.string() else null
                    }
                    if (cont.isActive) cont.resume(body)
                }
            })
        }

        suspend fun queryBatch(sources: List<Pair<String, String>>, timeoutMs: Long): List<StreamItem> = coroutineScope {
            sources.map { (id, label) ->
                async {
                    val items = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                        val apiUrl = buildEndpointUrl(id, tmdbId, isTv, season, episode)
                        val req = Request.Builder()
                            .url(apiUrl)
                            .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                            .header("Accept", "application/json")
                            .header("Referer", VIDCINE_REFERER)
                            .header("Origin", VIDCINE_ORIGIN)
                            .build()
                        val raw = awaitJson(req) ?: return@withTimeoutOrNull emptyList()
                        parseSourceJson(raw, label, title)
                    }.orEmpty()
                    val fresh = items.filter { seenUrls.add(it.url) }
                    fresh.forEach(onStreamFound)
                    fresh
                }
            }.awaitAll().flatten()
        }

        var results = queryBatch(PRIMARY_SOURCES, 5_500L)
        if (results.isEmpty()) {
            results = queryBatch(FALLBACK_SOURCES, 4_000L)
        }
        val distinct = results.distinctBy { it.url }
        if (distinct.isNotEmpty()) {
            Log.i(TAG, "Resolved ${distinct.size} stream(s) for tmdb=$tmdbId from ArrowTV VidCine")
        }
        distinct
    }
}
