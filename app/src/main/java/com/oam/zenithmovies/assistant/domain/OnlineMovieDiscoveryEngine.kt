package com.oam.zenithmovies.assistant.domain

import com.oam.zenithmovies.assistant.data.GenreDictionary
import com.oam.zenithmovies.data.api.MovieDto
import com.oam.zenithmovies.data.api.PersonSearchDto
import com.oam.zenithmovies.data.api.TmdbApiService
import com.oam.zenithmovies.data.api.TmdbPageResponse
import com.oam.zenithmovies.data.api.TmdbReleaseHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ln

data class OnlineDiscoveryOutcome(
    val result: RecommendationResult,
    val effectiveFilters: QueryFilters,
    val usedLiveNetwork: Boolean,
    val resolvedPersonName: String? = null,
    val personNotFoundHint: String? = null,
    val resolvedAnchorTitle: String? = null,
    val networkErrorMessage: String? = null,
    val hasMoreResults: Boolean = false
)

/**
 * 100% Real-Time Online TMDB Discovery Engine for Zenith Assistant (no offline cache fallback).
 * Converts structured [QueryFilters] into targeted TMDB `/discover/movie`, `/search/movie`,
 * `/search/person`, `/search/keyword`, and `/movie/{id}` calls in parallel — zero LLMs or external chatbot APIs.
 */
