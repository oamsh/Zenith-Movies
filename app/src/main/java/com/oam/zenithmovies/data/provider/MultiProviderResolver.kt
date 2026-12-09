package com.oam.zenithmovies.data.provider

import android.util.Log
import com.oam.zenithmovies.ZenithApp
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.data.api.TmdbApiService
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager
import com.oam.zenithmovies.data.remoteconfig.RemoteFeatureFlags
import com.oam.zenithmovies.data.repository.ServerPreference
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Smart Multi-Provider Fallback Orchestrator:
 * - Uses TMDB as the universal metadata and catalog engine.
 * - Queries VMovies (VegaMovies + MoviesDrive HubCloud/VegaDrive) first for direct cloud lockers:
 *   (CF Storage, Pixeldrain, filepress, GDrive).
 * - If VMovies yields 0 streams (e.g. for Indian web series like Mirzapur), immediately falls back
 *   to MovieBox Web (extracting Original Audio 360, Original Audio 720, Hindi 720, etc.).
 * - Dynamically renders whatever servers the active provider offers in the player.
 */
object MultiProviderResolver {

    private const val TAG = "MultiProviderResolver"

    data class ResolvedMediaMeta(
        val tmdbId: Int,
        val imdbId: String,
        val title: String,
        val year: String,
        val releaseDate: String,
        val isTv: Boolean,
        val season: Int,
        val episode: Int
    )

