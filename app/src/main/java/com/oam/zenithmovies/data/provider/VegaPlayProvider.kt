package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * VegaPlay Native Provider (`vegaplay.im`):
 * Resolves movies (`/watch/{imdbId}`) and series episodes (`/series/{imdbId}/s-{SS}/ep-{EE}`)
 * directly by IMDb ID or via `/api/search.php` TMDB/title search fallback, unseals `window.__PA_PLAY__`
 * streams natively in Kotlin (SHA-256 PoW + SHA-256 CTR patch decryption and `pa!~` XOR unsealing),
 * verifies adaptive HLS master manifests (4K/1080p/720p/480p, multi-audio Hindi/English/Tamil/Telugu
 * tracks, and `#EXT-X-MEDIA:TYPE=SUBTITLES` host-synced WebVTT tracks), and probes real media chunks.
 */
object VegaPlayProvider {

    private const val TAG = "VegaPlayProvider"
    internal const val PROVIDER_ID = "vegaplay"
    internal const val PROVIDER_NAME = "VegaPlay"

    private const val DEFAULT_SITE_URL = "https://vegaplay.im"
    private const val DEFAULT_SEAL_KEY = "pa4u-stream-seal-v1"
    private const val DEFAULT_SUB_VDRK_URL = "https://sub.vdrk.site/v2"
    private const val CIPHER_SECRET_SUFFIX =
        "f7329be5140bfa12d1865b74cb5b39a310bf83344e86a977dce89065d549f926"
    private const val MAX_POW_LIMIT = 2_000_000

    private val SEAL_KEY_REGEX =
        Regex("""window\.__PA_SEAL_KEY__\s*=\s*"([^"]+)"""")
    private val PLAY_DATA_MARKER_REGEX =
        Regex("""window\.__PA_PLAY__\s*=\s*""")
    private val STREAM_INF_LINE_REGEX =
        Regex("""#EXT-X-STREAM-INF:([^\r\n]+)[\r\n]+([^\r\n#]+)""")
    private val MEDIA_TAG_REGEX =
        Regex("""#EXT-X-MEDIA:([^\r\n]+)""")
    private val ATTR_PAIR_REGEX =
        Regex("""([A-Z0-9-]+)=("([^"]*)"|[^,\r\n]+)""")
    private val RESOLUTION_REGEX =
        Regex("""(\d+)x(\d+)""")

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (Int, String?, String, String?, Boolean, Int, Int) -> List<StreamItem>)? = null

    fun resetForTest() {
        httpClientOverrideForTest = null
        extractionOverrideForTest = null
    }

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: defaultClient

    private val defaultClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private data class FetchResult(
        val code: Int,
        val finalUrl: String,
        val contentType: String,
        val body: String
    )

    internal data class ResolvedPlayStream(
        val m3u8Url: String,
        val label: String?,
        val audioCodes: List<String>,
        val audioNames: List<String>,
        val qualityLabels: List<String>
    )

    internal data class HlsInspection(
        val qualityBadge: String,
        val variantLabels: List<String>,
        val audioLanguages: List<String>,
        val audioDisplayNames: List<String>,
        val subtitles: List<SubtitleItem>,
        val hasAudioRenditions: Boolean
    )

    internal fun buildHeaders(baseUrl: String): LinkedHashMap<String, String> {
        val cleanBase = baseUrl.trimEnd('/')
        return linkedMapOf(
            "User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT,
            "Referer" to "$cleanBase/",
            "Origin" to cleanBase
        )
    }

