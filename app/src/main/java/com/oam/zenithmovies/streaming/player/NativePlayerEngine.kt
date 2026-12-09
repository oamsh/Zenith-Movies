package com.oam.zenithmovies.streaming.player

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import java.net.URI
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import com.oam.zenithmovies.core.network.CookieSyncManager
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.core.network.RemoteSourceFailures
import com.oam.zenithmovies.core.network.UserAgent
import com.oam.zenithmovies.data.repository.PlaybackServerPreferenceManager
import com.oam.zenithmovies.data.repository.SubtitleRepository
import com.oam.zenithmovies.streaming.download.HlsSegmentSanitizer
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Layer A: Native ExoPlayer with Custom HTTP Data Source
 *
 * Implements high-performance native playback using Jetpack Media3 ExoPlayer and OkHttpDataSource.
 * Features:
 * - Instant playback start (0.5s buffer threshold, chunkless HLS preparation).
 * - Multi-bitrate HLS resolution switching (2160p, 1080p, 720p, 480p, Auto).
 * - Robust multi-language subtitle selection with local on-demand disk caching.
 * - Dynamic audio track selection with persistent preferred language support.
 */
@OptIn(UnstableApi::class)
class NativePlayerEngine(
    private val context: Context
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var exoPlayer: ExoPlayer? = null

    data class PlayerUiState(
        val isPlaying: Boolean = false,
        val isBuffering: Boolean = false,
        val currentPositionMs: Long = 0L,
        val durationMs: Long = 0L,
        val bufferedPercentage: Int = 0,
        val errorMessage: String? = null,
        val videoQualities: List<VideoQualityInfo> = emptyList(),
        val audioTracks: List<AudioTrackInfo> = emptyList(),
        val subtitleTracks: List<SubtitleTrackInfo> = emptyList(),
        val selectedQualityIndex: Int = -1,
        val selectedAudioTrackIndex: Int = -1,
        val selectedSubtitleTrackIndex: Int = -1,
        val audioDelayMs: Long = 0L,
        val subtitleDelayMs: Long = 0L,
        val playbackSpeed: Float = 1.0f
    )

    data class VideoQualityInfo(
        val index: Int,
        val label: String,
        val resolution: String,
        val bitrateText: String,
        val isSelected: Boolean,
        val groupIndex: Int = -1,
        val trackIndexInGroup: Int = -1,
        val codecs: String = ""
    )

    data class AudioTrackInfo(
        val index: Int,
        val label: String,
        val description: String,
        val language: String,
        val languageCode: String = language,
        val mimeType: String = "audio/mp4a-latm",
        val sourceOrigin: String = "Direct CDN",
        val isSelected: Boolean,
        val groupIndex: Int = -1,
        val trackIndexInGroup: Int = -1,
        val codecLabel: String = "",
        val channelLayout: String = "",
        val bitrateText: String = ""
    )

    data class SubtitleTrackInfo(
        val index: Int,
        val label: String,
        val language: String,
        val isSelected: Boolean,
        val groupIndex: Int = -1,
        val trackIndexInGroup: Int = -1,
        val externalSubtitle: SubtitleItem? = null,
        val sourceOrigin: com.oam.zenithmovies.streaming.model.SubtitleSource = com.oam.zenithmovies.streaming.model.SubtitleSource.SERVER,
        val releaseName: String? = null,
        val mimeType: String? = null
    )

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var currentStream: StreamItem? = null
    private var lastKnownPositionMs: Long = 0L
    @Volatile
    private var pendingSeekTargetMs: Long = -1L
    @Volatile
    private var pendingSeekDeadlineElapsedMs: Long = 0L
    private var hasAttemptedFailover = false
    @Volatile
    private var hasPlaybackStartedForCurrentStream = false
    val hasStartedPlayback: Boolean
        get() = hasPlaybackStartedForCurrentStream
    private var midPlaybackRecoveryAttempts = 0
    private var lastMidPlaybackRecoveryAtMs = 0L
    private var selectedVideoQualityIndex = -1
    private var selectedAudioIndex = -1
    private var selectedSubtitleIndex = -1

    private var availableExternalSubtitles: List<SubtitleItem> = emptyList()
    private var activeExternalSubtitle: SubtitleItem? = null

    /**
     * Optional callback invoked when the active stream fails (after any internal fallbackUrl).
     * Return true if the caller automatically switched to another provider stream.
     */
    /**
     * Optional callback invoked when mid-playback reloads fail on an expired/network stream
     * before failing over to a different mirror. Return true when async link refresh started.
     */
    var onRefreshExpiredStream: ((StreamItem) -> Boolean)? = null
    var onStreamPlaybackFailed: ((StreamItem) -> Boolean)? = null
    var onPlaybackEnded: (() -> Unit)? = null
    var onPlaybackStarted: ((StreamItem) -> Unit)? = null

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val isBuffering = playbackState == Player.STATE_BUFFERING
            val duration = exoPlayer?.duration?.coerceAtLeast(0L) ?: 0L
            _uiState.value = _uiState.value.copy(
                isBuffering = isBuffering,
                durationMs = if (duration == C.TIME_UNSET) 0L else duration
            )

            if (playbackState == Player.STATE_ENDED) {
                startupWatchdogJob?.cancel()
                startupWatchdogJob = null
                midPlaybackStallJob?.cancel()
                midPlaybackStallJob = null
                Log.i(TAG, "Playback ended (STATE_ENDED)")
                onPlaybackEnded?.invoke()
            } else if (playbackState == Player.STATE_IDLE) {
                midPlaybackStallJob?.cancel()
                midPlaybackStallJob = null
            } else if (playbackState == Player.STATE_READY) {
                hasPlaybackStartedForCurrentStream = true
                startupWatchdogJob?.cancel()
                startupWatchdogJob = null
                midPlaybackStallJob?.cancel()
                midPlaybackStallJob = null
                if (midPlaybackRecoveryAttempts > 0 &&
                    (System.currentTimeMillis() - lastMidPlaybackRecoveryAtMs) > RECOVERY_WINDOW_RESET_MS
                ) {
                    midPlaybackRecoveryAttempts = 0
                }
                currentStream?.let { onPlaybackStarted?.invoke(it) }
            } else if (isBuffering && hasPlaybackStartedForCurrentStream && exoPlayer?.playWhenReady == true && midPlaybackStallJob == null) {
                startMidPlaybackStallWatchdog()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.value = _uiState.value.copy(isPlaying = isPlaying)
            if (isPlaying) {
                hasPlaybackStartedForCurrentStream = true
                startupWatchdogJob?.cancel()
                startupWatchdogJob = null
                midPlaybackStallJob?.cancel()
                midPlaybackStallJob = null
                currentStream?.let { onPlaybackStarted?.invoke(it) }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            startupWatchdogJob?.cancel()
            startupWatchdogJob = null
            Log.e(TAG, "ExoPlayer error: ${error.errorCodeName} - ${error.message}", error)

            val stream = currentStream
            val now = System.currentTimeMillis()
            if (midPlaybackRecoveryAttempts > 0 && (now - lastMidPlaybackRecoveryAtMs) > RECOVERY_WINDOW_RESET_MS) {
                midPlaybackRecoveryAttempts = 0
            }

            val deniedError = RemoteSourceFailures.isDeniedError(error)
            val httpStatus = StreamErrorRecoveryPolicy.extractHttpStatusCode(error)
            val isAccessDenied = StreamErrorRecoveryPolicy.isAccessDenied(httpStatus, deniedError?.status)
            val isContainerParsing = StreamErrorRecoveryPolicy.isContainerParsingError(error)
            val isRecoverableIo = !isContainerParsing &&
                (error.errorCode in 2000..2999 || error.cause is java.io.IOException || deniedError != null)

            if (stream != null &&
                deniedError == null &&
                !isAccessDenied &&
                StreamErrorRecoveryPolicy.canAttemptMidPlaybackRecovery(
                    hasPlaybackStarted = hasPlaybackStartedForCurrentStream,
                    isRecoverableIoError = isRecoverableIo,
                    recentRecoveryAttempts = midPlaybackRecoveryAttempts
                )
            ) {
                midPlaybackRecoveryAttempts++
                lastMidPlaybackRecoveryAtMs = now
                val resumePos = currentPlaybackPositionMs()
                val shouldAutoPlay = exoPlayer?.playWhenReady ?: true
                val retryDelayMs = if (midPlaybackRecoveryAttempts == 1) 600L else 1_500L
                Log.w(
                    TAG,
                    "Mid-playback glitch on [${stream.serverName}] at ${resumePos}ms. Retrying same stream silently (#$midPlaybackRecoveryAttempts in ${retryDelayMs}ms)"
                )
                _uiState.value = _uiState.value.copy(errorMessage = null, isBuffering = true)
                recoveryJob?.cancel()
                recoveryJob = scope.launch {
                    delay(retryDelayMs)
                    if (currentStream?.url == stream.url && exoPlayer != null) {
                        playStreamInternal(
                            stream = stream,
                            preservePositionMs = resumePos,
                            autoPlay = shouldAutoPlay,
                            enableStartupWatchdog = false
                        )
                    }
                }
                return
            }

            if (stream != null &&
                StreamErrorRecoveryPolicy.shouldAttemptLinkRefresh(
                    hasPlaybackStarted = hasPlaybackStartedForCurrentStream,
                    isRecoverableIoError = isRecoverableIo,
                    isContainerParsingError = isContainerParsing,
                    providerId = stream.providerId,
                    isAccessDenied = isAccessDenied
                ) &&
                onRefreshExpiredStream?.invoke(stream) == true
            ) {
                Log.i(TAG, "URL refresh triggered for server link [${stream.serverName}] (started=$hasPlaybackStartedForCurrentStream, accessDenied=$isAccessDenied)")
                _uiState.value = _uiState.value.copy(errorMessage = null, isBuffering = true)
                return
            }

            if (stream != null && !hasAttemptedFailover && !stream.fallbackUrl.isNullOrBlank()) {
                Log.w(TAG, "Playback failed on primary URL (${stream.url}). Automatically failing over to secondary URL: ${stream.fallbackUrl}")
                hasAttemptedFailover = true
                hasPlaybackStartedForCurrentStream = false
                midPlaybackRecoveryAttempts = 0
                val fallbackStream = stream.copy(
                    url = stream.fallbackUrl,
                    fallbackUrl = null
                )
                currentStream = fallbackStream
                playStreamInternal(fallbackStream, preservePositionMs = currentPlaybackPositionMs())
                return
            }

            val isDecodingFailure = error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED
            if (stream != null &&
                (isDecodingFailure ||
                    StreamErrorRecoveryPolicy.canFailoverToAnotherServer(
                        hasPlaybackStarted = hasPlaybackStartedForCurrentStream,
                        isRecoverableIoError = isRecoverableIo
                    )) &&
                onStreamPlaybackFailed?.invoke(stream) == true
            ) {
                Log.i(TAG, "Automatic multi-provider failover triggered from failed server: ${stream.serverName}")
                return
            }

            val friendlyMsg = when {
                deniedError != null ->
                    deniedError.message ?: "Access denied or rate limited by server."
                httpStatus == 401 || httpStatus == 403 ->
                    "Video server denied access (HTTP $httpStatus). Try another server or refresh the link."
                isContainerParsing ->
                    "Media container or stream format could not be parsed cleanly on this server."
                error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                    "Stream source (${stream?.serverName ?: "Server"}) returned bad status. Try switching to another server."
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                    "Network connection timed out or failed. Please check your internet connection or switch server."
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                    "Media playlist or stream manifest format is malformed on this server."
                else -> error.localizedMessage ?: "Playback error (${error.errorCodeName})"
            }
            _uiState.value = _uiState.value.copy(
                errorMessage = friendlyMsg,
                isBuffering = false,
                isPlaying = false
            )
        }

        override fun onTracksChanged(tracks: Tracks) {
            extractTracks(tracks)
        }

        override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
            val text = if (cueGroup.cues.isNotEmpty()) {
                cueGroup.cues.mapNotNull { it.text?.toString() }.filter { it.isNotBlank() }.joinToString("\n")
            } else null
            onEmbeddedCueReceived?.invoke(text)
        }
    }

    var onPositionUpdate: ((positionMs: Long) -> Unit)? = null
    var onEmbeddedCueReceived: ((text: String?) -> Unit)? = null
    var onParsedSubtitleLoaded: ((com.oam.zenithmovies.streaming.subtitles.ParsedSubtitleTrack) -> Unit)? = null

    private val delays = DelayRenderersFactory.Delays()

    init {
        initializePlayer()
        startProgressTracking()
    }

    private fun initializePlayer() {
        val renderersFactory = DelayRenderersFactory(context, delays)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)

        // Balanced adaptive buffer cushions prevent mid-playback micro-stalls on progressive 720p/1080p/4K streams
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                20_000, // Min buffer 20s
                60_000, // Max buffer 60s
                1_500,  // Playback start buffer 1.5s
                3_000   // Rebuffer 3.0s
            )
            .setBackBuffer(15_000, true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        exoPlayer = ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setLoadControl(loadControl)
            .build().apply {
                playWhenReady = true
                setSeekParameters(SeekParameters.CLOSEST_SYNC)
                // Keep subtitles off by default until chosen by viewer
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
                addListener(playerListener)
            }
    }

    val player: ExoPlayer?
        get() = exoPlayer

    fun currentActiveStream(): StreamItem? = currentStream

    fun currentPlaybackPositionMs(): Long {
        val exoPos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        return if (exoPos > 0L) exoPos else lastKnownPositionMs
    }

    var initialResumePositionMs: Long = 0L

    /**
     * Prepares and starts instant playback of a [StreamItem].
     * Starts video immediately without blocking on external subtitle network calls.
     */
    fun playStream(stream: StreamItem, preservePosition: Boolean = false, initialPositionMs: Long = 0L) {
        if (currentStream?.url == stream.url && exoPlayer?.playbackState == Player.STATE_READY) {
            return
        }
        val targetPosition = when {
            preservePosition -> currentPlaybackPositionMs()
            initialPositionMs > 0L -> initialPositionMs
            initialResumePositionMs > 0L -> {
                val pos = initialResumePositionMs
                initialResumePositionMs = 0L // Consume only once on first playback start
                pos
            }
            else -> 0L
        }
        recoveryJob?.cancel()
        recoveryJob = null
        hasAttemptedFailover = false
        hasPlaybackStartedForCurrentStream = false
        midPlaybackRecoveryAttempts = 0
        lastMidPlaybackRecoveryAtMs = 0L
        currentStream = stream
        lastKnownPositionMs = targetPosition
        pendingSeekTargetMs = -1L
        pendingSeekDeadlineElapsedMs = 0L
        selectedVideoQualityIndex = -1
        selectedAudioIndex = -1

        // Pre-configure preferred audio language on ExoPlayer
        val globalPreferred = PlaybackServerPreferenceManager.getInstance(context).getPreferredAudioLanguage()
        val wantsHindi = stream.audioInfo.contains("Hindi", true) || stream.audioLanguages.contains("hi")
        val targetAudioLang = when {
            globalPreferred != "auto" -> globalPreferred
            wantsHindi -> "hi"
            else -> null
        }
        if (targetAudioLang != null) {
            exoPlayer?.let { p ->
                p.trackSelectionParameters = p.trackSelectionParameters
                    .buildUpon()
                    .setPreferredAudioLanguage(targetAudioLang)
                    .build()
            }
        }

        if (stream.subtitles.isNotEmpty()) {
            val merged = (stream.subtitles + availableExternalSubtitles).distinctBy { it.url }
            availableExternalSubtitles = merged
        }
        playStreamInternal(stream, targetPosition)
    }

    /**
     * Registers available external subtitles discovered in the background.
     * Updates the track dialog immediately without interrupting ongoing playback.
     */
    fun setAvailableSubtitles(subtitles: List<SubtitleItem>) {
        if (subtitles.isEmpty()) return
        val streamSubs = currentStream?.subtitles.orEmpty()
        val merged = (streamSubs + subtitles + availableExternalSubtitles).distinctBy { it.url }
        Log.i(TAG, "Registered ${merged.size} total available external subtitle tracks")
        availableExternalSubtitles = merged
        exoPlayer?.let { extractTracks(it.currentTracks) }

        // Pre-download first English (or first available) subtitle in background to local cache
        scope.launch {
            val prefSub = merged.firstOrNull { it.language?.startsWith("en", ignoreCase = true) == true }
                ?: merged.firstOrNull()
            if (prefSub != null) {
                SubtitleRepository.downloadSubtitleFile(context, prefSub)
            }
        }
    }

    private var startupWatchdogJob: kotlinx.coroutines.Job? = null
    private var midPlaybackStallJob: kotlinx.coroutines.Job? = null
    private var recoveryJob: kotlinx.coroutines.Job? = null

    private fun playStreamInternal(
        stream: StreamItem,
        preservePositionMs: Long = 0L,
        autoPlay: Boolean = true,
        enableStartupWatchdog: Boolean = true
    ) {
        val playerInstance = exoPlayer ?: return
        startupWatchdogJob?.cancel()
        startupWatchdogJob = null
        midPlaybackStallJob?.cancel()
        midPlaybackStallJob = null

        _uiState.value = _uiState.value.copy(errorMessage = null, isBuffering = true)
        Log.i(TAG, "Preparing stream for instant playback [${stream.serverName}]: ${stream.url}")
        val mediaSource = buildMediaSource(stream)

        if (preservePositionMs > 0L) {
            playerInstance.setMediaSource(mediaSource, preservePositionMs)
        } else {
            playerInstance.setMediaSource(mediaSource)
        }
        playerInstance.prepare()
        playerInstance.playWhenReady = autoPlay
        playerInstance.setPlaybackSpeed(_uiState.value.playbackSpeed)

        // Watchdog: only guard initial startup when autoPlay is enabled and stream hasn't become ready yet
        if (enableStartupWatchdog && autoPlay && !hasPlaybackStartedForCurrentStream) {
            startupWatchdogJob = scope.launch {
                val isDirect = stream.isDirectFile || stream.mediaType == StreamMediaType.PROGRESSIVE
                val timeoutMs = when {
                    preservePositionMs > 0L -> 18_000L
                    isDirect -> 15_000L
                    else -> 10_000L
                }
                delay(timeoutMs)
                val currentP = exoPlayer
                if (!hasPlaybackStartedForCurrentStream &&
                    currentStream?.url == stream.url &&
                    currentP != null &&
                    currentP.playWhenReady &&
                    currentP.playbackState != Player.STATE_READY &&
                    currentP.playbackState != Player.STATE_IDLE &&
                    (currentP.currentPosition - preservePositionMs) < 500L
                ) {
                    // If the player is actively buffering data, give it a generous grace period
                    if (currentP.playbackState == Player.STATE_BUFFERING) {
                        Log.i(TAG, "Watchdog: [${stream.serverName}] is buffering (${currentP.bufferedPosition}ms). Extending wait...")
                        delay(8_000L)
                        if (hasPlaybackStartedForCurrentStream ||
                            currentP.playbackState == Player.STATE_READY ||
                            currentP.playbackState == Player.STATE_IDLE ||
                            !currentP.playWhenReady ||
                            (currentP.currentPosition - preservePositionMs) >= 500L
                        ) {
                            return@launch
                        }
                    }
                    Log.w(TAG, "Startup watchdog: [${stream.serverName}] stalled in buffering for ${timeoutMs / 1000}s. Failing over...")
                    val handled = onStreamPlaybackFailed?.invoke(stream) ?: false
                    if (!handled) {
                        Log.w(TAG, "Watchdog: no alternate server available yet, continuing to wait...")
                    }
                }
            }
        }
    }

    private fun startMidPlaybackStallWatchdog() {
        val stream = currentStream ?: return
        midPlaybackStallJob?.cancel()
        midPlaybackStallJob = scope.launch {
            var anchorPosMs = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
            var stalledElapsedMs = 0L
            while (isActive) {
                delay(2_000L)
                val activePlayer = exoPlayer ?: return@launch
                if (!hasPlaybackStartedForCurrentStream ||
                    currentStream?.url != stream.url ||
                    !activePlayer.playWhenReady ||
                    activePlayer.playbackState != Player.STATE_BUFFERING
                ) {
                    return@launch
                }
                val nowPos = activePlayer.currentPosition.coerceAtLeast(0L)
                if (kotlin.math.abs(nowPos - anchorPosMs) >= 300L) {
                    anchorPosMs = nowPos
                    stalledElapsedMs = 0L
                    continue
                }
                if (android.os.SystemClock.elapsedRealtime() < pendingSeekDeadlineElapsedMs) {
                    continue
                }
                stalledElapsedMs += 2_000L
                if (stalledElapsedMs >= MID_PLAYBACK_STALL_TIMEOUT_MS) {
                    val resumePos = nowPos.takeIf { it > 0L } ?: lastKnownPositionMs
                    Log.w(
                        TAG,
                        "Mid-playback stall watchdog: [${stream.serverName}] stalled for ${stalledElapsedMs / 1000}s at ${resumePos}ms"
                    )
                    if (onStreamPlaybackFailed?.invoke(stream) == true) {
                        return@launch
                    }
                    if (midPlaybackRecoveryAttempts < StreamErrorRecoveryPolicy.MAX_MID_PLAYBACK_RECOVERY_ATTEMPTS) {
                        midPlaybackRecoveryAttempts++
                        lastMidPlaybackRecoveryAtMs = System.currentTimeMillis()
                        Log.w(TAG, "No alternate server for [${stream.serverName}]; reconnecting at ${resumePos}ms")
                        playStreamInternal(
                            stream = stream,
                            preservePositionMs = resumePos,
                            autoPlay = true,
                            enableStartupWatchdog = false
                        )
                    }
                    return@launch
                }
            }
        }
    }

    /**
     * Retries playback of the last active stream.
     */
    fun retry() {
        val stream = currentStream ?: return
        Log.i(TAG, "Retrying stream: ${stream.url} at ${lastKnownPositionMs}ms")
        recoveryJob?.cancel()
        recoveryJob = null
        hasAttemptedFailover = false
        midPlaybackRecoveryAttempts = 0
        exoPlayer?.stop()
        playStreamInternal(stream, preservePositionMs = lastKnownPositionMs, autoPlay = true)
    }

    /**
     * Re-prepares the player cleanly if ExoPlayer entered STATE_IDLE or encountered a transient lock-screen codec error.
     */
    fun recoverIfNeeded(autoPlay: Boolean = false) {
        val player = exoPlayer ?: return
        val stream = currentStream ?: return
        if (player.playbackState == Player.STATE_IDLE || _uiState.value.errorMessage != null) {
            Log.i(TAG, "Recovering player after pause/lock at ${lastKnownPositionMs}ms (autoPlay=$autoPlay)")
            recoveryJob?.cancel()
            recoveryJob = null
            hasAttemptedFailover = false
            playStreamInternal(
                stream = stream,
                preservePositionMs = lastKnownPositionMs,
                autoPlay = autoPlay,
                enableStartupWatchdog = autoPlay
            )
        }
    }

    /**
     * Forces ExoPlayer to render the current frame onto a newly re-attached TextureView/Surface after screen unlock.
     */
    fun refreshCurrentFrameIfPaused() {
        val player = exoPlayer ?: return
        if (player.playbackState == Player.STATE_READY && !player.isPlaying) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            player.seekTo(pos)
        }
    }

    private fun buildMediaSource(stream: StreamItem): MediaSource {
        val dataSourceFactory = buildDataSourceFactory(stream)
        val uri = Uri.parse(stream.url)

        val errorPolicy = object : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(
            StreamErrorRecoveryPolicy.MAX_RETRY_COUNT
        ) {
            override fun getRetryDelayMsFor(
                loadErrorInfo: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
            ): Long {
                if (RemoteSourceFailures.isDeniedError(loadErrorInfo.exception) != null) {
                    return C.TIME_UNSET
                }
                val httpStatus = (loadErrorInfo.exception as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)
                    ?.responseCode
                val delayMs = StreamErrorRecoveryPolicy.getRetryDelayMs(
                    httpStatusCode = httpStatus,
                    errorCount = loadErrorInfo.errorCount,
                    hasPlaybackStarted = hasPlaybackStartedForCurrentStream
                )
                return if (delayMs < 0L) C.TIME_UNSET else delayMs
            }
        }

        val isActuallyHls = stream.mediaType == StreamMediaType.HLS ||
            stream.url.contains(".m3u8", ignoreCase = true) ||
            stream.url.contains("getm3u8", ignoreCase = true) ||
            stream.url.contains("/hls/", ignoreCase = true)

        val extractorsFactory = RecoveringMatroskaExtractor.Factory(
            DefaultExtractorsFactory()
                .setMatroskaExtractorFlags(0)
                .setMp4ExtractorFlags(0)
        )

        val hlsDataSourceFactory = if (isActuallyHls) {
            HlsSegmentSanitizer.SanitizingDataSourceFactory(dataSourceFactory)
        } else {
            dataSourceFactory
        }

        // Attach active local subtitle if selected
        val activeSub = activeExternalSubtitle
        if (activeSub != null) {
            val subUri = Uri.parse(activeSub.url)
            val subtitleConfig = MediaItem.SubtitleConfiguration.Builder(subUri)
                .setMimeType(activeSub.mimeType)
                .apply {
                    activeSub.language?.let { setLanguage(it) }
                    setLabel(activeSub.label ?: "Selected Subtitle")
                    setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                }
                .build()

            if (isActuallyHls) {
                val baseMediaItem = MediaItem.Builder()
                    .setUri(uri)
                    .apply { applyMimeType(stream) }
                    .build()
                val hlsSource = HlsMediaSource.Factory(hlsDataSourceFactory)
                    .setPlaylistParserFactory(SafeHlsPlaylistParserFactory())
                    .setAllowChunklessPreparation(true)
                    .setLoadErrorHandlingPolicy(errorPolicy)
                    .createMediaSource(baseMediaItem)
                val noRetrySubPolicy = object : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(0) {
                    override fun getRetryDelayMsFor(
                        loadErrorInfo: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
                    ): Long = C.TIME_UNSET
                }
                @Suppress("DEPRECATION")
                val subSource = androidx.media3.exoplayer.source.SingleSampleMediaSource.Factory(dataSourceFactory)
                    .setLoadErrorHandlingPolicy(noRetrySubPolicy)
                    .createMediaSource(subtitleConfig, C.TIME_UNSET)
                return MergingMediaSource(hlsSource, subSource)
            }

            val mediaItem = MediaItem.Builder()
                .setUri(uri)
                .apply { applyMimeType(stream) }
                .setSubtitleConfigurations(listOf(subtitleConfig))
                .build()

            return DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
                .setLoadErrorHandlingPolicy(errorPolicy)
                .createMediaSource(mediaItem)
        }

        val mediaItem = MediaItem.Builder()
            .setUri(uri)
            .apply { applyMimeType(stream) }
            .build()

        return if (isActuallyHls) {
            HlsMediaSource.Factory(hlsDataSourceFactory)
                .setPlaylistParserFactory(SafeHlsPlaylistParserFactory())
                .setAllowChunklessPreparation(true)
                .setLoadErrorHandlingPolicy(errorPolicy)
                .createMediaSource(mediaItem)
        } else when (stream.mediaType) {
            StreamMediaType.DASH -> DashMediaSource.Factory(dataSourceFactory)
                .setLoadErrorHandlingPolicy(errorPolicy)
                .createMediaSource(mediaItem)
            else -> ProgressiveMediaSource.Factory(dataSourceFactory, extractorsFactory)
                .setLoadErrorHandlingPolicy(errorPolicy)
                .createMediaSource(mediaItem)
        }
    }

    private fun MediaItem.Builder.applyMimeType(stream: StreamItem) {
        val isActuallyHls = stream.mediaType == StreamMediaType.HLS ||
            stream.url.contains(".m3u8", ignoreCase = true) ||
            stream.url.contains("getm3u8", ignoreCase = true) ||
            stream.url.contains("/hls/", ignoreCase = true)

        if (isActuallyHls) {
            setMimeType(MimeTypes.APPLICATION_M3U8)
            return
        }

        when (stream.mediaType) {
            StreamMediaType.HLS -> setMimeType(MimeTypes.APPLICATION_M3U8)
            StreamMediaType.DASH -> setMimeType(MimeTypes.APPLICATION_MPD)
            StreamMediaType.PROGRESSIVE -> {
                if (stream.url.contains(".mkv", ignoreCase = true) || stream.title.contains("mkv", ignoreCase = true)) {
                    setMimeType(MimeTypes.VIDEO_MATROSKA)
                } else if (stream.url.contains(".mp4", ignoreCase = true) || stream.title.contains("mp4", ignoreCase = true)) {
                    setMimeType(MimeTypes.VIDEO_MP4)
                } else if (stream.mimeType.isNotBlank() && stream.mimeType != MimeTypes.VIDEO_UNKNOWN) {
                    setMimeType(stream.mimeType)
                } else {
                    setMimeType(MimeTypes.VIDEO_MATROSKA)
                }
            }
        }
    }

    /**
     * Builds custom OkHttpDataSource.Factory injecting dynamic request headers (Referer, Origin,
     * User-Agent, Cookie) and using OkHttp connection pooling.
     */
    private fun buildDataSourceFactory(stream: StreamItem): DefaultDataSource.Factory {
        val mergedHeaders = LinkedHashMap<String, String>()

        // 1. Injected captured headers
        stream.headers.forEach { (key, value) ->
            if (key.isNotBlank() && value.isNotBlank()) {
                mergedHeaders[key] = value
            }
        }

        // 2. Consistent User-Agent
        mergedHeaders["User-Agent"] = stream.headers["User-Agent"] ?: UserAgent.MODERN_MOBILE_CHROME

        // 3. Ensure Referer/Origin headers (required for MovieBox & provider CDN authorization)
        val targetHost = runCatching { Uri.parse(stream.url).host?.lowercase() }.getOrNull().orEmpty()
        val streamReferer = stream.headers.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value.orEmpty()
        val isMovieBoxInfra = stream.providerId == "moviebox_web" ||
            targetHost.contains("hakunaymatata") ||
            targetHost.contains("moviebox") ||
            streamReferer.contains("moviebox")

        if (isMovieBoxInfra) {
            mergedHeaders["Referer"] = "https://officialmoviebox.com/"
            mergedHeaders["Origin"] = "https://officialmoviebox.com"
        } else if (streamReferer.isNotBlank()) {
            mergedHeaders["Referer"] = streamReferer
            val originVal = mergedHeaders.entries.firstOrNull { it.key.equals("Origin", ignoreCase = true) }?.value
            if (originVal.isNullOrBlank()) {
                val refUri = Uri.parse(streamReferer)
                if (!refUri.host.isNullOrBlank()) {
                    mergedHeaders["Origin"] = "${refUri.scheme ?: "https"}://${refUri.host}"
                }
            }
        }

        // 4. Session Cookies (Layer C)
        val activeCookie = stream.cookie ?: CookieSyncManager.getCookie(stream.url)
        if (!activeCookie.isNullOrBlank()) {
            mergedHeaders["Cookie"] = activeCookie
        }

        val okHttpClient = NetworkClient.createMediaOkHttpClient(mergedHeaders)
        val okHttpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent(mergedHeaders["User-Agent"] ?: UserAgent.MODERN_MOBILE_CHROME)
            .setDefaultRequestProperties(mergedHeaders)

        return DefaultDataSource.Factory(context, RangeFallbackHttpDataSource.Factory(okHttpFactory))
    }

    /**
     * Extracts video, audio, and subtitle tracks from Media3 [Tracks].
     */
    private fun extractTracks(tracks: Tracks) {
        val qualityList = mutableListOf<VideoQualityInfo>()
        val audioList = mutableListOf<AudioTrackInfo>()
        val subtitleList = mutableListOf<SubtitleTrackInfo>()

        // 1. Video Tracks / Renditions
        val rawVideoTracks = mutableListOf<VideoQualityInfo>()
        tracks.groups.forEachIndexed { groupIndex, group ->
            if (group.type == C.TRACK_TYPE_VIDEO && group.length > 0) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val isSelected = if (selectedVideoQualityIndex != -1) {
                        false
                    } else {
                        group.isTrackSelected(i)
                    }
                    val res = if (format.width > 0 && format.height > 0) "${format.width}x${format.height}" else ""
                    val bitrateVal = if (format.bitrate > 0) format.bitrate else format.peakBitrate
                    val cleanLabel = formatStandardResolutionLabel(format.width, format.height)
                        ?: TrackFormatter.videoTitle(format)
                    val codecStr = format.codecs?.trim().orEmpty()
                    rawVideoTracks.add(
                        VideoQualityInfo(
                            index = rawVideoTracks.size,
                            label = cleanLabel,
                            resolution = res,
                            bitrateText = TrackFormatter.formatBitrate(bitrateVal),
                            isSelected = isSelected,
                            groupIndex = groupIndex,
                            trackIndexInGroup = i,
                            codecs = codecStr
                        )
                    )
                }
            }
        }

        if (rawVideoTracks.isNotEmpty()) {
            val sortedVideos = rawVideoTracks.sortedWith(
                compareByDescending<VideoQualityInfo> {
                    val group = tracks.groups.getOrNull(it.groupIndex)
                    val fmt = group?.getTrackFormat(it.trackIndexInGroup)
                    maxOf(fmt?.width ?: 0, fmt?.height ?: 0)
                }.thenByDescending {
                    val group = tracks.groups.getOrNull(it.groupIndex)
                    val fmt = group?.getTrackFormat(it.trackIndexInGroup)
                    if (fmt != null && fmt.bitrate > 0) fmt.bitrate else fmt?.peakBitrate ?: 0
                }
            )

            val isAutoSelected = selectedVideoQualityIndex == -1
            qualityList.add(
                VideoQualityInfo(
                    index = -1,
                    label = "Auto (Adaptive)",
                    resolution = "Auto",
                    bitrateText = if (isAutoSelected) "Recommended" else "",
                    isSelected = isAutoSelected,
                    groupIndex = -1,
                    trackIndexInGroup = -1
                )
            )

            sortedVideos.forEachIndexed { idx, item ->
                qualityList.add(
                    item.copy(
                        index = idx,
                        isSelected = !isAutoSelected && (selectedVideoQualityIndex == idx || item.isSelected)
                    )
                )
            }
        }

        // 2. Audio Tracks
        val origin = if (currentStream?.providerId == "vegamovies" || currentStream?.serverName?.contains("Vega", true) == true) {
            "VegaMovies"
        } else {
            try {
                val u = URI(currentStream?.url ?: "")
                u.host?.removePrefix("www.")?.takeIf { it.isNotBlank() } ?: (currentStream?.serverName ?: "Direct CDN")
            } catch (_: Exception) {
                currentStream?.serverName ?: "Direct CDN"
            }
        }

        val isDualAudioRelease = currentStream?.isMultiAudio == true ||
            currentStream?.audioInfo?.contains("Hindi", true) == true ||
            currentStream?.audioInfo?.contains("Dual", true) == true ||
            currentStream?.audioInfo?.contains("Multi", true) == true ||
            currentStream?.providerId == "vegamovies" ||
            currentStream?.providerId == "moviesdrive"

        tracks.groups.forEachIndexed { groupIndex, group ->
            if (group.type == C.TRACK_TYPE_AUDIO && group.length > 0) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val isSelected = if (selectedAudioIndex != -1) {
                        audioList.size == selectedAudioIndex
                    } else {
                        group.isTrackSelected(i)
                    }

                    val meta = AudioLanguageDetector.extractMetadata(
                        format = format,
                        fallbackIndex = audioList.size,
                        sourceOrigin = origin,
                        isDualAudioContext = isDualAudioRelease
                    )

                    audioList.add(
                        AudioTrackInfo(
                            index = audioList.size,
                            label = meta.displayLanguage,
                            description = meta.fullDescription,
                            language = format.language ?: meta.languageCode,
                            languageCode = meta.languageCode,
                            mimeType = format.sampleMimeType ?: "audio/mp4a-latm",
                            sourceOrigin = origin,
                            isSelected = isSelected,
                            groupIndex = groupIndex,
                            trackIndexInGroup = i,
                            codecLabel = meta.codecLabel,
                            channelLayout = meta.channelLayout,
                            bitrateText = meta.bitrateText
                        )
                    )
                }
            }
        }

        // If container didn't expose separate audio tracks, provide default / stream-tagged audio tracks
        if (audioList.isEmpty()) {
            val streamLangs = currentStream?.audioLanguages.orEmpty().ifEmpty {
                AudioLanguageDetector.detectLanguagesFromText(currentStream?.audioInfo.orEmpty() + " " + currentStream?.serverName.orEmpty())
            }
            val isDualAudio = currentStream?.isMultiAudio == true || streamLangs.size > 1 ||
                currentStream?.audioInfo?.contains("Hindi", true) == true ||
                currentStream?.audioInfo?.contains("Dual", true) == true ||
                currentStream?.audioInfo?.contains("Multi", true) == true

            if (isDualAudio && streamLangs.size > 1) {
                streamLangs.forEachIndexed { idx, code ->
                    val disp = AudioLanguageDetector.getDisplayLanguage(code)
                    audioList.add(
                        AudioTrackInfo(
                            index = idx,
                            label = disp,
                            description = "AAC Stereo · $origin",
                            language = code,
                            languageCode = code,
                            mimeType = "audio/mp4a-latm",
                            sourceOrigin = origin,
                            isSelected = if (selectedAudioIndex != -1) selectedAudioIndex == idx else idx == 0,
                            groupIndex = -1,
                            trackIndexInGroup = -1,
                            codecLabel = "AAC",
                            channelLayout = "Stereo"
                        )
                    )
                }
            } else if (isDualAudio) {
                audioList.add(
                    AudioTrackInfo(
                        index = 0,
                        label = "Hindi",
                        description = "AAC Stereo · $origin",
                        language = "hi",
                        languageCode = "hi",
                        mimeType = "audio/mp4a-latm",
                        sourceOrigin = origin,
                        isSelected = selectedAudioIndex <= 0,
                        groupIndex = -1,
                        trackIndexInGroup = -1,
                        codecLabel = "AAC",
                        channelLayout = "Stereo"
                    )
                )
                audioList.add(
                    AudioTrackInfo(
                        index = 1,
                        label = "English",
                        description = "AAC Stereo · $origin",
                        language = "en",
                        languageCode = "en",
                        mimeType = "audio/mp4a-latm",
                        sourceOrigin = origin,
                        isSelected = selectedAudioIndex == 1,
                        groupIndex = -1,
                        trackIndexInGroup = -1,
                        codecLabel = "AAC",
                        channelLayout = "Stereo"
                    )
                )
            } else {
                val singleCode = streamLangs.firstOrNull() ?: "en"
                val singleDisp = AudioLanguageDetector.getDisplayLanguage(singleCode)
                audioList.add(
                    AudioTrackInfo(
                        index = 0,
                        label = singleDisp,
                        description = "AAC Stereo · $origin",
                        language = singleCode,
                        languageCode = singleCode,
                        mimeType = "audio/mp4a-latm",
                        sourceOrigin = origin,
                        isSelected = true,
                        groupIndex = -1,
                        trackIndexInGroup = -1,
                        codecLabel = "AAC",
                        channelLayout = "Stereo"
                    )
                )
            }
        }

        // 3. Subtitle / Text Tracks
        val isTextDisabled = exoPlayer?.trackSelectionParameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true
        tracks.groups.forEachIndexed { groupIndex, group ->
            if (group.type == C.TRACK_TYPE_TEXT && group.length > 0) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val isSelected = !isTextDisabled && activeExternalSubtitle == null && (
                        if (selectedSubtitleIndex != -1) {
                            subtitleList.size == selectedSubtitleIndex
                        } else {
                            group.isTrackSelected(i)
                        }
                    )
                    subtitleList.add(
                        SubtitleTrackInfo(
                            index = subtitleList.size,
                            label = TrackFormatter.subtitleTitle(format, subtitleList.size),
                            language = format.language ?: "und",
                            isSelected = isSelected,
                            groupIndex = groupIndex,
                            trackIndexInGroup = i,
                            externalSubtitle = null,
                            sourceOrigin = com.oam.zenithmovies.streaming.model.SubtitleSource.EMBEDDED,
                            releaseName = "Container Track",
                            mimeType = format.sampleMimeType ?: "application/x-media3-cues"
                        )
                    )
                }
            }
        }

        // 4. Merge available external subtitles (Server manifest, Stremio, OpenSubtitles, Local)
        if (availableExternalSubtitles.isNotEmpty()) {
            val baseIdx = subtitleList.size
            availableExternalSubtitles.forEachIndexed { i, sub ->
                val trackIdx = baseIdx + i
                val isSelected = !isTextDisabled && activeExternalSubtitle?.url == sub.url
                subtitleList.add(
                    SubtitleTrackInfo(
                        index = trackIdx,
                        label = sub.label ?: "Subtitle ${i + 1}",
                        language = sub.language ?: "und",
                        isSelected = isSelected,
                        groupIndex = -1,
                        trackIndexInGroup = -1,
                        externalSubtitle = sub,
                        sourceOrigin = sub.source,
                        releaseName = sub.releaseName,
                        mimeType = sub.mimeType ?: "application/x-media3-cues"
                    )
                )
            }
        }

        val prefMgr = PlaybackServerPreferenceManager.getInstance(context)
        val globalPreferred = prefMgr.getPreferredAudioLanguage()
        val streamAudio = currentStream?.audioInfo.orEmpty()
        val wantsHindi = streamAudio.contains("Hindi", true) ||
            streamAudio.contains("Multi", true) ||
            streamAudio.contains("Dual", true) ||
            globalPreferred == "hi"

        val targetAudioIdx = when {
            selectedAudioIndex != -1 -> selectedAudioIndex
            globalPreferred != "auto" && audioList.any { it.languageCode == globalPreferred } -> {
                audioList.indexOfFirst { it.languageCode == globalPreferred }
            }
            wantsHindi && audioList.any { it.languageCode == "hi" } -> {
                audioList.indexOfFirst { it.languageCode == "hi" }
            }
            else -> {
                val sel = audioList.indexOfFirst { it.isSelected }
                if (sel >= 0) sel else 0
            }
        }

        val activeAudioIndex = if (targetAudioIdx in audioList.indices) targetAudioIdx else 0

        // If user preference / Hindi is desired and not selected by ExoPlayer yet, apply track override
        if (selectedAudioIndex == -1 && activeAudioIndex in audioList.indices) {
            val target = audioList[activeAudioIndex]
            if (target.groupIndex >= 0) {
                val group = tracks.groups.getOrNull(target.groupIndex)
                if (group != null && target.trackIndexInGroup in 0 until group.length && !group.isTrackSelected(target.trackIndexInGroup)) {
                    val override = TrackSelectionOverride(group.mediaTrackGroup, target.trackIndexInGroup)
                    exoPlayer?.let { p ->
                        p.trackSelectionParameters = p.trackSelectionParameters
                            .buildUpon()
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                            .setOverrideForType(override)
                            .setPreferredAudioLanguage(target.languageCode)
                            .build()
                    }
                }
            }
        }

        val activeSubIndex = if (isTextDisabled) -1 else {
            subtitleList.indexOfFirst { it.isSelected }
        }

        val finalizedAudioList = audioList.mapIndexed { idx, itm ->
            itm.copy(isSelected = (idx == activeAudioIndex))
        }

        _uiState.value = _uiState.value.copy(
            videoQualities = qualityList,
            audioTracks = finalizedAudioList,
            subtitleTracks = subtitleList,
            selectedQualityIndex = selectedVideoQualityIndex,
            selectedAudioTrackIndex = activeAudioIndex,
            selectedSubtitleTrackIndex = activeSubIndex
        )
    }

    fun selectVideoQuality(index: Int) {
        val playerInstance = exoPlayer ?: return
        selectedVideoQualityIndex = index

        if (index == -1) {
            // Auto: Clear all manual video overrides
            Log.i(TAG, "Switched video quality to: Auto (Adaptive)")
            playerInstance.trackSelectionParameters = playerInstance.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .build()
        } else {
            val target = _uiState.value.videoQualities.firstOrNull { it.index == index }
            if (target != null && target.groupIndex >= 0) {
                val currentTracks = playerInstance.currentTracks
                val group = currentTracks.groups.getOrNull(target.groupIndex)
                if (group != null && target.trackIndexInGroup in 0 until group.length) {
                    Log.i(TAG, "Switched video quality to: ${target.label} (${target.resolution})")
                    val override = TrackSelectionOverride(group.mediaTrackGroup, target.trackIndexInGroup)
                    playerInstance.trackSelectionParameters = playerInstance.trackSelectionParameters
                        .buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                        .setOverrideForType(override)
                        .build()
                }
            }
        }
        extractTracks(playerInstance.currentTracks)
    }

    fun selectAudioTrack(index: Int) {
        val playerInstance = exoPlayer ?: return
        selectedAudioIndex = index
        val target = _uiState.value.audioTracks.firstOrNull { it.index == index } ?: return

        // Persist preferred audio language globally across sessions and episodes
        val cleanLang = target.languageCode.ifBlank { AudioLanguageDetector.normalizeLanguageCode(target.language) }
        PlaybackServerPreferenceManager.getInstance(context).setPreferredAudioLanguage(cleanLang)

        val currentTracks = playerInstance.currentTracks
        val group = currentTracks.groups.getOrNull(target.groupIndex)

        if (group != null && target.trackIndexInGroup in 0 until group.length) {
            Log.i(TAG, "Switched audio track to: ${target.label} (code=${target.languageCode})")
            val override = TrackSelectionOverride(group.mediaTrackGroup, target.trackIndexInGroup)
            playerInstance.trackSelectionParameters = playerInstance.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .setOverrideForType(override)
                .setPreferredAudioLanguage(cleanLang)
                .build()
            extractTracks(playerInstance.currentTracks)
        } else {
            val updated = _uiState.value.audioTracks.map {
                it.copy(isSelected = it.index == index)
            }
            _uiState.value = _uiState.value.copy(
                audioTracks = updated,
                selectedAudioTrackIndex = index
            )
        }
    }

    fun adjustAudioDelay(deltaMs: Long) {
        val current = _uiState.value.audioDelayMs
        val updated = (current + deltaMs).coerceIn(-10000L, 10000L)
        setAudioDelay(updated)
    }

    fun setAudioDelay(delayMs: Long) {
        val clamped = delayMs.coerceIn(-10000L, 10000L)
        delays.audioDelayUs = clamped * 1000L
        _uiState.value = _uiState.value.copy(audioDelayMs = clamped)
        exoPlayer?.let { player ->
            if (player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED) {
                player.seekTo(player.currentPosition)
            }
        }
        Log.i(TAG, "Audio delay set to: ${clamped}ms")
    }

    fun resetAudioDelay() {
        setAudioDelay(0L)
    }

    fun adjustSubtitleDelay(deltaMs: Long) {
        val current = _uiState.value.subtitleDelayMs
        val updated = (current + deltaMs).coerceIn(-10000L, 10000L)
        setSubtitleDelay(updated)
    }

    fun setSubtitleDelay(delayMs: Long) {
        val clamped = delayMs.coerceIn(-10000L, 10000L)
        delays.subtitleDelayUs = clamped * 1000L
        _uiState.value = _uiState.value.copy(subtitleDelayMs = clamped)
        exoPlayer?.let { player ->
            if (player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED) {
                player.seekTo(player.currentPosition)
            }
        }
        Log.i(TAG, "Subtitle delay set to: ${clamped}ms")
    }

    fun resetSubtitleDelay() {
        setSubtitleDelay(0L)
    }

    fun addCustomSubtitle(sub: SubtitleItem, autoSelect: Boolean = true) {
        val updated = (listOf(sub) + availableExternalSubtitles.filter { it.url != sub.url })
        availableExternalSubtitles = updated
        exoPlayer?.let { extractTracks(it.currentTracks) }
        if (autoSelect) {
            val targetIdx = _uiState.value.subtitleTracks.indexOfFirst { it.externalSubtitle?.url == sub.url }
            if (targetIdx >= 0) {
                selectSubtitleTrack(targetIdx)
            }
        }
    }

    fun selectSubtitleTrack(index: Int) {
        val playerInstance = exoPlayer ?: return
        if (index == -1) {
            // Turn subtitles OFF
            selectedSubtitleIndex = -1
            activeExternalSubtitle = null
            Log.i(TAG, "Subtitles turned OFF")
            playerInstance.trackSelectionParameters = playerInstance.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build()
            extractTracks(playerInstance.currentTracks)
            return
        }

        val target = _uiState.value.subtitleTracks.firstOrNull { it.index == index } ?: return

        if (target.groupIndex >= 0) {
            // Embedded track in container/HLS
            selectedSubtitleIndex = index
            activeExternalSubtitle = null
            val currentTracks = playerInstance.currentTracks
            val group = currentTracks.groups.getOrNull(target.groupIndex)
            if (group != null && target.trackIndexInGroup in 0 until group.length) {
                Log.i(TAG, "Selected embedded subtitle track: ${target.label}")
                val override = TrackSelectionOverride(group.mediaTrackGroup, target.trackIndexInGroup)
                playerInstance.trackSelectionParameters = playerInstance.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setOverrideForType(override)
                    .build()
            }
            extractTracks(playerInstance.currentTracks)
        } else if (target.externalSubtitle != null) {
            // External track: ensure downloaded locally and attach seamlessly
            val sub = target.externalSubtitle
            selectedSubtitleIndex = index
            activeExternalSubtitle = sub
            extractTracks(playerInstance.currentTracks)

            scope.launch {
                Log.i(TAG, "Preparing external subtitle for playback: ${sub.label} (${sub.url})")
                val localFile = SubtitleRepository.downloadSubtitleFile(context, sub)
                if (localFile != null && localFile.exists() && localFile.length() > 0) {
                    val cues = com.oam.zenithmovies.streaming.subtitles.SubtitleParser.parse(localFile)
                    val parsedTrack = com.oam.zenithmovies.streaming.subtitles.ParsedSubtitleTrack(
                        id = sub.url,
                        label = sub.label ?: "Selected Subtitle",
                        language = sub.language ?: "en",
                        cues = cues
                    )
                    onParsedSubtitleLoaded?.invoke(parsedTrack)

                    val stream = currentStream ?: return@launch
                    val currentPos = playerInstance.currentPosition.coerceAtLeast(0L)
                    val playWhenReady = playerInstance.playWhenReady

                    val localSubItem = sub.copy(url = Uri.fromFile(localFile).toString())
                    activeExternalSubtitle = localSubItem

                    val mediaSource = buildMediaSource(stream)
                    playerInstance.setMediaSource(mediaSource, currentPos)
                    playerInstance.prepare()
                    playerInstance.playWhenReady = playWhenReady
                    playerInstance.trackSelectionParameters = playerInstance.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .build()
                    extractTracks(playerInstance.currentTracks)
                    Log.i(TAG, "Successfully attached local subtitle: ${localFile.name} for ${sub.label}")
                } else {
                    Log.w(TAG, "Failed to download subtitle file for ${sub.label}")
                }
            }
        }
    }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.playbackState == Player.STATE_IDLE || _uiState.value.errorMessage != null) {
            recoverIfNeeded(autoPlay = true)
            return
        }
        if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0L)
            player.playWhenReady = true
            player.play()
            return
        }
        if (player.isPlaying) {
            player.pause()
        } else {
            player.playWhenReady = true
            player.play()
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = (Math.round(speed * 20f) / 20f).coerceIn(0.25f, 3.0f)
        exoPlayer?.setPlaybackSpeed(clamped)
        _uiState.value = _uiState.value.copy(playbackSpeed = clamped)
        Log.i(TAG, "Playback speed set to: ${clamped}x")
    }

    fun seekTo(positionMs: Long) {
        val dur = exoPlayer?.duration ?: C.TIME_UNSET
        val target = if (dur > 0L && dur != C.TIME_UNSET) {
            positionMs.coerceIn(0L, dur)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        lastKnownPositionMs = target
        pendingSeekTargetMs = target
        pendingSeekDeadlineElapsedMs = SystemClock.elapsedRealtime() + 2_800L
        _uiState.value = _uiState.value.copy(currentPositionMs = target)
        exoPlayer?.seekTo(target)
    }

    fun seekBy(offsetMs: Long) {
        exoPlayer?.let { player ->
            val dur = player.duration
            val basePos = if (pendingSeekTargetMs >= 0L &&
                SystemClock.elapsedRealtime() < pendingSeekDeadlineElapsedMs
            ) {
                pendingSeekTargetMs
            } else {
                player.currentPosition
            }
            val target = basePos + offsetMs
            val newPos = if (dur > 0L && dur != C.TIME_UNSET) {
                target.coerceIn(0L, dur)
            } else {
                target.coerceAtLeast(0L)
            }
            lastKnownPositionMs = newPos
            pendingSeekTargetMs = newPos
            pendingSeekDeadlineElapsedMs = SystemClock.elapsedRealtime() + 2_800L
            _uiState.value = _uiState.value.copy(currentPositionMs = newPos)
            player.seekTo(newPos)
        }
    }

    private fun startProgressTracking() {
        scope.launch {
            while (isActive) {
                exoPlayer?.let { player ->
                    if (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING) {
                        val rawPos = player.currentPosition.coerceAtLeast(0L)
                        val pending = pendingSeekTargetMs
                        val reportedPos = if (pending >= 0L) {
                            val settled = (player.playbackState == Player.STATE_READY &&
                                kotlin.math.abs(rawPos - pending) <= 3_500L) ||
                                SystemClock.elapsedRealtime() >= pendingSeekDeadlineElapsedMs
                            if (settled) {
                                pendingSeekTargetMs = -1L
                                rawPos
                            } else {
                                pending
                            }
                        } else {
                            rawPos
                        }
                        if (player.playbackState == Player.STATE_READY || reportedPos > 0L) {
                            lastKnownPositionMs = reportedPos
                        }
                        val dur = player.duration.coerceAtLeast(0L)
                        val buf = player.bufferedPercentage
                        onPositionUpdate?.invoke(reportedPos)
                        _uiState.value = _uiState.value.copy(
                            currentPositionMs = reportedPos,
                            durationMs = if (dur == C.TIME_UNSET) 0L else dur,
                            bufferedPercentage = buf
                        )
                    }
                }
                delay(100)
            }
        }
    }

    fun release() {
        startupWatchdogJob?.cancel()
        startupWatchdogJob = null
        midPlaybackStallJob?.cancel()
        midPlaybackStallJob = null
        recoveryJob?.cancel()
        recoveryJob = null
        exoPlayer?.removeListener(playerListener)
        exoPlayer?.release()
        exoPlayer = null
    }

    companion object {
        private const val TAG = "NativePlayerEngine"
        private const val RECOVERY_WINDOW_RESET_MS = 60_000L
        private const val MID_PLAYBACK_STALL_TIMEOUT_MS = 12_000L

        /**
         * Normalizes letterboxed cinema dimensions (e.g. `1920x804` -> `"1080p"`, `3840x1608` -> `"4K"`)
         * while preserving exact pixel dimensions in [VideoQualityInfo.resolution].
         */
        internal fun formatStandardResolutionLabel(width: Int, height: Int): String? {
            if (width <= 0 && height <= 0) return null
            return when {
                width >= 3800 || height >= 2100 -> "4K"
                width >= 1900 || height >= 1000 -> "1080p"
                width >= 1260 || height >= 680 -> "720p"
                width >= 820 || height >= 460 -> "480p"
                height > 0 -> "${height}p"
                else -> null
            }
        }
    }
}

