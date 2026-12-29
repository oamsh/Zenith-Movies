package com.oam.zenithmovies.assistant.domain

import kotlin.math.ln

data class RecommendationResult(
    val items: List<ScoredMovieRecommendation>,
    val totalMatchedCount: Int,
    val suggestedAlternatives: List<String> = emptyList()
)

/**
 * Offline weighted ranking & recommendation engine:
 * - Genre match: 30 pts
 * - Country match: 25 pts
 * - Keyword / Mood match: 20 pts
 * - Year match: 10 pts
 * - Rating score: 10 pts (vote-count confidence weighted)
 * - Popularity / Vote discovery score: 5 pts
 */
object RecommendationEngine {

    private const val MAX_RESULTS = 20

    fun recommend(
        movies: List<LocalMovieRecord>,
        filters: QueryFilters,
        limit: Int = MAX_RESULTS,
        excludeMovieIds: Set<Int> = emptySet()
    ): RecommendationResult {
        val matching = MovieSearchEngine.search(movies, filters)
        if (matching.isEmpty()) {
            return RecommendationResult(
                items = emptyList(),
                totalMatchedCount = 0,
                suggestedAlternatives = buildNoMatchSuggestions(movies, filters)
            )
        }

        val maxPopularity = matching.maxOfOrNull { it.popularity }?.coerceAtLeast(1.0) ?: 1.0
        val maxVoteLog = matching.maxOfOrNull { ln(it.voteCount.coerceAtLeast(1).toDouble() + 1.0) }
            ?.coerceAtLeast(1.0) ?: 1.0

        val scored = matching.map { movie ->
            val genreScore = computeGenreScore(movie, filters)       // 0..30
            val countryScore = computeCountryScore(movie, filters)   // 0..25
            val keywordScore = computeKeywordScore(movie, filters)   // 0..20
            val yearScore = computeYearScore(movie, filters)         // 0..10
            val ratingScore = computeRatingScore(movie, filters)     // 0..10
            val popularityScore = computePopularityScore(movie, filters, maxPopularity, maxVoteLog) // 0..5

            val total = (genreScore + countryScore + keywordScore + yearScore + ratingScore + popularityScore)
                .coerceIn(0.0, 100.0)

            val reasons = buildMatchReasons(movie, filters)
            ScoredMovieRecommendation(
                movie = movie,
                score = total,
                breakdown = ScoreBreakdown(
                    genrePoints = genreScore,
                    countryPoints = countryScore,
                    keywordPoints = keywordScore,
                    yearPoints = yearScore,
                    ratingPoints = ratingScore,
                    popularityPoints = popularityScore
                ),
                matchReasons = reasons
            )
        }

        val sorted = when (filters.sortPreference) {
            SortPreference.LATEST_RELEASE -> scored.sortedWith(
                compareByDescending<ScoredMovieRecommendation> { it.movie.releaseDate.orEmpty() }
                    .thenByDescending { it.movie.releaseYear ?: 0 }
                    .thenByDescending { it.score }
            )
            SortPreference.OLDEST_RELEASE -> scored.sortedWith(
                compareBy<ScoredMovieRecommendation> { it.movie.releaseYear ?: Int.MAX_VALUE }
                    .thenBy { it.movie.releaseDate ?: "9999-99-99" }
                    .thenByDescending { it.score }
            )
            SortPreference.TOP_RATED -> scored.sortedWith(
                compareByDescending<ScoredMovieRecommendation> { it.movie.voteAverage }
                    .thenByDescending { it.score }
                    .thenByDescending { it.movie.voteCount }
            )
            SortPreference.MOST_POPULAR -> scored.sortedWith(
                compareByDescending<ScoredMovieRecommendation> { it.movie.popularity }
                    .thenByDescending { it.movie.voteCount }
                    .thenByDescending { it.score }
            )
            SortPreference.UNDERRATED -> scored.sortedWith(
                compareByDescending<ScoredMovieRecommendation> { underratedDiscoveryScore(it.movie, it.score) }
                    .thenByDescending { it.movie.voteAverage }
            )
            SortPreference.RELEVANCE -> scored.sortedWith(
                compareByDescending<ScoredMovieRecommendation> { it.score }
                    .thenByDescending { it.movie.voteAverage }
                    .thenByDescending { it.movie.releaseYear ?: 0 }
            )
        }

        val unseenSorted = if (excludeMovieIds.isEmpty()) {
            sorted
        } else {
            sorted.filterNot { it.movie.id in excludeMovieIds }
        }

        return RecommendationResult(
            items = unseenSorted.take(limit.coerceAtLeast(1)),
            totalMatchedCount = matching.size
        )
    }

