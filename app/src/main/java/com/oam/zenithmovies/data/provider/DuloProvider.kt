package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonArray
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
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Direct API provider for Dulo (`https://dulo.foo`).
 *
 * Uses only the ungated `/api/streams/resolve`, `/api/streams/fallback`, and
 * `/api/subtitles/search` JSON endpoints; never touches any Turnstile/Cap-gated hosts.
 */
object DuloProvider {

    private const val TAG = "DuloProvider"
    const val PROVIDER_ID = "dulo"
    const val PROVIDER_NAME = "Dulo"
    internal const val DEFAULT_BASE_URL = "https://dulo.foo"
    private const val DEFAULT_SUB_VDRK_URL = "https://sub.vdrk.site/v2"
    private const val MAX_POLL_ATTEMPTS = 3
    private const val POLL_DELAY_MS = 1_200L

    private val httpClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var baseUrlOverrideForTest: String? = null

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        baseUrlOverrideForTest = null
        extractionOverrideForTest = null
    }

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: httpClient

    private fun activeBaseUrl(): String =
        (baseUrlOverrideForTest ?: ProviderCloudSupport.getDynamicUrl(PROVIDER_ID, DEFAULT_BASE_URL, activeClient())).trimEnd('/')

    internal data class DuloSourceEntry(
        val label: String,
        val url: String,
        val type: String?,
        val captions: List<SubtitleItem>
    )

    internal fun parseResolvePayload(rawJson: String): Triple<Boolean, List<DuloSourceEntry>, List<SubtitleItem>> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull()
            ?: return Triple(false, emptyList(), emptyList())
        val pending = root.get("pending")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
        val rawSources = root.get("sources")?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
        val entries = ArrayList<DuloSourceEntry>()
        val topCaptions = ArrayList<SubtitleItem>()

        collectCaptionArray(root.get("captions"), topCaptions)
        for (el in rawSources) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val url = obj.stringOrNull("url")
                ?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: continue
            val label = obj.stringOrNull("label") ?: obj.stringOrNull("name") ?: "Auto"
            val type = obj.stringOrNull("type")?.lowercase(Locale.US)
            val caps = ArrayList<SubtitleItem>()
            collectCaptionArray(obj.get("captions"), caps)
            caps.forEach { topCaptions.add(it) }
            entries.add(DuloSourceEntry(label = label, url = url, type = type, captions = caps))
        }
        return Triple(pending, entries, topCaptions.distinctBy { it.url })
    }

    internal fun parseSubtitleSearchPayload(rawJson: String): List<SubtitleItem> {
        val parsed = runCatching { JsonParser.parseString(rawJson) }.getOrNull() ?: return emptyList()
        val arr = when {
            parsed.isJsonArray -> parsed.asJsonArray
            parsed.isJsonObject -> parsed.asJsonObject.get("subtitles")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: parsed.asJsonObject.get("captions")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: JsonArray()
            else -> JsonArray()
        }
        val out = ArrayList<SubtitleItem>()
        collectCaptionArray(arr, out)
        return out.distinctBy { it.url }
    }

    private fun collectCaptionArray(el: com.google.gson.JsonElement?, out: MutableList<SubtitleItem>) {
        val arr = el?.takeIf { it.isJsonArray }?.asJsonArray ?: return
        for (item in arr) {
            val obj = item?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val url = obj.stringOrNull("url") ?: obj.stringOrNull("file") ?: continue
            val lang = obj.stringOrNull("language") ?: obj.stringOrNull("lang")
            val label = obj.stringOrNull("display") ?: obj.stringOrNull("label") ?: obj.stringOrNull("language")
            val format = obj.stringOrNull("format")
            HlsManifestInspectHelper.buildSubtitleItem(
                url = url,
                language = lang,
                label = label,
                format = format,
                source = SubtitleSource.SERVER
            )?.let { out.add(it) }
        }
    }

    internal fun parseLabelAndQuality(rawLabel: String): Pair<String, String> {
        val clean = rawLabel.trim().ifBlank { "Dulo Cloud" }
        val quality = FMoviesProvider.normalizeQualityLabel(clean)
        val serverPart = clean
            .replace(Regex("""(?i)[·•|\-]\s*(4k|2160p?|1440p?|1080p?|720p?|480p?|360p?|uhd|fhd|hd|auto)\b"""), "")
            .trim()
            .ifBlank { clean }
        return serverPart to quality
    }

    suspend fun extractStreams(
        tmdbId: Int,
        title: String,
        year: String? = null,
        imdbId: String? = null,
        isTv: Boolean = false,
        season: Int = 1,
        episode: Int = 1,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (tmdbId <= 0) return@withContext emptyList()
        extractionOverrideForTest?.let { override ->
            val mocked = override(tmdbId, title, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        val client = activeClient()
        val baseUrl = activeBaseUrl()
        val mediaType = if (isTv) "tv" else "movie"
        val watchReferer = "$baseUrl/watch/$mediaType/$tmdbId"
        val apiHeaders = LinkedHashMap<String, String>().apply {
            put("Accept", "application/json")
            put("Origin", baseUrl)
            put("Referer", watchReferer)
        }

        val queryBuilder = StringBuilder()
            .append("tmdbId=").append(tmdbId)
            .append("&type=").append(mediaType)
            .append("&progressive=true")
        if (title.isNotBlank()) {
            queryBuilder.append("&title=").append(URLEncoder.encode(title.trim(), "UTF-8"))
        }
        year?.trim()?.takeIf { it.length == 4 }?.let {
            queryBuilder.append("&year=").append(URLEncoder.encode(it, "UTF-8"))
        }
        if (isTv) {
            queryBuilder.append("&seasonId=").append(season.coerceAtLeast(1))
            queryBuilder.append("&episodeId=").append(episode.coerceAtLeast(1))
        }
        val queryString = queryBuilder.toString()

        val (resolveOutcome, extSubsOutcome) = coroutineScope {
            val resolveDef = async {
                var bestEntries: List<DuloSourceEntry> = emptyList()
                var bestCaps: List<SubtitleItem> = emptyList()
                var xToken: String? = null
                val pollHeaders = LinkedHashMap(apiHeaders)
                for (attempt in 0 until MAX_POLL_ATTEMPTS) {
                    if (!xToken.isNullOrBlank()) {
                        pollHeaders["X-Token"] = xToken
                    }
                    val res = HlsManifestInspectHelper.executeHttp(
                        client = client,
                        url = "$baseUrl/api/streams/resolve?$queryString",
                        headers = pollHeaders,
                        timeoutMs = 7_500L
                    ) ?: break
                    res.headers["x-token"]?.takeIf { it.isNotBlank() }?.let { xToken = it }
                    if (res.code !in 200..299 || res.body.isBlank()) break
                    val (pending, entries, caps) = parseResolvePayload(res.body)
                    if (entries.size >= bestEntries.size && entries.isNotEmpty()) {
                        bestEntries = entries
                    }
                    if (caps.isNotEmpty()) {
                        bestCaps = HlsManifestInspectHelper.mergeAndNormalizeSubtitles(bestCaps, caps)
                    }
                    if (!pending && bestEntries.isNotEmpty()) break
                    if (attempt < MAX_POLL_ATTEMPTS - 1) delay(POLL_DELAY_MS)
                }

                if (bestEntries.isEmpty()) {
                    val fbRes = HlsManifestInspectHelper.executeHttp(
                        client = client,
                        url = "$baseUrl/api/streams/fallback?$queryString",
                        headers = pollHeaders,
                        timeoutMs = 6_000L
                    )
                    if (fbRes != null && fbRes.code in 200..299 && fbRes.body.isNotBlank()) {
                        val (_, fbEntries, fbCaps) = parseResolvePayload(fbRes.body)
                        if (fbEntries.isNotEmpty()) bestEntries = fbEntries
                        if (fbCaps.isNotEmpty()) {
                            bestCaps = HlsManifestInspectHelper.mergeAndNormalizeSubtitles(bestCaps, fbCaps)
                        }
                    }
                }
                bestEntries to bestCaps
            }

            val subsDef = async {
                val subQuery = StringBuilder("id=$tmdbId")
                imdbId?.trim()?.takeIf { it.startsWith("tt") }?.let {
                    subQuery.append("&imdb=").append(URLEncoder.encode(it, "UTF-8"))
                }
                if (isTv) {
                    subQuery.append("&season=").append(season.coerceAtLeast(1))
                    subQuery.append("&episode=").append(episode.coerceAtLeast(1))
                }
                val subRes = HlsManifestInspectHelper.executeHttp(
                    client = client,
                    url = "$baseUrl/api/subtitles/search?$subQuery",
                    headers = apiHeaders,
                    timeoutMs = 5_000L
                )
                val duloSubs = if (subRes != null && subRes.code in 200..299 && subRes.body.isNotBlank()) {
                    parseSubtitleSearchPayload(subRes.body)
                } else {
                    emptyList()
                }
                if (duloSubs.isNotEmpty()) return@async duloSubs

                val vdrkBase = ProviderCloudSupport.getDynamicUrl("fmovies_sub_vdrk", DEFAULT_SUB_VDRK_URL, client).trimEnd('/')
                val vdrkUrl = if (isTv) "$vdrkBase/tv/$tmdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}" else "$vdrkBase/movie/$tmdbId"
                val vdrkRes = HlsManifestInspectHelper.executeHttp(client, vdrkUrl, timeoutMs = 2_500L)
                if (vdrkRes != null && vdrkRes.code in 200..299 && vdrkRes.body.isNotBlank()) {
                    FMoviesProvider.parseVdrkSubtitles(vdrkRes.body)
                } else {
                    emptyList()
                }
            }
            resolveDef.await() to subsDef.await()
        }

        val (entries, inlineSubs) = resolveOutcome
        if (entries.isEmpty()) return@withContext emptyList()

        val sharedSubs = HlsManifestInspectHelper.mergeAndNormalizeSubtitles(inlineSubs, extSubsOutcome)
        val mediaHeaders = mapOf(
            "Referer" to "$baseUrl/",
            "Origin" to baseUrl
        )

        val verified = coroutineScope {
            entries.distinctBy { it.url }.map { entry ->
                async {
                    verifyAndBuildStreams(
                        client = client,
                        entry = entry,
                        title = title,
                        mediaHeaders = mediaHeaders,
                        fallbackSubs = sharedSubs
                    )
                }
            }.awaitAll().flatten()
        }

        val emitted = ArrayList<StreamItem>()
        val seenUrls = HashSet<String>()
        val sorted = verified.sortedWith(
            compareByDescending<StreamItem> { ProviderCloudSupport.qualityRank(it.qualityBadge) }
                .thenByDescending { if (it.subtitles.isNotEmpty()) 1 else 0 }
        )
        for (item in sorted) {
            if (seenUrls.add(item.url)) {
                emitted.add(item)
                onStreamFound(item)
            }
        }
        if (emitted.isNotEmpty()) {
            Log.i(TAG, "Resolved ${emitted.size} playable stream(s) for tmdb=$tmdbId")
        }
        emitted
    }

    private suspend fun verifyAndBuildStreams(
        client: OkHttpClient,
        entry: DuloSourceEntry,
        title: String,
        mediaHeaders: Map<String, String>,
        fallbackSubs: List<SubtitleItem>
    ): List<StreamItem> {
        val mergedSubs = HlsManifestInspectHelper.mergeAndNormalizeSubtitles(entry.captions, fallbackSubs)
        val (serverName, initialQuality) = parseLabelAndQuality(entry.label)
        val isProgressive = entry.type in setOf("mp4", "mkv", "webm") ||
            Regex("""\.(mp4|mkv|webm)(?:$|[?#])""", RegexOption.IGNORE_CASE).containsMatchIn(entry.url)

        if (isProgressive) {
            if (!HlsManifestInspectHelper.probeProgressivePlayable(client, entry.url, mediaHeaders)) {
                return emptyList()
            }
            return listOf(
                StreamItem(
                    url = entry.url,
                    headers = mediaHeaders,
                    mediaType = StreamMediaType.PROGRESSIVE,
                    mimeType = MimeTypes.VIDEO_MP4,
                    title = title,
                    subtitles = mergedSubs,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME,
                    serverName = serverName,
                    qualityBadge = initialQuality,
                    audioInfo = "Original Audio",
                    audioLanguages = listOf("en"),
                    isMultiAudio = false,
                    isDirectFile = true,
                    stripDefaultReferer = true
                )
            )
        }

        val manifest = HlsManifestInspectHelper.probeHlsStreamPlayable(
            client = client,
            streamUrl = entry.url,
            headers = mediaHeaders,
            allowWrappedImageContentType = false
        ) ?: return emptyList()

        val subsWithManifest = HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
            manifest.embeddedSubtitles,
            mergedSubs
        )
        val audioLangs = manifest.audioLanguages.ifEmpty { listOf("en") }
        val isMulti = audioLangs.size > 1
        val audioInfo = if (isMulti) {
            AudioLanguageDetector.buildAudioBadge(audioLangs, "")
        } else {
            AudioLanguageDetector.getDisplayLanguage(audioLangs.first())
        }

        if (manifest.isMaster && !manifest.hasSeparateAudioMedia && manifest.variants.size > 1) {
            return manifest.variants.distinctBy { it.qualityLabel }.map { variant ->
                StreamItem(
                    url = variant.playlistUrl,
                    headers = mediaHeaders,
                    mediaType = StreamMediaType.HLS,
                    mimeType = MimeTypes.APPLICATION_M3U8,
                    title = title,
                    subtitles = subsWithManifest,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME,
                    serverName = serverName,
                    qualityBadge = variant.qualityLabel,
                    audioInfo = audioInfo,
                    audioLanguages = audioLangs,
                    isMultiAudio = isMulti,
                    isDirectFile = false,
                    stripDefaultReferer = true
                )
            }
        }

        val bestQuality = manifest.variants.firstOrNull()?.qualityLabel
            ?.takeUnless { it.equals("Auto", ignoreCase = true) }
            ?: initialQuality
        return listOf(
            StreamItem(
                url = entry.url,
                headers = mediaHeaders,
                mediaType = StreamMediaType.HLS,
                mimeType = MimeTypes.APPLICATION_M3U8,
                title = title,
                subtitles = subsWithManifest,
                providerId = PROVIDER_ID,
                providerName = PROVIDER_NAME,
                serverName = serverName,
                qualityBadge = bestQuality,
                audioInfo = audioInfo,
                audioLanguages = audioLangs,
                isMultiAudio = isMulti,
                isDirectFile = false,
                stripDefaultReferer = true
            )
        )
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return el.asString?.trim()?.takeIf { it.isNotEmpty() }
    }
}