    /**
     * Decodes a `pa!~`-prefixed XOR + Base64URL sealed stream URL.
     */
    internal fun decodeSealedUrl(rawUrl: String?, sealKey: String = DEFAULT_SEAL_KEY): String {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isBlank()) return ""
        if (!trimmed.startsWith("pa!~")) return trimmed
        val key = sealKey.ifBlank { DEFAULT_SEAL_KEY }
        val payload = trimmed.substring(4)
        val decoded = runCatching { MovieBoxPlayV2Crypto.b64UrlDecode(payload) }.getOrNull() ?: return ""
        if (decoded.isEmpty()) return ""
        val sb = StringBuilder(decoded.size)
        for (i in decoded.indices) {
            val ch = (decoded[i].toInt() and 0xFF) xor (key[i % key.length].code and 0xFF)
            sb.append(ch.toChar())
        }
        return sb.toString()
    }

    /**
     * Solves VegaPlay's synchronous SHA-256 PoW challenge (`sha256("${k.s}$nonce") == k.c`) and
     * decrypts `k.b` using SHA-256 CTR XOR seeded with `sha256("${k.s}:$nonce:$CIPHER_SECRET_SUFFIX")`.
     */
    internal fun decryptKPatches(kObj: JsonObject): JsonArray? {
        val salt = kObj.stringOrNull("s") ?: return null
        val targetHex = kObj.stringOrNull("c")?.lowercase(Locale.US) ?: return null
        val cipherB64 = kObj.stringOrNull("b") ?: return null
        val maxLimit = (kObj.intOrNull("m") ?: 150_000).coerceIn(1, MAX_POW_LIMIT)

        val targetBytes = hexToBytes(targetHex) ?: return null
        if (targetBytes.size != 32) return null

        val md = MessageDigest.getInstance("SHA-256")
        val saltBytes = salt.toByteArray(Charsets.UTF_8)
        var foundNonce = -1
        for (nonce in 0..maxLimit) {
            md.reset()
            md.update(saltBytes)
            md.update(nonce.toString().toByteArray(Charsets.UTF_8))
            val digest = md.digest()
            if (digest.contentEquals(targetBytes)) {
                foundNonce = nonce
                break
            }
        }
        if (foundNonce < 0) return null

        val cipherBytes = decodeStandardOrUrlBase64(cipherB64) ?: return null
        if (cipherBytes.isEmpty()) return null

        md.reset()
        val seed = md.digest("$salt:$foundNonce:$CIPHER_SECRET_SUFFIX".toByteArray(Charsets.UTF_8))
        val out = ByteArray(cipherBytes.size)
        val ctr = ByteArray(4)
        var offset = 0
        var blockIndex = 0
        while (offset < cipherBytes.size) {
            ctr[0] = ((blockIndex ushr 24) and 0xFF).toByte()
            ctr[1] = ((blockIndex ushr 16) and 0xFF).toByte()
            ctr[2] = ((blockIndex ushr 8) and 0xFF).toByte()
            ctr[3] = (blockIndex and 0xFF).toByte()
            md.reset()
            md.update(seed)
            md.update(ctr)
            val ks = md.digest()
            val chunkLen = minOf(32, cipherBytes.size - offset)
            for (j in 0 until chunkLen) {
                out[offset + j] = (cipherBytes[offset + j].toInt() xor ks[j].toInt()).toByte()
            }
            offset += chunkLen
            blockIndex++
        }

        val jsonText = String(out, Charsets.UTF_8)
        return runCatching { JsonParser.parseString(jsonText).asJsonArray }.getOrNull()
    }

    /**
     * Extracts and unseals all stream descriptors from VegaPlay watch HTML.
     */
    internal fun parseWatchPageStreams(html: String, baseUrl: String): List<ResolvedPlayStream> {
        if (html.isBlank()) return emptyList()
        val sealKey = SEAL_KEY_REGEX.find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
            ?: DEFAULT_SEAL_KEY
        val playJson = extractPlayJsonObject(html) ?: return emptyList()
        val playObj = runCatching { JsonParser.parseString(playJson).asJsonObject }.getOrNull()
            ?: return emptyList()

        val patchedStreamUrls = HashMap<Int, String>()
        var patchedItemVideoUrl: String? = null
        val kObj = playObj.get("k")?.takeIf { it.isJsonObject }?.asJsonObject
        if (kObj != null) {
            val patches = decryptKPatches(kObj)
            if (patches != null) {
                for (el in patches) {
                    val tuple = el.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                    if (tuple.size() < 2) continue
                    val path = tuple[0].takeIf { it.isJsonArray }?.asJsonArray ?: continue
                    val valueStr = tuple[1].takeIf { it.isJsonPrimitive }?.asString ?: continue
                    if (path.size() == 4 &&
                        path[0].asStringOrNull() == "p" &&
                        path[1].asStringOrNull() == "streams" &&
                        path[3].asStringOrNull() == "m3u8_url"
                    ) {
                        val idx = path[2].asIntOrNull()
                        if (idx != null && idx >= 0) {
                            patchedStreamUrls[idx] = valueStr
                        }
                    } else if (path.size() == 3 &&
                        path[0].asStringOrNull() == "p" &&
                        path[1].asStringOrNull() == "item" &&
                        path[2].asStringOrNull() == "video_url"
                    ) {
                        patchedItemVideoUrl = valueStr
                    }
                }
            }
        }

        val resolvedList = ArrayList<ResolvedPlayStream>()
        val seenUrls = HashSet<String>()
        val streamsArr = playObj.get("streams")?.takeIf { it.isJsonArray }?.asJsonArray
        if (streamsArr != null) {
            for (idx in 0 until streamsArr.size()) {
                val stObj = streamsArr[idx].takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val rawCandidate = patchedStreamUrls[idx]?.takeIf { it.isNotBlank() }
                    ?: stObj.stringOrNull("m3u8_url")
                    ?: stObj.stringOrNull("m3u8_path")
                    ?: continue
                val unsealed = decodeSealedUrl(rawCandidate, sealKey)
                val fullUrl = resolveRelativeUri(unsealed, baseUrl)
                if (!fullUrl.startsWith("http", ignoreCase = true) || !seenUrls.add(fullUrl)) continue

                val (audioCodes, audioNames) = extractLanguageLists(stObj.get("languages"))
                val qualityLabels = extractQualityList(stObj.get("qualities"))
                val label = stObj.stringOrNull("label") ?: stObj.stringOrNull("print_name")
                resolvedList.add(
                    ResolvedPlayStream(
                        m3u8Url = fullUrl,
                        label = label,
                        audioCodes = audioCodes,
                        audioNames = audioNames,
                        qualityLabels = qualityLabels
                    )
                )
            }
        }

        if (resolvedList.isEmpty()) {
            val itemObj = playObj.get("item")?.takeIf { it.isJsonObject }?.asJsonObject
            val fallbackRaw = patchedItemVideoUrl?.takeIf { it.isNotBlank() }
                ?: itemObj?.stringOrNull("video_url")
            val unsealed = decodeSealedUrl(fallbackRaw, sealKey)
            val fullUrl = resolveRelativeUri(unsealed, baseUrl)
            if (fullUrl.startsWith("http", ignoreCase = true)) {
                val (audioCodes, audioNames) = extractLanguageLists(itemObj?.get("languages"))
                val qualityLabels = extractQualityList(itemObj?.get("qualities"))
                resolvedList.add(
                    ResolvedPlayStream(
                        m3u8Url = fullUrl,
                        label = itemObj?.stringOrNull("print_name"),
                        audioCodes = audioCodes,
                        audioNames = audioNames,
                        qualityLabels = qualityLabels
                    )
                )
            }
        }

        return resolvedList
    }

    internal suspend fun inspectMasterAndProbe(
        masterUrl: String,
        streamMeta: ResolvedPlayStream,
        headers: Map<String, String>
    ): HlsInspection? {
        val masterRes = fetchWith429Retry(masterUrl, headers, 6_500L, maxBodyBytes = 64 * 1024) ?: return null
        if (masterRes.code !in 200..299 || !masterRes.body.contains("#EXTM3U")) return null
        val effectiveMasterUrl = masterRes.finalUrl.ifBlank { masterUrl }
        val m3u = masterRes.body

        val variants = STREAM_INF_LINE_REGEX.findAll(m3u).mapNotNull { match ->
            val attrs = parseM3uAttributes(match.groupValues[1])
            val uri = match.groupValues[2].trim()
            if (uri.isBlank()) return@mapNotNull null
            val resPair = attrs["RESOLUTION"]?.let { RESOLUTION_REGEX.find(it) }
            val width = resPair?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val height = resPair?.groupValues?.get(2)?.toIntOrNull() ?: 0
            val stableId = attrs["STABLE-VARIANT-ID"]?.takeIf { it.isNotBlank() }
            val bucket = when {
                width > 0 || height > 0 -> FMoviesProvider.bucketResolution(width, height)
                stableId != null -> FMoviesProvider.normalizeQualityLabel(stableId)
                else -> "Auto"
            }
            val scoreRank = maxOf(width, height)
            Triple(scoreRank, bucket, resolveRelativeUri(uri, effectiveMasterUrl))
        }.sortedByDescending { it.first }.toList()

        val probePlaylistUrl = variants.firstOrNull()?.third
            ?: firstHlsEntry(m3u)?.let { resolveRelativeUri(it, effectiveMasterUrl) }
            ?: return null

        val variantRes = fetchWith429Retry(probePlaylistUrl, headers, 6_000L, maxBodyBytes = 16 * 1024) ?: return null
        if (variantRes.code !in 200..299 || !variantRes.body.contains("#EXTM3U")) return null
        val effectiveVariantUrl = variantRes.finalUrl.ifBlank { probePlaylistUrl }
        val probeSegEntry = firstMapOrSegmentEntry(variantRes.body) ?: return null
        val probeSegUrl = resolveRelativeUri(probeSegEntry, effectiveVariantUrl)

        val segHeaders = LinkedHashMap(headers).apply { put("Range", "bytes=0-127") }
        val segRes = fetchWith429Retry(probeSegUrl, segHeaders, 5_000L, maxBodyBytes = 4 * 1024) ?: return null
        if (segRes.code !in 200..399) return null
        val segCt = segRes.contentType.lowercase(Locale.US)
        if (segCt.contains("image/png") || segCt.contains("application/json")) return null
        val head = segRes.body.take(64)
        if ((head.contains("PNG") && head.contains("IHDR")) ||
            Regex("""^\s*<!doctype|^\s*<html\b""", RegexOption.IGNORE_CASE).containsMatchIn(head)
        ) {
            return null
        }

        val variantLabels = variants.map { it.second }
            .filter { !it.equals("Auto", ignoreCase = true) }
            .distinct()
            .ifEmpty { streamMeta.qualityLabels }
        val qualityBadge = variantLabels.firstOrNull() ?: "Auto"

        val mediaAudioCodes = ArrayList<String>()
        val mediaAudioNames = ArrayList<String>()
        val subRequests = ArrayList<Triple<String, String, String>>() // langCode, displayName, playlistUrl

        for (tagMatch in MEDIA_TAG_REGEX.findAll(m3u)) {
            val attrs = parseM3uAttributes(tagMatch.groupValues[1])
            val type = attrs["TYPE"]?.uppercase(Locale.US).orEmpty()
            val name = attrs["NAME"]?.trim().orEmpty()
            val rawLang = attrs["LANGUAGE"]?.trim().orEmpty()
            val uri = attrs["URI"]?.trim().orEmpty()
            val channels = attrs["CHANNELS"]?.toIntOrNull() ?: 0

            when (type) {
                "AUDIO" -> {
                    val code = AudioLanguageDetector.normalizeLanguageCode(
                        rawLang.ifBlank { name }
                    )
                    if (!mediaAudioCodes.contains(code)) {
                        mediaAudioCodes.add(code)
                    }
                    val baseDisplay = AudioLanguageDetector.getDisplayLanguage(code)
                    val displayWithCh = when {
                        name.isNotBlank() && channels >= 6 && !name.contains("5.1") -> "$name (5.1)"
                        name.isNotBlank() -> name
                        channels >= 6 -> "$baseDisplay (5.1)"
                        else -> baseDisplay
                    }
                    if (!mediaAudioNames.contains(displayWithCh)) {
                        mediaAudioNames.add(displayWithCh)
                    }
                }
                "SUBTITLES" -> {
                    if (uri.isNotBlank()) {
                        val code = AudioLanguageDetector.normalizeLanguageCode(
                            rawLang.ifBlank { name.ifBlank { "en" } }
                        )
                        val displayName = name.ifBlank { AudioLanguageDetector.getDisplayLanguage(code) }
                        val resolvedSubPl = resolveRelativeUri(uri, effectiveMasterUrl)
                        subRequests.add(Triple(code, displayName, resolvedSubPl))
                    }
                }
            }
        }

        val resolvedSubtitles = if (subRequests.isNotEmpty()) {
            coroutineScope {
                subRequests.mapIndexed { idx, (langCode, displayName, plUrl) ->
                    async {
                        val plRes = withTimeoutOrNull(3_000L) { fetchWithHeaders(plUrl, headers) }
                        val segUri = if (plRes != null && plRes.code in 200..299 && plRes.body.contains("#EXTM3U")) {
                            firstHlsEntry(plRes.body)?.let {
                                resolveRelativeUri(it, plRes.finalUrl.ifBlank { plUrl })
                            }
                        } else {
                            null
                        }
                        if (segUri.isNullOrBlank()) return@async null
                        SubtitleItem(
                            url = segUri,
                            language = langCode,
                            label = "$displayName (VegaPlay)",
                            mimeType = MimeTypes.TEXT_VTT,
                            source = SubtitleSource.SERVER,
                            releaseName = "VegaPlay · Host Synced"
                        )
                    }
                }.awaitAll().filterNotNull().distinctBy { it.url }
            }
        } else {
            emptyList()
        }

        val hasAudioRenditions = mediaAudioCodes.isNotEmpty()
        val finalAudioCodes = LinkedHashSet<String>().apply {
            addAll(mediaAudioCodes)
            if (isEmpty()) addAll(streamMeta.audioCodes)
        }.toList()
        val finalAudioNames = LinkedHashSet<String>().apply {
            addAll(mediaAudioNames)
            if (isEmpty()) addAll(streamMeta.audioNames)
        }.toList()

        return HlsInspection(
            qualityBadge = qualityBadge,
            variantLabels = variantLabels,
            audioLanguages = finalAudioCodes,
            audioDisplayNames = finalAudioNames,
            subtitles = resolvedSubtitles,
            hasAudioRenditions = hasAudioRenditions
        )
    }

    suspend fun extractStreams(
        tmdbId: Int,
        imdbId: String? = null,
        title: String,
        year: String? = null,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        extractionOverrideForTest?.let { override ->
            val mocked = override(tmdbId, imdbId, title, year, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        val baseUrl = ProviderCloudSupport.getDynamicUrl(PROVIDER_ID, DEFAULT_SITE_URL, activeClient())
            .trimEnd('/')
        val subVdrkBase = ProviderCloudSupport.getDynamicUrl("fmovies_sub_vdrk", DEFAULT_SUB_VDRK_URL, activeClient())
            .trimEnd('/')
        val headers = buildHeaders(baseUrl)

        val cleanImdb = imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }
        val resolvedStreams = coroutineScope {
            val vdrkSubsDef = async {
                if (tmdbId > 0) queryVdrkFallbackSubtitles(tmdbId, isTv, season, episode, subVdrkBase) else emptyList()
            }

            var playStreams = if (cleanImdb != null) {
                fetchWatchPageStreamsByKey(baseUrl, cleanImdb, isTv, season, episode, headers)
            } else {
                emptyList()
            }

            if (playStreams.isEmpty()) {
                val searchedKey = searchCatalogKey(baseUrl, tmdbId, title, year, isTv, headers)
                if (!searchedKey.isNullOrBlank() && !searchedKey.equals(cleanImdb, ignoreCase = true)) {
                    playStreams = fetchWatchPageStreamsByKey(baseUrl, searchedKey, isTv, season, episode, headers)
                }
            }

            if (playStreams.isEmpty()) {
                vdrkSubsDef.cancel()
                return@coroutineScope emptyList()
            }

            val vdrkSubs = vdrkSubsDef.await()
            val items = playStreams.mapIndexed { idx, streamMeta ->
                async {
                    val inspection = inspectMasterAndProbe(streamMeta.m3u8Url, streamMeta, headers)
                        ?: return@async null

                    val combinedSubs = LinkedHashMap<String, SubtitleItem>()
                    val nativeLangs = HashSet<String>()
                    inspection.subtitles.forEach { sub ->
                        combinedSubs.putIfAbsent(sub.url, sub)
                        val norm = AudioLanguageDetector.normalizeLanguageCode(sub.language ?: sub.label)
                        nativeLangs.add(norm)
                    }
                    // Preserve VegaPlay's host-synced VTT subtitles first; add VDRK only for missing languages
                    vdrkSubs.forEach { sub ->
                        val rawLang = sub.language ?: sub.label
                        val norm = AudioLanguageDetector.normalizeLanguageCode(rawLang)
                        if (nativeLangs.isEmpty() || !nativeLangs.contains(norm)) {
                            combinedSubs.putIfAbsent("${norm}|${sub.url}", sub)
                        }
                    }

                    val audioSummary = inspection.audioDisplayNames.takeIf { it.isNotEmpty() }
                        ?.joinToString(", ")
                        ?: "Original Audio"
                    val qualityChain = inspection.variantLabels.takeIf { it.size > 1 }
                        ?.joinToString("/")
                        ?: inspection.qualityBadge
                    val serverLabel = buildString {
                        append("VegaPlay")
                        streamMeta.label?.takeIf { it.isNotBlank() }?.let { append(" ($it)") }
                        if (playStreams.size > 1 && streamMeta.label.isNullOrBlank()) {
                            append(" #${idx + 1}")
                        }
                        append(" $qualityChain")
                    }

                    val streamItem = StreamItem(
                        title = "$title ($serverLabel)",
                        url = streamMeta.m3u8Url,
                        qualityBadge = inspection.qualityBadge,
                        mediaType = StreamMediaType.HLS,
                        mimeType = MimeTypes.APPLICATION_M3U8,
                        providerId = PROVIDER_ID,
                        providerName = PROVIDER_NAME,
                        serverName = serverLabel,
                        audioInfo = audioSummary,
                        audioLanguages = inspection.audioLanguages,
                        isMultiAudio = inspection.audioLanguages.size > 1 || inspection.audioDisplayNames.size > 1,
                        isDirectFile = false,
                        stripDefaultReferer = true,
                        headers = LinkedHashMap(headers),
                        subtitles = combinedSubs.values.toList()
                    )
                    streamItem
                }
            }.awaitAll().filterNotNull()

            items
        }

        val sorted = resolvedStreams.sortedWith(
            compareByDescending<StreamItem> { if (it.audioLanguages.contains("hi")) 1 else 0 }
                .thenByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
        )
        sorted.forEach(onStreamFound)
        if (sorted.isNotEmpty()) {
            Log.i(TAG, "Resolved ${sorted.size} VegaPlay stream(s) for title='$title' tmdb=$tmdbId")
        }
        sorted
    }

    private suspend fun fetchWatchPageStreamsByKey(
        baseUrl: String,
        mediaKey: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        headers: Map<String, String>
    ): List<ResolvedPlayStream> {
        val candidateUrls = if (isTv) {
            val s = season.coerceAtLeast(1)
            val e = episode.coerceAtLeast(1)
            val sPad = String.format(Locale.US, "%02d", s)
            val ePad = String.format(Locale.US, "%02d", e)
            listOfNotNull(
                "$baseUrl/series/$mediaKey/s-$sPad/ep-$ePad",
                if (s < 10 || e < 10) "$baseUrl/series/$mediaKey/s-$s/ep-$e" else null
            )
        } else {
            listOf("$baseUrl/watch/$mediaKey")
        }

        for (pageUrl in candidateUrls) {
            val res = withTimeoutOrNull(6_000L) { fetchWithHeaders(pageUrl, headers) } ?: continue
            if (res.code !in 200..299 || res.body.isBlank()) continue
            val parsed = parseWatchPageStreams(res.body, baseUrl)
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    internal fun selectBestSearchKey(
        searchJson: String,
        tmdbId: Int,
        title: String,
        year: String?,
        isTv: Boolean
    ): String? {
        val root = runCatching { JsonParser.parseString(searchJson).asJsonObject }.getOrNull() ?: return null
        val items = root.get("items")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        val cleanYear = year?.trim()?.take(4)?.takeIf { it.length == 4 }

        var bestKey: String? = null
        var bestScore = Int.MIN_VALUE

        for (el in items) {
            val item = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val key = item.stringOrNull("imdb_id")?.takeIf { it.isNotBlank() }
                ?: item.stringOrNull("key")?.takeIf { it.isNotBlank() }
                ?: continue

            val itemTmdb = item.intOrNull("tmdb_id") ?: 0
            val itemTitle = item.stringOrNull("title") ?: item.stringOrNull("original_title").orEmpty()
            val itemYear = item.stringOrNull("year")?.take(4).orEmpty()
            val itemType = item.stringOrNull("type_slug")?.lowercase(Locale.US).orEmpty()

            var score = 0
            if (tmdbId > 0 && itemTmdb == tmdbId) score += 500
            if (title.isNotBlank() && itemTitle.isNotBlank()) {
                when {
                    itemTitle.equals(title.trim(), ignoreCase = true) -> score += 260
                    TitleMatcher.isTitleMatch(title, itemTitle, isTv = isTv) -> score += 180
                }
            }
            if (cleanYear != null && itemYear == cleanYear) score += 60
            if (itemType.isNotBlank()) {
                val itemIsSeries = itemType == "series" || itemType == "tv"
                score += if (itemIsSeries == isTv) 40 else -120
            }

            if (score > bestScore && score >= 140) {
                bestScore = score
                bestKey = key
            }
        }
        return bestKey
    }

    private suspend fun searchCatalogKey(
        baseUrl: String,
        tmdbId: Int,
        title: String,
        year: String?,
        isTv: Boolean,
        headers: Map<String, String>
    ): String? {
        val typeParam = if (isTv) "series" else "movie"
        val queries = ArrayList<String>(2)
        if (tmdbId > 0) queries.add(tmdbId.toString())
        if (title.isNotBlank()) queries.add(title.trim())

        val jsonHeaders = LinkedHashMap(headers).apply { put("Accept", "application/json") }
        for (q in queries) {
            val url = "$baseUrl/api/search.php?q=${URLEncoder.encode(q, "UTF-8")}&type=$typeParam"
            val res = withTimeoutOrNull(4_500L) { fetchWithHeaders(url, jsonHeaders) } ?: continue
            if (res.code !in 200..299 || res.body.isBlank()) continue
            val key = selectBestSearchKey(res.body, tmdbId, title, year, isTv)
            if (!key.isNullOrBlank()) return key
        }
        return null
    }

    private suspend fun queryVdrkFallbackSubtitles(
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int,
        subBase: String
    ): List<SubtitleItem> {
        val url = if (isTv) {
            "$subBase/tv/$tmdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}"
        } else {
            "$subBase/movie/$tmdbId"
        }
        val res = withTimeoutOrNull(2_500L) {
            fetchWithHeaders(url, mapOf("User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT))
        } ?: return emptyList()
        if (res.code !in 200..299 || res.body.isBlank()) return emptyList()
        return FMoviesProvider.parseVdrkSubtitles(res.body)
    }

    internal fun extractPlayJsonObject(html: String): String? {
        val marker = PLAY_DATA_MARKER_REGEX.find(html) ?: return null
        val start = html.indexOf('{', marker.range.last + 1)
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until html.length) {
            val c = html[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            return html.substring(start, i + 1)
                        }
                    }
                }
            }
        }
        return null
    }

    private fun extractLanguageLists(el: JsonElement?): Pair<List<String>, List<String>> {
        val arr = el?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList<String>() to emptyList()
        val codes = LinkedHashSet<String>()
        val names = LinkedHashSet<String>()
        for (item in arr) {
            val obj = item.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val rawCode = obj.stringOrNull("code") ?: obj.stringOrNull("name").orEmpty()
            if (rawCode.isBlank()) continue
            val norm = AudioLanguageDetector.normalizeLanguageCode(rawCode)
            codes.add(norm)
            names.add(obj.stringOrNull("name")?.takeIf { it.isNotBlank() } ?: AudioLanguageDetector.getDisplayLanguage(norm))
        }
        return codes.toList() to names.toList()
    }

    private fun extractQualityList(el: JsonElement?): List<String> {
        val arr = el?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val out = LinkedHashSet<String>()
        for (item in arr) {
            val obj = item.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val label = obj.stringOrNull("label") ?: obj.stringOrNull("slug") ?: continue
            val norm = FMoviesProvider.normalizeQualityLabel(label)
            if (!norm.equals("Auto", ignoreCase = true)) {
                out.add(norm)
            }
        }
        return out.sortedByDescending { ProviderCloudSupport.qualityRank(it) }
    }

    private fun parseM3uAttributes(raw: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (match in ATTR_PAIR_REGEX.findAll(raw)) {
            val key = match.groupValues[1].uppercase(Locale.US)
            val quoted = match.groupValues[3]
            val unquoted = match.groupValues[2]
            map[key] = (if (unquoted.startsWith("\"")) quoted else unquoted).trim()
        }
        return map
    }

    private fun firstHlsEntry(m3u: String): String? =
        m3u.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }

    private fun firstMapOrSegmentEntry(m3u: String): String? {
        val mapMatch = Regex("""#EXT-X-MAP:[^\r\n]*URI="([^"]+)"""").find(m3u)
        if (mapMatch != null) return mapMatch.groupValues[1]
        return firstHlsEntry(m3u)
    }

    private fun resolveRelativeUri(entry: String, baseUrl: String): String {
        val clean = entry.trim()
        if (clean.startsWith("http", ignoreCase = true)) return clean
        if (clean.startsWith("//")) return "https:$clean"
        return runCatching { URI(baseUrl).resolve(clean).toString() }.getOrDefault(clean)
    }

    private fun hexToBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun decodeStandardOrUrlBase64(b64: String): ByteArray? {
        val urlSafe = b64.trim()
            .replace('+', '-')
            .replace('/', '_')
            .trimEnd('=')
        return runCatching { MovieBoxPlayV2Crypto.b64UrlDecode(urlSafe) }.getOrNull()
    }

    private suspend fun fetchWith429Retry(
        url: String,
        headers: Map<String, String>,
        timeoutMs: Long,
        maxBodyBytes: Int = 512 * 1024
    ): FetchResult? {
        val first = withTimeoutOrNull(timeoutMs) { fetchWithHeaders(url, headers, maxBodyBytes = maxBodyBytes) }
        if (first != null && first.code == 429) {
            delay(350L)
            return withTimeoutOrNull(timeoutMs) { fetchWithHeaders(url, headers, maxBodyBytes = maxBodyBytes) }
        }
        return first
    }

    private suspend fun fetchWithHeaders(
        url: String,
        headers: Map<String, String>,
        maxBodyBytes: Int = 2 * 1024 * 1024
    ): FetchResult? = suspendCancellableCoroutine { cont ->
        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) reqBuilder.header(k, v) }
        val call = activeClient().newCall(reqBuilder.build())
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    val code = res.code
                    val finalUrl = res.request.url.toString()
                    val ct = res.header("Content-Type").orEmpty()
                    val bodyStr = runCatching {
                        val stream = res.body?.byteStream() ?: return@runCatching ""
                        val buffer = ByteArray(8192)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (total < maxBodyBytes) {
                            val read = stream.read(buffer, 0, minOf(buffer.size, maxBodyBytes - total))
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            total += read
                        }
                        String(out.toByteArray(), Charsets.UTF_8)
                    }.getOrDefault("")
                    if (cont.isActive) {
                        cont.resume(FetchResult(code = code, finalUrl = finalUrl, contentType = ct, body = bodyStr))
                    }
                }
            }
        })
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString

    private fun JsonObject.intOrNull(key: String): Int? =
        get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() }

    private fun JsonElement.asStringOrNull(): String? =
        takeIf { !isJsonNull && isJsonPrimitive }?.let { runCatching { asString }.getOrNull() }

    private fun JsonElement.asIntOrNull(): Int? =
        takeIf { !isJsonNull && isJsonPrimitive }?.let { runCatching { asInt }.getOrNull() }
}
