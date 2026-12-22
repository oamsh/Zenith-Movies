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
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * NetOut Watchout Provider (`Watchout2025/api` HLS / Orion / BigBang / KissKH):
 * High-speed adaptive multi-audio HLS (`Hindi`, `English`, `Tamil`, `Telugu`) and direct MP4
 * extractor with dynamic EVDomain rewriting and native Watchout subtitles.
 */
object NetOutProvider {

    private const val TAG = "NetOutProvider"
    private const val DEFAULT_SITE_BASE = "https://netout.pages.dev"
    private const val DEFAULT_WATCHOUT_RAW = "https://raw.githubusercontent.com/Watchout2025/api/refs/heads/main"
    private const val DEFAULT_WATCHOUT_CDN_RAW = "https://raw.githubusercontent.com/Watchout2025/cdn/refs/heads/main"
    private const val DEFAULT_EV_DOMAIN = "https://1hyahuwewhyvwmq.mortgagerefinance.cfd"

    private data class WatchoutServer(
        val key: String,
        val label: String,
        val directManifest: Boolean = false
    )

    private val SERVERS = listOf(
        WatchoutServer("hls", "HLS"),
        WatchoutServer("orion", "Orion"),
        WatchoutServer("bigbang", "BigBang"),
        WatchoutServer("kisskh", "KissKH"),
        WatchoutServer("cdn", "Watchout CDN", directManifest = true)
    )

