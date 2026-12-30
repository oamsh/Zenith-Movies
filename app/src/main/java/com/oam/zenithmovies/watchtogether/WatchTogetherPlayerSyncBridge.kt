package com.oam.zenithmovies.watchtogether

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.Player
import com.oam.zenithmovies.streaming.player.NativePlayerEngine
import com.oam.zenithmovies.ui.common.ZenithToastManager
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates live two-way sync between a mounted [NativePlayerEngine] and [WatchTogetherManager].
 * Used by both [com.oam.zenithmovies.ui.screens.player.InlinePortraitPlayer] and
 * [com.oam.zenithmovies.ui.screens.player.PlayerActivity] so portrait <-> landscape switches,
 * mid-session title changes, and mutual room endings stay synchronized.
 */
@Composable
fun RememberWatchTogetherPlayerSync(
    playerEngine: NativePlayerEngine,
    currentMedia: WatchTogetherMediaPayload,
    hasPlaybackStarted: Boolean,
    isPlaying: Boolean,
    currentPositionMs: Long,
    playbackSpeed: Float,
    initialSpecPositionMs: Long = 0L,
    onRemoteEpisodeSwitch: ((season: Int, episode: Int, episodeTitle: String?) -> Unit)? = null,
    onRemoteTitleSwitch: ((media: WatchTogetherMediaPayload, startPositionMs: Long) -> Unit)? = null,
    onRoomEnded: (() -> Unit)? = null
): WatchTogetherManager {
    val context = LocalContext.current
    val wtManager = remember(context) { WatchTogetherManager.getInstance(context) }
    val roomState by wtManager.uiState.collectAsState()
    val activePlayer by playerEngine.activePlayerState.collectAsState()

    val latestMedia by rememberUpdatedState(currentMedia)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestPositionMs by rememberUpdatedState(currentPositionMs)
    val latestSpeed by rememberUpdatedState(playbackSpeed)
    val latestHasStarted by rememberUpdatedState(hasPlaybackStarted)
    val latestRemoteEpisodeSwitch by rememberUpdatedState(onRemoteEpisodeSwitch)
    val latestRemoteTitleSwitch by rememberUpdatedState(onRemoteTitleSwitch)
    val latestRoomEnded by rememberUpdatedState(onRoomEnded)

    // Thread-safe desired-play state updated on Main thread so background IO heartbeats
    // never touch ExoPlayer methods directly (which throws IllegalStateException off Main).
    val threadSafePlayWhenReady = remember { AtomicBoolean(isPlaying || roomState.isRoomPlaying) }
    LaunchedEffect(isPlaying, roomState.isActive) {
        if (isPlaying) {
            threadSafePlayWhenReady.set(true)
        }
    }

    DisposableEffect(activePlayer) {
        val player = activePlayer
        if (player != null) {
            threadSafePlayWhenReady.set(player.playWhenReady)
        }
        val listener = if (player != null) {
            object : Player.Listener {
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    threadSafePlayWhenReady.set(playWhenReady)
                }

                override fun onIsPlayingChanged(nowPlaying: Boolean) {
                    if (nowPlaying) threadSafePlayWhenReady.set(true)
                }
            }.also { player.addListener(it) }
        } else {
            null
        }
        onDispose {
            if (player != null && listener != null) {
                player.removeListener(listener)
            }
        }
    }

    var pendingCommand by remember { mutableStateOf<WatchTogetherSyncCommand?>(null) }
    var lastCorrectionElapsedMs by remember { mutableLongStateOf(0L) }
    var observedLastPlaying by remember { mutableStateOf(isPlaying) }

    // Seed any pending arrival state if this player just opened after a remote TITLE_CHANGE
    LaunchedEffect(wtManager, currentMedia.tmdbId, currentMedia.lockedProviderId, currentMedia.providerPostLink) {
        val arrival = wtManager.consumePendingArrivalSync() ?: return@LaunchedEffect
        if (arrival.media == null || arrival.media.sameTitleAs(currentMedia)) {
            pendingCommand = arrival
            val elapsed = (SystemClock.elapsedRealtime() - arrival.receivedAtElapsedMs).coerceAtLeast(0L)
            val estimated = WatchTogetherRoomCodec.predictTargetPositionMs(
                basePositionMs = arrival.positionMs,
                isPlaying = arrival.isPlaying,
                playbackSpeed = arrival.playbackSpeed,
                elapsedSinceReceivedMs = elapsed
            )
            if (estimated > 2_000L) {
                playerEngine.initialResumePositionMs = estimated
            }
        }
    }

    // Track bridge active status & thread-safe snapshot reader
    val bridgeToken = remember { java.util.UUID.randomUUID().toString() }
    DisposableEffect(wtManager, playerEngine) {
        wtManager.registerPlayerBridge(bridgeToken)
        wtManager.registerPlayerSnapshotProvider {
            val ui = playerEngine.uiState.value
            val hasPlayer = playerEngine.activePlayerState.value != null
            val desiredPlaying = if (hasPlayer) {
                threadSafePlayWhenReady.get()
            } else {
                ui.isPlaying || wtManager.uiState.value.isRoomPlaying
            }
            val posMs = if (playerEngine.hasStartedPlayback || ui.currentPositionMs > 0L) {
                ui.currentPositionMs.coerceAtLeast(0L)
            } else {
                wtManager.uiState.value.lastSyncedPositionMs.coerceAtLeast(0L)
            }
            Triple(posMs, desiredPlaying, ui.playbackSpeed)
        }
        onDispose {
            wtManager.registerPlayerSnapshotProvider(null)
            wtManager.unregisterPlayerBridge(bridgeToken)
        }
    }

    // Automatically push new movie/show/episode to connected friend when user navigates and plays another title
    LaunchedEffect(
        roomState.isActive,
        roomState.canLocalControl,
        currentMedia.tmdbId,
        currentMedia.isTv,
        currentMedia.season,
        currentMedia.episode,
        currentMedia.lockedProviderId,
        currentMedia.providerPostLink,
        currentMedia.vegaStreamLink
    ) {
        if (roomState.isActive && roomState.canLocalControl) {
            wtManager.notifyActiveMediaStarted(
                media = currentMedia,
                initialPositionMs = initialSpecPositionMs,
                isPlaying = true,
                playbackSpeed = playbackSpeed
            )
        }
    }

    // Notify and pause playback if the other phone ends the Watch Together connection
    LaunchedEffect(wtManager) {
        wtManager.roomEndedEvents.collect { notice ->
            ZenithToastManager.show(context, notice, isLong = true)
            latestRoomEnded?.invoke()
        }
    }

    fun applySyncCommand(cmd: WatchTogetherSyncCommand, isSnapshotHeartbeat: Boolean) {
        if (cmd.type == WatchTogetherCommandType.ROOM_ENDED) {
            return
        }

        val targetMedia = cmd.media
        if (cmd.type == WatchTogetherCommandType.TITLE_CHANGE &&
            targetMedia != null &&
            !targetMedia.sameTitleAs(latestMedia)
        ) {
            val elapsed = (SystemClock.elapsedRealtime() - cmd.receivedAtElapsedMs).coerceAtLeast(0L)
            val predictedPos = WatchTogetherRoomCodec.predictTargetPositionMs(
                basePositionMs = cmd.positionMs,
                isPlaying = cmd.isPlaying,
                playbackSpeed = cmd.playbackSpeed,
                elapsedSinceReceivedMs = elapsed
            )
            wtManager.markApplyingRemoteAction(2_500L)
            wtManager.seedPendingArrivalSync(cmd.copy(type = WatchTogetherCommandType.SNAPSHOT))
            ZenithToastManager.show(context, "${cmd.actorName} switched to ${targetMedia.cleanTitle}")
            val switcher = latestRemoteTitleSwitch
            if (switcher != null) {
                switcher.invoke(targetMedia, predictedPos)
            } else {
                wtManager.requestLaunchForGuest(targetMedia)
            }
            return
        }

        // Handle TV episode changes initiated by Host or Co-watcher
        if (cmd.type == WatchTogetherCommandType.EPISODE_CHANGE &&
            targetMedia != null &&
            targetMedia.isTv &&
            !targetMedia.sameEpisodeAs(latestMedia)
        ) {
            wtManager.markApplyingRemoteAction(2_000L)
            pendingCommand = cmd.copy(type = WatchTogetherCommandType.SNAPSHOT)
            latestRemoteEpisodeSwitch?.invoke(targetMedia.season, targetMedia.episode, targetMedia.episodeTitle)
            return
        }

        // If player hasn't buffered initial frame yet, queue and jump cleanly once ready
        if (!latestHasStarted) {
            pendingCommand = cmd
            val elapsed = (SystemClock.elapsedRealtime() - cmd.receivedAtElapsedMs).coerceAtLeast(0L)
            val estimated = WatchTogetherRoomCodec.predictTargetPositionMs(
                basePositionMs = cmd.positionMs,
                isPlaying = cmd.isPlaying,
                playbackSpeed = cmd.playbackSpeed,
                elapsedSinceReceivedMs = elapsed
            )
            if (estimated > 3_000L) {
                playerEngine.initialResumePositionMs = estimated
            }
            return
        }

        val player = playerEngine.player ?: run {
            pendingCommand = cmd
            return
        }

        val elapsedSinceReceipt = (SystemClock.elapsedRealtime() - cmd.receivedAtElapsedMs).coerceAtLeast(0L)
        val targetPos = WatchTogetherRoomCodec.predictTargetPositionMs(
            basePositionMs = cmd.positionMs,
            isPlaying = cmd.isPlaying,
            playbackSpeed = cmd.playbackSpeed,
            elapsedSinceReceivedMs = elapsedSinceReceipt
        )
        val localPos = playerEngine.currentPlaybackPositionMs().coerceAtLeast(latestPositionMs)

        val nowElapsed = SystemClock.elapsedRealtime()
        val forceSeek = cmd.type == WatchTogetherCommandType.SEEK ||
            cmd.type == WatchTogetherCommandType.PAUSE ||
            cmd.type == WatchTogetherCommandType.PLAY
        val driftExceeds = WatchTogetherRoomCodec.shouldCorrectDrift(
            localPositionMs = localPos,
            targetPositionMs = targetPos,
            isPlaying = cmd.isPlaying,
            playingToleranceMs = if (isSnapshotHeartbeat) 1_900L else 1_200L,
            pausedToleranceMs = 500L
        )
        val cooldownReady = !isSnapshotHeartbeat || (nowElapsed - lastCorrectionElapsedMs) > 6_000L

        if ((forceSeek || cooldownReady) && driftExceeds) {
            wtManager.markApplyingRemoteAction(1_200L)
            playerEngine.seekTo(targetPos)
            lastCorrectionElapsedMs = nowElapsed
        }

        if (kotlin.math.abs(latestSpeed - cmd.playbackSpeed) > 0.02f) {
            wtManager.markApplyingRemoteAction(1_000L)
            playerEngine.setPlaybackSpeed(cmd.playbackSpeed)
        }

        val shouldPlay = cmd.isPlaying
        val currentlyPlaying = player.playWhenReady || latestIsPlaying
        if (shouldPlay != currentlyPlaying) {
            wtManager.markApplyingRemoteAction(1_200L)
            threadSafePlayWhenReady.set(shouldPlay)
            if (shouldPlay) {
                player.playWhenReady = true
                player.play()
            } else {
                player.pause()
            }
        }
    }

    // Listen to incoming room sync commands
    LaunchedEffect(wtManager, roomState.isActive) {
        if (!roomState.isActive) return@LaunchedEffect
        wtManager.syncCommands.collect { cmd ->
            if (!wtManager.uiState.value.isActive && cmd.type != WatchTogetherCommandType.ROOM_ENDED) {
                return@collect
            }
            val isHeartbeat = cmd.type == WatchTogetherCommandType.SNAPSHOT
            if (wtManager.uiState.value.role == WatchTogetherRole.HOST && isHeartbeat) {
                return@collect
            }
            applySyncCommand(cmd, isSnapshotHeartbeat = isHeartbeat)
        }
    }

    // Flush queued command as soon as the player finishes loading initial stream
    LaunchedEffect(hasPlaybackStarted, roomState.isActive) {
        val pending = pendingCommand
        if (hasPlaybackStarted && pending != null && roomState.isActive) {
            pendingCommand = null
            applySyncCommand(pending, isSnapshotHeartbeat = false)
        }
    }

    // Catch external play/pause toggles (e.g., PiP / Bluetooth headset buttons) once playback is active
    LaunchedEffect(isPlaying) {
        val prev = observedLastPlaying
        observedLastPlaying = isPlaying
        if (roomState.isActive &&
            hasPlaybackStarted &&
            prev != isPlaying &&
            !wtManager.isSuppressingOutgoingActions() &&
            !wtManager.wasPlayStateRecentlyEmitted(isPlaying)
        ) {
            val pos = playerEngine.currentPlaybackPositionMs().coerceAtLeast(currentPositionMs)
            if (isPlaying) {
                wtManager.notifyLocalPlay(pos, playbackSpeed)
            } else {
                wtManager.notifyLocalPause(pos, playbackSpeed)
            }
        }
    }

    return wtManager
}
