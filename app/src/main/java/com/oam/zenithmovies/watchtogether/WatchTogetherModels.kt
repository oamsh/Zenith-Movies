package com.oam.zenithmovies.watchtogether

/**
 * Built-in zero-config relays connecting Android devices across any mobile or Wi-Fi network.
 * The single-character prefix is embedded into the 6-character room code so Host & Guest
 * always lock onto the exact same relay broker with zero split-brain.
 */
enum class WatchTogetherRelay(
    val codePrefix: Char,
    val displayName: String,
    val endpointLabel: String
) {
    EMQX('E', "Global Relay E (MQTT)", "broker.emqx.io"),
    HIVEMQ('H', "Global Relay H (MQTT)", "broker.hivemq.com"),
    NTFY('N', "Firewall Mode (HTTPS 443)", "ntfy.sh");

    companion object {
        fun fromCodePrefix(ch: Char?): WatchTogetherRelay? {
            if (ch == null) return null
            val upper = ch.uppercaseChar()
            return entries.firstOrNull { it.codePrefix == upper }
        }
    }
}

enum class WatchTogetherRole {
    HOST,
    GUEST
}

enum class WatchTogetherConnectionStatus {
    IDLE,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ERROR
}

enum class WatchTogetherCommandType {
    SNAPSHOT,
    PLAY,
    PAUSE,
    SEEK,
    SPEED_CHANGE,
    EPISODE_CHANGE,
    TITLE_CHANGE,
    ROOM_ENDED
}

/**
 * Content identity shared inside a Watch Together room.
 * Guests use this identity to resolve a fresh stream on their own device IP cleanly,
 * avoiding 403/IP-locked CDN errors across different mobile networks.
 */
data class WatchTogetherMediaPayload(
    val tmdbId: Int,
    val title: String,
    val cleanTitle: String = title,
    val isTv: Boolean = false,
    val season: Int = 1,
    val episode: Int = 1,
    val episodeTitle: String? = null,
    val totalEpisodes: Int = 1,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val imdbId: String? = null,
    val releaseYear: String? = null,
    val lockedProviderId: String? = null,
    val providerPostLink: String? = null,
    val vegaStreamLink: String? = null,
    val vegaStreamType: String = "movie",
    val preferredProviderId: String? = null
) {
    fun sameTitleAs(other: WatchTogetherMediaPayload?): Boolean {
        if (other == null) return false
        if (lockedProviderId != null || other.lockedProviderId != null) {
            return lockedProviderId == other.lockedProviderId &&
                isTv == other.isTv &&
                (providerPostLink == other.providerPostLink || tmdbId > 0 && tmdbId == other.tmdbId)
        }
        return tmdbId > 0 && tmdbId == other.tmdbId && isTv == other.isTv
    }

    fun sameEpisodeAs(other: WatchTogetherMediaPayload?): Boolean {
        if (!sameTitleAs(other) || other == null) return false
        if (!isTv) return true
        return season == other.season && episode == other.episode
    }
}

data class WatchTogetherPeer(
    val peerId: String,
    val displayName: String,
    val isHost: Boolean,
    val lastSeenElapsedMs: Long,
    val isBuffering: Boolean = false
)

data class WatchTogetherChatMessage(
    val id: String,
    val senderId: String,
    val senderName: String,
    val text: String,
    val isSystem: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

data class WatchTogetherReaction(
    val id: String,
    val emoji: String,
    val senderName: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class WatchTogetherSyncCommand(
    val seq: Long,
    val actionId: String,
    val type: WatchTogetherCommandType,
    val positionMs: Long,
    val isPlaying: Boolean,
    val playbackSpeed: Float = 1.0f,
    val media: WatchTogetherMediaPayload? = null,
    val actorName: String,
    val issuedAtWallMs: Long,
    val receivedAtElapsedMs: Long
)

data class WatchTogetherWireMessage(
    val v: Int = 1,
    val kind: String = "",
    val seq: Long = 0L,
    val actionId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val hostId: String? = null,
    val hostOnly: Boolean? = null,
    val isPlaying: Boolean? = null,
    val posMs: Long? = null,
    val speed: Float? = null,
    val sentWallMs: Long = 0L,
    val text: String? = null,
    val emoji: String? = null,
    val isBuffering: Boolean? = null,
    val media: WatchTogetherMediaPayload? = null
)

data class WatchTogetherRoomUiState(
    val isActive: Boolean = false,
    val roomCode: String = "",
    val displayCode: String = "",
    val role: WatchTogetherRole = WatchTogetherRole.HOST,
    val relay: WatchTogetherRelay = WatchTogetherRelay.EMQX,
    val status: WatchTogetherConnectionStatus = WatchTogetherConnectionStatus.IDLE,
    val statusDetail: String? = null,
    val errorMessage: String? = null,
    val media: WatchTogetherMediaPayload? = null,
    val hostPeerId: String? = null,
    val hostOnlyControl: Boolean = false,
    val isRoomPlaying: Boolean = false,
    val lastSyncedPositionMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val peers: List<WatchTogetherPeer> = emptyList(),
    val chatMessages: List<WatchTogetherChatMessage> = emptyList(),
    val unreadChatCount: Int = 0,
    val latestReaction: WatchTogetherReaction? = null,
    val syncBannerText: String? = null,
    val localPeerId: String = "",
    val localDisplayName: String = "Friend"
) {
    val canLocalControl: Boolean
        get() = !hostOnlyControl || role == WatchTogetherRole.HOST

    val participantCount: Int
        get() = peers.size.coerceAtLeast(if (isActive) 1 else 0)
}
