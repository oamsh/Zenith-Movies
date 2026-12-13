package com.oam.zenithmovies.streaming.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.oam.zenithmovies.core.network.RemoteSourceFailures
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingResilienceAndParallelTest {

    @Test
    fun parallelDataSourceParsesContentRangeAndValidatesChunkRanges() {
        val headers = mapOf("Content-Range" to listOf("bytes 1048576-3145727/104857600"))
        val parsed = ParallelDataSource.parseContentRange(headers)
        assertNotNull(parsed)
        assertEquals(1048576L, parsed!![0])
        assertEquals(3145727L, parsed[1])
        assertEquals(104857600L, parsed[2])

        assertTrue(ParallelDataSource.isChunkRange(headers, 1048576L, 3145728L, 104857600L))
        assertFalse(ParallelDataSource.isChunkRange(headers, 0L, 3145728L, 104857600L))
        assertFalse(ParallelDataSource.isChunkRange(headers, 1048576L, 3145728L, 999999L))

        val acceptRangesOnly = mapOf("Accept-Ranges" to listOf("bytes"))
        assertTrue(ParallelDataSource.supportsRanges(acceptRangesOnly, 0L, 1000L))
        assertFalse(ParallelDataSource.supportsRanges(acceptRangesOnly, 500L, 1000L))
        assertNull(ParallelDataSource.parseContentRange(mapOf("Content-Range" to listOf("bytes */100"))))
    }

    @Test
    fun chainedMatroskaDataSourceAppliesBytePatchesCleanly() {
        val buf = byteArrayOf(0x00, 0x11, 0x4D, 0x9B.toByte(), 0x74, 0x55, 0x66)
        val replacement = byteArrayOf(0x1C, 0x53, 0xBB.toByte(), 0x6B)
        ChainedMatroskaDataSource.applyPatch(
            buffer = buf,
            bufferOffset = 0,
            bytesRead = buf.size,
            absoluteReadOffset = 0L,
            patchOffset = 1L,
            replacement = replacement
        )
        assertArrayEquals(
            byteArrayOf(0x00, 0x1C, 0x53, 0xBB.toByte(), 0x6B, 0x55, 0x66),
            buf
        )

        assertTrue(ChainedMatroskaDataSource.isMatroska("https://cdn.example.com/movie.mkv"))
        assertTrue(
            ChainedMatroskaDataSource.isMatroska(
                "https://cdn.example.com/dl?response-content-disposition=attachment%3Bfilename%3D%22movie.mkv%22"
            )
        )
        assertFalse(ChainedMatroskaDataSource.isMatroska("https://cdn.example.com/movie.mp4"))
    }

    @Test
    fun seamlessSwitchPolicyEvaluatesHotSwapEligibilityReadinessAndDecoderFallback() {
        RemoteSourceFailures.clearForTest()

        val url1080 = "https://pixeldrain.dev/api/file/high1080?download"
        val url720 = "https://pixeldrain.dev/api/file/mid720?download"

        assertTrue(
            SeamlessSwitchPolicy.canUseDualPlayerHotSwap(
                isMainPlayerReady = true,
                currentUrl = url1080,
                targetUrl = url720,
                isBuffering = false,
                isCurrentErrored = false
            )
        )
        assertFalse(
            SeamlessSwitchPolicy.canUseDualPlayerHotSwap(
                isMainPlayerReady = false,
                currentUrl = url1080,
                targetUrl = url720,
                isBuffering = false,
                isCurrentErrored = false
            )
        )
        assertFalse(
            SeamlessSwitchPolicy.canUseDualPlayerHotSwap(
                isMainPlayerReady = true,
                currentUrl = url1080,
                targetUrl = url720,
                isBuffering = true,
                isCurrentErrored = false
            )
        )
        assertFalse(
            SeamlessSwitchPolicy.canUseDualPlayerHotSwap(
                isMainPlayerReady = true,
                currentUrl = url1080,
                targetUrl = url1080,
                isBuffering = false,
                isCurrentErrored = false
            )
        )

        RemoteSourceFailures.recordHostUnreachable("https://dead.example.com/720p.mkv")
        assertFalse(
            SeamlessSwitchPolicy.canUseDualPlayerHotSwap(
                isMainPlayerReady = true,
                currentUrl = url1080,
                targetUrl = "https://dead.example.com/720p.mkv",
                isBuffering = false,
                isCurrentErrored = false
            )
        )
        RemoteSourceFailures.clearForTest()

        assertEquals(45_000L, SeamlessSwitchPolicy.computeInitialStagingPositionMs(45_000L, 120_000L))
        assertEquals(98_000L, SeamlessSwitchPolicy.computeInitialStagingPositionMs(99_500L, 100_000L))
        assertEquals(0L, SeamlessSwitchPolicy.computeInitialStagingPositionMs(-100L, 0L))

        assertFalse(SeamlessSwitchPolicy.isStagingBufferedReady(Player.STATE_BUFFERING, 12_000L, 10_000L, 120_000L))
        assertFalse(SeamlessSwitchPolicy.isStagingBufferedReady(Player.STATE_READY, 10_400L, 10_000L, 120_000L))
        assertTrue(SeamlessSwitchPolicy.isStagingBufferedReady(Player.STATE_READY, 10_650L, 10_000L, 120_000L))
        assertTrue(SeamlessSwitchPolicy.isStagingBufferedReady(Player.STATE_READY, 99_600L, 99_400L, 100_000L))

        assertTrue(
            SeamlessSwitchPolicy.shouldFallbackToSinglePlayer(
                PlaybackException("decoder init", null, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)
            )
        )
        assertTrue(
            SeamlessSwitchPolicy.shouldFallbackToSinglePlayer(
                PlaybackException("decoding", null, PlaybackException.ERROR_CODE_DECODING_FAILED)
            )
        )
        assertFalse(
            SeamlessSwitchPolicy.shouldFallbackToSinglePlayer(
                PlaybackException("network", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
            )
        )
    }
}
