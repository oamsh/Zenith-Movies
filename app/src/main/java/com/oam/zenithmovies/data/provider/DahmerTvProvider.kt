package com.oam.zenithmovies.data.provider

import android.util.Log
import com.google.gson.JsonParser
import com.oam.zenithmovies.streaming.model.StreamItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * DahmerMovies Stremio Provider (`st.111477.xyz`):
 * Resolves direct 4K UHD REMUX & 1080p BluRay streams for both Movies and TV Series.
 */
object DahmerTvProvider {

    private const val TAG = "DahmerTvProvider"
    private const val DEFAULT_BASE_URL = "https://st.111477.xyz"
    private val CONFIG_TAGS = listOf(
        "aHR0cHM6Ly9hLjExMTQ3Ny54eXovOkExMTo6dG1kYj0xODY1ZjQzYTA1NDljYTUwZDM0MWRkOWFiOGIyOWY0OTo6bGltaXQ9Mw",
        "aHR0cHM6Ly9hLjExMTQ3Ny54eXovOkExMTo6dG1kYj00MzljNDc4YTc3MWYzNWMwNTAyMmY5ZmVhYmNjYTAxYzo6bGltaXQ9Mw"
    )
    private val ARCHIVE_EXT = Regex("""\.(?:zip|rar|7z|tar|gz)(?:$|\?)""", RegexOption.IGNORE_CASE)

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (imdbId: String, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        extractionOverrideForTest = null
    }

    private val client by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val probeClient by lazy {
        client.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    internal fun parseStremioResponse(rawJson: String, title: String): List<StreamItem> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val streams = root.getAsJsonArray("streams") ?: return emptyList()
        val out = ArrayList<StreamItem>(streams.size())
        for (el in streams) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val url = obj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (!url.startsWith("http", true) || ARCHIVE_EXT.containsMatchIn(url)) continue
            val rawDesc = obj.get("title")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val qBadge = ProviderCloudSupport.normalizeQualityBadge("$rawDesc $url")
            out.add(
                ProviderCloudSupport.buildDirectStream(
                    url = url,
                    serverName = "DahmerMovies $qBadge",
                    title = "$title $rawDesc".trim(),
                    qualityBadge = qBadge,
                    providerId = "dahmer_tv",
                    providerName = "DahmerMovies",
                    headers = mapOf("User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT)
                )
            )
        }
        return out
    }

    private fun isStreamReachable(url: String): Boolean {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Range", "bytes=0-63")
                .build()
            probeClient.newCall(req).execute().use { resp ->
                if (resp.code !in 200..299) return@use false
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                !ct.contains("text/html") && !ct.contains("text/plain") && !ct.contains("application/json")
            }
        }.getOrDefault(false)
    }

    suspend fun extractStreams(
        imdbId: String,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (!imdbId.startsWith("tt", ignoreCase = true)) return@withContext emptyList()
        extractionOverrideForTest?.let { override ->
            val mocked = override(imdbId, title, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        val sNum = season.coerceAtLeast(1)
        val epNum = episode.coerceAtLeast(1)
        val base = ProviderCloudSupport.getDynamicUrl("dahmer_tv", DEFAULT_BASE_URL).trimEnd('/')
        val path = if (isTv) {
            "stream/series/$imdbId:$sNum:$epNum.json"
        } else {
            "stream/movie/$imdbId.json"
        }

        for (tag in CONFIG_TAGS) {
            val url = "$base/config/$tag/$path"
            val raw = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val parsed = parseStremioResponse(raw, title).distinctBy { it.url }
                if (parsed.isEmpty()) continue
                val verified = coroutineScope {
                    parsed.map { item ->
                        async {
                            if (item.url.contains("workers.dev", ignoreCase = true)) {
                                if (isStreamReachable(item.url)) item else null
                            } else {
                                item
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
                if (verified.isNotEmpty()) {
                    Log.i(TAG, "Resolved ${verified.size} stream(s) for $imdbId (isTv=$isTv)")
                    verified.forEach(onStreamFound)
                    return@withContext verified
                }
            }
        }
        emptyList()
    }
}
