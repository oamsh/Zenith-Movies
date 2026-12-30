package com.oam.zenithmovies.ui.screens.home

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.oam.zenithmovies.ZenithApp
import com.oam.zenithmovies.ai.BecauseYouWatchedSection
import com.oam.zenithmovies.ai.MoodVibe
import com.oam.zenithmovies.ai.OnDeviceRecommendationEngine
import com.oam.zenithmovies.ai.RecommendedTitle
import com.oam.zenithmovies.data.api.HeroBannerItem
import com.oam.zenithmovies.data.api.HomeMediaItem
import com.oam.zenithmovies.data.api.MovieDto
import com.oam.zenithmovies.data.api.PersonSearchDto
import com.oam.zenithmovies.data.api.SearchGenreOption
import com.oam.zenithmovies.data.api.TmdbGenreCatalog
import com.oam.zenithmovies.data.api.TvDto
import com.oam.zenithmovies.data.provider.OttMirrorClient
import com.oam.zenithmovies.data.provider.vega.VegaCatalogSection
import com.oam.zenithmovies.data.provider.vega.VegaHomeRow
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.provider.vega.VegaProviderRepository
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager
import com.oam.zenithmovies.data.remoteconfig.RemoteCustomCategoryConfig
import com.oam.zenithmovies.data.remoteconfig.RemoteUiConfig
import com.oam.zenithmovies.data.repository.CachedHomeFeed
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.data.repository.ContentRegionManager
import com.oam.zenithmovies.data.repository.FeedCacheManager
import com.oam.zenithmovies.data.repository.MovieRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Caching ViewModel for HomeScreen.
 *
 * Keeps movie lists in memory so switching tabs or returning from the video player
 * NEVER causes re-fetching or flickering.
 * Supports manual pull-to-refresh and real-time global search across movies and TV series.
 */
