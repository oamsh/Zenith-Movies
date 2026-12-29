package com.oam.zenithmovies.assistant.domain

import com.oam.zenithmovies.assistant.data.CountryEntry
import com.oam.zenithmovies.assistant.data.GenreDictionary
import com.oam.zenithmovies.assistant.data.KeywordEntry
import com.oam.zenithmovies.data.api.HeroBannerItem
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.data.api.MovieDetailsDto
import com.oam.zenithmovies.data.api.MovieDto
import com.oam.zenithmovies.data.repository.FeedCacheManager
import java.util.Locale

data class LocalMovieLibrary(
    val movies: List<LocalMovieRecord>,
    val actorLookup: Map<String, String>,
    val directorLookup: Map<String, String>
) {
    val stats: AssistantCatalogStats
        get() = AssistantCatalogStats(
            totalMovies = movies.size,
            detailedMoviesWithCastAndCountry = movies.count { it.hasFullDetailsCached }
        )
}

/**
 * Pure Kotlin local offline search & indexing engine.
 * Aggregates movie metadata already cached on disk / in memory in Zenith Movies,
 * strictly enforcing explicit filters without network requests or language-based country guessing.
 */
object MovieSearchEngine {

    fun parseYear(releaseDate: String?): Int? {
        if (releaseDate.isNullOrBlank() || releaseDate.length < 4) return null
        return releaseDate.take(4).toIntOrNull()
    }

