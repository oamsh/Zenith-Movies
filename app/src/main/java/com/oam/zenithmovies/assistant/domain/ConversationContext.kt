package com.oam.zenithmovies.assistant.domain

/**
 * Maintains session-scoped in-memory conversation state so follow-up refinements
 * ("Only movies after 2020", "What about Korean movies?", "Show me the latest ones")
 * preserve active discovery criteria seamlessly without requiring repetition.
 */
class ConversationContextManager {

    private var _activeFilters: QueryFilters = QueryFilters()
    val activeFilters: QueryFilters
        get() = _activeFilters

    var lastIntent: QueryIntentType? = null
        private set

    var lastQuery: String? = null
        private set

    var currentPage: Int = 1
        private set

    private val _shownMovieIds = LinkedHashSet<Int>()
    val shownMovieIds: Set<Int>
        get() = _shownMovieIds

    val hasActiveContext: Boolean
        get() = _activeFilters.hasContentFilter

    fun applyParsedTurn(parsed: QueryParseOutput): QueryFilters {
        lastIntent = parsed.intent
        lastQuery = parsed.rawQuery

        if (parsed.intent in setOf(
                QueryIntentType.DISCOVER,
                QueryIntentType.REFINE_FILTER,
                QueryIntentType.CHANGE_COUNTRY,
                QueryIntentType.CHANGE_GENRE,
                QueryIntentType.CHANGE_SORT,
                QueryIntentType.REMOVE_FILTER,
                QueryIntentType.RESET
            )
        ) {
            currentPage = 1
            _shownMovieIds.clear()
        }

        _activeFilters = when (parsed.intent) {
            QueryIntentType.RESET -> QueryFilters()

            QueryIntentType.REMOVE_FILTER -> {
                var updated = _activeFilters
                parsed.removeTargets.forEach { target ->
                    updated = when (target) {
                        RemoveFilterTarget.COUNTRY -> updated.copy(country = null)
                        RemoveFilterTarget.LANGUAGE -> updated.copy(language = null)
                        RemoveFilterTarget.GENRE -> updated.copy(genreSpecs = emptyList())
                        RemoveFilterTarget.YEAR -> updated.copy(yearFilter = null)
                        RemoveFilterTarget.KEYWORD -> updated.copy(keywords = emptyList())
                        RemoveFilterTarget.MOOD -> updated.copy(mood = null)
                        RemoveFilterTarget.SORT -> updated.copy(sortPreference = SortPreference.RELEVANCE)
                        RemoveFilterTarget.PERSON -> updated.copy(
                            actors = emptyList(),
                            directors = emptyList(),
                            actorQueries = emptyList(),
                            personQuery = null
                        )
                        RemoveFilterTarget.TITLE -> updated.copy(titleQuery = null, similarToTitle = null)
                    }
                }
                updated
            }

            QueryIntentType.LOAD_MORE -> {
                currentPage += 1
                _activeFilters
            }

            QueryIntentType.GREETING,
            QueryIntentType.HELP,
            QueryIntentType.INCOMPLETE,
            QueryIntentType.UNSUPPORTED -> _activeFilters

            QueryIntentType.CHANGE_SORT -> _activeFilters.copy(
                sortPreference = parsed.filters.sortPreference,
                preferLatestWhenNoSort = parsed.filters.preferLatestWhenNoSort,
                resultLimit = parsed.filters.resultLimit ?: _activeFilters.resultLimit
            )

            QueryIntentType.CHANGE_COUNTRY -> _activeFilters.copy(
                country = parsed.filters.country ?: _activeFilters.country,
                yearFilter = parsed.filters.yearFilter ?: _activeFilters.yearFilter,
                keywords = if (parsed.filters.keywords.isNotEmpty()) parsed.filters.keywords else _activeFilters.keywords,
                sortPreference = if (parsed.filters.sortPreference != SortPreference.RELEVANCE) {
                    parsed.filters.sortPreference
                } else {
                    _activeFilters.sortPreference
                }
            )

            QueryIntentType.CHANGE_GENRE -> _activeFilters.copy(
                genreSpecs = if (parsed.filters.genreSpecs.isNotEmpty()) parsed.filters.genreSpecs else _activeFilters.genreSpecs,
                yearFilter = parsed.filters.yearFilter ?: _activeFilters.yearFilter,
                sortPreference = if (parsed.filters.sortPreference != SortPreference.RELEVANCE) {
                    parsed.filters.sortPreference
                } else {
                    _activeFilters.sortPreference
                }
            )

            QueryIntentType.REFINE_FILTER -> {
                val replaceGenreForPronounSwitch = parsed.refersToActivePerson &&
                    !parsed.normalizedQuery.contains(" also ") &&
                    parsed.filters.genreSpecs.isNotEmpty() &&
                    _activeFilters.genreSpecs.isNotEmpty()
                val mergedGenres = when {
                    parsed.filters.genreSpecs.isEmpty() -> _activeFilters.genreSpecs
                    replaceGenreForPronounSwitch -> parsed.filters.genreSpecs
                    else -> (_activeFilters.genreSpecs + parsed.filters.genreSpecs).distinctBy { it.genreIds }
                }
                val mergedKeywords = if (parsed.filters.keywords.isNotEmpty()) {
                    (_activeFilters.keywords + parsed.filters.keywords).distinctBy { it.canonicalName }
                } else {
                    _activeFilters.keywords
                }
                val mergedActors = if (parsed.filters.actors.isNotEmpty()) {
                    (_activeFilters.actors + parsed.filters.actors).distinct()
                } else {
                    _activeFilters.actors
                }
                val mergedDirectors = if (parsed.filters.directors.isNotEmpty()) {
                    (_activeFilters.directors + parsed.filters.directors).distinct()
                } else {
                    _activeFilters.directors
                }
                val mergedActorQueries = if (parsed.filters.actorQueries.isNotEmpty()) {
                    (_activeFilters.actorQueries + parsed.filters.actorQueries).distinct()
                } else {
                    _activeFilters.actorQueries
                }
                val mergedExcludedGenres = (_activeFilters.excludedGenreIds + parsed.filters.excludedGenreIds).toSet()
                val mergedExcludedKeywords = (_activeFilters.excludedKeywords + parsed.filters.excludedKeywords).distinctBy { it.canonicalName }
                val mergedExcludedCountries = (_activeFilters.excludedCountryIsos + parsed.filters.excludedCountryIsos).toSet()
                _activeFilters.copy(
                    genreSpecs = mergedGenres,
                    country = parsed.filters.country ?: _activeFilters.country,
                    language = parsed.filters.language ?: _activeFilters.language,
                    yearFilter = parsed.filters.yearFilter ?: _activeFilters.yearFilter,
                    keywords = mergedKeywords,
                    mood = parsed.filters.mood ?: _activeFilters.mood,
                    actors = mergedActors,
                    directors = mergedDirectors,
                    actorQueries = mergedActorQueries,
                    titleQuery = parsed.filters.titleQuery ?: _activeFilters.titleQuery,
                    personQuery = parsed.filters.personQuery ?: _activeFilters.personQuery,
                    personRoleHint = if (parsed.filters.personQuery != null) parsed.filters.personRoleHint else _activeFilters.personRoleHint,
                    similarToTitle = parsed.filters.similarToTitle ?: _activeFilters.similarToTitle,
                    excludedGenreIds = mergedExcludedGenres,
                    excludedKeywords = mergedExcludedKeywords,
                    excludedCountryIsos = mergedExcludedCountries,
                    minVoteAverage = parsed.filters.minVoteAverage ?: _activeFilters.minVoteAverage,
                    maxVoteCount = parsed.filters.maxVoteCount ?: _activeFilters.maxVoteCount,
                    resultLimit = parsed.filters.resultLimit ?: _activeFilters.resultLimit,
                    isContradictoryDateRange = parsed.filters.isContradictoryDateRange,
                    sortPreference = if (parsed.filters.sortPreference != SortPreference.RELEVANCE) {
                        parsed.filters.sortPreference
                    } else {
                        _activeFilters.sortPreference
                    }
                )
            }

            QueryIntentType.DISCOVER -> parsed.filters
        }

        return _activeFilters
    }

    fun syncResolvedFilters(updated: QueryFilters) {
        _activeFilters = updated
    }

    fun recordShownMovies(ids: Collection<Int>) {
        _shownMovieIds.addAll(ids)
    }

    fun updateFiltersDirectly(updated: QueryFilters) {
        _activeFilters = updated
        currentPage = 1
        _shownMovieIds.clear()
    }

    fun reset() {
        _activeFilters = QueryFilters()
        lastIntent = null
        lastQuery = null
        currentPage = 1
        _shownMovieIds.clear()
    }
}
