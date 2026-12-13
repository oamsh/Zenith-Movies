package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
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
import org.jsoup.Jsoup
import java.net.URI
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Resolves Buzzheavier HTMX download endpoints (mirroring `vega-providers/extractors/buzzheavier.ts`).
 */
internal object BuzzheavierExtractor {

    private const val TAG = "BuzzheavierExtractor"

    data class Result(val url: String, val headers: Map<String, String>)

    suspend fun extract(
        link: String,
        userAgent: String,
        noRedirectClient: OkHttpClient
    ): Result? = withContext(Dispatchers.IO) {
        try {
            val rawUri = URI(link)
            val cleanPath = rawUri.rawPath.orEmpty().replace(Regex("/download/?$"), "")
            val origin = "${rawUri.scheme}://${rawUri.authority}"
            val pageUrl = "$origin${cleanPath.ifBlank { "/" }}${rawUri.rawQuery?.let { "?$it" }.orEmpty()}"

            val pageReq = Request.Builder()
                .url(pageUrl)
                .header("User-Agent", userAgent)
                .header("Referer", "$origin/")
                .build()

            var html = ""
            var cookieHeader = ""
            noRedirectClient.newCall(pageReq).execute().use { resp ->
                if (!resp.isSuccessful && resp.code !in 300..399) return@withContext null
                cookieHeader = resp.headers("Set-Cookie")
                    .mapNotNull { it.substringBefore(';').trim().takeIf { kv -> kv.contains('=') } }
                    .joinToString("; ")
                html = resp.body?.string().orEmpty()
            }

            val hxGetPath = Jsoup.parse(html, pageUrl).select("a.download-btn").attr("hx-get").trim()
            if (hxGetPath.isBlank()) return@withContext null

            val headUrl = URL(URL(pageUrl), hxGetPath).toString()
            val headReq = Request.Builder()
                .url(headUrl)
                .head()
                .header("User-Agent", userAgent)
                .header("Referer", pageUrl)
                .header("HX-Request", "true")
                .header("HX-Current-URL", pageUrl)
                .apply {
                    if (cookieHeader.isNotBlank()) header("Cookie", cookieHeader)
                }
                .build()

            val target = noRedirectClient.newCall(headReq).execute().use { resp ->
                resp.header("hx-redirect") ?: resp.header("location")
            } ?: return@withContext null

            val mediaUrl = URL(URL(pageUrl), target)
            if (mediaUrl.protocol != "http" && mediaUrl.protocol != "https") return@withContext null

            Result(
                url = mediaUrl.toString(),
                headers = mapOf(
                    "User-Agent" to userAgent,
                    "Referer" to pageUrl
                )
            )
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "Buzzheavier extraction failed: ${e.message}") }
            null
        }
    }
}

/**
 * Resolves Transfer.it files backed by the Mega CS API (mirroring `vega-providers/extractors/transferit.ts`).
 */
internal object TransferItExtractor {

    private const val JSON_MIME = "application/json"

    suspend fun extract(
        transferId: String,
        userAgent: String,
        client: OkHttpClient,
        apiBaseUrl: String = "https://g.api.mega.co.nz"
    ): String? = withContext(Dispatchers.IO) {
        if (transferId.isBlank()) return@withContext null
        try {
            val megaApiUrl = "${apiBaseUrl.trimEnd('/')}/cs?x=$transferId&bc=1"

            val listPayload = JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("a", "f")
                    addProperty("c", 1)
                    addProperty("r", 1)
                })
            }.toString()

            val listBody = postJson(client, megaApiUrl, listPayload, userAgent) ?: return@withContext null
            val fileHandle = parseFirstFileHandle(listBody) ?: return@withContext null

            val dlPayload = JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("a", "g")
                    addProperty("n", fileHandle)
                    addProperty("pt", 1)
                    addProperty("g", 1)
                    addProperty("ssl", 1)
                })
            }.toString()

            val dlBody = postJson(client, megaApiUrl, dlPayload, userAgent) ?: return@withContext null
            parseDownloadUrl(dlBody)
        } catch (_: Exception) {
            null
        }
    }

    private fun postJson(client: OkHttpClient, url: String, jsonBody: String, userAgent: String): String? {
        val req = Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody(JSON_MIME.toMediaType()))
            .header("Content-Type", JSON_MIME)
            .header("User-Agent", userAgent)
            .build()
        return client.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    }

    internal fun parseFirstFileHandle(jsonBody: String): String? {
        val arr = runCatching { JsonParser.parseString(jsonBody).asJsonArray }.getOrNull() ?: return null
        val files = arr.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject?.getAsJsonArray("f") ?: return null
        for (elem in files) {
            if (!elem.isJsonObject) continue
            val node = elem.asJsonObject
            val t = node.get("t")?.takeIf { it.isJsonPrimitive }?.asInt ?: -1
            val h = node.get("h")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (t == 0 && h.isNotBlank()) return h
        }
        return null
    }

    internal fun parseDownloadUrl(jsonBody: String): String? {
        val arr = runCatching { JsonParser.parseString(jsonBody).asJsonArray }.getOrNull() ?: return null
        val gUrl = arr.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            ?.get("g")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        return if (gUrl.isNotBlank()) "${gUrl.trimEnd('/')}/video.mp4" else null
    }
}

