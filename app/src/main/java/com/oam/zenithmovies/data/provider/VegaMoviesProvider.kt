package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonParser
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.player.AudioLanguageDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Native Kotlin implementation of the official VegaMovies (1VegaMovies.tw / vegamovies.gallery)
 * and MoviesDrive multi-language dub and multi-audio release extractor from the Vega ecosystem.
 *
 * Scrapes direct high-speed streams explicitly tagged with localized dubs:
 * e.g., "{Hindi-English}", "{Hindi-Tamil-Telugu}", "4K 2160p 10Bit", "1080p WEB-DL [2.9GB]".
 * Resolves links across Google CDN (FastDL), Cloud AWS (Filepress), Cloudflare Workers (10Gbps),
 * Pixeldrain, and HubCloud / V-Cloud.
 */
object VegaMoviesProvider {

    private const val TAG = "VegaMoviesProvider"
    private const val DEFAULT_BASE_URL = "https://vegamovies.latino"
    private const val DEFAULT_DRIVE_BASE_URL = "https://new5.moviesdrive.cyou"
    private const val URLS_ENDPOINT =
        "https://raw.githubusercontent.com/Zenda-Cross/vega-providers/refs/heads/main/urls.json"
    private const val URL_CACHE_TTL_MS = 60L * 60L * 1000L

    @Volatile
    private var cachedDynamicBaseUrl: String? = null
    @Volatile
    private var cachedDynamicDriveBaseUrl: String? = null
    @Volatile
    private var cacheExpiryTime: Long = 0L

    private val MIRROR_URLS = listOf(
        "https://vegamovies.latino",
        "https://new1.vegamovies.lease",
        "https://vegamovies.gallery",
        "https://1vegamovies.tw",
        "https://vegamovies.yt",
        "https://vegamovies.pages.dev"
    )

    private val DRIVE_MIRRORS = listOf(
        "https://new5.moviesdrive.cyou",
        "https://moviesdrive.space",
        "https://moviesdrive.world",
        "https://moviesdrive.site"
    )

    internal val SERVER_PRIORITY_MAP = mapOf(
        "CF Storage" to 1,
        "Pixeldrain" to 2,
        "CF Mirror" to 3,
        "Gofile" to 4,
        "Buzzheavier" to 4,
        "Transfer.it" to 5,
        "CF Worker" to 6,
        "filepress" to 7,
        "ResumeCloud" to 7,
        "ResumeBot" to 7,
        "FastDl" to 8,
        "Instant Download" to 8,
        "HubCdn" to 8,
        "GDrive (download only)" to 10
    )

    internal data class DynamicBaseUrls(
        val vegaUrl: String?,
        val driveUrl: String?
    )

    internal fun parseDynamicUrlsJson(jsonStr: String): DynamicBaseUrls {
        val root = runCatching { JsonParser.parseString(jsonStr).asJsonObject }.getOrNull()
            ?: return DynamicBaseUrls(null, null)
        val vegaUrl = root.getAsJsonObject("Vega")?.get("url")
            ?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.trimEnd('/')
            ?.takeIf { it.startsWith("http") }
        val driveUrl = root.getAsJsonObject("drive")?.get("url")
            ?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.trimEnd('/')
            ?.takeIf { it.startsWith("http") }
        return DynamicBaseUrls(vegaUrl, driveUrl)
    }

    private suspend fun refreshDynamicUrlsIfNeeded(): Unit = withContext(Dispatchers.IO) {
        val remoteVega = ProviderCloudSupport.getRemoteServerConfig().providerUrls["Vega"]
            ?: ProviderCloudSupport.getRemoteServerConfig().providerUrls["vega"]
        val remoteDrive = ProviderCloudSupport.getRemoteServerConfig().providerUrls["drive"]
            ?: ProviderCloudSupport.getRemoteServerConfig().providerUrls["moviesdrive"]
        val now = System.currentTimeMillis()
        if (remoteVega == null && remoteDrive == null &&
            cachedDynamicBaseUrl != null && cachedDynamicDriveBaseUrl != null && now < cacheExpiryTime
        ) {
            return@withContext
        }
        try {
            ProviderCloudSupport.ensureDynamicRegistryLoaded(force = false)
            val vegaUrl = ProviderCloudSupport.getDynamicUrl("Vega", "")
                .takeIf { it.startsWith("http") }
            val driveUrl = ProviderCloudSupport.getDynamicUrl("drive", "")
                .takeIf { it.startsWith("http") }
            vegaUrl?.let {
                if (cachedDynamicBaseUrl != it) {
                    Log.i(TAG, "Discovered dynamic Vega base URL: $it")
                }
                cachedDynamicBaseUrl = it
            }
            driveUrl?.let {
                if (cachedDynamicDriveBaseUrl != it) {
                    Log.i(TAG, "Discovered dynamic Drive base URL: $it")
                }
                cachedDynamicDriveBaseUrl = it
            }
            if (vegaUrl != null || driveUrl != null) {
                cacheExpiryTime = System.currentTimeMillis() + URL_CACHE_TTL_MS
            }
        } catch (e: Exception) {
            Log.w(TAG, "Dynamic Vega/Drive URL fetch notice: ${e.message}")
        }
    }

    private suspend fun getDynamicBaseUrl(): String {
        refreshDynamicUrlsIfNeeded()
        return cachedDynamicBaseUrl ?: DEFAULT_BASE_URL
    }

    private suspend fun getDynamicDriveBaseUrl(): String {
        refreshDynamicUrlsIfNeeded()
        return cachedDynamicDriveBaseUrl ?: DEFAULT_DRIVE_BASE_URL
    }

