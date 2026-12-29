package com.oam.zenithmovies.assistant.domain

import com.oam.zenithmovies.assistant.data.CountryEntry
import com.oam.zenithmovies.assistant.data.DetectedGenreSpec
import com.oam.zenithmovies.assistant.data.KeywordEntry
import com.oam.zenithmovies.assistant.data.MoodProfile
import java.util.Locale

enum class PersonRoleHint {
    ANY,
    ACTOR,
    DIRECTOR
}

data class LanguageFilter(
    val isoCode: String,
    val displayName: String
)

data class QueryFilters(
    val genreSpecs: List<DetectedGenreSpec> = emptyList(),
    val country: CountryEntry? = null,
    val language: LanguageFilter? = null,
    val yearFilter: YearFilter? = null,
    val keywords: List<KeywordEntry> = emptyList(),
    val mood: MoodProfile? = null,
    val actors: List<String> = emptyList(),
    val directors: List<String> = emptyList(),
    val similarToTitle: String? = null,
    val titleQuery: String? = null,
    val personQuery: String? = null,
    val personRoleHint: PersonRoleHint = PersonRoleHint.ANY,
    val sortPreference: SortPreference = SortPreference.RELEVANCE,
    val preferLatestWhenNoSort: Boolean = false,
    val excludedGenreIds: Set<Int> = emptySet(),
    val excludedKeywords: List<KeywordEntry> = emptyList(),
    val excludedCountryIsos: Set<String> = emptySet(),
    val minVoteAverage: Double? = null,
    val maxVoteCount: Int? = null,
    val resultLimit: Int? = null,
    val actorQueries: List<String> = emptyList(),
    val isContradictoryDateRange: Boolean = false,
    val unsupportedExclusionNote: String? = null
) {
    val allGenreIds: Set<Int>
        get() = genreSpecs.flatMapTo(LinkedHashSet()) { it.genreIds }

    val primaryGenreNames: List<String>
        get() = genreSpecs.flatMap { it.displayNames }.distinct()

    val hasAnyFilter: Boolean
        get() = genreSpecs.isNotEmpty() ||
            country != null ||
            language != null ||
            yearFilter != null ||
            keywords.isNotEmpty() ||
            mood != null ||
            actors.isNotEmpty() ||
            directors.isNotEmpty() ||
            actorQueries.isNotEmpty() ||
            !similarToTitle.isNullOrBlank() ||
            !titleQuery.isNullOrBlank() ||
            !personQuery.isNullOrBlank() ||
            minVoteAverage != null ||
            maxVoteCount != null ||
            excludedGenreIds.isNotEmpty() ||
            excludedKeywords.isNotEmpty() ||
            excludedCountryIsos.isNotEmpty() ||
            sortPreference != SortPreference.RELEVANCE

    val hasContentFilter: Boolean
        get() = genreSpecs.isNotEmpty() ||
            country != null ||
            language != null ||
            yearFilter != null ||
            keywords.isNotEmpty() ||
            mood != null ||
            actors.isNotEmpty() ||
            directors.isNotEmpty() ||
            actorQueries.isNotEmpty() ||
            !similarToTitle.isNullOrBlank() ||
            !titleQuery.isNullOrBlank() ||
            !personQuery.isNullOrBlank()

    fun activeBadgeLabels(): List<String> = buildList {
        country?.let { add("${it.demonym} (${it.isoCode})") }
        language?.let { add("Lang: ${it.displayName}") }
        genreSpecs.forEach { spec ->
            add(spec.displayNames.joinToString(" / "))
        }
        keywords.forEach { add(it.canonicalName) }
        mood?.let { add("Mood: ${it.label}") }
        similarToTitle?.let { add("Like: $it") }
        titleQuery?.let { add("Title: $it") }
        yearFilter?.let { add(it.displayLabel) }
        actors.forEach { add("Cast: $it") }
        directors.forEach { add("Director: $it") }
        if (actors.isEmpty() && directors.isEmpty()) {
            actorQueries.forEach { add("Cast: $it") }
            if (actorQueries.isEmpty() && !personQuery.isNullOrBlank()) {
                val prefix = if (personRoleHint == PersonRoleHint.DIRECTOR) "Director" else "Person"
                add("$prefix: $personQuery")
            }
        }
        if (sortPreference != SortPreference.RELEVANCE) {
            add("Sort: ${sortPreference.displayLabel}")
        }
        minVoteAverage?.let { add("Rating ≥ ${String.format(Locale.US, "%.1f", it)}") }
        resultLimit?.let { add("Top $it") }
        excludedGenreIds.forEach { gid ->
            com.oam.zenithmovies.assistant.data.GenreDictionary.GENRE_NAME_BY_ID[gid]?.let { add("No $it") }
        }
        excludedKeywords.forEach { add("No ${it.canonicalName}") }
        excludedCountryIsos.forEach { iso ->
            val demonym = com.oam.zenithmovies.assistant.data.CountryDictionary.findByIso(iso)?.demonym ?: iso
            add("Not $demonym")
        }
    }
}

