package com.oam.zenithmovies.data.provider

import android.util.Log
import com.oam.zenithmovies.ZenithApp
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.data.api.TmdbApiService
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager
import com.oam.zenithmovies.data.remoteconfig.RemoteFeatureFlags
import com.oam.zenithmovies.data.repository.PlaybackServerPreferenceManager
import com.oam.zenithmovies.data.repository.ServerPreference
import com.oam.zenithmovies.data.repository.StreamPreferencePolicy
import com.oam.zenithmovies.data.repository.StreamingSourceMode
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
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
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList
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
    private const val HEDGE_DELAY_MS = 2_500L
    private const val MOVIEBOX_HEDGE_DELAY_MS = 1_500L
    private const val MAX_BACKGROUND_EMBED_PROBES = 3
    private val DEFERRED_DIRECT_IDS = setOf(
        "moviebox_web", "freekz", "vidvault", "fmovies", "vegaplay", "zxcstream", "vidrift", "cinesrc", "bingeapi", "vidsrc_mov", "vidprime", "vidrock", "castle", "cinejoy", "movy", "netout", "bingr", "seven_movies", "arrow_tv", "dahmer_tv"
    )

    private data class EmbedProviderSpec(
        val id: String,
        val displayName: String,
        val isFlagEnabled: (RemoteFeatureFlags) -> Boolean,
        val extractor: suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int, onStreamFound: (StreamItem) -> Unit) -> List<StreamItem>
    )

    private val EMBED_PROVIDER_SPECS: List<EmbedProviderSpec> = listOf(
        EmbedProviderSpec("vidy", "Vidy", { it.enableVidyFallback }) { id, t, tv, s, e, cb ->
            VidyProvider.extractStreams(id, t, tv, s, e, cb)
        },
        EmbedProviderSpec("vidlink", "VidLink", { it.enableVidLinkFallback }) { id, t, tv, s, e, cb ->
            VidLinkProvider.extractStreams(id, t, tv, s, e, cb)
        },
        EmbedProviderSpec("vidfast", "VidFast", { it.enableVidFastFallback }) { id, t, tv, s, e, cb ->
            VidFastProvider.extractStreams(id, t, tv, s, e, cb)
        }
    )

    private val EMBED_SPEC_BY_ID: Map<String, EmbedProviderSpec> = EMBED_PROVIDER_SPECS.associateBy { it.id }

    private class ResolutionSubscriber(
        val preferredServer: ServerPreference?,
        val preferredAudio: String?,
        val onStatusUpdate: (String) -> Unit,
        val onFirstStream: (StreamItem) -> Unit,
        val onStreamsUpdated: (List<StreamItem>) -> Unit
    ) {
        val firstDelivered = AtomicBoolean(false)
    }

    private class InFlightResolution(
        val key: String
    ) {
        val subscribers = CopyOnWriteArrayList<ResolutionSubscriber>()
        val lock = Any()
        @Volatile
        var latestStatus: String? = null
        var firstEmittedItem: StreamItem? = null
        var rawCollectedSnapshot: List<StreamItem> = emptyList()
        val deferred = CompletableDeferred<List<StreamItem>>()
        @Volatile
        var job: Job? = null
    }

    private val inFlightResolutions = java.util.concurrent.ConcurrentHashMap<String, InFlightResolution>()

    data class ResolvedMediaMeta(
        val tmdbId: Int,
        val imdbId: String,
        val title: String,
        val year: String,
        val releaseDate: String,
        val isTv: Boolean,
        val season: Int,
        val episode: Int,
        val originalLanguage: String? = null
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

    @Volatile
    internal var excludedQualitiesOverrideForTest: Set<String>? = null

    @Volatile
    internal var enabledProviderOrderOverrideForTest: List<String>? = null

    @Volatile
    internal var streamingSourceModeOverrideForTest: StreamingSourceMode? = null

    @Volatile
    internal var autoFallbackToOttOverrideForTest: Boolean? = null

    private fun activeExcludedQualities(): Set<String> {
        excludedQualitiesOverrideForTest?.let { return it }
        return runCatching {
            PlaybackServerPreferenceManager.getInstance(ZenithApp.instance.applicationContext).getExcludedQualities()
        }.getOrDefault(emptySet())
    }

    private fun activeEnabledProviderOrder(): List<String> {
        enabledProviderOrderOverrideForTest?.let { return it }
        return runCatching {
            PlaybackServerPreferenceManager.getInstance(ZenithApp.instance.applicationContext).getEffectiveEnabledProviders()
        }.getOrDefault(StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER)
    }

    private fun activeStreamingSourceMode(): StreamingSourceMode {
        streamingSourceModeOverrideForTest?.let { return it }
        return runCatching {
            PlaybackServerPreferenceManager.getInstance(ZenithApp.instance.applicationContext).getStreamingSourceMode()
        }.getOrDefault(StreamingSourceMode.MULTI_CLOUD)
    }

    private fun isAutoFallbackToOttEnabled(): Boolean {
        autoFallbackToOttOverrideForTest?.let { return it }
        return runCatching {
            PlaybackServerPreferenceManager.getInstance(ZenithApp.instance.applicationContext).isAutoFallbackToOttMirrorsEnabled()
        }.getOrDefault(true)
    }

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
        allowWafPrompt: Boolean = true,
        bypassOttMirrorMode: Boolean = false,
        onStatusUpdate: (String) -> Unit = {},
        onFirstStream: (StreamItem) -> Unit,
        onStreamsUpdated: (List<StreamItem>) -> Unit
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        val sourceMode = if (bypassOttMirrorMode) {
            StreamingSourceMode.MULTI_CLOUD
        } else {
            activeStreamingSourceMode()
        }

        // 0. Ultra-Fast Cache Hit: if streams were already discovered or pre-fetched, emit immediately!
        val cached = StreamCacheManager.get(tmdbId, isTv, season, episode)
        if (!cached.isNullOrEmpty()) {
            onStatusUpdate("Loaded cached mirrors — picking fastest server...")
            val sortedCached = sortStreams(cached, preferredServer, preferredAudio)
            Log.i(TAG, "Instant StreamCacheManager hit for tmdbId=$tmdbId (${sortedCached.size} streams). Starting playback immediately!")
            onStreamsUpdated(sortedCached)
            val fastFirst = sortedCached.firstOrNull { !ProviderCloudSupport.isLowReliabilityOrNoRangeStream(it.serverName, it.url) }
                ?: sortedCached.firstOrNull { !it.serverName.equals("GDrive (download only)", ignoreCase = true) }
                ?: sortedCached.firstOrNull()
            if (fastFirst != null) {
                onFirstStream(fastFirst)
            }
            if (includeBackgroundEmbeds && sourceMode == StreamingSourceMode.MULTI_CLOUD) {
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

        // 0b. Coalesce duplicate concurrent calls (e.g. MovieDetailsScreen + PlayerActivity opening together)
        if (tmdbId > 0) {
            val flightKey = "${sourceMode.id}_${StreamCacheManager.makeKey(tmdbId, isTv, season, episode)}"
            val subscriber = ResolutionSubscriber(
                preferredServer = preferredServer,
                preferredAudio = preferredAudio,
                onStatusUpdate = onStatusUpdate,
                onFirstStream = onFirstStream,
                onStreamsUpdated = onStreamsUpdated
            )
            var createdNew = false
            val flight = inFlightResolutions.compute(flightKey) { _, existing ->
                if (existing != null && !existing.deferred.isCompleted) {
                    existing
                } else {
                    createdNew = true
                    InFlightResolution(flightKey)
                }
            }!!
            flight.subscribers.add(subscriber)

            if (!createdNew) {
                Log.i(TAG, "Joining active MultiProvider resolution for $flightKey instead of duplicating network scrapes")
                flight.latestStatus?.let { onStatusUpdate(it) }
                val (snapshotCopy, firstCopy) = synchronized(flight.lock) {
                    flight.rawCollectedSnapshot to flight.firstEmittedItem
                }
                if (snapshotCopy.isNotEmpty()) {
                    subscriber.onStreamsUpdated(sortStreams(snapshotCopy, preferredServer, preferredAudio))
                }
                if (firstCopy != null && subscriber.firstDelivered.compareAndSet(false, true)) {
                    subscriber.onFirstStream(firstCopy)
                }
                return@withContext try {
                    val result = flight.deferred.await()
                    val sortedForCaller = sortStreams(result, preferredServer, preferredAudio)
                    if (includeBackgroundEmbeds && sourceMode == StreamingSourceMode.MULTI_CLOUD && sortedForCaller.isNotEmpty()) {
                        val metaTitle = initialTitle.replace(Regex("""\s*-\s*S\d+E\d+.*"""), "").replace(Regex("""\s*\([S\d:E\d\s-]+\).*"""), "").trim()
                        ensureBackgroundEmbedServers(
                            tmdbId = tmdbId,
                            title = metaTitle.ifBlank { initialTitle },
                            isTv = isTv,
                            season = season,
                            episode = episode,
                            existingStreams = sortedForCaller
                        )
                    }
                    sortedForCaller
                } finally {
                    flight.subscribers.remove(subscriber)
                }
            }

            val resolutionJob = backgroundScope.launch {
                try {
                    val rawResults = executeResolveAllStreams(
                        tmdbId = tmdbId,
                        initialTitle = initialTitle,
                        isTv = isTv,
                        season = season,
                        episode = episode,
                        imdbId = imdbId,
                        releaseYear = releaseYear,
                        preferredServer = preferredServer,
                        preferredAudio = preferredAudio,
                        includeBackgroundEmbeds = includeBackgroundEmbeds,
                        allowWafPrompt = allowWafPrompt,
                        bypassOttMirrorMode = bypassOttMirrorMode,
                        onStatusUpdate = { status ->
                            flight.latestStatus = status
                            for (sub in flight.subscribers) {
                                sub.onStatusUpdate(status)
                            }
                        },
                        onFirstStream = { firstItem ->
                            synchronized(flight.lock) {
                                if (flight.firstEmittedItem == null) {
                                    flight.firstEmittedItem = firstItem
                                }
                            }
                            for (sub in flight.subscribers) {
                                if (sub.firstDelivered.compareAndSet(false, true)) {
                                    sub.onFirstStream(firstItem)
                                }
                            }
                        },
                        onStreamsUpdated = { updated ->
                            synchronized(flight.lock) {
                                flight.rawCollectedSnapshot = updated
                            }
                            for (sub in flight.subscribers) {
                                sub.onStreamsUpdated(sortStreams(updated, sub.preferredServer, sub.preferredAudio))
                            }
                        }
                    )
                    flight.deferred.complete(rawResults)
                } catch (e: CancellationException) {
                    flight.deferred.cancel(e)
                } catch (e: Exception) {
                    flight.deferred.completeExceptionally(e)
                } finally {
                    inFlightResolutions.remove(flightKey, flight)
                }
            }
            flight.job = resolutionJob

            return@withContext try {
                val result = flight.deferred.await()
                val sortedForCaller = sortStreams(result, preferredServer, preferredAudio)
                if (includeBackgroundEmbeds && sourceMode == StreamingSourceMode.MULTI_CLOUD && sortedForCaller.isNotEmpty()) {
                    val metaTitle = initialTitle.replace(Regex("""\s*-\s*S\d+E\d+.*"""), "").replace(Regex("""\s*\([S\d:E\d\s-]+\).*"""), "").trim()
                    ensureBackgroundEmbedServers(
                        tmdbId = tmdbId,
                        title = metaTitle.ifBlank { initialTitle },
                        isTv = isTv,
                        season = season,
                        episode = episode,
                        existingStreams = sortedForCaller
                    )
                }
                sortedForCaller
            } finally {
                flight.subscribers.remove(subscriber)
            }
        }

        executeResolveAllStreams(
            tmdbId = tmdbId,
            initialTitle = initialTitle,
            isTv = isTv,
            season = season,
            episode = episode,
            imdbId = imdbId,
            releaseYear = releaseYear,
            preferredServer = preferredServer,
            preferredAudio = preferredAudio,
            includeBackgroundEmbeds = includeBackgroundEmbeds,
            allowWafPrompt = allowWafPrompt,
            bypassOttMirrorMode = bypassOttMirrorMode,
            onStatusUpdate = onStatusUpdate,
            onFirstStream = onFirstStream,
            onStreamsUpdated = onStreamsUpdated
        )
    }

    private suspend fun executeResolveAllStreams(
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
        allowWafPrompt: Boolean = true,
        bypassOttMirrorMode: Boolean = false,
        onStatusUpdate: (String) -> Unit = {},
        onFirstStream: (StreamItem) -> Unit,
        onStreamsUpdated: (List<StreamItem>) -> Unit
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        ProviderCloudSupport.allowInteractiveWafPrompt = allowWafPrompt
        onStatusUpdate("Matching title metadata (TMDB / IMDb)...")

        // Fast-path metadata: skip TMDB network calls if already supplied by caller
        val meta = if (tmdbId > 0 && !releaseYear.isNullOrBlank() && (isTv || !imdbId.isNullOrBlank())) {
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
                ?: (if (tmdbId > 0) mediaMetaCache[tmdbId]?.copy(season = season, episode = episode) else null)
                ?: resolveMediaMetadata(tmdbId, initialTitle, isTv, season, episode).also {
                    if (tmdbId > 0) {
                        mediaMetaCache[tmdbId] = it
                    }
                    if (it.tmdbId > 0 && it.tmdbId != tmdbId) {
                        mediaMetaCache[it.tmdbId] = it
                    }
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

                    val isPlayableDirect = item.mediaType == StreamMediaType.HLS ||
                        !ProviderCloudSupport.isLowReliabilityOrNoRangeStream(item.serverName, item.url)

                    if (isServerMatch) {
                        shouldEmitFirst = true
                        firstEmitted.set(true)
                    } else if (isPlayableDirect && item.serverName == "CF Storage" && firstEmitted.compareAndSet(false, true)) {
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
                onStatusUpdate("Found ${snapshot.size} mirror(s) — probing fastest CDN...")
                onStreamsUpdated(snapshot)
                if (shouldEmitFirst) {
                    Log.i(TAG, "Fast stream ready from ${item.serverName} [${item.providerName}]: ${item.url}")
                    onFirstStream(item)
                }
            }
        }

        val activeFeatureFlags = runCatching {
            RemoteConfigManager.getInstance(ZenithApp.instance.applicationContext).config.value.features
        }.getOrDefault(RemoteFeatureFlags())

        val enabledOrder = activeEnabledProviderOrder()
        val isCustomOrder = StreamPreferencePolicy.isCustomProviderOrder(enabledOrder)
        val filteredOrder = enabledOrder.filter { id ->
            if (ProviderCloudSupport.isProviderDisabledRemotely(id)) return@filter false
            when (id) {
                "moviebox_web" -> activeFeatureFlags.enableMovieBoxFallback
                else -> EMBED_SPEC_BY_ID[id]?.isFlagEnabled?.invoke(activeFeatureFlags) ?: true
            }
        }

        suspend fun runExtractor(providerId: String) {
            try {
                val hasTestOverride = when (providerId) {
                    "vegamovies" -> primaryExtractorOverrideForTest != null
                    "hdhub4u" -> hdHubExtractorOverrideForTest != null
                    "moviesmod" -> moviesModExtractorOverrideForTest != null
                    else -> false
                }
                if (!hasTestOverride && RemoteJsProviderRunner.hasExtractOverride(providerId)) {
                    onStatusUpdate("Searching ${RemoteJsProviderRunner.displayNameForProvider(providerId)}...")
                    val remoteStreams = RemoteJsProviderRunner.extractStreamsOrNull(
                        providerId = providerId,
                        tmdbId = meta.tmdbId,
                        imdbId = meta.imdbId,
                        title = meta.title,
                        year = meta.year,
                        isTv = meta.isTv,
                        season = meta.season,
                        episode = meta.episode,
                        onStreamFound = handleFound
                    )
                    if (remoteStreams != null) {
                        return
                    }
                }
                when (providerId) {
                    "vegamovies" -> {
                        onStatusUpdate("Searching VegaMovies & MoviesDrive clouds...")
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
                    }
                    "hdhub4u" -> {
                        onStatusUpdate("Searching HDHub4u cloud mirrors...")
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
                    }
                    "moviesmod" -> {
                        onStatusUpdate("Searching MoviesMod mirrors...")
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
                    }
                    "moviebox_web" -> {
                        onStatusUpdate("Searching MovieBox Web streams...")
                        MovieBoxWebProvider.extractStreams(
                            imdbId = meta.imdbId,
                            title = meta.title,
                            year = meta.year,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    "freekz" -> {
                        onStatusUpdate("Searching Freekz StreamHub...")
                        FreekzProvider.extractStreams(
                            title = meta.title,
                            year = meta.year,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    "vidvault" -> {
                        onStatusUpdate("Searching VidVault direct CDN...")
                        VidVaultProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    "fmovies" -> {
                        onStatusUpdate("Searching FMovies 4K/Multi-Audio servers...")
                        FMoviesProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    "vegaplay" -> {
                        onStatusUpdate("Searching VegaPlay Multi-Audio HLS servers...")
                        VegaPlayProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            imdbId = meta.imdbId,
                            title = meta.title,
                            year = meta.year,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    "zxcstream" -> {
                        onStatusUpdate("Searching ZxcStream 4K & Multi-Audio servers...")
                        ZxcStreamProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            year = meta.year,
                            imdbId = meta.imdbId,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    "vidrift" -> {
                        onStatusUpdate("Searching VidRift multi-lane 1080p & multi-audio servers...")
                        VidRiftProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            originalLanguage = meta.originalLanguage,
                            onStreamFound = handleFound
                        )
                    }
                    "cinesrc" -> {
                        onStatusUpdate("Searching CineSrc Nebula & multi-server HLS...")
                        CineSrcProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            originalLanguage = meta.originalLanguage,
                            onStreamFound = handleFound
                        )
                    }
                    "bingeapi" -> {
                        onStatusUpdate("Searching BingeAPI 4K & multi-audio servers...")
                        BingeApiProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            originalLanguage = meta.originalLanguage,
                            onStreamFound = handleFound
                        )
                    }
                    "vidsrc_mov" -> {
                        onStatusUpdate("Searching VidSrc.mov 1080p adaptive streams...")
                        VidSrcMovProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            imdbId = meta.imdbId,
                            originalLanguage = meta.originalLanguage,
                            onStreamFound = handleFound
                        )
                    }
                    "vidprime" -> {
                        onStatusUpdate("Searching VidPrime Echo, Nimbus & Quasar adaptive HLS...")
                        VidPrimeProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            imdbId = meta.imdbId,
                            originalLanguage = meta.originalLanguage,
                            onStreamFound = handleFound
                        )
                    }
                    "vidrock" -> {
                        onStatusUpdate("Searching VidRock multi-quality adaptive HLS & multi-audio servers...")
                        VidRockProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            imdbId = meta.imdbId,
                            originalLanguage = meta.originalLanguage,
                            onStreamFound = handleFound
                        )
                    }
                    "castle" -> {
                        onStatusUpdate("Searching Castle fast streams...")
                        CastleProvider.extractStreams(
                            title = meta.title,
                            year = meta.year,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    "cinejoy" -> {
                        onStatusUpdate("Searching Cinejoy 4K/HD lanes...")
                        CinejoyProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    "movy" -> {
                        onStatusUpdate("Searching Movy multi-region CDNs...")
                        MovyProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            year = meta.year,
                            imdbId = meta.imdbId,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    "netout" -> {
                        onStatusUpdate("Searching NetOut multi-audio HLS...")
                        NetOutProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    "bingr" -> {
                        onStatusUpdate("Searching Bingr Edge HLS...")
                        BingrProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    "seven_movies" -> {
                        onStatusUpdate("Searching 7Movies & Cinezo...")
                        SevenMoviesProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    "arrow_tv" -> {
                        onStatusUpdate("Searching ArrowTV VidCine...")
                        ArrowTvProvider.extractStreams(
                            tmdbId = meta.tmdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    "dahmer_tv" -> {
                        onStatusUpdate("Searching DahmerMovies...")
                        DahmerTvProvider.extractStreams(
                            imdbId = meta.imdbId,
                            title = meta.title,
                            isTv = meta.isTv,
                            season = meta.season,
                            episode = meta.episode,
                            onStreamFound = handleFound
                        )
                    }
                    else -> {
                        val embedSpec = EMBED_SPEC_BY_ID[providerId]
                        if (embedSpec != null) {
                            onStatusUpdate("Scanning ${embedSpec.displayName} adaptive HLS...")
                            markEmbedChecked(meta.tmdbId, meta.isTv, meta.season, meta.episode, embedSpec.id)
                            resolveEmbedFallbackById(
                                providerId = embedSpec.id,
                                tmdbId = meta.tmdbId,
                                title = meta.title,
                                isTv = meta.isTv,
                                season = meta.season,
                                episode = meta.episode,
                                onStreamFound = handleFound
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "$providerId extraction error: ${e.message}")
            }
        }

        val sourceMode = if (bypassOttMirrorMode) {
            StreamingSourceMode.MULTI_CLOUD
        } else {
            activeStreamingSourceMode()
        }
        if (sourceMode == StreamingSourceMode.OTT_MIRRORS) {
            Log.i(TAG, "StreamingSourceMode=OTT_MIRRORS active — routing '${meta.title}' to OTT Mirror HLS servers")
            OttMirrorStreamResolver.extractStreams(
                title = meta.title,
                year = meta.year,
                isTv = meta.isTv,
                season = meta.season,
                episode = meta.episode,
                onStatusUpdate = onStatusUpdate,
                onStreamFound = handleFound
            )
            val finalSorted = synchronized(lock) { sortStreams(collectedStreams, preferredServer, preferredAudio) }
            Log.i(TAG, "OTT Mirror resolution complete: ${finalSorted.size} HLS stream(s) found")
            if (finalSorted.isNotEmpty()) {
                if (firstEmitted.compareAndSet(false, true)) {
                    onFirstStream(finalSorted.first())
                }
                return@withContext finalSorted
            }
            Log.i(TAG, "OTT Mirror returned 0 fast streams for '${meta.title}' — falling through to cloud mirrors")
            onStatusUpdate("Session syncing — checking fast cloud mirrors...")
        }

        val embedIds = EMBED_SPEC_BY_ID.keys
        val directQueue = filteredOrder.filter { it !in embedIds }
        val embedQueue = filteredOrder.filter { it in embedIds }
        val primaryId = if (isCustomOrder) {
            filteredOrder.firstOrNull()
        } else {
            directQueue.firstOrNull() ?: embedQueue.firstOrNull()
        }

        if (primaryId != null) {
            val remainingDirect = directQueue.filter { it != primaryId }
            val secondaryDirect = remainingDirect.filter { it !in DEFERRED_DIRECT_IDS }
            val deferredDirect = remainingDirect.filter { it in DEFERRED_DIRECT_IDS }

            supervisorScope {
                val primaryJob = async { runExtractor(primaryId) }
                withTimeoutOrNull(HEDGE_DELAY_MS) { primaryJob.await() }

                var secondaryJobs: List<Deferred<Unit>> = emptyList()
                var deferredJobs: List<Deferred<Unit>> = emptyList()
                if (synchronized(lock) { collectedStreams.isEmpty() } && remainingDirect.isNotEmpty()) {
                    secondaryJobs = secondaryDirect.map { id -> async { runExtractor(id) } }
                    if (secondaryJobs.isNotEmpty()) {
                        withTimeoutOrNull(MOVIEBOX_HEDGE_DELAY_MS) { secondaryJobs.awaitAll() }
                    }
                    if (deferredDirect.isNotEmpty() && synchronized(lock) { collectedStreams.isEmpty() }) {
                        Log.i(TAG, "Hedge fallback to fast direct providers (${deferredDirect.joinToString(",")}) for '${meta.title}'...")
                        deferredJobs = deferredDirect.map { id -> async { runExtractor(id) } }
                    }
                }
                primaryJob.await()
                secondaryJobs.awaitAll()
                deferredJobs.awaitAll()
            }
        }

        // Fallback to remaining enabled embed providers if still empty
        for (embedId in embedQueue) {
            if (embedId == primaryId) continue
            if (synchronized(lock) { collectedStreams.isNotEmpty() }) break
            Log.i(TAG, "Falling back to $embedId for '${meta.title}'...")
            runExtractor(embedId)
        }

        // Smart Auto-Fallback to OTT Mirror HLS servers when all cloud & embed sources return 0 streams
        if (synchronized(lock) { collectedStreams.isEmpty() } && isAutoFallbackToOttEnabled()) {
            Log.i(TAG, "Cloud providers returned 0 streams for '${meta.title}'; auto-falling back to OTT Mirror HLS servers...")
            OttMirrorStreamResolver.extractStreams(
                title = meta.title,
                year = meta.year,
                isTv = meta.isTv,
                season = meta.season,
                episode = meta.episode,
                onStatusUpdate = onStatusUpdate,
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
        if (includeBackgroundEmbeds && sourceMode == StreamingSourceMode.MULTI_CLOUD && finalSorted.isNotEmpty()) {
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
        val distinctStreams = streams.distinctBy { it.url }
        val filteredStreams = StreamPreferencePolicy.filterExcludedQualities(
            streams = distinctStreams,
            excludedQualities = activeExcludedQualities()
        )
        val enabledOrder = activeEnabledProviderOrder()
        val hasCustomProviderOrder = StreamPreferencePolicy.isCustomProviderOrder(enabledOrder)
        val banditPicker = runCatching {
            com.oam.zenithmovies.ai.StreamBanditPicker.getInstance(ZenithApp.instance)
        }.getOrNull()

        return filteredStreams.sortedWith(
            compareBy<StreamItem> { item ->
                if (com.oam.zenithmovies.core.network.RemoteSourceFailures.isHostUnreachable(item.url)) 1 else 0
            }.thenBy { item ->
                if (preferredServer != null && item.serverName.equals(preferredServer.serverName, ignoreCase = true)) 0 else 1
            }.thenBy { item ->
                if (preferredAudio != null && item.audioInfo.contains(preferredAudio, ignoreCase = true)) 0 else 1
            }.thenBy { item ->
                if (hasCustomProviderOrder) StreamPreferencePolicy.providerPriorityRank(item.providerId, enabledOrder) else 0
            }.thenBy { item ->
                val banditOffset = banditPicker?.getArbiterBonusPoints(item)?.let { -it / 140.0 } ?: 0.0
                serverPriorityScore(item).toDouble() + banditOffset
            }.thenByDescending { item ->
                qualityTierScore(item)
            }.thenByDescending { item ->
                ProviderCloudSupport.streamReliabilityScore(item)
            }
        )
    }

    internal fun serverPriorityScore(item: StreamItem): Int {
        if (item.providerId.lowercase() in EMBED_SPEC_BY_ID) {
            return 9
        }
        return when {
            item.serverName.equals("GDrive (download only)", ignoreCase = true) ||
                item.serverName.equals("Instant Download", ignoreCase = true) ||
                item.url.contains("googleusercontent.com", ignoreCase = true) -> 10
            item.serverName.equals("CF Storage", ignoreCase = true) ->
                if (ProviderCloudSupport.isThrottledFslR2Url(item.url)) 3 else 1
            item.serverName.equals("Pixeldrain", ignoreCase = true) -> 2
            item.serverName.equals("CF Mirror", ignoreCase = true) -> 3
            item.serverName.equals("Gofile", ignoreCase = true) -> 4
            item.serverName.equals("CF Worker", ignoreCase = true) ||
                ProviderCloudSupport.isWorkersDevUrl(item.url) -> 6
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

    fun getEnabledEmbedFallbackIds(): List<String> {
        val activeFeatureFlags = runCatching {
            RemoteConfigManager.getInstance(ZenithApp.instance.applicationContext).config.value.features
        }.getOrDefault(RemoteFeatureFlags())
        return activeEnabledProviderOrder().filter { id ->
            val spec = EMBED_SPEC_BY_ID[id] ?: return@filter false
            !ProviderCloudSupport.isProviderDisabledRemotely(id) && spec.isFlagEnabled(activeFeatureFlags)
        }
    }

    fun getEmbedDisplayName(providerId: String): String =
        EMBED_SPEC_BY_ID[providerId.trim().lowercase()]?.displayName ?: providerId

    /**
     * Unified fallback resolver for all TMDB-based embed providers (`vidy`, `vidlink`, `vidfast`).
     */
    suspend fun resolveEmbedFallbackById(
        providerId: String,
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> {
        val spec = EMBED_SPEC_BY_ID[providerId.trim().lowercase()] ?: return emptyList()
        return resolveEmbedFallback(
            providerLabel = spec.displayName,
            tmdbId = tmdbId,
            isTv = isTv,
            season = season,
            episode = episode,
            onStreamFound = onStreamFound
        ) { cacheAndForward ->
            spec.extractor(tmdbId, title, isTv, season, episode, cacheAndForward)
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
    ): List<StreamItem> = resolveEmbedFallbackById(
        providerId = "vidlink",
        tmdbId = tmdbId,
        title = title,
        isTv = isTv,
        season = season,
        episode = episode,
        onStreamFound = onStreamFound
    )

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
    ): List<StreamItem> = resolveEmbedFallbackById(
        providerId = "vidfast",
        tmdbId = tmdbId,
        title = title,
        isTv = isTv,
        season = season,
        episode = episode,
        onStreamFound = onStreamFound
    )

    /**
     * Resolves download streams exclusively from **HDHub4u** (`hdhub4u`) using download-mode
     * extraction (480p / 720p / 1080p / 4K + multi-mirror preservation) and caches non-empty
     * results per `(tmdbId, isTv, season, episode)` in [StreamCacheManager].
     */
    suspend fun resolveDownloadPrimaryHdhub4u(
        tmdbId: Int,
        initialTitle: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        imdbId: String? = null,
        releaseYear: String? = null,
        preferredAudio: String? = null,
        onStreamsUpdated: (List<StreamItem>) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (tmdbId > 0) {
            val cached = StreamCacheManager.getDownloadPrimary(tmdbId, isTv, season, episode)
            if (!cached.isNullOrEmpty()) {
                val sortedCached = sortStreams(cached, preferredAudio = preferredAudio)
                onStreamsUpdated(sortedCached)
                return@withContext sortedCached
            }
        }

        val resolvedMeta = if (imdbId.isNullOrBlank() || releaseYear.isNullOrBlank()) {
            metadataResolverOverrideForTest?.invoke(tmdbId, initialTitle, isTv, season, episode)
                ?: resolveMediaMetadata(tmdbId, initialTitle, isTv, season, episode)
        } else {
            null
        }

        val effectiveTitle = resolvedMeta?.title?.takeIf { it.isNotBlank() } ?: initialTitle
            .replace(Regex("""\s*-\s*S\d+E\d+.*"""), "")
            .replace(Regex("""\s*\([S\d:E\d\s-]+\).*"""), "")
            .trim()
        val effectiveImdb = imdbId?.takeIf { it.isNotBlank() } ?: resolvedMeta?.imdbId.orEmpty()
        val effectiveYear = releaseYear?.takeIf { it.isNotBlank() } ?: resolvedMeta?.year.orEmpty()

        val collected = mutableListOf<StreamItem>()
        val seenUrls = mutableSetOf<String>()
        val lock = Any()

        val handleFound: (StreamItem) -> Unit = { item ->
            if (item.url.startsWith("http", ignoreCase = true)) {
                val snapshot = synchronized(lock) {
                    if (seenUrls.add(item.url)) {
                        collected.add(item)
                        sortStreams(collected.toList(), preferredAudio = preferredAudio)
                    } else {
                        null
                    }
                }
                if (snapshot != null) {
                    onStreamsUpdated(snapshot)
                }
            }
        }

        val extracted = try {
            val override = hdHubExtractorOverrideForTest
            if (override != null) {
                override(effectiveImdb, effectiveTitle, effectiveYear, isTv, season, episode, handleFound)
            } else {
                HdHub4uProvider.extractStreams(
                    imdbId = effectiveImdb,
                    title = effectiveTitle,
                    year = effectiveYear,
                    isTv = isTv,
                    season = season,
                    episode = episode,
                    downloadMode = true,
                    onStreamFound = handleFound
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "HDHub4u download-primary resolution failed for '$effectiveTitle': ${e.message}")
            emptyList()
        }

        extracted.forEach(handleFound)
        val finalSorted = synchronized(lock) {
            sortStreams(collected.toList(), preferredAudio = preferredAudio)
        }
        if (tmdbId > 0 && finalSorted.isNotEmpty()) {
            StreamCacheManager.putDownloadPrimary(tmdbId, isTv, season, episode, finalSorted)
        }
        finalSorted
    }

    /**
     * Explicit download fallback used when the user clicks the Fallback Providers action
     * inside the Download menu (e.g., when HDHub4u lacks a title, quality, or working mirror).
     */
    suspend fun resolveDownloadFallback(
        tmdbId: Int,
        initialTitle: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        imdbId: String? = null,
        releaseYear: String? = null,
        preferredAudio: String? = null,
        existingStreams: List<StreamItem> = emptyList(),
        onStreamsUpdated: (List<StreamItem>) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        val seedList = buildList {
            if (tmdbId > 0) {
                StreamCacheManager.getDownloadFallback(tmdbId, isTv, season, episode)?.let { addAll(it) }
                StreamCacheManager.get(tmdbId, isTv, season, episode)?.let { addAll(it) }
            }
            addAll(existingStreams)
        }
            .filter {
                it.url.startsWith("http", ignoreCase = true) &&
                    !it.providerId.equals("hdhub4u", ignoreCase = true)
            }
            .distinctBy { it.url }

        if (seedList.isNotEmpty()) {
            val sortedSeed = sortStreams(seedList, preferredAudio = preferredAudio)
            if (tmdbId > 0) {
                StreamCacheManager.putDownloadFallback(tmdbId, isTv, season, episode, sortedSeed)
            }
            onStreamsUpdated(sortedSeed)
            return@withContext sortedSeed
        }

        val resolved = resolveAllStreams(
            tmdbId = tmdbId,
            initialTitle = initialTitle,
            isTv = isTv,
            season = season,
            episode = episode,
            imdbId = imdbId,
            releaseYear = releaseYear,
            preferredAudio = preferredAudio,
            includeBackgroundEmbeds = false,
            allowWafPrompt = false,
            bypassOttMirrorMode = true,
            onFirstStream = {},
            onStreamsUpdated = { updated ->
                val nonHdhub = updated.filter { !it.providerId.equals("hdhub4u", ignoreCase = true) }
                if (nonHdhub.isNotEmpty()) {
                    onStreamsUpdated(nonHdhub)
                }
            }
        ).filter { !it.providerId.equals("hdhub4u", ignoreCase = true) }

        val finalSorted = sortStreams(resolved, preferredAudio = preferredAudio)
        if (tmdbId > 0 && finalSorted.isNotEmpty()) {
            StreamCacheManager.putDownloadFallback(tmdbId, isTv, season, episode, finalSorted)
        }
        finalSorted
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
        inFlightResolutions.values.forEach { flight ->
            flight.job?.cancel()
            flight.deferred.cancel()
        }
        inFlightResolutions.clear()
        primaryExtractorOverrideForTest = null
        hdHubExtractorOverrideForTest = null
        moviesModExtractorOverrideForTest = null
        metadataResolverOverrideForTest = null
        excludedQualitiesOverrideForTest = null
        enabledProviderOrderOverrideForTest = null
        HdHub4uProvider.resetForTest()
        MoviesModProvider.resetForTest()
        FreekzProvider.resetForTest()
        VidVaultProvider.resetForTest()
        FMoviesProvider.resetForTest()
        VegaPlayProvider.resetForTest()
        ZxcStreamProvider.resetForTest()
        VidRiftProvider.resetForTest()
        CineSrcProvider.resetForTest()
        BingeApiProvider.resetForTest()
        VidSrcMovProvider.resetForTest()
        VidPrimeProvider.resetForTest()
        VidRockProvider.resetForTest()
        CastleProvider.resetForTest()
        CinejoyProvider.resetForTest()
        MovyProvider.resetForTest()
        NetOutProvider.resetForTest()
        BingrProvider.resetForTest()
        SevenMoviesProvider.resetForTest()
        ArrowTvProvider.resetForTest()
        DahmerTvProvider.resetForTest()
        VidyProvider.resetForTest()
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
        val perfModeEnabled = runCatching {
            com.oam.zenithmovies.data.repository.AppearancePreferencesManager
                .getInstance(ZenithApp.instance.applicationContext)
                .currentConfig.performanceModeEnabled
        }.getOrDefault(false)
        if (perfModeEnabled) return

        val key = StreamCacheManager.makeKey(tmdbId, isTv, season, episode)
        val existingJob = backgroundDiscoveryJobs[key]
        if (existingJob != null && existingJob.isActive) return

        val checkedSet = checkedEmbedProviders.getOrPut(key) {
            java.util.Collections.synchronizedSet(mutableSetOf())
        }
        existingStreams.forEach { stream ->
            val pid = stream.providerId.trim().lowercase()
            if (pid in EMBED_SPEC_BY_ID) {
                checkedSet.add(pid)
            }
        }
        val enabledEmbedIds = getEnabledEmbedFallbackIds()
        val candidateIds = enabledEmbedIds
            .filter { it !in checkedSet }
            .take(MAX_BACKGROUND_EMBED_PROBES)
        if (candidateIds.isEmpty()) return

        val job = backgroundScope.launch {
            try {
                for (embedId in candidateIds) {
                    if (!checkedSet.add(embedId)) continue
                    val discovered = resolveEmbedFallbackById(embedId, tmdbId, title, isTv, season, episode)
                    if (discovered.isNotEmpty()) {
                        _backgroundStreamUpdates.tryEmit(
                            BackgroundStreamsUpdate(tmdbId, isTv, season, episode, discovered)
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
        var cleanTitle = initialTitle
            .replace(Regex("""\s*-\s*S\d+E\d+.*"""), "")
            .replace(Regex("""\s*\([S\d:E\d\s-]+\).*"""), "")
            .trim()
        var effectiveTmdbId = tmdbId
        var imdbId = ""
        var releaseDate = ""
        var originalLanguage: String? = null

        if (effectiveTmdbId <= 0 && cleanTitle.isNotBlank()) {
            try {
                if (isTv) {
                    val tvResults = TmdbApiService.instance.searchTv(query = cleanTitle).results
                    val best = tvResults.firstOrNull { TitleMatcher.isTitleMatch(cleanTitle, it.name, isTv = true) }
                        ?: tvResults.firstOrNull()
                    if (best != null) {
                        effectiveTmdbId = best.id
                        if (best.name.isNotBlank()) cleanTitle = best.name
                        releaseDate = best.firstAirDate.orEmpty()
                        originalLanguage = best.originalLanguage?.takeIf { it.isNotBlank() }
                    }
                } else {
                    val movieResults = TmdbApiService.instance.searchMovies(query = cleanTitle).results
                    val best = movieResults.firstOrNull { TitleMatcher.isTitleMatch(cleanTitle, it.title, isTv = false) }
                        ?: movieResults.firstOrNull()
                    if (best != null) {
                        effectiveTmdbId = best.id
                        if (best.title.isNotBlank()) cleanTitle = best.title
                        releaseDate = best.releaseDate.orEmpty()
                        originalLanguage = best.originalLanguage?.takeIf { it.isNotBlank() }
                    }
                }
            } catch (_: Exception) {}
        }

        val tmdbDetailsJob = async {
            if (effectiveTmdbId <= 0) return@async
            try {
                if (isTv) {
                    val details = TmdbApiService.instance.getTvDetails(effectiveTmdbId)
                    if (details.name.isNotBlank()) cleanTitle = details.name
                    if (releaseDate.isBlank()) releaseDate = details.firstAirDate.orEmpty()
                    if (originalLanguage.isNullOrBlank()) originalLanguage = details.originalLanguage?.takeIf { it.isNotBlank() }
                } else {
                    val details = TmdbApiService.instance.getMovieDetails(effectiveTmdbId)
                    if (details.title.isNotBlank()) cleanTitle = details.title
                    if (releaseDate.isBlank()) releaseDate = details.releaseDate.orEmpty()
                    if (originalLanguage.isNullOrBlank()) originalLanguage = details.originalLanguage?.takeIf { it.isNotBlank() }
                }
            } catch (_: Exception) {}
        }

        val externalIdsJob = async {
            if (effectiveTmdbId <= 0) return@async
            try {
                val ext = if (isTv) {
                    TmdbApiService.instance.getTvExternalIds(effectiveTmdbId)
                } else {
                    TmdbApiService.instance.getMovieExternalIds(effectiveTmdbId)
                }
                imdbId = ext.imdbId.orEmpty()
            } catch (_: Exception) {}
        }

        tmdbDetailsJob.await()
        externalIdsJob.await()

        // Fallback to db.wecollege.net proxy if TMDB external_ids or releaseDate wasn't resolved
        if (effectiveTmdbId > 0 && (imdbId.isBlank() || releaseDate.isBlank())) {
            try {
                val proxyBase = ProviderCloudSupport.getDynamicUrl("tmdbProxy", "https://db.wecollege.net").trimEnd('/')
                val url = "$proxyBase/3/${if (isTv) "tv" else "movie"}/$effectiveTmdbId?append_to_response=external_ids"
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
                        if (originalLanguage.isNullOrBlank()) {
                            originalLanguage = json.optString("original_language").takeIf { it.isNotBlank() }
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        val year = releaseDate.take(4)
        ResolvedMediaMeta(
            tmdbId = effectiveTmdbId,
            imdbId = imdbId,
            title = cleanTitle.ifBlank { initialTitle },
            year = year,
            releaseDate = releaseDate,
            isTv = isTv,
            season = season,
            episode = episode,
            originalLanguage = originalLanguage
        )
    }
}
