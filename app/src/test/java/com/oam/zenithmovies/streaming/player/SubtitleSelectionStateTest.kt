package com.oam.zenithmovies.streaming.player

import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleSelectionStateTest {

    @Test
    fun externalSubtitleRemainsSelectedWhenExoTextRendererIsDisabled() {
        val tracks = listOf(
            NativePlayerEngine.SubtitleTrackInfo(
                index = 0,
                label = "Chinese - mandar",
                language = "zh",
                isSelected = false,
                externalSubtitle = SubtitleItem(
                    url = "https://subs.example/zh.vtt",
                    language = "zh",
                    label = "Chinese - mandar",
                    source = SubtitleSource.SERVER
                ),
                sourceOrigin = SubtitleSource.SERVER
            ),
            NativePlayerEngine.SubtitleTrackInfo(
                index = 1,
                label = "Danish - danish",
                language = "da",
                isSelected = false,
                externalSubtitle = SubtitleItem(
                    url = "https://subs.example/da.vtt",
                    language = "da",
                    label = "Danish - danish",
                    source = SubtitleSource.SERVER
                ),
                sourceOrigin = SubtitleSource.SERVER
            ),
            NativePlayerEngine.SubtitleTrackInfo(
                index = 2,
                label = "English - englis",
                language = "en",
                isSelected = true,
                externalSubtitle = SubtitleItem(
                    url = "https://subs.example/en.vtt",
                    language = "en",
                    label = "English - englis",
                    source = SubtitleSource.SERVER
                ),
                sourceOrigin = SubtitleSource.SERVER
            )
        )

        val resolved = NativePlayerEngine.resolveActiveSubtitleIndex(
            subtitleList = tracks,
            isTextDisabled = true,
            hasActiveExternalSubtitle = true
        )

        assertEquals(2, resolved)
    }

    @Test
    fun disabledSubtitlesResolveToMinusOneWhenNoExternalSubtitleActive() {
        val tracks = listOf(
            NativePlayerEngine.SubtitleTrackInfo(
                index = 0,
                label = "English",
                language = "en",
                isSelected = true,
                groupIndex = 1,
                trackIndexInGroup = 0,
                sourceOrigin = SubtitleSource.EMBEDDED
            )
        )

        val resolved = NativePlayerEngine.resolveActiveSubtitleIndex(
            subtitleList = tracks,
            isTextDisabled = true,
            hasActiveExternalSubtitle = false
        )

        assertEquals(-1, resolved)
    }

    @Test
    fun embeddedSubtitleRemainsSelectedWhenExoTextRendererEnabled() {
        val tracks = listOf(
            NativePlayerEngine.SubtitleTrackInfo(
                index = 0,
                label = "Spanish",
                language = "es",
                isSelected = false,
                groupIndex = 1,
                trackIndexInGroup = 0,
                sourceOrigin = SubtitleSource.EMBEDDED
            ),
            NativePlayerEngine.SubtitleTrackInfo(
                index = 1,
                label = "English",
                language = "en",
                isSelected = true,
                groupIndex = 1,
                trackIndexInGroup = 1,
                sourceOrigin = SubtitleSource.EMBEDDED
            )
        )

        val resolved = NativePlayerEngine.resolveActiveSubtitleIndex(
            subtitleList = tracks,
            isTextDisabled = false,
            hasActiveExternalSubtitle = false
        )

        assertEquals(1, resolved)
    }
}
