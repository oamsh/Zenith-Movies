package com.oam.zenithmovies.data.repository

import android.content.Context
import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.data.api.TmdbApiService
import com.oam.zenithmovies.data.provider.VidRiftProvider
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/**
 * Enterprise Multi-Source Subtitle Engine.
 *
 * Implements Vega App's multi-source architecture:
 * 1. Provider Manifest Subtitles (Direct stream-synchronized .vtt/.srt tracks).
 * 2. OpenSubtitles REST API with User-Agent 'VLSub 0.10.2' & full release name parsing.
 * 3. Stremio OpenSubtitles v3 CDN unblocked fallback.
 * 4. WingSubtitles TMDB CDN.
 * 5. Local high-speed disk caching with transparent GZIP decompression and 0ms latency.
 */
object SubtitleRepository {

    private const val TAG = "SubtitleRepository"
    private const val USER_AGENT_VLSUB = "VLSub 0.10.2"
    private val gson = Gson()

    private val fastClient by lazy {
        NetworkClient.defaultOkHttpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    data class OpenSubtitleResult(
        val id: String,
        val languageCode: String,
        val languageName: String,
        val movieName: String,
        val releaseName: String,
        val uploader: String,
        val downloadUrl: String,
        val format: String,
        val season: String? = null,
        val episode: String? = null
    )

    private data class StremioResponse(
        @SerializedName("subtitles") val subtitles: List<StremioSubtitleEntry>?
    )

    private data class StremioSubtitleEntry(
        @SerializedName("id") val id: String?,
        @SerializedName("url") val url: String?,
        @SerializedName("lang") val lang: String?,
        @SerializedName("subtitleFileName") val subtitleFileName: String?,
        @SerializedName("movieReleaseName") val movieReleaseName: String?
    )

    private data class WingSubtitleEntry(
        @SerializedName("url") val url: String?,
        @SerializedName("display") val display: String?,
        @SerializedName("language") val language: String?,
        @SerializedName("type") val type: String?
    )

    private data class WingSubtitlesEnvelope(
        @SerializedName("subtitles") val subtitles: List<WingSubtitleEntry>?
    )

    internal fun syncQualityScore(releaseOrLabel: String?): Int {
        val lower = releaseOrLabel.orEmpty().lowercase()
        if (lower.contains("cam") ||
            lower.contains("hdts") ||
            lower.contains("hdtc") ||
            lower.contains("telesync") ||
            lower.contains("dvdscr") ||
            Regex("""\b(ts|tc|scr|r5)\b""").containsMatchIn(lower)
        ) {
            return -100
        }
        var score = 0
        if (lower.contains("web-dl") || lower.contains("webdl") || lower.contains("webrip") || Regex("""\bweb\b""").containsMatchIn(lower)) {
            score += 40
        }
        if (lower.contains("nf") || lower.contains("amzn") || lower.contains("dsnp") || lower.contains("atvp") || lower.contains("hmax")) {
            score += 20
        }
        if (lower.contains("bluray") || lower.contains("bdrip") || lower.contains("brrip")) {
            score += 5
        }
        if (lower.contains("utf8") || lower.contains("sync") || lower.contains("proper") || lower.contains("repack")) {
            score += 10
        }
        return score
    }

    /**
     * Smart Hybrid subtitle filter:
     * By default shows only tracks originating from the active stream/provider (`SERVER`,
     * `EMBEDDED`) or user-selected `LOCAL` files, keeping third-party OpenSubtitles/Wing
     * matches hidden until the user requests them via [includeOnlineSubtitles].
     */
    internal fun filterVisibleExternalSubtitles(
        streamSubtitles: List<SubtitleItem>,
        localSubtitles: List<SubtitleItem>,
        onlineSubtitles: List<SubtitleItem>,
        includeOnlineSubtitles: Boolean
    ): List<SubtitleItem> {
        val base = (localSubtitles + streamSubtitles).filter {
            it.source != SubtitleSource.OPENSUBTITLES
        }
        val combined = if (includeOnlineSubtitles) {
            base + onlineSubtitles
        } else {
            base
        }
        return combined.distinctBy { it.url }
    }

    private data class OpenSubRestEntry(
        @SerializedName("IDSubtitleFile") val idSubtitleFile: String?,
        @SerializedName("ISO639") val iso639: String?,
        @SerializedName("LanguageName") val languageName: String?,
        @SerializedName("SubLanguageID") val subLanguageId: String?,
        @SerializedName("MovieName") val movieName: String?,
        @SerializedName("MovieReleaseName") val movieReleaseName: String?,
        @SerializedName("InfoReleaseGroup") val infoReleaseGroup: String?,
        @SerializedName("UserNickName") val userNickName: String?,
        @SerializedName("SubFileName") val subFileName: String?,
        @SerializedName("SubDownloadLink") val subDownloadLink: String?,
        @SerializedName("SubFormat") val subFormat: String?,
        @SerializedName("SeriesSeason") val seriesSeason: String?,
        @SerializedName("SeriesEpisode") val seriesEpisode: String?
    )

    val supportedLanguages = listOf(
        "all" to "All Languages",
        "eng" to "English",
        "hin" to "Hindi",
        "spa" to "Spanish",
        "fre" to "French",
        "ger" to "German",
        "ita" to "Italian",
        "por" to "Portuguese",
        "rus" to "Russian",
        "ara" to "Arabic",
        "tur" to "Turkish",
        "ind" to "Indonesian",
        "kor" to "Korean",
        "chi" to "Chinese",
        "jpn" to "Japanese",
        "tam" to "Tamil",
        "tel" to "Telugu",
        "ben" to "Bengali",
        "urd" to "Urdu",
        "pol" to "Polish",
        "dut" to "Dutch",
        "swe" to "Swedish"
    )

    private val languageMap = mapOf(
        "eng" to "English",
        "en" to "English",
        "hin" to "Hindi",
        "hi" to "Hindi",
        "spa" to "Spanish",
        "es" to "Spanish",
        "fre" to "French",
        "fra" to "French",
        "fr" to "French",
        "ger" to "German",
        "deu" to "German",
        "de" to "German",
        "ita" to "Italian",
        "it" to "Italian",
        "por" to "Portuguese",
        "pt" to "Portuguese",
        "pob" to "Portuguese (BR)",
        "rus" to "Russian",
        "ru" to "Russian",
        "ara" to "Arabic",
        "ar" to "Arabic",
        "tur" to "Turkish",
        "tr" to "Turkish",
        "ind" to "Indonesian",
        "id" to "Indonesian",
        "kor" to "Korean",
        "ko" to "Korean",
        "chi" to "Chinese",
        "zho" to "Chinese",
        "zh" to "Chinese",
        "jpn" to "Japanese",
        "ja" to "Japanese",
        "tam" to "Tamil",
        "ta" to "Tamil",
        "tel" to "Telugu",
        "te" to "Telugu",
        "ben" to "Bengali",
        "bn" to "Bengali",
        "urd" to "Urdu",
        "ur" to "Urdu",
        "pol" to "Polish",
        "pl" to "Polish",
        "dut" to "Dutch",
        "nld" to "Dutch",
        "nl" to "Dutch"
    )

    fun getLanguageDisplayName(code: String?): String {
        if (code.isNullOrBlank()) return "Unknown"
        val lower = code.lowercase().trim()
        languageMap[lower]?.let { return it }

        return try {
            val loc = Locale.forLanguageTag(lower)
            val name = loc.displayLanguage
            if (name.isNotBlank()) name else lower.uppercase()
        } catch (_: Exception) {
            code.uppercase()
        }
    }

    /**
     * Interactive online subtitle search using OpenSubtitles REST API (Vega architecture).
     */
    suspend fun searchOpenSubtitlesOnline(
        query: String? = null,
        imdbId: String? = null,
        season: Int? = null,
        episode: Int? = null,
        subLanguageId: String = "all"
    ): List<OpenSubtitleResult> = withContext(Dispatchers.IO) {
        val cleanImdb = imdbId?.replace("tt", "")?.trim()?.padStart(7, '0')
        val pathBuilder = StringBuilder("https://rest.opensubtitles.org/search")

        if (episode != null && episode > 0) {
            pathBuilder.append("/episode-$episode")
        }
        if (!cleanImdb.isNullOrBlank()) {
            pathBuilder.append("/imdbid-$cleanImdb")
        } else if (!query.isNullOrBlank()) {
            val encodedQuery = URLEncoder.encode(query.trim().lowercase(), "UTF-8")
            pathBuilder.append("/query-$encodedQuery")
        }
        if (season != null && season > 0) {
            pathBuilder.append("/season-$season")
        }
        if (subLanguageId.isNotBlank() && subLanguageId != "all") {
            pathBuilder.append("/sublanguageid-$subLanguageId")
        }

        val requestUrl = pathBuilder.toString()
        Log.i(TAG, "Executing OpenSubtitles search: $requestUrl")

        try {
            val request = Request.Builder()
                .url(requestUrl)
                .header("User-Agent", USER_AGENT_VLSUB)
                .header("x-user-agent", USER_AGENT_VLSUB)
                .header("Accept", "application/json")
                .build()

            val response = fastClient.newCall(request).execute()
            if (!response.isSuccessful) {
                Log.w(TAG, "OpenSubtitles search failed HTTP ${response.code}")
                return@withContext emptyList()
            }

            val body = response.body?.string().orEmpty().trim()
            if (!body.startsWith("[")) return@withContext emptyList()

            val listType = object : TypeToken<List<OpenSubRestEntry>>() {}.type
            val entries: List<OpenSubRestEntry> = gson.fromJson(body, listType) ?: return@withContext emptyList()

            entries.mapNotNull { entry ->
                val rawLink = entry.subDownloadLink?.trim() ?: return@mapNotNull null
                if (rawLink.isBlank()) return@mapNotNull null

                val cleanLink = rawLink
                    .replace("/filead/", "/file/")
                    .replace("/src-api/", "/subencoding-utf8/src-api/")
                    .replace(".gz", "")

                val langCode = entry.iso639 ?: entry.subLanguageId ?: "en"
                val release = entry.movieReleaseName?.takeIf { it.isNotBlank() }
                    ?: entry.infoReleaseGroup?.takeIf { it.isNotBlank() }
                    ?: entry.subFileName?.takeIf { it.isNotBlank() }
                    ?: "Standard"

                OpenSubtitleResult(
                    id = entry.idSubtitleFile ?: cleanLink.hashCode().toString(),
                    languageCode = langCode,
                    languageName = entry.languageName ?: getLanguageDisplayName(langCode),
                    movieName = entry.movieName.orEmpty(),
                    releaseName = release,
                    uploader = entry.userNickName.orEmpty(),
                    downloadUrl = cleanLink,
                    format = entry.subFormat ?: "srt",
                    season = entry.seriesSeason,
                    episode = entry.seriesEpisode
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error executing OpenSubtitles search: ${e.message}", e)
            emptyList()
        }
    }

    /**
     * Automatic pre-fetch of multi-provider external subtitles for a movie or TV episode.
     * Merges OpenSubtitles REST + Stremio CDN + WingSubtitles CDN.
     */
    suspend fun fetchSubtitles(
        tmdbId: Int,
        isTv: Boolean,
        season: Int = 1,
        episode: Int = 1
    ): List<SubtitleItem> = withContext(Dispatchers.IO) {
        try {
            val wingSubs = fetchWingSubtitles(tmdbId, isTv, season, episode)
            val imdbId = resolveImdbId(tmdbId, isTv)

            val openSubs = if (!imdbId.isNullOrBlank()) {
                val directOpen = searchOpenSubtitlesOnline(
                    imdbId = imdbId,
                    season = if (isTv) season else null,
                    episode = if (isTv) episode else null
                )
                if (directOpen.isNotEmpty()) {
                    directOpen.map { item ->
                        val mime = if (item.format.equals("vtt", ignoreCase = true)) {
                            MimeTypes.TEXT_VTT
                        } else {
                            MimeTypes.APPLICATION_SUBRIP
                        }
                        val cleanRelease = item.releaseName
                            .replace(Regex("""(?i)\.(srt|vtt)$"""), "")
                            .take(45)

                        val label = "${item.languageName} • $cleanRelease"
                        SubtitleItem(
                            url = item.downloadUrl,
                            language = item.languageCode,
                            label = label,
                            mimeType = mime,
                            source = SubtitleSource.OPENSUBTITLES,
                            releaseName = item.releaseName
                        )
                    }
                } else {
                    fetchStremioSubtitles(imdbId, isTv, season, episode)
                }
            } else {
                emptyList()
            }

            val merged = (openSubs + wingSubs)
                .distinctBy { it.url }
                .sortedByDescending { syncQualityScore(it.releaseName ?: it.label) }
            Log.i(TAG, "Resolved ${merged.size} total external subtitles for TMDB $tmdbId")
            merged
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching external subtitles: ${e.message}", e)
            emptyList()
        }
    }

    private fun fetchWingSubtitles(
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<SubtitleItem> {
        val url = if (isTv) {
            "https://subs.wing.st/subtitles?tmdb=$tmdbId&season=$season&episode=$episode"
        } else {
            "https://subs.wing.st/subtitles?tmdb=$tmdbId"
        }
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Origin", "https://cinejoy.pk")
                .header("Referer", "https://cinejoy.pk/")
                .build()
            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string().orEmpty().trim()
                val entries: List<WingSubtitleEntry> = when {
                    body.startsWith("[") -> {
                        val listType = object : TypeToken<List<WingSubtitleEntry>>() {}.type
                        gson.fromJson<List<WingSubtitleEntry>>(body, listType).orEmpty()
                    }
                    body.startsWith("{") -> {
                        gson.fromJson(body, WingSubtitlesEnvelope::class.java)?.subtitles.orEmpty()
                    }
                    else -> emptyList()
                }
                entries.mapNotNull { entry ->
                    val subUrl = entry.url?.trim()
                    if (subUrl.isNullOrBlank()) return@mapNotNull null
                    val lang = entry.language?.take(2)?.lowercase() ?: "en"
                    val label = entry.display?.takeIf { it.isNotBlank() } ?: getLanguageDisplayName(lang)
                    val mime = if (entry.type.equals("vtt", ignoreCase = true) || subUrl.contains(".vtt", ignoreCase = true)) {
                        MimeTypes.TEXT_VTT
                    } else {
                        MimeTypes.APPLICATION_SUBRIP
                    }
                    SubtitleItem(
                        url = subUrl,
                        language = lang,
                        label = "$label • Wing CDN",
                        mimeType = mime,
                        source = SubtitleSource.OPENSUBTITLES,
                        releaseName = "Wing CDN"
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchStremioSubtitles(
        imdbId: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<SubtitleItem> {
        val cleanImdb = if (imdbId.startsWith("tt")) imdbId else "tt$imdbId"
        val url = if (isTv) {
            "https://opensubtitles-v3.strem.io/subtitles/series/$cleanImdb:$season:$episode.json"
        } else {
            "https://opensubtitles-v3.strem.io/subtitles/movie/$cleanImdb.json"
        }

        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0")
                .header("Accept", "application/json")
                .build()

            val response = fastClient.newCall(request).execute()
            if (!response.isSuccessful) return emptyList()

            val body = response.body?.string().orEmpty()
            if (body.isBlank() || body.startsWith("<")) return emptyList()

            val stremioResp = gson.fromJson(body, StremioResponse::class.java)
            val entries = stremioResp.subtitles.orEmpty()
            if (entries.isEmpty()) return emptyList()

            val results = mutableListOf<SubtitleItem>()
            val seenCounts = mutableMapOf<String, Int>()

            for (entry in entries) {
                val subUrl = entry.url?.trim() ?: continue
                if (subUrl.isBlank()) continue
                val langCode = entry.lang?.lowercase() ?: "und"
                val langName = getLanguageDisplayName(langCode)

                val count = seenCounts.getOrDefault(langCode, 0)
                if (count >= 5) continue
                seenCounts[langCode] = count + 1

                val rel = entry.movieReleaseName ?: entry.subtitleFileName ?: ""
                val cleanRel = rel.replace(Regex("""(?i)\.(srt|vtt)$"""), "").take(40)
                val label = if (cleanRel.isNotBlank()) "$langName • $cleanRel" else "$langName (${count + 1})"

                results.add(
                    SubtitleItem(
                        url = subUrl,
                        language = langCode,
                        label = label,
                        mimeType = MimeTypes.APPLICATION_SUBRIP,
                        source = SubtitleSource.OPENSUBTITLES,
                        releaseName = rel
                    )
                )
            }
            results
        } catch (e: Exception) {
            Log.w(TAG, "Stremio subtitle fetch error: ${e.message}")
            emptyList()
        }
    }

    /**
     * Downloads a subtitle file to local app cache and transparently decompresses GZIP if needed.
     */
    suspend fun downloadSubtitleFile(
        context: Context,
        sub: SubtitleItem,
        headers: Map<String, String> = emptyMap()
    ): File? = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "subtitles").apply { mkdirs() }
            val hash = (sub.url.hashCode().toLong() and 0xFFFFFFFFL).toString(16)
            val extension = if (sub.mimeType == MimeTypes.TEXT_VTT || sub.url.contains(".vtt", ignoreCase = true)) {
                "vtt"
            } else {
                "srt"
            }
            val target = File(dir, "$hash.$extension")

            if (target.exists() && target.length() > 0) {
                val preview = runCatching { target.readText(Charsets.UTF_8).take(128).trimStart().lowercase() }.getOrDefault("")
                if (!preview.startsWith("<html") && !preview.startsWith("<!doctype")) {
                    return@withContext target
                }
                runCatching { target.delete() }
            }

            Log.i(TAG, "Downloading subtitle file: ${sub.url}")
            val reqBuilder = Request.Builder()
                .url(sub.url)
                .header("Accept", "*/*")
            val isVidRiftSub = sub.url.contains("vidrift.net", ignoreCase = true) ||
                sub.url.contains("vidrift.in", ignoreCase = true)
            if (headers.isNotEmpty()) {
                headers.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank() &&
                        !k.equals("Accept-Encoding", ignoreCase = true) &&
                        !k.equals("Range", ignoreCase = true)
                    ) {
                        reqBuilder.header(k, v)
                    }
                }
                if (isVidRiftSub) {
                    if (headers.keys.none { it.equals("Referer", ignoreCase = true) }) {
                        reqBuilder.header("Referer", "https://embed.vidrift.net/")
                    }
                    if (headers.keys.none { it.equals("Sec-Fetch-Site", ignoreCase = true) }) {
                        reqBuilder.header("Sec-Fetch-Site", "same-origin")
                    }
                    if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                        reqBuilder.header("User-Agent", VidRiftProvider.CHROME_USER_AGENT)
                    }
                } else if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                    reqBuilder.header("User-Agent", USER_AGENT_VLSUB)
                }
            } else {
                if (isVidRiftSub) {
                    reqBuilder.header("Referer", "https://embed.vidrift.net/")
                    reqBuilder.header("Sec-Fetch-Site", "same-origin")
                    reqBuilder.header("User-Agent", VidRiftProvider.CHROME_USER_AGENT)
                } else {
                    reqBuilder.header("User-Agent", USER_AGENT_VLSUB)
                }
            }

            val response = fastClient.newCall(reqBuilder.build()).execute()
            if (!response.isSuccessful) {
                Log.w(TAG, "Subtitle download failed HTTP ${response.code}")
                return@withContext null
            }

            val rawBytes = response.body?.bytes() ?: return@withContext null
            val finalBytes = if (rawBytes.size >= 2 && rawBytes[0] == 0x1f.toByte() && rawBytes[1] == 0x8b.toByte()) {
                // Decompress GZIP payload
                GZIPInputStream(rawBytes.inputStream()).use { it.readBytes() }
            } else {
                rawBytes
            }
            val textPrefix = String(finalBytes, 0, minOf(finalBytes.size, 128), Charsets.UTF_8).trimStart().lowercase()
            if (finalBytes.isEmpty() || textPrefix.startsWith("<html") || textPrefix.startsWith("<!doctype")) {
                Log.w(TAG, "Subtitle payload rejected (empty or HTML response) for ${sub.url}")
                return@withContext null
            }

            target.writeBytes(finalBytes)
            Log.i(TAG, "Saved subtitle to cache: ${target.name} (${finalBytes.size} bytes)")
            target
        } catch (e: Exception) {
            Log.e(TAG, "Failed downloading subtitle: ${e.message}", e)
            null
        }
    }

    private suspend fun resolveImdbId(tmdbId: Int, isTv: Boolean): String? {
        return try {
            if (isTv) {
                TmdbApiService.instance.getTvExternalIds(tmdbId).imdbId
            } else {
                TmdbApiService.instance.getMovieExternalIds(tmdbId).imdbId
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to resolve IMDB ID: ${e.message}")
            null
        }
    }
}
