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
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Movy Provider (`movy.sx` / `api.wecollege.net`):
 * Direct JSON API across 17 regional CDN servers (`Miami`, `Chicago`, `Delhi`, etc.)
 * using `mvm1` stream-cipher decryption, streaming adaptive HLS / DASH / MP4 URLs
 * with multi-audio dubs and sidecar subtitles.
 */
object MovyProvider {

    private const val TAG = "MovyProvider"
    private const val DEFAULT_SITE_BASE = "https://www.movy.sx"
    private const val DEFAULT_API_BASE = "https://api.wecollege.net"
    private val MAGIC_HEADER = byteArrayOf(109, 118, 109, 49) // "mvm1"

    private data class MovyServer(
        val name: String,
        val endpoint: String,
        val dubbedLanguage: String? = null,
        val extraParams: Map<String, String> = emptyMap()
    )

    private val SERVERS = listOf(
        MovyServer("Miami", "miami"),
        MovyServer("Boise", "boise"),
        MovyServer("Chicago", "chicago"),
        MovyServer("Delhi", "delhi", dubbedLanguage = "hi"),
        MovyServer("Nashville", "nashville"),
        MovyServer("Phoenix", "phoenix"),
        MovyServer("Dallas", "dallas"),
        MovyServer("Seattle", "seattle"),
        MovyServer("Oakland", "oakland"),
        MovyServer("Vegas", "vegas"),
        MovyServer("Reno", "reno"),
        MovyServer("Portland", "portland"),
        MovyServer("Austin", "austin"),
        MovyServer("Paris", "paris", dubbedLanguage = "fr"),
        MovyServer("Berlin", "berlin", dubbedLanguage = "de", extraParams = mapOf("language" to "german")),
        MovyServer("Munich", "munich", dubbedLanguage = "de", extraParams = mapOf("language" to "german")),
        MovyServer("Cancun", "cancun", dubbedLanguage = "es")
    )

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, year: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        extractionOverrideForTest = null
    }

    private val client by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private fun siteBase(): String =
        ProviderCloudSupport.getDynamicUrl("movy", DEFAULT_SITE_BASE).trimEnd('/')

    private fun apiBase(): String =
        ProviderCloudSupport.getDynamicUrl("movy_api", DEFAULT_API_BASE).trimEnd('/')

    private fun mixMurmur(v: Long): Long {
        var e = v and 0xFFFF_FFFFL
        e = e xor (e ushr 16)
        e = (e * 0x85EB_CA6BL) and 0xFFFF_FFFFL
        e = e xor (e ushr 13)
        e = (e * 0xC2B2_AE35L) and 0xFFFF_FFFFL
        return (e xor (e ushr 16)) and 0xFFFF_FFFFL
    }

    private fun rotateLeft(v: Long, shift: Int): Long {
        val e = v and 0xFFFF_FFFFL
        val a = shift and 31
        return if (a == 0) e else ((e shl a) or (e ushr (32 - a))) and 0xFFFF_FFFFL
    }

    internal fun decryptMvm1Payload(cipherText: String, seed: String, tmdbId: Int): String {
        val padded = buildString {
            append(cipherText.trim().replace('-', '+').replace('_', '/'))
            while (length % 4 != 0) append('=')
        }
        val encryptedBytes = Base64.getDecoder().decode(padded)
        val totalLen = encryptedBytes.size
        require(totalLen > MAGIC_HEADER.size) { "Payload too short" }

        var fnvHash = 0x811C_9DC5L
        for (ch in seed) {
            fnvHash = ((fnvHash xor (ch.code.toLong() and 0xFFFFL)) * 0x0100_0193L) and 0xFFFF_FFFFL
        }

        val tmdbUnsigned = tmdbId.toLong() and 0xFFFF_FFFFL
        var n = mixMurmur(mixMurmur(fnvHash) xor mixMurmur((tmdbUnsigned xor 0x9E37_79B9L) and 0xFFFF_FFFFL))
        val fnvDebug = fnvHash

        val stateVector = LongArray(61)
        val assigned = BooleanArray(61)
        for (e in 0 until 8) {
            val a = (n % 61L).toInt()
            n = rotateLeft((n + 0x9E37_79B9L) and 0xFFFF_FFFFL, 7 + (7 and e))
            stateVector[a] = n xor mixMurmur(n)
            assigned[a] = true
            n = mixMurmur((n + a.toLong()) and 0xFFFF_FFFFL)
        }
        val nDebug = n
        var acc = mixMurmur(0xA5A5_A5A5L xor n)
        val acc0Debug = acc

        val keystream = ByteArray(totalLen)
        var step = 0
        var pos = 0
        while (pos < totalLen) {
            val lIdx = (acc % 61L).toInt()
            val inN = if (assigned[lIdx]) -1L and 0xFFFF_FFFFL else 0L
            val rVal = stateVector[lIdx] and 0xFFFF_FFFFL
            val cVal = (0x9E37_79B9L * (step.toLong() + 1L)) and 0xFFFF_FFFFL
            val s = rVal xor cVal
            val t = acc
            val bValRaw = (t xor s) or (t and s and inN)
            val rot1 = rotateLeft((bValRaw + acc) and 0xFFFF_FFFFL, lIdx and 31)
            val rot2 = rotateLeft(acc, (lIdx * 7) and 31)
            acc = mixMurmur(((rot1 xor rot2) + 0x9E37_79B9L) and 0xFFFF_FFFFL)
            stateVector[lIdx] = acc
            assigned[lIdx] = true
            step++

            val word = acc
            keystream[pos++] = (word and 0xFFL).toByte()
            if (pos < totalLen) keystream[pos++] = ((word ushr 8) and 0xFFL).toByte()
            if (pos < totalLen) keystream[pos++] = ((word ushr 16) and 0xFFL).toByte()
            if (pos < totalLen) keystream[pos++] = ((word ushr 24) and 0xFFL).toByte()
        }

        val decrypted = ByteArray(totalLen)
        for (i in 0 until totalLen) {
            decrypted[i] = (encryptedBytes[i].toInt() xor keystream[i].toInt()).toByte()
        }
        for (m in MAGIC_HEADER.indices) {
            require(decrypted[m] == MAGIC_HEADER[m]) {
                "Movy mvm1 mismatch: fnv=${fnvDebug.toString(16)} n=${nDebug.toString(16)} acc0=${acc0Debug.toString(16)} got=${decrypted.take(4).map { it.toInt() and 0xFF }}"
            }
        }
        return String(decrypted, MAGIC_HEADER.size, totalLen - MAGIC_HEADER.size, Charsets.UTF_8)
    }

    internal fun parseDecryptedSources(
        jsonText: String,
        serverName: String,
        dubbedLang: String?,
        title: String,
        siteOrigin: String
    ): List<StreamItem> {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return emptyList()
        val rawSources = root.getAsJsonArray("sources") ?: return emptyList()

        val subs = root.getAsJsonArray("subtitles")?.mapNotNull { el ->
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val url = obj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (!url.startsWith("http", true)) return@mapNotNull null
            val langLabel = (obj.get("language") ?: obj.get("lang"))?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                .ifBlank { "English" }
            SubtitleItem(
                url = url,
                language = langLabel.lowercase(Locale.US).take(16),
                label = langLabel,
                mimeType = if (url.contains(".srt", true)) MimeTypes.APPLICATION_SUBRIP else MimeTypes.TEXT_VTT,
                source = SubtitleSource.SERVER
            )
        }?.distinctBy { it.url }.orEmpty()

        val extraHeaders = buildMap<String, String> {
            put("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
            put("Origin", siteOrigin)
            put("Referer", "$siteOrigin/")
            root.getAsJsonObject("headers")?.entrySet()?.forEach { (k, v) ->
                if (!v.isJsonNull && v.isJsonPrimitive) put(k, v.asString)
            }
        }

        val out = ArrayList<StreamItem>(rawSources.size())
        for (el in rawSources) {
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val srcUrl = obj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (!srcUrl.startsWith("http", true)) continue

            val srcHeaders = extraHeaders.toMutableMap().apply {
                obj.getAsJsonObject("headers")?.entrySet()?.forEach { (k, v) ->
                    if (!v.isJsonNull && v.isJsonPrimitive) put(k, v.asString)
                }
            }

            val rawAudio = buildString {
                obj.get("audio")?.takeIf { !it.isJsonNull }?.asString?.let { append(it).append(' ') }
                root.get("audio")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.let { append(it).append(' ') }
                root.get("language")?.takeIf { !it.isJsonNull }?.asString?.let { append(it).append(' ') }
                dubbedLang?.let { append(it) }
            }
            val detected = AudioLanguageDetector.detectLanguagesFromText(rawAudio.ifBlank { "en" })
            val isMulti = rawAudio.contains("multi", true) || detected.size > 1
            val audioBadge = AudioLanguageDetector.buildAudioBadge(detected, rawAudio)

            val rawFmt = (obj.get("format") ?: obj.get("type") ?: root.get("format"))
                ?.takeIf { !it.isJsonNull }?.asString.orEmpty().lowercase(Locale.US)
            val isDash = rawFmt == "dash" || rawFmt == "mpd" || srcUrl.contains(".mpd", true)
            val isHls = !isDash && (rawFmt == "hls" || rawFmt == "m3u8" || srcUrl.contains(".m3u8", true) || srcUrl.contains("/hls", true))

            val qualityRaw = obj.get("quality")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val qualityBadge = if (qualityRaw.isBlank() || qualityRaw.equals("auto", true)) "1080p"
            else ProviderCloudSupport.normalizeQualityBadge(qualityRaw)

            out.add(
                StreamItem(
                    url = srcUrl,
                    headers = srcHeaders,
                    mediaType = when {
                        isDash -> StreamMediaType.DASH
                        isHls -> StreamMediaType.HLS
                        else -> StreamMediaType.PROGRESSIVE
                    },
                    mimeType = when {
                        isDash -> MimeTypes.APPLICATION_MPD
                        isHls -> MimeTypes.APPLICATION_M3U8
                        else -> MimeTypes.VIDEO_MP4
                    },
                    title = title,
                    subtitles = subs,
                    providerId = "movy",
                    providerName = "Movy",
                    serverName = "Movy $serverName",
                    qualityBadge = qualityBadge,
                    audioInfo = audioBadge,
                    audioLanguages = detected,
                    isMultiAudio = isMulti,
                    isDirectFile = !isDash && !isHls
                )
            )
        }
        return out
    }

    suspend fun extractStreams(
        tmdbId: Int,
        title: String,
        year: String,
        imdbId: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (tmdbId <= 0) return@withContext emptyList()
        extractionOverrideForTest?.let { override ->
            val mocked = override(tmdbId, title, year, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        val api = apiBase()
        val origin = siteBase()
        val seed = fetchSeed(api, origin, tmdbId) ?: run {
            Log.w(TAG, "Movy fetchSeed returned null for tmdb=$tmdbId")
            return@withContext emptyList()
        }

        val foundCount = AtomicInteger(0)
        val collected = coroutineScope {
            SERVERS.map { server ->
                async {
                    if (foundCount.get() >= 4) return@async emptyList()
                    val items = queryServer(api, origin, server, seed, tmdbId, title, year, imdbId, isTv, season, episode)
                    val reachable = items.filter { isPlayableEndpoint(it) }
                    if (reachable.isNotEmpty()) {
                        foundCount.addAndGet(reachable.size)
                        reachable.forEach(onStreamFound)
                    }
                    reachable
                }
            }.awaitAll().flatten()
        }.distinctBy { it.url }

        if (collected.isNotEmpty()) {
            Log.i(TAG, "Resolved ${collected.size} stream(s) for tmdb=$tmdbId from Movy")
        }
        collected
    }

    private fun applyApiHeaders(builder: Request.Builder, origin: String): Request.Builder =
        builder
            .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Origin", origin)
            .header("Referer", "$origin/")

    private fun fetchSeed(api: String, origin: String, tmdbId: Int): String? {
        return runCatching {
            val req = applyApiHeaders(Request.Builder().url("$api/seed?mediaId=$tmdbId"), origin).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "fetchSeed HTTP ${resp.code} from $api")
                    return@use null
                }
                val obj = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                obj.get("seed")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotBlank() }
            }
        }.onFailure { Log.w(TAG, "fetchSeed failed: ${it.message}") }.getOrNull()
    }

    private fun queryServer(
        api: String,
        origin: String,
        server: MovyServer,
        seed: String,
        tmdbId: Int,
        title: String,
        year: String,
        imdbId: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<StreamItem> {
        return runCatching {
            val params = LinkedHashMap<String, String>()
            if (title.isNotBlank()) params["title"] = title
            params["mediaType"] = if (isTv) "tv" else "movie"
            if (year.isNotBlank()) params["year"] = year.take(4)
            params["tmdbId"] = tmdbId.toString()
            if (imdbId.startsWith("tt", true)) params["imdbId"] = imdbId
            if (isTv) {
                val s = season.coerceAtLeast(1).toString()
                val e = episode.coerceAtLeast(1).toString()
                params["seasonId"] = s
                params["episodeId"] = e
                params["season"] = s
                params["episode"] = e
            }
            server.extraParams.forEach { (k, v) -> params[k] = v }
            params["enc"] = "2"
            params["seed"] = seed

            val query = params.entries.joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
            val req = applyApiHeaders(
                Request.Builder().url("$api/${server.endpoint}/sources?$query"),
                origin
            ).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    if (server.endpoint == "miami") Log.w(TAG, "queryServer(${server.endpoint}) HTTP ${resp.code}")
                    return@use emptyList()
                }
                val cipher = resp.body?.string().orEmpty()
                if (cipher.isBlank()) return@use emptyList()
                val decrypted = decryptMvm1Payload(cipher, seed, tmdbId)
                parseDecryptedSources(decrypted, server.name, server.dubbedLanguage, title, origin)
            }
        }.onFailure {
            if (server.endpoint == "miami") Log.w(TAG, "queryServer(${server.endpoint}) err: ${it.message}")
        }.getOrDefault(emptyList())
    }

    private fun isPlayableEndpoint(item: StreamItem): Boolean {
        return runCatching {
            val builder = Request.Builder().url(item.url)
            item.headers.forEach { (k, v) -> builder.header(k, v) }
            if (item.mediaType == StreamMediaType.PROGRESSIVE) {
                builder.header("Range", "bytes=0-63")
            }
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) return@use false
                val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                if (ct.contains("text/html")) return@use false
                if (item.mediaType == StreamMediaType.HLS) {
                    return@use resp.body?.string().orEmpty().contains("#EXTM3U")
                }
                true
            }
        }.getOrDefault(false)
    }
}
