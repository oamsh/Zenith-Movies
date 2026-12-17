package com.oam.zenithmovies.core.display

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DisplayRefreshPolicyTest {

    private val flagshipModes = listOf(
        DisplayModeCandidate(modeId = 1, width = 1080, height = 2400, refreshHz = 120f),
        DisplayModeCandidate(modeId = 2, width = 1080, height = 2400, refreshHz = 90f),
        DisplayModeCandidate(modeId = 3, width = 1080, height = 2400, refreshHz = 60f),
        DisplayModeCandidate(modeId = 4, width = 1080, height = 2400, refreshHz = 48f),
        DisplayModeCandidate(modeId = 5, width = 720, height = 1600, refreshHz = 60f)
    )

    @Test
    fun selectUiRefreshMode_capsTo60HzOnlyInPerformanceModeAndKeepsResolution() {
        assertNull(
            DisplayRefreshPolicy.selectUiRefreshMode(
                modes = flagshipModes,
                activeWidth = 1080,
                activeHeight = 2400,
                performanceMode = false
            )
        )

        val capped = DisplayRefreshPolicy.selectUiRefreshMode(
            modes = flagshipModes,
            activeWidth = 1080,
            activeHeight = 2400,
            performanceMode = true
        )
        assertEquals(3, capped?.modeId)
        assertEquals(60f, capped?.refreshHz ?: 0f, 0.01f)
    }

    @Test
    fun selectCinemaVideoMode_matches24fpsTo120HzNormallyAnd48HzInPerformanceMode() {
        val normal24 = DisplayRefreshPolicy.selectCinemaVideoMode(
            modes = flagshipModes,
            activeWidth = 1080,
            activeHeight = 2400,
            videoFps = 23.976f,
            performanceMode = false,
            cinemaMatchingEnabled = true
        )
        assertEquals(1, normal24?.modeId) // 120Hz = 5 * 24Hz

        val perf24 = DisplayRefreshPolicy.selectCinemaVideoMode(
            modes = flagshipModes,
            activeWidth = 1080,
            activeHeight = 2400,
            videoFps = 23.976f,
            performanceMode = true,
            cinemaMatchingEnabled = true
        )
        assertEquals(4, perf24?.modeId) // 48Hz = 2 * 24Hz, <= 65Hz power cap
    }

    @Test
    fun selectCinemaVideoMode_matches30fpsAndRespectsDisabledToggle() {
        val sixtyModes = listOf(
            DisplayModeCandidate(modeId = 10, width = 1080, height = 2400, refreshHz = 120f),
            DisplayModeCandidate(modeId = 11, width = 1080, height = 2400, refreshHz = 60f)
        )

        val normal30 = DisplayRefreshPolicy.selectCinemaVideoMode(
            modes = sixtyModes,
            activeWidth = 1080,
            activeHeight = 2400,
            videoFps = 29.97f,
            performanceMode = false,
            cinemaMatchingEnabled = true
        )
        assertEquals(10, normal30?.modeId) // 120Hz exact 4x multiple

        val disabledNormal = DisplayRefreshPolicy.selectCinemaVideoMode(
            modes = sixtyModes,
            activeWidth = 1080,
            activeHeight = 2400,
            videoFps = 29.97f,
            performanceMode = false,
            cinemaMatchingEnabled = false
        )
        assertNull(disabledNormal)

        val disabledPerf = DisplayRefreshPolicy.selectCinemaVideoMode(
            modes = sixtyModes,
            activeWidth = 1080,
            activeHeight = 2400,
            videoFps = 29.97f,
            performanceMode = true,
            cinemaMatchingEnabled = false
        )
        assertEquals(11, disabledPerf?.modeId) // Falls back to 60Hz Performance cap
    }
}