    private val metaClient by lazy {
        NetworkClient.buildBaseClient()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    data class BackgroundStreamsUpdate(
        val tmdbId: Int,
        val isTv: Boolean,
        val season: Int,
        val episode: Int,
        val streams: List<StreamItem>
    )

    private val mediaMetaCache = java.util.concurrent.ConcurrentHashMap<Int, ResolvedMediaMeta>()
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val backgroundDiscoveryJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private val checkedEmbedProviders = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()
    private val _backgroundStreamUpdates = MutableSharedFlow<BackgroundStreamsUpdate>(extraBufferCapacity = 32)
    val backgroundStreamUpdates: SharedFlow<BackgroundStreamsUpdate> = _backgroundStreamUpdates.asSharedFlow()

    @Volatile
    internal var primaryExtractorOverrideForTest:
        (suspend (imdbId: String, title: String, year: String, isTv: Boolean, season: Int, episode: Int, onStreamFound: (StreamItem) -> Unit) -> List<StreamItem>)? = null

    @Volatile
    internal var hdHubExtractorOverrideForTest:
        (suspend (imdbId: String, title: String, year: String, isTv: Boolean, season: Int, episode: Int, onStreamFound: (StreamItem) -> Unit) -> List<StreamItem>)? = null

    @Volatile
    internal var moviesModExtractorOverrideForTest:
        (suspend (imdbId: String, title: String, year: String, isTv: Boolean, season: Int, episode: Int, onStreamFound: (StreamItem) -> Unit) -> List<StreamItem>)? = null

    @Volatile
    internal var metadataResolverOverrideForTest:
        (suspend (tmdbId: Int, initialTitle: String, isTv: Boolean, season: Int, episode: Int) -> ResolvedMediaMeta)? = null

    /**
     * Resolves rich metadata (IMDb ID, clean title, release year) and executes smart fallback:
     * 1. Check StreamCacheManager for instant 10ms cache hit.
     * 2. Query VMovies first (VegaMovies + MoviesDrive).
     * 3. If 0 streams found, fall back to MovieBox Web, then VidLink, then VidFast.
     * When [includeBackgroundEmbeds] is true (during playback), VidLink & VidFast are also probed
     * asynchronously in the background without delaying Tier-1/Tier-2 playback start so both
     * appear in the manual Server selector whenever available for that title.
     */
    suspend fun resolveAllStreams(
        tmdbId: Int,
        initialTitle: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        imdbId: String? = null,
        releaseYear: String? = null,
        preferredServer: ServerPreference? = null,
        preferredAudio: String? = null,
        includeBackgroundEmbeds: Boolean = false,
        onFirstStream: (StreamItem) -> Unit,
        onStreamsUpdated: (List<StreamItem>) -> Unit
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        // 0. Ultra-Fast Cache Hit: if streams were already discovered or pre-fetched, emit immediately!
        val cached = StreamCacheManager.get(tmdbId, isTv, season, episode)
        if (!cached.isNullOrEmpty()) {
            val sortedCached = sortStreams(cached, preferredServer, preferredAudio)
            Log.i(TAG, "Instant StreamCacheManager hit for tmdbId=$tmdbId (${sortedCached.size} streams). Starting playback immediately!")
            onStreamsUpdated(sortedCached)
            val fastFirst = sortedCached.firstOrNull { !ProviderCloudSupport.isLowReliabilityOrNoRangeStream(it.serverName, it.url) }
                ?: sortedCached.firstOrNull { !it.serverName.equals("GDrive (download only)", ignoreCase = true) }
                ?: sortedCached.firstOrNull()
            if (fastFirst != null) {
                onFirstStream(fastFirst)
            }
            if (includeBackgroundEmbeds) {
                val metaTitle = initialTitle.replace(Regex("""\s*-\s*S\d+E\d+.*"""), "").replace(Regex("""\s*\([S\d:E\d\s-]+\).*"""), "").trim()
                ensureBackgroundEmbedServers(
                    tmdbId = tmdbId,
                    title = metaTitle.ifBlank { initialTitle },
                    isTv = isTv,
                    season = season,
                    episode = episode,
                    existingStreams = sortedCached
                )
            }
            return@withContext sortedCached
        }

        // Fast-path metadata: skip TMDB network calls if already supplied by caller
        val meta = if (!releaseYear.isNullOrBlank() && (isTv || !imdbId.isNullOrBlank())) {
            val clean = initialTitle.replace(Regex("""\s*-\s*S\d+E\d+.*"""), "").replace(Regex("""\s*\([S\d:E\d\s-]+\).*"""), "").trim()
            ResolvedMediaMeta(
                tmdbId = tmdbId,
                imdbId = imdbId.orEmpty(),
                title = clean,
                year = releaseYear,
                releaseDate = releaseYear,
                isTv = isTv,
                season = season,
                episode = episode
            )
        } else {
            metadataResolverOverrideForTest?.invoke(tmdbId, initialTitle, isTv, season, episode)
                ?: mediaMetaCache[tmdbId]?.copy(season = season, episode = episode)
                ?: resolveMediaMetadata(tmdbId, initialTitle, isTv, season, episode).also {
                    mediaMetaCache[tmdbId] = it
                }
        }

        Log.i(
            TAG,
            "Starting Smart MultiProvider resolution for '${meta.title}' (${meta.year}) [tmdb=${meta.tmdbId}, imdb=${meta.imdbId}, isTv=$isTv, S${season}E${episode}] (Preferred: ${preferredServer?.serverName ?: "None"}, Audio: $preferredAudio)"
        )

        val lock = Any()
        val seenUrls = mutableSetOf<String>()
        val collectedStreams = mutableListOf<StreamItem>()
        val firstEmitted = AtomicBoolean(false)
        val wantsHindi = preferredAudio?.contains("Hindi", ignoreCase = true) == true

        val handleFound: (StreamItem) -> Unit = { item ->
            var shouldEmitFirst = false
            var snapshot: List<StreamItem> = emptyList()

            synchronized(lock) {
                if (item.url.contains(".zip", ignoreCase = true) || item.url.contains(".rar", ignoreCase = true)) {
                    return@synchronized
                }

                if (!meta.isTv && (TitleMatcher.isTrailerOrClip(item.serverName) || TitleMatcher.isTrailerOrClip(item.title) || TitleMatcher.isTrailerOrClip(item.audioInfo))) {
                    Log.d(TAG, "Dropping trailer/clip stream from ${item.serverName}")
                    return@synchronized
                }

                val normalizedUrl = item.url.trim()
                if (normalizedUrl.isNotBlank() && seenUrls.add(normalizedUrl)) {
                    collectedStreams.add(item)
                    // Persist to ultra-fast cache immediately so subsequent clicks or PlayerActivity get it instantly
                    StreamCacheManager.addStream(meta.tmdbId, meta.isTv, meta.season, meta.episode, item)
                    snapshot = sortStreams(collectedStreams, preferredServer, preferredAudio)

                    val isServerMatch = preferredServer != null &&
                        item.serverName.equals(preferredServer.serverName, ignoreCase = true)

                    val isAudioMatch = (wantsHindi && (item.audioInfo.contains("Hindi", ignoreCase = true) || item.audioInfo.contains("Multi", ignoreCase = true) || item.audioInfo.contains("Dual", ignoreCase = true) || item.isMultiAudio)) ||
                        (!preferredAudio.isNullOrBlank() && item.audioInfo.contains(preferredAudio, ignoreCase = true))

                    val isPlayableDirect = !ProviderCloudSupport.isLowReliabilityOrNoRangeStream(item.serverName, item.url)

                    if (isServerMatch) {
                        shouldEmitFirst = true
                        firstEmitted.set(true)
                    } else if (isPlayableDirect && item.serverName == "CF Storage" && firstEmitted.compareAndSet(false, true)) {
                        shouldEmitFirst = true
                    } else if (isPlayableDirect && item.serverName == "CF Worker" && firstEmitted.compareAndSet(false, true)) {
                        shouldEmitFirst = true
                    } else if (isPlayableDirect && item.serverName == "Gofile" && firstEmitted.compareAndSet(false, true)) {
                        shouldEmitFirst = true
                    } else if (isPlayableDirect && item.serverName == "Pixeldrain" && firstEmitted.compareAndSet(false, true)) {
                        shouldEmitFirst = true
                    } else if (isPlayableDirect && item.serverName == "filepress" && firstEmitted.compareAndSet(false, true)) {
                        shouldEmitFirst = true
                    } else if (isPlayableDirect && isAudioMatch && firstEmitted.compareAndSet(false, true)) {
                        shouldEmitFirst = true
                    } else if (isPlayableDirect && firstEmitted.compareAndSet(false, true)) {
                        shouldEmitFirst = true
                    }
                }
            }

            if (snapshot.isNotEmpty()) {
                onStreamsUpdated(snapshot)
                if (shouldEmitFirst) {
                    Log.i(TAG, "Fast stream ready from ${item.serverName} [${item.providerName}]: ${item.url}")
                    onFirstStream(item)
                }
            }
        }

        // 1. Primary: Query VMovies first (VegaMovies + MoviesDrive)
        supervisorScope {
            val vegaJob = async {
                try {
                    val override = primaryExtractorOverrideForTest
                    if (override != null) {
                        override(meta.imdbId, meta.title, meta.year, meta.isTv, meta.season, meta.episode, handleFound)
                    } else {
                        VegaMoviesProvider.extractStreams(
                            imdbId = meta.imdbId,
                            title = meta.title,
                            year = meta.year,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "VMovies extraction error: ${e.message}")
                }
            }
            vegaJob.await()
        }

        val activeFeatureFlags = runCatching {
            RemoteConfigManager.getInstance(ZenithApp.instance.applicationContext).config.value.features
        }.getOrDefault(RemoteFeatureFlags())

        // 1b. Secondary Indian Providers: If VMovies returned 0 streams, query HDHub4u & MoviesMod concurrently
        val hasPrimaryStreams = synchronized(lock) { collectedStreams.isNotEmpty() }
        if (!hasPrimaryStreams) {
            supervisorScope {
                val hdHubJob = async {
                    try {
                        val override = hdHubExtractorOverrideForTest
                        if (override != null) {
                            override(meta.imdbId, meta.title, meta.year, meta.isTv, meta.season, meta.episode, handleFound)
                        } else {
                            HdHub4uProvider.extractStreams(
                                imdbId = meta.imdbId,
                                title = meta.title,
                                year = meta.year,
                                isTv = meta.isTv,
                                season = meta.season,
                                episode = meta.episode,
                                onStreamFound = handleFound
                            )
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "HDHub4u extraction error: ${e.message}")
                    }
                }

                val moviesModJob = async {
                    try {
                        val override = moviesModExtractorOverrideForTest
                        if (override != null) {
                            override(meta.imdbId, meta.title, meta.year, meta.isTv, meta.season, meta.episode, handleFound)
                        } else {
                            MoviesModProvider.extractStreams(
                                imdbId = meta.imdbId,
                                title = meta.title,
                                year = meta.year,
                                isTv = meta.isTv,
                                season = meta.season,
                                episode = meta.episode,
                                onStreamFound = handleFound
                            )
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "MoviesMod extraction error: ${e.message}")
                    }
                }

                hdHubJob.await()
                moviesModJob.await()
            }
        }

        // 2. Smart Fallback #1: If VMovies + HDHub4u + MoviesMod returned 0 streams, immediately fall back to MovieBox Web
        val hasStreams = synchronized(lock) { collectedStreams.isNotEmpty() }
        if (!hasStreams && activeFeatureFlags.enableMovieBoxFallback) {
            Log.i(TAG, "VMovies returned 0 streams for '${meta.title}'. Falling back to MovieBox Web...")
            supervisorScope {
                val mbJob = async {
                    try {
                        MovieBoxWebProvider.extractStreams(
                            imdbId = meta.imdbId,
                            title = meta.title,
                            year = meta.year,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    } catch (e: Exception) {
                        Log.w(TAG, "MovieBox Web extraction error: ${e.message}")
                    }
                }
                mbJob.await()
            }
        }

        // 3. Smart Fallback #2 (Option 1): If VMovies and MovieBox Web returned 0 streams, try VidLink WebView sniffer
        val afterMbEmpty = synchronized(lock) { collectedStreams.isEmpty() }
        if (afterMbEmpty && activeFeatureFlags.enableVidLinkFallback) {
            Log.i(TAG, "VMovies and MovieBox returned 0 streams for '${meta.title}'. Falling back to VidLink...")
            markEmbedChecked(meta.tmdbId, meta.isTv, meta.season, meta.episode, "vidlink")
            resolveVidLinkFallback(
                tmdbId = meta.tmdbId,
                title = meta.title,
                isTv = meta.isTv,
                season = meta.season,
                episode = meta.episode,
                onStreamFound = handleFound
            )
        }

        // 4. Smart Fallback #3 (Option 1): If VidLink also returned 0 streams, try VidFast (vidfast.vc)
        val stillEmpty = synchronized(lock) { collectedStreams.isEmpty() }
        if (stillEmpty && activeFeatureFlags.enableVidFastFallback) {
            Log.i(TAG, "VidLink returned 0 streams for '${meta.title}'. Falling back to VidFast...")
            markEmbedChecked(meta.tmdbId, meta.isTv, meta.season, meta.episode, "vidfast")
            resolveVidFastFallback(
                tmdbId = meta.tmdbId,
                title = meta.title,
                isTv = meta.isTv,
                season = meta.season,
                episode = meta.episode,
                onStreamFound = handleFound
            )
        }

        val finalSorted = synchronized(lock) { sortStreams(collectedStreams, preferredServer, preferredAudio) }
        Log.i(TAG, "Stream resolution complete: ${finalSorted.size} total verified streams found")
        if (firstEmitted.compareAndSet(false, true) && finalSorted.isNotEmpty()) {
            val fallbackTop = finalSorted.first()
            Log.i(TAG, "Fallback first stream ready from ${fallbackTop.serverName}: ${fallbackTop.url}")
            onFirstStream(fallbackTop)
        }
        if (includeBackgroundEmbeds && finalSorted.isNotEmpty()) {
            ensureBackgroundEmbedServers(
                tmdbId = meta.tmdbId,
                title = meta.title,
                isTv = meta.isTv,
                season = meta.season,
                episode = meta.episode,
                existingStreams = finalSorted
            )
        }
        finalSorted
    }

    /**
     * Dynamically sorts and prioritizes whatever servers the active provider returned:
     * - User's explicitly preferred server
     * - Audio match (Hindi/Multi)
     * - Cloud server tier (CF Storage > Pixeldrain > filepress)
     * - Resolution quality (1080p > 720p > 480p > 360p)
     */
    fun sortStreams(
        streams: List<StreamItem>,
        preferredServer: ServerPreference? = null,
        preferredAudio: String? = null
    ): List<StreamItem> {
        val serverPriority = VegaMoviesProvider.SERVER_PRIORITY_MAP

        val distinctStreams = streams.distinctBy { it.url }

        return distinctStreams.sortedWith(
            compareBy<StreamItem> { item ->
                if (preferredServer != null && item.serverName.equals(preferredServer.serverName, ignoreCase = true)) 0 else 1
            }.thenBy { item ->
                if (preferredAudio != null && item.audioInfo.contains(preferredAudio, ignoreCase = true)) 0 else 1
            }.thenBy { item ->
                serverPriorityScore(item)
            }.thenByDescending { item ->
                qualityTierScore(item)
            }.thenByDescending { item ->
                ProviderCloudSupport.streamReliabilityScore(item)
            }
        )
    }

    internal fun serverPriorityScore(item: StreamItem): Int {
        if (item.providerId.equals("vidlink", ignoreCase = true) ||
            item.providerId.equals("vidfast", ignoreCase = true)
        ) {
            return 9
        }
        return when {
            item.serverName.equals("GDrive (download only)", ignoreCase = true) ||
                item.serverName.equals("Instant Download", ignoreCase = true) ||
                item.url.contains("googleusercontent.com", ignoreCase = true) -> 10
            item.serverName.equals("CF Storage", ignoreCase = true) ->
                if (ProviderCloudSupport.isThrottledFslR2Url(item.url)) 4 else 1
            item.serverName.equals("CF Worker", ignoreCase = true) -> 2
            item.serverName.equals("Pixeldrain", ignoreCase = true) ||
                item.serverName.equals("Gofile", ignoreCase = true) -> 3
            item.serverName.equals("CF Mirror", ignoreCase = true) -> 4
            else -> VegaMoviesProvider.SERVER_PRIORITY_MAP[item.serverName] ?: 5
        }
    }

    internal fun qualityTierScore(item: StreamItem): Int {
        val label = "${item.qualityBadge} ${item.serverName}"
        return when {
            label.contains("4k", true) || label.contains("2160", true) -> 5
            label.contains("1080", true) -> 4
            label.contains("720", true) -> 3
            label.contains("480", true) -> 2
            label.contains("360", true) -> 1
            else -> 0
        }
    }

    /**
     * Direct Tier-3 VidLink fallback helper used both by [resolveAllStreams] and live
     * failover recovery when primary/secondary cloud servers fail during playback.
     */
    suspend fun resolveVidLinkFallback(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = resolveEmbedFallback(
        providerLabel = "VidLink",
        tmdbId = tmdbId,
        isTv = isTv,
        season = season,
        episode = episode,
        onStreamFound = onStreamFound
    ) { cacheAndForward ->
        VidLinkProvider.extractStreams(
            tmdbId = tmdbId,
            title = title,
            isTv = isTv,
            season = season,
            episode = episode,
            onStreamFound = cacheAndForward
        )
    }

    /**
     * Direct Tier-4 VidFast fallback helper used both by [resolveAllStreams] and live
     * failover recovery when primary, MovieBox, and VidLink servers fail or yield no streams.
     */
    suspend fun resolveVidFastFallback(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = resolveEmbedFallback(
        providerLabel = "VidFast",
        tmdbId = tmdbId,
        isTv = isTv,
        season = season,
        episode = episode,
        onStreamFound = onStreamFound
    ) { cacheAndForward ->
        VidFastProvider.extractStreams(
            tmdbId = tmdbId,
            title = title,
            isTv = isTv,
            season = season,
            episode = episode,
            onStreamFound = cacheAndForward
        )
    }

    internal fun clearEmbedProbeState(tmdbId: Int, isTv: Boolean, season: Int, episode: Int) {
        val key = StreamCacheManager.makeKey(tmdbId, isTv, season, episode)
        checkedEmbedProviders.remove(key)
        backgroundDiscoveryJobs.remove(key)?.cancel()
    }

    internal fun clearAllEmbedProbeStateForTest() {
        checkedEmbedProviders.clear()
        backgroundDiscoveryJobs.values.forEach { it.cancel() }
        backgroundDiscoveryJobs.clear()
        primaryExtractorOverrideForTest = null
        hdHubExtractorOverrideForTest = null
        moviesModExtractorOverrideForTest = null
        metadataResolverOverrideForTest = null
        HdHub4uProvider.resetForTest()
        MoviesModProvider.resetForTest()
        ProviderCloudSupport.resetForTest()
        mediaMetaCache.clear()
    }

    private fun markEmbedChecked(tmdbId: Int, isTv: Boolean, season: Int, episode: Int, providerId: String) {
        val key = StreamCacheManager.makeKey(tmdbId, isTv, season, episode)
        val set = checkedEmbedProviders.getOrPut(key) { java.util.Collections.synchronizedSet(mutableSetOf()) }
        set.add(providerId.lowercase())
    }

    /**
     * Checks VidLink and VidFast asynchronously in the background without blocking primary playback
     * so both servers appear in the Server selection sheet if available for this movie/episode.
     */
    fun ensureBackgroundEmbedServers(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        existingStreams: List<StreamItem> = emptyList()
    ) {
        if (tmdbId <= 0) return
        val key = StreamCacheManager.makeKey(tmdbId, isTv, season, episode)
        val existingJob = backgroundDiscoveryJobs[key]
        if (existingJob != null && existingJob.isActive) return

        val checkedSet = checkedEmbedProviders.getOrPut(key) {
            java.util.Collections.synchronizedSet(mutableSetOf())
        }
        existingStreams.forEach { stream ->
            if (stream.providerId.equals("vidlink", true) || stream.providerId.equals("vidfast", true)) {
                checkedSet.add(stream.providerId.lowercase())
            }
        }
        val activeFeatureFlags = runCatching {
            RemoteConfigManager.getInstance(ZenithApp.instance.applicationContext).config.value.features
        }.getOrDefault(RemoteFeatureFlags())
        val allowVidLink = activeFeatureFlags.enableVidLinkFallback
        val allowVidFast = activeFeatureFlags.enableVidFastFallback
        if (!allowVidLink) checkedSet.add("vidlink")
        if (!allowVidFast) checkedSet.add("vidfast")
        if ("vidlink" in checkedSet && "vidfast" in checkedSet) return

        val job = backgroundScope.launch {
            try {
                if (checkedSet.add("vidlink")) {
                    val vidLinkStreams = resolveVidLinkFallback(tmdbId, title, isTv, season, episode)
                    if (vidLinkStreams.isNotEmpty()) {
                        _backgroundStreamUpdates.tryEmit(
                            BackgroundStreamsUpdate(tmdbId, isTv, season, episode, vidLinkStreams)
                        )
                    }
                }
                if (checkedSet.add("vidfast")) {
                    val vidFastStreams = resolveVidFastFallback(tmdbId, title, isTv, season, episode)
                    if (vidFastStreams.isNotEmpty()) {
                        _backgroundStreamUpdates.tryEmit(
                            BackgroundStreamsUpdate(tmdbId, isTv, season, episode, vidFastStreams)
                        )
                    }
                }
            } finally {
                backgroundDiscoveryJobs.remove(key)
            }
        }
        backgroundDiscoveryJobs[key] = job
    }

    private suspend fun resolveEmbedFallback(
        providerLabel: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {},
        extractor: suspend ((StreamItem) -> Unit) -> List<StreamItem>
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        try {
            val resolved = extractor { item ->
                StreamCacheManager.addStream(tmdbId, isTv, season, episode, item)
                onStreamFound(item)
            }
            sortStreams(resolved)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$providerLabel extraction error: ${e.message}")
            emptyList()
        }
    }

    /**
     * Finds a refreshed stream matching [originalStream] on the same server/quality after
     * a signed CDN link expires mid-playback, rejecting identical dead URLs.
     */
    fun findRefreshedMatch(
        originalStream: StreamItem,
        refreshedStreams: List<StreamItem>
    ): StreamItem? {
        val candidates = refreshedStreams.filter {
            it.url.isNotBlank() && it.url != originalStream.url
        }
        if (candidates.isEmpty()) return null

        return candidates.firstOrNull {
            it.providerId.equals(originalStream.providerId, ignoreCase = true) &&
                it.serverName.equals(originalStream.serverName, ignoreCase = true)
        } ?: candidates.firstOrNull {
            it.serverName.equals(originalStream.serverName, ignoreCase = true)
        } ?: candidates.firstOrNull {
            it.qualityBadge.equals(originalStream.qualityBadge, ignoreCase = true) &&
                it.audioInfo.equals(originalStream.audioInfo, ignoreCase = true)
        } ?: candidates.firstOrNull {
            it.providerId.equals(originalStream.providerId, ignoreCase = true)
        }
    }

    private suspend fun resolveMediaMetadata(
        tmdbId: Int,
        initialTitle: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): ResolvedMediaMeta = supervisorScope {
        var cleanTitle = initialTitle.replace(Regex("""\s*-\s*S\d+E\d+.*"""), "").trim()
        var imdbId = ""
        var releaseDate = ""

        val tmdbDetailsJob = async {
            try {
                if (isTv) {
                    val details = TmdbApiService.instance.getTvDetails(tmdbId)
                    if (details.name.isNotBlank()) cleanTitle = details.name
                    releaseDate = details.firstAirDate.orEmpty()
                } else {
                    val details = TmdbApiService.instance.getMovieDetails(tmdbId)
                    if (details.title.isNotBlank()) cleanTitle = details.title
                    releaseDate = details.releaseDate.orEmpty()
                }
            } catch (_: Exception) {}
        }

        val externalIdsJob = async {
            try {
                val ext = if (isTv) {
                    TmdbApiService.instance.getTvExternalIds(tmdbId)
                } else {
                    TmdbApiService.instance.getMovieExternalIds(tmdbId)
                }
                imdbId = ext.imdbId.orEmpty()
            } catch (_: Exception) {}
        }

        tmdbDetailsJob.await()
        externalIdsJob.await()

        // Fallback to db.wecollege.net proxy if TMDB external_ids or releaseDate wasn't resolved
        if (imdbId.isBlank() || releaseDate.isBlank()) {
            try {
                val url = "https://db.wecollege.net/3/${if (isTv) "tv" else "movie"}/$tmdbId?append_to_response=external_ids"
                val req = Request.Builder()
                    .url(url)
                    .header("Referer", "https://www.movy.sx/")
                    .header("Origin", "https://www.movy.sx")
                    .build()
                metaClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val json = JSONObject(resp.body?.string().orEmpty())
                        if (cleanTitle.isBlank()) {
                            cleanTitle = json.optString("title").ifBlank { json.optString("name", initialTitle) }
                        }
                        if (releaseDate.isBlank()) {
                            releaseDate = json.optString("release_date").ifBlank { json.optString("first_air_date") }
                        }
                        if (imdbId.isBlank()) {
                            imdbId = json.optJSONObject("external_ids")?.optString("imdb_id").orEmpty()
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        val year = releaseDate.take(4)
        ResolvedMediaMeta(
            tmdbId = tmdbId,
            imdbId = imdbId,
            title = cleanTitle.ifBlank { initialTitle },
            year = year,
            releaseDate = releaseDate,
            isTv = isTv,
            season = season,
            episode = episode
        )
    }
}
