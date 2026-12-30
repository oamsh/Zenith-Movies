package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.oam.zenithmovies.core.network.UserAgent
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import com.oam.zenithmovies.streaming.player.AudioLanguageDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Native direct-API provider for VidRock (`https://vidrock.net`).
 *
 * Flow:
 * 1. Fetches `/api/movie/{tmdbId}` or `/api/tv/{tmdbId}/{s}/{e}` alongside `sub.vdrk.site` v1+v2
 *    multi-language `.vtt` tracks in parallel.
 * 2. Decrypts each server URL using VidRock's AES-256-GCM key (`bZ`), automatically refreshing the
 *    key from the Vite bundle if decrypting all non-empty entries fails.
 * 3. Expands both VidRock JSON quality arrays (`[{resolution, url}]`) and adaptive HLS master
 *    playlists (`1080p`/`720p`/`480p`/`360p`), verifying real `0x47` MPEG-TS / ISO-BMFF bytes so
 *    dummy `72-byte` WebP/PNG decoys are filtered out while disguised `image/jpeg` TS CDNs
 *    (`Astra`, `Lyra`, `Elara`, `Vega`, `Aether`) are normalized via [createMediaInterceptor].
 */
object VidRockProvider {

    private const val TAG = "VidRockProvider"
    const val PROVIDER_ID = "vidrock"
    const val PROVIDER_NAME = "VidRock"

    internal const val DEFAULT_BASE_URL = "https://vidrock.net"
    internal const val DEFAULT_SUB_BASE_URL = "https://sub.vdrk.site"
    internal const val DEFAULT_STREMIO_SUB_BASE = "https://opensubtitles-v3.strem.io"
    internal const val DEFAULT_HEX_KEY =
        "7f3e9c2a8b5d1f4e6a9c3b7d2e5f8a1c4b6d9e2f5a8c1b4d7e9f2a5c8b1d4e7f"
    private const val CHROME_USER_AGENT = UserAgent.MODERN_MOBILE_CHROME

    private val PRIORITY_SERVER_ORDER = listOf(
        "Astra", "Elara", "Lyra", "Vega", "Aether", "Orion", "Luna",
        "Solara", "Altair", "Cyra", "Seren", "Aeris", "Vela", "Nova", "Atlas"
    )
    private val DEPRIORITIZED_CDN_HOST_REGEX =
        Regex("""ngcloud\.app|vercetti\.org""", RegexOption.IGNORE_CASE)

    private val SCRIPT_SRC_REGEX = Regex(
        """<script[^>]*src=["']([^"']*?/assets/[^"']+\.js(?:\?[^"']*)?)["']""",
        RegexOption.IGNORE_CASE
    )
    private val BUNDLE_KEY_REGEX = Regex("""\bbZ\s*=\s*[`"']([0-9a-fA-F]{64})[`"']""")
    private val PATH_RES_REGEX = Regex("""/(2160|1440|1080|720|480|360)p?(?:/|_|\.|\?|$)""")
    private val SUB_LABEL_NOISE_REGEX = Regex("""(?:\s*\([^)]*\)|\s+\bhi\b|\s*\d+)+$""", RegexOption.IGNORE_CASE)
    private val HTML_ERROR_REGEX = Regex("""^\s*<!doctype|^\s*<html\b""", RegexOption.IGNORE_CASE)
    private val SUB_NAME_TO_ISO = mapOf(
        "albanian" to "sq",
        "arabic" to "ar",
        "brazilian" to "pt",
        "bulgarian" to "bg",
        "chinese" to "zh",
        "czech" to "cs",
        "danish" to "da",
        "dutch" to "nl",
        "german" to "de",
        "greek" to "el",
        "hebrew" to "he",
        "malay" to "ms",
        "norwegian" to "no",
        "persian" to "fa",
        "polish" to "pl",
        "portuguese" to "pt",
        "romanian" to "ro",
        "serbian" to "sr",
        "slovenian" to "sl",
        "spanish" to "es",
        "swedish" to "sv",
        "turkish" to "tr",
        "vietnamese" to "vi"
    )

