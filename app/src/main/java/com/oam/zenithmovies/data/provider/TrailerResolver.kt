package com.oam.zenithmovies.data.provider

import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.provider.vega.VegaProviderRepository
import com.oam.zenithmovies.streaming.model.StreamItem
import java.util.Locale

data class TrailerResolutionResult(
    val watchUrl: String,
    val streams: List<StreamItem>
)

/**
 * Resolves official movie & TV trailers strictly via YouTube search + InnerTube stream extraction.
 *
 * When [seasonNumber] is provided for a TV series, queries and candidate scoring strictly target
 * that selected season and reject trailers belonging to other seasons (such as the latest season).
 */
object TrailerResolver {

    private const val MIN_TRAILER_SECONDS = 45
    private const val MAX_IDEAL_TRAILER_SECONDS = 360
    private const val MAX_ACCEPTABLE_TRAILER_SECONDS = 540

    private val SEASON_WORD_REGEX = Regex(
        """\b(?:season|series|part|vol(?:ume)?)\s*0*(\d{1,2})\b""",
        RegexOption.IGNORE_CASE
    )
    private val SEASON_SHORT_REGEX = Regex(
        """\bs0*(\d{1,2})(?:\b|e\d+)""",
        RegexOption.IGNORE_CASE
    )

    private val JUNK_TERMS = listOf(
        "reaction",
        "review",
        "breakdown",
        "explained",
        "ending explained",
        "recap",
        "fan made",
        "fanmade",
        "fan-made",
        "concept trailer",
        "fake trailer",
        "parody",
        "spoof",
        "full movie",
        "full episode",
        "soundtrack",
        "interview",
        "#shorts",
        "shorts",
        "whatsapp status",
        "tv spot",
        "motion poster",
        "first glimpse",
        "dialogue promo"
    )

    private val SHORT_CLIP_TERMS = listOf(
        "promo",
        "glimpse",
        "clip",
        "scene",
        "spot",
        "sneak peek",
        "status",
        "reel"
    )

    private val OFFICIAL_CHANNEL_HINTS = listOf(
        "pictures",
        "studios",
        "films",
        "entertainment",
        "netflix",
        "prime video",
        "amazon",
        "disney",
        "marvel",
        "warner",
        "universal",
        "sony",
        "paramount",
        "lionsgate",
        "a24",
        "t series",
        "t-series",
        "yrf",
        "dharma",
        "red chillies",
        "hbo",
        "apple tv",
        "hulu",
        "peacock",
        "max",
        "official"
    )

    private val STOP_WORDS = setOf(
        "the", "a", "an", "and", "or", "of", "in", "on", "to", "for", "with", "at", "by"
    )

    internal fun buildSearchQueries(
        title: String,
        releaseYear: String?,
        isTv: Boolean,
        seasonNumber: Int? = null
    ): List<String> {
        val clean = title.trim()
        val yearPart = releaseYear?.trim()?.takeIf { it.length == 4 }?.let { " $it" }.orEmpty()
        if (isTv && seasonNumber != null && seasonNumber > 0) {
            return buildList {
                add("$clean Season $seasonNumber$yearPart official trailer".trim())
                add("$clean Season $seasonNumber official trailer".trim())
                add("$clean Season $seasonNumber trailer".trim())
                add("$clean S$seasonNumber trailer".trim())
                if (seasonNumber == 1) {
                    add("$clean$yearPart official trailer".trim())
                    add("$clean official trailer".trim())
                }
            }.distinct()
        }
        val typeHint = if (isTv) " series" else ""
        return linkedSetOf(
            "$clean$yearPart$typeHint official trailer".trim(),
            "$clean official trailer".trim(),
            "$clean trailer".trim()
        ).filter { it.isNotBlank() }
    }

    internal fun buildSearchQuery(
        title: String,
        releaseYear: String?,
        isTv: Boolean,
        seasonNumber: Int? = null
    ): String = buildSearchQueries(title, releaseYear, isTv, seasonNumber).firstOrNull().orEmpty()