class OnlineMovieDiscoveryEngine(
    private val api: TmdbApiService = TmdbApiService.instance
) {
    private data class CachedPersonEntry(val person: PersonSearchDto?)

    private val keywordIdCache = ConcurrentHashMap<String, List<Int>>()
    private val personCache = ConcurrentHashMap<String, CachedPersonEntry>()

    suspend fun discover(
        filters: QueryFilters,
        unmatchedPersonHint: String? = null,
        limit: Int = 20,
        page: Int = 1,
        excludeMovieIds: Set<Int> = emptySet()
    ): OnlineDiscoveryOutcome {
        val safePage = page.coerceAtLeast(1)
        var lastError: Exception? = null
        // One automatic quick retry for transient socket/TLS hiccups
        repeat(2) { attempt ->
            try {
                return executeLiveSearch(
                    filters = filters,
                    unmatchedPersonHint = unmatchedPersonHint,
                    limit = limit,
                    page = safePage,
                    excludeMovieIds = excludeMovieIds
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: IOException) {
                lastError = e
                if (attempt == 0) delay(250L)
            } catch (e: Exception) {
                lastError = e
                return OnlineDiscoveryOutcome(
                    result = RecommendationResult(emptyList(), 0),
                    effectiveFilters = filters,
                    usedLiveNetwork = false,
                    networkErrorMessage = e.message ?: "Live TMDB lookup failed. Please try again."
                )
            }
        }
        return OnlineDiscoveryOutcome(
            result = RecommendationResult(emptyList(), 0),
            effectiveFilters = filters,
            usedLiveNetwork = false,
            networkErrorMessage = lastError?.message ?: "Unable to connect to live TMDB discovery. Check your internet connection and retry."
        )
    }

    private suspend fun executeLiveSearch(
        filters: QueryFilters,
        unmatchedPersonHint: String?,
        limit: Int,
        page: Int,
        excludeMovieIds: Set<Int>
    ): OnlineDiscoveryOutcome = coroutineScope {
        val effectiveLimit = filters.resultLimit ?: limit

        // 0. Guard contradictory release date ranges ("after 2020 before 2015")
        if (filters.isContradictoryDateRange) {
            return@coroutineScope OnlineDiscoveryOutcome(
                result = RecommendationResult(emptyList(), 0, suggestedAlternatives = listOf("Between 2015 and 2020", "Movies after 2020")),
                effectiveFilters = filters,
                usedLiveNetwork = true
            )
        }

        // 1. "Movies like <Title>" or "Something like Nolan" similarity flow
        val simTitle = filters.similarToTitle
        if (!simTitle.isNullOrBlank()) {
            val isSingleToken = !simTitle.trim().contains(' ')
            val searchPageDef = async { api.searchMovies(query = simTitle, page = 1) }
            val peopleHitsDef: kotlinx.coroutines.Deferred<List<PersonSearchDto>>? = if (isSingleToken) {
                async { runCatching { api.searchPeople(query = simTitle, page = 1).results }.getOrDefault(emptyList()) }
            } else {
                null
            }
            val searchPage = searchPageDef.await()
            val normSim = simTitle.trim().lowercase(Locale.US)
            val famousPerson = peopleHitsDef?.await()
                ?.filter { person ->
                    val pn = person.name.trim().lowercase(Locale.US)
                    pn == normSim || pn.endsWith(" $normSim") || pn.startsWith("$normSim ")
                }
                ?.sortedWith(
                    compareByDescending<PersonSearchDto> { it.name.trim().lowercase(Locale.US) == normSim }
                        .thenByDescending { it.knownForDepartment.equals("Directing", ignoreCase = true) }
                        .thenByDescending { it.popularity }
                )
                ?.firstOrNull()
            val exactMainstreamMovie = searchPage.results.any { dto ->
                normalizeTitleForComparison(dto.title) == normSim && dto.voteCount >= 500
            }
            if (famousPerson != null && !exactMainstreamMovie && (famousPerson.popularity >= 1.5 || famousPerson.knownForDepartment.equals("Directing", ignoreCase = true))) {
                val isDirector = famousPerson.knownForDepartment.equals("Directing", ignoreCase = true)
                val resp = api.discoverMoviesAssistant(
                    sortBy = "vote_average.desc",
                    page = page,
                    voteCountGte = 100,
                    withCrew = if (isDirector) famousPerson.id.toString() else null,
                    withCast = if (!isDirector) famousPerson.id.toString() else null
                )
                val recs = resp.results.filter { !it.posterPath.isNullOrBlank() }.map { dto ->
                    toLocalRecord(
                        dto = dto,
                        enforcedActorName = if (!isDirector) famousPerson.name else null,
                        enforcedDirectorName = if (isDirector) famousPerson.name else null
                    )
                }
                val personFilters = filters.copy(
                    similarToTitle = null,
                    directors = if (isDirector) listOf(famousPerson.name) else emptyList(),
                    actors = if (!isDirector) listOf(famousPerson.name) else emptyList(),
                    sortPreference = SortPreference.TOP_RATED
                )
                val ranked = RecommendationEngine.recommend(recs, personFilters, limit = effectiveLimit, excludeMovieIds = excludeMovieIds)
                return@coroutineScope OnlineDiscoveryOutcome(
                    result = ranked,
                    effectiveFilters = personFilters,
                    usedLiveNetwork = true,
                    resolvedPersonName = famousPerson.name,
                    hasMoreResults = resp.page < resp.totalPages
                )
            }

            val anchor = searchPage.results.firstOrNull { !it.posterPath.isNullOrBlank() }
                ?: searchPage.results.firstOrNull()
            if (anchor == null) {
                return@coroutineScope OnlineDiscoveryOutcome(
                    result = RecommendationResult(emptyList(), 0, suggestedAlternatives = listOf("Mind-Bending Sci-Fi", "Psychological Thrillers")),
                    effectiveFilters = filters,
                    usedLiveNetwork = true
                )
            }
            val details = api.getMovieDetails(movieId = anchor.id)
            val rawSimilar = (details.recommendations?.results.orEmpty() + details.similar?.results.orEmpty())
                .filter { !it.posterPath.isNullOrBlank() && it.id != anchor.id }
                .distinctBy { it.id }

            val relaxFilters = filters.copy(similarToTitle = null)
            val records = rawSimilar.map { dto ->
                toLocalRecord(
                    dto = dto,
                    enforcedCountryIso = filters.country?.isoCode,
                    enforcedCountryName = filters.country?.canonicalName
                )
            }.filterNot { rec -> isExcludedRecord(rec, filters) }

            val filtered = if (relaxFilters.hasAnyFilter) {
                RecommendationEngine.recommend(records, relaxFilters, limit = effectiveLimit, excludeMovieIds = excludeMovieIds)
            } else {
                RecommendationEngine.recommend(
                    records,
                    QueryFilters(sortPreference = filters.sortPreference),
                    limit = effectiveLimit,
                    excludeMovieIds = excludeMovieIds
                )
            }
            val labeled = filtered.copy(
                items = filtered.items.map { rec ->
                    rec.copy(matchReasons = (listOf("Similar to ${details.title}") + rec.matchReasons).distinct().take(3))
                }
            )
            val hasMoreSimilar = (filtered.totalMatchedCount - excludeMovieIds.size - labeled.items.size) > 0
            return@coroutineScope OnlineDiscoveryOutcome(
                result = labeled,
                effectiveFilters = filters,
                usedLiveNetwork = true,
                resolvedAnchorTitle = details.title,
                hasMoreResults = hasMoreSimilar
            )
        }

        // 2. Explicit ongoing Movie Title search (e.g. pagination or refinement on Title: Iron Man)
        val explicitTitle = filters.titleQuery
        if (!explicitTitle.isNullOrBlank()) {
            val moviePage = api.searchMovies(query = explicitTitle, page = page)
            return@coroutineScope buildTitleSearchOutcome(
                query = explicitTitle,
                moviePage = moviePage,
                filters = filters,
                limit = effectiveLimit,
                excludeMovieIds = excludeMovieIds
            )
        }

        // 3. Multi-actor ("both Brad Pitt and Leonardo DiCaprio") or single Person/Title resolution
        val resolvedMultiActors = if (filters.actorQueries.size >= 2) {
            filters.actorQueries.map { actorName ->
                async { resolvePersonCached(actorName, PersonRoleHint.ACTOR) }
            }.awaitAll().filterNotNull()
        } else {
            emptyList()
        }

        if (filters.actorQueries.size >= 2 && resolvedMultiActors.size < 2) {
            return@coroutineScope OnlineDiscoveryOutcome(
                result = RecommendationResult(emptyList(), 0, suggestedAlternatives = listOf("Leonardo DiCaprio movies", "Action movies")),
                effectiveFilters = filters,
                usedLiveNetwork = true,
                personNotFoundHint = filters.actorQueries.joinToString(" & ")
            )
        }

        val personTarget = if (resolvedMultiActors.isNotEmpty()) {
            null
        } else {
            filters.directors.firstOrNull()
                ?: filters.actors.firstOrNull()
                ?: filters.personQuery
                ?: unmatchedPersonHint
        }

        var resolvedPerson: PersonSearchDto? = null
        var resolvedIsDirector = filters.directors.isNotEmpty() || filters.personRoleHint == PersonRoleHint.DIRECTOR
        if (!personTarget.isNullOrBlank()) {
            val allowMovieTitleDisambiguation = unmatchedPersonHint == null &&
                filters.personRoleHint == PersonRoleHint.ANY &&
                filters.directors.isEmpty() &&
                filters.actors.isEmpty()

            if (allowMovieTitleDisambiguation) {
                val personDef = async { resolvePersonCached(personTarget, PersonRoleHint.ANY) }
                val moviePageDef = async { api.searchMovies(query = personTarget, page = page) }
                val candidatePerson = personDef.await()
                val moviePage = moviePageDef.await()

                if (shouldPreferMovieTitleSearch(personTarget, moviePage.results, candidatePerson)) {
                    val outcome = buildTitleSearchOutcome(
                        query = personTarget,
                        moviePage = moviePage,
                        filters = filters,
                        limit = effectiveLimit,
                        excludeMovieIds = excludeMovieIds
                    )
                    if (outcome.result.items.isNotEmpty() || candidatePerson == null) {
                        return@coroutineScope outcome
                    }
                }
                resolvedPerson = candidatePerson
            } else {
                resolvedPerson = resolvePersonCached(personTarget, filters.personRoleHint)
            }

            if (resolvedPerson == null) {
                return@coroutineScope OnlineDiscoveryOutcome(
                    result = RecommendationResult(emptyList(), 0, suggestedAlternatives = listOf("Latest Action Movies", "Korean Thrillers")),
                    effectiveFilters = filters,
                    usedLiveNetwork = true,
                    personNotFoundHint = personTarget
                )
            }
            if (filters.personRoleHint == PersonRoleHint.ANY) {
                resolvedIsDirector = resolvedPerson.knownForDepartment.equals("Directing", ignoreCase = true)
            }
        }

        // 4. Build TMDB /discover/movie query parameters cleanly
        val todayIso = TmdbReleaseHelper.currentIsoDate()
        val withGenresParam = buildTmdbGenresParam(filters)
        val countryIso = filters.country?.isoCode
        val langIso = filters.language?.isoCode

        val (dateGte, dateLte, exactYear) = resolveDateParams(filters.yearFilter, filters.sortPreference, todayIso)
        val sortByParam = resolveTmdbSortParam(filters.sortPreference)
        val withoutGenresParam = filters.excludedGenreIds.takeIf { it.isNotEmpty() }?.joinToString(",")

        val hasNarrowScope = countryIso != null || langIso != null || resolvedPerson != null || resolvedMultiActors.isNotEmpty()
        val voteCountGte = when {
            filters.maxVoteCount != null -> 15
            filters.sortPreference == SortPreference.TOP_RATED -> if (hasNarrowScope) 25 else 200
            filters.sortPreference == SortPreference.UNDERRATED -> if (hasNarrowScope || filters.keywords.isNotEmpty()) 15 else 40
            filters.sortPreference == SortPreference.LATEST_RELEASE -> if (hasNarrowScope) 5 else 20
            filters.sortPreference == SortPreference.OLDEST_RELEASE -> if (hasNarrowScope) 10 else 50
            else -> if (hasNarrowScope) 5 else 30
        }
        val voteCountLte = filters.maxVoteCount ?: if (filters.sortPreference == SortPreference.UNDERRATED) 3000 else null
        val voteAverageGte = maxOfNullable(
            filters.minVoteAverage,
            if (filters.sortPreference == SortPreference.UNDERRATED) 6.3 else null
        )

        val castIdParam = when {
            resolvedMultiActors.isNotEmpty() -> resolvedMultiActors.joinToString(",") { it.id.toString() }
            resolvedPerson != null && !resolvedIsDirector && filters.personRoleHint != PersonRoleHint.ANY -> resolvedPerson.id.toString()
            else -> null
        }
        val crewIdParam = if (resolvedPerson != null && resolvedIsDirector) {
            resolvedPerson.id.toString()
        } else null
        val peopleIdParam = if (resolvedMultiActors.isEmpty() && resolvedPerson != null && !resolvedIsDirector && filters.personRoleHint == PersonRoleHint.ANY) {
            resolvedPerson.id.toString()
        } else null

        // Resolve TMDB keyword IDs in parallel when subgenre keywords exist
        val keywordQueries = filters.keywords.map { it.canonicalName }
        val resolvedKeywordIdGroups = if (keywordQueries.isNotEmpty()) {
            keywordQueries.map { kwName ->
                async { resolveKeywordIdsCached(kwName) }
            }.awaitAll().filter { it.isNotEmpty() }
        } else {
            emptyList()
        }
        val withKeywordsParam = if (resolvedKeywordIdGroups.isNotEmpty()) {
            // Take top 2 TMDB keyword IDs per group joined by OR inside comma-separated groups, or top ID joined cleanly
            resolvedKeywordIdGroups.joinToString(",") { ids -> ids.take(2).joinToString("|") }
        } else {
            null
        }

        // Run targeted keyword query + broad fallback pages in parallel for zero false-negatives on niche regional titles
        val keywordMatchedIds = HashSet<Int>()
        val combinedDtos = LinkedHashMap<Int, MovieDto>()

        val broadPage1Def = async {
            api.discoverMoviesAssistant(
                sortBy = sortByParam,
                page = page,
                withGenres = withGenresParam,
                withoutGenres = withoutGenresParam,
                withOriginCountry = countryIso,
                withOriginalLanguage = langIso,
                primaryReleaseYear = exactYear,
                primaryReleaseDateGte = dateGte,
                primaryReleaseDateLte = dateLte,
                voteAverageGte = voteAverageGte,
                voteCountGte = voteCountGte,
                voteCountLte = voteCountLte,
                withKeywords = withKeywordsParam,
                withCast = castIdParam,
                withCrew = crewIdParam,
                withPeople = peopleIdParam
            )
        }

        val secondaryBroadDef = if (withKeywordsParam != null || countryIso != null || filters.mood != null || filters.excludedCountryIsos.isNotEmpty()) {
            async {
                api.discoverMoviesAssistant(
                    sortBy = sortByParam,
                    page = if (withKeywordsParam != null) page else page + 1,
                    withGenres = withGenresParam,
                    withoutGenres = withoutGenresParam,
                    withOriginCountry = countryIso,
                    withOriginalLanguage = langIso,
                    primaryReleaseYear = exactYear,
                    primaryReleaseDateGte = dateGte,
                    primaryReleaseDateLte = dateLte,
                    voteAverageGte = voteAverageGte,
                    voteCountGte = voteCountGte,
                    voteCountLte = voteCountLte,
                    withKeywords = null, // broader overview/tagline sweep when keywords are requested
                    withCast = castIdParam,
                    withCrew = crewIdParam,
                    withPeople = peopleIdParam
                )
            }
        } else {
            null
        }

        val tertiaryCountryExclusionDef = if (filters.excludedCountryIsos.isNotEmpty() && withKeywordsParam == null) {
            async {
                api.discoverMoviesAssistant(
                    sortBy = sortByParam,
                    page = page + 2,
                    withGenres = withGenresParam,
                    withoutGenres = withoutGenresParam,
                    withOriginCountry = countryIso,
                    withOriginalLanguage = langIso,
                    primaryReleaseYear = exactYear,
                    primaryReleaseDateGte = dateGte,
                    primaryReleaseDateLte = dateLte,
                    voteAverageGte = voteAverageGte,
                    voteCountGte = voteCountGte,
                    voteCountLte = voteCountLte,
                    withKeywords = null,
                    withCast = castIdParam,
                    withCrew = crewIdParam,
                    withPeople = peopleIdParam
                )
            }
        } else {
            null
        }

        val primaryResponse = runCatching { broadPage1Def.await() }.getOrNull()
        val primaryHits = primaryResponse?.results.orEmpty()
        primaryHits.forEach { dto ->
            if (!dto.posterPath.isNullOrBlank()) {
                combinedDtos.putIfAbsent(dto.id, dto)
                if (withKeywordsParam != null) keywordMatchedIds.add(dto.id)
            }
        }

        val secondaryResponse = secondaryBroadDef?.let { runCatching { it.await() }.getOrNull() }
        val secondaryHits = secondaryResponse?.results.orEmpty()
        if (withKeywordsParam != null) {
            // Keep secondary hits ONLY if they match local keyword terms in overview/tagline
            val recordsFromSecondary = secondaryHits.filter { !it.posterPath.isNullOrBlank() && it.id !in combinedDtos }
            for (dto in recordsFromSecondary) {
                val tempRec = toLocalRecord(
                    dto = dto,
                    enforcedCountryIso = countryIso,
                    enforcedCountryName = filters.country?.canonicalName
                )
                val kwMatchedInText = filters.keywords.all { kw -> MovieSearchEngine.matchesKeyword(tempRec, kw) }
                if (kwMatchedInText) {
                    combinedDtos[dto.id] = dto
                    keywordMatchedIds.add(dto.id)
                }
            }
        } else {
            secondaryHits.forEach { dto ->
                if (!dto.posterPath.isNullOrBlank()) combinedDtos.putIfAbsent(dto.id, dto)
            }
        }

        tertiaryCountryExclusionDef?.let { runCatching { it.await() }.getOrNull() }?.results.orEmpty().forEach { dto ->
            if (!dto.posterPath.isNullOrBlank()) combinedDtos.putIfAbsent(dto.id, dto)
        }

        // Convert to normalized LocalMovieRecord with verified TMDB metadata tags & exclusion filtering
        val canonicalPersonName = resolvedPerson?.name
        val enforcedMultiNames = resolvedMultiActors.map { it.name }
        val baseRecords = combinedDtos.values.map { dto ->
            val extraTag = if (dto.id in keywordMatchedIds && filters.keywords.isNotEmpty()) {
                filters.keywords.joinToString(" ") { it.canonicalName }
            } else {
                ""
            }
            toLocalRecord(
                dto = dto,
                enforcedCountryIso = countryIso,
                enforcedCountryName = filters.country?.canonicalName,
                enforcedActorName = if (!resolvedIsDirector) canonicalPersonName else null,
                enforcedActorNames = enforcedMultiNames,
                enforcedDirectorName = if (resolvedIsDirector) canonicalPersonName else null,
                syntheticKeywordTagline = extraTag
            )
        }

        // Verify origin countries via parallel /movie/{id} details when excludedCountryIsos ("not American") is requested
        val enrichedRecords = if (filters.excludedCountryIsos.isNotEmpty()) {
            baseRecords.take(60).map { rec ->
                async {
                    val details = runCatching { api.getMovieDetails(rec.id) }.getOrNull()
                    if (details == null) {
                        rec
                    } else {
                        val codes = (rec.originCountryCodes +
                            details.originCountry.orEmpty().map { it.trim().uppercase(Locale.US) } +
                            details.productionCountries.orEmpty().map { it.iso31661.orEmpty().trim().uppercase(Locale.US) })
                            .filter { it.isNotBlank() }
                            .toSet()
                        val names = (rec.productionCountryNames +
                            details.productionCountries.orEmpty().map { it.name.orEmpty().trim() })
                            .filter { it.isNotBlank() }
                            .toSet()
                        rec.copy(originCountryCodes = codes, productionCountryNames = names)
                    }
                }
            }.awaitAll()
        } else {
            baseRecords
        }

        val records = enrichedRecords.filterNot { rec -> isExcludedRecord(rec, filters) }

        // Apply updated canonical actor/director names on filters so badges & scoring align cleanly
        val updatedFilters = when {
            resolvedMultiActors.isNotEmpty() -> filters.copy(
                actors = resolvedMultiActors.map { it.name },
                actorQueries = emptyList(),
                personQuery = null
            )
            resolvedPerson != null -> filters.copy(
                actors = if (!resolvedIsDirector) listOf(resolvedPerson.name) else filters.actors,
                directors = if (resolvedIsDirector) listOf(resolvedPerson.name) else filters.directors,
                personQuery = null
            )
            else -> filters
        }

        val ranked = RecommendationEngine.recommend(
            movies = records,
            filters = updatedFilters,
            limit = effectiveLimit,
            excludeMovieIds = excludeMovieIds
        )
        val hasMoreRemotePages = (primaryResponse != null && primaryResponse.page < primaryResponse.totalPages) ||
            (secondaryResponse != null && secondaryResponse.page < secondaryResponse.totalPages) ||
            ((ranked.totalMatchedCount - excludeMovieIds.size - ranked.items.size) > 0)

        OnlineDiscoveryOutcome(
            result = ranked,
            effectiveFilters = updatedFilters,
            usedLiveNetwork = true,
            resolvedPersonName = canonicalPersonName,
            hasMoreResults = hasMoreRemotePages
        )
    }

    private fun maxOfNullable(a: Double?, b: Double?): Double? = when {
        a != null && b != null -> maxOf(a, b)
        a != null -> a
        else -> b
    }

    private fun isExcludedRecord(rec: LocalMovieRecord, filters: QueryFilters): Boolean {
        val hasExcludedGenre = filters.excludedGenreIds.isNotEmpty() && rec.genreIds.any { it in filters.excludedGenreIds }
        val hasExcludedKw = filters.excludedKeywords.isNotEmpty() &&
            filters.excludedKeywords.any { kw -> MovieSearchEngine.matchesKeyword(rec, kw) }
        val hasExcludedCountry = filters.excludedCountryIsos.isNotEmpty() &&
            rec.originCountryCodes.any { it in filters.excludedCountryIsos }
        return hasExcludedGenre || hasExcludedKw || hasExcludedCountry
    }

    private suspend fun resolvePersonCached(name: String, roleHint: PersonRoleHint): PersonSearchDto? {
        val cacheKey = "${roleHint.name}:${name.trim().lowercase(Locale.US)}"
        personCache[cacheKey]?.let { return it.person }
        val hits = runCatching { api.searchPeople(query = name, page = 1).results }.getOrDefault(emptyList())
        if (hits.isEmpty()) {
            personCache[cacheKey] = CachedPersonEntry(null)
            return null
        }
        val cleanTarget = name.trim().lowercase(Locale.US)
        val best = hits
            .filter { candidate ->
                val n = candidate.name.trim().lowercase(Locale.US)
                n == cleanTarget || n.contains(cleanTarget) || cleanTarget.contains(n) || candidate.popularity >= 5.0
            }
            .sortedWith(
                compareByDescending<PersonSearchDto> { it.name.trim().lowercase(Locale.US) == cleanTarget }
                    .thenByDescending {
                        when (roleHint) {
                            PersonRoleHint.DIRECTOR -> it.knownForDepartment.equals("Directing", ignoreCase = true)
                            PersonRoleHint.ACTOR -> it.knownForDepartment.equals("Acting", ignoreCase = true)
                            PersonRoleHint.ANY -> false
                        }
                    }
                    .thenByDescending { it.popularity }
            )
            .firstOrNull()

        personCache[cacheKey] = CachedPersonEntry(best)
        return best
    }

    private suspend fun resolveKeywordIdsCached(keywordName: String): List<Int> {
        val key = keywordName.trim().lowercase(Locale.US)
        keywordIdCache[key]?.let { return it }
        val primaryResults = runCatching { api.searchKeywords(query = key, page = 1).results }.getOrDefault(emptyList())
        val fallbackResults = if (primaryResults.isEmpty() && key.contains(' ')) {
            val firstWord = key.substringBefore(' ').trim()
            if (firstWord.length >= 4) {
                runCatching { api.searchKeywords(query = firstWord, page = 1).results }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }
        val combined = (primaryResults + fallbackResults).distinctBy { it.id }
        val ids = combined
            .sortedByDescending { it.name.equals(keywordName, ignoreCase = true) }
            .map { it.id }
            .take(3)
        keywordIdCache[key] = ids
        return ids
    }

    private fun buildTmdbGenresParam(filters: QueryFilters): String? {
        if (filters.genreSpecs.isNotEmpty()) {
            // Note: TMDB supports comma AND; for multi-genre disjunctions like "Detective (Mystery|Crime)" pick primary or OR
            if (filters.genreSpecs.size == 1) {
                val spec = filters.genreSpecs.first()
                return if (spec.matchAllInGroup) {
                    spec.genreIds.joinToString(",")
                } else {
                    spec.genreIds.joinToString("|")
                }
            }
            // Multiple explicit specs -> require primary genre from each (comma-separated AND)
            return filters.genreSpecs.mapNotNull { spec ->
                spec.genreIds.firstOrNull()
            }.distinct().joinToString(",").takeIf { it.isNotBlank() }
        }
        filters.mood?.let { mood ->
            return mood.preferredGenreIds.joinToString("|").takeIf { it.isNotBlank() }
        }
        return null
    }

    private fun resolveTmdbSortParam(sortPreference: SortPreference): String = when (sortPreference) {
        SortPreference.TOP_RATED -> "vote_average.desc"
        SortPreference.UNDERRATED -> "vote_average.desc"
        SortPreference.LATEST_RELEASE -> "primary_release_date.desc"
        SortPreference.OLDEST_RELEASE -> "primary_release_date.asc"
        SortPreference.MOST_POPULAR -> "popularity.desc"
        SortPreference.RELEVANCE -> "popularity.desc"
    }

    private fun resolveDateParams(
        yearFilter: YearFilter?,
        sortPreference: SortPreference,
        todayIso: String
    ): Triple<String?, String?, Int?> {
        if (yearFilter == null) {
            return if (sortPreference == SortPreference.LATEST_RELEASE) {
                Triple(null, todayIso, null)
            } else {
                Triple(null, null, null)
            }
        }
        if (yearFilter.exactYear != null) {
            return Triple(null, null, yearFilter.exactYear)
        }
        val gte = yearFilter.minYear?.let { String.format(Locale.US, "%04d-01-01", it) }
        val rawLte = yearFilter.maxYear?.let { String.format(Locale.US, "%04d-12-31", it) }
        val lte = when {
            rawLte != null && sortPreference == SortPreference.LATEST_RELEASE -> minOf(rawLte, todayIso)
            rawLte != null -> rawLte
            sortPreference == SortPreference.LATEST_RELEASE -> todayIso
            else -> null
        }
        return Triple(gte, lte, null)
    }

    private fun shouldPreferMovieTitleSearch(
        query: String,
        movieResults: List<MovieDto>,
        candidatePerson: PersonSearchDto?
    ): Boolean {
        val validMovies = movieResults.filter { !it.posterPath.isNullOrBlank() }
        if (validMovies.isEmpty()) return false
        if (candidatePerson == null) return true

        val normQuery = normalizeTitleForComparison(query)
        val normPerson = normalizeTitleForComparison(candidatePerson.name)
        val hasExactPopularPerson = normPerson == normQuery && candidatePerson.popularity >= 8.0

        val exactTitleHit = validMovies.firstOrNull { normalizeTitleForComparison(it.title) == normQuery }
        val prefixTitleHit = validMovies.firstOrNull {
            val t = normalizeTitleForComparison(it.title)
            t.startsWith("$normQuery ") || t == normQuery
        }

        if (!hasExactPopularPerson && (exactTitleHit != null || prefixTitleHit != null)) {
            return true
        }
        // Even if an obscure person has a matching name, iconic franchises/films ("Iron Man", "Joker", "Logan") win
        if (exactTitleHit != null && exactTitleHit.voteCount >= 300 && candidatePerson.popularity < (exactTitleHit.popularity * 2.0)) {
            return true
        }
        return false
    }

    private fun buildTitleSearchOutcome(
        query: String,
        moviePage: TmdbPageResponse<MovieDto>,
        filters: QueryFilters,
        limit: Int,
        excludeMovieIds: Set<Int>
    ): OnlineDiscoveryOutcome {
        val normQuery = normalizeTitleForComparison(query)
        val validHits = moviePage.results
            .filter { !it.posterPath.isNullOrBlank() && it.id !in excludeMovieIds }

        val canonicalTitle = query.trim().split(Regex("""\s+""")).joinToString(" ") { w ->
            w.replaceFirstChar { it.titlecase(Locale.US) }
        }
        val effectiveFilters = filters.copy(
            titleQuery = canonicalTitle,
            personQuery = null
        )

        val candidates = validHits.map { dto -> toLocalRecord(dto) }.filter { record ->
            val genreOk = filters.genreSpecs.isEmpty() || filters.genreSpecs.all { spec ->
                if (spec.matchAllInGroup) spec.genreIds.all { it in record.genreIds }
                else spec.genreIds.any { it in record.genreIds }
            }
            val yearOk = filters.yearFilter?.matches(record.releaseYear) ?: true
            val langOk = filters.language?.let { lang ->
                record.originalLanguage.equals(lang.isoCode, ignoreCase = true)
            } ?: true
            genreOk && yearOk && langOk
        }

        val rankedItems = candidates
            .map { rec ->
                val titleTier = computeTitleRelevanceScore(rec.title, normQuery, rec.voteCount, rec.popularity, rec.voteAverage)
                val reasons = buildList {
                    if (normalizeTitleForComparison(rec.title) == normQuery) {
                        add("Exact Title Match")
                    } else if (normalizeTitleForComparison(rec.title).startsWith(normQuery)) {
                        add("Title Match")
                    }
                    rec.releaseYear?.let { add("$it") }
                    rec.genreNames.firstOrNull()?.let { add(it) }
                }.distinct().take(3)

                ScoredMovieRecommendation(
                    movie = rec,
                    score = titleTier.coerceIn(0.0, 100.0),
                    breakdown = ScoreBreakdown(
                        genrePoints = 0.0,
                        countryPoints = 0.0,
                        keywordPoints = 30.0,
                        yearPoints = 0.0,
                        ratingPoints = (rec.voteAverage / 10.0) * 10.0,
                        popularityPoints = (ln(rec.popularity.coerceAtLeast(1.0) + 1.0) * 2.0).coerceAtMost(10.0)
                    ),
                    matchReasons = reasons,
                    titleRankOrder = titleTier
                )
            }
            .let { scored ->
                when (filters.sortPreference) {
                    SortPreference.LATEST_RELEASE -> scored.sortedByDescending { it.movie.releaseDate.orEmpty() }
                    SortPreference.OLDEST_RELEASE -> scored.sortedBy { it.movie.releaseDate ?: "9999-99-99" }
                    SortPreference.TOP_RATED -> scored.sortedWith(
                        compareByDescending<ScoredMovieRecommendation> { it.movie.voteAverage }
                            .thenByDescending { it.movie.voteCount }
                    )
                    else -> scored.sortedWith(
                        compareByDescending<ScoredMovieRecommendation> { it.titleRankOrder }
                            .thenByDescending { it.movie.voteCount }
                            .thenByDescending { it.movie.popularity }
                    )
                }
            }
            .take(limit)

        return OnlineDiscoveryOutcome(
            result = RecommendationResult(
                items = rankedItems,
                totalMatchedCount = moviePage.totalResults.coerceAtLeast(rankedItems.size)
            ),
            effectiveFilters = effectiveFilters,
            usedLiveNetwork = true,
            hasMoreResults = moviePage.page < moviePage.totalPages
        )
    }

    private fun computeTitleRelevanceScore(
        title: String,
        normQuery: String,
        voteCount: Int,
        popularity: Double,
        voteAverage: Double
    ): Double {
        val normTitle = normalizeTitleForComparison(title)
        val matchBase = when {
            normTitle == normQuery -> 75.0
            normTitle == "the $normQuery" || normTitle == "a $normQuery" -> 68.0
            normTitle.startsWith("$normQuery ") -> 62.0
            " $normTitle ".contains(" $normQuery ") -> 48.0
            normTitle.contains(normQuery) -> 35.0
            else -> 15.0
        }
        val voteBoost = (ln(voteCount.coerceAtLeast(1).toDouble() + 1.0) * 2.2).coerceAtMost(24.0)
        val ratingBoost = (voteAverage.coerceIn(0.0, 10.0) * 0.6)
        val popBoost = (ln(popularity.coerceAtLeast(1.0) + 1.0) * 0.6).coerceAtMost(5.0)
        val lowQualityExactPenalty = if (matchBase >= 68.0 && voteAverage < 5.5 && voteCount < 1000) -14.0 else 0.0
        return matchBase + voteBoost + ratingBoost + popBoost + lowQualityExactPenalty
    }

    private fun normalizeTitleForComparison(raw: String): String =
        raw.lowercase(Locale.US)
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun toLocalRecord(
        dto: MovieDto,
        enforcedCountryIso: String? = null,
        enforcedCountryName: String? = null,
        enforcedActorName: String? = null,
        enforcedActorNames: List<String> = emptyList(),
        enforcedDirectorName: String? = null,
        syntheticKeywordTagline: String = ""
    ): LocalMovieRecord {
        val gIds = dto.genreIds.orEmpty().toSet()
        val countryCodes = buildSet {
            dto.originCountry.orEmpty().forEach { c ->
                c.trim().uppercase(Locale.US).takeIf { it.isNotBlank() }?.let(::add)
            }
            enforcedCountryIso?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotBlank() }?.let(::add)
        }
        val countryNames = buildSet {
            enforcedCountryName?.takeIf { it.isNotBlank() }?.let(::add)
        }
        return LocalMovieRecord(
            id = dto.id,
            title = dto.title,
            overview = dto.overview.orEmpty(),
            tagline = syntheticKeywordTagline,
            posterPath = dto.posterPath,
            backdropPath = dto.backdropPath,
            releaseDate = dto.releaseDate,
            releaseYear = MovieSearchEngine.parseYear(dto.releaseDate),
            voteAverage = dto.voteAverage,
            voteCount = dto.voteCount,
            popularity = dto.popularity,
            genreIds = gIds,
            genreNames = gIds.mapNotNull { GenreDictionary.GENRE_NAME_BY_ID[it] },
            originCountryCodes = countryCodes,
            productionCountryNames = countryNames,
            castNames = (listOfNotNull(enforcedActorName) + enforcedActorNames).distinct(),
            directorNames = listOfNotNull(enforcedDirectorName),
            originalLanguage = dto.originalLanguage,
            hasFullDetailsCached = true
        )
    }
}
