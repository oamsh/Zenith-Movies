package com.oam.zenithmovies.data.provider

import androidx.media3.common.MimeTypes
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import com.oam.zenithmovies.streaming.player.AudioLanguageDetector
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.Locale

/**
 * Shared HTTP fetch, HLS master/variant manifest parser, and subtitle deduplication helper used by
 * direct API providers (e.g., [ZxcStreamProvider]).
 */
internal object HlsManifestInspectHelper {

    private val STREAM_INF_REGEX = Regex("""#EXT-X-STREAM-INF:([^\r\n]+)[\r\n]+([^\r\n#]+)""")
    private val MEDIA_LINE_REGEX = Regex("""#EXT-X-MEDIA:([^\r\n]+)""")
    private val ATTR_REGEX = Regex("""([A-Z0-9-]+)=("([^"]*)"|([^,\s]+))""")
    private val RESOLUTION_REGEX = Regex("""(\d{3,4})x(\d{3,4})""")
    private val BANDWIDTH_REGEX = Regex("""\bBANDWIDTH=(\d+)""")
    private val MAP_LINE_REGEX = Regex("""#EXT-X-MAP:([^\r\n]+)""")
    private val URI_ATTR_REGEX = Regex("""URI="([^"]+)"""")
    private val BYTERANGE_ATTR_REGEX = Regex("""BYTERANGE="(\d+)@(\d+)"""")
    private val BYTERANGE_TAG_REGEX = Regex("""#EXT-X-BYTERANGE:(\d+)@(\d+)""")
    private val HTML_ERROR_REGEX = Regex("""^\s*<!doctype|^\s*<html\b""", RegexOption.IGNORE_CASE)

    data class HttpPayload(
        val code: Int,
        val body: String,
        val rawBytes: ByteArray = ByteArray(0),
        val contentType: String = "",
        val finalUrl: String = "",
        val headers: Map<String, String> = emptyMap()
    )

    data class HlsVariant(
        val width: Int,
        val height: Int,
        val bandwidth: Long,
        val qualityLabel: String,
        val playlistUrl: String
    )

    data class MasterManifestInfo(
        val isMaster: Boolean,
        val variants: List<HlsVariant>,
        val hasSeparateAudioMedia: Boolean,
        val audioLanguages: List<String>,
        val embeddedSubtitles: List<SubtitleItem>
    )

    data class ProbeTarget(
        val url: String,
        val rangeHeader: String
    )

    fun resolveRelativeUri(rawUri: String, baseUrl: String): String {
        val trimmed = rawUri.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        return runCatching { URI(baseUrl).resolve(trimmed).toString() }.getOrDefault(trimmed)
    }

    fun parseAttributes(attrLine: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (match in ATTR_REGEX.findAll(attrLine)) {
            val key = match.groupValues[1].uppercase(Locale.US)
            val valStr = match.groupValues[3].ifEmpty { match.groupValues[4] }
            out[key] = valStr
        }
        return out
    }

    fun parseManifest(m3u: String, baseUrl: String): MasterManifestInfo {
        if (!m3u.contains("#EXTM3U")) {
            return MasterManifestInfo(
                isMaster = false,
                variants = emptyList(),
                hasSeparateAudioMedia = false,
                audioLanguages = emptyList(),
                embeddedSubtitles = emptyList()
            )
        }

        val audioLangs = LinkedHashSet<String>()
        var hasSeparateAudioUri = false
        val subs = ArrayList<SubtitleItem>()

        for (match in MEDIA_LINE_REGEX.findAll(m3u)) {
            val attrs = parseAttributes(match.groupValues[1])
            val type = attrs["TYPE"].orEmpty().uppercase(Locale.US)
            val rawLang = attrs["LANGUAGE"]?.takeIf { it.isNotBlank() }
                ?: attrs["NAME"]?.takeIf { it.isNotBlank() }
                ?: continue
            val uri = attrs["URI"]?.let { resolveRelativeUri(it, baseUrl) }.orEmpty()
            when (type) {
                "AUDIO" -> {
                    if (uri.startsWith("http", ignoreCase = true)) {
                        hasSeparateAudioUri = true
                    }
                    audioLangs.add(AudioLanguageDetector.normalizeLanguageCode(rawLang))
                }
                "SUBTITLES" -> {
                    val isSubtitlePlaylist = uri.contains(".m3u8", ignoreCase = true) ||
                        uri.contains("/Cffi-stream/m", ignoreCase = true)
                    if (uri.startsWith("http", ignoreCase = true) && !isSubtitlePlaylist) {
                        val label = attrs["NAME"]?.takeIf { it.isNotBlank() } ?: rawLang
                        subs.add(
                            SubtitleItem(
                                url = uri,
                                language = AudioLanguageDetector.normalizeLanguageCode(rawLang),
                                label = label,
                                mimeType = inferSubtitleMimeType(uri),
                                source = SubtitleSource.SERVER
                            )
                        )
                    }
                }
            }
        }

        val variants = STREAM_INF_REGEX.findAll(m3u).mapNotNull { match ->
            val attrLine = match.groupValues[1]
            val attrs = parseAttributes(attrLine)
            val rawUri = match.groupValues[2].trim()
            if (rawUri.isBlank()) return@mapNotNull null
            val resolvedUrl = resolveRelativeUri(rawUri, baseUrl)
            if (!resolvedUrl.startsWith("http", ignoreCase = true)) return@mapNotNull null

            val resMatch = attrs["RESOLUTION"]?.let { RESOLUTION_REGEX.find(it) }
            val width = resMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val height = resMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0
            val bandwidth = attrs["BANDWIDTH"]?.toLongOrNull()
                ?: BANDWIDTH_REGEX.find(attrLine)?.groupValues?.get(1)?.toLongOrNull()
                ?: 0L
            val quality = when {
                width > 0 || height > 0 -> FMoviesProvider.bucketResolution(width, height)
                !attrs["NAME"].isNullOrBlank() -> FMoviesProvider.normalizeQualityLabel(attrs["NAME"].orEmpty())
                else -> "Auto"
            }
            HlsVariant(
                width = width,
                height = height,
                bandwidth = bandwidth,
                qualityLabel = quality,
                playlistUrl = resolvedUrl
            )
        }.sortedWith(
            compareByDescending<HlsVariant> { maxOf(it.width, it.height) }
                .thenByDescending { it.bandwidth }
        ).toList()

        return MasterManifestInfo(
            isMaster = variants.isNotEmpty(),
            variants = variants,
            hasSeparateAudioMedia = hasSeparateAudioUri,
            audioLanguages = audioLangs.toList(),
            embeddedSubtitles = subs.distinctBy { it.url }
        )
    }


    fun extractFirstProbeTarget(playlistBody: String, baseUrl: String): ProbeTarget? {
        val mapMatch = MAP_LINE_REGEX.find(playlistBody)
        if (mapMatch != null) {
            val mapAttrs = mapMatch.groupValues[1]
            val uriMatch = URI_ATTR_REGEX.find(mapAttrs)
            val mapUrl = uriMatch?.groupValues?.get(1)?.let { resolveRelativeUri(it, baseUrl) }.orEmpty()
            if (mapUrl.startsWith("http", ignoreCase = true)) {
                val rangeAttr = BYTERANGE_ATTR_REGEX.find(mapAttrs)
                val offset = rangeAttr?.groupValues?.get(2)?.toLongOrNull() ?: 0L
                return ProbeTarget(
                    url = mapUrl,
                    rangeHeader = "bytes=$offset-${offset + 127}"
                )
            }
        }

        val lines = playlistBody.lineSequence().map { it.trim() }.toList()
        var pendingOffset = 0L
        for (line in lines) {
            if (line.isBlank()) continue
            if (line.startsWith("#")) {
                val br = BYTERANGE_TAG_REGEX.find(line)
                if (br != null) {
                    pendingOffset = br.groupValues[2].toLongOrNull() ?: 0L
                }
                continue
            }
            val segUrl = resolveRelativeUri(line, baseUrl)
            if (segUrl.startsWith("http", ignoreCase = true)) {
                return ProbeTarget(
                    url = segUrl,
                    rangeHeader = "bytes=$pendingOffset-${pendingOffset + 127}"
                )
            }
        }
        return null
    }

    suspend fun probeHlsStreamPlayable(
        client: OkHttpClient,
        streamUrl: String,
        headers: Map<String, String>,
        allowWrappedImageContentType: Boolean = false
    ): MasterManifestInfo? {
        val firstRes = executeHttp(client, streamUrl, headers, timeoutMs = 5_500L, maxBodyBytes = 64 * 1024)
            ?: return null
        if (firstRes.code !in 200..299 || !firstRes.body.contains("#EXTM3U")) return null
        val effectiveFirstUrl = firstRes.finalUrl.ifBlank { streamUrl }
        val manifest = parseManifest(firstRes.body, effectiveFirstUrl)

        val childPlaylistBody: String
        val childPlaylistBaseUrl: String
        if (manifest.isMaster) {
            val childUrl = manifest.variants.firstOrNull()?.playlistUrl ?: return null
            val childRes = executeHttp(client, childUrl, headers, timeoutMs = 5_000L, maxBodyBytes = 32 * 1024)
                ?: return null
            if (childRes.code !in 200..299 || !childRes.body.contains("#EXTM3U")) return null
            childPlaylistBody = childRes.body
            childPlaylistBaseUrl = childRes.finalUrl.ifBlank { childUrl }
        } else {
            childPlaylistBody = firstRes.body
            childPlaylistBaseUrl = effectiveFirstUrl
        }

        val aesKeyUri = extractAes128KeyUri(childPlaylistBody, childPlaylistBaseUrl)
        if (aesKeyUri != null) {
            val keyRes = executeHttp(client, aesKeyUri, headers, timeoutMs = 4_000L, maxBodyBytes = 128)
                ?: return null
            if (keyRes.code !in 200..299 || keyRes.rawBytes.size < 16) return null
        }

        val probeTarget = extractFirstProbeTarget(childPlaylistBody, childPlaylistBaseUrl) ?: return null
        val probeHeaders = LinkedHashMap(headers).apply {
            put("Range", probeTarget.rangeHeader)
        }
        val segRes = executeHttp(client, probeTarget.url, probeHeaders, timeoutMs = 4_500L, maxBodyBytes = 2048)
            ?: return null
        if (segRes.code !in 200..399 || segRes.rawBytes.isEmpty()) return null
        val ct = segRes.contentType.lowercase(Locale.US)
        if (ct.contains("application/json") || ct.contains("text/html")) return null
        val headText = segRes.body.take(64).trimStart()
        if (headText.startsWith("{") || HTML_ERROR_REGEX.containsMatchIn(headText)) {
            return null
        }

        if (aesKeyUri == null && !allowWrappedImageContentType) {
            val isRealVideoBytes = isMpegTsOrIsobmffHeader(segRes.rawBytes)
            val isImageMagic = isImageMagicHeader(segRes.rawBytes)
            if (!isRealVideoBytes && (isImageMagic || ct.startsWith("image/"))) {
                return null
            }
        }
        return manifest
    }

    private fun extractAes128KeyUri(playlistBody: String, baseUrl: String): String? {
        for (rawLine in playlistBody.lineSequence()) {
            val line = rawLine.trim()
            if (!line.startsWith("#EXT-X-KEY:", ignoreCase = true)) continue
            val attrs = parseAttributes(line.substringAfter(':'))
            if (attrs["METHOD"].equals("AES-128", ignoreCase = true)) {
                val rawUri = attrs["URI"] ?: return null
                val resolved = resolveRelativeUri(rawUri, baseUrl)
                if (resolved.startsWith("http", ignoreCase = true)) return resolved
            }
        }
        return null
    }

    internal fun isMpegTsOrIsobmffHeader(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        if (bytes[0] == 0x47.toByte()) return true
        if (bytes.size >= 8) {
            val box = String(bytes, 4, 4, Charsets.US_ASCII)
            if (box == "ftyp" || box == "styp" || box == "moof" || box == "moov" || box == "sidx") {
                return true
            }
        }
        return false
    }

    internal fun isImageMagicHeader(bytes: ByteArray): Boolean {
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        ) {
            return true
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        ) {
            return true
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return true
        }
        return false
    }

    suspend fun probeProgressivePlayable(
        client: OkHttpClient,
        mediaUrl: String,
        headers: Map<String, String>
    ): Boolean {
        val probeHeaders = LinkedHashMap(headers).apply {
            put("Range", "bytes=0-127")
        }
        val res = executeHttp(client, mediaUrl, probeHeaders, timeoutMs = 4_500L, maxBodyBytes = 1024)
            ?: return false
        if (res.code !in 200..399) return false
        val ct = res.contentType.lowercase(Locale.US)
        if (ct.contains("text/html") || ct.contains("application/json")) return false
        val headText = res.body.take(64).trimStart()
        return !headText.startsWith("{") && !HTML_ERROR_REGEX.containsMatchIn(headText)
    }

    fun inferSubtitleMimeType(url: String, format: String? = null): String {
        val lowerFormat = format.orEmpty().lowercase(Locale.US)
        return when {
            lowerFormat == "srt" || url.contains(".srt", ignoreCase = true) -> MimeTypes.APPLICATION_SUBRIP
            else -> MimeTypes.TEXT_VTT
        }
    }

    fun buildSubtitleItem(
        url: String,
        language: String?,
        label: String?,
        format: String? = null,
        source: SubtitleSource = SubtitleSource.SERVER
    ): SubtitleItem? {
        if (!url.startsWith("http", ignoreCase = true)) return null
        val rawLang = language?.takeIf { it.isNotBlank() } ?: label?.takeIf { it.isNotBlank() } ?: "en"
        val normalizedCode = AudioLanguageDetector.normalizeLanguageCode(rawLang)
        val displayLabel = label?.takeIf { it.isNotBlank() }
            ?: AudioLanguageDetector.getDisplayLanguage(normalizedCode)
        return SubtitleItem(
            url = url,
            language = normalizedCode,
            label = displayLabel,
            mimeType = inferSubtitleMimeType(url, format),
            source = source
        )
    }

    fun mergeAndNormalizeSubtitles(
        vararg lists: List<SubtitleItem>,
        maxTotal: Int = 80
    ): List<SubtitleItem> {
        val deduped = LinkedHashMap<String, SubtitleItem>()
        for (list in lists) {
            for (item in list) {
                if (!item.url.startsWith("http", ignoreCase = true)) continue
                deduped.putIfAbsent(item.url, item)
                if (deduped.size >= maxTotal) return deduped.values.toList()
            }
        }
        return deduped.values.toList()
    }

    private val RAW_HEADERS_CTOR by lazy {
        val ctors = okhttp3.Headers::class.java.declaredConstructors
        (ctors.firstOrNull { it.parameterCount == 1 } ?: ctors.first { it.parameterCount == 2 }).apply {
            isAccessible = true
        }
    }

    /**
     * Builds OkHttp [okhttp3.Headers] without `Headers.Builder` / `addLenient` trimming trailing
     * non-ASCII characters (e.g. `\u00a0` required by Vidstuck `/backend/servers/`).
     */
    internal fun buildRawHeaders(entries: List<Pair<String, String>>): okhttp3.Headers {
        val hasNonAscii = entries.any { (_, v) -> v.any { it.code > 0x7E } }
        if (!hasNonAscii) {
            val b = okhttp3.Headers.Builder()
            for ((k, v) in entries) b.set(k, v)
            return b.build()
        }
        val namesAndValues = ArrayList<String>(entries.size * 2)
        val seen = LinkedHashMap<String, Int>(entries.size)
        for ((k, v) in entries) {
            val keyLower = k.lowercase(Locale.US)
            val existingIdx = seen[keyLower]
            if (existingIdx != null) {
                namesAndValues[existingIdx] = k
                namesAndValues[existingIdx + 1] = v
            } else {
                seen[keyLower] = namesAndValues.size
                namesAndValues.add(k)
                namesAndValues.add(v)
            }
        }
        val arr = namesAndValues.toTypedArray()
        val ctor = RAW_HEADERS_CTOR
        return if (ctor.parameterCount == 2) {
            ctor.newInstance(arr, null) as okhttp3.Headers
        } else {
            ctor.newInstance(arr) as okhttp3.Headers
        }
    }

    private val RAW_REQUEST_CTOR by lazy {
        okhttp3.Request::class.java.declaredConstructors
            .first { it.parameterCount == 5 }
            .apply { isAccessible = true }
    }

    /**
     * Constructs an OkHttp [Request] with pre-built [headers], bypassing `Request.Builder`
     * which otherwise copies through `Headers.newBuilder()` and trims non-ASCII whitespace.
     */
    internal fun buildRawRequest(
        url: okhttp3.HttpUrl,
        method: String,
        headers: okhttp3.Headers,
        body: okhttp3.RequestBody?
    ): Request = RAW_REQUEST_CTOR.newInstance(url, method, headers, body, emptyMap<Class<*>, Any>()) as Request

    suspend fun executeHttp(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Long = 6_000L,
        method: String = "GET",
        jsonBody: String? = null,
        maxBodyBytes: Int = 256 * 1024
    ): HttpPayload? = withTimeoutOrNull(timeoutMs) {
        runCatching {
            val httpUrl = url.toHttpUrlOrNull() ?: return@runCatching null
            val userAgent = headers.entries
                .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
                ?.value
                ?.takeIf { it.isNotBlank() }
                ?: ProviderCloudSupport.DESKTOP_USER_AGENT
            val orderedHeaders = ArrayList<Pair<String, String>>(headers.size + 1)
            orderedHeaders.add("User-Agent" to userAgent)
            for ((k, v) in headers) {
                if (!k.equals("User-Agent", ignoreCase = true)) {
                    orderedHeaders.add(k to v)
                }
            }
            val rawHeaders = buildRawHeaders(orderedHeaders)
            val isPost = method.equals("POST", ignoreCase = true)
            val body = if (isPost) {
                (jsonBody ?: "{}").toRequestBody("application/json; charset=utf-8".toMediaType())
            } else {
                null
            }
            val request = buildRawRequest(
                url = httpUrl,
                method = if (isPost) "POST" else "GET",
                headers = rawHeaders,
                body = body
            )
            client.newCall(request).execute().use { resp ->
                val raw = readCappedBytes(resp.body?.byteStream(), maxBodyBytes)
                val hdrMap = LinkedHashMap<String, String>()
                for (name in resp.headers.names()) {
                    resp.header(name)?.let { hdrMap[name.lowercase(Locale.US)] = it }
                }
                HttpPayload(
                    code = resp.code,
                    body = String(raw, Charsets.UTF_8),
                    rawBytes = raw,
                    contentType = resp.header("Content-Type").orEmpty(),
                    finalUrl = resp.request.url.toString(),
                    headers = hdrMap
                )
            }
        }.getOrNull()
    }

    private fun readCappedBytes(
        stream: java.io.InputStream?,
        maxBytes: Int
    ): ByteArray {
        if (stream == null) return ByteArray(0)
        val out = ByteArrayOutputStream(minOf(maxBytes, 8192))
        val buf = ByteArray(4096)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val n = stream.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }
}
