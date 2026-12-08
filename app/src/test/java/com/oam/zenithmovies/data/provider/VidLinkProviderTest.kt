package com.oam.zenithmovies.data.provider

import androidx.media3.common.MimeTypes
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VidLinkProviderTest {

    @After
    fun tearDown() {
        VidLinkProvider.extractionOverrideForTest = null
        StreamCacheManager.clear()
    }

    @Test
    fun buildEmbedUrlFormatsMoviesAndSeriesCorrectly() {
        assertEquals(
            "https://vidlink.pro/movie/786892?autoplay=true",
            VidLinkProvider.buildEmbedUrl(tmdbId = 786892, isTv = false, season = 0, episode = 0)
        )
        assertEquals(
            "https://vidlink.pro/tv/1399/2/5?autoplay=true",
            VidLinkProvider.buildEmbedUrl(tmdbId = 1399, isTv = true, season = 2, episode = 5)
        )
        assertEquals(
            "https://vidlink.pro/tv/1399/1/1?autoplay=true",
            VidLinkProvider.buildEmbedUrl(tmdbId = 1399, isTv = true, season = 0, episode = -3)
        )
    }

    @Test
    fun navigationAndBlockingGuardsStopAdsRedirectsAndDetectChallenges() {
        assertTrue(VidLinkProvider.isAllowedEmbedNavigation("https://vidlink.pro/movie/786892"))
        assertTrue(VidLinkProvider.isAllowedEmbedNavigation("https://cdn.vidlink.pro/player"))
        assertFalse(VidLinkProvider.isAllowedEmbedNavigation("https://evil-popup.example/offer"))
        assertFalse(VidLinkProvider.isAllowedEmbedNavigation("intent://open#Intent"))

        assertTrue(VidLinkProvider.isBlockedAdOrTrackerUrl("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
        assertTrue(VidLinkProvider.isBlockedAdOrTrackerUrl("https://static.adsterra.com/banner.js"))
        assertFalse(VidLinkProvider.isBlockedAdOrTrackerUrl("https://cdn.streamhost.example/hls/master.m3u8"))

        assertTrue(VidLinkProvider.isBotChallengeUrl("https://challenges.cloudflare.com/turnstile/v0/api.js"))
        assertTrue(VidLinkProvider.isBotChallengeUrl("https://hcaptcha.com/1/api.js"))
        assertFalse(VidLinkProvider.isBotChallengeUrl("https://vidlink.pro/movie/786892"))
    }

    @Test
    fun classifyStreamUrlAcceptsManifestsAndDirectMediaWhileRejectingSegmentsAndAssets() {
        val hls = VidLinkProvider.classifyStreamUrl("https://edge1.streamcdn.example/hls/master.m3u8?token=abc")
        assertEquals(StreamMediaType.HLS to MimeTypes.APPLICATION_M3U8, hls)

        val proxyHls = VidLinkProvider.classifyStreamUrl("https://proxy.example/getm3u8?id=786892")
        assertEquals(StreamMediaType.HLS to MimeTypes.APPLICATION_M3U8, proxyHls)

        val mp4 = VidLinkProvider.classifyStreamUrl("https://edge1.streamcdn.example/video/movie_1080p.mp4?sig=xyz")
        assertEquals(StreamMediaType.PROGRESSIVE to MimeTypes.VIDEO_MP4, mp4)

        val mpd = VidLinkProvider.classifyStreamUrl("https://edge1.streamcdn.example/dash/manifest.mpd")
        assertEquals(StreamMediaType.DASH to MimeTypes.APPLICATION_MPD, mpd)

        // Segments, scripts, subtitles, blobs, thumbnails, and audio-only must be rejected
        assertNull(VidLinkProvider.classifyStreamUrl("https://edge1.streamcdn.example/hls/seg-001.ts?token=abc"))
        assertNull(VidLinkProvider.classifyStreamUrl("https://edge1.streamcdn.example/hls/chunk.m4s"))
        assertNull(VidLinkProvider.classifyStreamUrl("https://edge1.streamcdn.example/subs/english.vtt"))
        assertNull(VidLinkProvider.classifyStreamUrl("https://edge1.streamcdn.example/hls/audio-only/a1.m3u8"))
        assertNull(VidLinkProvider.classifyStreamUrl("https://edge1.streamcdn.example/thumbs/sprite.jpg"))
        assertNull(VidLinkProvider.classifyStreamUrl("blob:https://vidlink.pro/1234-5678"))
        assertNull(VidLinkProvider.classifyStreamUrl("https://edge1.streamcdn.example/app.js?m3u8=1"))
    }

    @Test
    fun parseSubtitleCandidateExtractsLanguageAndMimeType() {
        val vtt = VidLinkProvider.parseSubtitleCandidate("https://subs.example/sub.vtt?lang=hi&label=Hindi")
        assertNotNull(vtt)
        assertEquals(MimeTypes.TEXT_VTT, vtt!!.mimeType)
        assertEquals("hi", vtt.language)
        assertEquals("Hindi", vtt.label)

        val srt = VidLinkProvider.parseSubtitleCandidate("https://subs.example/tracks/movie.en.srt")
        assertNotNull(srt)
        assertEquals(MimeTypes.APPLICATION_SUBRIP, srt!!.mimeType)
        assertEquals("en", srt.language)
        assertEquals("English", srt.label)

        assertNull(VidLinkProvider.parseSubtitleCandidate("https://edge1.streamcdn.example/master.m3u8"))
    }

    @Test
    fun extractSafePlaybackHeadersStripsInternalHeadersAndDerivesOrigin() {
        val headers = VidLinkProvider.extractSafePlaybackHeaders(
            rawHeaders = mapOf(
                "Host" to "cdn.example",
                "Sec-Fetch-Mode" to "cors",
                "Connection" to "keep-alive",
                "Referer" to "https://vidlink.pro/movie/786892",
                "Authorization" to "Bearer tok123",
                "Cookie" to "secret=1"
            ),
            embedReferer = "https://vidlink.pro/movie/786892",
            fallbackUserAgent = "TestAgent/1.0"
        )

        assertEquals("https://vidlink.pro/movie/786892", headers["Referer"])
        assertEquals("https://vidlink.pro", headers["Origin"])
        assertEquals("TestAgent/1.0", headers["User-Agent"])
        assertEquals("Bearer tok123", headers["Authorization"])
        assertFalse(headers.containsKey("Host"))
        assertFalse(headers.containsKey("Sec-Fetch-Mode"))
        assertFalse(headers.containsKey("Cookie"))
    }

    @Test
    fun prioritizeAndFilterCapturedStreamsPrefersMasterPlaylistAndAttachesSubtitles() {
        val candidates = listOf(
            WebViewEmbedSniffer.CapturedStreamCandidate(
                url = "https://cdn1.example/hls/720p/index.m3u8",
                mediaType = StreamMediaType.HLS,
                mimeType = MimeTypes.APPLICATION_M3U8,
                headers = mapOf("Referer" to "https://vidlink.pro/"),
                cookie = null,
                qualityBadge = "720p",
                orderIndex = 0
            ),
            WebViewEmbedSniffer.CapturedStreamCandidate(
                url = "https://cdn1.example/hls/master.m3u8",
                mediaType = StreamMediaType.HLS,
                mimeType = MimeTypes.APPLICATION_M3U8,
                headers = mapOf("Referer" to "https://vidlink.pro/"),
                cookie = "session=ok",
                qualityBadge = "Auto",
                orderIndex = 1
            ),
            WebViewEmbedSniffer.CapturedStreamCandidate(
                url = "https://cdn2.example/video/1080p.mp4",
                mediaType = StreamMediaType.PROGRESSIVE,
                mimeType = MimeTypes.VIDEO_MP4,
                headers = mapOf("Referer" to "https://vidlink.pro/"),
                cookie = null,
                qualityBadge = "1080p",
                orderIndex = 2
            )
        )
        val subs = listOf(
            SubtitleItem(
                url = "https://subs.example/en.vtt",
                language = "en",
                label = "English",
                mimeType = MimeTypes.TEXT_VTT,
                source = SubtitleSource.SERVER
            ),
            SubtitleItem(
                url = "https://subs.example/en.vtt",
                language = "en",
                label = "English",
                mimeType = MimeTypes.TEXT_VTT,
                source = SubtitleSource.SERVER
            )
        )

        val result = VidLinkProvider.prioritizeAndFilterCapturedStreams(candidates, subs, "Furiosa")
        // Redundant same-host 720p sub-playlist filtered out because cdn1 has master.m3u8
        assertEquals(2, result.size)
        assertEquals("https://cdn1.example/hls/master.m3u8", result[0].url)
        assertEquals("vidlink", result[0].providerId)
        assertEquals("VidLink", result[0].providerName)
        assertEquals("VidLink Stream", result[0].serverName)
        assertEquals(StreamMediaType.HLS, result[0].mediaType)
        assertEquals("session=ok", result[0].cookie)
        assertFalse(result[0].isDirectFile)
        assertEquals(1, result[0].subtitles.size)

        assertEquals("https://cdn2.example/video/1080p.mp4", result[1].url)
        assertTrue(result[1].isDirectFile)
    }

    @Test
    fun multiProviderResolverVidLinkFallbackCachesAndEmitsStreams() = runBlocking {
        val mockStream = StreamItem(
            url = "https://cdn.example/hls/master.m3u8",
            headers = mapOf("Referer" to "https://vidlink.pro/", "Origin" to "https://vidlink.pro"),
            mediaType = StreamMediaType.HLS,
            mimeType = MimeTypes.APPLICATION_M3U8,
            title = "Test Movie",
            providerId = "vidlink",
            providerName = "VidLink",
            serverName = "VidLink Stream",
            qualityBadge = "Auto"
        )
        VidLinkProvider.extractionOverrideForTest = { _, _, _, _, _ -> listOf(mockStream) }

        val emitted = mutableListOf<StreamItem>()
        val resolved = MultiProviderResolver.resolveVidLinkFallback(
            tmdbId = 786892,
            title = "Furiosa",
            isTv = false,
            season = 1,
            episode = 1,
            onStreamFound = { emitted.add(it) }
        )

        assertEquals(1, resolved.size)
        assertEquals(1, emitted.size)
        assertEquals(mockStream.url, resolved.first().url)
        val cached = StreamCacheManager.get(786892, isTv = false, season = 1, episode = 1)
        assertNotNull(cached)
        assertEquals(mockStream.url, cached!!.first().url)
    }
}