/**
 * Pure policy governing segment/chunk HTTP retries and mid-playback recovery decisions
 * so transient CDN/network drops recover smoothly without unwanted server switches.
 */
object StreamErrorRecoveryPolicy {
    const val MAX_RETRY_COUNT = 4
    const val MAX_MID_PLAYBACK_RECOVERY_ATTEMPTS = 2
    const val NO_RETRY = -1L

    private val FATAL_HTTP_CODES = setOf(404, 410, 451)
    private val TRANSIENT_HTTP_BACKOFF_MS = longArrayOf(600L, 1400L, 2500L, 4000L)
    private val NETWORK_IO_BACKOFF_MS = longArrayOf(400L, 1000L, 2000L, 3500L)

    fun getRetryDelayMs(
        httpStatusCode: Int?,
        errorCount: Int,
        hasPlaybackStarted: Boolean
    ): Long {
        if (errorCount <= 0 || errorCount > MAX_RETRY_COUNT) return NO_RETRY

        if (httpStatusCode == null) {
            return NETWORK_IO_BACKOFF_MS[(errorCount - 1).coerceIn(0, NETWORK_IO_BACKOFF_MS.lastIndex)]
        }

        return when {
            httpStatusCode in FATAL_HTTP_CODES -> NO_RETRY
            httpStatusCode == 401 || httpStatusCode == 403 -> {
                if (hasPlaybackStarted && errorCount == 1) 750L else NO_RETRY
            }
            httpStatusCode == 408 || httpStatusCode == 425 || httpStatusCode == 429 || httpStatusCode in 500..599 -> {
                TRANSIENT_HTTP_BACKOFF_MS[(errorCount - 1).coerceIn(0, TRANSIENT_HTTP_BACKOFF_MS.lastIndex)]
            }
            else -> if (errorCount == 1) 600L else NO_RETRY
        }
    }

