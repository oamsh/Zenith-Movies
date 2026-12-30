package com.oam.zenithmovies.data.repository

import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.oam.zenithmovies.ZenithApp
import com.oam.zenithmovies.data.api.HeroBannerItem
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.data.api.MovieDetailsDto
import com.oam.zenithmovies.data.api.MovieDto
import com.oam.zenithmovies.data.api.TvDetailsDto
import com.oam.zenithmovies.data.api.TvDto
import com.oam.zenithmovies.data.api.TvSeasonDetailsDto
import java.io.File
import java.util.concurrent.ConcurrentHashMap

const val HOME_FEED_SCHEMA_VERSION = 2

data class CachedHomeFeed(
    val featuredItems: List<HeroBannerItem> = emptyList(),
    val trendingNow: List<HomeMediaItem> = emptyList(),
    val popularItems: List<HomeMediaItem> = emptyList(),
    val genreItems: Map<Int, List<HomeMediaItem>> = emptyMap(),
    val regionCode: String = "US",
    val schemaVersion: Int = HOME_FEED_SCHEMA_VERSION,
    val timestamp: Long = System.currentTimeMillis()
)

data class CachedTvFeed(
    val trendingTv: List<TvDto> = emptyList(),
    val popularTv: List<TvDto> = emptyList(),
    val genreTv: Map<Int, List<TvDto>> = emptyMap(),
    val regionCode: String = "US",
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * High-speed two-tier (Memory + Persistent Disk) feed and metadata cache manager.
 *
 * Modeled after Vega's MMKV / offline catalog architecture:
 * 1. Instantly serves cached feeds (< 10ms) on app launch so UI is never blank.
 * 2. Caches posters and movie/TV metadata to disk so users can browse full catalogs completely offline.
 * 3. Gracefully preserves cached content whenever internet connectivity is unavailable.
 */
object FeedCacheManager {
    private const val TAG = "FeedCacheManager"
    private const val CACHE_DIR_NAME = "zenith_feed_cache"
    private const val HOME_FEED_FILE = "home_feed_cache.json"
    private const val TV_FEED_FILE = "tv_feed_cache.json"

    private val gson = Gson()

    // Tier 1: In-Memory cache for instantaneous < 5ms access during session (keyed by region)
    private val inMemoryHomeFeeds = ConcurrentHashMap<String, CachedHomeFeed>()
    private val inMemoryTvFeeds = ConcurrentHashMap<String, CachedTvFeed>()
    private val memoryMovieDetailCache = ConcurrentHashMap<Int, MovieDetailsDto>()
    private val memoryTvDetailCache = ConcurrentHashMap<Int, TvDetailsDto>()
    private val memoryTvSeasonCache = ConcurrentHashMap<String, TvSeasonDetailsDto>()
    private val memoryPagedMoviesCache = ConcurrentHashMap<String, List<MovieDto>>()
    private val memoryPagedTvCache = ConcurrentHashMap<String, List<TvDto>>()
    private val memoryAssistantMovies = ConcurrentHashMap<Int, MovieDto>()
    private val memoryQuickMovies = ConcurrentHashMap<Int, MovieDto>()
    private val memoryQuickTvShows = ConcurrentHashMap<Int, TvDto>()
    private val movieDetailsSavedAt = ConcurrentHashMap<Int, Long>()
    private val tvDetailsSavedAt = ConcurrentHashMap<Int, Long>()
    private const val DETAILS_CACHE_TTL_MS = 6L * 60L * 60L * 1000L

    fun cacheAssistantMovies(movies: List<MovieDto>) {
        movies.forEach { m ->
            if (m.id > 0) {
                memoryAssistantMovies[m.id] = m
                memoryQuickMovies[m.id] = m
            }
        }
    }

    fun cacheQuickMovies(movies: List<MovieDto>) {
        movies.forEach { m ->
            if (m.id > 0 && !m.posterPath.isNullOrBlank()) {
                memoryQuickMovies[m.id] = m
            }
        }
    }

    fun cacheQuickTvShows(shows: List<TvDto>) {
        shows.forEach { t ->
            if (t.id > 0 && !t.posterPath.isNullOrBlank()) {
                memoryQuickTvShows[t.id] = t
            }
        }
    }

    fun cacheQuickMediaItems(items: List<HomeMediaItem>) {
        items.forEach { item ->
            if (item.id <= 0 || item.posterPath.isNullOrBlank()) return@forEach
            if (item.isTv) {
                memoryQuickTvShows[item.id] = TvDto(
                    id = item.id,
                    name = item.title,
                    overview = item.overview,
                    posterPath = item.posterPath,
                    backdropPath = item.backdropPath,
                    firstAirDate = item.releaseDate,
                    voteAverage = item.voteAverage,
                    voteCount = item.voteCount,
                    genreIds = item.genreIds,
                    originalLanguage = item.originalLanguage,
                    originCountry = item.originCountry,
                    popularity = item.popularity
                )
            } else {
                memoryQuickMovies[item.id] = MovieDto(
                    id = item.id,
                    title = item.title,
                    overview = item.overview,
                    posterPath = item.posterPath,
                    backdropPath = item.backdropPath,
                    releaseDate = item.releaseDate,
                    voteAverage = item.voteAverage,
                    voteCount = item.voteCount,
                    genreIds = item.genreIds,
                    originalLanguage = item.originalLanguage,
                    originCountry = item.originCountry,
                    popularity = item.popularity
                )
            }
        }
    }

    internal fun sanitizeRegionKey(regionCode: String): String {
        val cleaned = regionCode.trim().uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
        return cleaned.ifEmpty { "GLOBAL" }
    }

    internal fun homeFeedFileName(regionCode: String): String =
        "home_feed_${sanitizeRegionKey(regionCode)}.json"

    internal fun tvFeedFileName(regionCode: String): String =
        "tv_feed_${sanitizeRegionKey(regionCode)}.json"

    internal fun pagedCacheKey(regionCode: String, genreId: Int, page: Int): String =
        "${sanitizeRegionKey(regionCode)}_${genreId}_${page}"

    fun clearRegionCatalogCaches() {
        inMemoryHomeFeeds.clear()
        inMemoryTvFeeds.clear()
        memoryPagedMoviesCache.clear()
        memoryPagedTvCache.clear()
    }

    private fun getCacheDir(): File? {
        return try {
            val context = ZenithApp.instance
            val dir = File(context.filesDir, CACHE_DIR_NAME)
            if (!dir.exists()) dir.mkdirs()
            dir
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get cache dir: ${e.message}")
            null
        }
    }

    private fun writeAtomically(file: File, content: String) {
        try {
            val parent = file.parentFile ?: return
            if (!parent.exists()) parent.mkdirs()
            val temp = File(parent, "${file.name}.tmp")
            temp.writeText(content)
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error writing cache file ${file.name}: ${e.message}")
        }
    }

    // ==========================================
    // 1. HOME FEED CACHE
    // ==========================================

    fun saveHomeFeed(feed: CachedHomeFeed) {
        val regionKey = sanitizeRegionKey(feed.regionCode)
        inMemoryHomeFeeds[regionKey] = feed
        try {
            val dir = getCacheDir() ?: return
            val file = File(dir, homeFeedFileName(regionKey))
            writeAtomically(file, gson.toJson(feed))
            Log.d(TAG, "Persisted home feed [$regionKey] to disk: ${feed.trendingNow.size} trending, ${feed.popularItems.size} popular")
        } catch (e: Exception) {
            Log.w(TAG, "Failed saving home feed: ${e.message}")
        }
    }

    fun getHomeFeed(regionCode: String = ContentRegionManager.effectiveRegionFlow.value): CachedHomeFeed? {
        val regionKey = sanitizeRegionKey(regionCode)
        inMemoryHomeFeeds[regionKey]?.let { return it }
        return try {
            val dir = getCacheDir() ?: return null
            val file = File(dir, homeFeedFileName(regionKey))
            if (file.exists()) {
                val json = file.readText()
                if (json.isNotBlank()) {
                    val feed = gson.fromJson(json, CachedHomeFeed::class.java)
                    if (feed != null && feed.schemaVersion >= HOME_FEED_SCHEMA_VERSION) {
                        inMemoryHomeFeeds[regionKey] = feed
                        feed
                    } else null
                } else null
            } else null
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading home feed cache: ${e.message}")
            null
        }
    }

    // ==========================================
    // 2. TV FEED CACHE
    // ==========================================

    fun saveTvFeed(feed: CachedTvFeed) {
        val regionKey = sanitizeRegionKey(feed.regionCode)
        inMemoryTvFeeds[regionKey] = feed
        try {
            val dir = getCacheDir() ?: return
            val file = File(dir, tvFeedFileName(regionKey))
            writeAtomically(file, gson.toJson(feed))
        } catch (e: Exception) {
            Log.w(TAG, "Failed saving tv feed: ${e.message}")
        }
    }

    fun getTvFeed(regionCode: String = ContentRegionManager.effectiveRegionFlow.value): CachedTvFeed? {
        val regionKey = sanitizeRegionKey(regionCode)
        inMemoryTvFeeds[regionKey]?.let { return it }
        return try {
            val dir = getCacheDir() ?: return null
            val file = File(dir, tvFeedFileName(regionKey))
            if (file.exists()) {
                val json = file.readText()
                if (json.isNotBlank()) {
                    val feed = gson.fromJson(json, CachedTvFeed::class.java)
                    inMemoryTvFeeds[regionKey] = feed
                    feed
                } else null
            } else null
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading tv feed cache: ${e.message}")
            null
        }
    }

    // ==========================================
    // 3. MOVIE DETAILS CACHE
    // ==========================================

    fun saveMovieDetails(details: MovieDetailsDto) {
        memoryMovieDetailCache[details.id] = details
        movieDetailsSavedAt[details.id] = System.currentTimeMillis()
        details.recommendations?.results?.let { cacheQuickMovies(it) }
        details.similar?.results?.let { cacheQuickMovies(it) }
        try {
            val dir = getCacheDir() ?: return
            val file = File(dir, "movie_${details.id}.json")
            writeAtomically(file, gson.toJson(details))
        } catch (e: Exception) {
            Log.w(TAG, "Failed saving movie details for ${details.id}: ${e.message}")
        }
    }

    fun getMovieDetailsIfFresh(movieId: Int): MovieDetailsDto? {
        val now = System.currentTimeMillis()
        memoryMovieDetailCache[movieId]?.let { cached ->
            val savedAt = movieDetailsSavedAt[movieId] ?: 0L
            if (savedAt > 0L && (now - savedAt) <= DETAILS_CACHE_TTL_MS && cached.credits != null) {
                return cached
            }
        }
        return try {
            val dir = getCacheDir() ?: return null
            val file = File(dir, "movie_${movieId}.json")
            if (!file.exists()) return null
            val modTime = file.lastModified()
            if (modTime <= 0L || (now - modTime) > DETAILS_CACHE_TTL_MS) return null
            val json = file.readText()
            if (json.isBlank()) return null
            val details = gson.fromJson(json, MovieDetailsDto::class.java) ?: return null
            if (details.credits == null) return null
            memoryMovieDetailCache[movieId] = details
            movieDetailsSavedAt[movieId] = modTime
            details
        } catch (_: Exception) {
            null
        }
    }

    fun getMovieDetails(movieId: Int): MovieDetailsDto? {
        memoryMovieDetailCache[movieId]?.let { return it }
        return try {
            val dir = getCacheDir() ?: return null
            val file = File(dir, "movie_${movieId}.json")
            if (file.exists()) {
                val json = file.readText()
                if (json.isNotBlank()) {
                    val details = gson.fromJson(json, MovieDetailsDto::class.java)
                    memoryMovieDetailCache[movieId] = details
                    movieDetailsSavedAt[movieId] = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
                    details
                } else null
            } else null
        } catch (e: Exception) {
            null
        }
    }

    fun findMovieInCachedFeed(movieId: Int): MovieDto? {
        memoryQuickMovies[movieId]?.let { return it }
        getHomeFeed()?.let { home ->
            home.featuredItems.firstOrNull { !it.isTv && it.id == movieId }?.let { f ->
                return MovieDto(
                    id = f.id,
                    title = f.title,
                    overview = f.overview,
                    posterPath = f.posterPath,
                    backdropPath = f.backdropPath,
                    releaseDate = f.releaseDate,
                    voteAverage = f.voteAverage,
                    voteCount = 0,
                    genreIds = f.genres?.map { it.id }
                )
            }
            val fromShelf = home.trendingNow.firstOrNull { !it.isTv && it.id == movieId }
                ?: home.popularItems.firstOrNull { !it.isTv && it.id == movieId }
                ?: home.genreItems.values.asSequence().flatten().firstOrNull { !it.isTv && it.id == movieId }
            if (fromShelf != null) {
                return MovieDto(
                    id = fromShelf.id,
                    title = fromShelf.title,
                    overview = fromShelf.overview,
                    posterPath = fromShelf.posterPath,
                    backdropPath = fromShelf.backdropPath,
                    releaseDate = fromShelf.releaseDate,
                    voteAverage = fromShelf.voteAverage,
                    voteCount = fromShelf.voteCount,
                    genreIds = fromShelf.genreIds,
                    originalLanguage = fromShelf.originalLanguage,
                    originCountry = fromShelf.originCountry,
                    popularity = fromShelf.popularity
                )
            }
        }

        // Also scan cached paged movies, alternate region feeds, assistant hits, and cached details
        memoryAssistantMovies[movieId]?.let { return it }
        val snap = readOfflineMovieSnapshot()
        snap.pagedMovies.firstOrNull { it.id == movieId }?.let { return it }
        for (feed in snap.homeFeeds) {
            val hit = feed.trendingNow.firstOrNull { !it.isTv && it.id == movieId }
                ?: feed.popularItems.firstOrNull { !it.isTv && it.id == movieId }
                ?: feed.genreItems.values.asSequence().flatten().firstOrNull { !it.isTv && it.id == movieId }
            if (hit != null) {
                return MovieDto(
                    id = hit.id,
                    title = hit.title,
                    overview = hit.overview,
                    posterPath = hit.posterPath,
                    backdropPath = hit.backdropPath,
                    releaseDate = hit.releaseDate,
                    voteAverage = hit.voteAverage,
                    voteCount = hit.voteCount,
                    genreIds = hit.genreIds,
                    originalLanguage = hit.originalLanguage,
                    originCountry = hit.originCountry,
                    popularity = hit.popularity
                )
            }
        }
        for (det in snap.movieDetails) {
            det.recommendations?.results?.firstOrNull { it.id == movieId }?.let { return it }
            det.similar?.results?.firstOrNull { it.id == movieId }?.let { return it }
        }
        return null
    }

    fun findTvInCachedFeed(tvId: Int): TvDto? {
        memoryQuickTvShows[tvId]?.let { return it }
        memoryPagedTvCache.values.forEach { list ->
            list.firstOrNull { it.id == tvId }?.let { return it }
        }
        val tvFeed = getTvFeed()
        if (tvFeed != null) {
            tvFeed.trendingTv.firstOrNull { it.id == tvId }?.let { return it }
            tvFeed.popularTv.firstOrNull { it.id == tvId }?.let { return it }
            tvFeed.genreTv.values.forEach { list ->
                list.firstOrNull { it.id == tvId }?.let { return it }
            }
        }
        memoryTvDetailCache.values.forEach { det ->
            det.recommendations?.results?.firstOrNull { it.id == tvId }?.let { return it }
            det.similar?.results?.firstOrNull { it.id == tvId }?.let { return it }
        }
        val home = getHomeFeed() ?: return null
        home.featuredItems.firstOrNull { it.isTv && it.id == tvId }?.let { f ->
            return TvDto(
                id = f.id,
                name = f.title,
                overview = f.overview,
                posterPath = f.posterPath,
                backdropPath = f.backdropPath,
                firstAirDate = f.releaseDate,
                voteAverage = f.voteAverage,
                voteCount = 0
            )
        }
        val fromShelf = home.trendingNow.firstOrNull { it.isTv && it.id == tvId }
            ?: home.popularItems.firstOrNull { it.isTv && it.id == tvId }
            ?: home.genreItems.values.asSequence().flatten().firstOrNull { it.isTv && it.id == tvId }
        return fromShelf?.let {
            TvDto(
                id = it.id,
                name = it.title,
                overview = it.overview,
                posterPath = it.posterPath,
                backdropPath = it.backdropPath,
                firstAirDate = it.releaseDate,
                voteAverage = it.voteAverage,
                voteCount = it.voteCount
            )
        }
    }

    // ==========================================
    // 4. TV SHOW DETAILS CACHE
    // ==========================================

    fun saveTvDetails(details: TvDetailsDto) {
        memoryTvDetailCache[details.id] = details
        tvDetailsSavedAt[details.id] = System.currentTimeMillis()
        details.recommendations?.results?.let { cacheQuickTvShows(it) }
        details.similar?.results?.let { cacheQuickTvShows(it) }
        try {
            val dir = getCacheDir() ?: return
            val file = File(dir, "tv_${details.id}.json")
            writeAtomically(file, gson.toJson(details))
        } catch (e: Exception) {
            Log.w(TAG, "Failed saving tv details for ${details.id}: ${e.message}")
        }
    }

    fun getTvDetailsIfFresh(tvId: Int): TvDetailsDto? {
        val now = System.currentTimeMillis()
        memoryTvDetailCache[tvId]?.let { cached ->
            val savedAt = tvDetailsSavedAt[tvId] ?: 0L
            if (savedAt > 0L && (now - savedAt) <= DETAILS_CACHE_TTL_MS && cached.credits != null) {
                return cached
            }
        }
        return try {
            val dir = getCacheDir() ?: return null
            val file = File(dir, "tv_${tvId}.json")
            if (!file.exists()) return null
            val modTime = file.lastModified()
            if (modTime <= 0L || (now - modTime) > DETAILS_CACHE_TTL_MS) return null
            val json = file.readText()
            if (json.isBlank()) return null
            val details = gson.fromJson(json, TvDetailsDto::class.java) ?: return null
            if (details.credits == null) return null
            memoryTvDetailCache[tvId] = details
            tvDetailsSavedAt[tvId] = modTime
            details
        } catch (_: Exception) {
            null
        }
    }

    fun getTvDetails(tvId: Int): TvDetailsDto? {
        memoryTvDetailCache[tvId]?.let { return it }
        return try {
            val dir = getCacheDir() ?: return null
            val file = File(dir, "tv_${tvId}.json")
            if (file.exists()) {
                val json = file.readText()
                if (json.isNotBlank()) {
                    val details = gson.fromJson(json, TvDetailsDto::class.java)
                    memoryTvDetailCache[tvId] = details
                    tvDetailsSavedAt[tvId] = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
                    details
                } else null
            } else null
        } catch (e: Exception) {
            null
        }
    }

    // ==========================================
    // 5. TV SEASON DETAILS CACHE
    // ==========================================

    fun saveTvSeasonDetails(tvId: Int, seasonNumber: Int, details: TvSeasonDetailsDto) {
        val key = "${tvId}_${seasonNumber}"
        memoryTvSeasonCache[key] = details
        try {
            val dir = getCacheDir() ?: return
            val file = File(dir, "season_${key}.json")
            writeAtomically(file, gson.toJson(details))
        } catch (e: Exception) {
            Log.w(TAG, "Failed saving season details for $key: ${e.message}")
        }
    }

    fun getTvSeasonDetails(tvId: Int, seasonNumber: Int): TvSeasonDetailsDto? {
        val key = "${tvId}_${seasonNumber}"
        memoryTvSeasonCache[key]?.let { return it }
        return try {
            val dir = getCacheDir() ?: return null
            val file = File(dir, "season_${key}.json")
            if (file.exists()) {
                val json = file.readText()
                if (json.isNotBlank()) {
                    val details = gson.fromJson(json, TvSeasonDetailsDto::class.java)
                    memoryTvSeasonCache[key] = details
                    details
                } else null
            } else null
        } catch (e: Exception) {
            null
        }
    }

    // ==========================================
    // 6. PAGED MOVIES CACHE
    // ==========================================

    fun savePagedMovies(
        genreId: Int,
        page: Int,
        movies: List<MovieDto>,
        regionCode: String = ContentRegionManager.effectiveRegionFlow.value
    ) {
        cacheQuickMovies(movies)
        val key = pagedCacheKey(regionCode, genreId, page)
        memoryPagedMoviesCache[key] = movies
        try {
            val dir = getCacheDir() ?: return
            val file = File(dir, "paged_movies_${key}.json")
            writeAtomically(file, gson.toJson(movies))
        } catch (e: Exception) {
            Log.w(TAG, "Failed saving paged movies for $key: ${e.message}")
        }
    }

    fun getPagedMovies(
        genreId: Int,
        page: Int,
        regionCode: String = ContentRegionManager.effectiveRegionFlow.value
    ): List<MovieDto>? {
        val key = pagedCacheKey(regionCode, genreId, page)
        memoryPagedMoviesCache[key]?.let { return it }
        return try {
            val dir = getCacheDir() ?: return null
            val file = File(dir, "paged_movies_${key}.json")
            if (file.exists()) {
                val json = file.readText()
                if (json.isNotBlank()) {
                    val type = object : TypeToken<List<MovieDto>>() {}.type
                    val list: List<MovieDto> = gson.fromJson(json, type) ?: emptyList()
                    memoryPagedMoviesCache[key] = list
                    list
                } else null
            } else null
        } catch (e: Exception) {
            null
        }
    }

    // ==========================================
    // 7. PAGED TV SHOWS CACHE
    // ==========================================

    fun savePagedTv(
        genreId: Int,
        page: Int,
        tvShows: List<TvDto>,
        regionCode: String = ContentRegionManager.effectiveRegionFlow.value
    ) {
        cacheQuickTvShows(tvShows)
        val key = pagedCacheKey(regionCode, genreId, page)
        memoryPagedTvCache[key] = tvShows
        try {
            val dir = getCacheDir() ?: return
            val file = File(dir, "paged_tv_${key}.json")
            writeAtomically(file, gson.toJson(tvShows))
        } catch (e: Exception) {
            Log.w(TAG, "Failed saving paged tv for $key: ${e.message}")
        }
    }

    fun getPagedTv(
        genreId: Int,
        page: Int,
        regionCode: String = ContentRegionManager.effectiveRegionFlow.value
    ): List<TvDto>? {
        val key = pagedCacheKey(regionCode, genreId, page)
        memoryPagedTvCache[key]?.let { return it }
        return try {
            val dir = getCacheDir() ?: return null
            val file = File(dir, "paged_tv_${key}.json")
            if (file.exists()) {
                val json = file.readText()
                if (json.isNotBlank()) {
                    val type = object : TypeToken<List<TvDto>>() {}.type
                    val list: List<TvDto> = gson.fromJson(json, type) ?: emptyList()
                    memoryPagedTvCache[key] = list
                    list
                } else null
            } else null
        } catch (e: Exception) {
            null
        }
    }

    // ==========================================
    // 8. OFFLINE ASSISTANT SNAPSHOT HELPERS
    // ==========================================

    data class OfflineCacheSnapshot(
        val homeFeeds: List<CachedHomeFeed>,
        val pagedMovies: List<MovieDto>,
        val movieDetails: List<MovieDetailsDto>
    )

    fun readOfflineMovieSnapshot(overrideCacheDir: File? = null): OfflineCacheSnapshot {
        val dir = overrideCacheDir ?: runCatching { getCacheDir() }.getOrNull()
        val feeds = LinkedHashMap<String, CachedHomeFeed>()
        val paged = mutableListOf<MovieDto>()
        val detailsMap = LinkedHashMap<Int, MovieDetailsDto>()

        if (overrideCacheDir == null) {
            inMemoryHomeFeeds.forEach { (k, v) -> feeds[k] = v }
            memoryPagedMoviesCache.values.forEach { paged.addAll(it) }
            memoryMovieDetailCache.forEach { (id, d) -> detailsMap[id] = d }
        }

        if (dir != null && dir.exists() && dir.isDirectory) {
            dir.listFiles()?.forEach { file ->
                if (!file.isFile || !file.name.endsWith(".json", ignoreCase = true)) return@forEach
                val name = file.name
                when {
                    name.startsWith("home_feed_") -> {
                        runCatching {
                            val feed = gson.fromJson(file.readText(), CachedHomeFeed::class.java)
                            if (feed != null && feed.schemaVersion >= HOME_FEED_SCHEMA_VERSION) {
                                val rKey = sanitizeRegionKey(feed.regionCode)
                                feeds.putIfAbsent(rKey, feed)
                            }
                        }
                    }
                    name.startsWith("paged_movies_") -> {
                        runCatching {
                            val type = object : TypeToken<List<MovieDto>>() {}.type
                            val list: List<MovieDto> = gson.fromJson(file.readText(), type) ?: emptyList()
                            paged.addAll(list)
                        }
                    }
                    name.startsWith("movie_") -> {
                        runCatching {
                            val d = gson.fromJson(file.readText(), MovieDetailsDto::class.java)
                            if (d != null && d.id > 0) {
                                detailsMap.putIfAbsent(d.id, d)
                            }
                        }
                    }
                }
            }
        }

        return OfflineCacheSnapshot(
            homeFeeds = feeds.values.toList(),
            pagedMovies = paged,
            movieDetails = detailsMap.values.toList()
        )
    }
}
