package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonParser
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * ArrowTV VidCine Provider (`proxy3.flikhub.net`):
 * Fast parallel DASH (.mpd HEVC/AVC) & direct stream resolver across VidCine sources.
 */
object ArrowTvProvider {

    private const val TAG = "ArrowTvProvider"
    private const val DEFAULT_FLIKHUB_BASE = "https://proxy3.flikhub.net"
    private const val VIDCINE_REFERER = "https://player.vidcine.net/"
    private const val VIDCINE_ORIGIN = "https://player.vidcine.net"
    private val PRIMARY_SOURCES = listOf("zendaya" to "Zendaya", "berlin" to "Berlin")
    private val FALLBACK_SOURCES = listOf("anne" to "Anne", "cinefreak" to "Cinefreak", "scarlet" to "Scarlet")
    private val AD_BLACKLIST = Regex("""busycdn|rtmark|redirect|advert|shortlink|clk""", RegexOption.IGNORE_CASE)

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        extractionOverrideForTest = null
    }

    private val client by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private fun apiBase(): String =
        ProviderCloudSupport.getDynamicUrl("arrowtv_flikhub", DEFAULT_FLIKHUB_BASE).trimEnd('/')

    internal fun parseSourceJson(rawJson: String, fallbackLabel: String, title: String): List<StreamItem> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val item = root.getAsJsonObject("source") ?: return emptyList()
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

        suspend fun queryBatch(sources: List<Pair<String, String>>): List<StreamItem> = coroutineScope {
            sources.map { (id, label) ->
                async {
                    val apiUrl = if (isTv) {
                        "${apiBase()}/tv?id=$tmdbId&season=$sNum&episode=$eNum&mode=json&sources=$id&hevc=1"
                    } else {
                        "${apiBase()}/movie?id=$tmdbId&mode=json&sources=$id&hevc=1"
                    }
                    val raw = runCatching {
                        val req = Request.Builder()
                            .url(apiUrl)
                            .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                            .header("Accept", "application/json")
                            .header("Referer", VIDCINE_REFERER)
                            .header("Origin", VIDCINE_ORIGIN)
                            .build()
                        client.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) resp.body?.string() else null
                        }
                    }.getOrNull() ?: return@async emptyList()
                    parseSourceJson(raw, label, title)
                }
            }.awaitAll().flatten()
        }

        var results = queryBatch(PRIMARY_SOURCES)
        if (results.isEmpty()) {
            results = queryBatch(FALLBACK_SOURCES)
        }
        val distinct = results.distinctBy { it.url }
        if (distinct.isNotEmpty()) {
            Log.i(TAG, "Resolved ${distinct.size} stream(s) for tmdb=$tmdbId from ArrowTV VidCine")
        }
        distinct.forEach(onStreamFound)
        distinct
    }
}