    @Volatile
    private var cachedEvDomain: String? = null
    @Volatile
    private var cachedEvExpiresAtMs: Long = 0L

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        extractionOverrideForTest = null
        cachedEvDomain = null
        cachedEvExpiresAtMs = 0L
    }

    private val client by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private fun siteBase(): String =
        ProviderCloudSupport.getDynamicUrl("netout", DEFAULT_SITE_BASE).trimEnd('/')

    private fun rawCatalogBase(): String =
        ProviderCloudSupport.getDynamicUrl("netout_catalog", DEFAULT_WATCHOUT_RAW).trimEnd('/')

    private fun rawCdnBase(): String =
        ProviderCloudSupport.getDynamicUrl("netout_cdn", DEFAULT_WATCHOUT_CDN_RAW).trimEnd('/')

    internal fun applyEvDomain(url: String, evOrigin: String): String {
        return runCatching {
            val u = URI(url)
            if (!u.path.orEmpty().contains("/hls3/")) return@runCatching url
            val ev = URI(evOrigin)
            val evBase = "${ev.scheme}://${ev.authority}"
            val origBase = "${u.scheme}://${u.authority}"
            evBase + url.removePrefix(origBase)
        }.getOrDefault(url)
    }

    internal fun buildWatchoutHeaders(url: String, serverKey: String, siteOrigin: String): Map<String, String> {
        val lower = url.lowercase(Locale.US)
        val out = LinkedHashMap<String, String>()
        out["User-Agent"] = ProviderCloudSupport.DESKTOP_USER_AGENT
        if (serverKey == "orion") {
            Regex("""[?&]api_key=([^&#]+)""").find(url)?.groupValues?.getOrNull(1)?.let {
                out["X-Api-Key"] = java.net.URLDecoder.decode(it, "UTF-8")
            }
            if (!lower.contains("gzip.rousav.tech")) {
                out["Referer"] = "$siteOrigin/"
            }
            return out
        }
        if (serverKey == "bigbang" || serverKey == "kisskh" || serverKey == "cdn") {
            return out
        }
        if (lower.contains("/hls3/") || lower.contains("/play/") ||
            lower.contains("pixelstreama") || lower.contains("breezevoyages")
        ) {
            out["Referer"] = "$siteOrigin/"
            out["Origin"] = siteOrigin
        } else {
            out["Referer"] = "$siteOrigin/"
            out["Origin"] = siteOrigin
        }
        return out
    }

    internal fun parseAudioLanguagesFromMaster(masterText: String): List<String> {
        val audioLines = masterText.lineSequence()
            .filter { it.trim().startsWith("#EXT-X-MEDIA:", true) && it.contains("TYPE=AUDIO", true) }
            .joinToString(" ")
        if (audioLines.isBlank()) return listOf("en")
        return AudioLanguageDetector.detectLanguagesFromText(audioLines).ifEmpty { listOf("en") }
    }

    internal fun parseMaxQualityFromMaster(masterText: String): String {
        val maxHeight = Regex("""RESOLUTION=\d+x(\d+)""", RegexOption.IGNORE_CASE)
            .findAll(masterText)
            .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
            .maxOrNull() ?: 0
        return when {
            maxHeight >= 2000 -> "4K"
            maxHeight >= 1000 -> "1080p"
            maxHeight >= 700 -> "720p"
            maxHeight >= 400 -> "480p"
            maxHeight > 0 -> "360p"
            else -> "1080p"
        }
    }

    internal fun extractWatchoutCandidateUrl(rawBody: String, isTv: Boolean, episode: Int): String? {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank()) return null
        val url = if (!isTv) {
            trimmed
        } else {
            val map = runCatching { JsonParser.parseString(trimmed).asJsonObject }.getOrNull() ?: return null
            val epKey = episode.coerceAtLeast(1).toString()
            map.get(epKey)?.takeIf { !it.isJsonNull }?.asString?.trim()
        } ?: return null

        if (!url.startsWith("http", true)) return null
        if (Regex("""/#[a-z0-9]+$""", RegexOption.IGNORE_CASE).containsMatchIn(url)) return null
        if (Regex("""rpmhub\.site|rpmvid\.com|vidrift\.net""", RegexOption.IGNORE_CASE).containsMatchIn(url)) return null
        return url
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

        val siteOrigin = siteBase()
        val rawBase = rawCatalogBase()

        val fetchedBundle = coroutineScope {
            val evDeferred = async { fetchEvDomain(rawBase) }
            val subsDeferred = async { fetchWatchoutNativeSubs(rawBase, tmdbId, isTv, season, episode) }
            val candidatesDeferred = SERVERS.map { srv ->
                async { fetchWatchoutCandidate(rawBase, srv, tmdbId, isTv, season, episode) }
            }
            val evDomain = evDeferred.await()
            val subs = subsDeferred.await()
            val candidates = candidatesDeferred.awaitAll().filterNotNull().distinctBy { it.second }
            Triple(evDomain, candidates, subs)
        }
        val (evDomain, candidates, nativeSubs) = fetchedBundle
        if (candidates.isEmpty()) return@withContext emptyList()

        val seenUrls = java.util.Collections.synchronizedSet(HashSet<String>())
        val verifiedStreams = coroutineScope {
            candidates.map { (srv, rawUrl) ->
                async {
                    val stream = kotlinx.coroutines.withTimeoutOrNull(4_500L) {
                        verifyCandidateStream(srv, rawUrl, evDomain, siteOrigin, title, nativeSubs)
                    }
                    if (stream != null && seenUrls.add(stream.url)) {
                        onStreamFound(stream)
                    }
                    stream
                }
            }.awaitAll().filterNotNull()
        }.distinctBy { it.url }

        if (verifiedStreams.isNotEmpty()) {
            Log.i(TAG, "Resolved ${verifiedStreams.size} stream(s) for tmdb=$tmdbId from NetOut")
        }
        verifiedStreams
    }

    private fun fetchEvDomain(rawBase: String): String {
        val now = System.currentTimeMillis()
        cachedEvDomain?.takeIf { now < cachedEvExpiresAtMs }?.let { return it }
        val fetched = runCatching {
            val req = Request.Builder()
                .url("$rawBase/evdomain.txt")
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val raw = resp.body?.string().orEmpty().trim()
                val uri = URI(raw)
                "${uri.scheme}://${uri.authority}".takeIf { uri.scheme.equals("https", true) || uri.scheme.equals("http", true) }
            }
        }.getOrNull() ?: DEFAULT_EV_DOMAIN
        cachedEvDomain = fetched
        cachedEvExpiresAtMs = now + 5 * 60_000L
        return fetched
    }

    private fun fetchWatchoutCandidate(
        rawBase: String,
        srv: WatchoutServer,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): Pair<WatchoutServer, String>? {
        val sNum = season.coerceAtLeast(1)
        val eNum = episode.coerceAtLeast(1)
        val urlsToTry = when {
            srv.directManifest && !isTv -> listOf(
                "$rawBase/${srv.key}/movie/$tmdbId/master.m3u8",
                "${rawCdnBase()}/movie/$tmdbId/master.m3u8"
            )
            srv.directManifest && isTv -> listOf(
                "$rawBase/${srv.key}/tv/$tmdbId/S$sNum/master.m3u8",
                "${rawCdnBase()}/$tmdbId/$sNum/$eNum/master.m3u8"
            )
            !isTv -> listOf("$rawBase/${srv.key}/movie/$tmdbId")
            else -> listOf("$rawBase/${srv.key}/tv/$tmdbId/S$sNum.json")
        }
        for (url in urlsToTry) {
            val found = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string().orEmpty()
                    if (srv.directManifest) {
                        if (body.contains("#EXTM3U")) srv to url else null
                    } else {
                        extractWatchoutCandidateUrl(body, isTv, episode)?.let { srv to it }
                    }
                }
            }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    private suspend fun verifyCandidateStream(
        srv: WatchoutServer,
        rawUrl: String,
        evDomain: String,
        siteOrigin: String,
        title: String,
        subs: List<SubtitleItem>
    ): StreamItem? {
        val isHls3 = rawUrl.contains("/hls3/")
        val targetUrl = if (isHls3) applyEvDomain(rawUrl, evDomain) else rawUrl
        val isDirectMp4 = Regex("""\.(mp4|mkv|webm)(\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(targetUrl)

        if (isDirectMp4) {
            val headers = buildWatchoutHeaders(targetUrl, srv.key, siteOrigin)
            if (!isRangeReachable(targetUrl, headers)) return null
            return StreamItem(
                url = targetUrl,
                headers = headers,
                mediaType = StreamMediaType.PROGRESSIVE,
                mimeType = MimeTypes.VIDEO_MP4,
                title = title,
                subtitles = subs,
                providerId = "netout",
                providerName = "NetOut",
                serverName = "NetOut ${srv.label}",
                qualityBadge = "1080p",
                audioInfo = AudioLanguageDetector.buildAudioBadge(listOf("en"), ""),
                audioLanguages = listOf("en"),
                isMultiAudio = false,
                isDirectFile = true
            )
        }

        var activeUrl = targetUrl
        var headers = buildWatchoutHeaders(activeUrl, srv.key, siteOrigin)
        var masterText = fetchTextIfOk(activeUrl, headers)
        if (masterText == null && isHls3 && targetUrl != rawUrl) {
            activeUrl = rawUrl
            headers = buildWatchoutHeaders(activeUrl, srv.key, siteOrigin)
            masterText = fetchTextIfOk(activeUrl, headers)
        }
        val playlist = masterText ?: return null
        if (!playlist.contains("#EXTM3U")) return null

        val langs = parseAudioLanguagesFromMaster(playlist)
        val badge = AudioLanguageDetector.buildAudioBadge(langs, "")
        val quality = parseMaxQualityFromMaster(playlist)

        return StreamItem(
            url = activeUrl,
            headers = headers,
            mediaType = StreamMediaType.HLS,
            mimeType = MimeTypes.APPLICATION_M3U8,
            title = title,
            subtitles = subs,
            providerId = "netout",
            providerName = "NetOut",
            serverName = "NetOut ${srv.label}",
            qualityBadge = quality,
            audioInfo = badge,
            audioLanguages = langs,
            isMultiAudio = langs.size > 1,
            isDirectFile = false
        )
    }

    private fun fetchWatchoutNativeSubs(
        rawBase: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<SubtitleItem> {
        val url = if (!isTv) {
            "$rawBase/sub/movie/$tmdbId/subtitles.json"
        } else {
            "$rawBase/sub/tv/$tmdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}/subtitles.json"
        }
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val root = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                val map = root.getAsJsonObject("subtitles") ?: return@use emptyList()
                map.entrySet().mapNotNull { (langKey, valEl) ->
                    val subUrl = valEl.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    if (!subUrl.startsWith("http", true)) return@mapNotNull null
                    SubtitleItem(
                        url = subUrl,
                        language = langKey.lowercase(Locale.US).take(16),
                        label = langKey.replaceFirstChar { it.uppercaseChar() },
                        mimeType = if (subUrl.contains(".srt", true)) MimeTypes.APPLICATION_SUBRIP else MimeTypes.TEXT_VTT,
                        source = SubtitleSource.SERVER
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun fetchTextIfOk(url: String, headers: Map<String, String>): String? =
        suspendCancellableCoroutine { cont ->
            val builder = Request.Builder().url(url)
            headers.forEach { (k, v) -> builder.header(k, v) }
            val call = client.newCall(builder.build())
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val body = response.use { resp ->
                        if (!resp.isSuccessful) null else resp.body?.string()
                    }
                    if (cont.isActive) cont.resume(body)
                }
            })
        }

    private suspend fun isRangeReachable(url: String, headers: Map<String, String>): Boolean =
        suspendCancellableCoroutine { cont ->
            val builder = Request.Builder().url(url).header("Range", "bytes=0-63")
            headers.forEach { (k, v) -> builder.header(k, v) }
            val call = client.newCall(builder.build())
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(false)
                }

                override fun onResponse(call: Call, response: Response) {
                    val ok = response.use { resp ->
                        (resp.isSuccessful || resp.code == 206) &&
                            !resp.header("Content-Type").orEmpty().contains("text/html", true)
                    }
                    if (cont.isActive) cont.resume(ok)
                }
            })
        }
}