data class QueryParseOutput(
    val rawQuery: String,
    val normalizedQuery: String,
    val tokens: List<String>,
    val intent: QueryIntentType,
    val filters: QueryFilters,
    val unmatchedPersonHint: String? = null,
    val refersToActivePerson: Boolean = false,
    val isLoadMoreRequest: Boolean = false,
    val removeTargets: Set<RemoveFilterTarget> = emptySet(),
    val clarificationPrompt: String? = null
)

/**
 * Unified local/online movie record used by search, ranking, and UI recommendation cards.
 */
data class LocalMovieRecord(
    val id: Int,
    val title: String,
    val overview: String,
    val tagline: String,
    val posterPath: String?,
    val backdropPath: String?,
    val releaseDate: String?,
    val releaseYear: Int?,
    val voteAverage: Double,
    val voteCount: Int,
    val popularity: Double,
    val genreIds: Set<Int>,
    val genreNames: List<String>,
    val originCountryCodes: Set<String>,
    val productionCountryNames: Set<String>,
    val castNames: List<String>,
    val directorNames: List<String>,
    val originalLanguage: String?,
    val hasFullDetailsCached: Boolean
) {
    val fullPosterUrl: String?
        get() = posterPath?.let {
            if (it.startsWith("http://") || it.startsWith("https://")) it
            else "https://image.tmdb.org/t/p/w500$it"
        }

    val normalizedCastNames: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        castNames.map { it.trim().lowercase(Locale.US) }.filter { it.isNotBlank() }
    }

    val normalizedDirectorNames: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        directorNames.map { it.trim().lowercase(Locale.US) }.filter { it.isNotBlank() }
    }

    val normalizedCountryNames: Set<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        productionCountryNames.mapTo(HashSet()) { it.trim().lowercase(Locale.US) }
    }

    val searchableText: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        buildString {
            append(title.lowercase(Locale.US))
            if (tagline.isNotBlank()) {
                append(' ')
                append(tagline.lowercase(Locale.US))
            }
            if (overview.isNotBlank()) {
                append(' ')
                append(overview.lowercase(Locale.US))
            }
            if (genreNames.isNotEmpty()) {
                append(' ')
                append(genreNames.joinToString(" ").lowercase(Locale.US))
            }
        }
    }
}

data class ScoreBreakdown(
    val genrePoints: Double = 0.0,
    val countryPoints: Double = 0.0,
    val keywordPoints: Double = 0.0,
    val yearPoints: Double = 0.0,
    val ratingPoints: Double = 0.0,
    val popularityPoints: Double = 0.0
)

data class ScoredMovieRecommendation(
    val movie: LocalMovieRecord,
    val score: Double,
    val breakdown: ScoreBreakdown,
    val matchReasons: List<String>,
    val titleRankOrder: Double = score
)

data class AssistantCatalogStats(
    val totalMovies: Int = 0,
    val detailedMoviesWithCastAndCountry: Int = 0
)
