package com.oam.zenithmovies.data.provider

import android.util.Log
import com.google.gson.JsonParser
import com.oam.zenithmovies.streaming.model.StreamItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Native Kotlin implementation of HDHub4u provider from the Vega ecosystem.
 *
 * Searches HDHub4u's Pingora JSON search API (matching IMDb ID or normalized title) with HTML search fallback,
 * resolves `s('o', ...)` Base64+ROT13 redirect pages (`greenmotors.club` / `hblinks.lol` / `hubdrive`),
 * and delegates final `HubCloud` / `HubCDN` links into playable direct ExoPlayer streams.
 */
object HdHub4uProvider {

    private const val TAG = "HdHub4uProvider"
    private const val PROVIDER_ID = "hdhub4u"
    private const val PROVIDER_NAME = "HDHub4u"
    private const val DEFAULT_BASE_URL = "https://new17.hdhub4u.cl"
    private const val PINGORA_SEARCH_URL =
        "https://search.pingora.fyi/collections/post/documents/search"
    private const val HDB_COOKIE = "xla=s4t"

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var baseUrlOverrideForTest: String? = null

    @Volatile
    internal var pingoraSearchUrlOverrideForTest: String? = null

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        baseUrlOverrideForTest = null
        pingoraSearchUrlOverrideForTest = null
    }

    private fun activeClient(): OkHttpClient =
        httpClientOverrideForTest ?: ProviderCloudSupport.sharedProviderClient

    private fun resolveBaseUrl(): String =
        (baseUrlOverrideForTest ?: ProviderCloudSupport.getDynamicUrl("hdhub", DEFAULT_BASE_URL, activeClient()))
            .trimEnd('/')

    private fun activePingoraUrl(): String = pingoraSearchUrlOverrideForTest ?: PINGORA_SEARCH_URL

    data class HdHubPostHit(
        val title: String,
        val url: String,
        val imdbId: String
    )

    data class HdHubQualityLink(
        val url: String,
        val label: String,
        val qualityBadge: String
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
        if (title.isBlank() && imdbId.isNullOrBlank()) return@withContext emptyList()
        val baseUrl = resolveBaseUrl()
        val hits = searchPosts(baseUrl, imdbId.orEmpty().trim(), title.trim(), year.trim(), isTv, season)
        if (hits.isEmpty()) {
            Log.d(TAG, "No matching HDHub4u posts for '$title' (imdb=$imdbId)")
            return@withContext emptyList()
        }

        val collected = mutableListOf<StreamItem>()
        val seenUrls = mutableSetOf<String>()

        for (hit in hits.take(2)) {
            val postHtml = fetchHtml(hit.url, referer = "$baseUrl/", withHdbCookie = true) ?: continue
            val links = if (isTv && episode > 0) {
                extractTvReleaseLinks(postHtml, hit.url, episode, season)
            } else {
                extractMovieReleaseLinks(postHtml, hit.url)
            }

            for (linkItem in links.take(5)) {
                val resolved = resolveLinkToStreams(
                    rawLink = linkItem.url,
                    postTitle = hit.title,
                    qualityBadge = linkItem.qualityBadge,
                    postUrl = hit.url,
                    isTv = isTv,
                    episode = episode
                )
                for (stream in resolved) {
                    if (seenUrls.add(stream.url)) {
                        collected.add(stream)
                        onStreamFound(stream)
                    }
                }
                if (collected.size >= 6) break
            }
            if (collected.isNotEmpty()) break
        }

        Log.i(TAG, "HDHub4u extracted ${collected.size} streams for '$title'")
        collected
    }

    internal fun searchPosts(
        baseUrl: String,
        imdbId: String,
        title: String,
        year: String,
        isTv: Boolean,
        season: Int
    ): List<HdHubPostHit> {
        val queries = buildList {
            if (imdbId.startsWith("tt", ignoreCase = true)) add(imdbId)
            val clean = title.replace(Regex("""[:\-–_]"""), " ").replace(Regex("""\s+"""), " ").trim()
            if (clean.isNotBlank() && clean !in this) add(clean)
        }

        val matched = mutableListOf<HdHubPostHit>()
        val seenUrls = mutableSetOf<String>()

        for (query in queries) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val searchUrl = "${activePingoraUrl()}?q=$encoded&query_by=post_title,category,stars,director,imdb_id&query_by_weights=4,2,2,2,4&sort_by=sort_by_date:desc&limit=15&highlight_fields=none&use_cache=true"
            val jsonText = fetchHtml(searchUrl, referer = "$baseUrl/", withHdbCookie = true, acceptJson = true)
            if (!jsonText.isNullOrBlank()) {
                val parsedHits = parsePingoraHits(jsonText, baseUrl)
                for (hit in parsedHits) {
                    if (isPostRelevant(hit, imdbId, title, year, isTv, season) && seenUrls.add(hit.url)) {
                        matched.add(hit)
                    }
                }
                if (matched.isNotEmpty()) return matched
            }
        }

        // WordPress HTML search fallback if Pingora fails or returns nothing
        val cleanQuery = title.replace(Regex("""[:\-–_]"""), " ").replace(Regex("""\s+"""), " ").trim()
        if (cleanQuery.isNotBlank()) {
            val wpSearchUrl = "$baseUrl/?s=${URLEncoder.encode(cleanQuery, "UTF-8")}"
            val html = fetchHtml(wpSearchUrl, referer = "$baseUrl/", withHdbCookie = true)
            if (!html.isNullOrBlank() && !ProviderCloudSupport.isCloudflareChallenge(html)) {
                val doc = Jsoup.parse(html)
                doc.select("article a[href], .recent-movies a[href], .thumb a[href], h2 a[href]").forEach { a ->
                    val href = ProviderCloudSupport.resolveAbsoluteUrl(a.attr("href"), "$baseUrl/") ?: return@forEach
                    val cardTitle = a.attr("title").ifBlank { a.text() }.replace("Download", "", true).trim()
                    if (cardTitle.isBlank()) return@forEach
                    val hit = HdHubPostHit(cardTitle, href, "")
                    if (isPostRelevant(hit, imdbId, title, year, isTv, season) && seenUrls.add(hit.url)) {
                        matched.add(hit)
                    }
                }
            }
        }
        return matched
    }

    internal fun parsePingoraHits(jsonText: String, baseUrl: String): List<HdHubPostHit> {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return emptyList()
        val hitsArr = root.getAsJsonArray("hits") ?: return emptyList()
        val out = mutableListOf<HdHubPostHit>()
        for (elem in hitsArr) {
            val doc = elem.takeIf { it.isJsonObject }?.asJsonObject?.getAsJsonObject("document") ?: continue
            val rawTitle = doc.get("post_title")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                .replace("Download", "", true).trim()
            val permalink = doc.get("permalink")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
            val hitImdb = doc.get("imdb_id")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
            val absUrl = ProviderCloudSupport.resolveAbsoluteUrl(permalink, "$baseUrl/") ?: continue
            if (rawTitle.isNotBlank()) {
                out.add(HdHubPostHit(title = rawTitle, url = absUrl, imdbId = hitImdb))
            }
        }
        return out
    }

    private fun isPostRelevant(
        hit: HdHubPostHit,
        expectedImdb: String,
        expectedTitle: String,
        expectedYear: String,
        isTv: Boolean,
        season: Int
    ): Boolean {
        if (TitleMatcher.isTrailerOrClip(hit.title)) return false
        val imdbMatch = expectedImdb.startsWith("tt", true) &&
            hit.imdbId.equals(expectedImdb, ignoreCase = true)
        val titleMatch = expectedTitle.isNotBlank() && TitleMatcher.isTitleMatch(expectedTitle, hit.title, isTv)

        if (!imdbMatch && !titleMatch) return false
        if (!isTv) {
            val seasonsInPost = VegaMoviesProvider.extractExplicitSeasonNumbers(hit.title)
            if (seasonsInPost.isNotEmpty()) return false
            if (!imdbMatch && !TitleMatcher.isYearConsistent(expectedYear, hit.title)) return false
        } else if (season > 0) {
            val seasonsInPost = VegaMoviesProvider.extractExplicitSeasonNumbers(hit.title)
            if (seasonsInPost.isNotEmpty() && season !in seasonsInPost) return false
        }
        return true
    }

    internal fun extractMovieReleaseLinks(html: String, postUrl: String): List<HdHubQualityLink> {
        val doc = Jsoup.parse(html)
        doc.select("script,style,nav,footer").remove()
        val container = doc.selectFirst(".page-body") ?: doc.selectFirst(".entry-content") ?: doc.body()
        val results = mutableListOf<HdHubQualityLink>()
        val seen = mutableSetOf<String>()

        container.select("a[href]").forEach { a ->
            val href = ProviderCloudSupport.resolveAbsoluteUrl(a.attr("href"), postUrl) ?: return@forEach
            val lowerHref = href.lowercase()
            val text = a.text().trim()
            val lowerText = text.lowercase()
            val looksLikeQualityOrLocker =
                Regex("""\b(480p|720p|1080p|2160p|4k)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerText) ||
                    lowerHref.contains("hubcloud") ||
                    lowerHref.contains("hubdrive") ||
                    lowerHref.contains("hubcdn") ||
                    lowerHref.contains("greenmotors") ||
                    lowerHref.contains("gadgetsweb") ||
                    lowerHref.contains("hblinks") ||
                    lowerHref.contains("?id=")

            if (looksLikeQualityOrLocker &&
                !lowerHref.contains("imdb.com") &&
                !lowerHref.contains("t.me/") &&
                seen.add(href)
            ) {
                val badge = ProviderCloudSupport.normalizeQualityBadge("$text $href")
                results.add(HdHubQualityLink(url = href, label = text.ifBlank { badge }, qualityBadge = badge))
            }
        }

        return results.sortedByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
    }

    internal fun extractTvReleaseLinks(
        html: String,
        postUrl: String,
        targetEpisode: Int,
        targetSeason: Int
    ): List<HdHubQualityLink> {
        val doc = Jsoup.parse(html)
        doc.select("script,style,nav,footer").remove()
        val container = doc.selectFirst(".page-body") ?: doc.selectFirst(".entry-content") ?: doc.body()
        val epSpecific = mutableListOf<HdHubQualityLink>()
        val seen = mutableSetOf<String>()
        var currentEpisode = 0
        var sectionQuality = ""
        var activeQuality = ""

        val epNumberRegex = Regex("""^(?:episodes?\s*[:.-]?\s*|ep\.?\s*|e)0*(\d+)\b""", RegexOption.IGNORE_CASE)
        container.select("h2,h3,h4,h5,h6,p,strong,a[href]").forEach { el ->
            val tagName = el.tagName().lowercase()
            if (tagName != "a") {
                val own = el.clone()
                own.select("h1,h2,h3,h4,h5,h6,p,strong").remove()
                val txt = own.text().replace(Regex("""\s+"""), " ").trim()
                val num = epNumberRegex.find(txt)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (Regex("""episode.*(?:links|index)|single\s+episode""", RegexOption.IGNORE_CASE).containsMatchIn(txt) && num == null) {
                    sectionQuality = ProviderCloudSupport.normalizeQualityBadge(txt)
                    activeQuality = sectionQuality
                    currentEpisode = 0
                } else if (num != null) {
                    currentEpisode = num
                    val q = ProviderCloudSupport.normalizeQualityBadge(txt)
                    activeQuality = if (q != "HD") q else sectionQuality
                } else {
                    val q = ProviderCloudSupport.normalizeQualityBadge(txt)
                    if (q != "HD") activeQuality = q
                    else if (tagName in setOf("h2", "h3") && Regex("""storyline|review|description""", RegexOption.IGNORE_CASE).containsMatchIn(txt)) {
                        currentEpisode = 0
                    }
                }
            } else {
                val anchorText = el.text().trim()
                val numInAnchor = epNumberRegex.find(anchorText)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val effectiveEp = numInAnchor ?: currentEpisode
                if (effectiveEp == targetEpisode) {
                    val href = ProviderCloudSupport.resolveAbsoluteUrl(el.attr("href"), postUrl) ?: return@forEach
                    val isCandidate = numInAnchor != null ||
                        href.contains("hubdrive", true) ||
                        href.contains("hubcloud", true) ||
                        href.contains("greenmotors", true) ||
                        href.contains("?id=") ||
                        anchorText.contains("drive", true) ||
                        anchorText.contains("watch", true)
                    if (isCandidate && seen.add(href)) {
                        val badge = ProviderCloudSupport.normalizeQualityBadge(anchorText).let {
                            if (it != "HD") it else activeQuality.ifBlank { "HD" }
                        }
                        epSpecific.add(HdHubQualityLink(href, anchorText.ifBlank { "Ep $targetEpisode" }, badge))
                    }
                }
            }
        }

        if (epSpecific.isNotEmpty()) {
            return epSpecific.sortedByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
        }

        // Fall back to season-pack links (extractFromHubcloud unpacks Episode N inside HubCloud packs)
        return extractMovieReleaseLinks(html, postUrl)
    }

    /**
     * Decodes HDHub4u's `s('o', '...')` payload (`Base64 -> Base64 -> ROT13 -> Base64 -> JSON.o -> Base64`).
     */
    internal fun decodeSRedirectPayload(encrypted: String): String? {
        if (encrypted.isBlank()) return null
        return runCatching {
            val dec1 = String(Base64.getDecoder().decode(encrypted.trim()), StandardCharsets.UTF_8)
            val dec2 = String(Base64.getDecoder().decode(dec1), StandardCharsets.UTF_8)
            val rot = rot13(dec2)
            val jsonStr = String(Base64.getDecoder().decode(rot), StandardCharsets.UTF_8)
            val obj = JsonParser.parseString(jsonStr).asJsonObject
            val encodedTarget = obj.get("o")?.takeIf { it.isJsonPrimitive }?.asString ?: return null
            val targetUrl = String(Base64.getDecoder().decode(encodedTarget), StandardCharsets.UTF_8).trim()
            targetUrl.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        }.getOrNull()
    }

    private fun rot13(input: String): String = buildString(input.length) {
        for (ch in input) {
            append(
                when (ch) {
                    in 'A'..'Z' -> ('A'.code + (ch.code - 'A'.code + 13) % 26).toChar()
                    in 'a'..'z' -> ('a'.code + (ch.code - 'a'.code + 13) % 26).toChar()
                    else -> ch
                }
            )
        }
    }

    internal suspend fun resolveLinkToStreams(
        rawLink: String,
        postTitle: String,
        qualityBadge: String,
        postUrl: String,
        isTv: Boolean,
        episode: Int
    ): List<StreamItem> {
        var currentUrl = rawLink.trim()
        val streams = mutableListOf<StreamItem>()

        if (!currentUrl.contains("hubcloud", true) &&
            !currentUrl.contains("/drive/", true) &&
            !currentUrl.contains("gdflix", true) &&
            !currentUrl.contains("gofile.io", true)
        ) {
            var html = fetchHtml(currentUrl, referer = postUrl, withHdbCookie = true).orEmpty()
            val reurl = Regex("""var\s+reurl\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)
            if (!reurl.isNullOrBlank()) {
                val absReurl = ProviderCloudSupport.resolveAbsoluteUrl(reurl, currentUrl) ?: reurl
                html = fetchHtml(absReurl, referer = currentUrl, withHdbCookie = true) ?: html
                currentUrl = absReurl
            }

            val encrypted = Regex("""s\(\s*['"]o['"]\s*,\s*['"]([^'"]+)['"]\s*,\s*180""")
                .find(html)?.groupValues?.getOrNull(1)
                ?: html.substringAfter("s('o','", "").substringBefore("',180", "").takeIf { it.isNotBlank() }

            if (!encrypted.isNullOrBlank()) {
                val nextUrl = decodeSRedirectPayload(encrypted)
                if (!nextUrl.isNullOrBlank()) {
                    currentUrl = nextUrl
                    html = fetchHtml(currentUrl, referer = currentUrl, withHdbCookie = false) ?: ""
                }
            }

            if (html.isNotBlank()) {
                val doc = Jsoup.parse(html)
                val directR2 = doc.selectFirst("a[href*='r2.dev']")?.attr("href")?.trim()
                if (!directR2.isNullOrBlank() && directR2.startsWith("http")) {
                    streams.add(
                        ProviderCloudSupport.buildDirectStream(
                            url = directR2,
                            serverName = "HubCdn",
                            title = postTitle,
                            qualityBadge = qualityBadge,
                            providerId = PROVIDER_ID,
                            providerName = PROVIDER_NAME
                        )
                    )
                }

                val lockerHref = doc.select("a[href*='hubcloud'][href*='/drive/'], a[href*='hubcloud'], a[href*='hubdrive']")
                    .firstOrNull()?.attr("href")?.trim()
                if (!lockerHref.isNullOrBlank()) {
                    ProviderCloudSupport.resolveAbsoluteUrl(lockerHref, currentUrl)?.let {
                        currentUrl = it
                    }
                }
            }
        }

        // Unwrap HubDrive intermediate page -> HubCloud link
        if (currentUrl.contains("hubdrive", true)) {
            val hdHtml = fetchHtml(currentUrl, referer = postUrl, withHdbCookie = false).orEmpty()
            val doc = Jsoup.parse(hdHtml)
            val unwrapped = doc.selectFirst(".btn.btn-primary.btn-user.btn-success1")?.attr("href")?.trim()
                ?: doc.selectFirst("a[href*='hubcloud']")?.attr("href")?.trim()
                ?: Regex("""<META\s+HTTP-EQUIV=["']refresh["']\s+content=["']0;\s*url=([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(hdHtml)?.groupValues?.getOrNull(1)
            if (!unwrapped.isNullOrBlank()) {
                ProviderCloudSupport.resolveAbsoluteUrl(unwrapped, currentUrl)?.let { currentUrl = it }
            }
        }

        if (currentUrl.contains("hubcloud", true) ||
            currentUrl.contains("/drive/", true) ||
            currentUrl.contains("gdflix", true) ||
            currentUrl.contains("gofile.io", true)
        ) {
            val candidate = VegaMoviesProvider.VegaReleaseCandidate(
                fullTitle = postTitle,
                downloadUrl = currentUrl,
                qualityBadge = qualityBadge,
                audioInfo = ProviderCloudSupport.inferAudioSummary(postTitle),
                sizeFormatted = ""
            )
            streams.addAll(
                ProviderCloudSupport.resolveCandidateCloudStreams(
                    candidate = candidate,
                    isTv = isTv,
                    episode = episode,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME
                )
            )
        }

        return streams.distinctBy { it.url }
    }

    private fun fetchHtml(
        url: String,
        referer: String,
        withHdbCookie: Boolean,
        acceptJson: Boolean = false
    ): String? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Referer", referer)
                .header(
                    "Accept",
                    if (acceptJson) "application/json, text/plain, */*"
                    else "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                )
                .apply {
                    if (withHdbCookie) header("Cookie", HDB_COOKIE)
                }
                .build()
            activeClient().newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "HDHub4u HTTP ${resp.code} for $url")
                    return null
                }
                resp.body?.string()
            }
        } catch (e: Exception) {
            Log.w(TAG, "HDHub4u request error for $url: ${e.message}")
            null
        }
    }
}
