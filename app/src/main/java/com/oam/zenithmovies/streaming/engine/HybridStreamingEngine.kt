package com.oam.zenithmovies.streaming.engine

import android.content.Context
import android.util.Log
import com.oam.zenithmovies.streaming.model.PlaybackState
import com.oam.zenithmovies.streaming.model.StreamItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Playback State Coordinator
 *
 * Coordinates playback state transitions across stream resolution,
 * native ExoPlayer playback, and error handling.
 */
class HybridStreamingEngine(
    @Suppress("UNUSED_PARAMETER") private val context: Context? = null,
    @Suppress("UNUSED_PARAMETER") private val coroutineScope: CoroutineScope? = null,
    @Suppress("UNUSED_PARAMETER") private val snifferTimeoutSeconds: Int = 18
) {

    private val _playbackState = MutableStateFlow<PlaybackState>(PlaybackState.Idle)
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    /**
     * Sets engine state to Resolving with custom status message.
     */
    fun setResolving(message: String = "Connecting to fastest cloud server...") {
        stop()
        _playbackState.value = PlaybackState.Resolving(message)
    }

    /**
     * Updates the live status message while actively connecting without resetting playback state.
     */
    fun updateResolvingStatus(message: String) {
        if (message.isBlank()) return
        val current = _playbackState.value
        if (current is PlaybackState.Resolving || current is PlaybackState.Idle) {
            _playbackState.value = PlaybackState.Resolving(message)
        }
    }

    /**
     * Sets engine state to Error with descriptive message.
     */
    fun setError(message: String) {
        stop()
        _playbackState.value = PlaybackState.Error(message)
    }

    /**
     * Promotes stream to Native ExoPlayer for immediate playback.
     */
    fun handleCapturedStream(stream: StreamItem) {
        Log.i(TAG, "Setting active stream for Native ExoPlayer: ${stream.url}")
        _playbackState.value = PlaybackState.PlayingNative(stream)
    }

    /**
     * Resets engine state to Idle.
     */
    fun stop() {
        _playbackState.value = PlaybackState.Idle
    }

    companion object {
        private const val TAG = "HybridStreamingEngine"
    }
}
