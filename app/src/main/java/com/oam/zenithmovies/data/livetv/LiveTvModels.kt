package com.oam.zenithmovies.data.livetv

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.media3.common.TrackGroup
import java.util.concurrent.atomic.AtomicReference

@Stable
data class LiveChannel(
    val id: String,
    val name: String,
    val logo: String? = null,
    val category: String = "General",
    val streamUrl: String,
    val isJioTv: Boolean = false,
    val directKeyId: String? = null,
    val directKey: String? = null,
    val directCookie: String? = null,
    val isDirectWorker: Boolean = false,
    val headers: Map<String, String>? = null
)

@Immutable
data class ClearKeyPair(
    val keyId: String? = null,
    val key: String? = null
)

@Stable
data class FallbackChannelKey(
    val id: String? = null,
    val keyId: String? = null,
    val key: String? = null,
    val keys: List<ClearKeyPair>? = null
)

@Immutable
data class LiveTvCountryItem(
    val name: String,
    val code: String,
    val flag: String? = null
)

@Immutable
data class ManishWorkerChannelItem(
    val id: String? = null,
    val name: String? = null,
    val url: String? = null,
    val logo: String? = null,
    val category: String? = null,
    val cat: String? = null,
    val keyId: String? = null,
    val key: String? = null,
    val cookie: String? = null
)

data class LiveTvAudioTrack(
    val language: String,
    val displayName: String,
    val isSelected: Boolean,
    val trackGroup: TrackGroup? = null,
    val trackIndex: Int = 0
)

/**
 * In-memory handoff for launching Live TV playback inside [com.oam.zenithmovies.ui.screens.player.PlayerActivity]
 * without overflowing Android's Intent Binder transaction buffer when thousands of channels load.
 */
object LiveTvPlaybackSession {
    data class Payload(
        val initialChannel: LiveChannel,
        val channels: List<LiveChannel>
    )

    private val activePayload = AtomicReference<Payload?>(null)

    fun setSession(channel: LiveChannel, channels: List<LiveChannel>) {
        activePayload.set(Payload(initialChannel = channel, channels = channels))
    }

    fun getSession(): Payload? = activePayload.get()

    fun clear() {
        activePayload.set(null)
    }
}