    internal data class DecryptedServerEntry(
        val serverName: String,
        val url: String,
        val language: String,
        val type: String
    )

    internal data class QualityFeed(
        val url: String,
        val qualityLabel: String,
        val sortHeight: Int
    )

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var baseUrlOverrideForTest: String? = null

    @Volatile
    internal var subBaseUrlOverrideForTest: String? = null

    @Volatile
    internal var stremioSubBaseOverrideForTest: String? = null

    @Volatile
    internal var hexKeyOverrideForTest: String? = null

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    @Volatile
    private var cachedHexKey: String = DEFAULT_HEX_KEY

    @Volatile
    private var cachedHexKeyAtMs: Long = 0L

    private val keyRefreshMutex = Mutex()

    private val httpClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(createMediaInterceptor())
            .build()
    }

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        baseUrlOverrideForTest = null
        subBaseUrlOverrideForTest = null
        stremioSubBaseOverrideForTest = null
        hexKeyOverrideForTest = null
        extractionOverrideForTest = null
        cachedHexKey = DEFAULT_HEX_KEY
        cachedHexKeyAtMs = 0L
    }

    /**
     * Shares disguised `image/jpeg` -> `video/mp2t` / `video/mp4` header normalization with
     * [NativePlayerEngine] and [HlsDownloadEngine] without duplicating interceptor logic.
     */
    fun createMediaInterceptor(): Interceptor = VidPrimeProvider.createMediaInterceptor()

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: httpClient

    private suspend fun activeBaseUrl(client: OkHttpClient): String {
        val override = baseUrlOverrideForTest?.trim()?.trimEnd('/')
        if (!override.isNullOrBlank()) return override
        return ProviderCloudSupport.getDynamicUrl(PROVIDER_ID, DEFAULT_BASE_URL, client).trimEnd('/')
    }

    private suspend fun activeSubBaseUrl(client: OkHttpClient): String {
        val override = subBaseUrlOverrideForTest?.trim()?.trimEnd('/')
        if (!override.isNullOrBlank()) return override
        return ProviderCloudSupport.getDynamicUrl("vidrock_sub", DEFAULT_SUB_BASE_URL, client).trimEnd('/')
    }

    private fun activeHexKey(): String =
        hexKeyOverrideForTest?.takeIf { it.length == 64 } ?: cachedHexKey

    internal fun buildApiUrl(
        baseUrl: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): String {
        val clean = baseUrl.trimEnd('/')
        return if (isTv) {
            "$clean/api/tv/$tmdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}"
        } else {
            "$clean/api/movie/$tmdbId"
        }
    }

    internal fun buildVdrkSubUrls(
        subBaseUrl: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<String> {
        val clean = subBaseUrl.trimEnd('/')
        val tail = if (isTv) {
            "tv/$tmdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}"
        } else {
            "movie/$tmdbId"
        }
        return listOf("$clean/v1/$tail", "$clean/v2/$tail")
    }

    internal fun decryptUrlPayload(
        cipherBase64Url: String,
        hexKey: String = activeHexKey()
    ): String? {
        val clean = cipherBase64Url.trim()
        if (clean.isBlank() || hexKey.length != 64) return null
        return runCatching {
            val stdB64 = clean.replace('-', '+').replace('_', '/')
            val padded = stdB64.padEnd(((stdB64.length + 3) / 4) * 4, '=')
            val raw = Base64.getDecoder().decode(padded)
            if (raw.size < 28) return@runCatching null
            val keyBytes = ByteArray(32) { idx ->
                hexKey.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
            val iv = raw.copyOfRange(0, 12)
            val cipherAndTag = raw.copyOfRange(12, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(128, iv)
            )
            val plain = String(cipher.doFinal(cipherAndTag), StandardCharsets.UTF_8).trim()
            plain.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
        }.getOrNull()
    }

    internal fun parseHexKeyFromJs(jsBody: String): String? =
        BUNDLE_KEY_REGEX.find(jsBody)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.length == 64 }

    internal fun parseJsonQualityArray(rawJson: String): List<QualityFeed> {
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("[")) return emptyList()
        val arr = runCatching { JsonParser.parseString(trimmed).asJsonArray }.getOrNull() ?: return emptyList()
        val out = ArrayList<QualityFeed>(arr.size())
        for (el in arr) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val url = (obj.stringOrNull("url") ?: obj.stringOrNull("file"))
                ?.takeIf { it.startsWith("http", ignoreCase = true) } ?: continue
            val resInt = obj.intOrNull("resolution") ?: obj.intOrNull("height") ?: obj.intOrNull("res") ?: 0
            val rawLabel = obj.stringOrNull("quality") ?: obj.stringOrNull("label")
            val label = normalizeQualityLabel(rawLabel, resInt, url)
            val height = if (resInt > 0) resInt else qualityRank(label)
            out.add(QualityFeed(url = url, qualityLabel = label, sortHeight = height))
        }
        return out.distinctBy { it.url }.sortedByDescending { it.sortHeight }
    }

    internal fun parseVdrkSubtitles(rawJson: String): List<SubtitleItem> {
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("[")) return emptyList()
        val arr: JsonArray = runCatching { JsonParser.parseString(trimmed).asJsonArray }.getOrNull()
            ?: return emptyList()
        val out = ArrayList<SubtitleItem>(arr.size())
        for (el in arr) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val rawUrl = (obj.stringOrNull("file") ?: obj.stringOrNull("url"))
                ?.takeIf { it.startsWith("http", ignoreCase = true) } ?: continue
            val url = rawUrl.replace(" ", "%20")
            val rawLabel = obj.stringOrNull("label")
                ?: obj.stringOrNull("language")
                ?: obj.stringOrNull("lang")
                ?: "English"
            val langSeed = (obj.stringOrNull("language")
                ?: obj.stringOrNull("lang")
                ?: SUB_LABEL_NOISE_REGEX.replace(rawLabel, "")).trim()
            val normLang = SUB_NAME_TO_ISO[langSeed.lowercase(Locale.US)]
                ?: VidSrcMovProvider.normalizeLangCode(langSeed)
            HlsManifestInspectHelper.buildSubtitleItem(
                url = url,
                language = normLang,
                label = rawLabel,
                source = SubtitleSource.SERVER
            )?.let(out::add)
        }
        return out.distinctBy { it.url }
    }

    internal fun parseEncryptedServerMap(
        rawJson: String,
        hexKey: String = activeHexKey()
    ): Pair<List<DecryptedServerEntry>, Int> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull()
            ?: return emptyList<DecryptedServerEntry>() to 0
        var nonEmptyCipherCount = 0
        val entries = ArrayList<DecryptedServerEntry>()
        for (keyName in root.keySet()) {
            val serverObj = root.get(keyName)?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val encryptedUrl = serverObj.stringOrNull("url") ?: continue
            nonEmptyCipherCount++
            val decrypted = decryptUrlPayload(encryptedUrl, hexKey) ?: continue
            entries.add(
                DecryptedServerEntry(
                    serverName = keyName.trim(),
                    url = decrypted,
                    language = serverObj.stringOrNull("language") ?: "Original audio",
                    type = serverObj.stringOrNull("type")?.lowercase(Locale.US) ?: ""
                )
            )
        }
        val ordered = entries.sortedWith(
            compareBy<DecryptedServerEntry> {
                val idx = PRIORITY_SERVER_ORDER.indexOfFirst { p -> p.equals(it.serverName, ignoreCase = true) }
                if (idx >= 0) idx else PRIORITY_SERVER_ORDER.size
            }.thenBy { it.serverName }
        )
        return ordered to nonEmptyCipherCount
    }

    private suspend fun refreshHexKeyFromBundle(
        client: OkHttpClient,
        baseUrl: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): Boolean {
        val now = System.currentTimeMillis()
        if (now - cachedHexKeyAtMs < 60_000L) return false
        return keyRefreshMutex.withLock {
            if (System.currentTimeMillis() - cachedHexKeyAtMs < 60_000L) return@withLock false
            val embedUrl = if (isTv) {
                "$baseUrl/embed/tv/$tmdbId/$season/$episode"
            } else {
                "$baseUrl/embed/movie/$tmdbId"
            }
            val htmlRes = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = embedUrl,
                headers = mapOf("User-Agent" to CHROME_USER_AGENT),
                timeoutMs = 5_000L,
                maxBodyBytes = 512 * 1024
            ) ?: return@withLock false
            val scriptRel = SCRIPT_SRC_REGEX.find(htmlRes.body)?.groupValues?.getOrNull(1)
                ?: return@withLock false
            val jsUrl = HlsManifestInspectHelper.resolveRelativeUri(scriptRel, baseUrl)
            val jsRes = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = jsUrl,
                headers = mapOf("User-Agent" to CHROME_USER_AGENT, "Referer" to embedUrl),
                timeoutMs = 6_000L,
                maxBodyBytes = 3 * 1024 * 1024
            ) ?: return@withLock false
            val newKey = parseHexKeyFromJs(jsRes.body) ?: return@withLock false
            cachedHexKey = newKey
            cachedHexKeyAtMs = System.currentTimeMillis()
            true
        }
    }

    private suspend fun fetchAllSubtitles(
        client: OkHttpClient,
        subBaseUrl: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int,
        imdbId: String?
    ): List<SubtitleItem> = coroutineScope {
        val vdrkJobs = buildVdrkSubUrls(subBaseUrl, tmdbId, isTv, season, episode).map { url ->
            async {
                val res = HlsManifestInspectHelper.executeHttp(
                    client = client,
                    url = url,
                    headers = mapOf("User-Agent" to CHROME_USER_AGENT),
                    timeoutMs = 3_000L,
                    maxBodyBytes = 512 * 1024
                )
                if (res != null && res.code in 200..299) parseVdrkSubtitles(res.body) else emptyList()
            }
        }
        val vdrkMerged = vdrkJobs.awaitAll().flatten()
        if (vdrkMerged.isNotEmpty()) {
            return@coroutineScope VidSrcMovProvider.rankSubtitles(
                HlsManifestInspectHelper.mergeAndNormalizeSubtitles(vdrkMerged, maxTotal = 90)
            )
        }
        val cleanImdb = imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }
            ?: return@coroutineScope emptyList()
        val stremioBase = (stremioSubBaseOverrideForTest ?: DEFAULT_STREMIO_SUB_BASE).trimEnd('/')
        val stremioUrl = if (isTv) {
            "$stremioBase/subtitles/series/$cleanImdb:$season:$episode.json"
        } else {
            "$stremioBase/subtitles/movie/$cleanImdb.json"
        }
        val stremioRes = HlsManifestInspectHelper.executeHttp(
            client = client,
            url = stremioUrl,
            headers = mapOf("User-Agent" to CHROME_USER_AGENT),
            timeoutMs = 2_800L,
            maxBodyBytes = 512 * 1024
        )
        VidSrcMovProvider.rankSubtitles(
            VidSrcMovProvider.parseStremioSubtitles(stremioRes?.takeIf { it.code in 200..299 }?.body)
        )
    }

    private suspend fun verifySingleHlsOrProgressive(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>
    ): Pair<HlsManifestInspectHelper.MasterManifestInfo, String?>? {
        val headRes = HlsManifestInspectHelper.executeHttp(
            client = client,
            url = url,
            headers = headers,
            timeoutMs = 4_500L,
            maxBodyBytes = 192 * 1024
        ) ?: return null
        if (headRes.code !in 200..299) return null

        val effectiveUrl = headRes.finalUrl.ifBlank { url }
        val ct = headRes.contentType.lowercase(Locale.US)
        if (!headRes.body.contains("#EXTM3U")) {
            val isDirectVideo = ct.startsWith("video/") ||
                url.substringBefore('?').endsWith(".mp4", ignoreCase = true) ||
                url.substringBefore('?').endsWith(".mkv", ignoreCase = true) ||
                HlsManifestInspectHelper.isMpegTsOrIsobmffHeader(headRes.rawBytes)
            return if (isDirectVideo) {
                HlsManifestInspectHelper.MasterManifestInfo(
                    isMaster = false,
                    variants = emptyList(),
                    hasSeparateAudioMedia = false,
                    audioLanguages = emptyList(),
                    embeddedSubtitles = emptyList()
                ) to null
            } else null
        }

        val manifest = HlsManifestInspectHelper.parseManifest(headRes.body, effectiveUrl)
        val candidateChildren: List<Pair<String, String>> = if (manifest.isMaster) {
            manifest.variants.take(2).mapNotNull { variant ->
                val childRes = HlsManifestInspectHelper.executeHttp(
                    client = client,
                    url = variant.playlistUrl,
                    headers = headers,
                    timeoutMs = 4_500L,
                    maxBodyBytes = 192 * 1024
                )
                if (childRes != null && childRes.code in 200..299 && childRes.body.contains("#EXTM3U")) {
                    childRes.body to childRes.finalUrl.ifBlank { variant.playlistUrl }
                } else null
            }
        } else {
            listOf(headRes.body to effectiveUrl)
        }

        for ((childBody, childBaseUrl) in candidateChildren) {
            val probeTarget = HlsManifestInspectHelper.extractFirstProbeTarget(childBody, childBaseUrl)
                ?: continue
            val segHeaders = LinkedHashMap(headers).apply { put("Range", probeTarget.rangeHeader) }
            val segRes = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = probeTarget.url,
                headers = segHeaders,
                timeoutMs = 3_800L,
                maxBodyBytes = 1024
            ) ?: continue
            if (segRes.code !in 200..399 || segRes.rawBytes.isEmpty()) continue
            val headText = segRes.body.take(64).trimStart()
            if (headText.startsWith("{") || HTML_ERROR_REGEX.containsMatchIn(headText)) continue
            // Reject dummy 72-byte WebP/PNG decoys (e.g., Nova planetaryodyssey) while allowing
            // real 0x47 MPEG-TS / ISO-BMFF CDNs disguised as image/jpeg (Astra, Lyra, Elara, Vega).
            if (HlsManifestInspectHelper.isMpegTsOrIsobmffHeader(segRes.rawBytes)) {
                return manifest to probeTarget.url
            }
            val segCt = segRes.contentType.lowercase(Locale.US)
            if (segCt.startsWith("video/") || segCt.contains("octet-stream")) {
                return manifest to probeTarget.url
            }
        }
        return null
    }

    suspend fun extractStreams(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        imdbId: String? = null,
        originalLanguage: String? = null,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (tmdbId <= 0) return@withContext emptyList()
        extractionOverrideForTest?.let { override ->
            val mocked = override(tmdbId, title, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        val client = activeClient()
        val baseUrl = activeBaseUrl(client)
        val subBaseUrl = activeSubBaseUrl(client)
        val safeSeason = season.coerceAtLeast(1)
        val safeEpisode = episode.coerceAtLeast(1)
        val apiUrl = buildApiUrl(baseUrl, tmdbId, isTv, safeSeason, safeEpisode)
        val apiHeaders = mapOf(
            "User-Agent" to CHROME_USER_AGENT,
            "Referer" to "$baseUrl/",
            "Origin" to baseUrl,
            "Accept" to "application/json, text/plain, */*"
        )
        val mediaHeaders = mapOf(
            "User-Agent" to CHROME_USER_AGENT,
            "Referer" to "$baseUrl/",
            "Origin" to baseUrl
        )

        try {
            coroutineScope {
                val subsDeferred = async {
                    fetchAllSubtitles(client, subBaseUrl, tmdbId, isTv, safeSeason, safeEpisode, imdbId)
                }
                val apiDeferred = async {
                    HlsManifestInspectHelper.executeHttp(
                        client = client,
                        url = apiUrl,
                        headers = apiHeaders,
                        timeoutMs = 5_500L,
                        maxBodyBytes = 256 * 1024
                    )
                }

                val apiRes = apiDeferred.await() ?: return@coroutineScope emptyList()
                if (apiRes.code !in 200..299 || apiRes.body.isBlank()) return@coroutineScope emptyList()

                var (decryptedEntries, cipherCount) = parseEncryptedServerMap(apiRes.body, activeHexKey())
                if (decryptedEntries.isEmpty() && cipherCount > 0 && hexKeyOverrideForTest == null) {
                    if (refreshHexKeyFromBundle(client, baseUrl, tmdbId, isTv, safeSeason, safeEpisode)) {
                        val reparsed = parseEncryptedServerMap(apiRes.body, activeHexKey())
                        decryptedEntries = reparsed.first
                    }
                }
                if (decryptedEntries.isEmpty()) return@coroutineScope emptyList()

                val primaryEntries = decryptedEntries.filter {
                    !DEPRIORITIZED_CDN_HOST_REGEX.containsMatchIn(it.url)
                }.ifEmpty { decryptedEntries }
                val fallbackEntries = decryptedEntries.filter {
                    DEPRIORITIZED_CDN_HOST_REGEX.containsMatchIn(it.url)
                }

                suspend fun probeBatch(batch: List<DecryptedServerEntry>): List<Pair<Long, StreamItem>> =
                    coroutineScope {
                        batch.map { entry ->
                            async {
                                val tStartNs = System.nanoTime()
                                val entryItems = ArrayList<Pair<Long, StreamItem>>()

                                // First check whether URL is a VidRock JSON resolution array (_Z) or direct stream
                                val firstCheck = HlsManifestInspectHelper.executeHttp(
                                    client = client,
                                    url = entry.url,
                                    headers = mediaHeaders,
                                    timeoutMs = 4_200L,
                                    maxBodyBytes = 64 * 1024
                                )
                                val jsonQualities = if (firstCheck != null && firstCheck.code in 200..299) {
                                    parseJsonQualityArray(firstCheck.body)
                                } else {
                                    emptyList()
                                }

                                val externalSubs = withTimeoutOrNull(2_400L) { subsDeferred.await() }.orEmpty()

                                if (jsonQualities.isNotEmpty()) {
                                    val verifiedFeeds = jsonQualities.map { feed ->
                                        async {
                                            val verified = verifySingleHlsOrProgressive(client, feed.url, mediaHeaders)
                                                ?: return@async null
                                            val (manifest, firstSegUrl) = verified
                                            val probeMs = TimeUnit.NANOSECONDS.toMillis(
                                                (System.nanoTime() - tStartNs).coerceAtLeast(0L)
                                            )
                                            val mergedSubs = VidSrcMovProvider.rankSubtitles(
                                                HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
                                                    manifest.embeddedSubtitles,
                                                    externalSubs
                                                )
                                            )
                                            val item = buildStreamItem(
                                                entry = entry,
                                                streamUrl = feed.url,
                                                headers = mediaHeaders,
                                                manifest = manifest,
                                                firstSegmentUrl = firstSegUrl,
                                                explicitQuality = feed.qualityLabel,
                                                title = title,
                                                subtitles = mergedSubs,
                                                originalLanguage = originalLanguage
                                            )
                                            probeMs to item
                                        }
                                    }.awaitAll().filterNotNull()
                                    entryItems.addAll(verifiedFeeds)
                                } else {
                                    val verified = verifySingleHlsOrProgressive(client, entry.url, mediaHeaders)
                                    if (verified != null) {
                                        val (manifest, firstSegUrl) = verified
                                        val probeMs = TimeUnit.NANOSECONDS.toMillis(
                                            (System.nanoTime() - tStartNs).coerceAtLeast(0L)
                                        )
                                        val mergedSubs = VidSrcMovProvider.rankSubtitles(
                                            HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
                                                manifest.embeddedSubtitles,
                                                externalSubs
                                            )
                                        )
                                        val item = buildStreamItem(
                                            entry = entry,
                                            streamUrl = entry.url,
                                            headers = mediaHeaders,
                                            manifest = manifest,
                                            firstSegmentUrl = firstSegUrl,
                                            explicitQuality = null,
                                            title = title,
                                            subtitles = mergedSubs,
                                            originalLanguage = originalLanguage
                                        )
                                        entryItems.add(probeMs to item)
                                    }
                                }

                                entryItems.forEach { (_, item) -> onStreamFound(item) }
                                entryItems
                            }
                        }.awaitAll().flatten()
                    }

                var collected = probeBatch(primaryEntries)
                if (collected.isEmpty() && fallbackEntries.isNotEmpty()) {
                    collected = probeBatch(fallbackEntries)
                }

                val sorted = collected
                    .distinctBy { it.second.url }
                    .sortedWith(
                        compareByDescending<Pair<Long, StreamItem>> {
                            if (it.second.audioLanguages.contains("hi")) 1 else 0
                        }.thenByDescending { qualityRank(it.second.qualityBadge) }
                            .thenBy { it.first }
                    )
                    .map { it.second }

                if (sorted.isNotEmpty()) {
                    Log.i(TAG, "Resolved ${sorted.size} VidRock stream(s) for tmdb=$tmdbId")
                }
                sorted
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "VidRock extraction error for tmdb=$tmdbId: ${e.message}")
            emptyList()
        }
    }

    private fun buildStreamItem(
        entry: DecryptedServerEntry,
        streamUrl: String,
        headers: Map<String, String>,
        manifest: HlsManifestInspectHelper.MasterManifestInfo,
        firstSegmentUrl: String?,
        explicitQuality: String?,
        title: String,
        subtitles: List<SubtitleItem>,
        originalLanguage: String?
    ): StreamItem {
        val inferredFromUrl = PATH_RES_REGEX.find(streamUrl)?.groupValues?.getOrNull(1)?.let { "${it}p" }
        val inferredFromSeg = firstSegmentUrl?.let { seg ->
            PATH_RES_REGEX.find(seg)?.groupValues?.getOrNull(1)?.let { "${it}p" }
        }
        val rawBadge = explicitQuality?.takeUnless { it.equals("Auto", ignoreCase = true) }
            ?: manifest.variants.firstOrNull()?.qualityLabel?.takeUnless { it.equals("Auto", ignoreCase = true) }
            ?: inferredFromUrl
            ?: inferredFromSeg
            ?: "Auto"
        val topQuality = normalizeQualityLabel(rawBadge, 0, streamUrl)
        val qualityChain = manifest.variants.map { it.qualityLabel }.distinct()
            .takeIf { it.isNotEmpty() }?.joinToString("/") ?: topQuality

        val (audioInfo, audioLangs, isMulti) = resolveAudioMetadata(
            manifestLangs = manifest.audioLanguages,
            serverLang = entry.language,
            originalLanguage = originalLanguage
        )
        val serverLabel = buildString {
            append("VidRock ").append(entry.serverName)
            if (isMulti) {
                append(" (Multi-Audio)")
            } else if (audioInfo != "English" && audioInfo != "Original Audio") {
                append(" (").append(audioInfo).append(')')
            } else if (entry.language.equals("OST", ignoreCase = true)) {
                append(" (OST)")
            }
            if (qualityChain != "Auto") {
                append(" · ").append(qualityChain)
            }
        }
        val cleanPath = streamUrl.substringBefore('?').lowercase(Locale.US)
        val isMp4 = entry.type == "mp4" || cleanPath.endsWith(".mp4") || cleanPath.endsWith(".mkv")
        return StreamItem(
            url = streamUrl,
            headers = headers,
            mediaType = if (isMp4) StreamMediaType.PROGRESSIVE else StreamMediaType.HLS,
            mimeType = if (isMp4) MimeTypes.VIDEO_MP4 else MimeTypes.APPLICATION_M3U8,
            title = title,
            subtitles = subtitles,
            providerId = PROVIDER_ID,
            providerName = PROVIDER_NAME,
            serverName = serverLabel,
            qualityBadge = topQuality,
            audioInfo = audioInfo,
            audioLanguages = audioLangs,
            isMultiAudio = isMulti,
            isDirectFile = isMp4,
            stripDefaultReferer = true
        )
    }

    private fun resolveAudioMetadata(
        manifestLangs: List<String>,
        serverLang: String,
        originalLanguage: String?
    ): Triple<String, List<String>, Boolean> {
        val detected = LinkedHashSet<String>()
        manifestLangs.mapTo(detected) { AudioLanguageDetector.normalizeLanguageCode(it) }
        val cleanSrv = serverLang.trim()
        if (cleanSrv.isNotBlank() &&
            !cleanSrv.equals("Original", ignoreCase = true) &&
            !cleanSrv.equals("Original audio", ignoreCase = true) &&
            !cleanSrv.equals("Unknown", ignoreCase = true) &&
            !cleanSrv.equals("OST", ignoreCase = true)
        ) {
            detected.add(AudioLanguageDetector.normalizeLanguageCode(cleanSrv))
        }
        if (detected.isEmpty()) {
            when {
                !originalLanguage.isNullOrBlank() -> detected.add(AudioLanguageDetector.normalizeLanguageCode(originalLanguage))
                else -> detected.add("en")
            }
        }
        val langs = detected.toList()
        val isMulti = langs.size > 1
        val info = when {
            cleanSrv.equals("OST", ignoreCase = true) -> "OST"
            isMulti -> langs.joinToString(" + ") { AudioLanguageDetector.getDisplayLanguage(it) }
            langs.size == 1 -> AudioLanguageDetector.getDisplayLanguage(langs.first()).ifBlank { "English" }
            else -> "Original Audio"
        }
        return Triple(info, langs, isMulti)
    }

    private fun normalizeQualityLabel(rawLabel: String?, height: Int, url: String): String {
        val label = rawLabel?.trim().orEmpty()
        return when {
            height >= 2160 || label.contains("2160") || label.equals("4K", ignoreCase = true) -> "4K"
            height >= 1440 || label.contains("1440") -> "1440p"
            height >= 1080 || label.contains("1080") -> "1080p"
            height >= 720 || label.contains("720") -> "720p"
            height >= 480 || label.contains("480") -> "480p"
            height >= 360 || label.contains("360") -> "360p"
            height > 0 -> "${height}p"
            else -> PATH_RES_REGEX.find(url)?.groupValues?.getOrNull(1)?.let { "${it}p" } ?: "Auto"
        }
    }

    private fun qualityRank(badge: String): Int = when {
        badge.contains("4K", ignoreCase = true) || badge.contains("2160") -> 2160
        badge.contains("1440") -> 1440
        badge.contains("1080") -> 1080
        badge.contains("720") -> 720
        badge.contains("480") -> 480
        badge.contains("360") -> 360
        else -> 0
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return el.asString?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.intOrNull(key: String): Int? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return runCatching { el.asInt }.getOrNull()
    }
}
