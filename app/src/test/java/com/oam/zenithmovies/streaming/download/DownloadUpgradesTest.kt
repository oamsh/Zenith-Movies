package com.oam.zenithmovies.streaming.download

import com.oam.zenithmovies.data.provider.MultiProviderResolver
import com.oam.zenithmovies.data.provider.StreamCacheManager
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class DownloadUpgradesTest {

    @After
    fun tearDown() {
        StreamSizeProber.probeClientOverrideForTest = null
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        StreamCacheManager.clear()
    }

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

    @Test
    fun streamSizeProber_flagsDeadHttpStatusesAndHtmlAsUnreachable() = runBlocking {
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.contains("/quota-403") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(403).message("Forbidden")
                        .body("""{"error":"quota exceeded"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    url.contains("/html-trap") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("<html>blocked</html>".toResponseBody("text/html".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
                        .header("Content-Range", "bytes 0-0/1500000000")
                        .body("x".toResponseBody("video/x-matroska".toMediaType()))
                        .build()
                }
            }
            .build()
        StreamSizeProber.probeClientOverrideForTest = mockClient

        val quotaRes = StreamSizeProber.probeProgressiveSize("https://cdn.mock/quota-403.mkv")
        assertFalse(quotaRes.isReachableMedia)
        assertEquals(403, quotaRes.httpStatus)

        val htmlRes = StreamSizeProber.probeProgressiveSize("https://cdn.mock/html-trap.mkv")
        assertFalse(htmlRes.isReachableMedia)

        val okRes = StreamSizeProber.probeProgressiveSize("https://cdn.mock/healthy.mkv")
        assertTrue(okRes.isReachableMedia)
        assertTrue(okRes.isExact)
        assertEquals(1_500_000_000L, okRes.bytes)
    }

    @Test
    fun downloadManagerHelper_extractsCodecHostAndFallbackMirrors() {
        val streams = listOf(
            StreamItem(
                url = "https://worker.workers.dev/movie.1080p.mkv",
                mediaType = StreamMediaType.PROGRESSIVE,
                title = "Inception 2010 1080p x264 [3.1 GB]",
                providerId = "hdhub4u",
                providerName = "HDHub4u",
                serverName = "CF Worker",
                qualityBadge = "1080p",
                audioInfo = "Hindi + English",
                isDirectFile = true
            ),
            StreamItem(
                url = "https://cdn.r2.dev/movie.1080p.hevc.mkv",
                mediaType = StreamMediaType.PROGRESSIVE,
                title = "Inception 2010 1080p 10bit HEVC [2.3 GB]",
                providerId = "hdhub4u",
                providerName = "HDHub4u",
                serverName = "CF Storage",
                qualityBadge = "1080p",
                audioInfo = "Hindi + English",
                isDirectFile = true
            )
        )

        val sources = DownloadManagerHelper.resolveDownloadSources(
            stream = streams.first(),
            durationMs = 120L * 60_000L,
            detectedQualities = emptyList(),
            allStreams = streams
        )
        assertEquals(1, sources.size)
        val src = sources.first()
        assertEquals("HDHub4u · Multi-Audio Releases", src.name)
        assertEquals(2, src.qualities.size)
        // CF Storage ranks ahead of CF Worker
        val primary = src.qualities.first()
        assertEquals("https://cdn.r2.dev/movie.1080p.hevc.mkv", primary.downloadUrl)
        assertEquals("10bit HEVC", primary.codecLabel)
        assertEquals("CF Storage", primary.hostLabel)
        assertEquals(listOf("https://worker.workers.dev/movie.1080p.mkv"), primary.fallbackUrls)
    }

    @Test
    fun multiProviderResolver_downloadPrimaryCachesHdhubAndFallbackExcludesIt() = runBlocking {
        StreamCacheManager.clear()
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        val callCount = AtomicInteger(0)

        MultiProviderResolver.hdHubExtractorOverrideForTest = { _, title, _, _, _, _, _ ->
            callCount.incrementAndGet()
            listOf(
                StreamItem(
                    url = "https://hdhub.mock/inception.1080p.mkv",
                    mediaType = StreamMediaType.PROGRESSIVE,
                    title = "$title 1080p HEVC",
                    providerId = "hdhub4u",
                    providerName = "HDHub4u",
                    serverName = "CF Storage",
                    qualityBadge = "1080p",
                    isDirectFile = true
                )
            )
        }

        val first = MultiProviderResolver.resolveDownloadPrimaryHdhub4u(
            tmdbId = 27205,
            initialTitle = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            imdbId = "tt1375666",
            releaseYear = "2010"
        )
        assertEquals(1, first.size)
        assertEquals("hdhub4u", first.first().providerId)
        assertEquals(1, callCount.get())

        // Second invocation hits StreamCacheManager downloadPrimaryCache without re-extracting
        val second = MultiProviderResolver.resolveDownloadPrimaryHdhub4u(
            tmdbId = 27205,
            initialTitle = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            imdbId = "tt1375666",
            releaseYear = "2010"
        )
        assertEquals(1, second.size)
        assertEquals(1, callCount.get())

        val fallback = MultiProviderResolver.resolveDownloadFallback(
            tmdbId = 27205,
            initialTitle = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            existingStreams = listOf(
                first.first(),
                StreamItem(
                    url = "https://moviebox.mock/inception.mp4",
                    mediaType = StreamMediaType.PROGRESSIVE,
                    title = "Inception",
                    providerId = "moviebox_web",
                    providerName = "MovieBox Web",
                    serverName = "Original Audio 1080p",
                    qualityBadge = "1080p",
                    isDirectFile = true
                )
            )
        )
        assertEquals(1, fallback.size)
        assertEquals("moviebox_web", fallback.first().providerId)
    }

    @Test
    fun `InternalStorageHelper computeStatsFromRaw accurately calculates consumed and available storage`() {
        val total = 128_000_000_000L
        val available = 96_000_000_000L
        val zenithBytes = 8_000_000_000L

        val stats = InternalStorageHelper.computeStatsFromRaw(
            totalBytes = total,
            availableBytes = available,
            zenithDownloadsBytes = zenithBytes
        )

        assertEquals(total, stats.totalBytes)
        assertEquals(available, stats.availableBytes)
        assertEquals(32_000_000_000L, stats.consumedBytes)
        assertEquals(zenithBytes, stats.zenithDownloadsBytes)
        assertEquals(24_000_000_000L, stats.otherConsumedBytes)
        assertEquals(25, stats.usedPercent)
        assertEquals(stats.totalBytes, stats.consumedBytes + stats.availableBytes)
    }

    @Test
    fun `InternalStorageHelper computeStatsFromRaw clamps boundary edge cases safely`() {
        val statsClamped = InternalStorageHelper.computeStatsFromRaw(
            totalBytes = 10_000_000_000L,
            availableBytes = 12_000_000_000L, // > total should clamp
            zenithDownloadsBytes = 5_000_000_000L // > consumed(0) should clamp
        )

        assertEquals(10_000_000_000L, statsClamped.totalBytes)
        assertEquals(10_000_000_000L, statsClamped.availableBytes)
        assertEquals(0L, statsClamped.consumedBytes)
        assertEquals(0L, statsClamped.zenithDownloadsBytes)
        assertEquals(0L, statsClamped.otherConsumedBytes)
        assertEquals(0, statsClamped.usedPercent)

        val statsZero = InternalStorageHelper.computeStatsFromRaw(0L, 0L, 0L)
        assertEquals(0L, statsZero.totalBytes)
        assertEquals(0, statsZero.usedPercent)
    }

    @Test
    fun `InternalStorageHelper formatSiStorageBytes formats decimal units consistently`() {
        assertEquals("0 B", InternalStorageHelper.formatSiStorageBytes(0L))
        assertEquals("512 B", InternalStorageHelper.formatSiStorageBytes(512L))
        assertEquals("512 KB", InternalStorageHelper.formatSiStorageBytes(512_000L))
        assertEquals("256 MB", InternalStorageHelper.formatSiStorageBytes(256_000_000L))
        assertEquals("7.1 GB", InternalStorageHelper.formatSiStorageBytes(7_100_000_000L))
        assertEquals("128 GB", InternalStorageHelper.formatSiStorageBytes(128_000_000_000L))
        assertEquals("1.25 TB", InternalStorageHelper.formatSiStorageBytes(1_250_000_000_000L))
    }

    @Test
    fun `InternalStorageHelper computeDistinctFolderBytes deduplicates overlapping folders`() {
        val root = java.nio.file.Files.createTempDirectory("zenith_storage_test").toFile()
        try {
            val movie = java.io.File(root, "movie.mp4").apply { writeBytes(ByteArray(2048)) }
            val subDir = java.io.File(root, "sub").apply { mkdirs() }
            java.io.File(subDir, "part.bin").apply { writeBytes(ByteArray(1024)) }
            val missing = java.io.File(root, "does_not_exist")

            val total = InternalStorageHelper.computeDistinctFolderBytes(listOf(root, subDir, root, missing))
            assertEquals(3072L, total)
            assertTrue(movie.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
