package com.oam.zenithmovies.streaming.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import java.util.ArrayList

/**
 * Custom Media3 [DefaultRenderersFactory] that implements real-time subtitle and audio
 * delay synchronization without restarting or rebuffering the media stream.
 *
 * Modeled directly after Vega App's Media3 native delay engine:
 * - Subtitle delay: Wraps [TextOutput] renderers in [OffsetRenderer] and shifts the playback
 *   position backwards by [Delays.subtitleDelayUs], causing cues to appear later or earlier.
 * - Audio delay: Wraps video renderers and shifts position forward relative to the audio clock.
 */
@OptIn(UnstableApi::class)
class DelayRenderersFactory(
    context: Context,
    val delays: Delays
) : DefaultRenderersFactory(context) {

    class Delays {
        @Volatile var subtitleDelayUs: Long = 0L
        @Volatile var audioDelayUs: Long = 0L
    }

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>
    ) {
        val built = ArrayList<Renderer>()
        super.buildVideoRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            allowedVideoJoiningTimeMs,
            built
        )
        for (renderer in built) {
            out.add(OffsetRenderer(renderer, delays, isText = false))
        }
    }

    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>
    ) {
        val built = ArrayList<Renderer>()
        super.buildTextRenderers(
            context,
            output,
            outputLooper,
            extensionRendererMode,
            built
        )
        for (renderer in built) {
            out.add(OffsetRenderer(renderer, delays, isText = true))
        }
    }

    private class OffsetRenderer(
        renderer: Renderer,
        private val delays: Delays,
        private val isText: Boolean
    ) : ForwardingRenderer(renderer) {

        private fun shift(positionUs: Long): Long {
            return if (isText) {
                (positionUs - delays.subtitleDelayUs).coerceAtLeast(0L)
            } else {
                (positionUs + delays.audioDelayUs).coerceAtLeast(0L)
            }
        }

        @Throws(ExoPlaybackException::class)
        override fun enable(
            configuration: RendererConfiguration,
            formats: Array<out Format>,
            stream: SampleStream,
            positionUs: Long,
            joining: Boolean,
            mayRenderStartOfStream: Boolean,
            startPositionUs: Long,
            offsetUs: Long,
            mediaPeriodId: MediaSource.MediaPeriodId
        ) {
            super.enable(
                configuration,
                formats,
                stream,
                shift(positionUs),
                joining,
                mayRenderStartOfStream,
                startPositionUs,
                offsetUs,
                mediaPeriodId
            )
        }

        @Throws(ExoPlaybackException::class)
        override fun resetPosition(positionUs: Long) {
            super.resetPosition(shift(positionUs))
        }

        @Throws(ExoPlaybackException::class)
        override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
            super.render(shift(positionUs), elapsedRealtimeUs)
        }

        override fun getDurationToProgressUs(positionUs: Long, elapsedRealtimeUs: Long): Long {
            return super.getDurationToProgressUs(shift(positionUs), elapsedRealtimeUs)
        }
    }
}
