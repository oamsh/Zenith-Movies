package com.oam.zenithmovies.ai

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.data.api.MovieDetailsDto
import com.oam.zenithmovies.data.api.TvDetailsDto
import com.oam.zenithmovies.data.api.toHomeMediaItem
import com.oam.zenithmovies.data.repository.MovieRepository
import com.oam.zenithmovies.data.repository.WatchProgressItem
import com.oam.zenithmovies.data.repository.WatchProgressRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

enum class MoodVibe(
    val id: String,
    val label: String,
    val badgeTitle: String,
    val preferredGenres: Set<Int>
) {
    AUTO(
        id = "auto",
        label = "For You",
        badgeTitle = "Personalized AI",
        preferredGenres = emptySet()
    ),
    CHILL(
        id = "chill",
        label = "Chill & Laughs",
        badgeTitle = "Feel-Good Vibe",
        preferredGenres = setOf(35, 16, 10751, 10749, 10402)
    ),
    ADRENALINE(
        id = "adrenaline",
        label = "Adrenaline",
        badgeTitle = "High-Octane",
        preferredGenres = setOf(28, 12, 10752)
    ),
    MIND_BENDING(
        id = "mind_bending",
        label = "Mind-Bending",
        badgeTitle = "Sci-Fi & Mystery",
        preferredGenres = setOf(878, 9648, 14, 53)
    ),
    HEARTFELT(
        id = "heartfelt",
        label = "Heartfelt",
        badgeTitle = "Stories & Drama",
        preferredGenres = setOf(18, 10749, 36, 99)
    ),
    DARK_THRILLS(
        id = "dark_thrills",
        label = "Dark Thrills",
        badgeTitle = "Crime & Suspense",
        preferredGenres = setOf(27, 80, 53, 9648)
    );

    companion object {
        fun fromId(id: String?): MoodVibe =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: AUTO
    }
}

enum class TimeMoodWindow(
    val badgeText: String,
    val priorGenres: Map<Int, Double>
) {
    MORNING(
        badgeText = "Morning Focus",
        priorGenres = mapOf(99 to 0.35, 35 to 0.25, 16 to 0.20, 18 to 0.15)
    ),
    AFTERNOON(
        badgeText = "Afternoon Mix",
        priorGenres = mapOf(12 to 0.30, 28 to 0.25, 16 to 0.25, 10751 to 0.20)
    ),
    EVENING(
        badgeText = "Evening Prime",
        priorGenres = mapOf(28 to 0.25, 878 to 0.25, 35 to 0.20, 18 to 0.20, 53 to 0.18)
    ),
    LATE_NIGHT(
        badgeText = "Late-Night Vibe",
        priorGenres = mapOf(9648 to 0.38, 53 to 0.34, 878 to 0.28, 27 to 0.26, 80 to 0.24)
    ),
    WEEKEND(
        badgeText = "Weekend Marathon",
        priorGenres = mapOf(12 to 0.32, 28 to 0.30, 878 to 0.28, 14 to 0.24, 35 to 0.20)
    )
}

data class UserAffinitySignal(
    val uniqueKey: String,
    val tmdbId: Int,
    val title: String,
    val isTv: Boolean,
    val genreIds: List<Int>? = emptyList(),
    val overviewKeywords: List<String>? = emptyList(),
    val releaseYear: Int? = null,
    val weight: Double = 1.0,
    val timestampMs: Long = System.currentTimeMillis(),
    val originalLanguage: String? = null,
    val originCountries: List<String>? = emptyList(),
    val castIds: List<Int>? = emptyList(),
    val creatorOrDirectorIds: List<Int>? = emptyList(),
    val companyIds: List<Int>? = emptyList(),
    val seededCandidates: List<HomeMediaItem>? = emptyList(),
    val isWatchAnchored: Boolean? = false,
    val hasDetailedEnrichment: Boolean? = false,
    val enrichmentVersion: Int? = 1
)

data class RecommendedTitle(
    val item: HomeMediaItem,
    val score: Double,
    val reason: String
)

data class BecauseYouWatchedSection(
    val anchorUniqueKey: String,
    val anchorTitle: String,
    val anchorIsTv: Boolean,
    val anchorTmdbId: Int,
    val items: List<RecommendedTitle>
)

/**
 * Industry-standard 2-stage on-device recommender:
 * - Stage 1 (Candidate Retrieval): merges Home feeds with TMDB collaborative recommendations/similar
 *   seeded from the user's watched Movies & TV Shows.
 * - Stage 2 (7-Factor Ensemble Scoring): Collaborative Graph Proximity + TF-IDF Genre Cosine +
 *   Language Affinity + Format Loyalty (TV vs Movie) + Semantic Keyword/Talent Similarity +
 *   Bayesian Quality + Mood/Time-of-Day Context.
 * - Stage 3 (MMR Re-Ranking): balances peak relevance with cross-genre diversity & explainable tags.
 */
