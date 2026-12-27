package com.oam.zenithmovies.data.provider

import android.util.Log
import com.google.gson.JsonParser
import com.oam.zenithmovies.streaming.model.StreamItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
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

    private fun activePingoraUrl(): String =
        pingoraSearchUrlOverrideForTest
            ?: ProviderCloudSupport.getDynamicUrl("pingoraSearch", PINGORA_SEARCH_URL, activeClient())

    data class HdHubPostHit(
        val title: String,
        val url: String,
        val imdbId: String
    )

    data class HdHubQualityLink(
        val url: String,
        val label: String,
        val qualityBadge: String,
        val isEpisodePack: Boolean = false
    )

    suspend fun extractStreams(
        imdbId: String?,
        title: String,
        year: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        downloadMode: Boolean = false,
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
        val lock = Any()
        val maxPostLinks = if (downloadMode) 12 else 8
        val maxCollected = if (downloadMode) 28 else 14

        for ((hitIdx, hit) in hits.take(3).withIndex()) {
            val postHtml = fetchHtml(hit.url, referer = "$baseUrl/", withHdbCookie = true) ?: continue
            val isEpisodeFlow = isTv && episode > 0
            val rawLinks = if (isEpisodeFlow) {
                extractTvReleaseLinks(postHtml, hit.url, episode, season, downloadMode = downloadMode)
            } else {
                extractMovieReleaseLinks(postHtml, hit.url)
            }
            val selectedLinks = selectDiversifiedQualityLinks(rawLinks, maxTotal = maxPostLinks)
            if (selectedLinks.isNotEmpty()) {
                supervisorScope {
                    selectedLinks.map { linkItem ->
                        async {
                            val resolved = resolveLinkToStreams(
                                rawLink = linkItem.url,
                                postTitle = hit.title,
                                qualityBadge = linkItem.qualityBadge,
                                postUrl = hit.url,
                                isTv = if (isEpisodeFlow) linkItem.isEpisodePack else false,
                                episode = if (isEpisodeFlow) episode else 0,
                                season = season,
                                downloadMode = downloadMode
                            )
                            for (stream in resolved) {
                                val added = synchronized(lock) {
                                    if (collected.size < maxCollected && seenUrls.add(stream.url)) {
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
            }
            val has4kCollected = synchronized(lock) { collected.any { ProviderCloudSupport.qualityRank(it.qualityBadge) >= 4 } }
            val nextHitMightHave4k = hits.drop(hitIdx + 1).any {
                it.title.contains("4k", ignoreCase = true) || it.title.contains("2160", ignoreCase = true)
            }
            if (synchronized(lock) { collected.isNotEmpty() } && (has4kCollected || !nextHitMightHave4k)) break
        }

        Log.i(TAG, "HDHub4u extracted ${collected.size} streams for '$title' (downloadMode=$downloadMode)")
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
            val postHost = runCatching { java.net.URI(postUrl).host.orEmpty().lowercase() }.getOrDefault("")
            val hrefHost = runCatching { java.net.URI(href).host.orEmpty().lowercase() }.getOrDefault("")
            val isSameHostArticleLink = postHost.isNotBlank() && hrefHost == postHost &&
                !lowerHref.contains("?id=") &&
                !lowerHref.contains("/file/") &&
                !lowerHref.contains("/drive/")
            val looksLikeQualityOrLocker =
                Regex("""\b(480p|720p|1080p|2160p|4k)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerText) ||
                    lowerHref.contains("hubcloud") ||
                    lowerHref.contains("hubdrive") ||
                    lowerHref.contains("hubcdn") ||
                    lowerHref.contains("greenmotors") ||
                    lowerHref.contains("gadgetsweb") ||
                    lowerHref.contains("hblinks") ||
                    lowerHref.contains("4khdhub") ||
                    lowerHref.contains("?id=")

            if (looksLikeQualityOrLocker &&
                !isSameHostArticleLink &&
                !lowerHref.contains("hubstream.art") &&
                !lowerHref.contains("imdb.com") &&
                !lowerHref.contains("t.me/") &&
                !lowerHref.contains("whatsapp.com") &&
                seen.add(href)
            ) {
                var badge = ProviderCloudSupport.normalizeQualityBadge("$text $href")
                if (badge == "HD" && lowerHref.contains("4khdhub")) badge = "4K"
                results.add(HdHubQualityLink(url = href, label = text.ifBlank { badge }, qualityBadge = badge))
            }
        }

        return results.sortedByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
    }

    /**
     * Picks up to [maxTotal] links spanning quality tiers (`4K` -> `1080p` -> `720p` -> `480p`)
     * so multiple `1080p` mirrors never crowd out `4K` or `720p`/`480p` alternatives.
     */
    internal fun selectDiversifiedQualityLinks(
        links: List<HdHubQualityLink>,
        maxTotal: Int = 6
    ): List<HdHubQualityLink> {
        if (links.size <= maxTotal) return links
        val ordered = links.sortedByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
        val picked = mutableListOf<HdHubQualityLink>()
        val perBadgeLimit = mapOf("4K" to 2, "1080p" to 2, "720p" to 1, "480p" to 1, "HD" to 1)
        val counts = mutableMapOf<String, Int>()
        for (item in ordered) {
            val count = counts[item.qualityBadge] ?: 0
            val limit = perBadgeLimit[item.qualityBadge] ?: 1
            if (count < limit) {
                picked.add(item)
                counts[item.qualityBadge] = count + 1
                if (picked.size >= maxTotal) return picked
            }
        }
        for (item in ordered) {
            if (item !in picked) {
                picked.add(item)
                if (picked.size >= maxTotal) break
            }
        }
        return picked
    }

    internal fun extractTvReleaseLinks(
        html: String,
        postUrl: String,
        targetEpisode: Int,
        targetSeason: Int,
        downloadMode: Boolean = false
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
        val epNumberAnywhereRegex = Regex("""\b(?:episodes?\s*[:.-]?\s*|ep\.?\s*[:.-]?\s*)0*(\d+)\b""", RegexOption.IGNORE_CASE)
        container.select("h2,h3,h4,h5,h6,p,strong,a[href]").forEach { el ->
            val tagName = el.tagName().lowercase()
            if (tagName != "a") {
                val own = el.clone()
                own.select("h1,h2,h3,h4,h5,h6,p,strong").remove()
                val txt = own.text().replace(Regex("""\s+"""), " ").trim()
                val num = (epNumberRegex.find(txt) ?: epNumberAnywhereRegex.find(txt))?.groupValues?.getOrNull(1)?.toIntOrNull()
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
                val numInAnchor = (epNumberRegex.find(anchorText) ?: epNumberAnywhereRegex.find(anchorText))
                    ?.groupValues?.getOrNull(1)?.toIntOrNull()
                val effectiveEp = numInAnchor ?: currentEpisode
                if (effectiveEp == targetEpisode) {
                    val href = ProviderCloudSupport.resolveAbsoluteUrl(el.attr("href"), postUrl) ?: return@forEach
                    val lowerHref = href.lowercase()
                    if (lowerHref.contains("hubstream.art")) return@forEach
                    val isCandidate = numInAnchor != null ||
                        href.contains("hubdrive", true) ||
                        href.contains("hubcloud", true) ||
                        href.contains("hblinks", true) ||
                        href.contains("hubcdn", true) ||
                        href.contains("gadgetsweb", true) ||
                        href.contains("greenmotors", true) ||
                        href.contains("hdstream4u", true) ||
                        href.contains("4khdhub", true) ||
                        href.contains("?id=") ||
                        anchorText.contains("drive", true)
                    if (isCandidate && seen.add(href)) {
                        val badge = ProviderCloudSupport.normalizeQualityBadge(anchorText).let {
                            if (it != "HD") it else activeQuality.ifBlank { "HD" }
                        }
                        epSpecific.add(HdHubQualityLink(href, anchorText.ifBlank { "Ep $targetEpisode" }, badge))
                    }
                }
            }
        }

        // Preserve 4K/2160p season packs & 4khdhub companion links (and all quality packs in downloadMode)
        val allMovieStyleLinks = extractMovieReleaseLinks(html, postUrl)
        val highResPackAndCompanionLinks = allMovieStyleLinks
            .filter { item ->
                val is4khdhub = item.url.contains("4khdhub", ignoreCase = true)
                val is4kTier = ProviderCloudSupport.qualityRank(item.qualityBadge) >= 4
                val isPackQualityTier = downloadMode &&
                    Regex("""\b(480p|720p|1080p|2160p|4k)\b""", RegexOption.IGNORE_CASE).containsMatchIn(item.label)
                (is4khdhub || is4kTier || isPackQualityTier) && seen.add(item.url)
            }
            .map { item ->
                val is4khdhub = item.url.contains("4khdhub", ignoreCase = true)
                item.copy(
                    qualityBadge = if (is4khdhub && item.qualityBadge == "HD") "4K" else item.qualityBadge,
                    isEpisodePack = !is4khdhub
                )
            }

        if (epSpecific.isNotEmpty() || highResPackAndCompanionLinks.isNotEmpty()) {
            val merged = (highResPackAndCompanionLinks + epSpecific)
                .distinctBy { it.url }
                .sortedByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
            val maxTvLinks = if (downloadMode) 12 else 8
            return if (highResPackAndCompanionLinks.isNotEmpty() && epSpecific.isNotEmpty()) {
                selectDiversifiedQualityLinks(merged, maxTotal = maxTvLinks)
            } else {
                merged
            }
        }

        // Fall back to season-pack links (extractFromHubcloud unpacks Episode N inside HubCloud packs)
        return extractMovieReleaseLinks(html, postUrl).map { it.copy(isEpisodePack = true) }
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
        episode: Int,
        season: Int = 1,
        downloadMode: Boolean = false
    ): List<StreamItem> {
        var currentUrl = rawLink.trim()
        val streams = mutableListOf<StreamItem>()

        if (currentUrl.contains("hubstream.art", true)) {
            return emptyList()
        }

        if (currentUrl.contains("hdstream4u.com", true)) {
            return extractHdStream4uHls(currentUrl, postTitle, qualityBadge, postUrl)
        }

        if (currentUrl.contains("4khdhub", true)) {
            return resolve4kHdHubStreams(currentUrl, postTitle, qualityBadge, postUrl, isTv, season, episode)
        }

        val lockerTargets = mutableListOf<HdHubQualityLink>()

        if (!currentUrl.contains("hubcloud", true) &&
            !currentUrl.contains("/drive/", true) &&
            !currentUrl.contains("gdflix", true) &&
            !currentUrl.contains("gofile.io", true)
        ) {
            val useHdbCookie = !currentUrl.contains("hubdrive", true) && !currentUrl.contains("hblinks", true)
            var html = fetchHtml(currentUrl, referer = postUrl, withHdbCookie = useHdbCookie).orEmpty()
            val reurl = Regex("""var\s+reurl\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)
            if (!reurl.isNullOrBlank()) {
                val absReurl = ProviderCloudSupport.resolveAbsoluteUrl(reurl, currentUrl) ?: reurl
                html = fetchHtml(absReurl, referer = currentUrl, withHdbCookie = useHdbCookie) ?: html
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
                doc.select("a[href*='r2.dev'], a[href*='r2.cloudflarestorage.com']").forEach { el ->
                    val directR2 = el.attr("href").trim()
                    if (directR2.startsWith("http")) {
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
                }

                lockerTargets.addAll(
                    extractOrderedLockerTargets(
                        doc = doc,
                        pageUrl = currentUrl,
                        fallbackBadge = qualityBadge
                    )
                )
            }
        }

        val orderedCandidates = if (lockerTargets.isNotEmpty()) {
            lockerTargets
        } else {
            listOf(HdHubQualityLink(url = currentUrl, label = qualityBadge, qualityBadge = qualityBadge))
        }

        // If an hblinks pack explicitly labels individual episodes (Episode 1..N), narrow to targetEpisode before slicing
        val episodeFiltered = if (episode > 0) {
            val epRegex = Regex("""\b(?:episodes?\s*[:.-]?\s*|ep\.?\s*)0*(\d+)\b""", RegexOption.IGNORE_CASE)
            val labeled = orderedCandidates.filter { epRegex.containsMatchIn(it.label) }
            if (labeled.isNotEmpty()) {
                orderedCandidates.filter { epRegex.find(it.label)?.groupValues?.getOrNull(1)?.toIntOrNull() == episode }
            } else {
                orderedCandidates
            }
        } else {
            orderedCandidates
        }

        val candidates = selectDiversifiedQualityLinks(episodeFiltered, maxTotal = if (downloadMode) 10 else 6)

        // Unwrap HubDrive/Search-Recover intermediate pages -> HubCloud, then resolve diversified targets
        for (target in candidates) {
            var lockerUrl = target.url
            val effectiveBadge = target.qualityBadge.takeIf { it != "HD" } ?: qualityBadge

            if (lockerUrl.contains("search-recover.php", true)) {
                resolveHubCloudSearchRecover(lockerUrl, episode)?.let { lockerUrl = it }
            }

            if (lockerUrl.contains("hubdrive", true)) {
                val hdHtml = fetchHtml(lockerUrl, referer = postUrl, withHdbCookie = false).orEmpty()
                val hdDoc = Jsoup.parse(hdHtml)
                val unwrapped = hdDoc.selectFirst(".btn.btn-primary.btn-user.btn-success1[href]")?.attr("href")?.trim()
                    ?: hdDoc.selectFirst("a[href*='hubcloud'][href*='/drive/'], a[href*='hubcloud'][href*='/file/']")?.attr("href")?.trim()
                    ?: hdDoc.selectFirst("a[href*='hubcloud']:not([href*='/tg/'])")?.attr("href")?.trim()
                    ?: Regex("""<META\s+HTTP-EQUIV=["']refresh["']\s+content=["']0;\s*url=([^"']+)["']""", RegexOption.IGNORE_CASE)
                        .find(hdHtml)?.groupValues?.getOrNull(1)
                if (!unwrapped.isNullOrBlank()) {
                    ProviderCloudSupport.resolveAbsoluteUrl(unwrapped, lockerUrl)?.let { lockerUrl = it }
                }
            }

            if ((lockerUrl.contains("hubcloud", true) && !lockerUrl.contains("/tg/", true)) ||
                lockerUrl.contains("/drive/", true) ||
                lockerUrl.contains("gdflix", true) ||
                lockerUrl.contains("gofile.io", true)
            ) {
                val releaseDetail = target.label.takeIf { it.isNotBlank() && !it.equals(effectiveBadge, true) }.orEmpty()
                val candidateFullTitle = listOf(postTitle, releaseDetail, effectiveBadge)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                val declaredSize = Regex("""\b\d+(?:\.\d+)?\s*(?:GB|MB)\b""", RegexOption.IGNORE_CASE)
                    .find(target.label)?.value.orEmpty()
                val candidate = VegaMoviesProvider.VegaReleaseCandidate(
                    fullTitle = candidateFullTitle,
                    downloadUrl = lockerUrl,
                    qualityBadge = effectiveBadge,
                    audioInfo = ProviderCloudSupport.inferAudioSummary(postTitle),
                    sizeFormatted = declaredSize
                )
                streams.addAll(
                    ProviderCloudSupport.resolveCandidateCloudStreams(
                        candidate = candidate,
                        isTv = isTv,
                        episode = episode,
                        providerId = PROVIDER_ID,
                        providerName = PROVIDER_NAME,
                        client = activeClient()
                    )
                )
            }
        }

        return streams.distinctBy { it.url }
            .sortedByDescending { ProviderCloudSupport.streamReliabilityScore(it) }
    }

    internal suspend fun resolve4kHdHubStreams(
        fourKUrl: String,
        postTitle: String,
        qualityBadge: String,
        postUrl: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<StreamItem> {
        val html = fetchHtml(fourKUrl, referer = postUrl, withHdbCookie = false) ?: return emptyList()
        if (ProviderCloudSupport.isCloudflareChallenge(html)) return emptyList()
        val doc = Jsoup.parse(html)
        val candidateUrls = mutableListOf<HdHubQualityLink>()
        val seen = mutableSetOf<String>()
        val targetEpRegex = if (episode > 0) {
            Regex("""\b(?:S0?${season.coerceAtLeast(1)}E0?${episode}|Episode[- ]?0?${episode}|Ep[- ]?0?${episode})\b""", RegexOption.IGNORE_CASE)
        } else {
            null
        }
        val anySeasonRegex = Regex("""\bS0?(\d+)\b""", RegexOption.IGNORE_CASE)

        doc.select(".episode-download-item").forEach { item ->
            val fileTitle = item.selectFirst(".episode-file-title")?.text().orEmpty().trim()
            val fileInfo = item.selectFirst(".episode-file-info")?.text().orEmpty().trim()
            val sectionHeader = item.parent()?.previousElementSibling()?.text()
                ?: item.closest("section, .season-block, .accordion-item")?.selectFirst(".episode-title, h3, h4")?.text().orEmpty()
            val context = "$sectionHeader $fileTitle $fileInfo"

            if (isTv && season > 0) {
                val explicitSeason = anySeasonRegex.find(context)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (explicitSeason != null && explicitSeason != season) return@forEach
            }
            if (isTv && episode > 0 && targetEpRegex != null) {
                val matchesTargetEp = targetEpRegex.containsMatchIn(fileTitle) || targetEpRegex.containsMatchIn(fileInfo)
                if (!matchesTargetEp) return@forEach
            }

            val badge = ProviderCloudSupport.normalizeQualityBadge(context).let {
                if (it != "HD") it else qualityBadge
            }
            val links = item.select(".episode-links a[href], a[href]")
                .sortedBy { a ->
                    val txt = a.text().lowercase()
                    when {
                        txt.contains("hubcloud") -> 0
                        txt.contains("hubdrive") -> 1
                        else -> 2
                    }
                }
            for (a in links) {
                val href = ProviderCloudSupport.resolveAbsoluteUrl(a.attr("href"), fourKUrl) ?: continue
                if (href.contains("4khdhub", true) && !href.contains("?id=")) continue
                if (seen.add(href)) {
                    candidateUrls.add(HdHubQualityLink(url = href, label = fileTitle.ifBlank { a.text() }, qualityBadge = badge))
                }
            }
        }

        val resolved = mutableListOf<StreamItem>()
        val selected = selectDiversifiedQualityLinks(candidateUrls, maxTotal = 4)
        for (item in selected) {
            resolved.addAll(
                resolveLinkToStreams(
                    rawLink = item.url,
                    postTitle = "$postTitle ${item.label}".trim(),
                    qualityBadge = item.qualityBadge,
                    postUrl = fourKUrl,
                    isTv = false,
                    episode = episode,
                    season = season
                )
            )
            if (resolved.size >= 6) break
        }
        return resolved.distinctBy { it.url }
            .sortedByDescending { ProviderCloudSupport.streamReliabilityScore(it) }
    }

    internal fun resolveHubCloudSearchRecover(searchUrl: String, targetEpisode: Int): String? {
        return try {
            val uri = java.net.URI(searchUrl)
            val baseOrigin = "${uri.scheme ?: "https"}://${uri.host}${uri.path}"
            val params = uri.rawQuery.orEmpty().split("&").mapNotNull { part ->
                val eq = part.indexOf('=')
                if (eq <= 0) null
                else part.substring(0, eq) to java.net.URLDecoder.decode(part.substring(eq + 1), "UTF-8")
            }.toMap()
            val fromAc = params["from_ac"].orEmpty()
            val rawQ = params["q"].orEmpty()
            val decodedQ = runCatching {
                val padded = rawQ + "=".repeat((4 - rawQ.length % 4) % 4)
                val txt = String(Base64.getDecoder().decode(padded), StandardCharsets.UTF_8).trim()
                if (txt.isNotBlank() && txt.all { it.code in 32..126 }) txt else rawQ
            }.getOrDefault(rawQ)
            if (decodedQ.isBlank()) return null

            val apiUrl = "$baseOrigin?api=search&from_ac=${URLEncoder.encode(fromAc, "UTF-8")}&q=${URLEncoder.encode(decodedQ, "UTF-8")}&page=1"
            val json = fetchHtml(apiUrl, referer = searchUrl, withHdbCookie = false, acceptJson = true) ?: return null
            val root = JsonParser.parseString(json).asJsonObject
            val hits = root.getAsJsonArray("hits") ?: return null
            val epRegex = if (targetEpisode > 0) {
                Regex("""\b(?:S\d+E0?${targetEpisode}|Episode\s*0?${targetEpisode}|Ep\s*0?${targetEpisode})\b""", RegexOption.IGNORE_CASE)
            } else null

            for (elem in hits) {
                val obj = elem.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val fileName = obj.get("file_name")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (ProviderCloudSupport.isNonPlayableArchiveOrWrapperUrl(fileName)) continue
                val hitUrl = obj.get("url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
                if (hitUrl.isBlank()) continue
                if (epRegex == null || epRegex.containsMatchIn(fileName)) {
                    return hitUrl
                }
            }
            hits.firstOrNull()?.asJsonObject?.get("url")?.asString?.takeIf { it.startsWith("http") }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Extracts ordered cloud locker URLs from an `hblinks.lol` / `hubdrive` page,
     * strictly prioritizing `hubcloud` drive links over `hubdrive/file/` links
     * and ignoring bare domain homepage header links.
     */
    internal fun extractOrderedLockerTargets(
        doc: org.jsoup.nodes.Document,
        pageUrl: String,
        fallbackBadge: String
    ): List<HdHubQualityLink> {
        val rawOrdered = mutableListOf<HdHubQualityLink>()
        val seen = mutableSetOf<String>()

        fun inferAnchorBadge(el: org.jsoup.nodes.Element, href: String): String {
            val ownBadge = ProviderCloudSupport.normalizeQualityBadge("${el.text()} $href")
            if (ownBadge != "HD") return ownBadge
            val parentBadge = ProviderCloudSupport.normalizeQualityBadge(el.parent()?.text().orEmpty())
            if (parentBadge != "HD") return parentBadge
            val prevContext = listOfNotNull(
                el.previousElementSibling()?.text(),
                el.parent()?.previousElementSibling()?.text()
            ).joinToString(" ")
            val prevBadge = ProviderCloudSupport.normalizeQualityBadge(prevContext)
            return if (prevBadge != "HD") prevBadge else fallbackBadge
        }

        fun buildAnchorLabel(el: org.jsoup.nodes.Element): String {
            val direct = el.text().trim()
            if (Regex("""\b(?:episodes?|ep\.?)\s*0*\d+""", RegexOption.IGNORE_CASE).containsMatchIn(direct)) {
                return direct
            }
            val parentText = el.parent()?.text().orEmpty().trim()
            return if (Regex("""\b(?:episodes?|ep\.?)\s*0*\d+""", RegexOption.IGNORE_CASE).containsMatchIn(parentText)) {
                parentText
            } else {
                direct
            }
        }

        fun collectBySelector(selector: String, requirePathMatch: ((String) -> Boolean)? = null) {
            doc.select(selector).forEach { a ->
                val abs = ProviderCloudSupport.resolveAbsoluteUrl(a.attr("href"), pageUrl) ?: return@forEach
                val lower = abs.lowercase()
                if (lower.contains("/tg/") || lower.contains("/drive/admin") || lower.contains("hubdrive.live/login")) {
                    return@forEach
                }
                if (requirePathMatch != null && !requirePathMatch(lower)) return@forEach
                if (seen.add(abs)) {
                    val badge = inferAnchorBadge(a, abs)
                    rawOrdered.add(HdHubQualityLink(url = abs, label = buildAnchorLabel(a), qualityBadge = badge))
                }
            }
        }

        // Priority 1: HubCloud drive/file links (explicit .btn-success1 or drive/file path)
        collectBySelector("a.btn-success1[href*='hubcloud'], a[href*='hubcloud'][href*='/drive/'], a[href*='hubcloud'][href*='/file/']")
        // Priority 2: Other HubCloud locker anchors (with non-root path)
        collectBySelector("a[href*='hubcloud'][href]") { lower ->
            runCatching { java.net.URI(lower).path.orEmpty().trim('/').isNotEmpty() }.getOrDefault(false)
        }
        // Priority 3: HubDrive /file/, GDFlix, and Gofile links that cover uncovered quality tiers (e.g. 4K) or episodes
        val coveredQualities = rawOrdered.mapTo(mutableSetOf()) { it.qualityBadge }
        val hasAnyOrdered = rawOrdered.isNotEmpty()
        val fallbackTargets = mutableListOf<HdHubQualityLink>()
        doc.select("a[href*='hubdrive'][href*='/file/'], a[href*='gdflix'][href*='/file/'], a[href*='gofile.io/d/']").forEach { a ->
            val abs = ProviderCloudSupport.resolveAbsoluteUrl(a.attr("href"), pageUrl) ?: return@forEach
            val lower = abs.lowercase()
            if (lower.contains("/tg/") || lower.contains("/drive/admin") || lower.contains("hubdrive.live/login")) {
                return@forEach
            }
            if (seen.add(abs)) {
                val badge = inferAnchorBadge(a, abs)
                val label = buildAnchorLabel(a)
                val isEpisodeSpecific = Regex("""\b(?:episodes?\s*[:.-]?\s*|ep\.?\s*)0*\d+\b""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(label)
                if (!hasAnyOrdered || badge !in coveredQualities || isEpisodeSpecific) {
                    fallbackTargets.add(HdHubQualityLink(url = abs, label = label, qualityBadge = badge))
                }
            }
        }
        rawOrdered.addAll(fallbackTargets)

        return rawOrdered.sortedWith(
            compareByDescending<HdHubQualityLink> { ProviderCloudSupport.qualityRank(it.qualityBadge) }
                .thenBy { if (it.url.contains("hubcloud", ignoreCase = true)) 0 else 1 }
        )
    }

    internal fun extractHdStream4uHls(
        playerUrl: String,
        postTitle: String,
        qualityBadge: String,
        referer: String
    ): List<StreamItem> {
        val html = fetchHtml(playerUrl, referer = referer, withHdbCookie = false) ?: return emptyList()
        val unpacked = unpackDeanEdwards(html) ?: html
        val hlsUrl = Regex("""["'](https?://[^"']+\.m3u8[^"']*)["']""", RegexOption.IGNORE_CASE)
            .find(unpacked)?.groupValues?.getOrNull(1)
            ?.replace("\\/", "/")
            ?: return emptyList()
        return listOf(
            ProviderCloudSupport.buildDirectStream(
                url = hlsUrl,
                serverName = "HDStream4u HLS",
                title = postTitle,
                qualityBadge = qualityBadge,
                providerId = PROVIDER_ID,
                providerName = PROVIDER_NAME,
                headers = mapOf(
                    "Referer" to (ProviderCloudSupport.resolveAbsoluteUrl("/", playerUrl) ?: playerUrl),
                    "User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT
                ),
                mimeTypeOverride = androidx.media3.common.MimeTypes.APPLICATION_M3U8
            )
        )
    }

    private fun unpackDeanEdwards(html: String): String? {
        val match = Regex(
            """eval\(function\(p,a,c,k,e,d\)\{.*?\}\('(.*?)',(\d+),(\d+),'(.*?)'\.split\('\|'\)""",
            RegexOption.DOT_MATCHES_ALL
        ).find(html) ?: return null
        val payload = match.groupValues[1]
        val radix = match.groupValues[2].toIntOrNull() ?: return null
        val count = match.groupValues[3].toIntOrNull() ?: return null
        val symtab = match.groupValues[4].split('|')
        if (radix < 2 || count <= 0 || symtab.isEmpty()) return null

        return Regex("""\b[0-9a-zA-Z]+\b""").replace(payload) { m ->
            val word = m.value
            val idx = runCatching { Integer.parseInt(word, radix) }.getOrNull()
            if (idx != null && idx in symtab.indices && symtab[idx].isNotEmpty()) {
                symtab[idx]
            } else {
                word
            }
        }
    }

    private fun fetchHtml(
        url: String,
        referer: String,
        withHdbCookie: Boolean,
        acceptJson: Boolean = false
    ): String? {
        val accept = if (acceptJson) {
            "application/json, text/plain, */*"
        } else {
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        }
        return ProviderCloudSupport.fetchHtmlWithWafFallback(
            url = url,
            referer = referer,
            client = activeClient(),
            extraCookie = if (withHdbCookie) HDB_COOKIE else null,
            acceptHeader = accept,
            allowWafPrompt = (httpClientOverrideForTest == null && !acceptJson)
        )
    }
}
