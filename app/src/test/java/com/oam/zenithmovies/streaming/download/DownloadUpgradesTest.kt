package com.oam.zenithmovies.streaming.download

import com.oam.zenithmovies.data.provider.StreamCacheManager
import com.oam.zenithmovies.streaming.model.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadUpgradesTest {

    @Test
    fun downloadNetworkPolicy_enforcesWifiAndOfflineRules() {
        assertEquals(
            DownloadNetworkStatus.WAIT_INTERNET,
            DownloadNetworkPolicy.evaluate(hasValidatedInternet = false, isUnmeteredOrWifi = true, wifiOnlyEnabled = false)
        )
        assertEquals(
            DownloadNetworkStatus.WAIT_WIFI,
            DownloadNetworkPolicy.evaluate(hasValidatedInternet = true, isUnmeteredOrWifi = false, wifiOnlyEnabled = true)
        )
        assertEquals(
            DownloadNetworkStatus.OK,
            DownloadNetworkPolicy.evaluate(hasValidatedInternet = true, isUnmeteredOrWifi = false, wifiOnlyEnabled = false)
        )
        assertEquals(
            DownloadNetworkStatus.OK,
            DownloadNetworkPolicy.evaluate(hasValidatedInternet = true, isUnmeteredOrWifi = true, wifiOnlyEnabled = true)
        )
    }

    @Test
    fun hlsResumableJobState_roundTripPreservesCompletedSegmentsAndAudioUri() {
        val original = HlsResumableJobState(
            jobId = "inception_1080p",
            manifestUrl = "https://cdn.example.com/master.m3u8",
            videoPlaylistUri = "https://cdn.example.com/1080p/index.m3u8",
            audioPlaylistUri = "https://cdn.example.com/audio/hin.m3u8",
            totalVideoSegments = 500,
            totalAudioSegments = 500,
            completedVideoIndices = setOf(0, 1, 2, 10, 499),
            completedAudioIndices = setOf(0, 3, 7),
            videoBytesDownloaded = 48_000_000L,
            audioBytesDownloaded = 2_400_000L
        )

        val restored = HlsResumableJobState.fromJson(original.toJson())
        assertNotNull(restored)
        assertEquals(original.jobId, restored!!.jobId)
        assertEquals(original.videoPlaylistUri, restored.videoPlaylistUri)
        assertEquals(original.audioPlaylistUri, restored.audioPlaylistUri)
        assertEquals(500, restored.totalVideoSegments)
        assertEquals(setOf(0, 1, 2, 10, 499), restored.completedVideoIndices)
        assertEquals(setOf(0, 3, 7), restored.completedAudioIndices)
        assertEquals(48_000_000L, restored.videoBytesDownloaded)
    }

    @Test
    fun streamSizeProber_parsesContentRangeAndScalesSampleSegments() {
        assertEquals(1_450_123_456L, StreamSizeProber.parseContentRangeTotal("bytes 0-0/1450123456"))
        assertEquals(-1L, StreamSizeProber.parseContentRangeTotal("bytes 0-0/*"))
        assertEquals(-1L, StreamSizeProber.parseContentRangeTotal(null))

        assertEquals(listOf(0, 100), StreamSizeProber.selectSampleIndices(200))
        assertEquals(listOf(0), StreamSizeProber.selectSampleIndices(1))
        assertTrue(StreamSizeProber.selectSampleIndices(0).isEmpty())

        // Avg sample = 1.5 MB * 200 segments = 300 MB
        val estFromSamples = StreamSizeProber.estimateFromSegmentSamples(
            sampleSizes = listOf(1_000_000L, 2_000_000L),
            totalSegments = 200,
            bandwidthBps = 2_000_000L,
            totalDurationSec = 1000.0
        )
        assertEquals(300_000_000L, estFromSamples)

        // Bandwidth fallback when no segment sample is available: 4 Mbps * 3600s / 8 = 1.8 GB
        val estBw = StreamSizeProber.estimateFromSegmentSamples(
            sampleSizes = emptyList(),
            totalSegments = 100,
            bandwidthBps = 4_000_000L,
            totalDurationSec = 3600.0
        )
        assertEquals(1_800_000_000L, estBw)
    }

    @Test
    fun downloadMetadataManager_infersMovieVsSeries() {
        assertEquals("movie", DownloadMetadataManager.inferMediaType("Fight Club 1080p"))
        assertEquals("tv", DownloadMetadataManager.inferMediaType("Breaking Bad (S2:E4)"))
        assertEquals("tv", DownloadMetadataManager.inferMediaType("Stranger Things S04E09"))
        assertEquals("tv", DownloadMetadataManager.inferMediaType("Custom Title", explicitMediaType = "series"))
    }

    @Test
    fun streamCacheManager_storesAndInvalidatesProviderLinkStreams() {
        StreamCacheManager.clear()
        val link = "https://provider.example.com/movie/123"
        val streams = listOf(
            StreamItem(url = "https://cdn.example.com/video.mp4", title = "Movie", qualityBadge = "1080p")
        )
        StreamCacheManager.putProviderStreams("vega", link, streams)
        val cached = StreamCacheManager.getProviderStreams("vega", link)
        assertNotNull(cached)
        assertEquals(1, cached!!.size)

        StreamCacheManager.invalidateProviderStreams("vega", link)
        assertNull(StreamCacheManager.getProviderStreams("vega", link))
    }
}
