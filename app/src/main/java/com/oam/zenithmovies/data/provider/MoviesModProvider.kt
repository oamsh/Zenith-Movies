package com.oam.zenithmovies.data.provider

import android.util.Log
import com.oam.zenithmovies.streaming.model.StreamItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Native Kotlin implementation of the MoviesMod provider from the Vega ecosystem.
 *
 * Searches MoviesMod (`urls.json` key `"Moviesmod"`), extracts quality/season download links,
 * unwraps `links.modpro.blog` / `thenaukriadda` / `_wp_http` / `unblockedgames` hops cleanly,
 * and resolves `HubCloud`, `GDFlix`, `Gofile`, `DriveSeed`, `DriveLeech`, and `AppDrive` into
 * direct playable streams.
 */
object MoviesModProvider {

    private const val TAG = "MoviesModProvider"
    private const val PROVIDER_ID = "moviesmod"
    private const val PROVIDER_NAME = "MoviesMod"
    private const val DEFAULT_BASE_URL = "https://moviesmod.ceo"
    private const val CANONICAL_CACHE_TTL_MS = 15 * 60_000L

    private const val SITEMAP_CACHE_TTL_MS = 60 * 60_000L

    @Volatile
    private var cachedCanonicalOrigin: Pair<String, String>? = null
    @Volatile
    private var cachedCanonicalExpiresAtMs: Long = 0L
    @Volatile
    private var cachedSitemapIndex: Pair<String, List<String>>? = null
    @Volatile
    private var cachedSitemapExpiresAtMs: Long = 0L
    private val sitemapPostsByUrl = java.util.concurrent.ConcurrentHashMap<String, List<ModPostHit>>()
    private val sitemapBackgroundScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + Dispatchers.IO
    )

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var baseUrlOverrideForTest: String? = null

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        baseUrlOverrideForTest = null
        cachedCanonicalOrigin = null
        cachedCanonicalExpiresAtMs = 0L
        cachedSitemapIndex = null
        cachedSitemapExpiresAtMs = 0L
        sitemapPostsByUrl.clear()
    }

    private fun activeClient(): OkHttpClient =
        httpClientOverrideForTest ?: ProviderCloudSupport.sharedProviderClient

    private fun sitemapClient(): OkHttpClient =
        httpClientOverrideForTest ?: ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
            .build()

    internal fun resolveBaseUrl(): String {
        baseUrlOverrideForTest?.let { return it.trimEnd('/') }
        val configured = ProviderCloudSupport.getDynamicUrl("Moviesmod", DEFAULT_BASE_URL, activeClient()).trimEnd('/')
        if (httpClientOverrideForTest != null) return configured
        val now = System.currentTimeMillis()
        cachedCanonicalOrigin?.let { (source, resolved) ->
            if (source == configured && now < cachedCanonicalExpiresAtMs) {
                return resolved
            }
        }
        val canonical = resolveRootRedirectOrigin(configured)
        cachedCanonicalOrigin = configured to canonical
        cachedCanonicalExpiresAtMs = now + CANONICAL_CACHE_TTL_MS
        return canonical
    }

    private fun resolveRootRedirectOrigin(configuredOrigin: String): String {
        return runCatching {
            val noRedirect = activeClient().newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
            val req = Request.Builder()
                .url("$configuredOrigin/")
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .build()
            noRedirect.newCall(req).execute().use { resp ->
                if (resp.code in 300..399) {
                    val loc = resp.header("Location")?.trim().orEmpty()
                    val resolved = ProviderCloudSupport.resolveAbsoluteUrl(loc, "$configuredOrigin/")
                    if (!resolved.isNullOrBlank()) {
                        val uri = URI(resolved)
                        if (!uri.host.isNullOrBlank()) {
                            return@use "${uri.scheme ?: "https"}://${uri.authority}"
                        }
                    }
                }
                configuredOrigin
            }
        }.getOrDefault(configuredOrigin)
    }

    data class ModPostHit(
        val title: String,
        val url: String
    )

    data class ModQualityLink(
        val url: String,
        val qualityBadge: String,
        val isEpisodePack: Boolean
    )

    suspend fun extractStreams(
        imdbId: String?,
        title: String,
        year: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext emptyList()
        val baseUrl = resolveBaseUrl()
        val hits = searchPosts(baseUrl, title.trim(), year.trim(), isTv, season)
        if (hits.isEmpty()) {
            Log.d(TAG, "No matching MoviesMod posts for '$title'")
            return@withContext emptyList()
        }

        val collected = mutableListOf<StreamItem>()
        val seenUrls = mutableSetOf<String>()
        val lock = Any()

        for (hit in hits.take(2)) {
            val postHtml = fetchHtml(hit.url, referer = "$baseUrl/") ?: continue
            if (ProviderCloudSupport.isCloudflareChallenge(postHtml)) continue

            val qualityLinks = extractPostDownloadLinks(postHtml, hit.url, isTv, season).take(2)
            if (qualityLinks.isNotEmpty()) {
                supervisorScope {
                    qualityLinks.map { qLink ->
                        async {
                            val episodeTargetLinks = extractArchiveTargetLinks(
                                archiveUrl = qLink.url,
                                referer = hit.url,
                                isTv = isTv,
                                episode = episode
                            )
                            val candidates = episodeTargetLinks.ifEmpty { listOf(qLink.url) }.take(2)
                            candidates.map { target ->
                                async {
                                    val resolved = resolveHopAndExtract(
                                        initialUrl = target,
                                        referer = qLink.url,
                                        postTitle = hit.title,
                                        qualityBadge = qLink.qualityBadge,
                                        isTv = isTv,
                                        episode = episode
                                    )
                                    for (stream in resolved) {
                                        val added = synchronized(lock) {
                                            if (collected.size < 6 && seenUrls.add(stream.url)) {
                                                collected.add(stream)
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        if (added) {
                                            onStreamFound(stream)
                                        }
                                    }
                                }
                            }.awaitAll()
                        }
                    }.awaitAll()
                }
            }
            if (synchronized(lock) { collected.isNotEmpty() }) break
        }

        Log.i(TAG, "MoviesMod extracted ${collected.size} streams for '$title'")
        collected
    }

    internal fun searchPosts(
        baseUrl: String,
        title: String,
        year: String,
        isTv: Boolean,
        season: Int
    ): List<ModPostHit> {
        val cleanQuery = title.replace(Regex("""[:\-–_]"""), " ").replace(Regex("""\s+"""), " ").trim()
        if (cleanQuery.isBlank()) return emptyList()

        val encodedPath = URLEncoder.encode(cleanQuery, "UTF-8").replace("+", "%20")
        val candidates = listOf(
            "$baseUrl/search/$encodedPath/page/1/",
            "$baseUrl/?s=${URLEncoder.encode(cleanQuery, "UTF-8")}"
        )

        val matched = mutableListOf<ModPostHit>()
        val seen = mutableSetOf<String>()
        var hitCloudflareChallenge = false

        fun parseSearchHtml(html: String) {
            val doc = Jsoup.parse(html)
            doc.select(".post-cards article a[href], article.latestPost a[href]").forEach { a ->
                val href = ProviderCloudSupport.resolveAbsoluteUrl(a.attr("href"), "$baseUrl/") ?: return@forEach
                val cardTitle = a.attr("title").ifBlank { a.text() }.replace("Download", "", true).trim()
                if (!matchesPostTitle(cardTitle, title, year, isTv, season)) return@forEach
                if (seen.add(href)) {
                    matched.add(ModPostHit(title = cardTitle, url = href))
                }
            }
        }

        for (searchUrl in candidates) {
            val html = fetchHtml(searchUrl, referer = "$baseUrl/", allowInteractiveWaf = false)
            if (html.isNullOrBlank()) {
                hitCloudflareChallenge = true
                // Skip secondary ?s= probe when primary /search/ path already stalled or was blocked
                break
            }
            if (ProviderCloudSupport.isCloudflareChallenge(html)) {
                hitCloudflareChallenge = true
                break
            }
            parseSearchHtml(html)
            if (matched.isNotEmpty()) break
        }

        if (matched.isEmpty()) {
            val sitemapHits = searchPostsViaSitemaps(baseUrl, title, year, isTv, season)
            for (hit in sitemapHits) {
                if (seen.add(hit.url)) {
                    matched.add(hit)
                }
            }
        }

        if (matched.isEmpty() && hitCloudflareChallenge &&
            httpClientOverrideForTest == null &&
            ProviderCloudSupport.allowInteractiveWafPrompt
        ) {
            val firstSearch = candidates.first()
            val wafHtml = fetchHtml(firstSearch, referer = "$baseUrl/", allowInteractiveWaf = true)
            if (!wafHtml.isNullOrBlank() && !ProviderCloudSupport.isCloudflareChallenge(wafHtml)) {
                parseSearchHtml(wafHtml)
            }
        }
        return matched
    }

    internal fun matchesPostTitle(
        candidateTitle: String,
        targetTitle: String,
        year: String,
        isTv: Boolean,
        season: Int
    ): Boolean {
        if (candidateTitle.isBlank() || TitleMatcher.isTrailerOrClip(candidateTitle)) return false
        if (!TitleMatcher.isTitleMatch(targetTitle, candidateTitle, isTv)) return false
        if (!isTv) {
            if (VegaMoviesProvider.extractExplicitSeasonNumbers(candidateTitle).isNotEmpty()) return false
            if (!TitleMatcher.isYearConsistent(year, candidateTitle)) return false
        } else if (season > 0) {
            val seasons = VegaMoviesProvider.extractExplicitSeasonNumbers(candidateTitle)
            if (seasons.isNotEmpty() && season !in seasons) return false
        }
        return true
    }

    internal fun parsePostSitemapUrls(xml: String, baseUrl: String): List<ModPostHit> {
        if (xml.isBlank()) return emptyList()
        val locRegex = Regex("""<loc>\s*([^<\s]+)\s*</loc>""", RegexOption.IGNORE_CASE)
        val out = ArrayList<ModPostHit>()
        val seen = HashSet<String>()
        for (match in locRegex.findAll(xml)) {
            val rawUrl = match.groupValues[1].trim()
            if (!rawUrl.startsWith("http", true)) continue
            if (rawUrl.contains("/wp-content/", true) || rawUrl.endsWith(".jpg", true) || rawUrl.endsWith(".png", true)) {
                continue
            }
            val pathSlug = runCatching { URI(rawUrl).path.orEmpty().trim('/') }.getOrDefault("")
            if (pathSlug.isBlank() || !pathSlug.startsWith("download-", true)) continue
            val cleanTitle = pathSlug
                .removePrefix("download-")
                .replace('-', ' ')
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (cleanTitle.isNotBlank() && seen.add(rawUrl)) {
                val resolved = ProviderCloudSupport.resolveAbsoluteUrl(rawUrl, "$baseUrl/") ?: rawUrl
                out.add(ModPostHit(title = cleanTitle, url = resolved))
            }
        }
        return out
    }

    private fun loadSitemapIndex(baseUrl: String, smClient: OkHttpClient): List<String> {
        val now = System.currentTimeMillis()
        cachedSitemapIndex?.let { (cachedBase, urls) ->
            if (cachedBase == baseUrl && now < cachedSitemapExpiresAtMs && urls.isNotEmpty()) {
                return urls
            }
        }
        val indexXml = fetchRawText("$baseUrl/sitemap_index.xml", smClient) ?: return emptyList()
        val sitemapUrls = Regex("""<loc>\s*(https?://[^<\s]*post-sitemap[^<\s]*\.xml)\s*</loc>""", RegexOption.IGNORE_CASE)
            .findAll(indexXml)
            .map { it.groupValues[1].trim() }
            .distinct()
            .toList()
        if (sitemapUrls.isNotEmpty()) {
            cachedSitemapIndex = baseUrl to sitemapUrls
            cachedSitemapExpiresAtMs = now + SITEMAP_CACHE_TTL_MS
            sitemapPostsByUrl.clear()
        }
        return sitemapUrls
    }

    private fun searchPostsViaSitemaps(
        baseUrl: String,
        title: String,
        year: String,
        isTv: Boolean,
        season: Int
    ): List<ModPostHit> {
        val smClient = sitemapClient()
        val sitemapUrls = loadSitemapIndex(baseUrl, smClient)
        if (sitemapUrls.isEmpty()) return emptyList()

        val found = java.util.Collections.synchronizedList(ArrayList<ModPostHit>())
        val seenUrls = java.util.Collections.synchronizedSet(HashSet<String>())

        // Check any already-cached sitemaps immediately
        val uncached = ArrayList<String>()
        for (smUrl in sitemapUrls) {
            val cached = sitemapPostsByUrl[smUrl]
            if (cached != null) {
                for (hit in cached) {
                    if (matchesPostTitle(hit.title, title, year, isTv, season) && seenUrls.add(hit.url)) {
                        found.add(hit)
                    }
                }
            } else {
                uncached.add(smUrl)
            }
        }
        if (uncached.isEmpty()) {
            return found.toList()
        }

        // In unit tests, resolve all uncached sitemaps deterministically before returning
        if (httpClientOverrideForTest != null) {
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                val semaphore = Semaphore(6)
                supervisorScope {
                    uncached.map { smUrl ->
                        async {
                            semaphore.withPermit {
                                val xml = fetchRawText(smUrl, smClient)
                                if (!xml.isNullOrBlank()) {
                                    val entries = parsePostSitemapUrls(xml, baseUrl)
                                    if (entries.isNotEmpty()) sitemapPostsByUrl[smUrl] = entries
                                    for (hit in entries) {
                                        if (matchesPostTitle(hit.title, title, year, isTv, season) && seenUrls.add(hit.url)) {
                                            found.add(hit)
                                        }
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }
            }
            return found.toList()
        }

        // Live mode: fetch in bounded waves (8 concurrent) and return as soon as matches appear,
        // while warming the remaining sitemaps in the background for subsequent searches.
        val waveSize = 8
        val waves = uncached.chunked(waveSize)
        var stoppedWaveIdx = waves.size
        for ((idx, wave) in waves.withIndex()) {
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                supervisorScope {
                    wave.map { smUrl ->
                        async {
                            val xml = fetchRawText(smUrl, smClient)
                            if (!xml.isNullOrBlank()) {
                                val entries = parsePostSitemapUrls(xml, baseUrl)
                                if (entries.isNotEmpty()) sitemapPostsByUrl[smUrl] = entries
                                for (hit in entries) {
                                    if (matchesPostTitle(hit.title, title, year, isTv, season) && seenUrls.add(hit.url)) {
                                        found.add(hit)
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }
            }
            if (found.isNotEmpty()) {
                stoppedWaveIdx = idx + 1
                break
            }
        }
        val remaining = waves.drop(stoppedWaveIdx).flatten()
        if (remaining.isNotEmpty()) {
            val semaphore = Semaphore(4)
            remaining.forEach { smUrl ->
                sitemapBackgroundScope.launch {
                    semaphore.withPermit {
                        if (sitemapPostsByUrl.containsKey(smUrl)) return@withPermit
                        val xml = fetchRawText(smUrl, smClient)
                        if (!xml.isNullOrBlank()) {
                            val entries = parsePostSitemapUrls(xml, baseUrl)
                            if (entries.isNotEmpty()) sitemapPostsByUrl[smUrl] = entries
                        }
                    }
                }
            }
        }
        return found.toList()
    }

    private fun fetchRawText(url: String, client: OkHttpClient = activeClient()): String? {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Accept", "application/xml,text/xml,text/html;q=0.9,*/*;q=0.8")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }

    internal fun extractPostDownloadLinks(
        html: String,
        postUrl: String,
        isTv: Boolean,
        targetSeason: Int
    ): List<ModQualityLink> {
        val doc = Jsoup.parse(html)
        val out = mutableListOf<ModQualityLink>()
        val seen = mutableSetOf<String>()

        doc.select("h3, h4").forEach { heading ->
            val headingText = heading.text().trim()
            if (isTv && targetSeason > 0) {
                val seasons = VegaMoviesProvider.extractExplicitSeasonNumbers(headingText)
                if (seasons.isNotEmpty() && targetSeason !in seasons) return@forEach
            }
            val nextBlock = heading.nextElementSibling() ?: return@forEach
            val episodeAnchor = nextBlock.selectFirst(".maxbutton-episode-links, .maxbutton-g-drive, .maxbutton-af-download")
            val movieAnchor = nextBlock.selectFirst(".maxbutton-download-links")
            val picked = if (isTv) episodeAnchor ?: movieAnchor else movieAnchor ?: episodeAnchor
            val rawHref = picked?.attr("href")?.trim().orEmpty()
            val absHref = ProviderCloudSupport.resolveAbsoluteUrl(rawHref, postUrl) ?: return@forEach
            if (seen.add(absHref)) {
                out.add(
                    ModQualityLink(
                        url = absHref,
                        qualityBadge = ProviderCloudSupport.normalizeQualityBadge(headingText),
                        isEpisodePack = isTv || picked == episodeAnchor
                    )
                )
            }
        }

        // Fallback if theme places maxbutton anchors directly outside h3/h4 + p pairs
        if (out.isEmpty()) {
            doc.select("a.maxbutton-download-links, a.maxbutton-episode-links, a.maxbutton").forEach { a ->
                val absHref = ProviderCloudSupport.resolveAbsoluteUrl(a.attr("href"), postUrl) ?: return@forEach
                if (seen.add(absHref)) {
                    val badge = ProviderCloudSupport.normalizeQualityBadge(a.text())
                    out.add(ModQualityLink(absHref, badge, isTv))
                }
            }
        }

        return out.sortedByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
    }

    internal fun decodeWrappedUrlParam(url: String): String {
        val wrapped = runCatching {
            val query = URI(url).rawQuery.orEmpty()
            query.split("&")
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) null
                    else part.substring(0, idx) to java.net.URLDecoder.decode(part.substring(idx + 1), "UTF-8")
                }
                .firstOrNull { it.first == "url" }
                ?.second
        }.getOrNull() ?: return url

        val candidate = if (wrapped.startsWith("http://", true) || wrapped.startsWith("https://", true)) {
            wrapped
        } else {
            runCatching {
                String(Base64.getDecoder().decode(wrapped), StandardCharsets.UTF_8)
            }.getOrDefault(url)
        }
        return if (candidate.startsWith("http://", true) || candidate.startsWith("https://", true)) {
            candidate
        } else {
            url
        }
    }

    internal fun extractArchiveTargetLinks(
        archiveUrl: String,
        referer: String,
        isTv: Boolean,
        episode: Int
    ): List<String> {
        if (archiveUrl.contains("hubcloud", true) ||
            archiveUrl.contains("gdflix", true) ||
            archiveUrl.contains("driveseed", true) ||
            archiveUrl.contains("driveleech", true) ||
            archiveUrl.contains("thenaukriadda", true) ||
            archiveUrl.contains("sid=", true)
        ) {
            return listOf(archiveUrl)
        }

        var currentUrl = decodeWrappedUrlParam(archiveUrl)
        var html = fetchHtml(currentUrl, referer = referer) ?: return emptyList()
        val visited = hashSetOf(currentUrl)

        repeat(3) {
            val refreshHref = Regex(
                """<meta[^>]+http-equiv=["']refresh["'][^>]+content=["'][^"']*url=([^"';\s>]+)["']""",
                RegexOption.IGNORE_CASE
            ).find(html)?.groupValues?.getOrNull(1) ?: return@repeat
            val nextUrl = ProviderCloudSupport.resolveAbsoluteUrl(refreshHref, currentUrl) ?: return@repeat
            if (!visited.add(nextUrl)) return@repeat
            currentUrl = nextUrl
            html = fetchHtml(currentUrl, referer = referer) ?: return@repeat
        }

        val doc = Jsoup.parse(html)
        val targets = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        val epPattern = Regex("""\b(?:Episode|Ep|E)\s*0*${episode}\b""", RegexOption.IGNORE_CASE)

        if (isTv && episode > 0) {
            doc.select("h3, h4, a.maxbutton").forEach { el ->
                val text = el.text().trim()
                if (!epPattern.containsMatchIn(text)) return@forEach
                val anchor = if (el.tagName().equals("a", true)) el else el.selectFirst("a[href]")
                val href = anchor?.attr("href")?.let {
                    ProviderCloudSupport.resolveAbsoluteUrl(it, currentUrl)
                }
                if (!href.isNullOrBlank() && seen.add(href)) {
                    targets.add(href)
                }
            }
        }

        if (targets.isEmpty()) {
            doc.select("h3 a[href], h4 a[href], a.maxbutton[href], a[href*='thenaukriadda'], a[href*='driveseed'], a[href*='hubcloud'], a[href*='gdflix']")
                .forEach { a ->
                    val label = a.text().trim()
                    if (label.contains("comment", true) ||
                        label.contains("telegram", true) ||
                        label.contains("report", true) ||
                        label.contains("broken", true)
                    ) return@forEach
                    val href = ProviderCloudSupport.resolveAbsoluteUrl(a.attr("href"), currentUrl) ?: return@forEach
                    if (seen.add(href)) targets.add(href)
                }
        }
        return targets.sortedBy { href ->
            when {
                href.contains("hubcloud", true) || href.contains("driveseed", true) || href.contains("gdflix", true) -> 0
                href.contains("thenaukriadda", true) || href.contains("sid=", true) -> 1
                href.contains("gdrivepro", true) -> 3
                else -> 2
            }
        }
    }

    internal suspend fun resolveHopAndExtract(
        initialUrl: String,
        referer: String,
        postTitle: String,
        qualityBadge: String,
        isTv: Boolean,
        episode: Int
    ): List<StreamItem> {
        var targetUrl = initialUrl.trim()

        if (targetUrl.contains("thenaukriadda", true) || targetUrl.contains("sid=", true)) {
            bypassThenaukriadda(targetUrl)?.let { targetUrl = it }
        }

        if (!targetUrl.contains("driveseed", true) &&
            !targetUrl.contains("driveleech", true) &&
            !targetUrl.contains("appdrive", true) &&
            !targetUrl.contains("hubcloud", true) &&
            !targetUrl.contains("gdflix", true)
        ) {
            bypassLegacyWpHttp(targetUrl)?.let { targetUrl = it }
        }

        if (targetUrl.contains("unblockedgames", true) || targetUrl.contains("leechpro", true)) {
            val html = fetchHtml(targetUrl, referer = referer).orEmpty()
            val hop = Regex("""content=["']\d+;\s*url=([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)
                ?: Regex("""location\.replace\(["']([^"']+)["']\)""", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.getOrNull(1)
            if (!hop.isNullOrBlank()) {
                ProviderCloudSupport.resolveAbsoluteUrl(hop.replace("\\", ""), targetUrl)?.let {
                    targetUrl = it
                }
            }
        }

        if (targetUrl.contains("driveseed", true) ||
            targetUrl.contains("driveleech", true) ||
            targetUrl.contains("appdrive", true)
        ) {
            val driveStreams = extractStreamsFromDriveseed(
                driveUrl = targetUrl,
                postTitle = postTitle,
                qualityBadge = qualityBadge
            )
            if (driveStreams.isNotEmpty()) return driveStreams
        }

        val pathBeforeQuery = targetUrl.substringBefore("?")
        if (!targetUrl.contains("url=", true) &&
            Regex("""\.(mp4|mkv|m3u8|mpd)$""", RegexOption.IGNORE_CASE).containsMatchIn(pathBeforeQuery)
        ) {
            return listOf(
                ProviderCloudSupport.buildDirectStream(
                    url = targetUrl,
                    serverName = "CF Worker",
                    title = postTitle,
                    qualityBadge = qualityBadge,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME
                )
            )
        }

        if (targetUrl.contains("hubcloud", true) ||
            targetUrl.contains("gdflix", true) ||
            targetUrl.contains("gofile.io", true) ||
            targetUrl.contains("filepress", true) ||
            targetUrl.contains("fastdl", true) ||
            targetUrl.contains("driveseed", true) ||
            targetUrl.contains("driveleech", true)
        ) {
            val candidate = VegaMoviesProvider.VegaReleaseCandidate(
                fullTitle = postTitle,
                downloadUrl = targetUrl,
                qualityBadge = qualityBadge,
                audioInfo = ProviderCloudSupport.inferAudioSummary(postTitle),
                sizeFormatted = ""
            )
            return ProviderCloudSupport.resolveCandidateCloudStreams(
                candidate = candidate,
                isTv = isTv,
                episode = episode,
                providerId = PROVIDER_ID,
                providerName = PROVIDER_NAME
            )
        }

        return emptyList()
    }

    internal fun bypassThenaukriadda(initialUrl: String): String? {
        return try {
            // Use NO_COOKIES on OkHttpClient so BridgeInterceptor does not overwrite our
            // explicit Cookie header (containing sc() token cookies) with shared Jar cookies.
            val stepClient = if (httpClientOverrideForTest != null) {
                activeClient()
            } else {
                activeClient().newBuilder()
                    .cookieJar(okhttp3.CookieJar.NO_COOKIES)
                    .build()
            }
            val cookieMap = linkedMapOf<String, String>()
            fun cookieHeader(): String = cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
            fun captureCookies(headers: okhttp3.Headers) {
                headers.values("Set-Cookie").forEach { raw ->
                    val kv = raw.substringBefore(";").trim()
                    val eq = kv.indexOf('=')
                    if (eq > 0) cookieMap[kv.substring(0, eq).trim()] = kv.substring(eq + 1).trim()
                }
            }

            // Step 1: GET initial URL -> _lp_http
            val modRef = ProviderCloudSupport.getDynamicUrl("moviesmodReferer", "https://moviesmod.ai.in")
                .trimEnd('/') + "/"
            val req1 = Request.Builder()
                .url(initialUrl)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Referer", modRef)
                .build()
            var html1 = ""
            stepClient.newCall(req1).execute().use { resp ->
                captureCookies(resp.headers)
                html1 = resp.body?.string().orEmpty()
            }
            val doc1 = Jsoup.parse(html1)
            val lpHttp = doc1.selectFirst("input[name=_lp_http]")?.attr("value").orEmpty()
            if (lpHttp.isBlank()) {
                val direct = Regex("""location\.replace\(["']([^"']+)["']\)""").find(html1)?.groupValues?.getOrNull(1)
                return direct?.replace("\\", "") ?: initialUrl
            }
            val rawAction1 = doc1.selectFirst("form#lp-land")?.attr("action")
                ?: doc1.selectFirst("form")?.attr("action")
                ?: initialUrl
            val action1 = ProviderCloudSupport.resolveAbsoluteUrl(rawAction1, initialUrl) ?: initialUrl

            // Step 2: POST _lp_http
            val body1 = FormBody.Builder().add("_lp_http", lpHttp).build()
            val req2 = Request.Builder()
                .url(action1)
                .post(body1)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Referer", initialUrl)
                .apply { cookieHeader().takeIf { it.isNotBlank() }?.let { header("Cookie", it) } }
                .build()
            var html2 = ""
            stepClient.newCall(req2).execute().use { resp ->
                captureCookies(resp.headers)
                html2 = resp.body?.string().orEmpty()
            }
            val doc2 = Jsoup.parse(html2)
            val form2 = doc2.selectFirst("form#lp-s1-form") ?: doc2.selectFirst("form")
            val rawAction2 = form2?.attr("action") ?: action1
            val action2 = ProviderCloudSupport.resolveAbsoluteUrl(rawAction2, action1) ?: action1

            val fb2 = FormBody.Builder()
            form2?.select("input")?.forEach { inp ->
                val n = inp.attr("name")
                val v = inp.attr("value")
                if (n.isNotBlank()) fb2.add(n, v)
            }

            // Step 3: POST to article slug page -> sc('token', 'val')
            val req3 = Request.Builder()
                .url(action2)
                .post(fb2.build())
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Referer", action1)
                .apply { cookieHeader().takeIf { it.isNotBlank() }?.let { header("Cookie", it) } }
                .build()
            var html3 = ""
            stepClient.newCall(req3).execute().use { resp ->
                captureCookies(resp.headers)
                html3 = resp.body?.string().orEmpty()
            }

            val scMatch = Regex(
                """sc\(\s*["']([^"']+)["']\s*,\s*(encodeURIComponent\(\s*)?["']([^"']+)["']"""
            ).find(html3)
            if (scMatch == null) {
                val directGo = Regex("""href\s*[:=,(]\s*["'](https?://[^"']*?[?&]lp_go=[^"']*)["']""")
                    .find(html3)?.groupValues?.getOrNull(1)?.replace("\\/", "/")
                if (!directGo.isNullOrBlank()) return directGo
                val directReplace = Regex("""location\.replace\(["']([^"']+)["']\)""").find(html3)?.groupValues?.getOrNull(1)
                return directReplace?.replace("\\", "") ?: action2
            }

            val tokenName = scMatch.groupValues[1]
            val usedEncode = scMatch.groupValues[2].isNotBlank()
            val rawTokenVal = scMatch.groupValues[3].replace("\\/", "/")
            val encodedTokenVal = if (usedEncode) {
                URLEncoder.encode(rawTokenVal, "UTF-8").replace("+", "%20")
            } else {
                rawTokenVal
            }
            cookieMap[tokenName] = encodedTokenVal
            val origin2 = URI(action2).let { "${it.scheme}://${it.authority}" }
            val explicitLpGo = Regex(
                """setAttribute\(\s*["']href["']\s*,\s*["'](https?:[^"']*?[?&]lp_go=[^"']+)["']\s*\)"""
            ).find(html3)?.groupValues?.getOrNull(1)?.replace("\\/", "/")
            val lpGoUrl = explicitLpGo ?: "$origin2/?lp_go=$tokenName"

            // Step 4: GET lp_go URL
            val req4 = Request.Builder()
                .url(lpGoUrl)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Referer", action2)
                .apply { cookieHeader().takeIf { it.isNotBlank() }?.let { header("Cookie", it) } }
                .build()
            stepClient.newCall(req4).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val html4 = resp.body?.string().orEmpty()
                val redirectReplace = Regex("""location\.replace\(["']([^"']+)["']\)""").find(html4)?.groupValues?.getOrNull(1)
                redirectReplace?.replace("\\", "") ?: finalUrl
            }
        } catch (e: Exception) {
            Log.w(TAG, "thenaukriadda unwrap failed for $initialUrl: ${e.message}")
            null
        }
    }

    private fun bypassLegacyWpHttp(url: String): String? {
        return try {
            val sid = if (url.contains("sid=")) url.substringAfter("sid=") else ""
            var formUrl = url.substringBefore("?")
            val wpHtml = if (sid.isNotBlank()) {
                val req = Request.Builder()
                    .url(formUrl)
                    .post(FormBody.Builder().add("_wp_http", sid).build())
                    .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                    .build()
                activeClient().newCall(req).execute().use { it.body?.string().orEmpty() }
            } else {
                fetchHtml(url, referer = url).orEmpty()
            }
            val doc1 = Jsoup.parse(wpHtml)
            val wpHttp2 = doc1.selectFirst("input[name=_wp_http2]")?.attr("value").orEmpty()
            if (wpHttp2.isBlank()) return null
            doc1.selectFirst("form")?.attr("action")?.takeIf { it.isNotBlank() }?.let { act ->
                formUrl = ProviderCloudSupport.resolveAbsoluteUrl(act, formUrl) ?: formUrl
            }

            val req2 = Request.Builder()
                .url(formUrl)
                .post(FormBody.Builder().add("_wp_http2", wpHttp2).build())
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Referer", url)
                .build()
            val html2 = activeClient().newCall(req2).execute().use { it.body?.string().orEmpty() }
            val link = Regex("""setAttribute\(\s*["']href["']\s*,\s*["'](.*?)["']""").find(html2)?.groupValues?.getOrNull(1)
                ?: return null
            val cookieName = link.substringAfter("=", "")
            val req3 = Request.Builder()
                .url(link)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Referer", formUrl)
                .apply { if (cookieName.isNotBlank()) header("Cookie", "$cookieName=$wpHttp2") }
                .build()
            activeClient().newCall(req3).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val html3 = resp.body?.string().orEmpty()
                Regex("""content=["']\d+;\s*url=([^"']+)["']""", RegexOption.IGNORE_CASE).find(html3)?.groupValues?.getOrNull(1)
                    ?: Regex("""location\.replace\(["']([^"']+)["']\)""", RegexOption.IGNORE_CASE).find(html3)?.groupValues?.getOrNull(1)
                    ?: finalUrl
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun extractStreamsFromDriveseed(
        driveUrl: String,
        postTitle: String,
        qualityBadge: String
    ): List<StreamItem> {
        val streams = mutableListOf<StreamItem>()
        val seen = mutableSetOf<String>()

        fun add(server: String, url: String?) {
            val clean = url?.trim().orEmpty()
            if ((clean.startsWith("http://", true) || clean.startsWith("https://", true)) && seen.add(clean)) {
                streams.add(
                    ProviderCloudSupport.buildDirectStream(
                        url = clean,
                        serverName = server,
                        title = postTitle,
                        qualityBadge = qualityBadge,
                        providerId = PROVIDER_ID,
                        providerName = PROVIDER_NAME
                    )
                )
            }
        }

        var fileUrl = driveUrl
        if (driveUrl.contains("/r?")) {
            val redirectRef = ProviderCloudSupport.getDynamicUrl("moviesmodDriveReferer", "https://en.thenaukriadda.in")
                .trimEnd('/') + "/"
            val rHtml = fetchHtml(driveUrl, referer = redirectRef).orEmpty()
            val next = Regex("""location\.replace\(["']([^"']+)["']\)""").find(rHtml)?.groupValues?.getOrNull(1)
            if (!next.isNullOrBlank()) {
                ProviderCloudSupport.resolveAbsoluteUrl(next.replace("\\", ""), driveUrl)?.let { fileUrl = it }
            }
        }

        val fileHtml = fetchHtml(fileUrl, referer = driveUrl).orEmpty()
        if (fileHtml.isBlank()) return emptyList()
        val fileDoc = Jsoup.parse(fileHtml)

        // 1. Resume Cloud (/zfile)
        val zfileUrl = fileUrl.replace("/file/", "/zfile/")
        if (zfileUrl != fileUrl) {
            val zHtml = fetchHtml(zfileUrl, referer = fileUrl).orEmpty()
            if (zHtml.isNotBlank()) {
                val zDoc = Jsoup.parse(zHtml)
                zDoc.select("a[href]").forEach { a ->
                    val href = a.attr("href").trim()
                    if (href.contains("workers.dev", true) ||
                        href.contains("r2.dev", true) ||
                        Regex("""\.(mp4|mkv|m3u8)($|\?)""", RegexOption.IGNORE_CASE).containsMatchIn(href)
                    ) {
                        add("ResumeCloud", href)
                    }
                }
            }
        }

        // 2. Direct worker/media anchors on /file page (skip wrapper links containing url= query)
        fileDoc.select("a[href]").forEach { a ->
            val href = a.attr("href").trim()
            val hrefPath = href.substringBefore("?")
            if (!href.contains("url=", true) && (
                    href.contains("workers.dev", true) ||
                        href.contains("r2.dev", true) ||
                        Regex("""\.(mp4|mkv|m3u8)$""", RegexOption.IGNORE_CASE).containsMatchIn(hrefPath)
                    )
            ) {
                add("CF Worker", href)
            }
        }

        // 3. Instant Download (.btn-danger)
        val instantHref = fileDoc.selectFirst(".btn-danger, a:contains(Instant Download)")?.attr("href")?.trim().orEmpty()
        if (instantHref.startsWith("http")) {
            if (instantHref.contains("url=")) {
                runCatching {
                    java.net.URLDecoder.decode(instantHref.substringAfter("url="), "UTF-8")
                }.getOrNull()?.takeIf { it.startsWith("http") }?.let { add("Instant Download", it) }
            } else {
                val noRedirClient = activeClient().newBuilder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build()
                runCatching {
                    val vReq = Request.Builder()
                        .url(instantHref)
                        .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                        .header("Referer", fileUrl)
                        .build()
                    noRedirClient.newCall(vReq).execute().use { vRes ->
                        val loc = vRes.header("location")
                        if (!loc.isNullOrBlank()) {
                            val resolved = if (loc.contains("url=")) {
                                java.net.URLDecoder.decode(loc.substringAfter("url="), "UTF-8")
                            } else loc
                            add("Instant Download", resolved)
                        } else {
                            val vHtml = vRes.body?.string().orEmpty()
                            val nextPath = Regex("""window\.location\.href\s*=\s*["']([^"']+)["']""")
                                .find(vHtml)?.groupValues?.getOrNull(1)
                            if (!nextPath.isNullOrBlank()) {
                                val nextUrl = ProviderCloudSupport.resolveAbsoluteUrl(nextPath, instantHref)
                                if (!nextUrl.isNullOrBlank()) {
                                    val uReq = Request.Builder()
                                        .url(nextUrl)
                                        .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                                        .header("Referer", instantHref)
                                        .build()
                                    noRedirClient.newCall(uReq).execute().use { uRes ->
                                        val loc2 = uRes.header("location")
                                        if (!loc2.isNullOrBlank()) {
                                            add("Instant Download", loc2)
                                        } else {
                                            val uHtml = uRes.body?.string().orEmpty()
                                            val btn = Jsoup.parse(uHtml)
                                                .selectFirst("#downloadBtn, a.btn-danger, a.btn-success")
                                                ?.attr("href")
                                            add("Instant Download", btn)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Fallback /wfile?type=1,2
        if (streams.isEmpty()) {
            for (t in listOf(1, 2)) {
                val wUrl = fileUrl.replace("/file/", "/wfile/") + "?type=$t"
                val wHtml = fetchHtml(wUrl, referer = fileUrl).orEmpty()
                if (wHtml.isNotBlank()) {
                    Jsoup.parse(wHtml).select(".btn-success, a.btn").forEach { a ->
                        add("ResumeCloud", a.attr("href"))
                    }
                }
            }
        }

        return streams
    }

    private fun fetchHtml(
        url: String,
        referer: String,
        allowInteractiveWaf: Boolean = (httpClientOverrideForTest == null)
    ): String? {
        return ProviderCloudSupport.fetchHtmlWithWafFallback(
            url = url,
            referer = referer,
            client = activeClient(),
            allowWafPrompt = allowInteractiveWaf
        )
    }
}