    private fun computeGenreScore(movie: LocalMovieRecord, filters: QueryFilters): Double {
        if (filters.genreSpecs.isNotEmpty()) {
            val matchedCount = filters.genreSpecs.count { spec ->
                if (spec.matchAllInGroup) spec.genreIds.all { it in movie.genreIds }
                else spec.genreIds.any { it in movie.genreIds }
            }
            val ratio = matchedCount.toDouble() / filters.genreSpecs.size.coerceAtLeast(1)
            return (ratio * 30.0)
        }
        filters.mood?.let { mood ->
            val hits = movie.genreIds.count { it in mood.preferredGenreIds }
            if (hits > 0) return (18.0 + (hits.coerceAtMost(2) * 6.0)).coerceAtMost(30.0)
        }
        return if (movie.genreIds.isNotEmpty()) 12.0 else 0.0
    }

    private fun computeCountryScore(movie: LocalMovieRecord, filters: QueryFilters): Double {
        val country = filters.country ?: return 0.0
        return if (MovieSearchEngine.matchesCountryMetadata(movie, country)) 25.0 else 0.0
    }

    private fun computeKeywordScore(movie: LocalMovieRecord, filters: QueryFilters): Double {
        val text = movie.searchableText
        if (filters.keywords.isNotEmpty()) {
            var hitRatioSum = 0.0
            for (kw in filters.keywords) {
                val hits = kw.matchTerms.count { text.contains(it) }
                val kwRatio = (hits.toDouble() / 3.0).coerceIn(0.4, 1.0)
                hitRatioSum += kwRatio
            }
            return ((hitRatioSum / filters.keywords.size.coerceAtLeast(1)) * 20.0).coerceIn(0.0, 20.0)
        }
        filters.mood?.let { mood ->
            val hits = mood.boostKeywords.count { text.contains(it) }
            if (hits > 0) return (hits.toDouble() / 3.0).coerceIn(0.25, 1.0) * 20.0
        }
        return 0.0
    }

    private fun computeYearScore(movie: LocalMovieRecord, filters: QueryFilters): Double {
        val yf = filters.yearFilter
        if (yf != null) {
            return yf.closenessScore(movie.releaseYear) * 10.0
        }
        val year = movie.releaseYear ?: return 0.0
        return if (filters.sortPreference == SortPreference.OLDEST_RELEASE) {
            ((2026 - year).coerceIn(0, 60) / 60.0) * 10.0
        } else {
            ((year - 1980).coerceIn(0, 46) / 46.0) * 8.0
        }
    }

    private fun computeRatingScore(movie: LocalMovieRecord, filters: QueryFilters): Double {
        val ratingNorm = (movie.voteAverage.coerceIn(0.0, 10.0) / 10.0)
        val voteConfidence = (ln((movie.voteCount.coerceAtLeast(0) + 1).toDouble()) / ln(2000.0)).coerceIn(0.35, 1.0)
        val raw = ratingNorm * (0.7 + 0.3 * voteConfidence) * 10.0
        return if (filters.sortPreference == SortPreference.UNDERRATED && movie.voteAverage >= 7.0) {
            (raw * 1.15).coerceAtMost(10.0)
        } else {
            raw.coerceIn(0.0, 10.0)
        }
    }

