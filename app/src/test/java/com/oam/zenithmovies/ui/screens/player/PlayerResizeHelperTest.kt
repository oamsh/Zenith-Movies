package com.oam.zenithmovies.ui.screens.player

import androidx.media3.ui.AspectRatioFrameLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerResizeHelperTest {

    @Test
    fun nextResizeMode_cyclesFitFillZoomBackToFit() {
        val afterFit = PlayerResizeHelper.nextResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT)
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FILL, afterFit)

        val afterFill = PlayerResizeHelper.nextResizeMode(afterFit)
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, afterFill)

        val afterZoom = PlayerResizeHelper.nextResizeMode(afterFill)
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, afterZoom)

        // Unknown mode resets cleanly to Fit
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, PlayerResizeHelper.nextResizeMode(99))
    }

    @Test
    fun resizeModeLabel_returnsExpectedUserFacingLabels() {
        assertEquals("Fit", PlayerResizeHelper.resizeModeLabel(AspectRatioFrameLayout.RESIZE_MODE_FIT))
        assertEquals("Fill", PlayerResizeHelper.resizeModeLabel(AspectRatioFrameLayout.RESIZE_MODE_FILL))
        assertEquals("Zoom", PlayerResizeHelper.resizeModeLabel(AspectRatioFrameLayout.RESIZE_MODE_ZOOM))
        assertEquals("Fit", PlayerResizeHelper.resizeModeLabel(AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH))
    }

    @Test
    fun computeAspectRatio_handlesStandardAnamorphicAndInvalidDimensions() {
        assertEquals(16f / 9f, PlayerResizeHelper.computeAspectRatio(1920, 1080), 0.001f)
        assertEquals(2.4f, PlayerResizeHelper.computeAspectRatio(1920, 800), 0.001f)
        // Anamorphic pixel aspect ratio
        assertEquals(16f / 9f, PlayerResizeHelper.computeAspectRatio(1440, 1080, 4f / 3f), 0.001f)
        // Invalid pixel aspect falls back to 1f
        assertEquals(1.5f, PlayerResizeHelper.computeAspectRatio(1500, 1000, Float.NaN), 0.001f)
        assertEquals(1.5f, PlayerResizeHelper.computeAspectRatio(1500, 1000, -1f), 0.001f)
        // Missing video dimensions yield 0f
        assertEquals(0f, PlayerResizeHelper.computeAspectRatio(0, 1080), 0.0001f)
        assertEquals(0f, PlayerResizeHelper.computeAspectRatio(1920, 0), 0.0001f)
    }
}
