package com.oam.zenithmovies.ui.screens.player

import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/**
 * Shared resize-mode cycling, labeling, and Compose-safe layout synchronization for [PlayerView].
 *
 * Inside Jetpack Compose `AndroidView` (`AndroidViewsHandler`), calling `PlayerView.setResizeMode`
 * only triggers child `requestLayout()` while the outer `AndroidViewHolder` keeps fixed constraints.
 * Explicitly synchronizing `exo_content_frame`'s aspect ratio and forcing a measure/layout pass on
 * `PlayerView` ensures `Fit` / `Fill` / `Zoom` immediately resize `TextureView` in both
 * [InlinePortraitPlayer] and [PlayerActivity].
 */
@OptIn(UnstableApi::class)
object PlayerResizeHelper {

    fun nextResizeMode(currentMode: Int): Int = when (currentMode) {
        AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        AspectRatioFrameLayout.RESIZE_MODE_FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    fun resizeModeLabel(mode: Int): String = when (mode) {
        AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Fill"
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
        else -> "Fit"
    }

    fun computeAspectRatio(
        videoWidth: Int,
        videoHeight: Int,
        pixelWidthHeightRatio: Float = 1f
    ): Float {
        if (videoWidth <= 0 || videoHeight <= 0) return 0f
        val safePixelRatio = if (pixelWidthHeightRatio > 0f && pixelWidthHeightRatio.isFinite()) {
            pixelWidthHeightRatio
        } else {
            1f
        }
        return (videoWidth.toFloat() * safePixelRatio) / videoHeight.toFloat()
    }

    fun findContentFrame(playerView: PlayerView): AspectRatioFrameLayout? =
        playerView.findViewById(androidx.media3.ui.R.id.exo_content_frame)

    fun needsResizeSync(playerView: PlayerView, targetMode: Int): Boolean {
        if (playerView.resizeMode != targetMode) return true
        val contentFrame = findContentFrame(playerView)
        return contentFrame != null && contentFrame.resizeMode != targetMode
    }

    fun applyResizeMode(
        playerView: PlayerView,
        targetMode: Int,
        fallbackVideoWidth: Int = 0,
        fallbackVideoHeight: Int = 0
    ) {
        val contentFrame = findContentFrame(playerView)

        fun syncAndMeasure() {
            val videoSize = runCatching { playerView.player?.videoSize }.getOrNull()
            val vw = videoSize?.width?.takeIf { it > 0 } ?: fallbackVideoWidth
            val vh = videoSize?.height?.takeIf { it > 0 } ?: fallbackVideoHeight
            val pixelRatio = videoSize?.pixelWidthHeightRatio ?: 1f
            val aspectRatio = computeAspectRatio(vw, vh, pixelRatio)
            if (contentFrame != null && aspectRatio > 0f) {
                contentFrame.setAspectRatio(aspectRatio)
            }

            if (playerView.resizeMode != targetMode) {
                playerView.resizeMode = targetMode
            }
            if (contentFrame != null && contentFrame.resizeMode != targetMode) {
                contentFrame.resizeMode = targetMode
            }

            val surfaceView = playerView.videoSurfaceView
            if (playerView.width > 0 && playerView.height > 0 && !playerView.isInLayout) {
                val widthSpec = View.MeasureSpec.makeMeasureSpec(playerView.width, View.MeasureSpec.EXACTLY)
                val heightSpec = View.MeasureSpec.makeMeasureSpec(playerView.height, View.MeasureSpec.EXACTLY)
                surfaceView?.forceLayout()
                contentFrame?.forceLayout()
                playerView.forceLayout()
                playerView.measure(widthSpec, heightSpec)
                playerView.layout(playerView.left, playerView.top, playerView.right, playerView.bottom)
                surfaceView?.invalidate()
                contentFrame?.invalidate()
                playerView.invalidate()
            } else {
                surfaceView?.requestLayout()
                contentFrame?.requestLayout()
                playerView.requestLayout()
            }
        }

        syncAndMeasure()
        playerView.post {
            syncAndMeasure()
        }
    }
}