    /**
     * Builds an immutable [LocalMovieLibrary] purely from existing offline cache snapshots.
     */
    fun buildLibraryFromSnapshot(snapshot: FeedCacheManager.OfflineCacheSnapshot): LocalMovieLibrary {
        val merged = LinkedHashMap<Int, LocalMovieRecord>()

        fun upsert(candidate: LocalMovieRecord) {
            if (candidate.id <= 0 || candidate.title.isBlank()) return
            val existing = merged[candidate.id]
            if (existing == null) {
                merged[candidate.id] = candidate
                return
            }
            merged[candidate.id] = LocalMovieRecord(
                id = candidate.id,
                title = candidate.title.ifBlank { existing.title },
                overview = if (candidate.overview.length >= existing.overview.length) candidate.overview else existing.overview,
                tagline = candidate.tagline.ifBlank { existing.tagline },
                posterPath = candidate.posterPath ?: existing.posterPath,
                backdropPath = candidate.backdropPath ?: existing.backdropPath,
                releaseDate = candidate.releaseDate?.takeIf { it.isNotBlank() } ?: existing.releaseDate,
                releaseYear = candidate.releaseYear ?: existing.releaseYear,
                voteAverage = maxOf(candidate.voteAverage, existing.voteAverage),
                voteCount = maxOf(candidate.voteCount, existing.voteCount),
                popularity = maxOf(candidate.popularity, existing.popularity),
                genreIds = (existing.genreIds + candidate.genreIds).toSet(),
                genreNames = (existing.genreNames + candidate.genreNames).distinct(),
                originCountryCodes = (existing.originCountryCodes + candidate.originCountryCodes).toSet(),
                productionCountryNames = (existing.productionCountryNames + candidate.productionCountryNames).toSet(),
                castNames = if (candidate.castNames.isNotEmpty()) candidate.castNames else existing.castNames,
                directorNames = if (candidate.directorNames.isNotEmpty()) candidate.directorNames else existing.directorNames,
                originalLanguage = candidate.originalLanguage ?: existing.originalLanguage,
                hasFullDetailsCached = existing.hasFullDetailsCached || candidate.hasFullDetailsCached
            )
        }

        fun recordFromHomeItem(item: HomeMediaItem) {
            if (item.isTv) return
            val gIds = item.safeGenreIds.toSet()
            upsert(
                LocalMovieRecord(
                    id = item.id,
                    title = item.title,
                    overview = item.overview.orEmpty(),
                    tagline = "",
                    posterPath = item.posterPath,
                    backdropPath = item.backdropPath,
                    releaseDate = item.releaseDate,
                    releaseYear = parseYear(item.releaseDate),
                    voteAverage = item.voteAverage,
                    voteCount = item.voteCount,
                    popularity = item.popularity,
                    genreIds = gIds,
                    genreNames = gIds.mapNotNull { GenreDictionary.GENRE_NAME_BY_ID[it] },
                    originCountryCodes = item.safeOriginCountry.mapTo(HashSet()) { it.trim().uppercase(Locale.US) },
                    productionCountryNames = emptySet(),
                    castNames = emptyList(),
                    directorNames = emptyList(),
                    originalLanguage = item.originalLanguage,
                    hasFullDetailsCached = false
                )
            )
        }

        fun recordFromHero(item: HeroBannerItem) {
            if (item.isTv) return
            val gIds = item.genres.orEmpty().mapTo(HashSet()) { it.id }
            val gNames = item.genres.orEmpty().map { it.name }.ifEmpty {
                gIds.mapNotNull { GenreDictionary.GENRE_NAME_BY_ID[it] }
            }
            upsert(
                LocalMovieRecord(
                    id = item.id,
                    title = item.title,
                    overview = item.overview.orEmpty(),
                    tagline = "",
                    posterPath = item.posterPath,
                    backdropPath = item.backdropPath,
                    releaseDate = item.releaseDate,
                    releaseYear = parseYear(item.releaseDate),
                    voteAverage = item.voteAverage,
                    voteCount = 0,
                    popularity = 0.0,
                    genreIds = gIds,
                    genreNames = gNames,
                    originCountryCodes = emptySet(),
                    productionCountryNames = emptySet(),
                    castNames = emptyList(),
                    directorNames = emptyList(),
                    originalLanguage = null,
                    hasFullDetailsCached = false
                )
            )
        }

        fun recordFromMovieDto(dto: MovieDto) {
            val gIds = dto.genreIds.orEmpty().toSet()
            upsert(
                LocalMovieRecord(
                    id = dto.id,
                    title = dto.title,
                    overview = dto.overview.orEmpty(),
                    tagline = "",
                    posterPath = dto.posterPath,
                    backdropPath = dto.backdropPath,
                    releaseDate = dto.releaseDate,
                    releaseYear = parseYear(dto.releaseDate),
                    voteAverage = dto.voteAverage,
                    voteCount = dto.voteCount,
                    popularity = dto.popularity,
                    genreIds = gIds,
                    genreNames = gIds.mapNotNull { GenreDictionary.GENRE_NAME_BY_ID[it] },
                    originCountryCodes = dto.originCountry.orEmpty().mapTo(HashSet()) { it.trim().uppercase(Locale.US) },
                    productionCountryNames = emptySet(),
                    castNames = emptyList(),
                    directorNames = emptyList(),
                    originalLanguage = dto.originalLanguage,
                    hasFullDetailsCached = false
                )
            )
        }

        fun recordFromDetails(details: MovieDetailsDto) {
            val gIds = details.genres.orEmpty().mapTo(HashSet()) { it.id }
            val gNames = details.genres.orEmpty().map { it.name }
            val isoCodes = LinkedHashSet<String>()
            val countryNames = LinkedHashSet<String>()

            details.originCountry.orEmpty().forEach { code ->
                val clean = code.trim().uppercase(Locale.US)
                if (clean.isNotBlank()) isoCodes.add(clean)
            }
            details.productionCountries.orEmpty().forEach { pc ->
                pc.iso31661?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotBlank() }?.let { isoCodes.add(it) }
                pc.name?.trim()?.takeIf { it.isNotBlank() }?.let { countryNames.add(it) }
            }

            val cast = details.credits?.cast.orEmpty()
                .mapNotNull { it.name.trim().takeIf { n -> n.isNotBlank() } }
                .distinct()
            val directors = details.credits?.crew.orEmpty()
                .filter { it.job.equals("Director", ignoreCase = true) }
                .mapNotNull { it.name.trim().takeIf { n -> n.isNotBlank() } }
                .distinct()

            upsert(
                LocalMovieRecord(
                    id = details.id,
                    title = details.title,
                    overview = details.overview.orEmpty(),
                    tagline = details.tagline.orEmpty(),
                    posterPath = details.posterPath,
                    backdropPath = details.backdropPath,
                    releaseDate = details.releaseDate,
                    releaseYear = parseYear(details.releaseDate),
                    voteAverage = details.voteAverage,
                    voteCount = details.voteCount,
                    popularity = details.popularity,
                    genreIds = gIds,
                    genreNames = gNames,
                    originCountryCodes = isoCodes,
                    productionCountryNames = countryNames,
                    castNames = cast,
                    directorNames = directors,
                    originalLanguage = details.originalLanguage,
                    hasFullDetailsCached = true
                )
            )

            // Index nested recommendations & similar movies already stored inside this cached details file
            details.recommendations?.results.orEmpty().forEach(::recordFromMovieDto)
            details.similar?.results.orEmpty().forEach(::recordFromMovieDto)
        }