/**
 * Resolves `vegadrive` / `one.vegadrive` shares across Buzzheavier, Gofile, Pixeldrain, and Transfer.it
 * (mirroring `vega-providers/extractors/vegadrive.ts`).
 */
internal object VegadriveExtractor {

    private const val TAG = "VegadriveExtractor"
    private const val MAX_MIRROR_REDIRECTS = 8
    private val SHARE_ID_REGEX = Regex("""/s/([a-zA-Z0-9]+)""")
    private val PIXELDRAIN_ID_REGEX = Regex("""/(?:u|file)/([a-zA-Z0-9_-]+)""")
    private val GOFILE_ID_REGEX = Regex("""/d/([a-zA-Z0-9]+)""")
    private val TRANSFERIT_ID_REGEX = Regex("""/t/([a-zA-Z0-9_-]+)""")
    private val TARGET_PROVIDERS = listOf("pixeldrain", "buzzheavier", "transferit", "gofile")

    private val noRedirectClient: OkHttpClient by lazy {
        NetworkClient.buildBaseClient()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    suspend fun extract(
        vegadriveUrl: String,
        candidate: VegaMoviesProvider.VegaReleaseCandidate,
        audioBadge: String,
        detectedLangs: List<String>,
        isMulti: Boolean,
        userAgent: String,
        clientOverride: OkHttpClient? = null,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        val shareId = SHARE_ID_REGEX.find(vegadriveUrl)?.groupValues?.getOrNull(1)
            ?: return@withContext emptyList()
        val client = clientOverride ?: noRedirectClient

        try {
            val (finalUrl, cookieHeader) = resolveRedirectsCollectingCookies(client, vegadriveUrl, userAgent)
                ?: return@withContext emptyList()
            val finalUri = URI(finalUrl)
            val vdBase = "${finalUri.scheme}://${finalUri.authority}"

            val baseHeaders = mutableMapOf(
                "User-Agent" to userAgent,
                "Referer" to finalUrl
            )
            if (cookieHeader.isNotBlank()) {
                baseHeaders["Cookie"] = cookieHeader
            }

            supervisorScope {
                TARGET_PROVIDERS.map { hostProvider ->
                    async {
                        val resolved = resolveSingleProvider(
                            client = client,
                            vdBase = vdBase,
                            shareId = shareId,
                            hostProvider = hostProvider,
                            reqHeaders = baseHeaders,
                            candidate = candidate,
                            audioBadge = audioBadge,
                            detectedLangs = detectedLangs,
                            isMulti = isMulti,
                            userAgent = userAgent
                        )
                        if (resolved != null) {
                            onStreamFound(resolved)
                        }
                        resolved
                    }
                }.awaitAll().filterNotNull()
            }
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "VegaDrive extraction failed for $vegadriveUrl: ${e.message}") }
            emptyList()
        }
    }

    private fun resolveRedirectsCollectingCookies(
        client: OkHttpClient,
        startUrl: String,
        userAgent: String
    ): Pair<String, String>? {
        var currentUrl = startUrl
        val cookieMap = LinkedHashMap<String, String>()

        for (hop in 0..MAX_MIRROR_REDIRECTS) {
            val req = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", userAgent)
                .header("Referer", startUrl)
                .apply {
                    if (cookieMap.isNotEmpty()) {
                        header("Cookie", cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" })
                    }
                }
                .build()

            client.newCall(req).execute().use { resp ->
                resp.headers("Set-Cookie").forEach { rawCookie ->
                    val nv = rawCookie.substringBefore(';').trim()
                    val eq = nv.indexOf('=')
                    if (eq > 0) cookieMap[nv.substring(0, eq)] = nv.substring(eq + 1)
                }
                val location = resp.header("location") ?: resp.header("Location")
                if (resp.code in listOf(301, 302, 303, 307, 308) && !location.isNullOrBlank()) {
                    if (hop >= MAX_MIRROR_REDIRECTS) return null
                    val nextUrl = URL(URL(currentUrl), location)
                    if (nextUrl.protocol != "http" && nextUrl.protocol != "https") return null
                    currentUrl = nextUrl.toString()
                } else if (resp.isSuccessful || resp.code in 300..399) {
                    val cookieStr = cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
                    return currentUrl to cookieStr
                } else {
                    return null
                }
            }
        }
        return null
    }

    private suspend fun resolveSingleProvider(
        client: OkHttpClient,
        vdBase: String,
        shareId: String,
        hostProvider: String,
        reqHeaders: Map<String, String>,
        candidate: VegaMoviesProvider.VegaReleaseCandidate,
        audioBadge: String,
        detectedLangs: List<String>,
        isMulti: Boolean,
        userAgent: String
    ): StreamItem? {
        return try {
            val dUrl = "$vdBase/d/$shareId/$hostProvider"
            var targetLoc = fetchRedirectLocation(client, dUrl, reqHeaders) ?: return null
            if (targetLoc.startsWith("/")) {
                targetLoc = "$vdBase$targetLoc"
            }

            if (targetLoc.contains("__vega_bridge")) {
                val bridged = fetchRedirectLocation(client, targetLoc, reqHeaders) ?: return null
                targetLoc = if (bridged.startsWith("/")) "$vdBase$bridged" else bridged
            }

            when (hostProvider) {
                "buzzheavier" -> {
                    val bh = BuzzheavierExtractor.extract(targetLoc, userAgent, client) ?: return null
                    buildStreamItem(
                        url = bh.url,
                        headers = bh.headers,
                        serverName = "Buzzheavier",
                        mimeType = if (bh.url.contains(".mp4", true)) MimeTypes.VIDEO_MP4 else MimeTypes.VIDEO_MATROSKA,
                        candidate = candidate,
                        audioBadge = audioBadge,
                        detectedLangs = detectedLangs,
                        isMulti = isMulti
                    )
                }
                "pixeldrain" -> {
                    val pxId = PIXELDRAIN_ID_REGEX.find(targetLoc)?.groupValues?.getOrNull(1) ?: return null
                    val pxOrigin = runCatching {
                        val u = java.net.URI(targetLoc)
                        if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) "${u.scheme}://${u.host}" else null
                    }.getOrNull() ?: "https://pixeldrain.com"
                    buildStreamItem(
                        url = "$pxOrigin/api/file/$pxId?download",
                        headers = emptyMap(),
                        serverName = "Pixeldrain",
                        mimeType = MimeTypes.VIDEO_MP4,
                        candidate = candidate,
                        audioBadge = audioBadge,
                        detectedLangs = detectedLangs,
                        isMulti = isMulti
                    )
                }
                "gofile" -> {
                    val gfId = GOFILE_ID_REGEX.find(targetLoc)?.groupValues?.getOrNull(1) ?: return null
                    val gf = GofileExtractor.extract(gfId) ?: return null
                    buildStreamItem(
                        url = gf.link,
                        headers = gf.headers,
                        serverName = "Gofile",
                        mimeType = MimeTypes.VIDEO_MP4,
                        candidate = candidate,
                        audioBadge = audioBadge,
                        detectedLangs = detectedLangs,
                        isMulti = isMulti
                    )
                }
                "transferit" -> {
                    val trId = TRANSFERIT_ID_REGEX.find(targetLoc)?.groupValues?.getOrNull(1) ?: return null
                    val ddl = TransferItExtractor.extract(trId, userAgent, client) ?: return null
                    buildStreamItem(
                        url = ddl,
                        headers = emptyMap(),
                        serverName = "Transfer.it",
                        mimeType = MimeTypes.VIDEO_MP4,
                        candidate = candidate,
                        audioBadge = audioBadge,
                        detectedLangs = detectedLangs,
                        isMulti = isMulti
                    )
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchRedirectLocation(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>
    ): String? {
        val req = Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        return client.newCall(req).execute().use { resp ->
            resp.header("location") ?: resp.header("Location")
        }?.takeIf { it.isNotBlank() }
    }

    private fun buildStreamItem(
        url: String,
        headers: Map<String, String>,
        serverName: String,
        mimeType: String,
        candidate: VegaMoviesProvider.VegaReleaseCandidate,
        audioBadge: String,
        detectedLangs: List<String>,
        isMulti: Boolean
    ): StreamItem = StreamItem(
        url = url,
        headers = headers,
        mediaType = StreamMediaType.PROGRESSIVE,
        mimeType = mimeType,
        title = candidate.fullTitle,
        providerId = "vegamovies",
        providerName = "VegaMovies",
        serverName = serverName,
        qualityBadge = candidate.qualityBadge,
        audioInfo = audioBadge,
        audioLanguages = detectedLangs,
        isMultiAudio = isMulti,
        isDirectFile = true
    )
}