    internal fun extractMentionedSeasons(title: String): Set<Int> {
        val found = LinkedHashSet<Int>()
        SEASON_WORD_REGEX.findAll(title).forEach { m ->
            m.groupValues[1].toIntOrNull()?.takeIf { it in 1..50 }?.let(found::add)
        }
        SEASON_SHORT_REGEX.findAll(title).forEach { m ->
            m.groupValues[1].toIntOrNull()?.takeIf { it in 1..50 }?.let(found::add)
        }
        return found
    }

    internal fun parseDurationSeconds(durationText: String?): Int? {
        val raw = durationText?.trim().orEmpty()
        if (raw.isEmpty()) return null
        if (raw.equals("SHORTS", ignoreCase = true) || raw.contains("short", ignoreCase = true)) {
            return 15
        }
        val parts = raw.split(":").map { it.trim().toIntOrNull() }
        if (parts.any { it == null }) return null
        return when (parts.size) {
            2 -> parts[0]!! * 60 + parts[1]!!
            3 -> parts[0]!! * 3600 + parts[1]!! * 60 + parts[2]!!
            else -> null
        }
    }

    fun rankYouTubeSearchCandidates(
        posts: List<VegaPost>,
        title: String,
        releaseYear: String?,
        isTv: Boolean,
        seasonNumber: Int? = null,
        allowShortFallback: Boolean = false
    ): List<String> {
        val normTitle = normalizeText(title)
        val titleTokens = normTitle.split(' ')
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .distinct()
        val cleanYear = releaseYear?.trim()?.takeIf { it.length == 4 }
        val targetSeason = if (isTv && seasonNumber != null && seasonNumber > 0) seasonNumber else null

        data class ScoredCandidate(
            val link: String,
            val score: Int,
            val durationSecs: Int?,
            val isWrongSeason: Boolean
        )

        val scored = posts
            .asSequence()
            .filter {
                val link = it.link.trim()
                !link.contains("/shorts/", ignoreCase = true) &&
                    (link.contains("youtube.com/watch", ignoreCase = true) || link.contains("youtu.be/", ignoreCase = true))
            }
            .distinctBy { it.link }
            .map { post ->
                val normCandidate = normalizeText(post.title)
                val rawLower = post.title.lowercase(Locale.US)
                val durationSecs = parseDurationSeconds(post.durationText)
                val tagLower = post.tag.orEmpty().lowercase(Locale.US)
                var score = 0

                if (normTitle.isNotBlank() && normCandidate.contains(normTitle)) {
                    score += 50
                } else if (titleTokens.isNotEmpty()) {
                    val hits = titleTokens.count { token -> normCandidate.contains(token) }
                    score += hits * 14
                    if (hits == 0) score -= 45
                }

                when {
                    normCandidate.contains("official trailer") -> score += 55
                    normCandidate.contains("theatrical trailer") || normCandidate.contains("main trailer") -> score += 45
                    normCandidate.contains("trailer") -> score += 28
                    normCandidate.contains("official teaser") -> score += 16
                    normCandidate.contains("teaser") -> score += 8
                    else -> score -= 25
                }

                if (cleanYear != null && normCandidate.contains(cleanYear)) {
                    score += 18
                }
                if (isTv && (normCandidate.contains("season") || normCandidate.contains("series"))) {
                    score += 8
                }
                if (OFFICIAL_CHANNEL_HINTS.any { hint -> tagLower.contains(hint) || normCandidate.contains(hint) }) {
                    score += 16
                }

                var isWrongSeason = false
                if (targetSeason != null) {
                    val mentioned = extractMentionedSeasons(post.title)
                    when {
                        targetSeason in mentioned -> score += 85
                        mentioned.isNotEmpty() -> {
                            isWrongSeason = true
                            score -= 220
                        }
                        targetSeason > 1 -> score -= 25
                    }
                }

                // Duration scoring: strictly prefer real trailers (45s - 6m), strongly demote Shorts (<45s) & long uploads (>9m)
                if (durationSecs != null) {
                    when {
                        durationSecs < MIN_TRAILER_SECONDS -> score -= 140
                        durationSecs <= MAX_IDEAL_TRAILER_SECONDS -> score += 45
                        durationSecs <= MAX_ACCEPTABLE_TRAILER_SECONDS -> score += 10
                        else -> score -= 110
                    }
                }

                if (JUNK_TERMS.any { junk -> rawLower.contains(junk) || normCandidate.contains(junk) }) {
                    score -= 130
                }
                if (SHORT_CLIP_TERMS.any { clip -> normCandidate.contains(clip) } &&
                    !normCandidate.contains("official trailer")
                ) {
                    score -= 45
                }

                ScoredCandidate(post.link, score, durationSecs, isWrongSeason)
            }
            .toList()

        val seasonSafe = if (targetSeason != null) {
            scored.filterNot { it.isWrongSeason }
        } else {
            scored
        }
        val seasonPool = if (seasonSafe.isNotEmpty()) seasonSafe else scored

        val nonShorts = seasonPool.filter { it.durationSecs == null || it.durationSecs >= MIN_TRAILER_SECONDS }
        val pool = if (nonShorts.any { it.score > 0 } || !allowShortFallback) nonShorts else seasonPool

        return pool
            .sortedByDescending { it.score }
            .map { it.link }
            .toList()
    }

