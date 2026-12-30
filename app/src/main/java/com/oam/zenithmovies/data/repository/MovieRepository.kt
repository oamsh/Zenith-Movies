package com.oam.zenithmovies.data.repository

import android.util.Log
import com.oam.zenithmovies.data.api.HeroBannerItem
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.data.api.MovieDto
import com.oam.zenithmovies.data.api.MovieDetailsDto
import com.oam.zenithmovies.data.api.PersonSearchDto
import com.oam.zenithmovies.data.api.SearchGenreOption
import com.oam.zenithmovies.data.api.TmdbApiService
import com.oam.zenithmovies.data.api.TvDetailsDto
import com.oam.zenithmovies.data.api.TvDto
import com.oam.zenithmovies.data.api.TvSeasonDetailsDto
import com.oam.zenithmovies.data.api.toHeroBannerItem
import com.oam.zenithmovies.data.api.toHomeMediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

class MovieRepository(
    private val api: TmdbApiService = TmdbApiService.instance
) {
    private val TAG = "MovieRepository"

    private fun activeRegionKey(): String = ContentRegionManager.effectiveRegionFlow.value

    private fun activeCountryOrNull(): String? = ContentRegionManager.getEffectiveCountryCode()

    private suspend fun discoverRegionalMoviesWithFallback(
        country: String,
        page: Int,
        genreId: Int? = null,
        recentMonths: Int? = null,
        minVotes: Int = 5
    ): List<MovieDto> {
        val cutoff = recentMonths?.let { ContentRegionManager.recentDateCutoff(it) }
        val primary = runCatching {
            api.discoverMovies(
                page = page,
                genreId = genreId,
                region = country,
                withOriginCountry = country,
                primaryReleaseDateGte = cutoff,
                voteCountGte = minVotes
            ).results.filter { !it.posterPath.isNullOrBlank() }
        }.getOrDefault(emptyList())

        if (primary.size >= 5 || page > 1) return primary

        // Fallback for smaller markets or niche genres: check watch_region / relaxed vote threshold
        val relaxedOrigin = runCatching {
            api.discoverMovies(
                page = page,
                genreId = genreId,
                withOriginCountry = country,
                voteCountGte = 0
            ).results.filter { !it.posterPath.isNullOrBlank() }
        }.getOrDefault(emptyList())

        if (relaxedOrigin.size >= 5) return (primary + relaxedOrigin).distinctBy { it.id }

        val watchRegionFallback = runCatching {
            api.discoverMovies(
                page = page,
                genreId = genreId,
                region = country,
                watchRegion = country,
                primaryReleaseDateGte = cutoff,
                voteCountGte = minVotes
            ).results.filter { !it.posterPath.isNullOrBlank() }
        }.getOrDefault(emptyList())

        return (primary + relaxedOrigin + watchRegionFallback).distinctBy { it.id }
    }

    private suspend fun discoverRegionalTvWithFallback(
        country: String,
        page: Int,
        genreId: Int? = null,
        recentMonths: Int? = null,
        minVotes: Int = 3
    ): List<TvDto> {
        val cutoff = recentMonths?.let { ContentRegionManager.recentDateCutoff(it) }
        val primary = runCatching {
            api.discoverTv(
                page = page,
                genreId = genreId,
                withOriginCountry = country,
                firstAirDateGte = cutoff,
                voteCountGte = minVotes
            ).results.filter { !it.posterPath.isNullOrBlank() }
        }.getOrDefault(emptyList())

        if (primary.size >= 5 || page > 1) return primary

        val relaxedOrigin = runCatching {
            api.discoverTv(
                page = page,
                genreId = genreId,
                withOriginCountry = country,
                voteCountGte = 0
            ).results.filter { !it.posterPath.isNullOrBlank() }
        }.getOrDefault(emptyList())

        if (relaxedOrigin.size >= 5) return (primary + relaxedOrigin).distinctBy { it.id }

        val watchRegionFallback = runCatching {
            api.discoverTv(
                page = page,
                genreId = genreId,
                watchRegion = country,
                firstAirDateGte = cutoff,
                voteCountGte = minVotes
            ).results.filter { !it.posterPath.isNullOrBlank() }
        }.getOrDefault(emptyList())

        return (primary + relaxedOrigin + watchRegionFallback).distinctBy { it.id }
    }

    companion object {
        /**
         * Maps each Home Movie genre ID to its closest TMDB TV genre ID and starting page offset
         * so adjacent shelves never show identical duplicate series.
         */
        internal fun tvGenreMappingForHome(homeGenreId: Int): Pair<Int, Int> = when (homeGenreId) {
            28 -> 10759 to 1    // Action -> TV Action & Adventure (page 1)
            27 -> 9648 to 2     // Horror & Suspense -> TV Mystery / Suspense (offset page 2)
            878 -> 10765 to 1   // Science Fiction -> TV Sci-Fi & Fantasy (page 1)
            53 -> 80 to 1       // Thrillers & Crime -> TV Crime (page 1)
            35 -> 35 to 1       // Comedy & Laughs -> TV Comedy (page 1)
            10749 -> 18 to 2    // Romance & Drama -> TV Drama (offset page 2)
            12 -> 10759 to 2    // Action & Adventure -> TV Action & Adventure (offset page 2)
            16 -> 16 to 1       // Animation & Anime -> TV Animation (page 1)
            18 -> 18 to 1       // Critically Acclaimed Drama -> TV Drama (page 1)
            9648 -> 9648 to 1   // Mystery & Whodunit -> TV Mystery (page 1)
            else -> homeGenreId to 1
        }
    }

    private suspend fun <T> fetchBlendedShelf(
        limit: Int,
        pageOffset: Int = 1,
        regionalFetcher: suspend (country: String, page: Int) -> List<T>,
        globalFetcher: suspend (page: Int) -> List<T>,
        cacheFallback: () -> List<T>?,
        idSelector: (T) -> Int
    ): Result<List<T>> = withContext(Dispatchers.IO) {
        runCatching {
            try {
                val country = activeCountryOrNull()
                val p1 = pageOffset.coerceAtLeast(1)
                val p2 = p1 + 1
                val p3 = p1 + 2
                val blended = coroutineScope {
                    if (country == null) {
                        val g1 = async { runCatching { globalFetcher(p1) }.getOrDefault(emptyList()) }
                        val g2 = async { runCatching { globalFetcher(p2) }.getOrDefault(emptyList()) }
                        val g3 = async { runCatching { globalFetcher(p3) }.getOrDefault(emptyList()) }
                        val globalAll = g1.await() + g2.await() + g3.await()
                        ContentRegionManager.blendRegionalAndGlobal(
                            regionalItems = emptyList(),
                            globalItems = globalAll,
                            targetCount = limit,
                            isRegionalMode = false,
                            idSelector = idSelector
                        )
                    } else {
                        val r1 = async { runCatching { regionalFetcher(country, p1) }.getOrDefault(emptyList()) }
                        val r2 = async { runCatching { regionalFetcher(country, p2) }.getOrDefault(emptyList()) }
                        val r3 = async { runCatching { regionalFetcher(country, p3) }.getOrDefault(emptyList()) }
                        val g1 = async { runCatching { globalFetcher(p1) }.getOrDefault(emptyList()) }
                        val g2 = async { runCatching { globalFetcher(p2) }.getOrDefault(emptyList()) }
                        val regionalAll = r1.await() + r2.await() + r3.await()
                        val globalAll = g1.await() + g2.await()
                        ContentRegionManager.blendRegionalAndGlobal(
                            regionalItems = regionalAll,
                            globalItems = globalAll,
                            targetCount = limit,
                            isRegionalMode = true,
                            idSelector = idSelector
                        )
                    }
                }
                if (blended.isNotEmpty()) blended else throw IllegalStateException("Empty shelf list from network")
            } catch (e: Exception) {
                val cached = cacheFallback()
                if (!cached.isNullOrEmpty()) {
                    Log.d(TAG, "Serving ${cached.size} shelf items from offline cache (region=${activeRegionKey()})")
                    cached.take(limit)
                } else throw e
            }
        }
    }

    private fun HomeMediaItem.toFallbackMovieDto(): MovieDto = MovieDto(
        id = id,
        title = title,
        overview = overview,
        posterPath = posterPath,
        backdropPath = backdropPath,
        releaseDate = releaseDate,
        voteAverage = voteAverage,
        voteCount = voteCount,
        genreIds = genreIds,
        originalLanguage = originalLanguage,
        originCountry = originCountry,
        popularity = popularity
    )

    suspend fun getHeroFeaturedMedia(): Result<List<HeroBannerItem>> = withContext(Dispatchers.IO) {
        runCatching {
            try {
                val country = activeCountryOrNull()
                val imageLangs = ContentRegionManager.getIncludeImageLanguage()

                val (candidateLists, regionalIdSets) = coroutineScope {
                    val globalMoviesDef = async {
                        runCatching { api.getTrendingMovies(page = 1).results }.getOrDefault(emptyList())
                            .filter { !it.backdropPath.isNullOrBlank() }
                            .take(6)
                    }
                    val globalTvDef = async {
                        runCatching { api.getTrendingTv(page = 1).results }.getOrDefault(emptyList())
                            .filter { !it.backdropPath.isNullOrBlank() }
                            .take(6)
                    }
                    val regMoviesDef = async {
                        if (country == null) emptyList()
                        else discoverRegionalMoviesWithFallback(
                            country = country,
                            page = 1,
                            genreId = null,
                            recentMonths = 14,
                            minVotes = 20
                        ).filter { !it.backdropPath.isNullOrBlank() }.take(6)
                    }
                    val regTvDef = async {
                        if (country == null) emptyList()
                        else discoverRegionalTvWithFallback(
                            country = country,
                            page = 1,
                            genreId = null,
                            recentMonths = null,
                            minVotes = 3
                        ).filter { !it.backdropPath.isNullOrBlank() }.take(6)
                    }

                    val regMovies = regMoviesDef.await()
                    val globMovies = globalMoviesDef.await()
                    val regTv = regTvDef.await()
                    val globTv = globalTvDef.await()

                    val blendedMovies = ContentRegionManager.blendRegionalAndGlobal(
                        regionalItems = regMovies,
                        globalItems = globMovies,
                        targetCount = 5,
                        isRegionalMode = country != null,
                        idSelector = { it.id }
                    )
                    val blendedTv = ContentRegionManager.blendRegionalAndGlobal(
                        regionalItems = regTv,
                        globalItems = globTv,
                        targetCount = 5,
                        isRegionalMode = country != null,
                        idSelector = { it.id }
                    )
                    (blendedMovies to blendedTv) to (regMovies.map { it.id }.toSet() to regTv.map { it.id }.toSet())
                }

                val (mCandidates, tCandidates) = candidateLists
                val (rMovieSet, rTvSet) = regionalIdSets

                val (heroMovies, heroTv) = coroutineScope {
                    val moviesJob = async {
                        mCandidates.map { movie ->
                            async {
                                FeedCacheManager.getMovieDetailsIfFresh(movie.id)?.let { return@async it.toHeroBannerItem() }
                                runCatching {
                                    val details = api.getMovieDetails(
                                        movieId = movie.id,
                                        includeImageLanguage = imageLangs
                                    )
                                    FeedCacheManager.saveMovieDetails(details)
                                    details.toHeroBannerItem()
                                }.getOrDefault(
                                    FeedCacheManager.getMovieDetails(movie.id)?.toHeroBannerItem()
                                        ?: HeroBannerItem(
                                            id = movie.id,
                                            title = movie.title,
                                            overview = movie.overview,
                                            posterPath = movie.posterPath,
                                            backdropPath = movie.backdropPath,
                                            logoUrl = null,
                                            releaseDate = movie.releaseDate,
                                            voteAverage = movie.voteAverage,
                                            runtimeMinutes = 138,
                                            isTv = false
                                        )
                                )
                            }
                        }.awaitAll()
                    }
                    val tvJob = async {
                        tCandidates.map { tv ->
                            async {
                                FeedCacheManager.getTvDetailsIfFresh(tv.id)?.let { return@async it.toHeroBannerItem() }
                                runCatching {
                                    val details = api.getTvDetails(
                                        tvId = tv.id,
                                        includeImageLanguage = imageLangs
                                    )
                                    FeedCacheManager.saveTvDetails(details)
                                    details.toHeroBannerItem()
                                }.getOrDefault(
                                    FeedCacheManager.getTvDetails(tv.id)?.toHeroBannerItem()
                                        ?: HeroBannerItem(
                                            id = tv.id,
                                            title = tv.name,
                                            overview = tv.overview,
                                            posterPath = tv.posterPath,
                                            backdropPath = tv.backdropPath,
                                            logoUrl = null,
                                            releaseDate = tv.firstAirDate,
                                            voteAverage = tv.voteAverage,
                                            isTv = true
                                        )
                                )
                            }
                        }.awaitAll()
                    }

                    val detailedMovies = moviesJob.await()
                    val detailedTv = tvJob.await()

                    val orderedMovies = if (country == null) {
                        detailedMovies.sortedByDescending { !it.logoUrl.isNullOrBlank() }.take(3)
                    } else {
                        val (regM, globM) = detailedMovies.partition { it.id in rMovieSet }
                        ContentRegionManager.blendRegionalAndGlobal(
                            regionalItems = regM.sortedByDescending { !it.logoUrl.isNullOrBlank() },
                            globalItems = globM.sortedByDescending { !it.logoUrl.isNullOrBlank() },
                            targetCount = 3,
                            isRegionalMode = true,
                            idSelector = { it.id }
                        )
                    }

                    val orderedTv = if (country == null) {
                        detailedTv.sortedByDescending { !it.logoUrl.isNullOrBlank() }.take(3)
                    } else {
                        val (regT, globT) = detailedTv.partition { it.id in rTvSet }
                        ContentRegionManager.blendRegionalAndGlobal(
                            regionalItems = regT.sortedByDescending { !it.logoUrl.isNullOrBlank() },
                            globalItems = globT.sortedByDescending { !it.logoUrl.isNullOrBlank() },
                            targetCount = 3,
                            isRegionalMode = true,
                            idSelector = { it.id }
                        )
                    }

                    orderedMovies to orderedTv
                }

                val result = ContentRegionManager.blendMoviesAndTvFiftyFifty(
                    movies = heroMovies,
                    tvShows = heroTv,
                    targetCount = 6,
                    keySelector = { it.uniqueKey }
                )

                if (result.isNotEmpty()) result else throw IllegalStateException("Empty hero list from network")
            } catch (e: Exception) {
                val cached = FeedCacheManager.getHomeFeed(activeRegionKey())?.featuredItems
                if (!cached.isNullOrEmpty()) {
                    Log.d(TAG, "Serving ${cached.size} hero featured items from offline cache")
                    cached
                } else throw e
            }
        }
    }

    suspend fun getTrendingMixed(limit: Int = 50): Result<List<HomeMediaItem>> = withContext(Dispatchers.IO) {
        runCatching {
            try {
                val (moviesRes, tvRes) = coroutineScope {
                    val m = async { getTrendingMovies(limit) }
                    val t = async { getTrendingTv(limit) }
                    m.await() to t.await()
                }
                val blended = ContentRegionManager.blendMoviesAndTvFiftyFifty(
                    movies = moviesRes.getOrDefault(emptyList()).map { it.toHomeMediaItem() },
                    tvShows = tvRes.getOrDefault(emptyList()).map { it.toHomeMediaItem() },
                    targetCount = limit,
                    keySelector = { it.uniqueKey }
                )
                if (blended.isNotEmpty()) blended else throw IllegalStateException("Empty mixed trending list")
            } catch (e: Exception) {
                val cached = FeedCacheManager.getHomeFeed(activeRegionKey())?.trendingNow
                if (!cached.isNullOrEmpty()) cached.take(limit) else throw e
            }
        }
    }

    suspend fun getPopularMixed(limit: Int = 60): Result<List<HomeMediaItem>> = withContext(Dispatchers.IO) {
        runCatching {
            try {
                val (moviesRes, tvRes) = coroutineScope {
                    val m = async { getPopularMovies(limit) }
                    val t = async { getPopularTv(limit) }
                    m.await() to t.await()
                }
                val blended = ContentRegionManager.blendMoviesAndTvFiftyFifty(
                    movies = moviesRes.getOrDefault(emptyList()).map { it.toHomeMediaItem() },
                    tvShows = tvRes.getOrDefault(emptyList()).map { it.toHomeMediaItem() },
                    targetCount = limit,
                    keySelector = { it.uniqueKey }
                )
                if (blended.isNotEmpty()) blended else throw IllegalStateException("Empty mixed popular list")
            } catch (e: Exception) {
                val cached = FeedCacheManager.getHomeFeed(activeRegionKey())?.popularItems
                if (!cached.isNullOrEmpty()) cached.take(limit) else throw e
            }
        }
    }

    suspend fun getMixedByGenre(homeGenreId: Int, limit: Int = 50): Result<List<HomeMediaItem>> = withContext(Dispatchers.IO) {
        runCatching {
            try {
                val (tvGenreId, tvPageOffset) = tvGenreMappingForHome(homeGenreId)
                val (moviesRes, tvRes) = coroutineScope {
                    val m = async { getMoviesByGenre(homeGenreId, limit) }
                    val t = async { getTvByGenre(tvGenreId, limit, pageOffset = tvPageOffset) }
                    m.await() to t.await()
                }
                val blended = ContentRegionManager.blendMoviesAndTvFiftyFifty(
                    movies = moviesRes.getOrDefault(emptyList()).map { it.toHomeMediaItem() },
                    tvShows = tvRes.getOrDefault(emptyList()).map { it.toHomeMediaItem() },
                    targetCount = limit,
                    keySelector = { it.uniqueKey }
                )
                if (blended.isNotEmpty()) blended else throw IllegalStateException("Empty mixed genre $homeGenreId")
            } catch (e: Exception) {
                val cached = FeedCacheManager.getHomeFeed(activeRegionKey())?.genreItems?.get(homeGenreId)
                if (!cached.isNullOrEmpty()) cached.take(limit) else throw e
            }
        }
    }

    suspend fun getTrendingMovies(limit: Int = 50): Result<List<MovieDto>> = fetchBlendedShelf(
        limit = limit,
        regionalFetcher = { country, page ->
            discoverRegionalMoviesWithFallback(
                country = country,
                page = page,
                genreId = null,
                recentMonths = 18,
                minVotes = 10
            )
        },
        globalFetcher = { page ->
            api.getTrendingMovies(page = page).results.filter { !it.posterPath.isNullOrBlank() }
        },
        cacheFallback = {
            FeedCacheManager.getHomeFeed(activeRegionKey())?.trendingNow
                ?.filter { !it.isTv }?.map { it.toFallbackMovieDto() }
        },
        idSelector = { it.id }
    )

    suspend fun getPopularMovies(limit: Int = 59): Result<List<MovieDto>> = fetchBlendedShelf(
        limit = limit,
        regionalFetcher = { country, page ->
            discoverRegionalMoviesWithFallback(
                country = country,
                page = page,
                genreId = null,
                recentMonths = null,
                minVotes = 15
            )
        },
        globalFetcher = { page ->
            api.getPopularMovies(page = page, region = activeCountryOrNull()).results
                .filter { !it.posterPath.isNullOrBlank() }
        },
        cacheFallback = {
            FeedCacheManager.getHomeFeed(activeRegionKey())?.popularItems
                ?.filter { !it.isTv }?.map { it.toFallbackMovieDto() }
        },
        idSelector = { it.id }
    )

    suspend fun getMoviesByGenre(genreId: Int, limit: Int = 50): Result<List<MovieDto>> = fetchBlendedShelf(
        limit = limit,
        regionalFetcher = { country, page ->
            discoverRegionalMoviesWithFallback(
                country = country,
                page = page,
                genreId = genreId,
                recentMonths = null,
                minVotes = 5
            )
        },
        globalFetcher = { page ->
            api.discoverMoviesByGenre(genreId = genreId, page = page).results
                .filter { !it.posterPath.isNullOrBlank() }
        },
        cacheFallback = {
            FeedCacheManager.getHomeFeed(activeRegionKey())?.genreItems?.get(genreId)
                ?.filter { !it.isTv }?.map { it.toFallbackMovieDto() }
        },
        idSelector = { it.id }
    )

    suspend fun getTrendingTv(limit: Int = 50): Result<List<TvDto>> = fetchBlendedShelf(
        limit = limit,
        regionalFetcher = { country, page ->
            // Omit firstAirDateGte so multi-season trending shows like Panchayat qualify for new seasons
            discoverRegionalTvWithFallback(
                country = country,
                page = page,
                genreId = null,
                recentMonths = null,
                minVotes = 3
            )
        },
        globalFetcher = { page ->
            api.getTrendingTv(page = page).results.filter { !it.posterPath.isNullOrBlank() }
        },
        cacheFallback = { FeedCacheManager.getTvFeed(activeRegionKey())?.trendingTv },
        idSelector = { it.id }
    )

    suspend fun getPopularTv(limit: Int = 50): Result<List<TvDto>> = fetchBlendedShelf(
        limit = limit,
        regionalFetcher = { country, page ->
            discoverRegionalTvWithFallback(
                country = country,
                page = page,
                genreId = null,
                recentMonths = null,
                minVotes = 5
            )
        },
        globalFetcher = { page ->
            api.getPopularTv(page = page).results.filter { !it.posterPath.isNullOrBlank() }
        },
        cacheFallback = { FeedCacheManager.getTvFeed(activeRegionKey())?.popularTv },
        idSelector = { it.id }
    )

    suspend fun getTvByGenre(genreId: Int, limit: Int = 50, pageOffset: Int = 1): Result<List<TvDto>> = fetchBlendedShelf(
        limit = limit,
        pageOffset = pageOffset,
        regionalFetcher = { country, page ->
            discoverRegionalTvWithFallback(
                country = country,
                page = page,
                genreId = genreId,
                recentMonths = null,
                minVotes = 2
            )
        },
        globalFetcher = { page ->
            api.discoverTvByGenre(genreId = genreId, page = page).results
                .filter { !it.posterPath.isNullOrBlank() }
        },
        cacheFallback = { FeedCacheManager.getTvFeed(activeRegionKey())?.genreTv?.get(genreId) },
        idSelector = { it.id }
    )

    private suspend fun <T> fetchPagedBlended(
        genreId: Int,
        page: Int,
        pageSize: Int,
        regionalFetcher: suspend (country: String, tmdbPage: Int) -> List<T>,
        globalFetcher: suspend (tmdbPage: Int) -> List<T>,
        saveToCache: (regionKey: String, genreId: Int, page: Int, items: List<T>) -> Unit,
        getFromCache: (regionKey: String, genreId: Int, page: Int) -> List<T>?,
        idSelector: (T) -> Int
    ): Result<List<T>> = withContext(Dispatchers.IO) {
        val regionKey = activeRegionKey()
        val country = activeCountryOrNull()
        val anyNetworkSuccess = java.util.concurrent.atomic.AtomicBoolean(false)
        val lastFetchError = java.util.concurrent.atomic.AtomicReference<Exception?>(null)

        suspend fun safePageFetch(tmdbPage: Int, block: suspend (Int) -> List<T>): List<T> {
            if (tmdbPage > 500) {
                anyNetworkSuccess.set(true)
                return emptyList()
            }
            return try {
                val items = block(tmdbPage)
                anyNetworkSuccess.set(true)
                items
            } catch (e: Exception) {
                lastFetchError.compareAndSet(null, e)
                emptyList()
            }
        }

        runCatching {
            try {
                val result = coroutineScope {
                    if (country == null) {
                        val startIndex = (page - 1) * pageSize
                        val firstTmdbPage = (startIndex / 20) + 1
                        val secondTmdbPage = firstTmdbPage + 1
                        val p1 = async { safePageFetch(firstTmdbPage) { globalFetcher(it) } }
                        val p2 = async { safePageFetch(secondTmdbPage) { globalFetcher(it) } }
                        val combined = (p1.await() + p2.await()).distinctBy(idSelector)
                        val localOffset = startIndex % 20
                        combined.drop(localOffset).take(pageSize)
                    } else {
                        val regionalPerPage = kotlin.math.round(pageSize * ContentRegionManager.DEFAULT_REGIONAL_RATIO).toInt()
                        val globalPerPage = pageSize - regionalPerPage

                        val rStart = (page - 1) * regionalPerPage
                        val rTmdb1 = (rStart / 20) + 1
                        val rTmdb2 = rTmdb1 + 1
                        val rOffset = rStart % 20

                        val gStart = (page - 1) * globalPerPage
                        val gTmdb1 = (gStart / 20) + 1
                        val gTmdb2 = gTmdb1 + 1
                        val gOffset = gStart % 20

                        val rp1 = async { safePageFetch(rTmdb1) { regionalFetcher(country, it) } }
                        val rp2 = async { safePageFetch(rTmdb2) { regionalFetcher(country, it) } }
                        val gp1 = async { safePageFetch(gTmdb1) { globalFetcher(it) } }
                        val gp2 = async { safePageFetch(gTmdb2) { globalFetcher(it) } }

                        val rPool = (rp1.await() + rp2.await()).distinctBy(idSelector).drop(rOffset)
                        val gPool = (gp1.await() + gp2.await()).distinctBy(idSelector).drop(gOffset)

                        ContentRegionManager.blendRegionalAndGlobal(
                            regionalItems = rPool,
                            globalItems = gPool,
                            targetCount = pageSize,
                            isRegionalMode = true,
                            idSelector = idSelector
                        )
                    }
                }
                when {
                    result.isNotEmpty() -> {
                        saveToCache(regionKey, genreId, page, result)
                        result
                    }
                    anyNetworkSuccess.get() -> emptyList()
                    else -> throw (lastFetchError.get() ?: IllegalStateException("Empty paged list from network"))
                }
            } catch (e: Exception) {
                val cached = getFromCache(regionKey, genreId, page)
                if (!cached.isNullOrEmpty()) cached else throw e
            }
        }
    }

    suspend fun getMoviesPaged(genreId: Int, page: Int, pageSize: Int = 30): Result<List<MovieDto>> =
        fetchPagedBlended(
            genreId = genreId,
            page = page,
            pageSize = pageSize,
            regionalFetcher = { country, tmdbP ->
                when (genreId) {
                    0, -2 -> discoverRegionalMoviesWithFallback(country, tmdbP, genreId = null, recentMonths = null, minVotes = 10)
                    -1 -> discoverRegionalMoviesWithFallback(country, tmdbP, genreId = null, recentMonths = 18, minVotes = 10)
                    else -> discoverRegionalMoviesWithFallback(country, tmdbP, genreId = genreId, recentMonths = null, minVotes = 5)
                }
            },
            globalFetcher = { tmdbP ->
                when (genreId) {
                    0, -2 -> api.getPopularMovies(page = tmdbP, region = activeCountryOrNull()).results
                    -1 -> api.getTrendingMovies(page = tmdbP).results
                    else -> api.discoverMoviesByGenre(genreId = genreId, page = tmdbP).results
                }.filter { !it.posterPath.isNullOrBlank() }
            },
            saveToCache = { rKey, gId, p, items -> FeedCacheManager.savePagedMovies(gId, p, items, rKey) },
            getFromCache = { rKey, gId, p -> FeedCacheManager.getPagedMovies(gId, p, rKey) },
            idSelector = { it.id }
        )

    suspend fun getTvPaged(genreId: Int, page: Int, pageSize: Int = 30): Result<List<TvDto>> =
        fetchPagedBlended(
            genreId = genreId,
            page = page,
            pageSize = pageSize,
            regionalFetcher = { country, tmdbP ->
                when (genreId) {
                    0, -2 -> discoverRegionalTvWithFallback(country, tmdbP, genreId = null, recentMonths = null, minVotes = 5)
                    -1 -> discoverRegionalTvWithFallback(country, tmdbP, genreId = null, recentMonths = 18, minVotes = 3)
                    else -> discoverRegionalTvWithFallback(country, tmdbP, genreId = genreId, recentMonths = null, minVotes = 2)
                }
            },
            globalFetcher = { tmdbP ->
                when (genreId) {
                    0, -2 -> api.getPopularTv(page = tmdbP).results
                    -1 -> api.getTrendingTv(page = tmdbP).results
                    else -> api.discoverTvByGenre(genreId = genreId, page = tmdbP).results
                }.filter { !it.posterPath.isNullOrBlank() }
            },
            saveToCache = { rKey, gId, p, items -> FeedCacheManager.savePagedTv(gId, p, items, rKey) },
            getFromCache = { rKey, gId, p -> FeedCacheManager.getPagedTv(gId, p, rKey) },
            idSelector = { it.id }
        )

    suspend fun searchMovies(query: String): Result<List<MovieDto>> = withContext(Dispatchers.IO) {
        runCatching {
            api.searchMovies(query = query).results
        }
    }

    suspend fun searchTv(query: String): Result<List<TvDto>> = withContext(Dispatchers.IO) {
        runCatching {
            api.searchTv(query = query).results
        }
    }

    suspend fun searchArtists(query: String): Result<List<PersonSearchDto>> = withContext(Dispatchers.IO) {
        runCatching {
            api.searchPeople(query = query).results
                .filter { !it.name.isBlank() && (!it.profilePath.isNullOrBlank() || !it.knownFor.isNullOrEmpty()) }
                .sortedByDescending { it.popularity }
                .take(8)
        }
    }

    suspend fun getArtistFilmography(personId: Int): Result<List<HomeMediaItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val credits = api.getPersonCombinedCredits(personId = personId)
            val combined = (credits.cast.orEmpty() + credits.crew.orEmpty().filter {
                it.job.equals("Director", ignoreCase = true) ||
                    it.job.equals("Writer", ignoreCase = true) ||
                    it.job.equals("Creator", ignoreCase = true)
            })
            val dedup = LinkedHashMap<String, Pair<Double, HomeMediaItem>>()
            combined
                .sortedByDescending { it.popularity + (it.voteCount * 0.05) }
                .forEach { credit ->
                    val item = credit.toHomeMediaItem() ?: return@forEach
                    if (!dedup.containsKey(item.uniqueKey)) {
                        dedup[item.uniqueKey] = credit.popularity to item
                    }
                }
            dedup.values.map { it.second }.take(60)
        }
    }

    suspend fun discoverByGenre(genre: SearchGenreOption): Result<List<HomeMediaItem>> = withContext(Dispatchers.IO) {
        runCatching {
            coroutineScope {
                val moviesDef = async {
                    genre.movieGenreId?.let { id ->
                        runCatching { api.discoverMoviesByGenre(genreId = id, page = 1).results }.getOrDefault(emptyList())
                            .map { it.toHomeMediaItem() }
                    }.orEmpty()
                }
                val tvDef = async {
                    genre.tvGenreId?.let { id ->
                        runCatching { api.discoverTvByGenre(genreId = id, page = 1).results }.getOrDefault(emptyList())
                            .map { it.toHomeMediaItem() }
                    }.orEmpty()
                }
                val movies = moviesDef.await()
                val tv = tvDef.await()
                val blended = mutableListOf<HomeMediaItem>()
                val maxLen = maxOf(movies.size, tv.size)
                for (i in 0 until maxLen) {
                    movies.getOrNull(i)?.let { blended.add(it) }
                    tv.getOrNull(i)?.let { blended.add(it) }
                }
                blended.distinctBy { it.uniqueKey }
            }
        }
    }

    fun getCachedMoviesPaged(genreId: Int, page: Int): List<MovieDto>? {
        FeedCacheManager.getPagedMovies(genreId, page, activeRegionKey())
            ?.takeIf { it.isNotEmpty() }
            ?.let { return it }
        if (page == 1) {
            val home = FeedCacheManager.getHomeFeed(activeRegionKey()) ?: return null
            val source = when (genreId) {
                -1 -> home.trendingNow
                0, -2 -> (home.popularItems + home.trendingNow)
                else -> home.genreItems[genreId].orEmpty()
            }
            val seeded = source.asSequence()
                .filter { !it.isTv && !it.posterPath.isNullOrBlank() }
                .distinctBy { it.id }
                .take(30)
                .map {
                    MovieDto(
                        id = it.id,
                        title = it.title,
                        overview = it.overview,
                        posterPath = it.posterPath,
                        backdropPath = it.backdropPath,
                        releaseDate = it.releaseDate,
                        voteAverage = it.voteAverage,
                        voteCount = it.voteCount,
                        genreIds = it.genreIds,
                        originalLanguage = it.originalLanguage,
                        originCountry = it.originCountry,
                        popularity = it.popularity
                    )
                }
                .toList()
            if (seeded.isNotEmpty()) return seeded
        }
        return null
    }

    fun getCachedTvPaged(genreId: Int, page: Int): List<TvDto>? {
        FeedCacheManager.getPagedTv(genreId, page, activeRegionKey())
            ?.takeIf { it.isNotEmpty() }
            ?.let { return it }
        if (page == 1) {
            val home = FeedCacheManager.getHomeFeed(activeRegionKey()) ?: return null
            val source = when (genreId) {
                -1 -> home.trendingNow
                0, -2 -> (home.popularItems + home.trendingNow)
                else -> home.genreItems[genreId].orEmpty()
            }
            val seeded = source.asSequence()
                .filter { it.isTv && !it.posterPath.isNullOrBlank() }
                .distinctBy { it.id }
                .take(30)
                .map {
                    TvDto(
                        id = it.id,
                        name = it.title,
                        overview = it.overview,
                        posterPath = it.posterPath,
                        backdropPath = it.backdropPath,
                        firstAirDate = it.releaseDate,
                        voteAverage = it.voteAverage,
                        voteCount = it.voteCount,
                        genreIds = it.genreIds,
                        originalLanguage = it.originalLanguage,
                        originCountry = it.originCountry,
                        popularity = it.popularity
                    )
                }
                .toList()
            if (seeded.isNotEmpty()) return seeded
        }
        return null
    }

    fun getInstantMovieDetailsSeed(movieId: Int): MovieDetailsDto? {
        FeedCacheManager.getMovieDetails(movieId)?.let { return it }
        val fromFeed = FeedCacheManager.findMovieInCachedFeed(movieId) ?: return null
        val resolvedGenres = fromFeed.genreIds.orEmpty().mapNotNull { gId ->
            com.oam.zenithmovies.assistant.data.GenreDictionary.GENRE_NAME_BY_ID[gId]?.let { gName ->
                com.oam.zenithmovies.data.api.GenreDto(id = gId, name = gName)
            }
        }.takeIf { it.isNotEmpty() }
        return MovieDetailsDto(
            id = fromFeed.id,
            title = fromFeed.title,
            overview = fromFeed.overview,
            posterPath = fromFeed.posterPath,
            backdropPath = fromFeed.backdropPath,
            releaseDate = fromFeed.releaseDate,
            voteAverage = fromFeed.voteAverage,
            runtime = null,
            tagline = null,
            originalLanguage = fromFeed.originalLanguage,
            originCountry = fromFeed.originCountry,
            voteCount = fromFeed.voteCount,
            popularity = fromFeed.popularity,
            genres = resolvedGenres
        )
    }

    fun getInstantTvDetailsSeed(tvId: Int): TvDetailsDto? {
        FeedCacheManager.getTvDetails(tvId)?.let { return it }
        val fromFeed = FeedCacheManager.findTvInCachedFeed(tvId) ?: return null
        val resolvedGenres = fromFeed.genreIds.orEmpty().mapNotNull { gId ->
            com.oam.zenithmovies.assistant.data.GenreDictionary.GENRE_NAME_BY_ID[gId]?.let { gName ->
                com.oam.zenithmovies.data.api.GenreDto(id = gId, name = gName)
            }
        }.takeIf { it.isNotEmpty() }
        return TvDetailsDto(
            id = fromFeed.id,
            name = fromFeed.name,
            overview = fromFeed.overview,
            posterPath = fromFeed.posterPath,
            backdropPath = fromFeed.backdropPath,
            firstAirDate = fromFeed.firstAirDate,
            voteAverage = fromFeed.voteAverage,
            genres = resolvedGenres,
            originalLanguage = fromFeed.originalLanguage,
            originCountry = fromFeed.originCountry,
            voteCount = fromFeed.voteCount,
            popularity = fromFeed.popularity,
            seasons = listOf(
                com.oam.zenithmovies.data.api.TvSeasonSummaryDto(
                    id = 1,
                    seasonNumber = 1,
                    name = "Season 1",
                    episodeCount = 10
                )
            )
        )
    }

    suspend fun getMovieDetails(movieId: Int): Result<MovieDetailsDto> = withContext(Dispatchers.IO) {
        runCatching {
            FeedCacheManager.getMovieDetailsIfFresh(movieId)?.let { return@runCatching it }
            try {
                val details = api.getMovieDetails(
                    movieId = movieId,
                    includeImageLanguage = ContentRegionManager.getIncludeImageLanguage()
                )
                FeedCacheManager.saveMovieDetails(details)
                details
            } catch (e: Exception) {
                val cached = FeedCacheManager.getMovieDetails(movieId)
                if (cached != null) {
                    Log.d(TAG, "Serving movie details for $movieId from offline cache")
                    cached
                } else {
                    getInstantMovieDetailsSeed(movieId) ?: throw e
                }
            }
        }
    }

    suspend fun getTvDetails(tvId: Int): Result<TvDetailsDto> = withContext(Dispatchers.IO) {
        runCatching {
            FeedCacheManager.getTvDetailsIfFresh(tvId)?.let { return@runCatching it }
            try {
                val details = api.getTvDetails(
                    tvId = tvId,
                    includeImageLanguage = ContentRegionManager.getIncludeImageLanguage()
                )
                FeedCacheManager.saveTvDetails(details)
                details
            } catch (e: Exception) {
                val cached = FeedCacheManager.getTvDetails(tvId)
                if (cached != null) {
                    Log.d(TAG, "Serving TV details for $tvId from offline cache")
                    cached
                } else {
                    getInstantTvDetailsSeed(tvId) ?: throw e
                }
            }
        }
    }

    suspend fun getTvSeasonDetails(tvId: Int, seasonNumber: Int): Result<TvSeasonDetailsDto> = withContext(Dispatchers.IO) {
        runCatching {
            FeedCacheManager.getTvSeasonDetails(tvId, seasonNumber)
                ?.takeIf { !it.episodes.isNullOrEmpty() }
                ?.let { return@runCatching it }
            try {
                val details = api.getTvSeasonDetails(tvId = tvId, seasonNumber = seasonNumber)
                FeedCacheManager.saveTvSeasonDetails(tvId, seasonNumber, details)
                details
            } catch (e: Exception) {
                val cached = FeedCacheManager.getTvSeasonDetails(tvId, seasonNumber)
                if (cached != null) {
                    Log.d(TAG, "Serving TV season details for $tvId S$seasonNumber from offline cache")
                    cached
                } else throw e
            }
        }
    }

    /**
     * Retrieves culturally/linguistically relevant similar Titles (e.g. Hindi Indian web series for
     * Panchayat -> Gullak, Kota Factory, Aspirants) rather than relying solely on TMDB's coarse global
     * genre-tag `similar` endpoint that surfaces unrelated 1970s US/UK sitcoms.
     */
    suspend fun findSmartSimilarSeeds(
        anchorId: Int,
        isTv: Boolean,
        genreIds: List<Int>,
        originalLanguage: String?,
        originCountries: List<String>,
        releaseDate: String?,
        tmdbRecommendations: List<HomeMediaItem>,
        tmdbSimilar: List<HomeMediaItem>
    ): List<HomeMediaItem> = withContext(Dispatchers.IO) {
        val anchorLang = originalLanguage?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        val inferredCountry = originCountries.firstOrNull()?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
            ?: when (anchorLang) {
                "hi", "ta", "te", "ml", "kn", "mr", "bn", "pa" -> "IN"
                "ko" -> "KR"
                "ja" -> "JP"
                "es" -> "ES"
                "fr" -> "FR"
                else -> null
            }
        val anchorYear = releaseDate?.take(4)?.toIntOrNull()
        val dateCutoff = when {
            anchorYear == null -> "2008-01-01"
            anchorYear >= 2012 -> "2010-01-01"
            anchorYear >= 2000 -> "1998-01-01"
            else -> null
        }

        val excludedNonScriptedGenres = setOf(10763, 10764, 10767) // News, Reality, Talk
        val anchorHasNonScripted = genreIds.any { it in excludedNonScriptedGenres }

        fun matchesScriptedType(item: HomeMediaItem): Boolean {
            if (anchorHasNonScripted) return true
            return item.safeGenreIds.none { it in excludedNonScriptedGenres }
        }

        fun matchesEra(item: HomeMediaItem): Boolean {
            if (anchorYear == null || anchorYear < 2005) return true
            val y = item.releaseDate?.take(4)?.toIntOrNull() ?: return true
            return y >= 2000
        }

        fun matchesLanguageOrCountry(item: HomeMediaItem): Boolean {
            if (anchorLang != null && item.originalLanguage.equals(anchorLang, ignoreCase = true)) return true
            if (inferredCountry != null && item.safeOriginCountry.any { it.equals(inferredCountry, ignoreCase = true) }) return true
            return false
        }

        // Fetch regional + genre discovery from TMDB directly for the anchor language/country
        val discovered = if (anchorLang != null || inferredCountry != null) {
            runCatching {
                coroutineScope {
                    val primaryGenre = genreIds.firstOrNull { it !in excludedNonScriptedGenres } ?: genreIds.firstOrNull()
                    val secondaryGenre = genreIds.drop(1).firstOrNull { it !in excludedNonScriptedGenres && it != primaryGenre }

                    if (isTv) {
                        val p1 = async {
                            runCatching {
                                api.discoverTv(
                                    page = 1,
                                    genreId = primaryGenre,
                                    withOriginCountry = inferredCountry,
                                    withOriginalLanguage = anchorLang,
                                    firstAirDateGte = dateCutoff,
                                    voteCountGte = 3
                                ).results
                            }.getOrDefault(emptyList())
                        }
                        val p2 = async {
                            if (secondaryGenre == null) emptyList()
                            else runCatching {
                                api.discoverTv(
                                    page = 1,
                                    genreId = secondaryGenre,
                                    withOriginCountry = inferredCountry,
                                    withOriginalLanguage = anchorLang,
                                    firstAirDateGte = dateCutoff,
                                    voteCountGte = 3
                                ).results
                            }.getOrDefault(emptyList())
                        }
                        (p1.await() + p2.await()).distinctBy { it.id }.map { it.toHomeMediaItem() }
                    } else {
                        val p1 = async {
                            runCatching {
                                api.discoverMovies(
                                    page = 1,
                                    genreId = primaryGenre,
                                    withOriginCountry = inferredCountry,
                                    withOriginalLanguage = anchorLang,
                                    primaryReleaseDateGte = dateCutoff,
                                    voteCountGte = 5
                                ).results
                            }.getOrDefault(emptyList())
                        }
                        val p2 = async {
                            if (secondaryGenre == null) emptyList()
                            else runCatching {
                                api.discoverMovies(
                                    page = 1,
                                    genreId = secondaryGenre,
                                    withOriginCountry = inferredCountry,
                                    withOriginalLanguage = anchorLang,
                                    primaryReleaseDateGte = dateCutoff,
                                    voteCountGte = 5
                                ).results
                            }.getOrDefault(emptyList())
                        }
                        (p1.await() + p2.await()).distinctBy { it.id }.map { it.toHomeMediaItem() }
                    }
                }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val anchorGenreSet = genreIds.toSet()
        val isNonEnglish = anchorLang != null && anchorLang != "en"

        // Priority 1: Collaborative TMDB recommendations matching language/country
        val sameLangRecs = tmdbRecommendations.filter {
            it.id != anchorId && !it.posterPath.isNullOrBlank() &&
                matchesScriptedType(it) && matchesEra(it) && matchesLanguageOrCountry(it)
        }
        // Priority 2: Discovered same-language/same-country shows ranked by genre overlap + rating
        val rankedDiscovered = discovered
            .filter {
                it.id != anchorId && !it.posterPath.isNullOrBlank() && matchesScriptedType(it)
            }
            .sortedByDescending { cand ->
                val gOverlap = cand.safeGenreIds.count { it in anchorGenreSet }
                (gOverlap * 10.0) + cand.voteAverage
            }
        // Priority 3: Similar items matching language/country (strictly excluding random foreign sitcoms)
        val sameLangSimilar = tmdbSimilar.filter {
            it.id != anchorId && !it.posterPath.isNullOrBlank() &&
                matchesScriptedType(it) && matchesEra(it) &&
                (!isNonEnglish || matchesLanguageOrCountry(it))
        }
        // Priority 4 (only if pool still sparse): clean modern collaborative recommendations
        val fallbackRecs = if ((sameLangRecs.size + rankedDiscovered.size + sameLangSimilar.size) < 6) {
            tmdbRecommendations.filter {
                it.id != anchorId && !it.posterPath.isNullOrBlank() && matchesScriptedType(it) && matchesEra(it)
            }
        } else {
            emptyList()
        }

        (sameLangRecs + rankedDiscovered + sameLangSimilar + fallbackRecs)
            .distinctBy { it.uniqueKey }
            .take(18)
    }
}
