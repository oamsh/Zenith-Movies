package com.oam.zenithmovies.watchtogether

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/**
 * Application-wide Watch Together coordinator managing room creation/joining,
 * multi-relay failover, peer roster, chat/reactions, and playback sync commands.
 *
 * Scoped at application level so active Watch Together sessions survive Portrait <-> Landscape
 * transitions and Detail <-> Player navigation without dropping the room.
 */
class WatchTogetherManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val localPeerId: String = prefs.getString(KEY_PEER_ID, null)?.takeIf { it.isNotBlank() }
        ?: UUID.randomUUID().toString().replace("-", "").take(12).also {
            prefs.edit().putString(KEY_PEER_ID, it).apply()
        }

    private fun defaultDeviceName(): String {
        val model = Build.MODEL?.trim().orEmpty()
        return when {
            model.isBlank() -> "Zenith User"
            model.length <= 16 -> model
            else -> model.take(16).trim()
        }
    }

    private val _uiState = MutableStateFlow(
        WatchTogetherRoomUiState(
            localPeerId = localPeerId,
            localDisplayName = prefs.getString(KEY_DISPLAY_NAME, null)?.takeIf { it.isNotBlank() }
                ?: defaultDeviceName()
        )
    )
    val uiState: StateFlow<WatchTogetherRoomUiState> = _uiState.asStateFlow()

    private val _syncCommands = MutableSharedFlow<WatchTogetherSyncCommand>(
        replay = 1,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val syncCommands: SharedFlow<WatchTogetherSyncCommand> = _syncCommands.asSharedFlow()

    private val _guestLaunchRequests = MutableSharedFlow<WatchTogetherMediaPayload>(
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val guestLaunchRequests: SharedFlow<WatchTogetherMediaPayload> = _guestLaunchRequests.asSharedFlow()

    private val _roomEndedEvents = MutableSharedFlow<String>(
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val roomEndedEvents: SharedFlow<String> = _roomEndedEvents.asSharedFlow()

    private val activeBridgeTokens = mutableSetOf<String>()

    @Volatile
    private var pendingArrivalSync: WatchTogetherSyncCommand? = null

    @Volatile
    private var activeTransport: WatchTogetherTransport? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private var roomDiscoverySignal: CompletableDeferred<WatchTogetherMediaPayload?>? = null
    private var bannerClearJob: Job? = null
    private var reconnectAttempt = 0
    private var isLeavingIntentionally = false

    @Volatile
    private var livePlayerSnapshotProvider: (() -> Triple<Long, Boolean, Float>)? = null

    @Volatile
    private var suppressOutgoingUntilElapsedMs: Long = 0L

    @Volatile
    private var lastLocalEmittedPlaying: Boolean? = null

    @Volatile
    private var lastLocalEmittedPlayingAtElapsedMs: Long = 0L

    private val seqCounter = AtomicLong(0L)
    private var highestRemoteSeq: Long = 0L
    private val seenActionIds = ArrayDeque<String>(64)
    private val seenLock = Any()

    fun setLocalDisplayName(name: String) {
        val clean = name.trim().take(24).ifBlank { defaultDeviceName() }
        prefs.edit().putString(KEY_DISPLAY_NAME, clean).apply()
        _uiState.value = _uiState.value.copy(localDisplayName = clean)
    }

    fun registerPlayerSnapshotProvider(provider: (() -> Triple<Long, Boolean, Float>)?) {
        livePlayerSnapshotProvider = provider
    }

    fun registerPlayerBridge(token: String) {
        synchronized(activeBridgeTokens) {
            activeBridgeTokens.add(token)
        }
    }

    fun unregisterPlayerBridge(token: String) {
        synchronized(activeBridgeTokens) {
            activeBridgeTokens.remove(token)
        }
    }

    fun isBridgeCurrentlyMounted(): Boolean = synchronized(activeBridgeTokens) {
        activeBridgeTokens.isNotEmpty()
    }

    fun consumePendingArrivalSync(): WatchTogetherSyncCommand? {
        val pending = pendingArrivalSync ?: return null
        pendingArrivalSync = null
        return pending
    }

    fun seedPendingArrivalSync(command: WatchTogetherSyncCommand) {
        pendingArrivalSync = command
    }

    fun markApplyingRemoteAction(durationMs: Long = 1_100L) {
        suppressOutgoingUntilElapsedMs = SystemClock.elapsedRealtime() + durationMs
    }

    fun isSuppressingOutgoingActions(): Boolean =
        SystemClock.elapsedRealtime() < suppressOutgoingUntilElapsedMs

    fun wasPlayStateRecentlyEmitted(isPlaying: Boolean): Boolean {
        val prev = lastLocalEmittedPlaying ?: return false
        return prev == isPlaying && (SystemClock.elapsedRealtime() - lastLocalEmittedPlayingAtElapsedMs) < 1_800L
    }

    fun markChatRead() {
        if (_uiState.value.unreadChatCount > 0) {
            _uiState.value = _uiState.value.copy(unreadChatCount = 0)
        }
    }

    /**
     * Updates room media when the active title or TV episode changes while already connected.
     * Automatically pushes a `title_change` or `episode` event to connected friends.
     */
    fun notifyActiveMediaStarted(
        media: WatchTogetherMediaPayload,
        initialPositionMs: Long = 0L,
        isPlaying: Boolean = true,
        playbackSpeed: Float = _uiState.value.playbackSpeed
    ) {
        val cur = _uiState.value
        if (!cur.isActive || isSuppressingOutgoingActions()) return
        if (!cur.canLocalControl) return

        val prev = cur.media
        val changedTitle = !media.sameTitleAs(prev)
        val changedEpisode = !changedTitle && !media.sameEpisodeAs(prev)
        _uiState.value = cur.copy(media = media)

        if (changedTitle) {
            val safePos = initialPositionMs.coerceAtLeast(0L)
            lastLocalEmittedPlaying = isPlaying
            lastLocalEmittedPlayingAtElapsedMs = SystemClock.elapsedRealtime()
            publishPlaybackEvent(
                kind = "title_change",
                posMs = safePos,
                isPlaying = isPlaying,
                speed = playbackSpeed,
                mediaOverride = media,
                retainState = true
            )
            showSyncBanner("Switched room to ${media.cleanTitle}")
        } else if (changedEpisode) {
            val snap = livePlayerSnapshotProvider?.invoke()
                ?: Triple(initialPositionMs.coerceAtLeast(0L), isPlaying, playbackSpeed)
            publishPlaybackEvent(
                kind = "episode",
                posMs = snap.first,
                isPlaying = snap.second,
                speed = snap.third,
                mediaOverride = media,
                retainState = true
            )
        }
    }

    suspend fun createRoom(
        media: WatchTogetherMediaPayload,
        initialPositionMs: Long = 0L,
        isPlaying: Boolean = false,
        playbackSpeed: Float = 1.0f,
        hostOnlyControl: Boolean = false,
        firewallMode: Boolean = false
    ): Result<WatchTogetherRoomUiState> {
        leaveRoomInternal(sendEndSignal = false)
        isLeavingIntentionally = false
        seqCounter.set(1L)
        highestRemoteSeq = 0L
        clearSeenActions()

        val candidateRelays = if (firewallMode) {
            listOf(WatchTogetherRelay.NTFY)
        } else {
            listOf(WatchTogetherRelay.EMQX, WatchTogetherRelay.HIVEMQ, WatchTogetherRelay.NTFY)
        }

        val myName = _uiState.value.localDisplayName
        val nowElapsed = SystemClock.elapsedRealtime()

        for (relay in candidateRelays) {
            val generated = WatchTogetherRoomCodec.generateRoomCode(relay)
            _uiState.value = _uiState.value.copy(
                isActive = true,
                roomCode = generated.normalizedCode,
                displayCode = generated.displayCode,
                role = WatchTogetherRole.HOST,
                relay = relay,
                status = WatchTogetherConnectionStatus.CONNECTING,
                statusDetail = "Connecting via ${relay.displayName}...",
                errorMessage = null,
                media = media,
                hostPeerId = localPeerId,
                hostOnlyControl = hostOnlyControl,
                isRoomPlaying = isPlaying,
                lastSyncedPositionMs = initialPositionMs.coerceAtLeast(0L),
                playbackSpeed = playbackSpeed,
                peers = listOf(WatchTogetherPeer(localPeerId, myName, isHost = true, lastSeenElapsedMs = nowElapsed)),
                chatMessages = listOf(
                    WatchTogetherChatMessage(
                        id = UUID.randomUUID().toString(),
                        senderId = "system",
                        senderName = "Zenith Party",
                        text = "Room ${generated.displayCode} created. Share this code with friends on Android.",
                        isSystem = true
                    )
                ),
                unreadChatCount = 0,
                latestReaction = null,
                syncBannerText = null
            )

            val transport = createTransport(generated.normalizedCode, relay)
            activeTransport = transport
            val timeout = if (relay == WatchTogetherRelay.NTFY) 4_500L else 3_200L
            val ready = transport.connectAndAwaitReady(timeoutMs = timeout)
            if (ready) {
                reconnectAttempt = 0
                _uiState.value = _uiState.value.copy(
                    status = WatchTogetherConnectionStatus.CONNECTED,
                    statusDetail = "Live • ${relay.endpointLabel}",
                    errorMessage = null
                )
                showSyncBanner("Room ${generated.displayCode} Ready")
                publishStateSnapshot(
                    posMs = initialPositionMs.coerceAtLeast(0L),
                    isPlaying = isPlaying,
                    speed = playbackSpeed,
                    mediaOverride = media
                )
                startHostJobs(relay)
                return Result.success(_uiState.value)
            }
            transport.closeQuietly(sendDisconnect = false)
            activeTransport = null
        }

        val failMsg = "Could not connect to Watch Together relays. Check your internet connection and retry."
        _uiState.value = _uiState.value.copy(
            isActive = false,
            status = WatchTogetherConnectionStatus.ERROR,
            statusDetail = failMsg,
            errorMessage = failMsg
        )
        return Result.failure(IllegalStateException(failMsg))
    }

    suspend fun joinRoom(rawInput: String): Result<WatchTogetherMediaPayload> {
        val parsed = WatchTogetherRoomCodec.parseRoomInput(rawInput)
            ?: return Result.failure(IllegalArgumentException("Enter a valid 6-character room code (e.g. E7K-49M)."))

        leaveRoomInternal(sendEndSignal = false)
        isLeavingIntentionally = false
        seqCounter.set(0L)
        highestRemoteSeq = 0L
        clearSeenActions()

        val discovery = CompletableDeferred<WatchTogetherMediaPayload?>()
        roomDiscoverySignal = discovery

        val myName = _uiState.value.localDisplayName
        val nowElapsed = SystemClock.elapsedRealtime()
        _uiState.value = _uiState.value.copy(
            isActive = true,
            roomCode = parsed.normalizedCode,
            displayCode = parsed.displayCode,
            role = WatchTogetherRole.GUEST,
            relay = parsed.relay,
            status = WatchTogetherConnectionStatus.CONNECTING,
            statusDetail = "Joining room ${parsed.displayCode}...",
            errorMessage = null,
            media = null,
            hostPeerId = null,
            hostOnlyControl = false,
            isRoomPlaying = false,
            lastSyncedPositionMs = 0L,
            playbackSpeed = 1.0f,
            peers = listOf(WatchTogetherPeer(localPeerId, myName, isHost = false, lastSeenElapsedMs = nowElapsed)),
            chatMessages = listOf(
                WatchTogetherChatMessage(
                    id = UUID.randomUUID().toString(),
                    senderId = "system",
                    senderName = "Zenith Party",
                    text = "Connecting to room ${parsed.displayCode}...",
                    isSystem = true
                )
            ),
            unreadChatCount = 0,
            latestReaction = null,
            syncBannerText = null
        )

        val transport = createTransport(parsed.normalizedCode, parsed.relay)
        activeTransport = transport
        val ready = transport.connectAndAwaitReady(timeoutMs = 5_000L)
        if (!ready) {
            transport.closeQuietly(sendDisconnect = false)
            activeTransport = null
            roomDiscoverySignal = null
            val relayHint = if (parsed.relay != WatchTogetherRelay.NTFY) {
                "Could not reach ${parsed.relay.displayName}. If you are on a strict Wi-Fi, ask the host to enable Firewall Mode (Port 443)."
            } else {
                "Could not reach Watch Together relay. Please check your internet connection."
            }
            _uiState.value = _uiState.value.copy(
                isActive = false,
                status = WatchTogetherConnectionStatus.ERROR,
                statusDetail = relayHint,
                errorMessage = relayHint
            )
            return Result.failure(IllegalStateException(relayHint))
        }

        reconnectAttempt = 0
        _uiState.value = _uiState.value.copy(
            status = WatchTogetherConnectionStatus.CONNECTED,
            statusDetail = "Waiting for room info...",
            errorMessage = null
        )

        // Announce arrival so Host immediately pushes a fresh STATE_SNAPSHOT with exact live position
        publishControlEnvelope(kind = "join")

        val discoveredMedia = withTimeoutOrNull(8_000L) {
            discovery.await()
        }
        roomDiscoverySignal = null

        if (discoveredMedia == null) {
            leaveRoomInternal(sendEndSignal = false)
            val err = "No active Watch Together room found for ${parsed.displayCode}. Make sure the host still has the movie open."
            _uiState.value = _uiState.value.copy(
                isActive = false,
                status = WatchTogetherConnectionStatus.ERROR,
                statusDetail = err,
                errorMessage = err
            )
            return Result.failure(IllegalStateException(err))
        }

        _uiState.value = _uiState.value.copy(
            statusDetail = "Synced • ${parsed.relay.endpointLabel}"
        )
        showSyncBanner("Connected • ${discoveredMedia.cleanTitle}")
        startGuestKeepAliveJob(parsed.relay)
        return Result.success(discoveredMedia)
    }

    fun requestLaunchForGuest(media: WatchTogetherMediaPayload) {
        _guestLaunchRequests.tryEmit(media)
    }

    /**
     * Ends Watch Together locally AND broadcasts an `end` signal so whichever phone initiates
     * disconnect/leave automatically ends the Watch Together connection on the other phone too.
     */
    fun leaveRoom() {
        leaveRoomInternal(sendEndSignal = _uiState.value.isActive)
    }

    fun onAppClosing() {
        if (_uiState.value.isActive) {
            leaveRoomInternal(sendEndSignal = true)
        }
    }

    private fun leaveRoomInternal(sendEndSignal: Boolean) {
        isLeavingIntentionally = true
        pendingArrivalSync = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        bannerClearJob?.cancel()
        bannerClearJob = null
        roomDiscoverySignal?.takeIf { !it.isCompleted }?.complete(null)
        roomDiscoverySignal = null

        val transport = activeTransport
        if (transport != null && _uiState.value.isActive) {
            runCatching {
                if (sendEndSignal) {
                    transport.publish(
                        WatchTogetherWireMessage(
                            kind = "end",
                            seq = seqCounter.incrementAndGet(),
                            actionId = newActionId(),
                            senderId = localPeerId,
                            senderName = _uiState.value.localDisplayName,
                            hostId = _uiState.value.hostPeerId,
                            sentWallMs = System.currentTimeMillis()
                        ),
                        retainedStateTopic = false
                    )
                    transport.clearRetainedState()
                } else {
                    transport.publish(
                        WatchTogetherWireMessage(
                            kind = "leave",
                            seq = seqCounter.incrementAndGet(),
                            actionId = newActionId(),
                            senderId = localPeerId,
                            senderName = _uiState.value.localDisplayName,
                            sentWallMs = System.currentTimeMillis()
                        ),
                        retainedStateTopic = false
                    )
                }
            }
            transport.closeQuietly(sendDisconnect = true)
        }
        activeTransport = null
        _uiState.value = WatchTogetherRoomUiState(
            localPeerId = localPeerId,
            localDisplayName = _uiState.value.localDisplayName
        )
    }

    fun notifyLocalPlay(positionMs: Long, speed: Float = _uiState.value.playbackSpeed) {
        val cur = _uiState.value
        if (!cur.isActive || isSuppressingOutgoingActions()) return
        if (!cur.canLocalControl) {
            showSyncBanner("Only host can control playback")
            requestResync()
            return
        }
        lastLocalEmittedPlaying = true
        lastLocalEmittedPlayingAtElapsedMs = SystemClock.elapsedRealtime()
        publishPlaybackEvent(
            kind = "play",
            posMs = positionMs,
            isPlaying = true,
            speed = speed,
            retainState = cur.role == WatchTogetherRole.HOST
        )
    }

    fun notifyLocalPause(positionMs: Long, speed: Float = _uiState.value.playbackSpeed) {
        val cur = _uiState.value
        if (!cur.isActive || isSuppressingOutgoingActions()) return
        if (!cur.canLocalControl) {
            showSyncBanner("Only host can control playback")
            requestResync()
            return
        }
        lastLocalEmittedPlaying = false
        lastLocalEmittedPlayingAtElapsedMs = SystemClock.elapsedRealtime()
        publishPlaybackEvent(
            kind = "pause",
            posMs = positionMs,
            isPlaying = false,
            speed = speed,
            retainState = cur.role == WatchTogetherRole.HOST
        )
    }

    fun notifyLocalSeek(positionMs: Long, isPlaying: Boolean, speed: Float = _uiState.value.playbackSpeed) {
        val cur = _uiState.value
        if (!cur.isActive || isSuppressingOutgoingActions()) return
        if (!cur.canLocalControl) {
            showSyncBanner("Only host can control playback")
            requestResync()
            return
        }
        publishPlaybackEvent(
            kind = "seek",
            posMs = positionMs,
            isPlaying = isPlaying,
            speed = speed,
            retainState = cur.role == WatchTogetherRole.HOST
        )
    }

    fun notifyLocalSpeed(speed: Float, positionMs: Long, isPlaying: Boolean) {
        val cur = _uiState.value
        if (!cur.isActive || isSuppressingOutgoingActions()) return
        if (!cur.canLocalControl) {
            showSyncBanner("Only host can control speed")
            requestResync()
            return
        }
        publishPlaybackEvent(
            kind = "speed",
            posMs = positionMs,
            isPlaying = isPlaying,
            speed = speed,
            retainState = cur.role == WatchTogetherRole.HOST
        )
    }

    fun notifyLocalEpisodeChange(media: WatchTogetherMediaPayload, positionMs: Long = 0L, isPlaying: Boolean = true) {
        val cur = _uiState.value
        if (!cur.isActive || isSuppressingOutgoingActions()) return
        if (!cur.canLocalControl) {
            showSyncBanner("Only host can switch episodes")
            return
        }
        _uiState.value = cur.copy(media = media)
        publishPlaybackEvent(
            kind = "episode",
            posMs = positionMs,
            isPlaying = isPlaying,
            speed = cur.playbackSpeed,
            mediaOverride = media,
            retainState = cur.role == WatchTogetherRole.HOST
        )
    }

    fun setHostOnlyControl(enabled: Boolean) {
        val cur = _uiState.value
        if (!cur.isActive || cur.role != WatchTogetherRole.HOST) return
        _uiState.value = cur.copy(hostOnlyControl = enabled)
        activeTransport?.publish(
            WatchTogetherWireMessage(
                kind = "control_lock",
                seq = seqCounter.incrementAndGet(),
                actionId = newActionId(),
                senderId = localPeerId,
                senderName = cur.localDisplayName,
                hostId = localPeerId,
                hostOnly = enabled,
                sentWallMs = System.currentTimeMillis()
            ),
            retainedStateTopic = false
        )
        val snap = livePlayerSnapshotProvider?.invoke() ?: Triple(cur.lastSyncedPositionMs, cur.isRoomPlaying, cur.playbackSpeed)
        publishStateSnapshot(snap.first, snap.second, snap.third)
    }

    fun requestResync() {
        val cur = _uiState.value
        if (!cur.isActive) return
        if (cur.role == WatchTogetherRole.HOST) {
            val snap = livePlayerSnapshotProvider?.invoke() ?: Triple(cur.lastSyncedPositionMs, cur.isRoomPlaying, cur.playbackSpeed)
            publishStateSnapshot(snap.first, snap.second, snap.third)
            showSyncBanner("Re-broadcasted position to friends")
        } else {
            publishControlEnvelope(kind = "sync_req")
            showSyncBanner("Syncing with host...")
        }
    }

    fun sendChatMessage(rawText: String) {
        val cur = _uiState.value
        val text = rawText.trim().take(240)
        if (!cur.isActive || text.isBlank()) return
        val actionId = newActionId()
        recordActionSeen(actionId)
        val chatItem = WatchTogetherChatMessage(
            id = actionId,
            senderId = localPeerId,
            senderName = cur.localDisplayName,
            text = text,
            isSystem = false
        )
        val pureEmoji = isPureShortEmoji(text)
        _uiState.value = cur.copy(
            chatMessages = (cur.chatMessages + chatItem).takeLast(60),
            latestReaction = if (pureEmoji) {
                WatchTogetherReaction(id = actionId, emoji = text, senderName = cur.localDisplayName)
            } else {
                cur.latestReaction
            }
        )
        activeTransport?.publish(
            WatchTogetherWireMessage(
                kind = "chat",
                seq = seqCounter.incrementAndGet(),
                actionId = actionId,
                senderId = localPeerId,
                senderName = cur.localDisplayName,
                text = text,
                sentWallMs = System.currentTimeMillis()
            ),
            retainedStateTopic = false
        )
    }

    fun sendReaction(emoji: String) {
        val cur = _uiState.value
        if (!cur.isActive || emoji.isBlank()) return
        val actionId = newActionId()
        recordActionSeen(actionId)
        _uiState.value = cur.copy(
            latestReaction = WatchTogetherReaction(
                id = actionId,
                emoji = emoji,
                senderName = cur.localDisplayName
            )
        )
        activeTransport?.publish(
            WatchTogetherWireMessage(
                kind = "react",
                seq = seqCounter.incrementAndGet(),
                actionId = actionId,
                senderId = localPeerId,
                senderName = cur.localDisplayName,
                emoji = emoji,
                sentWallMs = System.currentTimeMillis()
            ),
            retainedStateTopic = false
        )
    }

    private fun publishStateSnapshot(
        posMs: Long,
        isPlaying: Boolean,
        speed: Float,
        mediaOverride: WatchTogetherMediaPayload? = null
    ) {
        val cur = _uiState.value
        if (!cur.isActive) return
        val media = mediaOverride ?: cur.media ?: return
        val seq = seqCounter.incrementAndGet()
        val msg = WatchTogetherWireMessage(
            kind = "state",
            seq = seq,
            actionId = newActionId(),
            senderId = localPeerId,
            senderName = cur.localDisplayName,
            hostId = cur.hostPeerId ?: localPeerId,
            hostOnly = cur.hostOnlyControl,
            isPlaying = isPlaying,
            posMs = posMs.coerceAtLeast(0L),
            speed = speed,
            sentWallMs = System.currentTimeMillis(),
            media = media
        )
        _uiState.value = cur.copy(
            isRoomPlaying = isPlaying,
            lastSyncedPositionMs = posMs.coerceAtLeast(0L),
            playbackSpeed = speed
        )
        activeTransport?.publish(msg, retainedStateTopic = true)
    }

    private fun publishPlaybackEvent(
        kind: String,
        posMs: Long,
        isPlaying: Boolean,
        speed: Float,
        mediaOverride: WatchTogetherMediaPayload? = null,
        retainState: Boolean
    ) {
        val cur = _uiState.value
        if (!cur.isActive) return
        val actionId = newActionId()
        recordActionSeen(actionId)
        val seq = seqCounter.incrementAndGet()
        val safePos = posMs.coerceAtLeast(0L)
        val media = mediaOverride ?: cur.media
        val msg = WatchTogetherWireMessage(
            kind = kind,
            seq = seq,
            actionId = actionId,
            senderId = localPeerId,
            senderName = cur.localDisplayName,
            hostId = cur.hostPeerId,
            hostOnly = cur.hostOnlyControl,
            isPlaying = isPlaying,
            posMs = safePos,
            speed = speed,
            sentWallMs = System.currentTimeMillis(),
            media = if (kind == "episode" || kind == "title_change" || retainState) media else null
        )
        _uiState.value = cur.copy(
            isRoomPlaying = isPlaying,
            lastSyncedPositionMs = safePos,
            playbackSpeed = speed
        )
        activeTransport?.publish(msg, retainedStateTopic = false)
        if (retainState && media != null) {
            // Keep MQTT retained topic fresh for any friend joining later
            activeTransport?.publish(msg.copy(kind = "state", media = media), retainedStateTopic = true)
        }
    }

    private fun publishControlEnvelope(kind: String) {
        val cur = _uiState.value
        if (!cur.isActive) return
        val actionId = newActionId()
        recordActionSeen(actionId)
        activeTransport?.publish(
            WatchTogetherWireMessage(
                kind = kind,
                seq = seqCounter.incrementAndGet(),
                actionId = actionId,
                senderId = localPeerId,
                senderName = cur.localDisplayName,
                sentWallMs = System.currentTimeMillis()
            ),
            retainedStateTopic = false
        )
    }

    private fun createTransport(roomCode: String, relay: WatchTogetherRelay): WatchTogetherTransport {
        return WatchTogetherTransport(
            roomCode = roomCode,
            relay = relay,
            peerId = localPeerId,
            scope = scope,
            lastWillMessageProvider = {
                val cur = _uiState.value
                if (!cur.isActive) {
                    null
                } else {
                    WatchTogetherWireMessage(
                        kind = "end",
                        seq = seqCounter.get() + 1L,
                        actionId = "lwt_${localPeerId}_${System.currentTimeMillis()}",
                        senderId = localPeerId,
                        senderName = cur.localDisplayName,
                        hostId = cur.hostPeerId,
                        sentWallMs = System.currentTimeMillis()
                    )
                }
            },
            onConnected = {
                reconnectAttempt = 0
                val cur = _uiState.value
                if (cur.isActive) {
                    _uiState.value = cur.copy(
                        status = WatchTogetherConnectionStatus.CONNECTED,
                        statusDetail = "Live • ${relay.endpointLabel}",
                        errorMessage = null
                    )
                }
            },
            onDisconnected = { reason ->
                handleTransportDrop(roomCode, relay, reason)
            },
            onMessageReceived = { wireMsg, isReplay ->
                handleIncomingWireMessage(wireMsg, isReplay)
            }
        )
    }

    private fun handleTransportDrop(roomCode: String, relay: WatchTogetherRelay, reason: String?) {
        if (isLeavingIntentionally || !_uiState.value.isActive) return
        val cur = _uiState.value
        if (cur.roomCode != roomCode) return
        _uiState.value = cur.copy(
            status = WatchTogetherConnectionStatus.RECONNECTING,
            statusDetail = reason ?: "Reconnecting..."
        )
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            while (isActive && !isLeavingIntentionally && _uiState.value.isActive && _uiState.value.roomCode == roomCode) {
                reconnectAttempt++
                val backoff = when {
                    reconnectAttempt <= 1 -> 1_500L
                    reconnectAttempt == 2 -> 3_000L
                    else -> 6_000L
                }
                delay(backoff)
                if (isLeavingIntentionally || !_uiState.value.isActive || _uiState.value.roomCode != roomCode) break
                val newTransport = createTransport(roomCode, relay)
                activeTransport?.closeQuietly(sendDisconnect = false)
                activeTransport = newTransport
                val ok = newTransport.connectAndAwaitReady(timeoutMs = 5_000L)
                if (ok) {
                    if (_uiState.value.role == WatchTogetherRole.HOST) {
                        val snap = livePlayerSnapshotProvider?.invoke()
                            ?: Triple(_uiState.value.lastSyncedPositionMs, _uiState.value.isRoomPlaying, _uiState.value.playbackSpeed)
                        publishStateSnapshot(snap.first, snap.second, snap.third)
                    } else {
                        publishControlEnvelope("join")
                    }
                    break
                }
            }
        }
    }

    private fun handleIncomingWireMessage(msg: WatchTogetherWireMessage, isReplay: Boolean) {
        if (!_uiState.value.isActive) return
        val nowElapsed = SystemClock.elapsedRealtime()
        val isFromSelf = msg.senderId == localPeerId

        // Track active peer heartbeat/presence
        if (msg.senderId.isNotBlank() && msg.kind != "leave" && msg.kind != "end") {
            upsertPeer(
                peerId = msg.senderId,
                displayName = msg.senderName.ifBlank { "Friend" },
                isHost = msg.hostId == msg.senderId || (_uiState.value.hostPeerId == msg.senderId),
                nowElapsed = nowElapsed
            )
        }

        if (isFromSelf) return
        if (msg.actionId.isNotBlank() && !recordActionSeen(msg.actionId)) return

        val cur = _uiState.value

        // Always sync host/room control metadata if provided by Host
        val hostUpdated = msg.hostId?.takeIf { it.isNotBlank() } ?: cur.hostPeerId
        val hostOnlyUpdated = if (msg.hostOnly != null && msg.senderId == hostUpdated) msg.hostOnly else cur.hostOnlyControl

        when (msg.kind) {
            "join" -> {
                if (!isReplay) {
                    appendSystemChat("${msg.senderName.ifBlank { "A friend" }} joined the room")
                    showSyncBanner("${msg.senderName.ifBlank { "Friend" }} joined!")
                    if (cur.role == WatchTogetherRole.HOST) {
                        val snap = livePlayerSnapshotProvider?.invoke()
                            ?: Triple(cur.lastSyncedPositionMs, cur.isRoomPlaying, cur.playbackSpeed)
                        publishStateSnapshot(snap.first, snap.second, snap.third)
                    }
                }
            }
            "sync_req" -> {
                if (!isReplay && cur.role == WatchTogetherRole.HOST) {
                    val snap = livePlayerSnapshotProvider?.invoke()
                        ?: Triple(cur.lastSyncedPositionMs, cur.isRoomPlaying, cur.playbackSpeed)
                    publishStateSnapshot(snap.first, snap.second, snap.third)
                }
            }
            "leave" -> {
                if (!isReplay) {
                    val leaverName = msg.senderName.ifBlank { "A friend" }
                    val remainingPeers = _uiState.value.peers.filterNot { it.peerId == msg.senderId }
                    val remainingRemote = remainingPeers.filterNot { it.peerId == localPeerId }
                    if (remainingRemote.isEmpty() || msg.senderId == hostUpdated) {
                        handleRemoteRoomEnded(actorName = leaverName, nowElapsed = nowElapsed)
                    } else {
                        _uiState.value = _uiState.value.copy(peers = remainingPeers)
                        appendSystemChat("$leaverName left the room")
                        showSyncBanner("$leaverName left")
                    }
                }
            }
            "end" -> {
                if (isReplay) return
                val actorName = msg.senderName.ifBlank { "Friend" }
                handleRemoteRoomEnded(actorName = actorName, nowElapsed = nowElapsed)
            }
            "ping" -> {
                // Presence already updated via upsertPeer
            }
            "control_lock" -> {
                if (msg.senderId == hostUpdated) {
                    val locked = msg.hostOnly == true
                    _uiState.value = _uiState.value.copy(hostOnlyControl = locked)
                    if (!isReplay) {
                        showSyncBanner(if (locked) "Host locked playback controls" else "Everyone can control playback")
                    }
                }
            }
            "chat" -> {
                val body = msg.text?.trim().orEmpty()
                if (body.isNotBlank()) {
                    val item = WatchTogetherChatMessage(
                        id = msg.actionId.ifBlank { UUID.randomUUID().toString() },
                        senderId = msg.senderId,
                        senderName = msg.senderName.ifBlank { "Friend" },
                        text = body,
                        isSystem = false,
                        timestampMs = msg.sentWallMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                    )
                    val pureEmoji = !isReplay && isPureShortEmoji(body)
                    _uiState.value = _uiState.value.copy(
                        chatMessages = (_uiState.value.chatMessages + item).takeLast(60),
                        unreadChatCount = _uiState.value.unreadChatCount + if (isReplay) 0 else 1,
                        latestReaction = if (pureEmoji) {
                            WatchTogetherReaction(
                                id = item.id,
                                emoji = body,
                                senderName = item.senderName
                            )
                        } else {
                            _uiState.value.latestReaction
                        }
                    )
                }
            }
            "react" -> {
                if (!isReplay && !msg.emoji.isNullOrBlank()) {
                    _uiState.value = _uiState.value.copy(
                        latestReaction = WatchTogetherReaction(
                            id = msg.actionId.ifBlank { UUID.randomUUID().toString() },
                            emoji = msg.emoji,
                            senderName = msg.senderName.ifBlank { "Friend" }
                        )
                    )
                }
            }
            "state", "play", "pause", "seek", "speed", "episode", "title_change" -> {
                // If Host locked controls, reject playback mutations from non-host peers
                if (hostOnlyUpdated && hostUpdated != null && msg.senderId != hostUpdated && msg.kind != "state") {
                    if (cur.role == WatchTogetherRole.HOST) {
                        val snap = livePlayerSnapshotProvider?.invoke()
                            ?: Triple(cur.lastSyncedPositionMs, cur.isRoomPlaying, cur.playbackSpeed)
                        publishStateSnapshot(snap.first, snap.second, snap.third)
                    }
                    return
                }

                // On replay (e.g. NTFY history), skip stale sequences older than highest seen
                if (isReplay && msg.seq > 0L && msg.seq <= highestRemoteSeq) {
                    return
                }
                if (msg.seq > highestRemoteSeq) {
                    highestRemoteSeq = msg.seq
                }
                val currentSeq = seqCounter.get()
                if (msg.seq > currentSeq) {
                    seqCounter.compareAndSet(currentSeq, msg.seq)
                }

                val incomingMedia = msg.media ?: cur.media
                if (incomingMedia != null && roomDiscoverySignal?.isCompleted == false) {
                    roomDiscoverySignal?.complete(incomingMedia)
                }

                val titleChangedFromRemote = incomingMedia != null &&
                    cur.media != null &&
                    !incomingMedia.sameTitleAs(cur.media)

                val cmdType = when {
                    msg.kind == "title_change" || (msg.kind == "state" && titleChangedFromRemote && !isReplay) ->
                        WatchTogetherCommandType.TITLE_CHANGE
                    msg.kind == "play" -> WatchTogetherCommandType.PLAY
                    msg.kind == "pause" -> WatchTogetherCommandType.PAUSE
                    msg.kind == "seek" -> WatchTogetherCommandType.SEEK
                    msg.kind == "speed" -> WatchTogetherCommandType.SPEED_CHANGE
                    msg.kind == "episode" -> WatchTogetherCommandType.EPISODE_CHANGE
                    else -> WatchTogetherCommandType.SNAPSHOT
                }
                val pos = (msg.posMs ?: cur.lastSyncedPositionMs).coerceAtLeast(0L)
                val playing = msg.isPlaying ?: cur.isRoomPlaying
                val speed = (msg.speed ?: cur.playbackSpeed).coerceIn(0.25f, 3.0f)

                _uiState.value = _uiState.value.copy(
                    hostPeerId = hostUpdated,
                    hostOnlyControl = hostOnlyUpdated,
                    media = incomingMedia,
                    isRoomPlaying = playing,
                    lastSyncedPositionMs = pos,
                    playbackSpeed = speed
                )

                val actor = msg.senderName.ifBlank { "Friend" }
                if (!isReplay && cmdType != WatchTogetherCommandType.SNAPSHOT) {
                    val label = when (cmdType) {
                        WatchTogetherCommandType.PLAY -> "$actor resumed playback"
                        WatchTogetherCommandType.PAUSE -> "$actor paused at ${formatCompactMs(pos)}"
                        WatchTogetherCommandType.SEEK -> "$actor jumped to ${formatCompactMs(pos)}"
                        WatchTogetherCommandType.SPEED_CHANGE -> "$actor set speed ${speed}x"
                        WatchTogetherCommandType.EPISODE_CHANGE -> "$actor switched to S${incomingMedia?.season ?: 1}:E${incomingMedia?.episode ?: 1}"
                        WatchTogetherCommandType.TITLE_CHANGE -> "$actor switched to ${incomingMedia?.cleanTitle ?: "next title"}"
                        else -> null
                    }
                    if (label != null) showSyncBanner(label)
                }

                val syncCmd = WatchTogetherSyncCommand(
                    seq = msg.seq,
                    actionId = msg.actionId,
                    type = cmdType,
                    positionMs = pos,
                    isPlaying = playing,
                    playbackSpeed = speed,
                    media = incomingMedia,
                    actorName = actor,
                    issuedAtWallMs = msg.sentWallMs,
                    receivedAtElapsedMs = nowElapsed
                )

                if (cmdType == WatchTogetherCommandType.TITLE_CHANGE && incomingMedia != null && !isReplay) {
                    pendingArrivalSync = syncCmd.copy(type = WatchTogetherCommandType.SNAPSHOT)
                    if (!isBridgeCurrentlyMounted()) {
                        _guestLaunchRequests.tryEmit(incomingMedia)
                        return
                    }
                }

                _syncCommands.tryEmit(syncCmd)
            }
        }
    }

    private fun handleRemoteRoomEnded(actorName: String, nowElapsed: Long) {
        val cleanActor = actorName.ifBlank { "Friend" }
        val message = "$cleanActor ended Watch Together"
        runCatching { activeTransport?.clearRetainedState() }
        leaveRoomInternal(sendEndSignal = false)
        _syncCommands.tryEmit(
            WatchTogetherSyncCommand(
                seq = 0L,
                actionId = newActionId(),
                type = WatchTogetherCommandType.ROOM_ENDED,
                positionMs = 0L,
                isPlaying = false,
                actorName = cleanActor,
                issuedAtWallMs = System.currentTimeMillis(),
                receivedAtElapsedMs = nowElapsed
            )
        )
        _roomEndedEvents.tryEmit(message)
    }

    private fun startHostJobs(relay: WatchTogetherRelay) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            val intervalMs = if (relay == WatchTogetherRelay.NTFY) 12_000L else 5_500L
            while (isActive && !isLeavingIntentionally && _uiState.value.isActive) {
                delay(intervalMs)
                if (isLeavingIntentionally || !_uiState.value.isActive) break
                val snap = livePlayerSnapshotProvider?.invoke()
                if (snap != null) {
                    publishStateSnapshot(snap.first, snap.second, snap.third)
                }
                pruneStalePeers()
            }
        }
    }

    private fun startGuestKeepAliveJob(relay: WatchTogetherRelay) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            val intervalMs = if (relay == WatchTogetherRelay.NTFY) 20_000L else 14_000L
            while (isActive && !isLeavingIntentionally && _uiState.value.isActive) {
                delay(intervalMs)
                if (isLeavingIntentionally || !_uiState.value.isActive) break
                publishControlEnvelope("ping")
                pruneStalePeers()
            }
        }
    }

    private fun upsertPeer(peerId: String, displayName: String, isHost: Boolean, nowElapsed: Long) {
        val cur = _uiState.value
        val existing = cur.peers.toMutableList()
        val idx = existing.indexOfFirst { it.peerId == peerId }
        val updated = WatchTogetherPeer(
            peerId = peerId,
            displayName = displayName,
            isHost = isHost || existing.getOrNull(idx)?.isHost == true,
            lastSeenElapsedMs = nowElapsed
        )
        if (idx >= 0) existing[idx] = updated else existing.add(updated)
        _uiState.value = cur.copy(
            hostPeerId = cur.hostPeerId ?: if (updated.isHost) peerId else null,
            peers = existing
        )
    }

    private fun pruneStalePeers() {
        val now = SystemClock.elapsedRealtime()
        val cur = _uiState.value
        val kept = cur.peers.filter { it.peerId == localPeerId || (now - it.lastSeenElapsedMs) < 42_000L }
        if (kept.size != cur.peers.size) {
            _uiState.value = cur.copy(peers = kept)
        }
    }

    private fun appendSystemChat(text: String) {
        val cur = _uiState.value
        val msg = WatchTogetherChatMessage(
            id = UUID.randomUUID().toString(),
            senderId = "system",
            senderName = "Zenith Party",
            text = text,
            isSystem = true
        )
        _uiState.value = cur.copy(chatMessages = (cur.chatMessages + msg).takeLast(60))
    }

    private fun showSyncBanner(text: String) {
        _uiState.value = _uiState.value.copy(syncBannerText = text)
        bannerClearJob?.cancel()
        bannerClearJob = scope.launch {
            delay(3_200L)
            if (_uiState.value.syncBannerText == text) {
                _uiState.value = _uiState.value.copy(syncBannerText = null)
            }
        }
    }

    private fun recordActionSeen(actionId: String): Boolean {
        if (actionId.isBlank()) return true
        synchronized(seenLock) {
            if (actionId in seenActionIds) return false
            if (seenActionIds.size >= 64) {
                seenActionIds.removeFirst()
            }
            seenActionIds.addLast(actionId)
            return true
        }
    }

    private fun clearSeenActions() {
        synchronized(seenLock) { seenActionIds.clear() }
    }

    private fun newActionId(): String = UUID.randomUUID().toString().replace("-", "").take(10)

    private fun isPureShortEmoji(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 12) return false
        return trimmed.none { it.isLetterOrDigit() || it.isWhitespace() }
    }

    private fun formatCompactMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    companion object {
        private const val TAG = "WatchTogetherManager"
        private const val PREFS_NAME = "zenith_watch_together_prefs"
        private const val KEY_PEER_ID = "local_peer_id"
        private const val KEY_DISPLAY_NAME = "local_display_name"

        @Volatile
        private var instance: WatchTogetherManager? = null

        fun getInstance(context: Context): WatchTogetherManager {
            return instance ?: synchronized(this) {
                instance ?: WatchTogetherManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