object OnDeviceRecommendationScorer {

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "into", "when", "where",
        "who", "what", "which", "their", "they", "them", "been", "have", "has", "had",
        "will", "would", "could", "should", "about", "after", "before", "while", "over",
        "under", "only", "must", "more", "some", "than", "then", "also", "just", "life",
        "world", "young", "story", "find", "finds", "make", "makes", "take", "takes"
    )

    private val GENRE_NAMES = mapOf(
        28 to "Action",
        12 to "Adventure",
        16 to "Animation",
        35 to "Comedy",
        80 to "Crime",
        99 to "Documentary",
        18 to "Drama",
        10751 to "Family",
        14 to "Fantasy",
        36 to "History",
        27 to "Horror",
        10402 to "Music",
        9648 to "Mystery",
        10749 to "Romance",
        878 to "Sci-Fi",
        53 to "Thriller",
        10752 to "War",
        37 to "Western"
    )

    private val LANGUAGE_NAMES = mapOf(
        "hi" to "Hindi",
        "en" to "English",
        "ko" to "Korean",
        "ja" to "Japanese",
        "ta" to "Tamil",
        "te" to "Telugu",
        "ml" to "Malayalam",
        "es" to "Spanish",
        "fr" to "French"
    )

    fun canonicalGenreIds(rawIds: Iterable<Int>): Set<Int> {
        val out = LinkedHashSet<Int>()
        for (id in rawIds) {
            when (id) {
                10759 -> {
                    out.add(28)
                    out.add(12)
                }
                10765 -> {
                    out.add(878)
                    out.add(14)
                }
                10768 -> out.add(10752)
                else -> out.add(id)
            }
        }
        return out
    }

    fun resolveTimeMoodWindow(hourOfDay: Int, isWeekend: Boolean): TimeMoodWindow {
        if (isWeekend && hourOfDay in 10..21) return TimeMoodWindow.WEEKEND
        return when (hourOfDay) {
            in 5..11 -> TimeMoodWindow.MORNING
            in 12..16 -> TimeMoodWindow.AFTERNOON
            in 17..22 -> TimeMoodWindow.EVENING
            else -> TimeMoodWindow.LATE_NIGHT
        }
    }

    fun cleanTitleForSearch(rawTitle: String): String {
        return rawTitle
            .replace(Regex("""\s*\(S\d+:E\d+\).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*-\s*S\d+E\d+.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*(Season|Part|Vol\.?)\s+\d+.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\(\d{4}\)\s*$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun extractKeywords(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        return text.lowercase(Locale.US)
            .split(Regex("[^a-z0-9]+"))
            .asSequence()
            .filter { it.length >= 4 && it !in STOP_WORDS }
            .distinct()
            .take(12)
            .toList()
    }

    fun parseReleaseYear(releaseDate: String?): Int? {
        if (releaseDate.isNullOrBlank() || releaseDate.length < 4) return null
        return releaseDate.take(4).toIntOrNull()
    }

    fun buildBecauseYouWatchedSection(
        signals: List<UserAffinitySignal>,
        excludeUniqueKeys: Set<String> = emptySet(),
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = 20
    ): BecauseYouWatchedSection? {
        // Prefer actual watched/played items over casual poster clicks
        val sortedAnchors = signals
            .filter { sig ->
                !sig.seededCandidates.isNullOrEmpty() &&
                    (sig.isWatchAnchored == true || sig.weight >= 0.9)
            }
            .sortedByDescending { sig ->
                val ageDays = ((nowMs - sig.timestampMs).coerceAtLeast(0L) / 86_400_000.0)
                // Recency dominates "Because you watched <Title>" (6h time constant + 3% weight tie-breaker)
                // so any newly watched movie replaces older high-weight titles within minutes.
                val recency = exp(-ageDays / 0.25)
                val anchorTierBonus = if (sig.isWatchAnchored == true) 2.0 else 1.0
                val engagementFactor = 1.0 + 0.03 * (sig.weight.coerceIn(0.2, 3.5) / 3.5)
                recency * anchorTierBonus * engagementFactor
            }

        for (anchor in sortedAnchors) {
            val anchorGenres = canonicalGenreIds(anchor.genreIds.orEmpty())
            val anchorLang = anchor.originalLanguage?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }
            val anchorCountries = anchor.originCountries.orEmpty()
                .map { it.trim().uppercase(Locale.US) }
                .filter { it.isNotBlank() }
                .ifEmpty {
                    when (anchorLang) {
                        "hi", "ta", "te", "ml", "kn", "mr", "bn", "pa" -> listOf("IN")
                        "ko" -> listOf("KR")
                        "ja" -> listOf("JP")
                        else -> emptyList()
                    }
                }
            val anchorYear = anchor.releaseYear
            val nonScriptedIds = setOf(10763, 10764, 10767)
            val anchorHasNonScripted = anchor.genreIds.orEmpty().any { it in nonScriptedIds }

            fun matchesAnchorCulturalContext(item: HomeMediaItem): Boolean {
                if (anchorLang != null && item.originalLanguage.equals(anchorLang, ignoreCase = true)) return true
                if (anchorCountries.isNotEmpty() &&
                    item.safeOriginCountry.any { c -> anchorCountries.any { it.equals(c, ignoreCase = true) } }
                ) {
                    return true
                }
                return false
            }

            val rawCandidates = anchor.seededCandidates.orEmpty()
                .asSequence()
                .filter { !it.posterPath.isNullOrBlank() }
                .filter { it.uniqueKey != anchor.uniqueKey && it.uniqueKey !in excludeUniqueKeys }
                .filter { item ->
                    anchorHasNonScripted || item.safeGenreIds.none { it in nonScriptedIds }
                }
                .distinctBy { it.uniqueKey }
                .toList()

            // For non-English regional titles (like Hindi show Panchayat), keep strictly culturally-matched shows
            val isNonEnglishAnchor = anchorLang != null && anchorLang != "en"
            val culturalMatches = rawCandidates.filter { matchesAnchorCulturalContext(it) }
            val effectivePool = if (isNonEnglishAnchor && culturalMatches.size >= 3) {
                culturalMatches
            } else {
                rawCandidates
            }

            val candidates = effectivePool
                .mapIndexed { idx, item ->
                    val itemGenres = canonicalGenreIds(item.safeGenreIds)
                    val genreOverlap = if (anchorGenres.isEmpty() || itemGenres.isEmpty()) {
                        0.0
                    } else {
                        anchorGenres.count { it in itemGenres }.toDouble() / anchorGenres.size.coerceAtLeast(1)
                    }
                    val sameTypeBonus = if (item.isTv == anchor.isTv) 0.45 else -0.35
                    val culturalMatch = matchesAnchorCulturalContext(item)
                    val langCountryBonus = when {
                        culturalMatch -> 1.45
                        isNonEnglishAnchor -> -0.95
                        else -> 0.0
                    }
                    val itemYear = parseReleaseYear(item.releaseDate)
                    val eraPenalty = if (anchorYear != null && anchorYear >= 2008 && itemYear != null && itemYear < 2000) {
                        -0.75
                    } else {
                        0.0
                    }
                    val positionPrior = 1.0 - (idx.toDouble() / 24.0).coerceIn(0.0, 0.75)
                    val quality = (item.voteAverage.coerceIn(0.0, 10.0) / 10.0) * 0.25
                    val total = (positionPrior * 0.45) +
                        (genreOverlap * 0.35) +
                        sameTypeBonus +
                        langCountryBonus +
                        eraPenalty +
                        quality
                    val reason = when {
                        culturalMatch && item.isTv && anchorLang != null ->
                            "${LANGUAGE_NAMES[anchorLang].orEmpty()} Series".trim()
                        culturalMatch && !item.isTv && anchorLang != null ->
                            "${LANGUAGE_NAMES[anchorLang].orEmpty()} Movie".trim()
                        genreOverlap >= 0.45 -> {
                            val gName = itemGenres.firstOrNull { it in anchorGenres }?.let { GENRE_NAMES[it] }
                            if (gName != null) "Similar $gName" else "Similar Vibe"
                        }
                        item.voteAverage >= 7.8 -> "Top-Rated Match"
                        else -> "Similar to ${anchor.title}"
                    }
                    RecommendedTitle(item = item, score = total, reason = reason)
                }
                .sortedByDescending { it.score }
                .take(limit)
                .toList()

            if (candidates.size >= 3) {
                return BecauseYouWatchedSection(
                    anchorUniqueKey = anchor.uniqueKey,
                    anchorTitle = cleanTitleForSearch(anchor.title).ifBlank { anchor.title },
                    anchorIsTv = anchor.isTv,
                    anchorTmdbId = anchor.tmdbId,
                    items = candidates
                )
            }
        }
        return null
    }

    fun rankRecommendations(
        candidates: List<HomeMediaItem>,
        signals: List<UserAffinitySignal>,
        inferredGenreMap: Map<String, Set<Int>> = emptyMap(),
        excludeUniqueKeys: Set<String> = emptySet(),
        selectedMood: MoodVibe = MoodVibe.AUTO,
        timeWindow: TimeMoodWindow = resolveTimeMoodWindow(19, isWeekend = false),
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = 25
    ): List<RecommendedTitle> {
        // Stage 1: Merge shelf pool + collaborative seeded candidates from user's history
        val collaborativeScores = HashMap<String, Double>()
        val collaborativeAnchor = HashMap<String, Pair<Double, String>>()
        val retrievedSeeds = ArrayList<HomeMediaItem>()

        for (sig in signals) {
            val seeds = sig.seededCandidates.orEmpty()
            if (seeds.isEmpty()) continue
            val ageDays = ((nowMs - sig.timestampMs).coerceAtLeast(0L) / 86_400_000.0)
            val recencyDecay = exp(-ageDays / 12.0)
            val anchorMultiplier = if (sig.isWatchAnchored == true) 1.5 else 0.75
            val sigWeight = sig.weight.coerceIn(0.2, 3.5) * recencyDecay * anchorMultiplier
            val cleanAnchorName = cleanTitleForSearch(sig.title).ifBlank { sig.title }

            seeds.forEachIndexed { idx, seedItem ->
                if (!seedItem.posterPath.isNullOrBlank()) {
                    retrievedSeeds.add(seedItem)
                    val rankWeight = 1.0 / (1.0 + idx * 0.14)
                    val contrib = sigWeight * rankWeight
                    collaborativeScores[seedItem.uniqueKey] =
                        (collaborativeScores[seedItem.uniqueKey] ?: 0.0) + contrib
                    val prevBest = collaborativeAnchor[seedItem.uniqueKey]
                    if (prevBest == null || contrib > prevBest.first) {
                        collaborativeAnchor[seedItem.uniqueKey] = contrib to cleanAnchorName
                    }
                }
            }
        }

        val combinedPool = candidates + retrievedSeeds
        if (combinedPool.isEmpty()) return emptyList()

        // Merge duplicate items while preserving the richest metadata (e.g. genres & originalLanguage)
        val dedupedMap = LinkedHashMap<String, HomeMediaItem>()
        for (raw in combinedPool) {
            if (raw.posterPath.isNullOrBlank() || raw.uniqueKey in excludeUniqueKeys) continue
            val prev = dedupedMap[raw.uniqueKey]
            if (prev == null) {
                dedupedMap[raw.uniqueKey] = raw
            } else if ((prev.safeGenreIds.isEmpty() && raw.safeGenreIds.isNotEmpty()) ||
                (prev.originalLanguage.isNullOrBlank() && !raw.originalLanguage.isNullOrBlank())
            ) {
                dedupedMap[raw.uniqueKey] = prev.copy(
                    genreIds = prev.safeGenreIds.ifEmpty { raw.safeGenreIds },
                    originalLanguage = prev.originalLanguage ?: raw.originalLanguage
                )
            }
        }
        val dedupedCandidates = dedupedMap.values.toList()
        if (dedupedCandidates.isEmpty()) return emptyList()

        // Compute IDF across candidate genres
        val totalDocs = dedupedCandidates.size.coerceAtLeast(1).toDouble()
        val candidateGenreSets = HashMap<String, Set<Int>>(dedupedCandidates.size)
        val genreDocFreq = HashMap<Int, Int>()
        val candidateKeywords = HashMap<String, Set<String>>(dedupedCandidates.size)

        for (item in dedupedCandidates) {
            val rawGenres = buildList {
                addAll(item.safeGenreIds)
                inferredGenreMap[item.uniqueKey]?.let { addAll(it) }
            }
            val canonical = canonicalGenreIds(rawGenres)
            candidateGenreSets[item.uniqueKey] = canonical
            for (g in canonical) {
                genreDocFreq[g] = (genreDocFreq[g] ?: 0) + 1
            }
            candidateKeywords[item.uniqueKey] = extractKeywords("${item.title} ${item.overview.orEmpty()}").toSet()
        }

        // Stage 2: Build weighted Multi-Factor User Profile (Genres, Keywords, Languages, Format Ratio)
        val userGenreVector = HashMap<Int, Double>()
        val userKeywordVector = HashMap<String, Double>()
        val userLangWeights = HashMap<String, Double>()
        var movieWeightSum = 0.0
        var tvWeightSum = 0.0
        var totalSignalWeight = 0.0
        var maxLangWeight = 0.0

        for (sig in signals) {
            val ageDays = ((nowMs - sig.timestampMs).coerceAtLeast(0L) / 86_400_000.0)
            val recencyDecay = exp(-ageDays / 14.0)
            val watchMultiplier = if (sig.isWatchAnchored == true) 1.45 else 0.70
            val effectiveWeight = sig.weight.coerceIn(0.1, 3.5) * recencyDecay * watchMultiplier
            totalSignalWeight += effectiveWeight
            if (sig.isTv) tvWeightSum += effectiveWeight else movieWeightSum += effectiveWeight

            sig.originalLanguage?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }?.let { lang ->
                val updatedLangW = (userLangWeights[lang] ?: 0.0) + effectiveWeight
                userLangWeights[lang] = updatedLangW
                if (updatedLangW > maxLangWeight) maxLangWeight = updatedLangW
            }

            val sigGenresList = sig.genreIds.orEmpty()
            val sigGenres = canonicalGenreIds(
                if (sigGenresList.isNotEmpty()) sigGenresList
                else inferredGenreMap[sig.uniqueKey].orEmpty()
            )
            for (g in sigGenres) {
                val idf = 1.0 + ln(totalDocs / (1.0 + (genreDocFreq[g] ?: 1)))
                userGenreVector[g] = (userGenreVector[g] ?: 0.0) + (effectiveWeight * idf)
            }
            val kws = sig.overviewKeywords.orEmpty().ifEmpty { extractKeywords(sig.title) }
            for (kw in kws) {
                userKeywordVector[kw] = (userKeywordVector[kw] ?: 0.0) + (effectiveWeight * 0.45)
            }
        }

        val userGenreNorm = sqrt(userGenreVector.values.sumOf { it * it }).coerceAtLeast(1e-6)
        val userKwNorm = sqrt(userKeywordVector.values.sumOf { it * it }).coerceAtLeast(1e-6)
        val hasProfile = userGenreVector.isNotEmpty() || userKeywordVector.isNotEmpty() || collaborativeScores.isNotEmpty()
        val maxCollabScore = collaborativeScores.values.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
        val topUserGenres = userGenreVector.entries
            .sortedByDescending { it.value }
            .take(2)
            .mapNotNull { GENRE_NAMES[it.key] }

        // Stage 3: Score every candidate across all 7 signals
        val scoredPool = dedupedCandidates.map { item ->
            val itemGenres = candidateGenreSets[item.uniqueKey].orEmpty()
            val itemKws = candidateKeywords[item.uniqueKey].orEmpty()

            // 1. Collaborative graph proximity (from watched titles' TMDB similar/recommendations)
            val rawCollab = collaborativeScores[item.uniqueKey] ?: 0.0
            val graphProximity = if (rawCollab > 0.0) {
                (rawCollab / maxCollabScore).coerceIn(0.0, 1.0)
            } else {
                0.0
            }

            // 2. Genre TF-IDF cosine similarity
            var genreCosine = 0.0
            if (userGenreVector.isNotEmpty() && itemGenres.isNotEmpty()) {
                var dot = 0.0
                var itemSq = 0.0
                for (g in itemGenres) {
                    val w = 1.0 + ln(totalDocs / (1.0 + (genreDocFreq[g] ?: 1)))
                    itemSq += w * w
                    dot += (userGenreVector[g] ?: 0.0) * w
                }
                val itemNorm = sqrt(itemSq).coerceAtLeast(1e-6)
                genreCosine = (dot / (userGenreNorm * itemNorm)).coerceIn(0.0, 1.0)
            }

            // 3. Semantic keyword similarity
            var kwSimilarity = 0.0
            if (userKeywordVector.isNotEmpty() && itemKws.isNotEmpty()) {
                var dot = 0.0
                for (kw in itemKws) {
                    dot += (userKeywordVector[kw] ?: 0.0)
                }
                val itemNorm = sqrt(itemKws.size.toDouble()).coerceAtLeast(1e-6)
                kwSimilarity = (dot / (userKwNorm * itemNorm)).coerceIn(0.0, 1.0)
            }

            // 4. Language & regional cultural affinity
            val itemLang = item.originalLanguage?.trim()?.lowercase(Locale.US)
            val langAffinity = if (!itemLang.isNullOrBlank() && maxLangWeight > 0.0) {
                ((userLangWeights[itemLang] ?: 0.0) / maxLangWeight).coerceIn(0.0, 1.0)
            } else {
                0.0
            }

            // 5. Movie vs TV format preference loyalty (meaningful enough to promote TV when user watches TV)
            val formatBoost = if (totalSignalWeight > 0.5) {
                val ratio = if (item.isTv) tvWeightSum / totalSignalWeight else movieWeightSum / totalSignalWeight
                ((ratio - 0.5) * 0.44).coerceIn(-0.18, 0.24)
            } else {
                0.0
            }

            // 6. Bayesian rating quality
            val votes = item.voteCount.coerceAtLeast(0).toDouble()
            val bayesianRating = ((votes / (votes + 160.0)) * item.voteAverage +
                (160.0 / (votes + 160.0)) * 6.8) / 10.0

            // 7. Mood & Time-of-Day context
            val moodBoost = if (selectedMood != MoodVibe.AUTO) {
                val overlapCount = itemGenres.count { it in selectedMood.preferredGenres }
                if (itemGenres.isEmpty()) 0.0 else (overlapCount.toDouble() / itemGenres.size.coerceAtLeast(1))
            } else {
                0.0
            }

            val timePrior = if (itemGenres.isEmpty()) {
                0.08
            } else {
                itemGenres.maxOf { g -> timeWindow.priorGenres[g] ?: 0.0 }
            }

            val baseScore = when {
                selectedMood != MoodVibe.AUTO -> {
                    (moodBoost * 0.46) +
                        (graphProximity * 0.18) +
                        (genreCosine * 0.16) +
                        (langAffinity * 0.12) +
                        (kwSimilarity * 0.04) +
                        (bayesianRating * 0.10) +
                        (formatBoost * 0.45)
                }
                hasProfile -> {
                    (graphProximity * 0.30) +
                        (genreCosine * 0.22) +
                        (langAffinity * 0.24) +
                        (kwSimilarity * 0.08) +
                        (bayesianRating * 0.10) +
                        (timePrior * 0.06) +
                        formatBoost
                }
                else -> {
                    (bayesianRating * 0.62) + (timePrior * 0.38)
                }
            }

            val matchingUserGenreName = itemGenres
                .filter { (userGenreVector[it] ?: 0.0) > 0.0 }
                .maxByOrNull { userGenreVector[it] ?: 0.0 }
                ?.let { GENRE_NAMES[it] }
            val anchorName = collaborativeAnchor[item.uniqueKey]?.second
            val langLabel = itemLang?.let { LANGUAGE_NAMES[it] }

            val reason = when {
                selectedMood != MoodVibe.AUTO && moodBoost > 0.0 -> selectedMood.badgeTitle
                anchorName != null && graphProximity >= 0.28 -> "Similar to $anchorName"
                langAffinity >= 0.45 && langLabel != null ->
                    if (item.isTv) "$langLabel Series Pick" else "$langLabel Movie Pick"
                matchingUserGenreName != null && genreCosine >= 0.28 -> "Matches $matchingUserGenreName"
                topUserGenres.isNotEmpty() && hasProfile && timePrior >= 0.24 -> timeWindow.badgeText
                item.voteAverage >= 7.8 -> "Top-Rated ${timeWindow.badgeText}"
                else -> timeWindow.badgeText
            }

            Triple(RecommendedTitle(item = item, score = baseScore, reason = reason), itemGenres, baseScore)
        }.sortedByDescending { it.third }

        // Stage 4: Maximal Marginal Relevance (MMR) diversity re-ranking
        val selected = ArrayList<RecommendedTitle>(minOf(limit, scoredPool.size))
        val selectedGenreHistory = HashMap<Int, Int>()
        val remaining = scoredPool.toMutableList()
        val lambda = 0.80

        while (selected.size < limit && remaining.isNotEmpty()) {
            var bestIdx = 0
            var bestMmr = Double.NEGATIVE_INFINITY
            val inspectWindow = minOf(remaining.size, 45)
            for (i in 0 until inspectWindow) {
                val (_, candGenres, relevance) = remaining[i]
                val redundancy = if (candGenres.isEmpty() || selected.isEmpty()) {
                    0.0
                } else {
                    val repeatedHits = candGenres.sumOf { g -> (selectedGenreHistory[g] ?: 0).coerceAtMost(3) }
                    (repeatedHits.toDouble() / (candGenres.size * 3.0)).coerceIn(0.0, 1.0)
                }
                val mmrScore = (lambda * relevance) - ((1.0 - lambda) * redundancy)
                if (mmrScore > bestMmr) {
                    bestMmr = mmrScore
                    bestIdx = i
                }
            }
            val (chosen, chosenGenres, _) = remaining.removeAt(bestIdx)
            selected.add(chosen)
            for (g in chosenGenres) {
                selectedGenreHistory[g] = (selectedGenreHistory[g] ?: 0) + 1
            }
        }

        return selected
    }
}

/**
 * Stateful Android singleton for Zenith's On-Device AI Recommendation & Mood Engine.
 * Zero external AI APIs: builds a multi-signal local taste graph across Default & OTT Mode watches
 * and enriches missing watch-history signals via cached TMDB metadata.
 */
class OnDeviceRecommendationEngine private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val signals = LinkedHashMap<String, UserAffinitySignal>()
    private val enrichMutex = Mutex()
    private val attemptedEnrichKeys = HashSet<String>()

    private val _signalRevisionFlow = MutableStateFlow(0)
    val signalRevisionFlow: StateFlow<Int> = _signalRevisionFlow.asStateFlow()

    init {
        loadSignals()
    }

    @Synchronized
    private fun loadSignals() {
        val raw = prefs.getString(KEY_SIGNALS_JSON, null) ?: return
        runCatching {
            val type = object : TypeToken<List<UserAffinitySignal>>() {}.type
            val list: List<UserAffinitySignal> = gson.fromJson(raw, type) ?: emptyList()
            signals.clear()
            list.take(MAX_STORED_SIGNALS).forEach { sig ->
                // Purge legacy v1 seeds (which could contain global TMDB sitcom mismatches) so v2 re-enriches cleanly
                val upgraded = if ((sig.enrichmentVersion ?: 1) < CURRENT_ENRICHMENT_VERSION) {
                    sig.copy(
                        seededCandidates = emptyList(),
                        hasDetailedEnrichment = false
                    )
                } else {
                    sig
                }
                signals[upgraded.uniqueKey] = upgraded
            }
        }
    }

    @Synchronized
    private fun persistSignals() {
        val trimmed = signals.values
            .sortedByDescending { it.timestampMs }
            .take(MAX_STORED_SIGNALS)
        prefs.edit().putString(KEY_SIGNALS_JSON, gson.toJson(trimmed)).apply()
    }

    private fun signalKey(tmdbId: Int, title: String, isTv: Boolean): String {
        return if (tmdbId > 0) {
            "${if (isTv) "tv" else "mv"}_$tmdbId"
        } else {
            val clean = OnDeviceRecommendationScorer.cleanTitleForSearch(title)
                .lowercase(Locale.US)
                .hashCode()
                .toUInt()
                .toString(16)
            "title_${if (isTv) "tv" else "mv"}_$clean"
        }
    }

    @Synchronized
    fun recordInteraction(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        genreIds: List<Int> = emptyList(),
        overview: String? = null,
        releaseDate: String? = null,
        originalLanguage: String? = null,
        originCountries: List<String> = emptyList(),
        castIds: List<Int> = emptyList(),
        creatorOrDirectorIds: List<Int> = emptyList(),
        companyIds: List<Int> = emptyList(),
        seededCandidates: List<HomeMediaItem> = emptyList(),
        isWatchAnchored: Boolean = false,
        hasDetailedEnrichment: Boolean = false,
        enrichmentVersion: Int = if (hasDetailedEnrichment) CURRENT_ENRICHMENT_VERSION else 1,
        weightIncrement: Double = 0.45,
        preserveTimestamp: Boolean = false
    ) {
        if (title.isBlank()) return
        val cleanTitle = OnDeviceRecommendationScorer.cleanTitleForSearch(title).ifBlank { title.trim() }
        val canonicalKey = signalKey(tmdbId, cleanTitle, isTv)
        val fallbackTitleKey = if (tmdbId > 0) signalKey(-1, cleanTitle, isTv) else null

        val now = System.currentTimeMillis()
        val existing = signals[canonicalKey] ?: fallbackTitleKey?.let { signals.remove(it) }

        val mergedGenres = (existing?.genreIds.orEmpty() + genreIds).distinct()
        val mergedCountries = (originCountries + existing?.originCountries.orEmpty())
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotBlank() }
            .distinct()
        val mergedKeywords = (
            existing?.overviewKeywords.orEmpty() +
                OnDeviceRecommendationScorer.extractKeywords("$cleanTitle ${overview.orEmpty()}")
            ).distinct().take(14)
        val mergedCast = (existing?.castIds.orEmpty() + castIds).distinct().take(10)
        val mergedCreators = (existing?.creatorOrDirectorIds.orEmpty() + creatorOrDirectorIds).distinct().take(8)
        val mergedCompanies = (existing?.companyIds.orEmpty() + companyIds).distinct().take(6)
        val mergedSeeds = if (seededCandidates.isNotEmpty()) {
            seededCandidates
                .filter { !it.posterPath.isNullOrBlank() }
                .distinctBy { it.uniqueKey }
                .take(18)
        } else {
            existing?.seededCandidates.orEmpty()
        }

        val mergedWeight = ((existing?.weight ?: 0.0) * 0.82 + weightIncrement).coerceIn(0.2, 3.5)
        val resolvedWatchAnchor = (existing?.isWatchAnchored == true) || isWatchAnchored
        val resolvedVersion = maxOf(existing?.enrichmentVersion ?: 1, enrichmentVersion)
        val resolvedEnriched = ((existing?.hasDetailedEnrichment == true) || hasDetailedEnrichment) &&
            resolvedVersion >= CURRENT_ENRICHMENT_VERSION

        signals[canonicalKey] = UserAffinitySignal(
            uniqueKey = canonicalKey,
            tmdbId = if (tmdbId > 0) tmdbId else (existing?.tmdbId ?: -1),
            title = cleanTitle,
            isTv = isTv,
            genreIds = mergedGenres,
            overviewKeywords = mergedKeywords,
            releaseYear = existing?.releaseYear ?: OnDeviceRecommendationScorer.parseReleaseYear(releaseDate),
            weight = mergedWeight,
            timestampMs = if (preserveTimestamp && existing != null) existing.timestampMs else now,
            originalLanguage = originalLanguage?.takeIf { it.isNotBlank() } ?: existing?.originalLanguage,
            originCountries = mergedCountries,
            castIds = mergedCast,
            creatorOrDirectorIds = mergedCreators,
            companyIds = mergedCompanies,
            seededCandidates = mergedSeeds,
            isWatchAnchored = resolvedWatchAnchor,
            hasDetailedEnrichment = resolvedEnriched,
            enrichmentVersion = resolvedVersion
        )
        persistSignals()
        _signalRevisionFlow.value = _signalRevisionFlow.value + 1
    }

    fun recordMovieDetailsInteraction(
        details: MovieDetailsDto,
        smartSeedsOverride: List<HomeMediaItem>? = null,
        isWatchAnchored: Boolean = false,
        weightIncrement: Double = 0.45,
        preserveTimestamp: Boolean = false
    ) {
        val anchorLang = details.originalLanguage?.trim()?.lowercase(Locale.US)
        val isNonEnglish = !anchorLang.isNullOrBlank() && anchorLang != "en"
        val rawRecs = details.recommendations?.results.orEmpty()
            .filter { !it.posterPath.isNullOrBlank() && it.id != details.id }
            .map { it.toHomeMediaItem() }
        val rawSimilar = details.similar?.results.orEmpty()
            .filter { !it.posterPath.isNullOrBlank() && it.id != details.id }
            .map { it.toHomeMediaItem() }
            .filter { !isNonEnglish || it.originalLanguage.equals(anchorLang, ignoreCase = true) }

        val seeds = smartSeedsOverride ?: (
            rawRecs.filter { !isNonEnglish || it.originalLanguage.equals(anchorLang, ignoreCase = true) } +
                rawSimilar +
                rawRecs
            ).distinctBy { it.uniqueKey }.take(18)

        val directors = details.credits?.crew.orEmpty()
            .filter { it.job.equals("Director", true) || it.job.equals("Writer", true) }
            .map { it.id }

        val fullyEnriched = smartSeedsOverride != null || !isNonEnglish
        recordInteraction(
            tmdbId = details.id,
            title = details.title,
            isTv = false,
            genreIds = details.genres.orEmpty().map { it.id },
            overview = details.overview,
            releaseDate = details.releaseDate,
            originalLanguage = details.originalLanguage,
            castIds = details.credits?.cast.orEmpty().take(6).map { it.id },
            creatorOrDirectorIds = directors,
            companyIds = details.productionCompanies.orEmpty().take(4).map { it.id },
            seededCandidates = seeds,
            isWatchAnchored = isWatchAnchored,
            hasDetailedEnrichment = fullyEnriched,
            enrichmentVersion = if (fullyEnriched) CURRENT_ENRICHMENT_VERSION else 1,
            weightIncrement = weightIncrement,
            preserveTimestamp = preserveTimestamp
        )
    }

    fun recordTvDetailsInteraction(
        details: TvDetailsDto,
        smartSeedsOverride: List<HomeMediaItem>? = null,
        isWatchAnchored: Boolean = false,
        weightIncrement: Double = 0.45,
        preserveTimestamp: Boolean = false
    ) {
        val anchorLang = details.originalLanguage?.trim()?.lowercase(Locale.US)
        val anchorCountries = details.originCountry.orEmpty()
        val isNonEnglish = !anchorLang.isNullOrBlank() && anchorLang != "en"
        val nonScripted = setOf(10763, 10764, 10767)

        fun matchesCultural(item: HomeMediaItem): Boolean {
            if (!anchorLang.isNullOrBlank() && item.originalLanguage.equals(anchorLang, ignoreCase = true)) return true
            if (anchorCountries.isNotEmpty() && item.safeOriginCountry.any { c -> anchorCountries.any { it.equals(c, true) } }) return true
            return false
        }

        val rawRecs = details.recommendations?.results.orEmpty()
            .filter { !it.posterPath.isNullOrBlank() && it.id != details.id }
            .map { it.toHomeMediaItem() }
            .filter { it.safeGenreIds.none { g -> g in nonScripted } }
        val rawSimilar = details.similar?.results.orEmpty()
            .filter { !it.posterPath.isNullOrBlank() && it.id != details.id }
            .map { it.toHomeMediaItem() }
            .filter { it.safeGenreIds.none { g -> g in nonScripted } }
            .filter { !isNonEnglish || matchesCultural(it) }

        val seeds = smartSeedsOverride ?: (
            rawRecs.filter { !isNonEnglish || matchesCultural(it) } +
                rawSimilar
            ).distinctBy { it.uniqueKey }.take(18)

        val creators = (
            details.createdBy.orEmpty().map { it.id } +
                details.credits?.crew.orEmpty()
                    .filter { it.job.equals("Creator", true) || it.job.equals("Director", true) }
                    .map { it.id }
            ).distinct()

        // If smartSeedsOverride wasn't supplied for a non-English/regional show, leave enrichment pending
        // so background enricher pulls TMDB discover(with_original_language, with_origin_country) cleanly.
        val fullyEnriched = smartSeedsOverride != null || !isNonEnglish
        recordInteraction(
            tmdbId = details.id,
            title = details.name,
            isTv = true,
            genreIds = details.genres.orEmpty().map { it.id },
            overview = details.overview,
            releaseDate = details.firstAirDate,
            originalLanguage = details.originalLanguage,
            originCountries = anchorCountries,
            castIds = details.credits?.cast.orEmpty().take(6).map { it.id },
            creatorOrDirectorIds = creators,
            companyIds = details.productionCompanies.orEmpty().take(4).map { it.id },
            seededCandidates = seeds,
            isWatchAnchored = isWatchAnchored,
            hasDetailedEnrichment = fullyEnriched,
            enrichmentVersion = if (fullyEnriched) CURRENT_ENRICHMENT_VERSION else 1,
            weightIncrement = weightIncrement,
            preserveTimestamp = preserveTimestamp
        )
    }

    fun recordWatchProgressSignal(item: WatchProgressItem) {
        if (item.title.isBlank()) return
        val boost = when {
            item.progressFraction >= 0.65f -> 1.65
            item.progressFraction >= 0.15f -> 1.30
            else -> 1.05
        }
        recordInteraction(
            tmdbId = item.tmdbId,
            title = item.title,
            isTv = item.isTv,
            isWatchAnchored = true,
            weightIncrement = boost
        )
    }

    /**
     * Resolves TMDB genres, language, creators, and collaborative recommendations in the background
     * for watched titles (e.g., from OTT Mode or Continue Watching) that lack detailed enrichment yet.
     */
    suspend fun enrichMissingSignalsInBackground(repository: MovieRepository): Boolean =
        withContext(Dispatchers.IO) {
            enrichMutex.withLock {
                val history = runCatching {
                    WatchProgressRepository.getInstance(appContext).getAllHistorySnapshot()
                }.getOrDefault(emptyList())

                for (wp in history.take(6)) {
                    val key = signalKey(wp.tmdbId, wp.title, wp.isTv)
                    if (signals[key] == null) {
                        recordWatchProgressSignal(wp)
                    }
                }

                val pendingTargets = synchronized(this@OnDeviceRecommendationEngine) {
                    signals.values
                        .filter {
                            (it.hasDetailedEnrichment != true || (it.enrichmentVersion ?: 1) < CURRENT_ENRICHMENT_VERSION) &&
                                it.uniqueKey !in attemptedEnrichKeys &&
                                (it.isWatchAnchored == true || it.weight >= 0.55)
                        }
                        .sortedByDescending { it.timestampMs }
                        .take(3)
                }

                if (pendingTargets.isEmpty()) return@withContext false

                var enrichedCount = 0
                for (sig in pendingTargets) {
                    attemptedEnrichKeys.add(sig.uniqueKey)
                    val cleanName = OnDeviceRecommendationScorer.cleanTitleForSearch(sig.title)
                    if (cleanName.isBlank()) continue

                    var targetId = sig.tmdbId
                    if (targetId <= 0) {
                        targetId = if (sig.isTv) {
                            repository.searchTv(cleanName).getOrNull()?.firstOrNull()?.id ?: -1
                        } else {
                            repository.searchMovies(cleanName).getOrNull()?.firstOrNull()?.id ?: -1
                        }
                    }
                    if (targetId <= 0) continue

                    if (sig.isTv) {
                        val tvDet = repository.getTvDetails(targetId).getOrNull()
                        if (tvDet != null) {
                            val smartSeeds = repository.findSmartSimilarSeeds(
                                anchorId = tvDet.id,
                                isTv = true,
                                genreIds = tvDet.genres.orEmpty().map { it.id },
                                originalLanguage = tvDet.originalLanguage,
                                originCountries = tvDet.originCountry.orEmpty(),
                                releaseDate = tvDet.firstAirDate,
                                tmdbRecommendations = tvDet.recommendations?.results.orEmpty().map { it.toHomeMediaItem() },
                                tmdbSimilar = tvDet.similar?.results.orEmpty().map { it.toHomeMediaItem() }
                            )
                            recordTvDetailsInteraction(
                                details = tvDet,
                                smartSeedsOverride = smartSeeds,
                                isWatchAnchored = sig.isWatchAnchored == true,
                                weightIncrement = 0.25,
                                preserveTimestamp = true
                            )
                            enrichedCount++
                        }
                    } else {
                        val movDet = repository.getMovieDetails(targetId).getOrNull()
                        if (movDet != null) {
                            val smartSeeds = repository.findSmartSimilarSeeds(
                                anchorId = movDet.id,
                                isTv = false,
                                genreIds = movDet.genres.orEmpty().map { it.id },
                                originalLanguage = movDet.originalLanguage,
                                originCountries = emptyList(),
                                releaseDate = movDet.releaseDate,
                                tmdbRecommendations = movDet.recommendations?.results.orEmpty().map { it.toHomeMediaItem() },
                                tmdbSimilar = movDet.similar?.results.orEmpty().map { it.toHomeMediaItem() }
                            )
                            recordMovieDetailsInteraction(
                                details = movDet,
                                smartSeedsOverride = smartSeeds,
                                isWatchAnchored = sig.isWatchAnchored == true,
                                weightIncrement = 0.25,
                                preserveTimestamp = true
                            )
                            enrichedCount++
                        }
                    }
                }
                enrichedCount > 0
            }
        }

    fun currentTimeMoodWindow(): TimeMoodWindow {
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val isWeekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY
        return OnDeviceRecommendationScorer.resolveTimeMoodWindow(hour, isWeekend)
    }

    private fun collectActiveContinueKeys(): Set<String> {
        return runCatching {
            WatchProgressRepository.getInstance(appContext).continueWatchingList.value
                .filter { it.tmdbId > 0 }
                .mapTo(HashSet()) { "${if (it.isTv) "tv" else "mv"}_${it.tmdbId}" }
        }.getOrDefault(emptySet())
    }

    fun buildBecauseYouWatchedSection(): BecauseYouWatchedSection? {
        val historyItems = runCatching {
            WatchProgressRepository.getInstance(appContext).getAllHistorySnapshot()
        }.getOrDefault(emptyList())
        val combinedSignals = buildCombinedSignals(historyItems, emptyMap())
        return OnDeviceRecommendationScorer.buildBecauseYouWatchedSection(
            signals = combinedSignals,
            excludeUniqueKeys = collectActiveContinueKeys(),
            limit = 20
        )
    }

    fun buildRecommendations(
        trendingNow: List<HomeMediaItem>,
        popularItems: List<HomeMediaItem>,
        genreItems: Map<Int, List<HomeMediaItem>>,
        selectedMood: MoodVibe = MoodVibe.AUTO,
        limit: Int = 25
    ): List<RecommendedTitle> {
        val historyItems = runCatching {
            WatchProgressRepository.getInstance(appContext).getAllHistorySnapshot()
        }.getOrDefault(emptyList())

        val inferredGenreMap = HashMap<String, MutableSet<Int>>()
        genreItems.forEach { (genreId, list) ->
            val mappedGenres = if (list.isEmpty()) emptySet() else setOf(genreId)
            for (item in list) {
                val bucket = inferredGenreMap.getOrPut(item.uniqueKey) { LinkedHashSet() }
                bucket.addAll(mappedGenres)
                if (item.isTv && item.safeGenreIds.isNotEmpty()) {
                    bucket.addAll(item.safeGenreIds)
                }
            }
        }
        for (item in trendingNow + popularItems) {
            val itemGenres = item.safeGenreIds
            if (itemGenres.isNotEmpty()) {
                inferredGenreMap.getOrPut(item.uniqueKey) { LinkedHashSet() }.addAll(itemGenres)
            }
        }

        val combinedSignals = buildCombinedSignals(historyItems, inferredGenreMap)
        val candidatePool = buildList {
            addAll(trendingNow)
            addAll(popularItems)
            genreItems.values.forEach { addAll(it) }
        }

        return OnDeviceRecommendationScorer.rankRecommendations(
            candidates = candidatePool,
            signals = combinedSignals,
            inferredGenreMap = inferredGenreMap,
            excludeUniqueKeys = collectActiveContinueKeys(),
            selectedMood = selectedMood,
            timeWindow = currentTimeMoodWindow(),
            limit = limit
        )
    }

    @Synchronized
    private fun buildCombinedSignals(
        history: List<WatchProgressItem>,
        inferredGenreMap: Map<String, Set<Int>>
    ): List<UserAffinitySignal> {
        val merged = LinkedHashMap<String, UserAffinitySignal>(signals.size + history.size)
        merged.putAll(signals)

        for (wp in history) {
            if (wp.title.isBlank()) continue
            val key = signalKey(wp.tmdbId, wp.title, wp.isTv)
            val progressBoost = when {
                wp.progressFraction >= 0.65f -> 1.85
                wp.progressFraction >= 0.20f -> 1.40
                else -> 1.05
            }
            val existing = merged[key]
            val genres = (existing?.genreIds.orEmpty() + inferredGenreMap[key].orEmpty()).distinct()
            val keywords = (
                existing?.overviewKeywords.orEmpty() +
                    OnDeviceRecommendationScorer.extractKeywords(wp.title)
                ).distinct()
            merged[key] = UserAffinitySignal(
                uniqueKey = key,
                tmdbId = if (wp.tmdbId > 0) wp.tmdbId else (existing?.tmdbId ?: -1),
                title = existing?.title ?: OnDeviceRecommendationScorer.cleanTitleForSearch(wp.title).ifBlank { wp.title },
                isTv = wp.isTv,
                genreIds = genres,
                overviewKeywords = keywords,
                releaseYear = existing?.releaseYear,
                weight = maxOf(existing?.weight ?: 0.0, progressBoost),
                timestampMs = maxOf(existing?.timestampMs ?: 0L, wp.updatedAt),
                originalLanguage = existing?.originalLanguage,
                originCountries = existing?.originCountries.orEmpty(),
                castIds = existing?.castIds.orEmpty(),
                creatorOrDirectorIds = existing?.creatorOrDirectorIds.orEmpty(),
                companyIds = existing?.companyIds.orEmpty(),
                seededCandidates = existing?.seededCandidates.orEmpty(),
                isWatchAnchored = true,
                hasDetailedEnrichment = (existing?.hasDetailedEnrichment == true) &&
                    ((existing.enrichmentVersion ?: 1) >= CURRENT_ENRICHMENT_VERSION),
                enrichmentVersion = existing?.enrichmentVersion ?: 1
            )
        }
        return merged.values.toList()
    }

    companion object {
        private const val PREFS_NAME = "zenith_on_device_rec_v1"
        private const val KEY_SIGNALS_JSON = "user_affinity_signals"
        private const val MAX_STORED_SIGNALS = 150
        const val CURRENT_ENRICHMENT_VERSION = 2

        @Volatile
        private var instance: OnDeviceRecommendationEngine? = null

        fun getInstance(context: Context): OnDeviceRecommendationEngine {
            return instance ?: synchronized(this) {
                instance ?: OnDeviceRecommendationEngine(context).also { instance = it }
            }
        }
    }
}