    suspend fun resolveTrailerStreams(
        title: String,
        releaseYear: String?,
        isTv: Boolean,
        seasonNumber: Int? = null,
        searchPostsFn: suspend (query: String) -> List<VegaPost> = { q ->
            VegaProviderRepository.searchPosts(providerId = "youtube", query = q, page = 1)
        },
        getStreamsFn: suspend (url: String, fallbackTitle: String) -> List<StreamItem> = { url, fb ->
            VegaProviderRepository.getStreams(
                providerId = "youtube",
                link = url,
                type = if (isTv) "series" else "movie",
                fallbackTitle = fb
            )
        }
    ): TrailerResolutionResult? {
        val seasonSuffix = if (isTv && seasonNumber != null && seasonNumber > 0) "Season $seasonNumber " else ""
        val displayTitle = "${title.trim()} • ${seasonSuffix}Official Trailer".trim()
        val tried = LinkedHashSet<String>()

        suspend fun tryUrls(candidates: List<String>): TrailerResolutionResult? {
            for (url in candidates) {
                val cleanUrl = url.trim()
                if (cleanUrl.isBlank() || !tried.add(cleanUrl)) continue
                val raw = runCatching { getStreamsFn(cleanUrl, displayTitle) }.getOrDefault(emptyList())
                val playable = raw.filter {
                    it.url.startsWith("http://", ignoreCase = true) ||
                        it.url.startsWith("https://", ignoreCase = true)
                }
                if (playable.isNotEmpty()) {
                    return TrailerResolutionResult(watchUrl = cleanUrl, streams = playable)
                }
            }
            return null
        }

        val queries = buildSearchQueries(
            title = title,
            releaseYear = releaseYear,
            isTv = isTv,
            seasonNumber = seasonNumber
        )

        val cachedResults = mutableListOf<List<VegaPost>>()
        for (query in queries) {
            val results = runCatching { searchPostsFn(query) }.getOrDefault(emptyList())
            if (results.isEmpty()) continue
            cachedResults.add(results)
            val ranked = rankYouTubeSearchCandidates(
                posts = results,
                title = title,
                releaseYear = releaseYear,
                isTv = isTv,
                seasonNumber = seasonNumber,
                allowShortFallback = false
            )
            tryUrls(ranked.take(4))?.let { return it }
        }

        for (results in cachedResults) {
            val fallbackRanked = rankYouTubeSearchCandidates(
                posts = results,
                title = title,
                releaseYear = releaseYear,
                isTv = isTv,
                seasonNumber = seasonNumber,
                allowShortFallback = true
            )
            tryUrls(fallbackRanked.take(2))?.let { return it }
        }

        return null
    }

    private fun normalizeText(input: String): String {
        return input
            .lowercase(Locale.US)
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