    private fun computePopularityScore(
        movie: LocalMovieRecord,
        filters: QueryFilters,
        maxPopularity: Double,
        maxVoteLog: Double
    ): Double {
        val popNorm = (movie.popularity.coerceAtLeast(0.0) / maxPopularity).coerceIn(0.0, 1.0)
        val voteNorm = (ln(movie.voteCount.coerceAtLeast(1).toDouble() + 1.0) / maxVoteLog).coerceIn(0.0, 1.0)
        return if (filters.sortPreference == SortPreference.UNDERRATED) {
            // Reward solid hidden gems (good quality with moderate mainstream hype) over mega-blockbusters
            val antiMainstream = 1.0 - (popNorm * 0.65)
            (antiMainstream * 5.0).coerceIn(0.0, 5.0)
        } else {
            ((popNorm * 0.65 + voteNorm * 0.35) * 5.0).coerceIn(0.0, 5.0)
        }
    }

    private fun underratedDiscoveryScore(movie: LocalMovieRecord, baseScore: Double): Double {
        val hiddenGemBonus = when {
            movie.voteAverage >= 7.0 && movie.popularity in 5.0..60.0 -> 20.0
            movie.voteAverage >= 6.5 && movie.popularity < 80.0 -> 12.0
            else -> 0.0
        }
        return baseScore + (movie.voteAverage * 3.0) + hiddenGemBonus
    }

    private fun buildMatchReasons(movie: LocalMovieRecord, filters: QueryFilters): List<String> = buildList {
        filters.country?.let { c ->
            if (MovieSearchEngine.matchesCountryMetadata(movie, c)) {
                add(c.canonicalName.replace("United States of America", "USA"))
            }
        }
        for (spec in filters.genreSpecs) {
            spec.displayNames.firstOrNull { name ->
                val id = com.oam.zenithmovies.assistant.data.GenreDictionary.GENRE_ID_BY_LOWER_NAME[name.lowercase()]
                id != null && id in movie.genreIds
            }?.let { add(it) }
        }
        filters.keywords.firstOrNull()?.let { kw ->
            if (MovieSearchEngine.matchesKeyword(movie, kw)) add(kw.canonicalName)
        }
        filters.actors.firstOrNull()?.let { add(it) }
        filters.directors.firstOrNull()?.let { add("Dir: $it") }
        filters.yearFilter?.let { yf ->
            if (yf.matches(movie.releaseYear)) add(movie.releaseYear?.toString() ?: yf.displayLabel)
        }
        if (filters.sortPreference == SortPreference.UNDERRATED && movie.voteAverage >= 6.5) {
            add("Hidden Gem")
        }
    }.distinct().take(3)

    private fun buildNoMatchSuggestions(movies: List<LocalMovieRecord>, filters: QueryFilters): List<String> {
        val alternatives = mutableListOf<String>()
        if (filters.yearFilter != null && MovieSearchEngine.search(movies, filters.copy(yearFilter = null)).isNotEmpty()) {
            val baseDesc = listOfNotNull(
                filters.country?.demonym,
                filters.primaryGenreNames.firstOrNull()
            ).joinToString(" ").ifBlank { "All years" }
            alternatives.add(if (baseDesc == "All years") "Remove year filter" else "$baseDesc movies")
        }
        if (filters.keywords.isNotEmpty() && MovieSearchEngine.search(movies, filters.copy(keywords = emptyList())).isNotEmpty()) {
            val baseDesc = listOfNotNull(
                filters.country?.demonym,
                filters.primaryGenreNames.firstOrNull()
            ).joinToString(" ")
            if (baseDesc.isNotBlank()) alternatives.add("$baseDesc movies")
        }
        if (filters.country != null && MovieSearchEngine.search(movies, filters.copy(country = null)).isNotEmpty()) {
            val genrePart = filters.primaryGenreNames.firstOrNull()
            if (genrePart != null) alternatives.add("All $genrePart movies")
        }
        alternatives.addAll(
            listOf("Korean Thrillers", "Psychological Thrillers", "Latest Action Movies")
        )
        return alternatives.distinct().take(4)
    }
}