    /**
     * Returns true when [url] is an intermediate locker or multi-host payload that
     * [resolveReleaseToStreams] can unwrap into direct playable streams.
     */
    fun isResolvableIntermediateUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val trimmed = url.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) return true
        return trimmed.contains("nexdrive", ignoreCase = true) ||
            trimmed.contains("vcloud", ignoreCase = true) ||
            trimmed.contains("hubcloud", ignoreCase = true) ||
            trimmed.contains("vegadrive", ignoreCase = true) ||
            trimmed.contains("gdflix", ignoreCase = true) ||
            trimmed.contains("gofile.io", ignoreCase = true) ||
            trimmed.contains("buzzheavier", ignoreCase = true) ||
            trimmed.contains("transfer.it", ignoreCase = true) ||
            trimmed.contains("search-recover", ignoreCase = true) ||
            trimmed.contains("mdrive", ignoreCase = true) ||
            trimmed.contains("filebee", ignoreCase = true) ||
            trimmed.contains("filepress", ignoreCase = true) ||
            (trimmed.contains("fastdl", ignoreCase = true) &&
                !trimmed.contains("googleusercontent.com", ignoreCase = true))
    }

    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36"
    private const val DEFAULT_HUBCLOUD_COOKIE =
        "ext_name=ojplmecpdpgccookcobabopnaifgidhf; xla=s4t"

    private val hostWafCookies = java.util.concurrent.ConcurrentHashMap<String, String>()

    private class RecordingCookieJar : okhttp3.CookieJar {
        private val cookies = mutableListOf<okhttp3.Cookie>()

        @Synchronized
        override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
            for (cookie in cookies) {
                this.cookies.removeAll {
                    it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path
                }
                this.cookies.add(cookie)
            }
        }

        @Synchronized
        override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> {
            val now = System.currentTimeMillis()
            cookies.removeAll { it.expiresAt < now }
            return cookies.filter { it.matches(url) }
        }
    }

    private fun extractHost(url: String): String {
        return try {
            URI(url).host.orEmpty().lowercase()
        } catch (_: Exception) {
            ""
        }
    }

    internal fun resolveCookieForHost(url: String, explicitCookie: String? = null): String? {
        if (!explicitCookie.isNullOrBlank()) {
            return com.oam.zenithmovies.core.network.CookieSyncManager.mergeCookieHeaders(url, explicitCookie)
                ?: explicitCookie
        }
        val host = extractHost(url)
        val inMemoryOrDefault = if (host.isNotBlank() && hostWafCookies[host] != null) {
            hostWafCookies[host]
        } else if (url.contains("hubcloud", true) || url.contains("vcloud", true)) {
            DEFAULT_HUBCLOUD_COOKIE
        } else {
            null
        }
        return com.oam.zenithmovies.core.network.CookieSyncManager.mergeCookieHeaders(url, inMemoryOrDefault)
            ?: inMemoryOrDefault
    }

    private fun executeIsolatedCall(request: Request): okhttp3.Response {
        val isolatedClient = fastClient.newBuilder()
            .cookieJar(RecordingCookieJar())
            .build()
        return isolatedClient.newCall(request).execute()
    }

    private val fastClient by lazy {
        NetworkClient.buildBaseClient()
            .cookieJar(okhttp3.CookieJar.NO_COOKIES)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    data class VegaReleaseCandidate(
        val fullTitle: String,
        val downloadUrl: String,
        val qualityBadge: String,
        val audioInfo: String,
        val sizeFormatted: String
    )

    /**
     * Searches VegaMovies (with MoviesDrive secondary fallback) and fetches candidate release items.
     */
    suspend fun fetchReleases(
        imdbId: String?,
        title: String,
        year: String,
        isTv: Boolean,
        season: Int
    ): List<VegaReleaseCandidate> = withContext(Dispatchers.IO) {
        val vegaCandidates = fetchVegaReleases(imdbId, title, year, isTv, season)
        if (vegaCandidates.isNotEmpty()) {
            vegaCandidates
        } else {
            fetchFromMoviesDrive(title, year, isTv, season)
        }
    }

    /**
     * Searches VegaMovies mirrors for release candidates matching [title] and [season].
     */
    internal suspend fun fetchVegaReleases(
        imdbId: String?,
        title: String,
        year: String,
        isTv: Boolean,
        season: Int,
        mirrorsOverride: List<String>? = null
    ): List<VegaReleaseCandidate> = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext emptyList()
        try {
            val cleanQuery = title.trim()
                .replace(Regex("""[:\-–_]"""), " ")
                .replace(Regex("""\s+"""), " ")
            val encodedQuery = URLEncoder.encode(cleanQuery, "UTF-8")

            var searchJsonStr: String? = null
            val dynamicBase = getDynamicBaseUrl()
            val remoteMirrors = ProviderCloudSupport.getRemoteServerConfig().vegaMirrors
            val mirrorsToTry = mirrorsOverride ?: (remoteMirrors + listOf(dynamicBase) + MIRROR_URLS).distinct()
            var activeBase = mirrorsToTry.firstOrNull() ?: dynamicBase

            for (mirror in mirrorsToTry) {
                val searchUrl = "$mirror/search.php?q=$encodedQuery&page=1"
                val res = fetchHtml(searchUrl)
                if (!res.isNullOrBlank() && res.contains("hits")) {
                    searchJsonStr = res
                    activeBase = mirror
                    break
                }
            }

            var candidates = emptyList<VegaReleaseCandidate>()

            if (!searchJsonStr.isNullOrBlank()) {
                val searchJson = runCatching { JsonParser.parseString(searchJsonStr).asJsonObject }.getOrNull()
                val hits = searchJson?.getAsJsonArray("hits")
                if (hits != null && hits.size() > 0) {
                    data class ScoredPostUrl(val url: String, val seasonMatchPriority: Int)
                    val matchedPosts = mutableListOf<ScoredPostUrl>()

                    for (i in 0 until minOf(hits.size(), 10)) {
                        val hitObj = hits.get(i)?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                        val doc = hitObj.getAsJsonObject("document") ?: continue
                        val postTitle = doc.get("post_title")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                        val permalink = doc.get("permalink")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                        val docImdbId = doc.get("imdb_id")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                        if (permalink.isBlank()) continue

                        if (TitleMatcher.isTrailerOrClip(postTitle)) continue

                        val isImdbMatch = !imdbId.isNullOrBlank() && docImdbId.isNotBlank() && docImdbId.equals(imdbId, ignoreCase = true)
                        if (!isImdbMatch && !TitleMatcher.isTitleMatch(title, postTitle, isTv)) continue

                        if (isTv && season > 0) {
                            val explicitSeasons = extractExplicitSeasonNumbers(postTitle)
                            if (explicitSeasons.isNotEmpty() && season !in explicitSeasons) {
                                continue
                            }
                        }

                        if (!isTv && year.isNotBlank() && !isImdbMatch) {
                            val cats = doc.getAsJsonArray("category")
                            val catText = buildString {
                                append(postTitle).append(" ")
                                if (cats != null) {
                                    for (elem in cats) {
                                        if (elem.isJsonPrimitive) append(elem.asString).append(" ")
                                    }
                                }
                            }
                            if (!TitleMatcher.isYearConsistent(year, catText)) {
                                continue
                            }
                        }

                        val fullUrl = if (permalink.startsWith("http")) {
                            permalink
                        } else {
                            "$activeBase/${permalink.trimStart('/')}"
                        }
                        val explicitPriority = if (isTv && season > 0 && season in extractExplicitSeasonNumbers(postTitle)) 1 else 0
                        matchedPosts.add(ScoredPostUrl(fullUrl, explicitPriority))
                    }

                    val postUrls = matchedPosts
                        .sortedByDescending { it.seasonMatchPriority }
                        .map { it.url }
                        .distinct()

                    if (postUrls.isNotEmpty()) {
                        // Fast-path: fetch the most relevant post first. If valid releases exist, skip remaining pages!
                        val firstUrl = postUrls.first()
                        val firstHtml = fetchHtml(firstUrl)
                        if (firstHtml != null) {
                            val firstCandidates = extractReleaseCandidates(firstHtml, isTv, season)
                            if (firstCandidates.isNotEmpty()) {
                                candidates = firstCandidates
                            }
                        }

                        // Fallback only if first post yielded zero release candidates
                        if (candidates.isEmpty() && postUrls.size > 1) {
                            for (postUrl in postUrls.drop(1).take(4)) {
                                val html = fetchHtml(postUrl) ?: continue
                                val nextCandidates = extractReleaseCandidates(html, isTv, season)
                                if (nextCandidates.isNotEmpty()) {
                                    candidates = nextCandidates
                                    break
                                }
                            }
                        }
                    }
                }
            }

            candidates
        } catch (e: Exception) {
            Log.w(TAG, "Error fetching Vega releases: ${e.message}")
            emptyList()
        }
    }

    /**
     * Resolves a prioritized list of [candidates] concurrently (launching top candidates immediately
     * and streaming each verified server via [onStreamFound] as soon as it resolves without waiting
     * for slower mirrors on the same release).
     */
    private suspend fun resolveCandidateBatch(
        candidates: List<VegaReleaseCandidate>,
        isTv: Boolean,
        episode: Int,
        seenUrls: MutableSet<String>,
        results: MutableList<StreamItem>,
        onStreamFound: (StreamItem) -> Unit
    ) {
        val lock = results
        val emitUnique: (StreamItem) -> Unit = { stream ->
            val added = synchronized(lock) {
                if (seenUrls.add(stream.url)) {
                    results.add(stream)
                    true
                } else {
                    false
                }
            }
            if (added) {
                onStreamFound(stream)
                Log.i(TAG, "Fast-track VegaMovies stream ready: [${stream.audioInfo}] ${stream.qualityBadge} -> ${stream.serverName}")
            }
        }

        val targetBatch = candidates.take(6)
        if (targetBatch.isNotEmpty()) {
            supervisorScope {
                targetBatch.map { candidate ->
                    async {
                        try {
                            resolveReleaseToStreams(
                                candidate = candidate,
                                isTv = isTv,
                                targetEpisode = episode,
                                onStreamFound = emitUnique
                            )
                        } catch (e: Exception) {
                            Log.w(TAG, "Notice resolving Vega candidate '${candidate.fullTitle}': ${e.message}")
                        }
                    }
                }.awaitAll()
            }
        }
    }

    /**
     * Extracts direct multi-language dub streams for movies and TV series.
     * Fast-tracks the top candidate first for instant playback (< 4s), then resolves
     * secondary candidates in the background, and falls back to MoviesDrive if Vega
     * yields either 0 candidates or 0 playable episode streams.
     */
    suspend fun extractStreams(
        imdbId: String?,
        title: String,
        year: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        val results = java.util.Collections.synchronizedList(mutableListOf<StreamItem>())
        val seenUrls = java.util.Collections.synchronizedSet(mutableSetOf<String>())

        val vegaCandidates = fetchVegaReleases(imdbId, title, year, isTv, season)
        if (vegaCandidates.isNotEmpty()) {
            resolveCandidateBatch(
                candidates = vegaCandidates,
                isTv = isTv,
                episode = episode,
                seenUrls = seenUrls,
                results = results,
                onStreamFound = onStreamFound
            )
        }

        if (results.isEmpty()) {
            val vegaUrls = vegaCandidates.map { it.downloadUrl }.toSet()
            val driveCandidates = fetchFromMoviesDrive(title, year, isTv, season)
                .filterNot { it.downloadUrl in vegaUrls }
            if (driveCandidates.isNotEmpty()) {
                resolveCandidateBatch(
                    candidates = driveCandidates,
                    isTv = isTv,
                    episode = episode,
                    seenUrls = seenUrls,
                    results = results,
                    onStreamFound = onStreamFound
                )
            }
        }

        results.toList()
    }

    /**
     * Parses the post HTML with Jsoup DOM traversal, extracting real release names,
     * dub tags ({Hindi-English}, {English}, etc.), 4K/1080p/720p/480p, and sizes.
     */
    fun extractReleaseCandidates(html: String, isTv: Boolean, targetSeason: Int): List<VegaReleaseCandidate> {
        val doc = Jsoup.parse(html)
        val list = mutableListOf<VegaReleaseCandidate>()

        val anchors = doc.select(
            "a[href*='nexdrive'], a[href*='vcloud'], a[href*='fastdl'], a[href*='hubcloud'], a[href*='vegadrive'], a[href*='gdflix'], a:has(.dwd-button), a.dwd-button, .dwd-button"
        )

        for (anchor in anchors) {
            val href = if (anchor.tagName() == "a") {
                anchor.attr("href").trim()
            } else {
                anchor.parent()?.attr("href")?.trim().orEmpty()
            }

            val anchorText = anchor.text().trim()
            if (anchorText.contains("Zip", ignoreCase = true) || anchorText.contains("Batch", ignoreCase = true) ||
                href.contains("batch", ignoreCase = true) || href.contains("zip", ignoreCase = true)
            ) continue

            if (href.isBlank() || href == "#" || href == "/") continue
            if (list.any { it.downloadUrl == href }) continue

            var pNode = anchor.parent()
            while (pNode != null && pNode.tagName() != "p" && pNode.tagName() != "body") {
                pNode = pNode.parent()
            }
            val targetContainer = pNode ?: anchor

            var prev = targetContainer.previousElementSibling()
            var rawTitle = ""
            while (prev != null) {
                if (prev.tagName() == "hr") break
                if (prev.select("a[href*='nexdrive'], a[href*='vcloud'], a[href*='fastdl'], a[href*='hubcloud'], a[href*='vegadrive'], a[href*='gdflix'], .dwd-button").isNotEmpty()) {
                    break
                }
                val txt = prev.text().replace(Regex("""[\r\n\t]+"""), " ").replace(Regex("""\s+"""), " ").trim()
                if (txt.isNotBlank() && !Regex("""^[\s\-_=~*•–—:|]+$""").matches(txt)) {
                    val lower = txt.lowercase()
                    if (!lower.contains("join") && !lower.contains("telegram") &&
                        !lower.contains("how to download") && !lower.contains("screenshot") &&
                        !lower.contains("rating") && !lower.contains("movie info") &&
                        !lower.contains("synopsis") && !lower.contains("storyline") &&
                        !lower.contains("winding up") && !lower.contains("thank you")
                    ) {
                        rawTitle = txt
                        break
                    }
                }
                prev = prev.previousElementSibling()
            }

            if (rawTitle.isBlank()) continue
            if (rawTitle.contains("Zip Pack", ignoreCase = true) || rawTitle.contains("Complete Zip", ignoreCase = true) || rawTitle.contains("Batch/Zip", ignoreCase = true)) continue

            if (isTv && !matchesTargetSeason(rawTitle, targetSeason, allowWhenNoSeasonSpecified = rawTitle.contains("Complete", ignoreCase = true))) {
                continue
            }

            val langMatch = Regex("""\{([^{}]+)\}""", RegexOption.IGNORE_CASE).find(rawTitle)
            val bracketMatch = Regex("""\[([a-zA-Z\s\-]+(?:Subtitles|Dubbed|Audio)[^\[\]]*)\]""", RegexOption.IGNORE_CASE).find(rawTitle)
            val audioInfo = when {
                langMatch != null -> langMatch.groupValues[1].trim()
                bracketMatch != null -> {
                    val tag = bracketMatch.groupValues[1]
                    when {
                        tag.contains("Hindi", ignoreCase = true) -> "Hindi"
                        tag.contains("English", ignoreCase = true) -> "English"
                        tag.contains("Tamil", ignoreCase = true) -> "Tamil"
                        tag.contains("Telugu", ignoreCase = true) -> "Telugu"
                        else -> "English"
                    }
                }
                rawTitle.contains("Dual Audio", ignoreCase = true) -> "Hindi-English"
                rawTitle.contains("Multi Audio", ignoreCase = true) -> "Multi-Audio"
                rawTitle.contains("Hindi", ignoreCase = true) -> "Hindi"
                rawTitle.contains("English", ignoreCase = true) -> "English"
                else -> {
                    if (html.contains("Not Available in Hindi", ignoreCase = true) ||
                        html.contains("Available In English", ignoreCase = true)
                    ) {
                        "English"
                    } else if (html.contains("Dual Audio", ignoreCase = true)) {
                        "Hindi-English"
                    } else {
                        "English"
                    }
                }
            }

            val qualityBadge = when {
                Regex("""2160p|4k|uhd""", RegexOption.IGNORE_CASE).containsMatchIn(rawTitle) -> "4K"
                Regex("""1080p""", RegexOption.IGNORE_CASE).containsMatchIn(rawTitle) -> "1080p"
                Regex("""720p""", RegexOption.IGNORE_CASE).containsMatchIn(rawTitle) -> "720p"
                Regex("""480p""", RegexOption.IGNORE_CASE).containsMatchIn(rawTitle) -> "480p"
                else -> "1080p"
            }

            val sizeMatch = Regex("""\[(\d+(?:\.\d+)?\s*(?:GB|MB))\]""", RegexOption.IGNORE_CASE).find(rawTitle)
            val sizeFormatted = sizeMatch?.groupValues?.getOrNull(0) ?: ""
            val cleanTitle = rawTitle.replace(Regex("""^[\s•\-*—_:=~|]+|[\s•\-*—_:=~|]+$"""), "").trim()

            list.add(
                VegaReleaseCandidate(
                    fullTitle = cleanTitle,
                    downloadUrl = href,
                    qualityBadge = qualityBadge,
                    audioInfo = audioInfo,
                    sizeFormatted = sizeFormatted
                )
            )
        }

        return sortReleaseCandidates(list.distinctBy { it.downloadUrl }, isTv)
    }

    private fun sortReleaseCandidates(
        candidates: List<VegaReleaseCandidate>,
        isTv: Boolean
    ): List<VegaReleaseCandidate> {
        return candidates.sortedWith(
            compareByDescending<VegaReleaseCandidate> { it.audioInfo.contains("Hindi", ignoreCase = true) }
                .thenByDescending {
                    if (!isTv) 1
                    else if (
                        it.fullTitle.contains("Zip", ignoreCase = true) ||
                        it.fullTitle.contains("Batch", ignoreCase = true) ||
                        it.fullTitle.contains("Complete", ignoreCase = true)
                    ) 0 else 1
                }
                .thenByDescending {
                    val isDolbyVision = it.fullTitle.contains("Dolby Vision", ignoreCase = true) || it.fullTitle.contains("DV", ignoreCase = true)
                    val is10BitHevc = it.fullTitle.contains("10Bit", ignoreCase = true) || it.fullTitle.contains("x265", ignoreCase = true) || it.fullTitle.contains("HEVC", ignoreCase = true)
                    if (isDolbyVision) 0 else if (is10BitHevc) 1 else 2
                }
                .thenByDescending {
                    when (it.qualityBadge) {
                        "1080p" -> 4
                        "720p" -> 3
                        "4K" -> 2
                        else -> 1
                    }
                }
        )
    }

    /**
     * Secondary fallback: Scrapes MoviesDrive for releases when Vega has 0 hits or 0 episode streams.
     */
    internal suspend fun fetchFromMoviesDrive(
        title: String,
        year: String,
        isTv: Boolean,
        season: Int,
        driveMirrorsOverride: List<String>? = null,
        htmlFetcherOverride: ((String) -> String?)? = null
    ): List<VegaReleaseCandidate> = withContext(Dispatchers.IO) {
        val getHtml: (String) -> String? = htmlFetcherOverride ?: { url -> fetchHtml(url) }
        try {
            val cleanQuery = title.trim()
                .replace(Regex("""[:\-–_]"""), " ")
                .replace(Regex("""\s+"""), " ")
            val encodedQuery = URLEncoder.encode(cleanQuery, "UTF-8")

            var searchJsonStr: String? = null
            val driveMirrorsToTry = driveMirrorsOverride ?: run {
                val dynamicDrive = getDynamicDriveBaseUrl()
                val remoteDriveMirrors = ProviderCloudSupport.getRemoteServerConfig().driveMirrors
                (remoteDriveMirrors + listOf(dynamicDrive) + DRIVE_MIRRORS).distinct()
            }
            var activeBase = driveMirrorsToTry.firstOrNull() ?: DRIVE_MIRRORS.first()

            for (mirror in driveMirrorsToTry) {
                val res = getHtml("$mirror/search.php?q=$encodedQuery&page=1")
                if (!res.isNullOrBlank() && res.contains("hits")) {
                    searchJsonStr = res
                    activeBase = mirror
                    break
                }
            }

            if (searchJsonStr.isNullOrBlank()) return@withContext emptyList()
            val searchJson = runCatching { JsonParser.parseString(searchJsonStr).asJsonObject }.getOrNull()
                ?: return@withContext emptyList()
            val hits = searchJson.getAsJsonArray("hits") ?: return@withContext emptyList()
            if (hits.size() == 0) return@withContext emptyList()

            val candidates = mutableListOf<VegaReleaseCandidate>()
            data class DriveHit(val postTitle: String, val postUrl: String, val explicitPriority: Int)
            val matchedHits = mutableListOf<DriveHit>()

            for (i in 0 until minOf(hits.size(), 8)) {
                val hitObj = hits.get(i)?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val doc = hitObj.getAsJsonObject("document") ?: continue
                val postTitle = doc.get("post_title")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val permalink = doc.get("permalink")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (permalink.isBlank()) continue

                if (TitleMatcher.isTrailerOrClip(postTitle)) continue
                if (!TitleMatcher.isTitleMatch(title, postTitle, isTv)) continue
                if (isTv && season > 0) {
                    val explicitSeasons = extractExplicitSeasonNumbers(postTitle)
                    if (explicitSeasons.isNotEmpty() && season !in explicitSeasons) continue
                }
                if (!isTv && year.isNotBlank() && !TitleMatcher.isYearConsistent(year, postTitle)) continue

                val postUrl = if (permalink.startsWith("http")) permalink else "$activeBase/${permalink.trimStart('/')}"
                val explicitPriority = if (isTv && season > 0 && season in extractExplicitSeasonNumbers(postTitle)) 1 else 0
                matchedHits.add(DriveHit(postTitle, postUrl, explicitPriority))
            }

            for (hit in matchedHits.sortedByDescending { it.explicitPriority }.take(4)) {
                val pageHtml = getHtml(hit.postUrl) ?: continue
                val postTitle = hit.postTitle
                val postExplicitMatches = mutableListOf<VegaReleaseCandidate>()
                val postNeutralMatches = mutableListOf<VegaReleaseCandidate>()

                val btnRegex = Regex("""<a\s+[^>]*href=["'](https?://[^"']+)["'][^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
                for (match in btnRegex.findAll(pageHtml)) {
                    val href = match.groupValues[1].trim()
                    val anchorText = match.groupValues[2].replace(Regex("<[^>]+>"), "").trim()
                    if (href.isBlank() || href == "#") continue
                    if (anchorText.contains("Zip", true) || anchorText.contains("Batch", true) ||
                        href.contains("zip", true) || href.contains("batch", true)
                    ) continue

                    val isDwd = href.contains("hubcloud") || href.contains("gdflix") || href.contains("vegadrive") ||
                            href.contains("mdrive") || href.contains("search-recover") ||
                            anchorText.contains("1080p", true) || anchorText.contains("720p", true) || anchorText.contains("480p", true) || anchorText.contains("4K", true)
                    if (!isDwd) continue

                    val anchorSeasons = if (isTv && season > 0) extractExplicitSeasonNumbers(anchorText) else emptySet()
                    if (isTv && season > 0 && anchorSeasons.isNotEmpty() && season !in anchorSeasons) {
                        continue
                    }

                    val quality = when {
                        Regex("""2160p|4k|uhd""", RegexOption.IGNORE_CASE).containsMatchIn(anchorText) -> "4K"
                        Regex("""1080p""", RegexOption.IGNORE_CASE).containsMatchIn(anchorText) -> "1080p"
                        Regex("""720p""", RegexOption.IGNORE_CASE).containsMatchIn(anchorText) -> "720p"
                        Regex("""480p""", RegexOption.IGNORE_CASE).containsMatchIn(anchorText) -> "480p"
                        else -> "1080p"
                    }

                    val audio = when {
                        postTitle.contains("Hindi", true) || anchorText.contains("Hindi", true) -> {
                            if (postTitle.contains("English", true) || postTitle.contains("Dual", true)) "Hindi-English" else "Hindi"
                        }
                        postTitle.contains("Dual Audio", true) -> "Hindi-English"
                        postTitle.contains("Multi Audio", true) -> "Multi-Audio"
                        else -> "Hindi"
                    }

                    val sizeMatch = Regex("""\[(\d+(?:\.\d+)?\s*(?:GB|MB))\]""", RegexOption.IGNORE_CASE).find(anchorText)
                    val sizeFormatted = sizeMatch?.groupValues?.getOrNull(0) ?: ""
                    val candidate = VegaReleaseCandidate(
                        fullTitle = "$postTitle $anchorText".trim(),
                        downloadUrl = href,
                        qualityBadge = quality,
                        audioInfo = audio,
                        sizeFormatted = sizeFormatted
                    )
                    if (isTv && season > 0 && season in anchorSeasons) {
                        postExplicitMatches.add(candidate)
                    } else {
                        postNeutralMatches.add(candidate)
                    }
                }

                val selectedFromPost = if (postExplicitMatches.isNotEmpty()) postExplicitMatches else postNeutralMatches
                if (selectedFromPost.isNotEmpty()) {
                    candidates.addAll(selectedFromPost)
                    break
                }
            }
            sortReleaseCandidates(candidates.distinctBy { it.downloadUrl }, isTv)
        } catch (e: Exception) {
            Log.w(TAG, "Notice fetching from MoviesDrive: ${e.message}")
            emptyList()
        }
    }

    private data class CandidateAudioMeta(
        val badge: String,
        val languages: List<String>,
        val isMulti: Boolean
    )

    private fun resolveCandidateAudioMeta(candidate: VegaReleaseCandidate): CandidateAudioMeta {
        val detectedLangs = AudioLanguageDetector.detectLanguagesFromText(
            candidate.audioInfo + " " + candidate.fullTitle
        )
        val isMulti = detectedLangs.size > 1 ||
            candidate.audioInfo.contains("Dual", true) ||
            candidate.audioInfo.contains("Multi", true)
        val cleanBadge = AudioLanguageDetector.buildAudioBadge(detectedLangs, candidate.audioInfo)
        return CandidateAudioMeta(cleanBadge, detectedLangs, isMulti)
    }

    private fun buildDirectStream(
        url: String,
        serverName: String,
        candidate: VegaReleaseCandidate,
        audioMeta: CandidateAudioMeta,
        headers: Map<String, String> = emptyMap(),
        mimeType: String? = null
    ): StreamItem {
        val resolvedMime = mimeType ?: when {
            url.contains(".mkv", true) || candidate.fullTitle.contains("mkv", true) -> MimeTypes.VIDEO_MATROSKA
            url.contains(".mp4", true) -> MimeTypes.VIDEO_MP4
            else -> MimeTypes.VIDEO_UNKNOWN
        }
        return StreamItem(
            url = url,
            headers = headers,
            mediaType = StreamMediaType.PROGRESSIVE,
            mimeType = resolvedMime,
            title = candidate.fullTitle,
            providerId = "vegamovies",
            providerName = "VegaMovies",
            serverName = serverName,
            qualityBadge = candidate.qualityBadge,
            audioInfo = audioMeta.badge,
            audioLanguages = audioMeta.languages,
            isMultiAudio = audioMeta.isMulti,
            isDirectFile = true
        )
    }

    private fun filterAndSortStreams(streams: List<StreamItem>): List<StreamItem> {
        return streams
            .filter { it.serverName in SERVER_PRIORITY_MAP }
            .distinctBy { it.url }
            .distinctBy { it.serverName }
            .sortedBy { SERVER_PRIORITY_MAP[it.serverName] ?: 10 }
    }

    /**
     * Resolves a Vega release download URL (nexdrive/fastdl/filepress/vcloud/hubcloud/vegadrive/gdflix/gofile)
     * or `{ "hubcloud": ..., "vegadrive": ... }` payload into direct playable streams.
     */
    suspend fun resolveReleaseToStreams(
        candidate: VegaReleaseCandidate,
        isTv: Boolean,
        targetEpisode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> {
        val streams = java.util.Collections.synchronizedList(mutableListOf<StreamItem>())
        val localSeenUrls = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        val audioMeta = resolveCandidateAudioMeta(candidate)
        val emitStream: (StreamItem) -> Unit = { item ->
            if (item.serverName in SERVER_PRIORITY_MAP && localSeenUrls.add(item.url)) {
                streams.add(item)
                onStreamFound(item)
            } else if (item.serverName !in SERVER_PRIORITY_MAP && localSeenUrls.add(item.url)) {
                streams.add(item)
            }
        }
        var targetUrl = candidate.downloadUrl.trim()
        var pairedVegadriveUrl = ""

        if (targetUrl.startsWith("{") && targetUrl.endsWith("}")) {
            runCatching {
                val obj = JsonParser.parseString(targetUrl).asJsonObject
                val hc = obj.get("hubcloud")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val vd = obj.get("vegadrive")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (vd.isNotBlank()) pairedVegadriveUrl = vd
                if (hc.isNotBlank()) targetUrl = hc else targetUrl = vd
            }
        }

        // Resolve search-recover.php if present
        if (targetUrl.contains("search-recover.php")) {
            val recovered = resolveSearchRecover(targetUrl)
            if (!recovered.isNullOrBlank()) {
                targetUrl = recovered
            }
        }

        val isDirectKnownHost = targetUrl.contains("vcloud", true) ||
            targetUrl.contains("hubcloud", true) ||
            targetUrl.contains("vegadrive", true) ||
            targetUrl.contains("gdflix", true) ||
            targetUrl.contains("gofile.io", true) ||
            targetUrl.contains("buzzheavier", true) ||
            targetUrl.contains("transfer.it", true) ||
            targetUrl.contains("fastdl", true) ||
            targetUrl.contains("filebee", true) ||
            targetUrl.contains("filepress", true)

        supervisorScope {
            if (pairedVegadriveUrl.isNotBlank()) {
                async {
                    VegadriveExtractor.extract(
                        vegadriveUrl = pairedVegadriveUrl,
                        candidate = candidate,
                        audioBadge = audioMeta.badge,
                        detectedLangs = audioMeta.languages,
                        isMulti = audioMeta.isMulti,
                        userAgent = USER_AGENT,
                        onStreamFound = emitStream
                    ).forEach(emitStream)
                }
            }

            // If it's a redirect / intermediate archive page (nexdrive, mdrive, etc.)
            if (!isDirectKnownHost && targetUrl.startsWith("http")) {
                val pageHtml = fetchHtml(targetUrl)
                if (pageHtml != null) {
                    val sectionHtml = if (isTv && targetEpisode > 0) {
                        extractEpisodeSection(pageHtml, targetEpisode)
                    } else {
                        pageHtml
                    }
                    val doc = Jsoup.parse(sectionHtml)

                    val fastdlHref = doc.select("a[href*='fastdl'], a:contains(G-Direct), a:contains(Instant)")
                        .firstOrNull()?.attr("href")
                    val vegadriveHref = doc.select("a:contains(Vega Drive), a[href*='vegadrive']")
                        .firstOrNull()?.attr("href")
                    val filepressHref = doc.select("a[href*='filebee'], a[href*='filepress'], a:contains(Filepress)")
                        .firstOrNull()?.attr("href")
                    val gdflixHref = doc.select("a[href*='gdflix'], a:contains(GDFlix), a:contains(GDFliX)")
                        .firstOrNull()?.attr("href")

                    val vcloudAnchors = doc.select("a[href*='vcloud'], a[href*='hubcloud'], a:contains(V-Cloud), a:contains(HubCloud)")
                        .map { it.attr("href").trim() }
                        .filter { it.startsWith("http") }
                        .distinct()
                    val regexFallback = Regex("""<a\s+href="([^"]*cloud\.[^"]*)"""", RegexOption.IGNORE_CASE)
                        .find(sectionHtml)?.groupValues?.getOrNull(1)
                        ?: Regex("""<meta\s+http-equiv="refresh"\s+content="[^"]*?;\s*url=([^"]+)"\s*/?>""", RegexOption.IGNORE_CASE)
                            .find(sectionHtml)?.groupValues?.getOrNull(1)
                    val cloudTargets = (vcloudAnchors + listOfNotNull(regexFallback?.takeIf { it.startsWith("http") })).distinct()
                    val archivePageUrl = targetUrl
                    targetUrl = ""

                    val jobs = mutableListOf<kotlinx.coroutines.Deferred<Unit>>()
                    if (!fastdlHref.isNullOrBlank()) {
                        jobs += async {
                            val cdnUrl = resolveFastdlLink(fastdlHref, referer = archivePageUrl)
                            if (!cdnUrl.isNullOrBlank()) {
                                emitStream(buildDirectStream(cdnUrl, "FastDl", candidate, audioMeta))
                            }
                        }
                    }
                    if (!vegadriveHref.isNullOrBlank()) {
                        jobs += async {
                            VegadriveExtractor.extract(
                                vegadriveUrl = vegadriveHref,
                                candidate = candidate,
                                audioBadge = audioMeta.badge,
                                detectedLangs = audioMeta.languages,
                                isMulti = audioMeta.isMulti,
                                userAgent = USER_AGENT,
                                onStreamFound = emitStream
                            ).forEach(emitStream)
                        }
                    }
                    if (!filepressHref.isNullOrBlank()) {
                        jobs += async {
                            val awsStream = resolveFilepressLink(filepressHref)
                            if (!awsStream.isNullOrBlank()) {
                                emitStream(buildDirectStream(awsStream, "filepress", candidate, audioMeta))
                            }
                        }
                    }
                    if (!gdflixHref.isNullOrBlank()) {
                        jobs += async {
                            GdflixExtractor.extract(
                                link = gdflixHref,
                                candidate = candidate,
                                audioBadge = audioMeta.badge,
                                detectedLangs = audioMeta.languages,
                                isMulti = audioMeta.isMulti,
                                htmlFetcher = { url, ref -> fetchHtml(url, referer = ref) }
                            ).forEach(emitStream)
                        }
                    }
                    for (cloudUrl in cloudTargets.take(2)) {
                        jobs += async {
                            extractFromHubcloud(
                                hubcloudUrl = cloudUrl,
                                candidate = candidate,
                                isTv = false,
                                targetEpisode = targetEpisode,
                                onStreamFound = emitStream
                            ).forEach(emitStream)
                        }
                    }
                    jobs.awaitAll()
                }
            }

            // Direct FastDL handling
            if (targetUrl.contains("fastdl", true) && streams.none { it.serverName.equals("FastDl", true) }) {
                async {
                    val cdnUrl = resolveFastdlLink(targetUrl)
                    if (!cdnUrl.isNullOrBlank()) {
                        emitStream(buildDirectStream(cdnUrl, "FastDl", candidate, audioMeta))
                    }
                }
            }

            // Direct Filepress handling
            if ((targetUrl.contains("filebee", true) || targetUrl.contains("filepress", true)) &&
                streams.none { it.serverName.equals("filepress", true) }
            ) {
                async {
                    val awsStream = resolveFilepressLink(targetUrl)
                    if (!awsStream.isNullOrBlank()) {
                        emitStream(buildDirectStream(awsStream, "filepress", candidate, audioMeta))
                    }
                }
            }

            // Direct VegaDrive handling
            if ((targetUrl.contains("vegadrive", true) || targetUrl.contains("one.vegadrive", true)) &&
                targetUrl != pairedVegadriveUrl
            ) {
                async {
                    VegadriveExtractor.extract(
                        vegadriveUrl = targetUrl,
                        candidate = candidate,
                        audioBadge = audioMeta.badge,
                        detectedLangs = audioMeta.languages,
                        isMulti = audioMeta.isMulti,
                        userAgent = USER_AGENT,
                        onStreamFound = emitStream
                    ).forEach(emitStream)
                }
            }

            // Direct GDFlix handling
            if (targetUrl.contains("gdflix", true)) {
                async {
                    GdflixExtractor.extract(
                        link = targetUrl,
                        candidate = candidate,
                        audioBadge = audioMeta.badge,
                        detectedLangs = audioMeta.languages,
                        isMulti = audioMeta.isMulti,
                        htmlFetcher = { url, ref -> fetchHtml(url, referer = ref) }
                    ).forEach(emitStream)
                }
            }

            // Direct Gofile handling
            if (targetUrl.contains("gofile.io", true)) {
                async {
                    GofileExtractor.extractByUrl(targetUrl)?.let { gf ->
                        emitStream(buildDirectStream(gf.link, "Gofile", candidate, audioMeta, gf.headers, MimeTypes.VIDEO_MP4))
                    }
                }
            }

            // Resolve HubCloud / V-Cloud streams
            if (targetUrl.contains("vcloud", true) || targetUrl.contains("hubcloud", true)) {
                val needsEpisodeSearch = isTv && candidate.downloadUrl == targetUrl
                async {
                    extractFromHubcloud(
                        hubcloudUrl = targetUrl,
                        candidate = candidate,
                        isTv = needsEpisodeSearch,
                        targetEpisode = targetEpisode,
                        onStreamFound = emitStream
                    ).forEach(emitStream)
                }
            }
        }

        return filterAndSortStreams(streams)
    }

    /**
     * Resolves instant 2-step Filepress / Filebee API to direct AWS S3 .mkv stream.
     */
    suspend fun resolveFilepressLink(filepressUrl: String): String? = withContext(Dispatchers.IO) {
        try {
            val fileId = filepressUrl.trimEnd('/').substringAfterLast('/')
            val origin = extractOrigin(filepressUrl)
            if (fileId.isBlank()) return@withContext null

            val json1 = JSONObject().apply {
                put("id", fileId)
                put("method", "indexDownlaod")
                put("captchaValue", JSONObject.NULL)
            }

            val req1 = Request.Builder()
                .url("$origin/api/file/downlaod/")
                .post(json1.toString().toRequestBody("application/json".toMediaType()))
                .header("Content-Type", "application/json")
                .header("Referer", origin)
                .header("User-Agent", USER_AGENT)
                .build()

            executeIsolatedCall(req1).use { resp1 ->
                val body1 = resp1.body?.string() ?: return@withContext null
                val jObj1 = JSONObject(body1)
                if (!jObj1.optBoolean("status")) return@withContext null
                val token = jObj1.optString("data")
                if (token.isBlank()) return@withContext null

                val json2 = JSONObject().apply {
                    put("id", token)
                    put("method", "indexDownlaod")
                    put("captchaValue", JSONObject.NULL)
                }

                val req2 = Request.Builder()
                    .url("$origin/api/file/downlaod2/")
                    .post(json2.toString().toRequestBody("application/json".toMediaType()))
                    .header("Content-Type", "application/json")
                    .header("Referer", origin)
                    .header("User-Agent", USER_AGENT)
                    .build()

                executeIsolatedCall(req2).use { resp2 ->
                    val body2 = resp2.body?.string() ?: return@withContext null
                    val jObj2 = JSONObject(body2)
                    val dataArr = jObj2.optJSONArray("data")
                    val directStream = dataArr?.optString(0)
                    if (!directStream.isNullOrBlank() && directStream.startsWith("http")) {
                        directStream
                    } else null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Filepress resolution notice: ${e.message}")
            null
        }
    }

    /**
     * Resolves FastDL reurl to direct Google CDN stream.
     */
    suspend fun resolveFastdlLink(fastdlUrl: String, referer: String = ""): String? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(fastdlUrl)
                .header("User-Agent", USER_AGENT)
                .apply {
                    if (referer.isNotBlank()) header("Referer", referer)
                }
                .build()
            executeIsolatedCall(req).use { resp ->
                val finalUrl = resp.request.url.toString()
                val html = resp.body?.string().orEmpty()
                if (finalUrl != fastdlUrl && finalUrl.startsWith("http") &&
                    (finalUrl.contains("googleusercontent", true) ||
                        finalUrl.contains(".mkv", true) ||
                        finalUrl.contains(".mp4", true))
                ) {
                    return@withContext finalUrl
                }
                val reurlMatch = Regex("""reurl\s*=\s*["']([^"']+)["']""").find(html)
                if (reurlMatch != null) {
                    var cdnUrl = reurlMatch.groupValues[1]
                    if (cdnUrl.contains("link=")) {
                        cdnUrl = URLDecoder.decode(cdnUrl.substringAfter("link="), "UTF-8")
                    }
                    if (cdnUrl.startsWith("http")) {
                        return@withContext cdnUrl
                    }
                }
            }
            null
        } catch (e: Exception) {
            Log.w(TAG, "FastDL resolution notice: ${e.message}")
            null
        }
    }

    /**
     * Resolves search-recover.php URL on HubCloud to direct drive permalink.
     */
    private fun resolveSearchRecover(url: String): String? {
        try {
            val uri = URI(url)
            val host = uri.host ?: "hubcloud.ist"
            val query = uri.query ?: return null
            val params = query.split("&").associate {
                val parts = it.split("=", limit = 2)
                parts[0] to (parts.getOrNull(1) ?: "")
            }
            val fromAc = params["from_ac"] ?: return null
            val q = params["q"] ?: return null
            val apiUrl = "https://$host/drive/search-recover.php?api=search&q=${URLEncoder.encode(URLDecoder.decode(q, "UTF-8"), "UTF-8")}&page=1&from_ac=$fromAc"

            val req = Request.Builder()
                .url(apiUrl)
                .header("User-Agent", USER_AGENT)
                .apply {
                    resolveCookieForHost(apiUrl)?.let { header("Cookie", it) }
                }
                .header("Accept", "application/json")
                .header("Referer", url)
                .build()

            executeIsolatedCall(req).use { resp ->
                val jsonStr = resp.body?.string() ?: return null
                val json = JSONObject(jsonStr)
                val hits = json.optJSONArray("hits")
                if (hits != null && hits.length() > 0) {
                    val hitObj = hits.optJSONObject(0)
                    val recoveredUrl = hitObj?.optString("url")
                    if (!recoveredUrl.isNullOrBlank() && recoveredUrl.startsWith("http")) {
                        return recoveredUrl
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Search recover notice: ${e.message}")
        }
        return null
    }

    /**
     * Cuts out the specific episode section from an intermediate episode listing page.
     */
    /**
     * Extracts explicit season numbers mentioned in a title or heading, expanding ranges
     * such as "Season 1 - 2", "S01-S03", or "Season 1 to 3".
     */
    internal fun extractExplicitSeasonNumbers(text: String): Set<Int> {
        val seasons = linkedSetOf<Int>()
        val rangeRegex = Regex(
            """\b(?:Season|S)\s*0*(\d{1,2})\s*(?:[-–—~]|(?:\bto\b))\s*(?:(?:Season|S)\s*)?0*(\d{1,2})(?=\b|E\d)""",
            RegexOption.IGNORE_CASE
        )
        for (m in rangeRegex.findAll(text)) {
            val start = m.groupValues[1].toIntOrNull() ?: continue
            val end = m.groupValues[2].toIntOrNull() ?: continue
            if (start in 1..40 && end in start..40 && (end - start) <= 20) {
                for (s in start..end) seasons.add(s)
            }
        }
        val singleRegex = Regex("""\b(?:Season|S)\s*0*(\d{1,2})(?=\b|E\d)""", RegexOption.IGNORE_CASE)
        for (m in singleRegex.findAll(text)) {
            val num = m.groupValues[1].toIntOrNull() ?: continue
            if (num in 1..40) seasons.add(num)
        }
        return seasons
    }

    internal fun matchesTargetSeason(
        text: String,
        targetSeason: Int,
        allowWhenNoSeasonSpecified: Boolean
    ): Boolean {
        if (targetSeason <= 0) return true
        val explicitSeasons = extractExplicitSeasonNumbers(text)
        return if (explicitSeasons.isNotEmpty()) {
            targetSeason in explicitSeasons
        } else {
            allowWhenNoSeasonSpecified
        }
    }

    private fun buildEpisodeMarkerRegex(episode: Int): Regex {
        val epSimple = episode.toString()
        val epPadded = episode.toString().padStart(2, '0')
        val rangeGuard = """(?!\s*(?:[-–—~]|(?:\bto\b))\s*(?:Episode|Ep|E)?\s*\d)"""
        return Regex(
            """(?:-:\s*Episodes?:\s*(?:0*$epSimple|$epPadded)$rangeGuard\s*[:-]|\b(?:Episode|Ep|E)\s*(?:0*$epSimple|$epPadded)\b$rangeGuard)""",
            RegexOption.IGNORE_CASE
        )
    }

    private fun findMarkerOutsideTags(html: String, regex: Regex): MatchResult? {
        for (match in regex.findAll(html)) {
            val start = match.range.first
            val lastLt = html.lastIndexOf('<', start)
            val lastGt = html.lastIndexOf('>', start)
            if (lastLt <= lastGt) return match
        }
        return null
    }

    /**
     * Slices HTML around the requested episode heading so single-episode links are extracted
     * accurately without picking up `<head>`/`<style>` comments or neighboring episodes.
     */
    internal fun extractEpisodeSection(html: String, episode: Int): String {
        val stripped = html
            .replace(Regex("""<(head|style|script|noscript)\b[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<!--[\s\S]*?-->"""), " ")

        val markerRegex = buildEpisodeMarkerRegex(episode)
        val doc = Jsoup.parse(stripped)
        val scopedContainer = doc.selectFirst(".entry-content, .entry-inner, article, main")
            ?.takeIf { el ->
                val elHtml = el.html()
                el.select("a[href]").isNotEmpty() && findMarkerOutsideTags(elHtml, markerRegex) != null
            }

        val scopedHtml = when {
            scopedContainer != null -> scopedContainer.html()
            stripped.contains("<body", ignoreCase = true) -> doc.body().html()
            else -> stripped
        }

        val match = findMarkerOutsideTags(scopedHtml, markerRegex) ?: return scopedHtml
        val startIndex = match.range.first

        val nextMarkerRegex = buildEpisodeMarkerRegex(episode + 1)
        val afterSlice = scopedHtml.substring((startIndex + match.value.length).coerceAtMost(scopedHtml.length))
        val nextMatch = findMarkerOutsideTags(afterSlice, nextMarkerRegex)

        val endIndex = if (nextMatch != null) {
            startIndex + match.value.length + nextMatch.range.first
        } else {
            (startIndex + 3000).coerceAtMost(scopedHtml.length)
        }
        return scopedHtml.substring(startIndex, endIndex)
    }

    internal fun extractPixelDrainOverride(vararg htmlSources: String): String {
        val regex = Regex("""var\s+pxl\s*=\s*['"]([^'"]+)['"];?""", RegexOption.IGNORE_CASE)
        for (html in htmlSources) {
            val match = regex.find(html)?.groupValues?.getOrNull(1)?.trim()
            if (!match.isNullOrBlank()) return match
        }
        return ""
    }

    private fun resolveHubcloudRedirectLink(rawLink: String, baseUrl: String): String? {
        var newLink = rawLink
        try {
            val req = Request.Builder()
                .url(rawLink)
                .header("User-Agent", USER_AGENT)
                .apply {
                    resolveCookieForHost(rawLink)?.let { header("Cookie", it) }
                }
                .header("Referer", baseUrl)
                .build()
            executeIsolatedCall(req).use { resp ->
                val resolvedUrl = resp.request.url.toString()
                if (resolvedUrl.contains("googleusercontent", ignoreCase = true)) {
                    newLink = resolvedUrl.substringAfter("?link=").ifBlank { resolvedUrl }
                } else if (resolvedUrl != rawLink && resolvedUrl.startsWith("http")) {
                    newLink = resolvedUrl
                }
            }
        } catch (_: Exception) {}

        if (!newLink.contains("googleusercontent", ignoreCase = true)) {
            val noRedirectClient = fastClient.newBuilder()
                .cookieJar(RecordingCookieJar())
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
            try {
                val res1Req = Request.Builder()
                    .url(newLink)
                    .header("User-Agent", USER_AGENT)
                    .apply {
                        resolveCookieForHost(newLink)?.let { header("Cookie", it) }
                    }
                    .header("Referer", baseUrl)
                    .build()
                noRedirectClient.newCall(res1Req).execute().use { res1 ->
                    res1.header("location")?.takeIf { it.isNotBlank() }?.let { newLink = it }
                }
                if (newLink.contains("googleusercontent", ignoreCase = true)) {
                    newLink = newLink.substringAfter("?link=").ifBlank { newLink }
                } else if (newLink.startsWith("http")) {
                    val res2Req = Request.Builder()
                        .url(newLink)
                        .header("User-Agent", USER_AGENT)
                        .apply {
                            resolveCookieForHost(newLink)?.let { header("Cookie", it) }
                        }
                        .header("Referer", baseUrl)
                        .build()
                    noRedirectClient.newCall(res2Req).execute().use { res2 ->
                        val loc2 = res2.header("location")?.takeIf { it.isNotBlank() }
                        if (!loc2.isNullOrBlank()) {
                            newLink = loc2.substringAfter("?link=").ifBlank { loc2 }
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        if (newLink.contains("?link=")) {
            newLink = newLink.substringAfter("?link=").ifBlank { newLink }
        }
        val isResolved = newLink.startsWith("http") && (
            newLink.contains("googleusercontent", ignoreCase = true) ||
                (!newLink.contains("hubcloud", ignoreCase = true) && !newLink.contains("/?id="))
            )
        return if (isResolved) newLink else null
    }

    private suspend fun extractFromHubcloud(
        hubcloudUrl: String,
        candidate: VegaReleaseCandidate,
        isTv: Boolean,
        targetEpisode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> {
        val streams = java.util.Collections.synchronizedList(mutableListOf<StreamItem>())
        val localSeen = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        val emitHubStream: (StreamItem) -> Unit = { item ->
            if (item.serverName in SERVER_PRIORITY_MAP && localSeen.add(item.url)) {
                streams.add(item)
                onStreamFound(item)
            } else if (item.serverName !in SERVER_PRIORITY_MAP && localSeen.add(item.url)) {
                streams.add(item)
            }
        }
        val audioMeta = resolveCandidateAudioMeta(candidate)
        val baseUrl = extractOrigin(hubcloudUrl)
        val vLinkHtml = fetchHtml(hubcloudUrl, cookie = resolveCookieForHost(hubcloudUrl)) ?: return emptyList()

        if (isTv) {
            val doc = Jsoup.parse(vLinkHtml)
            var targetEpLink: String? = null

            val anchors = doc.select("a")
            for (a in anchors) {
                val text = a.text().trim()
                val href = a.attr("href").trim()
                if (href.isBlank() || href == "#" || href == "/") continue

                val isEpMatch = buildEpisodeMarkerRegex(targetEpisode).containsMatchIn(text)

                if (isEpMatch) {
                    targetEpLink = if (href.startsWith("http")) href else "$baseUrl/${href.trimStart('/')}"
                    break
                }
            }

            if (targetEpLink.isNullOrBlank()) {
                val pattern1 = Regex(
                    """href=["'](https?://[^"']+)["'][^>]*>(?:[^<]*\b(?:Episode|Ep|E)\s*0*${targetEpisode}\b)""",
                    RegexOption.IGNORE_CASE
                )
                val pattern2 = Regex(
                    """(?:Episode|Ep|E)\s*0*${targetEpisode}\b[\s\S]{0,300}?href=["'](https?://[^"']+)["']""",
                    RegexOption.IGNORE_CASE
                )
                targetEpLink = pattern1.find(vLinkHtml)?.groupValues?.getOrNull(1)
                    ?: pattern2.find(vLinkHtml)?.groupValues?.getOrNull(1)
            }

            if (!targetEpLink.isNullOrBlank() && targetEpLink != hubcloudUrl) {
                return extractFromHubcloud(targetEpLink, candidate, false, targetEpisode, onStreamFound)
            }
        }

        // Decode script token URL if present
        var vcloudLink = extractUrlFromScript(vLinkHtml)
        if (vcloudLink.isBlank()) {
            val dlBtnMatch = Regex("""href=["']([^"']+)["'][^>]*>\s*<i[^>]*fa-file-download""", RegexOption.IGNORE_CASE)
                .find(vLinkHtml)
            vcloudLink = dlBtnMatch?.groupValues?.getOrNull(1).orEmpty()
        }
        if (vcloudLink.startsWith("/")) {
            vcloudLink = "$baseUrl$vcloudLink"
        }

        val vcloudHtml = if (vcloudLink.isNotBlank() &&
            !vcloudLink.contains("gofile.io", ignoreCase = true) &&
            vcloudLink != hubcloudUrl &&
            vcloudLink.startsWith("http")
        ) {
            fetchHtml(vcloudLink, cookie = resolveCookieForHost(vcloudLink), referer = hubcloudUrl) ?: vLinkHtml
        } else {
            vLinkHtml
        }

        val doc = Jsoup.parse(vcloudHtml)
        val initialGofileLinks = Jsoup.parse(vLinkHtml).select("a[href*='gofile.io']")
            .map { it.attr("href").trim() }
            .filter { it.startsWith("http") }
            .distinct()
        val btnLinks = doc.select(
            ".btn-success, .btn-danger, .btn-secondary, a[href*='gofile.io'], a[href*='pixeld'], a[href*='.dev'], a[href*='fastdl'], a[href*='fsl.'], a[href*='pixel'], a[href*='hubcdn'], a[href*='cloudflarestorage'], a:has(i.fa-download), a:contains(Download), a:contains(10Gbps)"
        )
            .map { it.attr("href").trim() }
            .filter { it.isNotBlank() && it.startsWith("http") }
            .distinct()

        val allRawLinks = (
            btnLinks +
                initialGofileLinks +
                listOfNotNull(vcloudLink.takeIf { it.contains("gofile.io", ignoreCase = true) && it.startsWith("http") })
            ).distinct()

        supervisorScope {
            allRawLinks.map { rawLink ->
                async {
                    if (com.oam.zenithmovies.core.network.RemoteSourceFailures.isHostUnreachable(rawLink)) {
                        return@async
                    }
                    if (rawLink.contains("gofile.io", ignoreCase = true)) {
                        if (streams.none { it.serverName == "Gofile" }) {
                            GofileExtractor.extractByUrl(rawLink)?.let { gf ->
                                emitHubStream(
                                    buildDirectStream(gf.link, "Gofile", candidate, audioMeta, gf.headers, MimeTypes.VIDEO_MP4)
                                )
                            }
                        }
                        return@async
                    }

                    var directUrl = rawLink
                    var serverType = "CF Worker"

                    if (directUrl.contains("hubcloud", ignoreCase = true) || directUrl.contains("/?id=")) {
                        val resolved = resolveHubcloudRedirectLink(directUrl, baseUrl) ?: return@async
                        directUrl = resolved
                        serverType = "GDrive (download only)"
                    } else {
                        when {
                            directUrl.contains("cloudflarestorage", ignoreCase = true) -> {
                                serverType = "CF Storage"
                            }
                            directUrl.contains("pixeld", ignoreCase = true) -> {
                                if (!directUrl.contains("/api/", ignoreCase = true)) {
                                    val redirectedPxl = extractPixelDrainOverride(vLinkHtml, vcloudHtml)
                                    if (redirectedPxl.isNotBlank()) directUrl = redirectedPxl
                                    val token = directUrl.substringAfterLast('/').substringBefore('?')
                                    val pxOrigin = extractOrigin(directUrl).takeIf { it.startsWith("http") } ?: "https://pixeldrain.com"
                                    directUrl = "$pxOrigin/api/file/$token?download"
                                }
                                serverType = "Pixeldrain"
                            }
                            directUrl.contains("aws.") || directUrl.contains("flapdoodle") ||
                                directUrl.contains("filepress") || directUrl.contains("filebee") -> {
                                serverType = "filepress"
                            }
                            directUrl.contains("fastdl", ignoreCase = true) || directUrl.contains("fsl.", ignoreCase = true) -> {
                                serverType = "FastDl"
                            }
                            directUrl.contains("hubcdn", ignoreCase = true) && !directUrl.contains("/?id=") -> {
                                serverType = "HubCdn"
                            }
                            directUrl.contains("googleusercontent.com", ignoreCase = true) ||
                                directUrl.contains("gdrive", ignoreCase = true) -> {
                                serverType = "GDrive (download only)"
                            }
                            (directUrl.contains(".dev", ignoreCase = true) && !directUrl.contains("/?id=")) ||
                                directUrl.contains(".mkv", ignoreCase = true) ||
                                directUrl.contains("?token=", ignoreCase = true) -> {
                                serverType = "CF Worker"
                            }
                            else -> return@async
                        }
                    }

                    if (directUrl.startsWith("http") && !directUrl.contains("hubcloud", ignoreCase = true) &&
                        !directUrl.contains(".zip", ignoreCase = true) && !directUrl.contains(".rar", ignoreCase = true) &&
                        !directUrl.contains(".tar", ignoreCase = true)
                    ) {
                        emitHubStream(
                            buildDirectStream(
                                url = directUrl,
                                serverName = serverType,
                                candidate = candidate,
                                audioMeta = audioMeta,
                                headers = mapOf(
                                    "User-Agent" to USER_AGENT,
                                    "Referer" to baseUrl
                                )
                            )
                        )
                    }
                }
            }.awaitAll()
        }

        return filterAndSortStreams(streams)
    }

    private fun extractUrlFromScript(html: String): String {
        val doubleAtobMatch = Regex("""(?:var|let|const)\s+\w+\s*=\s*atob\(atob\(['"]([^'"]+)['"]\)\)""").find(html)
        if (doubleAtobMatch != null) {
            try {
                val b64Inner = String(Base64.getDecoder().decode(doubleAtobMatch.groupValues[1]))
                val finalUrl = String(Base64.getDecoder().decode(b64Inner))
                if (finalUrl.isNotBlank() && finalUrl.startsWith("http")) return finalUrl
            } catch (_: Exception) {}
        }

        val plainMatch = Regex("""var\s+url\s*=\s*['"]([^'"]+)['"]""").find(html)
        if (plainMatch != null) {
            val raw = plainMatch.groupValues[1]
            if (raw.contains("r=")) {
                try {
                    val decoded = String(Base64.getDecoder().decode(raw.substringAfter("r=")))
                    if (decoded.startsWith("http")) return decoded
                } catch (_: Exception) {}
            }
            if (raw.startsWith("http")) return raw
        }

        val windowOpenMatch = Regex("""window\.open\(["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)
        if (windowOpenMatch != null) return windowOpenMatch.groupValues[1]

        val locationMatch = Regex("""window\.location\.href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)
        if (locationMatch != null) return locationMatch.groupValues[1]

        return ""
    }

    private fun extractOrigin(url: String): String {
        return try {
            val uri = URI(url)
            "${uri.scheme}://${uri.host}"
        } catch (_: Exception) {
            "https://hubcloud.club"
        }
    }

    private fun fetchHtml(url: String, cookie: String? = null, referer: String? = null): String? {
        val origin = extractOrigin(url)
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Referer", referer ?: origin)

        resolveCookieForHost(url, cookie)?.let { reqBuilder.header("Cookie", it) }

        return try {
            executeIsolatedCall(reqBuilder.build()).use { r ->
                if (r.isSuccessful) {
                    val body = r.body?.string()
                    if (body != null && (body.contains("Just a moment...") || body.contains("cf-turnstile") || body.contains("Checking your browser"))) {
                        Log.w(TAG, "Cloudflare Turnstile challenge detected in HTML for $url, resolving via WafResolver...")
                        solveWafAndRetry(url, referer ?: origin)
                    } else {
                        body
                    }
                } else if (r.code == 403 || r.code == 503) {
                    Log.w(TAG, "WAF ${r.code} Forbidden detected for $url, launching WafResolver...")
                    solveWafAndRetry(url, referer ?: origin)
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "fetchHtml notice for $url: ${e.message}")
            null
        }
    }

    private fun solveWafAndRetry(url: String, referer: String): String? {
        return try {
            val host = extractHost(url)
            kotlinx.coroutines.runBlocking {
                val result = com.oam.zenithmovies.core.network.WafResolver.resolve(
                    url = url,
                    headers = mapOf(
                        "User-Agent" to USER_AGENT,
                        "Referer" to referer
                    ),
                    waitForCookie = "cf_clearance",
                    title = "Cloudflare Security Check",
                    description = "Please solve the challenge below to continue stream extraction."
                )
                if (result.cookies.isNotBlank()) {
                    if (host.isNotBlank()) {
                        hostWafCookies[host] = result.cookies
                    }
                    com.oam.zenithmovies.core.network.CookieSyncManager.storeWafCookies(url, result.cookies)
                }
                if (result.html.isNotBlank() && !result.html.contains("Just a moment...")) {
                    result.html
                } else {
                    val retryCookie = resolveCookieForHost(url, result.cookies.takeIf { it.isNotBlank() })
                    val retryReq = Request.Builder()
                        .url(url)
                        .header("User-Agent", result.userAgent.ifBlank { USER_AGENT })
                        .apply {
                            if (!retryCookie.isNullOrBlank()) header("Cookie", retryCookie)
                        }
                        .header("Referer", referer)
                        .build()
                    executeIsolatedCall(retryReq).use { it.body?.string() }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "WAF resolution notice: ${e.message}")
            null
        }
    }

    internal fun setHostWafCookieForTest(host: String, cookie: String) {
        hostWafCookies[host.lowercase()] = cookie
    }

    internal fun clearWafCookiesForTest() {
        hostWafCookies.clear()
    }
}
