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
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import com.oam.zenithmovies.data.livetv.LiveTvClearKeyHelper
import com.oam.zenithmovies.core.network.CookieSyncManager
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.core.network.RemoteSourceFailures
import com.oam.zenithmovies.core.network.UserAgent
import com.oam.zenithmovies.data.provider.BingeApiProvider
import com.oam.zenithmovies.data.provider.VidPrimeProvider
import com.oam.zenithmovies.data.provider.VidRockProvider
import com.oam.zenithmovies.data.provider.VidSrcMovProvider
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.data.repository.PerformanceModePolicy
import com.oam.zenithmovies.data.repository.PlaybackServerPreferenceManager
import com.oam.zenithmovies.data.repository.SubtitleRepository
import com.oam.zenithmovies.streaming.diagnostics.MediaTelemetryContext
import com.oam.zenithmovies.streaming.diagnostics.StreamingDiagnostics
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
    private val _activePlayerState = MutableStateFlow<ExoPlayer?>(null)
    val activePlayerState: StateFlow<ExoPlayer?> = _activePlayerState.asStateFlow()
    var onActivePlayerChanged: ((newPlayer: ExoPlayer?, oldPlayer: ExoPlayer?) -> Unit)? = null

    data class PlaybackErrorInfo(
        val title: String,
        val summary: String,
        val codeLabel: String? = null,
        val isNetworkError: Boolean = false,
        val copyReportText: String = ""
    )

    data class PlayerUiState(
        val isPlaying: Boolean = false,
        val isBuffering: Boolean = false,
        val currentPositionMs: Long = 0L,
        val durationMs: Long = 0L,
        val bufferedPercentage: Int = 0,
        val errorMessage: String? = null,
        val errorInfo: PlaybackErrorInfo? = null,
        val pendingSwitchLabel: String? = null,
        val videoQualities: List<VideoQualityInfo> = emptyList(),
        val audioTracks: List<AudioTrackInfo> = emptyList(),
        val subtitleTracks: List<SubtitleTrackInfo> = emptyList(),
        val selectedQualityIndex: Int = -1,
        val selectedAudioTrackIndex: Int = -1,
        val selectedSubtitleTrackIndex: Int = -1,
        val audioDelayMs: Long = 0L,
        val subtitleDelayMs: Long = 0L,
        val playbackSpeed: Float = 1.0f,
        val isMuted: Boolean = false,
        val videoFrameRate: Float = 0f,
        val activeVideoWidth: Int = 0,
        val activeVideoHeight: Int = 0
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
    @Volatile
    private var currentStreamErrored = false
    @Volatile
    private var isExternalRefreshActive = false
    val hasStartedPlayback: Boolean
        get() = hasPlaybackStartedForCurrentStream
    private var midPlaybackRecoveryAttempts = 0
    private var lastMidPlaybackRecoveryAtMs = 0L
    private var selectedVideoQualityIndex = -1
    private var selectedAudioIndex = -1
    private var selectedSubtitleIndex = -1

    @Volatile
    private var activeDiagnosticSessionId: String? = null
    @Volatile
    private var bufferingStartedElapsedMs: Long = -1L
    @Volatile
    private var pendingQualitySwitchLabel: String? = null
    @Volatile
    private var pendingQualitySwitchStartedMs: Long = 0L
    @Volatile
    private var lastBandwidthSampleElapsedMs: Long = 0L
    @Volatile
    private var streamAttemptStartedElapsedMs: Long = 0L
    @Volatile
    private var glSharpenEnabled: Boolean = false
    @Volatile
    private var glSharpenLevel: com.oam.zenithmovies.ai.VideoSharpenLevel = com.oam.zenithmovies.ai.VideoSharpenLevel.BALANCED
    @Volatile
    private var hasAppliedGlEffects: Boolean = false
    private val banditPicker: com.oam.zenithmovies.ai.StreamBanditPicker? by lazy {
        runCatching { com.oam.zenithmovies.ai.StreamBanditPicker.getInstance(context) }.getOrNull()
    }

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
            val isBuffering = playbackState == Player.STATE_BUFFERING || isExternalRefreshActive
            val duration = exoPlayer?.duration?.coerceAtLeast(0L) ?: 0L
            _uiState.value = _uiState.value.copy(
                isBuffering = isBuffering,
                durationMs = if (duration == C.TIME_UNSET) 0L else duration
            )

            if (playbackState == Player.STATE_ENDED) {
                recordBufferingEndIfActive()
                startupWatchdogJob?.cancel()
                startupWatchdogJob = null
                midPlaybackStallJob?.cancel()
                midPlaybackStallJob = null
                Log.i(TAG, "Playback ended (STATE_ENDED)")
                StreamingDiagnostics.recordPlayerEvent(
                    sessionId = activeDiagnosticSessionId,
                    provider = currentStream?.let { "${it.providerId}/${it.serverName}" } ?: "unknown",
                    streamUrl = currentStream?.url,
                    eventType = "PLAYBACK_ENDED",
                    bufferLevelSec = currentBufferLevelSec(),
                    positionSec = currentPlaybackPositionMs() / 1000.0
                )
                StreamingDiagnostics.endActiveSession()
                onPlaybackEnded?.invoke()
            } else if (playbackState == Player.STATE_IDLE) {
                recordBufferingEndIfActive()
                midPlaybackStallJob?.cancel()
                midPlaybackStallJob = null
            } else if (playbackState == Player.STATE_READY) {
                recordBufferingEndIfActive()
                val switchLabel = pendingQualitySwitchLabel
                if (switchLabel != null) {
                    val switchElapsed = (SystemClock.elapsedRealtime() - pendingQualitySwitchStartedMs).coerceAtLeast(0L)
                    pendingQualitySwitchLabel = null
                    val fmt = exoPlayer?.videoFormat
                    StreamingDiagnostics.recordPlayerEvent(
                        sessionId = activeDiagnosticSessionId,
                        provider = currentStream?.let { "${it.providerId}/${it.serverName}" } ?: "unknown",
                        streamUrl = currentStream?.url,
                        eventType = "QUALITY_SWITCH_SUCCESS",
                        resolution = fmt?.let { if (it.width > 0 && it.height > 0) "${it.width}x${it.height}" else null },
                        bitrateBps = fmt?.bitrate?.takeIf { it > 0 }?.toLong(),
                        codecs = fmt?.codecs,
                        qualityLabel = switchLabel,
                        bufferLevelSec = currentBufferLevelSec(),
                        positionSec = currentPlaybackPositionMs() / 1000.0,
                        detail = "Ready in ${switchElapsed}ms"
                    )
                }
                if (!hasPlaybackStartedForCurrentStream) {
                    val activeS = currentStream
                    if (activeS != null && streamAttemptStartedElapsedMs > 0L) {
                        val startupMs = (SystemClock.elapsedRealtime() - streamAttemptStartedElapsedMs).coerceAtLeast(100L)
                        banditPicker?.recordStartupSuccess(activeS, startupMs)
                    }
                }
                hasPlaybackStartedForCurrentStream = true
                currentStreamErrored = false
                isExternalRefreshActive = false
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
            } else if (isBuffering) {
                if (bufferingStartedElapsedMs < 0L) {
                    bufferingStartedElapsedMs = SystemClock.elapsedRealtime()
                    StreamingDiagnostics.recordPlayerEvent(
                        sessionId = activeDiagnosticSessionId,
                        provider = currentStream?.let { "${it.providerId}/${it.serverName}" } ?: "unknown",
                        streamUrl = currentStream?.url,
                        eventType = "BUFFERING_START",
                        bufferLevelSec = currentBufferLevelSec(),
                        positionSec = currentPlaybackPositionMs() / 1000.0,
                        qualityLabel = currentStream?.qualityBadge
                    )
                }
                if (hasPlaybackStartedForCurrentStream && exoPlayer?.playWhenReady == true && midPlaybackStallJob == null) {
                    startMidPlaybackStallWatchdog()
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.value = _uiState.value.copy(isPlaying = isPlaying)
            if (isPlaying) {
                if (!hasPlaybackStartedForCurrentStream) {
                    val activeS = currentStream
                    if (activeS != null && streamAttemptStartedElapsedMs > 0L) {
                        val startupMs = (SystemClock.elapsedRealtime() - streamAttemptStartedElapsedMs).coerceAtLeast(100L)
                        banditPicker?.recordStartupSuccess(activeS, startupMs)
                    }
                }
                hasPlaybackStartedForCurrentStream = true
                currentStreamErrored = false
                isExternalRefreshActive = false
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
            currentStreamErrored = true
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
            StreamingDiagnostics.recordPlayerEvent(
                sessionId = activeDiagnosticSessionId,
                provider = stream?.let { "${it.providerId}/${it.serverName}" } ?: "unknown",
                streamUrl = stream?.url,
                eventType = "PLAYER_ERROR",
                bufferLevelSec = currentBufferLevelSec(),
                positionSec = currentPlaybackPositionMs() / 1000.0,
                httpStatusCode = httpStatus ?: deniedError?.status,
                detail = "${error.errorCodeName}: ${error.message ?: error.cause?.message ?: "unknown"}"
            )
            val isTextDisabled = error.errorCode == PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK &&
                (activeExternalSubtitle != null || selectedSubtitleIndex >= 0)
            if (isTextDisabled && stream != null) {
                Log.w(TAG, "Media3 runtime check error during subtitle rendering; disabling problematic text track & recovering playback cleanly.")
                selectedSubtitleIndex = -1
                activeExternalSubtitle = null
                val resumePos = currentPlaybackPositionMs()
                val shouldAutoPlay = exoPlayer?.playWhenReady ?: true
                exoPlayer?.let { p ->
                    p.trackSelectionParameters = p.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .build()
                }
                _uiState.value = _uiState.value.copy(errorMessage = null, errorInfo = null, isBuffering = true)
                playStreamInternal(
                    stream = stream,
                    preservePositionMs = resumePos,
                    autoPlay = shouldAutoPlay,
                    enableStartupWatchdog = false
                )
                return
            }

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
                _uiState.value = _uiState.value.copy(errorMessage = null, errorInfo = null, isBuffering = true)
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

            if (stream != null && !isRecoverableIo && deniedError == null && !isAccessDenied) {
                banditPicker?.recordFailure(stream)
            } else if (stream != null && hasAttemptedFailover) {
                banditPicker?.recordFailure(stream)
            }

            if (stream != null &&
                StreamErrorRecoveryPolicy.shouldAttemptLinkRefresh(
                    hasPlaybackStarted = hasPlaybackStartedForCurrentStream,
                    isRecoverableIoError = isRecoverableIo,
                    isContainerParsingError = isContainerParsing,
                    providerId = stream.providerId,
                    isAccessDenied = isAccessDenied,
                    serverName = stream.serverName,
                    streamUrl = stream.url
                ) &&
                onRefreshExpiredStream?.invoke(stream) == true
            ) {
                Log.i(TAG, "URL refresh triggered for server link [${stream.serverName}] (started=$hasPlaybackStartedForCurrentStream, accessDenied=$isAccessDenied)")
                _uiState.value = _uiState.value.copy(errorMessage = null, errorInfo = null, isBuffering = true)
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

            val isStaticCfWorker = StreamErrorRecoveryPolicy.isStaticWorkerQuotaStream(
                stream?.serverName,
                stream?.url
            )
            val friendlyMsg = when {
                isStaticCfWorker && (httpStatus == 403 || deniedError?.status == 403) ->
                    "CF Worker server hit its download quota (HTTP 403). Please select another server."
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
            val classified = PlaybackErrorClassifier.classify(
                error = error,
                fallbackMessage = friendlyMsg,
                stream = stream,
                httpStatus = httpStatus ?: deniedError?.status,
                isExhausted = false
            )
            _uiState.value = _uiState.value.copy(
                errorMessage = friendlyMsg,
                errorInfo = classified,
                isBuffering = false,
                isPlaying = false
            )
        }

        override fun onTracksChanged(tracks: Tracks) {
            extractTracks(tracks)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                val cur = _uiState.value
                if (cur.activeVideoWidth != videoSize.width || cur.activeVideoHeight != videoSize.height) {
                    _uiState.value = cur.copy(
                        activeVideoWidth = videoSize.width,
                        activeVideoHeight = videoSize.height
                    )
                    exoPlayer?.let { extractTracks(it.currentTracks) }
                }
            }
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
    var onEmbeddedTrackSelected: (() -> Unit)? = null
    var onSubtitleTracksCleared: (() -> Unit)? = null

    private val delays = DelayRenderersFactory.Delays()

    private val diagnosticAnalyticsListener = object : AnalyticsListener {
        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: androidx.media3.common.Format,
            decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
        ) {
            val res = if (format.width > 0 && format.height > 0) "${format.width}x${format.height}" else null
            val bitrate = format.bitrate.takeIf { it > 0 }?.toLong()
            if (format.frameRate > 1f || (format.width > 0 && format.height > 0)) {
                _uiState.value = _uiState.value.copy(
                    videoFrameRate = if (format.frameRate > 1f) format.frameRate else _uiState.value.videoFrameRate,
                    activeVideoWidth = if (format.width > 0) format.width else _uiState.value.activeVideoWidth,
                    activeVideoHeight = if (format.height > 0) format.height else _uiState.value.activeVideoHeight
                )
            }
            val stream = currentStream
            val pendingLabel = pendingQualitySwitchLabel
            if (pendingLabel != null) {
                val elapsed = (SystemClock.elapsedRealtime() - pendingQualitySwitchStartedMs).coerceAtLeast(0L)
                pendingQualitySwitchLabel = null
                StreamingDiagnostics.recordPlayerEvent(
                    sessionId = activeDiagnosticSessionId,
                    provider = stream?.let { "${it.providerId}/${it.serverName}" } ?: "unknown",
                    streamUrl = stream?.url,
                    eventType = "QUALITY_SWITCH_SUCCESS",
                    resolution = res,
                    bitrateBps = bitrate,
                    codecs = format.codecs,
                    qualityLabel = pendingLabel,
                    bufferLevelSec = currentBufferLevelSec(),
                    positionSec = currentPlaybackPositionMs() / 1000.0,
                    detail = "Switched format in ${elapsed}ms"
                )
            } else {
                StreamingDiagnostics.recordPlayerEvent(
                    sessionId = activeDiagnosticSessionId,
                    provider = stream?.let { "${it.providerId}/${it.serverName}" } ?: "unknown",
                    streamUrl = stream?.url,
                    eventType = "FORMAT_CHANGED",
                    resolution = res,
                    bitrateBps = bitrate,
                    codecs = format.codecs,
                    qualityLabel = formatStandardResolutionLabel(format.width, format.height),
                    bufferLevelSec = currentBufferLevelSec(),
                    positionSec = currentPlaybackPositionMs() / 1000.0
                )
            }
            exoPlayer?.let { extractTracks(it.currentTracks) }
        }

        override fun onBandwidthEstimate(
            eventTime: AnalyticsListener.EventTime,
            totalLoadTimeMs: Int,
            totalBytesLoaded: Long,
            bitrateEstimate: Long
        ) {
            val nowElapsed = SystemClock.elapsedRealtime()
            if (nowElapsed - lastBandwidthSampleElapsedMs < 5_000L) return
            lastBandwidthSampleElapsedMs = nowElapsed
            val stream = currentStream ?: return
            val fmt = exoPlayer?.videoFormat
            StreamingDiagnostics.recordPlayerEvent(
                sessionId = activeDiagnosticSessionId,
                provider = "${stream.providerId}/${stream.serverName}",
                streamUrl = stream.url,
                eventType = "BANDWIDTH_SAMPLE",
                resolution = fmt?.let { if (it.width > 0 && it.height > 0) "${it.width}x${it.height}" else null },
                bitrateBps = fmt?.bitrate?.takeIf { it > 0 }?.toLong(),
                bufferLevelSec = currentBufferLevelSec(),
                positionSec = currentPlaybackPositionMs() / 1000.0,
                bandwidthEstimateMbps = bitrateEstimate / 1_000_000.0
            )
        }

        override fun onLoadError(
            eventTime: AnalyticsListener.EventTime,
            loadEventInfo: LoadEventInfo,
            mediaLoadData: MediaLoadData,
            error: java.io.IOException,
            wasCanceled: Boolean
        ) {
            if (wasCanceled) return
            val httpStatus = (error as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            val stream = currentStream
            StreamingDiagnostics.recordPlayerEvent(
                sessionId = activeDiagnosticSessionId,
                provider = stream?.let { "${it.providerId}/${it.serverName}" } ?: "unknown",
                streamUrl = stream?.url,
                eventType = "LOAD_ERROR",
                bufferLevelSec = currentBufferLevelSec(),
                positionSec = currentPlaybackPositionMs() / 1000.0,
                httpStatusCode = httpStatus,
                detail = "${error.javaClass.simpleName}: ${error.message ?: "load failed"}"
            )
        }
    }

    init {
        initializePlayer()
        startProgressTracking()
    }

    private var stagingPlayer: ExoPlayer? = null
    private var stagingListener: Player.Listener? = null
    private var stagingTimeoutJob: kotlinx.coroutines.Job? = null
    private var stagingReadyCheckJob: kotlinx.coroutines.Job? = null
    private var pendingStagingStream: StreamItem? = null

    private fun isPerformanceModeEnabled(): Boolean =
        AppearancePreferencesManager.getInstance(context).currentConfig.performanceModeEnabled

    private fun buildExoPlayerInstance(
        muted: Boolean = false,
        minBufferMs: Int = 20_000,
        maxBufferMs: Int = 60_000,
        bufferForPlaybackMs: Int = 1_500,
        bufferForPlaybackAfterRebufferMs: Int = 3_000,
        backBufferMs: Int = 15_000
    ): ExoPlayer {
        val renderersFactory = DelayRenderersFactory(context, delays)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                minBufferMs,
                maxBufferMs,
                bufferForPlaybackMs,
                bufferForPlaybackAfterRebufferMs
            )
            .setBackBuffer(backBufferMs, true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        return ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setLoadControl(loadControl)
            .build().apply {
                if (muted) volume = 0f
                setSeekParameters(SeekParameters.CLOSEST_SYNC)
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
    }

    private fun initializePlayer() {
        val perfMode = isPerformanceModeEnabled()
        val exoProfile = PerformanceModePolicy.exoPlayerProfile(perfMode)
        ParallelDataSource.setEnabled(
            PlaybackServerPreferenceManager.getInstance(context).isParallelStreamingEnabled() &&
                exoProfile.allowParallelRangeStreams
        )
        val created = buildExoPlayerInstance(
            muted = false,
            minBufferMs = exoProfile.minBufferMs,
            maxBufferMs = exoProfile.maxBufferMs,
            bufferForPlaybackMs = exoProfile.bufferForPlaybackMs,
            bufferForPlaybackAfterRebufferMs = exoProfile.bufferForPlaybackAfterRebufferMs,
            backBufferMs = exoProfile.backBufferMs
        ).apply {
            playWhenReady = true
            addListener(playerListener)
            addAnalyticsListener(diagnosticAnalyticsListener)
        }
        exoPlayer = created
        _activePlayerState.value = created
    }

    private fun currentBufferLevelSec(): Double {
        val player = exoPlayer ?: return 0.0
        val buffered = player.bufferedPosition.coerceAtLeast(0L)
        val pos = player.currentPosition.coerceAtLeast(0L)
        return ((buffered - pos).coerceAtLeast(0L)) / 1000.0
    }

    private fun recordBufferingEndIfActive() {
        val started = bufferingStartedElapsedMs
        if (started < 0L) return
        bufferingStartedElapsedMs = -1L
        val durationMs = (SystemClock.elapsedRealtime() - started).coerceAtLeast(0L)
        val stream = currentStream
        if (hasPlaybackStartedForCurrentStream && stream != null && durationMs >= 350L) {
            banditPicker?.recordRebuffer(stream, durationMs)
        }
        StreamingDiagnostics.recordPlayerEvent(
            sessionId = activeDiagnosticSessionId,
            provider = stream?.let { "${it.providerId}/${it.serverName}" } ?: "unknown",
            streamUrl = stream?.url,
            eventType = "BUFFERING_END",
            bufferLevelSec = currentBufferLevelSec(),
            positionSec = currentPlaybackPositionMs() / 1000.0,
            bufferingDurationMs = durationMs
        )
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
     * Updates Media3 OpenGL ES sharpening effect configuration for devices on API 24-32.
     * On API 33+, AGSL RuntimeShader applies directly to TextureView without re-preparing ExoPlayer.
     */
    fun setVideoShaderConfig(
        enabled: Boolean,
        level: com.oam.zenithmovies.ai.VideoSharpenLevel
    ) {
        val changed = glSharpenEnabled != enabled || glSharpenLevel != level
        glSharpenEnabled = enabled
        glSharpenLevel = level
        if (!changed || com.oam.zenithmovies.ai.VideoShaderEnhancer.supportsInstantSurfaceShader()) return

        val stream = currentStream ?: return
        val player = exoPlayer ?: return
        val state = player.playbackState
        if (state == Player.STATE_READY || state == Player.STATE_BUFFERING) {
            val posMs = currentPlaybackPositionMs()
            val shouldPlay = player.playWhenReady
            playStreamInternal(
                stream = stream,
                preservePositionMs = posMs,
                autoPlay = shouldPlay,
                enableStartupWatchdog = false
            )
        }
    }

    fun showPlaybackError(message: String) {
        startupWatchdogJob?.cancel()
        startupWatchdogJob = null
        midPlaybackStallJob?.cancel()
        midPlaybackStallJob = null
        recoveryJob?.cancel()
        recoveryJob = null
        isExternalRefreshActive = false
        currentStreamErrored = true
        _uiState.value = _uiState.value.copy(
            errorMessage = message,
            errorInfo = PlaybackErrorClassifier.classify(
                error = null,
                fallbackMessage = message,
                stream = currentStream,
                httpStatus = null,
                isExhausted = true
            ),
            isBuffering = false,
            isPlaying = false
        )
    }

    fun setExternalRefreshInProgress(inProgress: Boolean) {
        isExternalRefreshActive = inProgress
        if (inProgress) {
            startupWatchdogJob?.cancel()
            startupWatchdogJob = null
            recoveryJob?.cancel()
            recoveryJob = null
            _uiState.value = _uiState.value.copy(errorMessage = null, errorInfo = null, isBuffering = true)
        } else {
            val state = exoPlayer?.playbackState
            _uiState.value = _uiState.value.copy(isBuffering = state == Player.STATE_BUFFERING)
        }
    }

    /**
     * Prepares and starts instant playback of a [StreamItem].
     * Starts video immediately without blocking on external subtitle network calls.
     */
    fun playStream(
        stream: StreamItem,
        preservePosition: Boolean = false,
        initialPositionMs: Long = 0L,
        forceReload: Boolean = false
    ) {
        if (!forceReload &&
            !currentStreamErrored &&
            currentStream?.url == stream.url &&
            exoPlayer != null &&
            exoPlayer?.playbackState != Player.STATE_IDLE &&
            exoPlayer?.playbackState != Player.STATE_ENDED
        ) {
            return
        }
        cancelPendingSeamlessSwitch()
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
        currentStreamErrored = false
        isExternalRefreshActive = false
        midPlaybackRecoveryAttempts = 0
        lastMidPlaybackRecoveryAtMs = 0L
        val previousStreamUrl = currentStream?.url
        currentStream = stream
        if (previousStreamUrl != null && previousStreamUrl != stream.url) {
            selectedSubtitleIndex = -1
            activeExternalSubtitle = null
            onSubtitleTracksCleared?.invoke()
        }
        // Smart Hybrid: reset external list to keep only user-picked LOCAL subtitles and this
        // stream's own SERVER subtitles (third-party OpenSubtitles are only added when requested).
        val preservedLocalSubs = availableExternalSubtitles.filter {
            it.source == com.oam.zenithmovies.streaming.model.SubtitleSource.LOCAL
        }
        availableExternalSubtitles = SubtitleRepository.filterVisibleExternalSubtitles(
            streamSubtitles = stream.subtitles,
            localSubtitles = preservedLocalSubs,
            onlineSubtitles = emptyList(),
            includeOnlineSubtitles = false
        ).sortedBy { subtitleSourceRank(it.source) }
        lastKnownPositionMs = targetPosition
        pendingSeekTargetMs = -1L
        pendingSeekDeadlineElapsedMs = 0L
        selectedVideoQualityIndex = -1
        selectedAudioIndex = -1
        bufferingStartedElapsedMs = -1L
        lastBandwidthSampleElapsedMs = 0L
        _uiState.value = _uiState.value.copy(activeVideoWidth = 0, activeVideoHeight = 0)

        val prefMgr = PlaybackServerPreferenceManager.getInstance(context)
        val exoProfile = PerformanceModePolicy.exoPlayerProfile(isPerformanceModeEnabled())
        val parallelEnabled = prefMgr.isParallelStreamingEnabled() && exoProfile.allowParallelRangeStreams
        ParallelDataSource.setEnabled(parallelEnabled)

        activeDiagnosticSessionId = StreamingDiagnostics.startSession(
            providerId = stream.providerId,
            providerName = stream.providerName,
            serverName = stream.serverName,
            streamUrl = stream.url,
            mediaType = stream.mediaType.name,
            titleLabel = "${stream.title} (${stream.qualityBadge})",
            parallelStreamingEnabled = parallelEnabled
        )

        // Clear any previous manual video/audio track overrides and configure preferred audio language
        val globalPreferred = prefMgr.getPreferredAudioLanguage()
        val wantsHindi = stream.audioInfo.contains("Hindi", true) || stream.audioLanguages.contains("hi")
        val targetAudioLang = when {
            globalPreferred != "auto" -> globalPreferred
            wantsHindi -> "hi"
            else -> null
        }
        exoPlayer?.let { p ->
            val builder = p.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                .setMaxVideoBitrate(Int.MAX_VALUE)
            if (stream.isLiveStream) {
                builder.setPreferredAudioLanguages("hi", "hin", "en", "eng")
            } else if (targetAudioLang != null) {
                builder.setPreferredAudioLanguage(targetAudioLang)
            }
            p.trackSelectionParameters = builder.build()
        }

        playStreamInternal(stream, targetPosition)
    }

    /**
     * Registers available external subtitles discovered in the background.
     * Updates the track dialog immediately without interrupting ongoing playback.
     */
    private fun subtitleSourceRank(source: com.oam.zenithmovies.streaming.model.SubtitleSource): Int = when (source) {
        com.oam.zenithmovies.streaming.model.SubtitleSource.EMBEDDED -> 0
        com.oam.zenithmovies.streaming.model.SubtitleSource.LOCAL -> 1
        com.oam.zenithmovies.streaming.model.SubtitleSource.SERVER -> 2
        com.oam.zenithmovies.streaming.model.SubtitleSource.OPENSUBTITLES -> 3
    }

    fun setAvailableSubtitles(subtitles: List<SubtitleItem>) {
        if (subtitles.isEmpty()) return
        val streamSubs = currentStream?.subtitles.orEmpty()
        val merged = (streamSubs + subtitles + availableExternalSubtitles)
            .distinctBy { it.url }
            .sortedBy { subtitleSourceRank(it.source) }
        Log.i(TAG, "Registered ${merged.size} total available external subtitle tracks")
        availableExternalSubtitles = merged
        exoPlayer?.let { extractTracks(it.currentTracks) }

        // Only pre-warm stream-synced / local subtitles automatically (avoid blindly caching random OpenSubtitles rips)
        val syncSafeSub = merged.firstOrNull {
            (it.source == com.oam.zenithmovies.streaming.model.SubtitleSource.LOCAL ||
                it.source == com.oam.zenithmovies.streaming.model.SubtitleSource.SERVER) &&
                it.language?.startsWith("en", ignoreCase = true) == true
        } ?: merged.firstOrNull {
            it.source == com.oam.zenithmovies.streaming.model.SubtitleSource.LOCAL ||
                it.source == com.oam.zenithmovies.streaming.model.SubtitleSource.SERVER
        }
        if (syncSafeSub != null) {
            scope.launch {
                SubtitleRepository.downloadSubtitleFile(context, syncSafeSub)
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
        currentStreamErrored = false
        isExternalRefreshActive = false

        _uiState.value = _uiState.value.copy(errorMessage = null, errorInfo = null, isBuffering = true)
        Log.i(TAG, "Preparing stream for instant playback [${stream.serverName}]: ${stream.url}")
        val mediaSource = buildMediaSource(stream)
        streamAttemptStartedElapsedMs = SystemClock.elapsedRealtime()

        val glEffects = com.oam.zenithmovies.ai.VideoShaderEnhancer.buildMedia3Effects(
            sharpenEnabled = glSharpenEnabled,
            sharpenLevel = glSharpenLevel
        )
        if (glEffects.isNotEmpty() || hasAppliedGlEffects) {
            hasAppliedGlEffects = glEffects.isNotEmpty()
            runCatching { playerInstance.setVideoEffects(glEffects) }
        }

        if (preservePositionMs > 0L) {
            playerInstance.setMediaSource(mediaSource, preservePositionMs)
        } else {
            playerInstance.setMediaSource(mediaSource)
        }
        playerInstance.prepare()
        playerInstance.playWhenReady = autoPlay
        playerInstance.setPlaybackSpeed(_uiState.value.playbackSpeed)
        playerInstance.volume = if (_uiState.value.isMuted) 0f else 1f

        // Watchdog: only guard initial startup when autoPlay is enabled and stream hasn't become ready yet
        if (enableStartupWatchdog && autoPlay && !hasPlaybackStartedForCurrentStream) {
            startupWatchdogJob = scope.launch {
                val isDirect = stream.isDirectFile || stream.mediaType == StreamMediaType.PROGRESSIVE
                val timeoutMs = when {
                    preservePositionMs > 0L -> 18_000L
                    isDirect -> 15_000L
                    stream.providerId == "bingeapi" -> 14_000L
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
                    banditPicker?.recordFailure(stream)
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
                    // If user locked a fixed quality (e.g. 1080p) on an adaptive stream and it stalled,
                    // release the manual lock back to Auto (ABR) before abandoning the server.
                    val adaptiveVariants = _uiState.value.videoQualities.count { it.index >= 0 }
                    if (selectedVideoQualityIndex >= 0 && adaptiveVariants > 1) {
                        Log.w(TAG, "Releasing stalled fixed-quality lock back to Auto (ABR)")
                        StreamingDiagnostics.recordPlayerEvent(
                            sessionId = activeDiagnosticSessionId,
                            provider = "${stream.providerId}/${stream.serverName}",
                            streamUrl = stream.url,
                            eventType = "QUALITY_SWITCH_FALLBACK_AUTO",
                            bufferLevelSec = currentBufferLevelSec(),
                            positionSec = resumePos / 1000.0,
                            detail = "Stalled ${stalledElapsedMs}ms at manual index=$selectedVideoQualityIndex; reverting to Auto ABR"
                        )
                        selectVideoQuality(-1)
                        stalledElapsedMs = 0L
                        continue
                    }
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
        if (player.playbackState == Player.STATE_IDLE ||
            _uiState.value.errorMessage != null ||
            (currentStreamErrored && !player.isPlaying)
        ) {
            if (currentStreamErrored && onStreamPlaybackFailed?.invoke(stream) == true) {
                Log.i(TAG, "Recovering errored stream [${stream.serverName}] by failing over to alternate server")
                return
            }
            Log.i(TAG, "Recovering player after pause/lock/error at ${lastKnownPositionMs}ms (autoPlay=$autoPlay)")
            recoveryJob?.cancel()
            recoveryJob = null
            hasAttemptedFailover = false
            hasPlaybackStartedForCurrentStream = false
            currentStreamErrored = false
            isExternalRefreshActive = false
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
        val rawDataSourceFactory = buildDataSourceFactory(stream)
        val hdneaToken = if (stream.isLiveStream && stream.url.contains("__hdnea__=")) {
            stream.url.substringAfter("__hdnea__=").substringBefore("&").takeIf { it.isNotBlank() }
        } else {
            null
        }
        val dataSourceFactory: androidx.media3.datasource.DataSource.Factory = if (hdneaToken != null) {
            ResolvingDataSource.Factory(rawDataSourceFactory) { dataSpec ->
                val uriStr = dataSpec.uri.toString()
                if (!uriStr.contains("__hdnea__")) {
                    val sep = if (uriStr.contains("?")) "&" else "?"
                    dataSpec.buildUpon().setUri(Uri.parse("$uriStr${sep}__hdnea__=$hdneaToken")).build()
                } else {
                    dataSpec
                }
            }
        } else {
            rawDataSourceFactory
        }
        val uri = Uri.parse(stream.url)

        val errorPolicy = object : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(
            if (stream.isLiveStream) 8 else StreamErrorRecoveryPolicy.MAX_RETRY_COUNT
        ) {
            override fun getRetryDelayMsFor(
                loadErrorInfo: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
            ): Long {
                if (stream.isLiveStream) {
                    return super.getRetryDelayMsFor(loadErrorInfo)
                }
                if (RemoteSourceFailures.isDeniedError(loadErrorInfo.exception) != null) {
                    return C.TIME_UNSET
                }
                if (!hasPlaybackStartedForCurrentStream &&
                    RemoteSourceFailures.isConnectFailure(loadErrorInfo.exception)
                ) {
                    RemoteSourceFailures.recordHostUnreachable(stream.url)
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

        val lowerUrl = stream.url.lowercase()
        val isActuallyDash = stream.mediaType == StreamMediaType.DASH ||
            lowerUrl.contains(".mpd") ||
            lowerUrl.contains("format=mpd") ||
            lowerUrl.contains("/dash/")
        val isActuallyHls = !isActuallyDash && (
            stream.mediaType == StreamMediaType.HLS ||
                lowerUrl.contains(".m3u8") ||
                lowerUrl.contains("getm3u8") ||
                lowerUrl.contains("/hls/")
            )

        val extractorsFactory = RecoveringMatroskaExtractor.Factory(
            DefaultExtractorsFactory()
                .setMatroskaExtractorFlags(0)
                .setMp4ExtractorFlags(0)
        )

        val hlsDataSourceFactory = if (isActuallyHls && !stream.isLiveStream) {
            HlsSegmentSanitizer.SanitizingDataSourceFactory(dataSourceFactory)
        } else {
            dataSourceFactory
        }

        val progressiveDataSourceFactory = ChainedMatroskaDataSource.Factory(
            ParallelDataSource.Factory(dataSourceFactory)
        )

        val clearKeyManager = if (stream.clearKeyMap.isNotEmpty()) {
            val clearKeyBytes = LiveTvClearKeyHelper.createClearKeyJson(stream.clearKeyMap)
            val drmCallback = LocalMediaDrmCallback(clearKeyBytes)
            DefaultDrmSessionManager.Builder()
                .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
                .setMultiSession(true)
                .build(drmCallback)
        } else {
            null
        }

        val liveConfiguration = if (stream.isLiveStream) {
            MediaItem.LiveConfiguration.Builder()
                .setTargetOffsetMs(5000L)
                .setMinOffsetMs(2000L)
                .setMaxOffsetMs(12000L)
                .build()
        } else {
            null
        }

        // Attach active local subtitle if selected
        val activeSub = activeExternalSubtitle
        if (activeSub != null && !stream.isLiveStream) {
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

            return DefaultMediaSourceFactory(
                if (stream.mediaType == StreamMediaType.PROGRESSIVE) progressiveDataSourceFactory else dataSourceFactory,
                extractorsFactory
            )
                .setLoadErrorHandlingPolicy(errorPolicy)
                .createMediaSource(mediaItem)
        }

        val mediaItem = MediaItem.Builder()
            .setUri(uri)
            .apply {
                applyMimeType(stream)
                if (liveConfiguration != null) {
                    setLiveConfiguration(liveConfiguration)
                }
            }
            .build()

        return when {
            isActuallyDash -> DashMediaSource.Factory(dataSourceFactory)
                .setLoadErrorHandlingPolicy(errorPolicy)
                .apply { if (clearKeyManager != null) setDrmSessionManagerProvider { clearKeyManager } }
                .createMediaSource(mediaItem)
            isActuallyHls -> HlsMediaSource.Factory(hlsDataSourceFactory)
                .apply {
                    if (!stream.isLiveStream) {
                        setPlaylistParserFactory(SafeHlsPlaylistParserFactory())
                        setAllowChunklessPreparation(true)
                    }
                    if (clearKeyManager != null) setDrmSessionManagerProvider { clearKeyManager }
                }
                .setLoadErrorHandlingPolicy(errorPolicy)
                .createMediaSource(mediaItem)
            stream.isLiveStream -> DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
                .setLoadErrorHandlingPolicy(errorPolicy)
                .apply { if (clearKeyManager != null) setDrmSessionManagerProvider { clearKeyManager } }
                .createMediaSource(mediaItem)
            else -> ProgressiveMediaSource.Factory(progressiveDataSourceFactory, extractorsFactory)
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
        val isMobileDirectCdn = stream.stripDefaultReferer ||
            targetHost.startsWith("bcdn") ||
            (streamReferer.isBlank() &&
                stream.headers["User-Agent"]?.startsWith("ExoPlayerLib", ignoreCase = true) == true)
        val isMovieBoxInfra = !isMobileDirectCdn && (
            stream.providerId == "moviebox_web" ||
                (stream.providerId != "freekz" && (
                    targetHost.contains("hakunaymatata") ||
                        targetHost.contains("moviebox") ||
                        streamReferer.contains("moviebox")
                    ))
            )

        if (isMovieBoxInfra) {
            val mbOrigin = com.oam.zenithmovies.data.provider.ProviderCloudSupport
                .getDynamicUrl("moviebox", "https://officialmoviebox.com")
                .trimEnd('/')
            mergedHeaders["Referer"] = "$mbOrigin/"
            mergedHeaders["Origin"] = mbOrigin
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

        // 4. Session Cookies (Layer C) — merge without wiping stream-supplied headers (e.g. hd=on, t_hash_t)
        val explicitHeaderCookie = mergedHeaders.entries
            .firstOrNull { it.key.equals("Cookie", ignoreCase = true) }
            ?.value
        val suppliedCookie = listOfNotNull(
            explicitHeaderCookie?.takeIf { it.isNotBlank() },
            stream.cookie?.takeIf { it.isNotBlank() }
        ).joinToString("; ").takeIf { it.isNotBlank() }
        val activeCookie = CookieSyncManager.mergeCookieHeaders(stream.url, suppliedCookie)
        if (!activeCookie.isNullOrBlank()) {
            mergedHeaders.keys.removeAll { it.equals("Cookie", ignoreCase = true) }
            mergedHeaders["Cookie"] = activeCookie
        }

        val pinnedSessionId = activeDiagnosticSessionId
        val telemetryContext = MediaTelemetryContext(
            sessionIdProvider = { pinnedSessionId ?: activeDiagnosticSessionId },
            providerLabel = "${stream.providerId}/${stream.serverName}"
        )
        val useSystemDns = stream.providerId == "vidy" ||
            targetHost.contains("goldenkite") ||
            targetHost.contains("liquidrocket") ||
            streamReferer.contains("vidy", ignoreCase = true)
        val extraInterceptors = when (stream.providerId) {
            BingeApiProvider.PROVIDER_ID -> listOf(BingeApiProvider.createMediaInterceptor())
            VidSrcMovProvider.PROVIDER_ID -> listOf(VidSrcMovProvider.createMediaInterceptor())
            VidPrimeProvider.PROVIDER_ID -> listOf(VidPrimeProvider.createMediaInterceptor())
            VidRockProvider.PROVIDER_ID -> listOf(VidRockProvider.createMediaInterceptor())
            else -> emptyList()
        }
        val okHttpClient = NetworkClient.createMediaOkHttpClient(
            headers = mergedHeaders,
            telemetryContext = telemetryContext,
            useSystemDns = useSystemDns,
            preferDualStackIpv6 = stream.providerId == VidSrcMovProvider.PROVIDER_ID,
            extraInterceptors = extraInterceptors
        )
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
        val activeFormat = exoPlayer?.videoFormat
        val rawVideoTracks = mutableListOf<VideoQualityInfo>()
        tracks.groups.forEachIndexed { groupIndex, group ->
            if (group.type == C.TRACK_TYPE_VIDEO && group.length > 0) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val isSelected = if (selectedVideoQualityIndex != -1) {
                        false
                    } else {
                        isSameVideoFormat(format, activeFormat)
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
                val isSelected = activeExternalSubtitle?.url == sub.url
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

        // Order strictly by sync accuracy (Embedded -> Local -> Server -> Online/OpenSubtitles)
        val sortedSubtitles = subtitleList
            .sortedWith(compareBy<SubtitleTrackInfo> { subtitleSourceRank(it.sourceOrigin) }.thenBy { it.index })
            .mapIndexed { idx, info -> info.copy(index = idx) }
        subtitleList.clear()
        subtitleList.addAll(sortedSubtitles)
        selectedSubtitleIndex = subtitleList.indexOfFirst { it.isSelected }.let { if (it >= 0) it else -1 }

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

        val activeSubIndex = resolveActiveSubtitleIndex(
            subtitleList = subtitleList,
            isTextDisabled = isTextDisabled,
            hasActiveExternalSubtitle = activeExternalSubtitle != null
        )

        val finalizedAudioList = audioList.mapIndexed { idx, itm ->
            itm.copy(isSelected = (idx == activeAudioIndex))
        }

        val detectedWidth = activeFormat?.width?.takeIf { it > 0 } ?: _uiState.value.activeVideoWidth
        val detectedHeight = activeFormat?.height?.takeIf { it > 0 } ?: _uiState.value.activeVideoHeight
        _uiState.value = _uiState.value.copy(
            videoQualities = qualityList,
            audioTracks = finalizedAudioList,
            subtitleTracks = subtitleList,
            selectedQualityIndex = selectedVideoQualityIndex,
            selectedAudioTrackIndex = activeAudioIndex,
            selectedSubtitleTrackIndex = activeSubIndex,
            activeVideoWidth = detectedWidth,
            activeVideoHeight = detectedHeight
        )
    }

    fun selectVideoQuality(index: Int) {
        val playerInstance = exoPlayer ?: return
        selectedVideoQualityIndex = index
        val stream = currentStream

        if (index == -1) {
            // Auto: Clear all manual video overrides and restore full adaptive bitrate range
            Log.i(TAG, "Switched video quality to: Auto (Adaptive)")
            pendingQualitySwitchLabel = "Auto (Adaptive)"
            pendingQualitySwitchStartedMs = SystemClock.elapsedRealtime()
            StreamingDiagnostics.recordPlayerEvent(
                sessionId = activeDiagnosticSessionId,
                provider = stream?.let { "${it.providerId}/${it.serverName}" } ?: "unknown",
                streamUrl = stream?.url,
                eventType = "QUALITY_SWITCH_START",
                qualityLabel = "Auto (Adaptive)",
                bufferLevelSec = currentBufferLevelSec(),
                positionSec = currentPlaybackPositionMs() / 1000.0
            )
            playerInstance.trackSelectionParameters = playerInstance.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                .clearVideoSizeConstraints()
                .setMaxVideoBitrate(Int.MAX_VALUE)
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .build()
        } else {
            val target = _uiState.value.videoQualities.firstOrNull { it.index == index }
            if (target != null && target.groupIndex >= 0) {
                val currentTracks = playerInstance.currentTracks
                val group = currentTracks.groups.getOrNull(target.groupIndex)
                if (group != null && target.trackIndexInGroup in 0 until group.length) {
                    Log.i(TAG, "Switched video quality to: ${target.label} (${target.resolution})")
                    pendingQualitySwitchLabel = "${target.label} (${target.resolution})"
                    pendingQualitySwitchStartedMs = SystemClock.elapsedRealtime()
                    StreamingDiagnostics.recordPlayerEvent(
                        sessionId = activeDiagnosticSessionId,
                        provider = stream?.let { "${it.providerId}/${it.serverName}" } ?: "unknown",
                        streamUrl = stream?.url,
                        eventType = "QUALITY_SWITCH_START",
                        resolution = target.resolution,
                        codecs = target.codecs,
                        qualityLabel = target.label,
                        bufferLevelSec = currentBufferLevelSec(),
                        positionSec = currentPlaybackPositionMs() / 1000.0
                    )
                    val override = TrackSelectionOverride(group.mediaTrackGroup, target.trackIndexInGroup)
                    playerInstance.trackSelectionParameters = playerInstance.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                        .clearVideoSizeConstraints()
                        .setMaxVideoBitrate(Int.MAX_VALUE)
                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                        .setOverrideForType(override)
                        .build()
                }
            }
        }
        extractTracks(playerInstance.currentTracks)
    }

    fun cancelPendingSeamlessSwitch() {
        stagingTimeoutJob?.cancel()
        stagingTimeoutJob = null
        stagingReadyCheckJob?.cancel()
        stagingReadyCheckJob = null
        val oldStaging = stagingPlayer
        stagingPlayer = null
        val oldListener = stagingListener
        stagingListener = null
        pendingStagingStream = null
        if (oldStaging != null) {
            runCatching {
                if (oldListener != null) oldStaging.removeListener(oldListener)
                oldStaging.stop()
                oldStaging.release()
            }
        }
        if (_uiState.value.pendingSwitchLabel != null) {
            _uiState.value = _uiState.value.copy(pendingSwitchLabel = null)
        }
    }

    /**
     * Switches to [targetStream] seamlessly without stopping active playback when the main player
     * is healthy (`STATE_READY`): pre-buffers [targetStream] in a background muted staging
     * [ExoPlayer], seeks cleanly to the live position, and atomically swaps the active player.
     * Falls back automatically to single-player switching if decoders reject concurrent init or if
     * the main player is not currently ready.
     */
    fun switchStreamSeamlessly(
        targetStream: StreamItem,
        fallbackStreams: List<StreamItem> = emptyList(),
        onSwitchCommitted: (StreamItem) -> Unit,
        onAllCandidatesFailed: (StreamItem, String) -> Unit = { _, _ -> }
    ) {
        cancelPendingSeamlessSwitch()
        val mainPlayer = exoPlayer
        val activeUrl = currentStream?.url
        val candidates = (listOf(targetStream) + fallbackStreams)
            .distinctBy { it.url }
            .filter { it.url != activeUrl && !RemoteSourceFailures.isHostUnreachable(it.url) }
            .take(3)

        if (candidates.isEmpty()) {
            onAllCandidatesFailed(targetStream, "No alternate reachable server")
            return
        }

        val perfMode = isPerformanceModeEnabled()
        val exoProfile = PerformanceModePolicy.exoPlayerProfile(perfMode)
        val canHotSwap = SeamlessSwitchPolicy.canUseDualPlayerHotSwap(
            isMainPlayerReady = mainPlayer?.playbackState == Player.STATE_READY,
            currentUrl = activeUrl,
            targetUrl = candidates.first().url,
            isBuffering = _uiState.value.isBuffering,
            isCurrentErrored = currentStreamErrored,
            allowDualPlayerHotSwap = exoProfile.allowDualPlayerHotSwap
        )

        val fromQuality = currentStream?.qualityBadge.orEmpty()
        noteProgressiveQualitySwitch(fromQuality, candidates.first())

        if (!canHotSwap) {
            onSwitchCommitted(candidates.first())
            return
        }

        _uiState.value = _uiState.value.copy(
            pendingSwitchLabel = "Preparing ${candidates.first().qualityBadge}..."
        )
        attemptStagingCandidate(candidates, 0, targetStream, onSwitchCommitted, onAllCandidatesFailed)
    }

    private fun attemptStagingCandidate(
        candidates: List<StreamItem>,
        index: Int,
        requestedTarget: StreamItem,
        onSwitchCommitted: (StreamItem) -> Unit,
        onAllCandidatesFailed: (StreamItem, String) -> Unit
    ) {
        if (index !in candidates.indices) {
            cancelPendingSeamlessSwitch()
            StreamingDiagnostics.recordPlayerEvent(
                sessionId = activeDiagnosticSessionId,
                provider = "${requestedTarget.providerId}/${requestedTarget.serverName}",
                streamUrl = requestedTarget.url,
                eventType = "QUALITY_SWITCH_FAILED",
                qualityLabel = requestedTarget.qualityBadge,
                detail = "All candidates failed during hot-swap staging; kept current stream"
            )
            onAllCandidatesFailed(requestedTarget, "unreachable")
            return
        }

        val candidate = candidates[index]
        val mainPlayer = exoPlayer ?: return
        pendingStagingStream = candidate

        val prefMgr = PlaybackServerPreferenceManager.getInstance(context)
        val exoProfile = PerformanceModePolicy.exoPlayerProfile(isPerformanceModeEnabled())
        val parallelEnabled = prefMgr.isParallelStreamingEnabled() && exoProfile.allowParallelRangeStreams
        ParallelDataSource.setEnabled(parallelEnabled)

        val globalPreferred = prefMgr.getPreferredAudioLanguage()
        val wantsHindi = candidate.audioInfo.contains("Hindi", true) || candidate.audioLanguages.contains("hi")
        val targetAudioLang = when {
            globalPreferred != "auto" -> globalPreferred
            wantsHindi -> "hi"
            else -> null
        }

        val candidatePlayer = try {
            buildExoPlayerInstance(
                muted = true,
                minBufferMs = 15_000.coerceAtMost(exoProfile.minBufferMs),
                maxBufferMs = exoProfile.maxBufferMs,
                bufferForPlaybackMs = exoProfile.bufferForPlaybackMs,
                bufferForPlaybackAfterRebufferMs = exoProfile.bufferForPlaybackAfterRebufferMs,
                backBufferMs = exoProfile.backBufferMs
            )
        } catch (e: Exception) {
            Log.w(TAG, "Staging ExoPlayer init failed (${e.message}); falling back to single-player switch")
            cancelPendingSeamlessSwitch()
            onSwitchCommitted(candidate)
            return
        }

        stagingPlayer = candidatePlayer
        candidatePlayer.trackSelectionParameters = candidatePlayer.trackSelectionParameters
            .buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
            .setMaxVideoBitrate(Int.MAX_VALUE)
            .apply {
                if (targetAudioLang != null) setPreferredAudioLanguage(targetAudioLang)
            }
            .build()
        candidatePlayer.setPlaybackSpeed(_uiState.value.playbackSpeed)

        val stagingPos = SeamlessSwitchPolicy.computeInitialStagingPositionMs(
            currentPosMs = currentPlaybackPositionMs(),
            durationMs = mainPlayer.duration
        )

        var handledTerminal = false
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                Log.d(
                    TAG,
                    "Staging [${candidate.serverName}] state=$playbackState pos=${candidatePlayer.currentPosition} buf=${candidatePlayer.bufferedPosition}"
                )
                if (handledTerminal || candidatePlayer !== stagingPlayer) return
                if (playbackState == Player.STATE_READY) {
                    stagingReadyCheckJob?.cancel()
                    stagingReadyCheckJob = scope.launch {
                        // Wait briefly until buffered frames cover the live playback position so swap has 0 rebuffer
                        val deadline = SystemClock.elapsedRealtime() + STAGING_BUFFER_SETTLE_TIMEOUT_MS
                        while (isActive && candidatePlayer === stagingPlayer && !handledTerminal) {
                            val livePos = currentPlaybackPositionMs()
                            val ready = SeamlessSwitchPolicy.isStagingBufferedReady(
                                playbackState = candidatePlayer.playbackState,
                                bufferedPosMs = candidatePlayer.bufferedPosition,
                                liveMainPosMs = livePos,
                                durationMs = candidatePlayer.duration
                            )
                            if (ready || SystemClock.elapsedRealtime() >= deadline) {
                                handledTerminal = true
                                commitSeamlessSwap(candidate, candidatePlayer, onSwitchCommitted)
                                break
                            }
                            delay(80)
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (handledTerminal || candidatePlayer !== stagingPlayer) return
                handledTerminal = true
                Log.w(TAG, "Staging candidate [${candidate.serverName}] failed: ${error.message}")
                if (RemoteSourceFailures.isConnectFailure(error)) {
                    RemoteSourceFailures.recordHostUnreachable(candidate.url)
                }
                val isDecoderFailure = SeamlessSwitchPolicy.shouldFallbackToSinglePlayer(error)
                releaseFailedStagingInstance(candidatePlayer, this)
                if (isDecoderFailure) {
                    Log.i(TAG, "Device rejected concurrent decoder; falling back to single-player switch")
                    cancelPendingSeamlessSwitch()
                    onSwitchCommitted(candidate)
                } else {
                    attemptStagingCandidate(candidates, index + 1, requestedTarget, onSwitchCommitted, onAllCandidatesFailed)
                }
            }
        }
        stagingListener = listener
        candidatePlayer.addListener(listener)

        stagingTimeoutJob?.cancel()
        stagingTimeoutJob = scope.launch {
            delay(STAGING_TIMEOUT_MS)
            if (!handledTerminal && candidatePlayer === stagingPlayer) {
                handledTerminal = true
                Log.w(TAG, "Staging candidate [${candidate.serverName}] timed out after ${STAGING_TIMEOUT_MS}ms")
                releaseFailedStagingInstance(candidatePlayer, listener)
                attemptStagingCandidate(candidates, index + 1, requestedTarget, onSwitchCommitted, onAllCandidatesFailed)
            }
        }

        val mediaSource = buildMediaSource(candidate)
        if (stagingPos > 0L) {
            candidatePlayer.setMediaSource(mediaSource, stagingPos)
        } else {
            candidatePlayer.setMediaSource(mediaSource)
        }
        candidatePlayer.playWhenReady = false
        candidatePlayer.prepare()
    }

    private fun releaseFailedStagingInstance(instance: ExoPlayer, listener: Player.Listener) {
        stagingTimeoutJob?.cancel()
        stagingTimeoutJob = null
        stagingReadyCheckJob?.cancel()
        stagingReadyCheckJob = null
        if (stagingPlayer === instance) {
            stagingPlayer = null
            stagingListener = null
        }
        runCatching {
            instance.removeListener(listener)
            instance.stop()
            instance.release()
        }
    }

    private fun commitSeamlessSwap(
        candidate: StreamItem,
        readyStagingPlayer: ExoPlayer,
        onSwitchCommitted: (StreamItem) -> Unit
    ) {
        stagingTimeoutJob?.cancel()
        stagingTimeoutJob = null
        stagingReadyCheckJob?.cancel()
        stagingReadyCheckJob = null
        val oldListener = stagingListener
        stagingListener = null
        stagingPlayer = null
        pendingStagingStream = null

        val oldPlayer = exoPlayer
        val livePosMs = currentPlaybackPositionMs()
        val wasPlaying = oldPlayer?.playWhenReady ?: true

        if (oldListener != null) {
            runCatching { readyStagingPlayer.removeListener(oldListener) }
        }
        // Detach and release oldPlayer BEFORE binding readyStagingPlayer to TextureView/PlayerView
        // so concurrent MediaCodec instances never collide on BufferQueueProducer (frozen video / audio-only).
        if (oldPlayer != null) {
            runCatching {
                onActivePlayerChanged?.invoke(null, oldPlayer)
                oldPlayer.removeAnalyticsListener(diagnosticAnalyticsListener)
                oldPlayer.removeListener(playerListener)
                oldPlayer.clearVideoSurface()
                oldPlayer.stop()
                oldPlayer.release()
            }
        }

        if (kotlin.math.abs(readyStagingPlayer.currentPosition - livePosMs) > 350L) {
            readyStagingPlayer.seekTo(livePosMs)
        }
        readyStagingPlayer.setPlaybackSpeed(_uiState.value.playbackSpeed)
        readyStagingPlayer.volume = 1f
        readyStagingPlayer.playWhenReady = false

        startupWatchdogJob?.cancel()
        startupWatchdogJob = null
        midPlaybackStallJob?.cancel()
        midPlaybackStallJob = null
        recoveryJob?.cancel()
        recoveryJob = null

        exoPlayer = readyStagingPlayer
        currentStream = candidate
        lastKnownPositionMs = livePosMs
        pendingSeekTargetMs = -1L
        pendingSeekDeadlineElapsedMs = 0L
        hasAttemptedFailover = false
        hasPlaybackStartedForCurrentStream = true
        currentStreamErrored = false
        isExternalRefreshActive = false
        midPlaybackRecoveryAttempts = 0
        lastMidPlaybackRecoveryAtMs = 0L
        selectedVideoQualityIndex = -1
        selectedAudioIndex = -1
        bufferingStartedElapsedMs = -1L

        val parallelEnabled = PlaybackServerPreferenceManager.getInstance(context).isParallelStreamingEnabled()
        val fmt = readyStagingPlayer.videoFormat
        val res = if (fmt != null && fmt.width > 0 && fmt.height > 0) "${fmt.width}x${fmt.height}" else null
        val switchElapsedMs = if (pendingQualitySwitchStartedMs > 0L) {
            (SystemClock.elapsedRealtime() - pendingQualitySwitchStartedMs).coerceAtLeast(0L)
        } else {
            0L
        }
        pendingQualitySwitchStartedMs = 0L
        pendingQualitySwitchLabel = null

        activeDiagnosticSessionId = StreamingDiagnostics.startSession(
            providerId = candidate.providerId,
            providerName = candidate.providerName,
            serverName = candidate.serverName,
            streamUrl = candidate.url,
            mediaType = candidate.mediaType.name,
            titleLabel = "${candidate.title} (${candidate.qualityBadge})",
            parallelStreamingEnabled = parallelEnabled
        )
        StreamingDiagnostics.recordPlayerEvent(
            sessionId = activeDiagnosticSessionId,
            provider = "${candidate.providerId}/${candidate.serverName}",
            streamUrl = candidate.url,
            eventType = "QUALITY_SWITCH_SUCCESS",
            resolution = res,
            codecs = fmt?.codecs,
            qualityLabel = "${candidate.qualityBadge} (${candidate.serverName})",
            bufferLevelSec = currentBufferLevelSec(),
            positionSec = livePosMs / 1000.0,
            detail = "Hot-swapped seamlessly in ${switchElapsedMs}ms"
        )

        readyStagingPlayer.addListener(playerListener)
        readyStagingPlayer.addAnalyticsListener(diagnosticAnalyticsListener)
        _activePlayerState.value = readyStagingPlayer
        onActivePlayerChanged?.invoke(readyStagingPlayer, null)
        readyStagingPlayer.playWhenReady = wasPlaying

        if (candidate.subtitles.isNotEmpty()) {
            availableExternalSubtitles = (candidate.subtitles + availableExternalSubtitles).distinctBy { it.url }
        }
        extractTracks(readyStagingPlayer.currentTracks)
        _uiState.value = _uiState.value.copy(
            pendingSwitchLabel = null,
            errorMessage = null,
            errorInfo = null,
            isBuffering = readyStagingPlayer.playbackState == Player.STATE_BUFFERING,
            isPlaying = readyStagingPlayer.isPlaying || wasPlaying
        )

        onSwitchCommitted(candidate)
        Log.i(TAG, "Seamless hot-swap complete [${candidate.qualityBadge} / ${candidate.serverName}] in ${switchElapsedMs}ms at ${livePosMs}ms")
    }

    fun noteProgressiveQualitySwitch(fromQuality: String, toStream: StreamItem) {
        pendingQualitySwitchLabel = "${toStream.qualityBadge} (${toStream.serverName})"
        pendingQualitySwitchStartedMs = SystemClock.elapsedRealtime()
        StreamingDiagnostics.recordPlayerEvent(
            sessionId = activeDiagnosticSessionId,
            provider = "${toStream.providerId}/${toStream.serverName}",
            streamUrl = toStream.url,
            eventType = "QUALITY_SWITCH_START",
            qualityLabel = "${fromQuality} -> ${toStream.qualityBadge}",
            bufferLevelSec = currentBufferLevelSec(),
            positionSec = currentPlaybackPositionMs() / 1000.0,
            detail = "Progressive stream switch to ${toStream.serverName}"
        )
    }

    private fun isSameVideoFormat(
        format: androidx.media3.common.Format?,
        activeFormat: androidx.media3.common.Format?
    ): Boolean {
        if (format == null || activeFormat == null) return false
        if (format.width > 0 && format.height > 0 && activeFormat.width > 0 && activeFormat.height > 0) {
            if (format.width == activeFormat.width && format.height == activeFormat.height) {
                if (format.bitrate > 0 && activeFormat.bitrate > 0) {
                    return format.bitrate == activeFormat.bitrate
                }
                return true
            }
        }
        if (!format.id.isNullOrBlank() && format.id == activeFormat.id) return true
        return format.height > 0 && format.height == activeFormat.height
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
            onSubtitleTracksCleared?.invoke()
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
            onEmbeddedTrackSelected?.invoke()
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
            // External track: download cleanly with stream headers and render via DualSubtitleOverlay
            // without reloading MediaSource (avoids Media3 1004 MergingMediaSource crashes & rebuffering).
            val sub = target.externalSubtitle
            selectedSubtitleIndex = index
            activeExternalSubtitle = sub
            onSubtitleTracksCleared?.invoke()
            playerInstance.trackSelectionParameters = playerInstance.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build()
            extractTracks(playerInstance.currentTracks)

            val requestHeaders = currentStream?.headers.orEmpty()
            scope.launch {
                Log.i(TAG, "Preparing external subtitle for overlay playback: ${sub.label} (${sub.url})")
                val localFile = SubtitleRepository.downloadSubtitleFile(context, sub, requestHeaders)
                if (activeExternalSubtitle?.url != sub.url) return@launch
                if (localFile != null && localFile.exists() && localFile.length() > 0) {
                    val cues = com.oam.zenithmovies.streaming.subtitles.SubtitleParser.parse(localFile)
                    val parsedTrack = com.oam.zenithmovies.streaming.subtitles.ParsedSubtitleTrack(
                        id = sub.url,
                        label = sub.label ?: "Selected Subtitle",
                        language = sub.language ?: "en",
                        cues = cues
                    )
                    if (activeExternalSubtitle?.url == sub.url) {
                        onParsedSubtitleLoaded?.invoke(parsedTrack)
                        extractTracks(playerInstance.currentTracks)
                        Log.i(TAG, "Loaded ${cues.size} cues cleanly from local subtitle: ${localFile.name} for ${sub.label}")
                    }
                } else {
                    Log.w(TAG, "Failed to download subtitle file for ${sub.label}")
                }
            }
        }
    }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (isExternalRefreshActive) {
            _uiState.value = _uiState.value.copy(errorMessage = null, errorInfo = null, isBuffering = true)
            return
        }
        if (player.playbackState == Player.STATE_IDLE ||
            _uiState.value.errorMessage != null ||
            (currentStreamErrored && !player.isPlaying)
        ) {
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

    fun setMuted(muted: Boolean) {
        exoPlayer?.volume = if (muted) 0f else 1f
        _uiState.value = _uiState.value.copy(isMuted = muted)
    }

    fun toggleMute() {
        setMuted(!_uiState.value.isMuted)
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
        cancelPendingSeamlessSwitch()
        recordBufferingEndIfActive()
        StreamingDiagnostics.endActiveSession()
        startupWatchdogJob?.cancel()
        startupWatchdogJob = null
        midPlaybackStallJob?.cancel()
        midPlaybackStallJob = null
        recoveryJob?.cancel()
        recoveryJob = null
        exoPlayer?.removeAnalyticsListener(diagnosticAnalyticsListener)
        exoPlayer?.removeListener(playerListener)
        exoPlayer?.release()
        exoPlayer = null
        _activePlayerState.value = null
    }

    companion object {
        private const val TAG = "NativePlayerEngine"
        private const val RECOVERY_WINDOW_RESET_MS = 60_000L
        private const val MID_PLAYBACK_STALL_TIMEOUT_MS = 12_000L
        private const val STAGING_TIMEOUT_MS = 20_000L
        private const val STAGING_BUFFER_SETTLE_TIMEOUT_MS = 1_600L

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

        /**
         * Resolves the selected subtitle index for player UI state. External subtitles disable
         * ExoPlayer's built-in text renderer (`isTextDisabled = true`) so DualSubtitleOverlay can
         * render them without collision, so `hasActiveExternalSubtitle` must take precedence.
         */
        internal fun resolveActiveSubtitleIndex(
            subtitleList: List<SubtitleTrackInfo>,
            isTextDisabled: Boolean,
            hasActiveExternalSubtitle: Boolean
        ): Int {
            if (!hasActiveExternalSubtitle && isTextDisabled) return -1
            return subtitleList.indexOfFirst { it.isSelected }.let { if (it >= 0) it else -1 }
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
        isAccessDenied: Boolean = false,
        serverName: String? = null,
        streamUrl: String? = null
    ): Boolean {
        if (isContainerParsingError ||
            providerId.equals("local", ignoreCase = true) ||
            isStaticWorkerQuotaStream(serverName, streamUrl)
        ) {
            return false
        }
        return (hasPlaybackStarted && isRecoverableIoError) || isAccessDenied
    }

    /**
     * Identifies static Cloudflare Worker Google Drive proxy links (`*.workers.dev` / `CF Worker`).
     * Re-scraping providers returns the exact same static URL, so HTTP 403 (`downloadQuotaExceeded`)
     * must fail over to another server immediately instead of triggering a useless link refresh.
     */
    fun isStaticWorkerQuotaStream(serverName: String?, streamUrl: String?): Boolean {
        val host = streamUrl?.let { extractHostOrNull(it) }.orEmpty()
        if (host == "workers.dev" || host.endsWith(".workers.dev")) {
            return true
        }
        val url = streamUrl.orEmpty()
        return serverName.equals("CF Worker", ignoreCase = true) &&
            !url.contains("r2.cloudflarestorage.com", ignoreCase = true) &&
            !url.contains(".r2.dev", ignoreCase = true)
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

    fun selectAlternateUrlForFailedRefresh(
        failedUrl: String,
        candidateUrls: List<Pair<String, String>>,
        failedUrls: Set<String>,
        urlQualities: Map<String, String> = emptyMap(),
        preferredQualityBadge: String? = null
    ): String? {
        return selectNextFailoverCandidateUrl(
            availableUrls = candidateUrls,
            failedUrls = failedUrls + failedUrl,
            urlQualities = urlQualities,
            preferredQualityBadge = preferredQualityBadge
        )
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
                    !isStaticWorkerQuotaStream(server, url) &&
                    isDiffHost(url)
            } ?: sameQuality.firstOrNull { (url, server) ->
                isPlayableNonGDrive(server) &&
                    !isStaticWorkerQuotaStream(server, url) &&
                    isDiffHost(url)
            } ?: sameQuality.firstOrNull { (url, server) ->
                isPlayableNonGDrive(server) && isDiffHost(url)
            } ?: sameQuality.firstOrNull { (_, server) ->
                isPlayableNonGDrive(server)
            }
            if (sameQualityHealthy != null) return sameQualityHealthy.first
        }

        val differentHostPlayable = nonFailed.firstOrNull { (url, server) ->
            isPlayableNonGDrive(server) &&
                !isStaticWorkerQuotaStream(server, url) &&
                isDiffHost(url)
        } ?: nonFailed.firstOrNull { (url, server) ->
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

/**
 * Pure policy governing dual-player seamless hot-swap transitions.
 */
@OptIn(UnstableApi::class)
object SeamlessSwitchPolicy {
    private const val READY_AHEAD_BUFFER_MS = 600L

    fun canUseDualPlayerHotSwap(
        isMainPlayerReady: Boolean,
        currentUrl: String?,
        targetUrl: String,
        isBuffering: Boolean,
        isCurrentErrored: Boolean,
        allowDualPlayerHotSwap: Boolean = true
    ): Boolean {
        return allowDualPlayerHotSwap &&
            isMainPlayerReady &&
            !isBuffering &&
            !isCurrentErrored &&
            !currentUrl.isNullOrBlank() &&
            currentUrl != targetUrl &&
            !RemoteSourceFailures.isHostUnreachable(targetUrl)
    }

    fun computeInitialStagingPositionMs(currentPosMs: Long, durationMs: Long): Long {
        val clamped = currentPosMs.coerceAtLeast(0L)
        if (durationMs > 2_000L && clamped >= durationMs - 2_000L) {
            return (durationMs - 2_000L).coerceAtLeast(0L)
        }
        return clamped
    }

    fun isStagingBufferedReady(
        playbackState: Int,
        bufferedPosMs: Long,
        liveMainPosMs: Long,
        durationMs: Long
    ): Boolean {
        if (playbackState != Player.STATE_READY) return false
        if (durationMs > 0L && bufferedPosMs >= durationMs - 500L) return true
        return (bufferedPosMs - liveMainPosMs) >= READY_AHEAD_BUFFER_MS
    }

    fun shouldFallbackToSinglePlayer(error: PlaybackException?): Boolean {
        if (error == null) return false
        if (error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
        ) {
            return true
        }
        return generateSequence<Throwable>(error) { it.cause }.any { cause ->
            cause is MediaCodecRenderer.DecoderInitializationException ||
                cause.javaClass.name.contains("MediaCodecDecoderException") ||
                cause.javaClass.name.contains("DecoderInitializationException")
        }
    }
}

/**
 * Classifies Media3 playback exceptions and exhausted failover errors into structured user-facing titles,
 * error codes, and shareable diagnostics summaries (modeled after Vega's `formatPlaybackErrorDetails`).
 */
@OptIn(UnstableApi::class)
object PlaybackErrorClassifier {

    fun classify(
        error: PlaybackException?,
        fallbackMessage: String,
        stream: StreamItem?,
        httpStatus: Int? = null,
        isExhausted: Boolean = false
    ): NativePlayerEngine.PlaybackErrorInfo {
        val code = error?.errorCode
        val resolvedHttp = httpStatus ?: StreamErrorRecoveryPolicy.extractHttpStatusCode(error)
        val isParsing = error != null && StreamErrorRecoveryPolicy.isContainerParsingError(error)
        val isStaticWorkerQuota = StreamErrorRecoveryPolicy.isStaticWorkerQuotaStream(stream?.serverName, stream?.url)
        val isAccessDenied = resolvedHttp == 401 || resolvedHttp == 403 || resolvedHttp == 429 ||
            fallbackMessage.contains("403", ignoreCase = true) ||
            fallbackMessage.contains("quota", ignoreCase = true)
        val isNetwork = isAccessDenied ||
            (code != null && code in 2000..2999) ||
            fallbackMessage.contains("timed out", ignoreCase = true) ||
            fallbackMessage.contains("network", ignoreCase = true)

        val title = when {
            isParsing -> "Unsupported Stream Format"
            code == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                code == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                code == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                code == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> "Video Decoding Failed"
            code == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
                code == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> "Audio Playback Failed"
            isStaticWorkerQuota && resolvedHttp == 403 -> "Server Quota Exhausted"
            resolvedHttp == 401 || resolvedHttp == 403 -> "Link Expired or Blocked"
            resolvedHttp == 429 -> "Rate Limited by Server"
            isExhausted -> "All Servers Unavailable"
            isNetwork -> "Network Connection Error"
            else -> "Playback Error"
        }

        val codeParts = ArrayList<String>(2)
        if (error != null) {
            codeParts.add("Media3 ${error.errorCode}")
        }
        if (resolvedHttp != null) {
            codeParts.add("HTTP $resolvedHttp")
        }
        val codeLabel = codeParts.joinToString(" · ").ifBlank { null }

        val reportLines = ArrayList<String>(5)
        if (stream != null) {
            reportLines.add("Provider: ${stream.providerName} (${stream.providerId})")
            reportLines.add("Server: ${stream.serverName} (${stream.qualityBadge})")
        }
        reportLines.add("Title: $title")
        if (codeLabel != null) {
            reportLines.add("Code: $codeLabel")
        }
        reportLines.add("Details: ${fallbackMessage.ifBlank { error?.localizedMessage ?: "Unknown playback failure" }}")

        return NativePlayerEngine.PlaybackErrorInfo(
            title = title,
            summary = fallbackMessage.ifBlank { "Unable to play this video stream." },
            codeLabel = codeLabel,
            isNetworkError = isNetwork,
            copyReportText = reportLines.joinToString("\n")
        )
    }
}
