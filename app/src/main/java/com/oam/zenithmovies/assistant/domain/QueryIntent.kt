package com.oam.zenithmovies.assistant.domain

enum class QueryIntentType {
    DISCOVER,
    REFINE_FILTER,
    CHANGE_COUNTRY,
    CHANGE_GENRE,
    CHANGE_SORT,
    REMOVE_FILTER,
    LOAD_MORE,
    RESET,
    GREETING,
    HELP,
    INCOMPLETE,
    UNSUPPORTED
}

enum class RemoveFilterTarget {
    COUNTRY,
    LANGUAGE,
    GENRE,
    YEAR,
    KEYWORD,
    MOOD,
    SORT,
    PERSON,
    TITLE
}

enum class SortPreference(val displayLabel: String) {
    RELEVANCE("Best Match"),
    TOP_RATED("Top Rated"),
    MOST_POPULAR("Most Popular"),
    LATEST_RELEASE("Latest First"),
    OLDEST_RELEASE("Oldest First"),
    UNDERRATED("Underrated Gems")
}

data class YearFilter(
    val exactYear: Int? = null,
    val minYear: Int? = null,
    val maxYear: Int? = null,
    val displayLabel: String
) {
    fun matches(releaseYear: Int?): Boolean {
        if (releaseYear == null) return false
        if (exactYear != null) return releaseYear == exactYear
        if (minYear != null && releaseYear < minYear) return false
        if (maxYear != null && releaseYear > maxYear) return false
        return true
    }

    /**
     * Used as part of recommendation scoring when sorting/scoring year match (0.0..1.0).
     */
    fun closenessScore(releaseYear: Int?): Double {
        if (releaseYear == null || !matches(releaseYear)) return 0.0
        return when {
            exactYear != null -> 1.0
            minYear != null && maxYear != null -> 1.0
            minYear != null -> (0.7 + ((releaseYear - minYear).coerceIn(0, 10) * 0.03)).coerceAtMost(1.0)
            maxYear != null -> 0.85
            else -> 0.0
        }
    }
}