    fun isContainerParsingError(error: PlaybackException?): Boolean {
        if (error == null) return false
        val causeChain = generateSequence<Throwable>(error) { it.cause }
        if (causeChain.any { it is ParserException }) return true
        val messages = causeChain.flatMap { listOf(it.javaClass.name, it.message) }.toList()
        return isContainerParsingDetail(error.errorCode, messages)
    }

    internal fun isContainerParsingDetail(errorCode: Int?, details: List<String?>): Boolean {
        if (errorCode != null && errorCode in 3000..3999) return true
        val combined = details.filterNotNull().joinToString(" ")
        if (combined.isBlank()) return false
        return combined.contains(RecoveringMatroskaExtractor.VARINT_ERROR_MESSAGE, ignoreCase = true) ||
            combined.contains("ParserException", ignoreCase = true) ||
            combined.contains("MalformedContainer", ignoreCase = true)
    }

    fun canAttemptMidPlaybackRecovery(
        hasPlaybackStarted: Boolean,
        isRecoverableIoError: Boolean,
        recentRecoveryAttempts: Int
    ): Boolean {
        return hasPlaybackStarted &&
            isRecoverableIoError &&
            recentRecoveryAttempts < MAX_MID_PLAYBACK_RECOVERY_ATTEMPTS
    }