        snapshot.homeFeeds.forEach { feed ->
            feed.featuredItems.forEach(::recordFromHero)
            feed.trendingNow.forEach(::recordFromHomeItem)
            feed.popularItems.forEach(::recordFromHomeItem)
            feed.genreItems.values.forEach { list -> list.forEach(::recordFromHomeItem) }
        }
        snapshot.pagedMovies.forEach(::recordFromMovieDto)
        snapshot.movieDetails.forEach(::recordFromDetails)

        return buildLibraryFromRecords(merged.values.toList())
    }

    fun buildLibraryFromRecords(records: List<LocalMovieRecord>): LocalMovieLibrary {
        val actorLookup = LinkedHashMap<String, String>()
        val directorLookup = LinkedHashMap<String, String>()

        for (movie in records) {
            for (actor in movie.castNames) {
                val norm = actor.trim().lowercase(Locale.US)
                if (norm.isNotBlank()) actorLookup.putIfAbsent(norm, actor)
            }
            for (director in movie.directorNames) {
                val norm = director.trim().lowercase(Locale.US)
                if (norm.isNotBlank()) directorLookup.putIfAbsent(norm, director)
            }
        }

        return LocalMovieLibrary(
            movies = records,
            actorLookup = actorLookup,
            directorLookup = directorLookup
        )
    }

    /**
     * Strictly filters local movies matching EVERY explicit constraint in [filters].
     */
    fun search(movies: List<LocalMovieRecord>, filters: QueryFilters): List<LocalMovieRecord> {
        return movies.filter { movie -> matchesAllFilters(movie, filters) }
    }

    fun matchesAllFilters(movie: LocalMovieRecord, filters: QueryFilters): Boolean {
        // 1. Genre filter
        for (spec in filters.genreSpecs) {
            val matchedSpec = if (spec.matchAllInGroup) {
                spec.genreIds.all { it in movie.genreIds }
            } else {
                spec.genreIds.any { it in movie.genreIds }
            }
            if (!matchedSpec) return false
        }

        // 2. Strict Country filter using ONLY actual stored country metadata (never language!)
        filters.country?.let { targetCountry ->
            if (!matchesCountryMetadata(movie, targetCountry)) return false
        }

        // 2b. Explicit language filter only when requested directly (e.g. "Hindi horror movies")
        filters.language?.let { lang ->
            if (!movie.originalLanguage.equals(lang.isoCode, ignoreCase = true)) return false
        }

        // 3. Release year filter
        filters.yearFilter?.let { yf ->
            if (!yf.matches(movie.releaseYear)) return false
        }

        // 4. Cast / Director filter
        if (filters.actors.isNotEmpty()) {
            val matchedActors = filters.actors.all { target ->
                val targetLow = target.trim().lowercase(Locale.US)
                movie.normalizedCastNames.any { it == targetLow }
            }
            if (!matchedActors) return false
        }
        if (filters.directors.isNotEmpty()) {
            val matchedDirectors = filters.directors.all { target ->
                val targetLow = target.trim().lowercase(Locale.US)
                movie.normalizedDirectorNames.any { it == targetLow }
            }
            if (!matchedDirectors) return false
        }

        // 5. Explicit Keyword filter
        if (filters.keywords.isNotEmpty()) {
            val matchedAllKeywords = filters.keywords.all { kw -> matchesKeyword(movie, kw) }
            if (!matchedAllKeywords) return false
        }

        // 6. Mood filter (when no stronger genre/keyword was supplied, require mood genres OR mood keyword cues)
        filters.mood?.let { mood ->
            val genreHit = movie.genreIds.any { it in mood.preferredGenreIds }
            val cueHit = mood.boostKeywords.any { cue -> movie.searchableText.contains(cue) }
            if (!genreHit && !cueHit) return false
        }

        return true
    }

    fun matchesCountryMetadata(movie: LocalMovieRecord, country: CountryEntry): Boolean {
        if (country.isoCode in movie.originCountryCodes) return true
        val canonicalLow = country.canonicalName.lowercase(Locale.US)
        if (canonicalLow in movie.normalizedCountryNames) return true
        return country.aliases.any { alias ->
            alias.length >= 4 && movie.normalizedCountryNames.any { name ->
                name == alias || name.contains(alias)
            }
        }
    }

    fun matchesKeyword(movie: LocalMovieRecord, keyword: KeywordEntry): Boolean {
        val text = movie.searchableText
        return keyword.matchTerms.any { term -> text.contains(term) }
    }
}
