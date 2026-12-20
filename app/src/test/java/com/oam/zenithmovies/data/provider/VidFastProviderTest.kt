package com.oam.zenithmovies.data.provider

import androidx.media3.common.MimeTypes
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VidFastProviderTest {

    @After
    fun tearDown() {
        VidFastProvider.extractionOverrideForTest = null
        VidLinkProvider.extractionOverrideForTest = null
        StreamCacheManager.clear()
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
    }

    @Test
    fun buildEmbedUrlUsesVidFastVcRoutesAndAutoPlayParam() {
        assertEquals(
            "https://vidfast.vc/movie/786892?autoPlay=true",
            VidFastProvider.buildEmbedUrl(tmdbId = 786892, isTv = false, season = 0, episode = 0)
        )
        assertEquals(
            "https://vidfast.vc/tv/1399/1/2?autoPlay=true",
            VidFastProvider.buildEmbedUrl(tmdbId = 1399, isTv = true, season = 1, episode = 2)
        )
        assertEquals(
            "https://vidfast.vc/tv/1399/1/1?autoPlay=true",
            VidFastProvider.buildEmbedUrl(tmdbId = 1399, isTv = true, season = -1, episode = 0)
        )
    }

    @Test
    fun navigationGuardAllowsVidFastMirrorsAndBlocksExternalRedirects() {
        assertTrue(VidFastProvider.isAllowedEmbedNavigation("https://vidfast.vc/movie/786892"))
        assertTrue(VidFastProvider.isAllowedEmbedNavigation("https://vidfast.pro/tv/1399/1/1"))
        assertTrue(VidFastProvider.isAllowedEmbedNavigation("https://vidfast.to/movie/550"))
        assertTrue(VidFastProvider.isAllowedEmbedNavigation("https://cdn.vidfast.vc/player"))
        assertFalse(VidFastProvider.isAllowedEmbedNavigation("https://ad-redirect.example/pop"))
        assertFalse(VidFastProvider.isAllowedEmbedNavigation("market://details?id=bad"))
    }

    @Test
    fun extractSafePlaybackHeadersUsesVidFastDefaults() {
        val headers = VidFastProvider.extractSafePlaybackHeaders(
            rawHeaders = mapOf("Host" to "cdn.example", "Sec-Fetch-Dest" to "empty"),
            embedReferer = "https://vidfast.vc/movie/786892?autoPlay=true",
            fallbackUserAgent = "TestUA/2.0"
        )
        assertEquals("https://vidfast.vc/movie/786892?autoPlay=true", headers["Referer"])
        assertEquals("https://vidfast.vc", headers["Origin"])
        assertEquals("TestUA/2.0", headers["User-Agent"])
        assertFalse(headers.containsKey("Host"))
        assertFalse(headers.containsKey("Sec-Fetch-Dest"))
    }

    @Test
    fun prioritizeAndFilterCapturedStreamsTagsVidFastServerAndPreservesSubtitles() {
        val candidates = listOf(
            WebViewEmbedSniffer.CapturedStreamCandidate(
                url = "https://edge.fastcdn.example/hls/master.m3u8",
                mediaType = StreamMediaType.HLS,
                mimeType = MimeTypes.APPLICATION_M3U8,
                headers = mapOf("Referer" to "https://vidfast.vc/", "Origin" to "https://vidfast.vc"),
                cookie = null,
                qualityBadge = "Auto",
                orderIndex = 0
            )
        )
        val subs = listOf(
            SubtitleItem(
                url = "https://subs.fastcdn.example/eng.vtt",
                language = "en",
                label = "English",
                mimeType = MimeTypes.TEXT_VTT,
                source = SubtitleSource.SERVER
            )
        )

        val streams = VidFastProvider.prioritizeAndFilterCapturedStreams(candidates, subs, "Dune")
        assertEquals(1, streams.size)
        assertEquals("vidfast", streams[0].providerId)
        assertEquals("VidFast", streams[0].providerName)
        assertEquals("VidFast Stream", streams[0].serverName)
        assertEquals(StreamMediaType.HLS, streams[0].mediaType)
        assertFalse(streams[0].isDirectFile)
        assertEquals(1, streams[0].subtitles.size)
    }

    @Test
    fun multiProviderResolverVidFastFallbackCachesAndEmitsStreams() = runBlocking {
        val mockStream = StreamItem(
            url = "https://edge.fastcdn.example/hls/master.m3u8",
            headers = mapOf("Referer" to "https://vidfast.vc/", "Origin" to "https://vidfast.vc"),
            mediaType = StreamMediaType.HLS,
            mimeType = MimeTypes.APPLICATION_M3U8,
            title = "Furiosa",
            providerId = "vidfast",
            providerName = "VidFast",
            serverName = "VidFast Stream",
            qualityBadge = "Auto"
        )
        VidFastProvider.extractionOverrideForTest = { _, _, _, _, _ -> listOf(mockStream) }

        val emitted = mutableListOf<StreamItem>()
        val resolved = MultiProviderResolver.resolveVidFastFallback(
            tmdbId = 786892,
            title = "Furiosa",
            isTv = false,
            season = 1,
            episode = 1,
            onStreamFound = { emitted.add(it) }
        )

        assertEquals(1, resolved.size)
        assertEquals(1, emitted.size)
        assertEquals("vidfast", resolved.first().providerId)
        val cached = StreamCacheManager.get(786892, isTv = false, season = 1, episode = 1)
        assertNotNull(cached)
        assertEquals(mockStream.url, cached!!.first().url)
    }

    @Test
    fun sortStreamsRanksDirectCloudServersAboveVidLinkAndVidFast() {
        val cfStorage = StreamItem(
            url = "https://cdn.example/direct.mkv",
            providerId = "vegamovies",
            providerName = "VegaMovies",
            serverName = "CF Storage",
            qualityBadge = "1080p",
            isDirectFile = true
        )
        val vidLink = StreamItem(
            url = "https://vidlink.cdn/master.m3u8",
            providerId = "vidlink",
            providerName = "VidLink",
            serverName = "VidLink Stream",
            mediaType = StreamMediaType.HLS
        )
        val vidFast = StreamItem(
            url = "https://vidfast.cdn/master.m3u8",
            providerId = "vidfast",
            providerName = "VidFast",
            serverName = "VidFast Stream",
            mediaType = StreamMediaType.HLS
        )
        val gdrive = StreamItem(
            url = "https://gdrive.example/dl.mkv",
            providerId = "vegamovies",
            providerName = "VegaMovies",
            serverName = "GDrive (download only)",
            isDirectFile = true
        )

        val sorted = MultiProviderResolver.sortStreams(listOf(gdrive, vidFast, cfStorage, vidLink))
        assertEquals(listOf("CF Storage", "VidFast Stream", "VidLink Stream", "GDrive (download only)"), sorted.map { it.serverName })
    }

    @Test
    fun ensureBackgroundEmbedServersEmitsOnlyAvailableServersAndPreservesTier1Cache() = runBlocking {
        MultiProviderResolver.enabledProviderOrderOverrideForTest = listOf("vidlink", "vidfast")
        val tier1 = StreamItem(
            url = "https://vega.example/tier1.mkv",
            providerId = "vegamovies",
            providerName = "VegaMovies",
            serverName = "CF Storage",
            isDirectFile = true
        )
        StreamCacheManager.put(900101, isTv = false, season = 1, episode = 1, streams = listOf(tier1))

        val vidLinkStream = StreamItem(
            url = "https://vidlink.cdn/900101/master.m3u8",
            providerId = "vidlink",
            providerName = "VidLink",
            serverName = "VidLink Stream",
            mediaType = StreamMediaType.HLS
        )
        VidLinkProvider.extractionOverrideForTest = { _, _, _, _, _ -> listOf(vidLinkStream) }
        VidFastProvider.extractionOverrideForTest = { _, _, _, _, _ -> emptyList() }

        val updateDeferred = async {
            withTimeoutOrNull(3_000L) {
                MultiProviderResolver.backgroundStreamUpdates.first {
                    it.tmdbId == 900101 && !it.isTv
                }
            }
        }
        // Give collector a moment to subscribe cleanly before triggering backgroundSharedFlow emit
        kotlinx.coroutines.delay(50L)

        MultiProviderResolver.ensureBackgroundEmbedServers(
            tmdbId = 900101,
            title = "Movie Present Only On VidLink",
            isTv = false,
            season = 1,
            episode = 1,
            existingStreams = listOf(tier1)
        )

        val emitted = updateDeferred.await()
        assertNotNull(emitted)
        assertEquals(listOf("vidlink"), emitted!!.streams.map { it.providerId })

        // Wait briefly for VidFast empty probe to finish so cache state is settled
        kotlinx.coroutines.delay(100L)
        val cachedUrls = StreamCacheManager.get(900101, isTv = false, season = 1, episode = 1).orEmpty().map { it.url }
        assertTrue(cachedUrls.contains(tier1.url))
        assertTrue(cachedUrls.contains(vidLinkStream.url))
        assertEquals(2, cachedUrls.size)
    }

    @Test
    fun ensureBackgroundEmbedServersEmitsBothVidLinkAndVidFastWhenBothPresent() = runBlocking {
        MultiProviderResolver.enabledProviderOrderOverrideForTest = listOf("vidlink", "vidfast")
        val vidLinkStream = StreamItem(
            url = "https://vidlink.cdn/900202/master.m3u8",
            providerId = "vidlink",
            providerName = "VidLink",
            serverName = "VidLink Stream",
            mediaType = StreamMediaType.HLS
        )
        val vidFastStream = StreamItem(
            url = "https://vidfast.cdn/900202/master.m3u8",
            providerId = "vidfast",
            providerName = "VidFast",
            serverName = "VidFast Stream",
            mediaType = StreamMediaType.HLS
        )
        VidLinkProvider.extractionOverrideForTest = { _, _, _, _, _ -> listOf(vidLinkStream) }
        VidFastProvider.extractionOverrideForTest = { _, _, _, _, _ -> listOf(vidFastStream) }

        val updatesDeferred = async {
            withTimeoutOrNull(3_000L) {
                MultiProviderResolver.backgroundStreamUpdates
                    .take(2)
                    .toList()
            }
        }
        kotlinx.coroutines.delay(50L)

        MultiProviderResolver.ensureBackgroundEmbedServers(
            tmdbId = 900202,
            title = "Series Ep On Both",
            isTv = true,
            season = 2,
            episode = 3
        )

        val updates = updatesDeferred.await().orEmpty().filter { it.tmdbId == 900202 }
        val emittedIds = updates.flatMap { u -> u.streams.map { it.providerId } }.toSet()
        assertEquals(setOf("vidlink", "vidfast"), emittedIds)
    }
}