    fun shouldAttemptLinkRefresh(
        hasPlaybackStarted: Boolean,
        isRecoverableIoError: Boolean,
        isContainerParsingError: Boolean,
        providerId: String?,
        isAccessDenied: Boolean = false
    ): Boolean {
        if (isContainerParsingError || providerId.equals("local", ignoreCase = true)) {
            return false
        }
        return (hasPlaybackStarted && isRecoverableIoError) || isAccessDenied
    }

    fun isAccessDenied(httpStatusCode: Int?, deniedStatusCode: Int?): Boolean {
        return httpStatusCode == 401 || httpStatusCode == 403 || deniedStatusCode == 403
    }

    internal fun extractHttpStatusCode(throwable: Throwable?): Int? {
        return generateSequence(throwable) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()
            ?.responseCode
    }

    fun selectNextFailoverCandidateUrl(
        availableUrls: List<Pair<String, String>>,
        failedUrls: Set<String>,
        urlQualities: Map<String, String> = emptyMap(),
        preferredQualityBadge: String? = null
    ): String? {
        val failedHosts = failedUrls.mapNotNullTo(HashSet()) { extractHostOrNull(it) }
        val nonFailed = availableUrls.filter { it.first !in failedUrls }
        if (nonFailed.isEmpty()) return null

        fun isPlayableNonGDrive(server: String) = !server.equals("GDrive (download only)", ignoreCase = true)
        fun isDiffHost(url: String) = extractHostOrNull(url)?.let { it !in failedHosts } ?: true

        if (!preferredQualityBadge.isNullOrBlank()) {
            val sameQuality = nonFailed.filter {
                urlQualities[it.first]?.equals(preferredQualityBadge, ignoreCase = true) == true
            }
            val sameQualityHealthy = sameQuality.firstOrNull { (url, server) ->
                isPlayableNonGDrive(server) &&
                    !server.equals("CF Mirror", ignoreCase = true) &&
                    isDiffHost(url)
            } ?: sameQuality.firstOrNull { (url, server) ->
                isPlayableNonGDrive(server) && isDiffHost(url)
            } ?: sameQuality.firstOrNull { (_, server) ->
                isPlayableNonGDrive(server)
            }
            if (sameQualityHealthy != null) return sameQualityHealthy.first
        }

        val differentHostPlayable = nonFailed.firstOrNull { (url, server) ->
            isPlayableNonGDrive(server) && isDiffHost(url)
        }
        return differentHostPlayable?.first
            ?: nonFailed.firstOrNull { isPlayableNonGDrive(it.second) }?.first
            ?: nonFailed.first().first
    }

    private fun extractHostOrNull(url: String): String? {
        return try {
            URI(url).host?.lowercase()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun canFailoverToAnotherServer(
        hasPlaybackStarted: Boolean,
        isRecoverableIoError: Boolean
    ): Boolean {
        return !hasPlaybackStarted || isRecoverableIoError
    }
}
