package com.oam.zenithmovies.ui.screens.home

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.oam.zenithmovies.ZenithApp
import com.oam.zenithmovies.data.api.HeroBannerItem
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.data.api.MovieDto
import com.oam.zenithmovies.data.api.TvDto
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager
import com.oam.zenithmovies.data.remoteconfig.RemoteCustomCategoryConfig
import com.oam.zenithmovies.data.remoteconfig.RemoteUiConfig
import com.oam.zenithmovies.data.repository.CachedHomeFeed
import com.oam.zenithmovies.data.repository.ContentRegionManager
import com.oam.zenithmovies.data.repository.FeedCacheManager
import com.oam.zenithmovies.data.repository.MovieRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Caching ViewModel for HomeScreen.
 *
 * Keeps movie lists in memory so switching tabs or returning from the video player
 * NEVER causes re-fetching or flickering.
 * Supports manual pull-to-refresh and real-time global search across movies and TV series.
 */
class HomeViewModel(
    private val repository: MovieRepository = MovieRepository()
) : ViewModel() {

    private val remoteConfigFlow: StateFlow<RemoteUiConfig>? = runCatching {
        RemoteConfigManager.getInstance(ZenithApp.instance).config
    }.getOrNull()

    private val _baseFeaturedItems = MutableStateFlow<List<HeroBannerItem>>(emptyList())
    private val _featuredItems = MutableStateFlow<List<HeroBannerItem>>(emptyList())
    val featuredItems: StateFlow<List<HeroBannerItem>> = _featuredItems.asStateFlow()

    private val _trendingNow = MutableStateFlow<List<HomeMediaItem>>(emptyList())
    val trendingNow: StateFlow<List<HomeMediaItem>> = _trendingNow.asStateFlow()

    private val _popularItems = MutableStateFlow<List<HomeMediaItem>>(emptyList())
    val popularItems: StateFlow<List<HomeMediaItem>> = _popularItems.asStateFlow()

    private val _genreItems = MutableStateFlow<Map<Int, List<HomeMediaItem>>>(emptyMap())
    val genreItems: StateFlow<Map<Int, List<HomeMediaItem>>> = _genreItems.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    // Global Search states
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _movieSearchResults = MutableStateFlow<List<MovieDto>>(emptyList())
    val movieSearchResults: StateFlow<List<MovieDto>> = _movieSearchResults.asStateFlow()

    private val _tvSearchResults = MutableStateFlow<List<TvDto>>(emptyList())
    val tvSearchResults: StateFlow<List<TvDto>> = _tvSearchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private var searchJob: Job? = null
    private var loadFeedJob: Job? = null
    private var customCategoryJob: Job? = null
    private var lastLoadedRegion: String = ContentRegionManager.effectiveRegionFlow.value

    init {
        loadFromCache(lastLoadedRegion)
        loadHomeFeed(forceRefresh = false)
        if (remoteConfigFlow != null) {
            viewModelScope.launch {
                remoteConfigFlow.collect { config ->
                    publishFeaturedItems(_baseFeaturedItems.value, config)
                    loadMissingCustomCategories(config.customCategories)
                }
            }
        }
        viewModelScope.launch {
            ContentRegionManager.effectiveRegionFlow.collect { newRegion ->
                if (newRegion != lastLoadedRegion) {
                    lastLoadedRegion = newRegion
                    Log.d("HomeViewModel", "Effective region switched to $newRegion; reloading home catalog")
                    _baseFeaturedItems.value = emptyList()
                    publishFeaturedItems(emptyList(), currentRemoteConfig())
                    _trendingNow.value = emptyList()
                    _popularItems.value = emptyList()
                    _genreItems.value = emptyMap()
                    loadFromCache(newRegion)
                    loadHomeFeed(forceRefresh = true)
                }
            }
        }
    }

    private fun currentRemoteConfig(): RemoteUiConfig =
        remoteConfigFlow?.value ?: RemoteUiConfig()

    private fun publishFeaturedItems(base: List<HeroBannerItem>, config: RemoteUiConfig) {
        val remoteHeroes = config.featuredBanners.map { it.toHeroBannerItem() }
        _featuredItems.value = when {
            remoteHeroes.isEmpty() -> base
            config.replaceHeroWithRemoteBanners -> remoteHeroes
            else -> {
                val remoteKeys = remoteHeroes.map { it.uniqueKey }.toSet()
                remoteHeroes + base.filterNot { it.uniqueKey in remoteKeys }
            }
        }
    }

    private fun loadMissingCustomCategories(customCategories: List<RemoteCustomCategoryConfig>) {
        val missingGenreIds = customCategories
            .map { it.genreId }
            .distinct()
            .filter { genreId -> _genreItems.value[genreId].isNullOrEmpty() }
        if (missingGenreIds.isEmpty()) return

        customCategoryJob?.cancel()
        val fetchRegion = ContentRegionManager.effectiveRegionFlow.value
        customCategoryJob = viewModelScope.launch(Dispatchers.IO) {
            val jobs = missingGenreIds.associateWith { gId ->
                async { repository.getMixedByGenre(gId, 50) }
            }
            val updated = _genreItems.value.toMutableMap()
            jobs.forEach { (gId, job) ->
                job.await().onSuccess { list ->
                    if (list.isNotEmpty() && ContentRegionManager.effectiveRegionFlow.value == fetchRegion) {
                        updated[gId] = list
                    }
                }
            }
            if (ContentRegionManager.effectiveRegionFlow.value == fetchRegion) {
                _genreItems.value = updated
            }
        }
    }

    private fun loadFromCache(regionCode: String = ContentRegionManager.effectiveRegionFlow.value) {
        try {
            val cached = FeedCacheManager.getHomeFeed(regionCode) ?: return
            if (cached.featuredItems.isNotEmpty()) {
                _baseFeaturedItems.value = cached.featuredItems
                publishFeaturedItems(cached.featuredItems, currentRemoteConfig())
            }
            if (cached.trendingNow.isNotEmpty()) _trendingNow.value = cached.trendingNow
            if (cached.popularItems.isNotEmpty()) _popularItems.value = cached.popularItems
            if (cached.genreItems.isNotEmpty()) _genreItems.value = cached.genreItems
        } catch (e: Exception) {
            Log.w("HomeViewModel", "Failed loading from cache: ${e.message}")
        }
    }

    fun loadHomeFeed(forceRefresh: Boolean = false) {
        loadFeedJob?.cancel()
        val fetchRegion = ContentRegionManager.effectiveRegionFlow.value
        loadFeedJob = viewModelScope.launch(Dispatchers.IO) {
            if (forceRefresh && _featuredItems.value.isNotEmpty()) {
                _isRefreshing.value = true
            } else if (_featuredItems.value.isEmpty()) {
                _isLoading.value = true
            }

            try {
                // 1. Featured Hero Carousel (50/50 Movies + TV, 70/30 Regional/Global)
                val heroJob = async { repository.getHeroFeaturedMedia() }
                // 2. Trending Now (50 mixed titles)
                val trendingJob = async { repository.getTrendingMixed(50) }
                // 3. Popular (60 mixed titles for exact 70/30 & 50/50 split)
                val popularJob = async { repository.getPopularMixed(60) }

                // 4. 10 Categories + any custom remote categories (mixed 50/50 Movies + TV)
                val baseGenres = listOf(28, 27, 878, 53, 35, 10749, 12, 16, 18, 9648)
                val remoteGenres = currentRemoteConfig().customCategories.map { it.genreId }
                val genres = (baseGenres + remoteGenres).distinct()
                val genreJobs = genres.associateWith { gId ->
                    async { repository.getMixedByGenre(gId, 50) }
                }

                val heroResult = heroJob.await()
                val trendingResult = trendingJob.await()
                val popularResult = popularJob.await()
                val genreResults = genreJobs.mapValues { (_, job) -> job.await() }

                // Guard against a stale response overwriting a newer region selection
                if (ContentRegionManager.effectiveRegionFlow.value != fetchRegion) return@launch

                val remoteConfig = currentRemoteConfig()
                heroResult.onSuccess {
                    _baseFeaturedItems.value = it
                    publishFeaturedItems(it, remoteConfig)
                }
                trendingResult.onSuccess { _trendingNow.value = it }
                popularResult.onSuccess { _popularItems.value = it }

                val genreMap = mutableMapOf<Int, List<HomeMediaItem>>()
                genreResults.forEach { (gId, res) ->
                    res.onSuccess { list ->
                        if (list.isNotEmpty()) genreMap[gId] = list
                    }
                }
                if (genreMap.isNotEmpty()) {
                    _genreItems.value = genreMap
                }

                val currentFeatured = _baseFeaturedItems.value
                val currentTrending = _trendingNow.value
                val currentPopular = _popularItems.value
                val currentGenres = _genreItems.value

                if (currentTrending.isNotEmpty() || currentFeatured.isNotEmpty()) {
                    FeedCacheManager.saveHomeFeed(
                        CachedHomeFeed(
                            featuredItems = currentFeatured,
                            trendingNow = currentTrending,
                            popularItems = currentPopular,
                            genreItems = currentGenres,
                            regionCode = fetchRegion
                        )
                    )
                }
            } catch (e: Exception) {
                Log.w("HomeViewModel", "Notice while fetching feed (offline mode active): ${e.message}")
            } finally {
                _isLoading.value = false
                _isRefreshing.value = false
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
        searchJob?.cancel()

        if (query.isBlank()) {
            _movieSearchResults.value = emptyList()
            _tvSearchResults.value = emptyList()
            _isSearching.value = false
            return
        }

        searchJob = viewModelScope.launch(Dispatchers.IO) {
            delay(350) // Debounce
            _isSearching.value = true
            val movieJob = async { repository.searchMovies(query) }
            val tvJob = async { repository.searchTv(query) }

            val movies = movieJob.await().getOrDefault(emptyList())
            val tv = tvJob.await().getOrDefault(emptyList())

            _movieSearchResults.value = movies
            _tvSearchResults.value = tv
            _isSearching.value = false
        }
    }

    fun clearSearch() {
        _searchQuery.value = ""
        _movieSearchResults.value = emptyList()
        _tvSearchResults.value = emptyList()
        _isSearching.value = false
        searchJob?.cancel()
    }
}