class HomeViewModel(
    private val repository: MovieRepository = MovieRepository(),
    private val vegaProviderRepo: VegaProviderRepository = VegaProviderRepository
) : ViewModel() {

    private val remoteConfigFlow: StateFlow<RemoteUiConfig>? = runCatching {
        RemoteConfigManager.getInstance(ZenithApp.instance).config
    }.getOrNull()

    val activeProviderIdFlow: StateFlow<String> = CatalogProviderManager.effectiveCatalogProviderIdFlow

    private val _selectedOttPlatformFlow = MutableStateFlow<OttMirrorClient.OttProvider?>(null)
    val selectedOttPlatformFlow: StateFlow<OttMirrorClient.OttProvider?> = _selectedOttPlatformFlow.asStateFlow()

    private val _baseFeaturedItems = MutableStateFlow<List<HeroBannerItem>>(emptyList())
    private val _featuredItems = MutableStateFlow<List<HeroBannerItem>>(emptyList())
    val featuredItems: StateFlow<List<HeroBannerItem>> = _featuredItems.asStateFlow()

    private val _trendingNow = MutableStateFlow<List<HomeMediaItem>>(emptyList())
    val trendingNow: StateFlow<List<HomeMediaItem>> = _trendingNow.asStateFlow()

    private val _popularItems = MutableStateFlow<List<HomeMediaItem>>(emptyList())
    val popularItems: StateFlow<List<HomeMediaItem>> = _popularItems.asStateFlow()

    private val _genreItems = MutableStateFlow<Map<Int, List<HomeMediaItem>>>(emptyMap())
    val genreItems: StateFlow<Map<Int, List<HomeMediaItem>>> = _genreItems.asStateFlow()

    // On-device "For You" AI Recommendation & Mood Engine state
    private val recEngine: OnDeviceRecommendationEngine? by lazy {
        runCatching { OnDeviceRecommendationEngine.getInstance(ZenithApp.instance) }.getOrNull()
    }
    private val _selectedMoodVibe = MutableStateFlow(MoodVibe.AUTO)
    val selectedMoodVibe: StateFlow<MoodVibe> = _selectedMoodVibe.asStateFlow()

    private val _recommendedForYou = MutableStateFlow<List<RecommendedTitle>>(emptyList())
    val recommendedForYou: StateFlow<List<RecommendedTitle>> = _recommendedForYou.asStateFlow()

    private val _timeMoodBadge = MutableStateFlow("Evening Prime")
    val timeMoodBadge: StateFlow<String> = _timeMoodBadge.asStateFlow()

    private val _becauseYouWatched = MutableStateFlow<BecauseYouWatchedSection?>(null)
    val becauseYouWatched: StateFlow<BecauseYouWatchedSection?> = _becauseYouWatched.asStateFlow()

    // Single-provider (Vega) catalog state
    private val _providerRows = MutableStateFlow<List<VegaHomeRow>>(emptyList())
    val providerRows: StateFlow<List<VegaHomeRow>> = _providerRows.asStateFlow()

    private val _providerHeroPosts = MutableStateFlow<List<VegaPost>>(emptyList())
    val providerHeroPosts: StateFlow<List<VegaPost>> = _providerHeroPosts.asStateFlow()

    private val _providerError = MutableStateFlow<String?>(null)
    val providerError: StateFlow<String?> = _providerError.asStateFlow()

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

    private val _artistSearchResults = MutableStateFlow<List<PersonSearchDto>>(emptyList())
    val artistSearchResults: StateFlow<List<PersonSearchDto>> = _artistSearchResults.asStateFlow()

    private val _genreSearchResults = MutableStateFlow<List<SearchGenreOption>>(emptyList())
    val genreSearchResults: StateFlow<List<SearchGenreOption>> = _genreSearchResults.asStateFlow()

    private val _relatedMediaSearchResults = MutableStateFlow<List<HomeMediaItem>>(emptyList())
    val relatedMediaSearchResults: StateFlow<List<HomeMediaItem>> = _relatedMediaSearchResults.asStateFlow()

    private val _relatedMediaHeader = MutableStateFlow<String?>(null)
    val relatedMediaHeader: StateFlow<String?> = _relatedMediaHeader.asStateFlow()

    private val _providerSearchResults = MutableStateFlow<List<VegaPost>>(emptyList())
    val providerSearchResults: StateFlow<List<VegaPost>> = _providerSearchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private var searchJob: Job? = null
    private var loadFeedJob: Job? = null
    private var customCategoryJob: Job? = null
    private var lastLoadedRegion: String = ContentRegionManager.effectiveRegionFlow.value
    private var lastLoadedProviderId: String = CatalogProviderManager.getEffectiveCatalogProviderId()

    init {
        if (lastLoadedProviderId == CatalogProviderManager.ALL_DEFAULT) {
            loadFromCache(lastLoadedRegion)
        } else {
            val initialCacheKey = cacheKeyForProvider(lastLoadedProviderId, _selectedOttPlatformFlow.value)
            val memCached = vegaProviderRepo.getCachedHomeRows(initialCacheKey)
            val diskCached = if (memCached.isNullOrEmpty() && lastLoadedProviderId == CatalogProviderManager.OTT_COMBINED) {
                OttMirrorClient.getCachedCombinedSurfaceRows(OttMirrorClient.OttSurface.HOME, _selectedOttPlatformFlow.value)
            } else {
                memCached
            }
            if (!diskCached.isNullOrEmpty()) {
                _providerRows.value = diskCached
                _providerHeroPosts.value = pickHeroPosts(diskCached)
            }
        }
        loadHomeFeed(forceRefresh = false)
        recEngine?.let { engine ->
            _timeMoodBadge.value = engine.currentTimeMoodWindow().badgeText
            viewModelScope.launch {
                engine.signalRevisionFlow.collect {
                    recomputeRecommendations()
                }
            }
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { engine.enrichMissingSignalsInBackground(repository) }
            }
        }
        runCatching {
            com.oam.zenithmovies.data.repository.WatchProgressRepository.getInstance(ZenithApp.instance)
        }.getOrNull()?.let { watchRepo ->
            viewModelScope.launch {
                watchRepo.continueWatchingList.collect {
                    recomputeRecommendations()
                    recEngine?.let { engine ->
                        viewModelScope.launch(Dispatchers.IO) {
                            runCatching { engine.enrichMissingSignalsInBackground(repository) }
                        }
                    }
                }
            }
        }
        if (remoteConfigFlow != null) {
            viewModelScope.launch {
                remoteConfigFlow.collect { config ->
                    if (CatalogProviderManager.getEffectiveCatalogProviderId() == CatalogProviderManager.ALL_DEFAULT) {
                        publishFeaturedItems(_baseFeaturedItems.value, config)
                        loadMissingCustomCategories(config.customCategories)
                    }
                }
            }
        }
        viewModelScope.launch {
            ContentRegionManager.effectiveRegionFlow.collect { newRegion ->
                if (newRegion != lastLoadedRegion) {
                    lastLoadedRegion = newRegion
                    if (CatalogProviderManager.getEffectiveCatalogProviderId() != CatalogProviderManager.ALL_DEFAULT) {
                        return@collect
                    }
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
        viewModelScope.launch {
            CatalogProviderManager.effectiveCatalogProviderIdFlow.collect { newProviderId ->
                if (newProviderId != lastLoadedProviderId) {
                    lastLoadedProviderId = newProviderId
                    clearSearch()
                    loadFeedJob?.cancel()
                    customCategoryJob?.cancel()
                    _providerError.value = null
                    if (newProviderId != CatalogProviderManager.OTT_COMBINED) {
                        _selectedOttPlatformFlow.value = null
                    }
                    if (newProviderId == CatalogProviderManager.ALL_DEFAULT) {
                        _providerRows.value = emptyList()
                        _providerHeroPosts.value = emptyList()
                        loadFromCache(ContentRegionManager.effectiveRegionFlow.value)
                        loadHomeFeed(forceRefresh = _featuredItems.value.isEmpty())
                    } else {
                        val cacheKey = cacheKeyForProvider(newProviderId, _selectedOttPlatformFlow.value)
                        val cached = vegaProviderRepo.getCachedHomeRows(cacheKey).orEmpty().ifEmpty {
                            if (newProviderId == CatalogProviderManager.OTT_COMBINED) {
                                OttMirrorClient.getCachedCombinedSurfaceRows(OttMirrorClient.OttSurface.HOME, _selectedOttPlatformFlow.value)
                            } else {
                                emptyList()
                            }
                        }
                        _providerRows.value = cached
                        _providerHeroPosts.value = pickHeroPosts(cached)
                        loadHomeFeed(forceRefresh = cached.isEmpty())
                    }
                }
            }
        }
    }

    private fun cacheKeyForProvider(
        providerId: String,
        ottPlatform: OttMirrorClient.OttProvider?
    ): String = if (providerId == CatalogProviderManager.OTT_COMBINED && ottPlatform != null) {
        "${CatalogProviderManager.OTT_COMBINED}:${ottPlatform.providerId}"
    } else {
        providerId
    }

    fun setOttPlatformFilter(provider: OttMirrorClient.OttProvider?) {
        if (_selectedOttPlatformFlow.value == provider) return
        _selectedOttPlatformFlow.value = provider
        if (CatalogProviderManager.getEffectiveCatalogProviderId() == CatalogProviderManager.OTT_COMBINED) {
            _providerError.value = null
            val cacheKey = cacheKeyForProvider(CatalogProviderManager.OTT_COMBINED, provider)
            val cached = vegaProviderRepo.getCachedHomeRows(cacheKey).orEmpty().ifEmpty {
                OttMirrorClient.getCachedCombinedSurfaceRows(OttMirrorClient.OttSurface.HOME, provider)
            }
            if (cached.isNotEmpty()) {
                _providerRows.value = cached
                _providerHeroPosts.value = pickHeroPosts(cached)
            }
            loadOttCombinedHomeFeed(forceRefresh = cached.isEmpty())
            val q = _searchQuery.value
            if (q.isNotBlank()) {
                onSearchQueryChanged(q)
            }
        }
    }

    private fun pickHeroPosts(rows: List<VegaHomeRow>): List<VegaPost> {
        val unique = LinkedHashMap<String, VegaPost>()
        for (row in rows) {
            for (post in row.posts) {
                if (post.imageUrl.isNotBlank() && !unique.containsKey(post.link)) {
                    unique[post.link] = post
                    if (unique.size >= 8) break
                }
            }
            if (unique.size >= 8) break
        }
        if (unique.isEmpty()) {
            rows.flatMap { it.posts }.take(8).forEach { unique[it.link] = it }
        }
        return unique.values.toList()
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
            recomputeRecommendations()
        } catch (e: Exception) {
            Log.w("HomeViewModel", "Failed loading from cache: ${e.message}")
        }
    }

    fun loadHomeFeed(forceRefresh: Boolean = false) {
        val activeProvider = CatalogProviderManager.getEffectiveCatalogProviderId()
        if (activeProvider == CatalogProviderManager.OTT_COMBINED) {
            loadOttCombinedHomeFeed(forceRefresh)
            return
        }
        if (activeProvider != CatalogProviderManager.ALL_DEFAULT) {
            loadProviderHomeFeed(activeProvider, forceRefresh)
            return
        }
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

                // Guard against a stale response overwriting a newer region or provider selection
                if (ContentRegionManager.effectiveRegionFlow.value != fetchRegion ||
                    CatalogProviderManager.getEffectiveCatalogProviderId() != CatalogProviderManager.ALL_DEFAULT
                ) {
                    return@launch
                }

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
                recomputeRecommendations()

                val currentFeatured = _baseFeaturedItems.value
                val currentTrending = _trendingNow.value
                val currentPopular = _popularItems.value
                val currentGenres = _genreItems.value

                FeedCacheManager.cacheQuickMediaItems(currentTrending)
                FeedCacheManager.cacheQuickMediaItems(currentPopular)
                currentGenres.values.forEach { FeedCacheManager.cacheQuickMediaItems(it) }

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
                // Warm Movies & TV Shows page-1 caches silently in background for instant tab switching
                launch(Dispatchers.IO) {
                    if (FeedCacheManager.getPagedMovies(0, 1, fetchRegion).isNullOrEmpty()) {
                        repository.getMoviesPaged(0, 1, 30)
                    }
                    if (FeedCacheManager.getPagedTv(0, 1, fetchRegion).isNullOrEmpty()) {
                        repository.getTvPaged(0, 1, 30)
                    }
                }
            } catch (e: Exception) {
                Log.w("HomeViewModel", "Notice while fetching feed (offline mode active): ${e.message}")
            } finally {
                _isLoading.value = false
                _isRefreshing.value = false
            }
        }
    }

    fun selectMoodVibe(vibe: MoodVibe) {
        if (_selectedMoodVibe.value == vibe) return
        _selectedMoodVibe.value = vibe
        recomputeRecommendations()
    }

    fun recordMediaInteraction(item: HomeMediaItem) {
        recEngine?.recordInteraction(
            tmdbId = item.id,
            title = item.title,
            isTv = item.isTv,
            genreIds = item.safeGenreIds,
            overview = item.overview,
            releaseDate = item.releaseDate,
            originalLanguage = item.originalLanguage,
            isWatchAnchored = false,
            weightIncrement = 0.30
        )
    }

    fun recomputeRecommendations() {
        val engine = recEngine ?: return
        val trending = _trendingNow.value
        val popular = _popularItems.value
        val genres = _genreItems.value
        viewModelScope.launch(Dispatchers.Default) {
            runCatching {
                _becauseYouWatched.value = engine.buildBecauseYouWatchedSection()
                if (trending.isEmpty() && popular.isEmpty() && genres.isEmpty()) return@runCatching
                val window = engine.currentTimeMoodWindow()
                val recs = engine.buildRecommendations(
                    trendingNow = trending,
                    popularItems = popular,
                    genreItems = genres,
                    selectedMood = _selectedMoodVibe.value,
                    limit = 25
                )
                _timeMoodBadge.value = window.badgeText
                _recommendedForYou.value = recs
            }.onFailure { err ->
                Log.w("HomeViewModel", "Recommendation refresh skipped safely: ${err.message}")
            }
        }
    }

    private fun loadOttCombinedHomeFeed(forceRefresh: Boolean) {
        loadFeedJob?.cancel()
        val platformFilter = _selectedOttPlatformFlow.value
        loadFeedJob = viewModelScope.launch(Dispatchers.IO) {
            _providerError.value = null
            if (forceRefresh && _providerRows.value.isNotEmpty()) {
                _isRefreshing.value = true
            } else if (_providerRows.value.isEmpty()) {
                _isLoading.value = true
            }

            try {
                // Phase 1: Instant cached or fast HTML trays (non-blocking)
                val cachedNow = if (!forceRefresh) {
                    OttMirrorClient.getCachedCombinedSurfaceRows(OttMirrorClient.OttSurface.HOME, platformFilter)
                } else {
                    emptyList()
                }
                val fastRows = cachedNow.ifEmpty {
                    OttMirrorClient.getCombinedSurfaceRowsFast(
                        surface = OttMirrorClient.OttSurface.HOME,
                        filterProvider = platformFilter,
                        forceRefresh = forceRefresh
                    )
                }
                if (CatalogProviderManager.getEffectiveCatalogProviderId() != CatalogProviderManager.OTT_COMBINED ||
                    _selectedOttPlatformFlow.value != platformFilter
                ) {
                    return@launch
                }

                if (fastRows.isNotEmpty()) {
                    _providerRows.value = fastRows
                    _providerHeroPosts.value = pickHeroPosts(fastRows)
                    _isLoading.value = false
                    _isRefreshing.value = false
                }

                // Phase 2: Enrich Hero & visible tray cards in background with titles + HD w780/w1280 posters
                val enrichedRows = OttMirrorClient.enrichCombinedSurfaceRows(
                    surface = OttMirrorClient.OttSurface.HOME,
                    filterProvider = platformFilter,
                    maxPerProvider = 15
                ).ifEmpty { fastRows }
                if (CatalogProviderManager.getEffectiveCatalogProviderId() != CatalogProviderManager.OTT_COMBINED ||
                    _selectedOttPlatformFlow.value != platformFilter
                ) {
                    return@launch
                }

                if (enrichedRows.isNotEmpty()) {
                    _providerRows.value = enrichedRows
                    _providerHeroPosts.value = pickHeroPosts(enrichedRows)
                    vegaProviderRepo.saveCachedHomeRows(
                        cacheKeyForProvider(CatalogProviderManager.OTT_COMBINED, platformFilter),
                        enrichedRows
                    )
                } else if (_providerRows.value.isEmpty()) {
                    val label = platformFilter?.serverBrand ?: "Netflix, Prime Video or Disney+"
                    _providerError.value = "Unable to load live titles from $label right now."
                }

                // Phase 3: Pre-warm Movies & TV Shows tabs silently so tab switching is instant
                launch {
                    OttMirrorClient.preWarmBrowseSurfacesInBackground(platformFilter)
                }
            } catch (e: Exception) {
                Log.w("HomeViewModel", "OTT combined home feed error: ${e.message}")
                if (_providerRows.value.isEmpty()) {
                    _providerError.value = e.message ?: "Failed to load OTT Mirror catalog."
                }
            } finally {
                _isLoading.value = false
                _isRefreshing.value = false
            }
        }
    }

    private fun loadProviderHomeFeed(providerId: String, forceRefresh: Boolean) {
        loadFeedJob?.cancel()
        loadFeedJob = viewModelScope.launch(Dispatchers.IO) {
            _providerError.value = null
            if (forceRefresh && _providerRows.value.isNotEmpty()) {
                _isRefreshing.value = true
            } else if (_providerRows.value.isEmpty()) {
                _isLoading.value = true
            }

            try {
                val (catalogList, genresList) = vegaProviderRepo.getCatalogAndGenres(providerId, forceRefresh)
                if (CatalogProviderManager.getEffectiveCatalogProviderId() != providerId) return@launch

                val effectiveCatalog: List<VegaCatalogSection> = catalogList.ifEmpty { genresList }
                if (effectiveCatalog.isEmpty()) {
                    _providerRows.value = emptyList()
                    _providerHeroPosts.value = emptyList()
                    _providerError.value = "No catalog sections exposed by this provider."
                    return@launch
                }

                val previous = _providerRows.value
                val rows = MutableList(effectiveCatalog.size) { index ->
                    val item = effectiveCatalog[index]
                    val prevPosts = previous.firstOrNull { it.filter == item.filter }?.posts.orEmpty()
                    VegaHomeRow(
                        title = item.title,
                        filter = item.filter,
                        posts = prevPosts,
                        isLoading = prevPosts.isEmpty()
                    )
                }
                _providerRows.value = rows.toList()
                _isLoading.value = false

                val rowMutex = Mutex()
                var nextIndex = 0
                var successes = 0
                coroutineScope {
                    val workerCount = minOf(2, effectiveCatalog.size)
                    List(workerCount) {
                        async {
                            while (true) {
                                val idx = rowMutex.withLock {
                                    if (nextIndex >= effectiveCatalog.size) -1 else nextIndex++
                                }
                                if (idx < 0 || CatalogProviderManager.getEffectiveCatalogProviderId() != providerId) break
                                val section = effectiveCatalog[idx]
                                val updatedRow = try {
                                    val posts = vegaProviderRepo.getPosts(providerId, section.filter, page = 1)
                                    if (posts.isNotEmpty()) successes++
                                    VegaHomeRow(
                                        title = section.title,
                                        filter = section.filter,
                                        posts = posts,
                                        isLoading = false
                                    )
                                } catch (e: Exception) {
                                    VegaHomeRow(
                                        title = section.title,
                                        filter = section.filter,
                                        posts = rows[idx].posts,
                                        isLoading = false,
                                        error = e.message ?: "Failed to load"
                                    )
                                }
                                if (CatalogProviderManager.getEffectiveCatalogProviderId() != providerId) break
                                val snapshot = rowMutex.withLock {
                                    rows[idx] = updatedRow
                                    rows.toList()
                                }
                                _providerRows.value = snapshot
                                if (_providerHeroPosts.value.isEmpty() || updatedRow.posts.isNotEmpty()) {
                                    _providerHeroPosts.value = pickHeroPosts(snapshot)
                                }
                            }
                        }
                    }.awaitAll()
                }

                if (CatalogProviderManager.getEffectiveCatalogProviderId() == providerId) {
                    val finalRows = _providerRows.value
                    vegaProviderRepo.saveCachedHomeRows(providerId, finalRows)
                    if (successes == 0 && finalRows.all { it.posts.isEmpty() }) {
                        _providerError.value = finalRows.firstNotNullOfOrNull { it.error }
                            ?: "Unable to load content from ${CatalogProviderManager.getProviderInfo(providerId)?.displayName ?: providerId}."
                    }
                }
            } catch (e: Exception) {
                Log.w("HomeViewModel", "Provider home feed error ($providerId): ${e.message}")
                if (_providerRows.value.isEmpty()) {
                    _providerError.value = e.message ?: "Failed to load provider catalog."
                }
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
            _artistSearchResults.value = emptyList()
            _genreSearchResults.value = emptyList()
            _relatedMediaSearchResults.value = emptyList()
            _relatedMediaHeader.value = null
            _providerSearchResults.value = emptyList()
            _isSearching.value = false
            return
        }

        val activeProvider = CatalogProviderManager.getEffectiveCatalogProviderId()
        val ottFilter = _selectedOttPlatformFlow.value
        searchJob = viewModelScope.launch(Dispatchers.IO) {
            delay(350) // Debounce
            _isSearching.value = true
            if (activeProvider == CatalogProviderManager.ALL_DEFAULT) {
                _providerSearchResults.value = emptyList()
                val genreMatches = TmdbGenreCatalog.matchGenres(query)
                _genreSearchResults.value = genreMatches

                val movieJob = async { repository.searchMovies(query) }
                val tvJob = async { repository.searchTv(query) }
                val artistJob = async { repository.searchArtists(query) }
                val genreDiscoverJob = genreMatches.firstOrNull()?.let { topGenre ->
                    async { repository.discoverByGenre(topGenre) }
                }

                val movies = movieJob.await().getOrDefault(emptyList())
                val tv = tvJob.await().getOrDefault(emptyList())
                val artists = artistJob.await().getOrDefault(emptyList())

                val existingKeys = (movies.map { "mv_${it.id}" } + tv.map { "tv_${it.id}" }).toSet()
                val relatedPair: Pair<String?, List<HomeMediaItem>> = when {
                    genreDiscoverJob != null -> {
                        val items = genreDiscoverJob.await().getOrDefault(emptyList())
                            .filterNot { it.uniqueKey in existingKeys }
                            .take(15)
                        val label = genreMatches.firstOrNull()?.let { "Popular in ${it.displayName}" }
                        label to items
                    }
                    artists.isNotEmpty() -> {
                        val topArtist = artists.first()
                        val items = repository.getArtistFilmography(topArtist.id)
                            .getOrDefault(emptyList())
                            .filterNot { it.uniqueKey in existingKeys }
                            .take(15)
                        "Movies & TV featuring ${topArtist.name}" to items
                    }
                    else -> null to emptyList()
                }

                if (CatalogProviderManager.getEffectiveCatalogProviderId() == CatalogProviderManager.ALL_DEFAULT) {
                    FeedCacheManager.cacheQuickMovies(movies)
                    FeedCacheManager.cacheQuickTvShows(tv)
                    FeedCacheManager.cacheQuickMediaItems(relatedPair.second)
                    _movieSearchResults.value = movies
                    _tvSearchResults.value = tv
                    _artistSearchResults.value = artists
                    _relatedMediaHeader.value = relatedPair.first
                    _relatedMediaSearchResults.value = relatedPair.second
                }
            } else if (activeProvider == CatalogProviderManager.OTT_COMBINED) {
                _movieSearchResults.value = emptyList()
                _tvSearchResults.value = emptyList()
                _artistSearchResults.value = emptyList()
                _genreSearchResults.value = emptyList()
                _relatedMediaSearchResults.value = emptyList()
                _relatedMediaHeader.value = null
                val posts = runCatching {
                    OttMirrorClient.searchCombinedPosts(query, filterProvider = ottFilter)
                }.getOrDefault(emptyList())
                if (CatalogProviderManager.getEffectiveCatalogProviderId() == CatalogProviderManager.OTT_COMBINED &&
                    _selectedOttPlatformFlow.value == ottFilter
                ) {
                    _providerSearchResults.value = posts
                }
            } else {
                _movieSearchResults.value = emptyList()
                _tvSearchResults.value = emptyList()
                _artistSearchResults.value = emptyList()
                _genreSearchResults.value = emptyList()
                _relatedMediaSearchResults.value = emptyList()
                _relatedMediaHeader.value = null
                val posts = runCatching {
                    vegaProviderRepo.searchPosts(activeProvider, query, page = 1)
                }.getOrDefault(emptyList())
                if (CatalogProviderManager.getEffectiveCatalogProviderId() == activeProvider) {
                    _providerSearchResults.value = posts
                }
            }
            _isSearching.value = false
        }
    }

    suspend fun loadArtistCollection(person: PersonSearchDto): List<HomeMediaItem> {
        return repository.getArtistFilmography(person.id).getOrDefault(emptyList())
    }

    suspend fun loadGenreCollection(genre: SearchGenreOption): List<HomeMediaItem> {
        return repository.discoverByGenre(genre).getOrDefault(emptyList())
    }

    fun clearSearch() {
        _searchQuery.value = ""
        _movieSearchResults.value = emptyList()
        _tvSearchResults.value = emptyList()
        _artistSearchResults.value = emptyList()
        _genreSearchResults.value = emptyList()
        _relatedMediaSearchResults.value = emptyList()
        _relatedMediaHeader.value = null
        _providerSearchResults.value = emptyList()
        _isSearching.value = false
        searchJob?.cancel()
    }
}
