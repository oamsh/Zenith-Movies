package com.oam.zenithmovies.data.provider

import androidx.media3.common.MimeTypes
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigParseResult
import com.oam.zenithmovies.data.remoteconfig.RemoteUiConfigParser
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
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

class TflixEmbedProvidersTest {

    @After
    fun tearDown() {
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        VidyProvider.extractionOverrideForTest = null
        VidLinkProvider.extractionOverrideForTest = null
        VidFastProvider.extractionOverrideForTest = null
        StreamCacheManager.clear()
    }

    @Test
    fun vidyBuildsExpectedRoutesAndTagsStreams() {
        assertEquals(
            "https://www.vidy.st/movie/157336?autoplay=true&color=e50914&progress=0",
            VidyProvider.buildEmbedUrl(157336, isTv = false, season = 0, episode = 0)
        )
        assertEquals(
            "https://www.vidy.st/tv/1399/2/4?autoplay=true&color=e50914&episodeSelector=true&nextEpisode=true&progress=0",
            VidyProvider.buildEmbedUrl(1399, isTv = true, season = 2, episode = 4)
        )
        assertTrue(VidyProvider.isAllowedEmbedNavigation("https://www.vidy.st/movie/157336"))
        assertTrue(VidyProvider.isAllowedEmbedNavigation("https://vidy.st/tv/1399/1/1"))
        assertFalse(VidyProvider.isAllowedEmbedNavigation("https://evil-pop.example/ad"))

        val streams = VidyProvider.prioritizeAndFilterCapturedStreams(
            candidates = listOf(
                WebViewEmbedSniffer.CapturedStreamCandidate(
                    url = "https://cdn.vidy.example/hls/master.m3u8",
                    mediaType = StreamMediaType.HLS,
                    mimeType = MimeTypes.APPLICATION_M3U8,
                    headers = mapOf("Referer" to "https://www.vidy.st/"),
                    cookie = null,
                    qualityBadge = "4K",
                    orderIndex = 0
                )
            ),
            subtitles = emptyList(),
            title = "Interstellar"
        )
        assertEquals(1, streams.size)
        assertEquals("vidy", streams[0].providerId)
        assertEquals("Vidy", streams[0].providerName)
        assertEquals("Vidy 4K", streams[0].serverName)
    }

    @Test
    fun parseJsonMediaPayloadCapturesAllResolutionsFromLowToMaxAndSubtitles() {
        val jsonPayload = """
            {
              "sources": [
                {"url": "https://cdn.vidy.example/v/360.m3u8", "quality": "360p", "type": "hls"},
                {"url": "https://cdn.vidy.example/v/480.m3u8", "quality": "480p", "type": "hls"},
                {"url": "https://cdn.vidy.example/v/720.m3u8", "quality": "720p", "type": "hls"},
                {"url": "https://cdn.vidy.example/v/1080.m3u8", "quality": "1080p", "type": "hls"},
                {"url": "https://cdn.vidy.example/v/2160.m3u8", "quality": "4K", "type": "hls"}
              ],
              "subtitles": [
                {"url": "https://subs.vidy.example/en.vtt", "lang": "en", "label": "English"}
              ]
            }
        """.trimIndent()
        val (cands, subs) = WebViewEmbedSniffer.parseJsonMediaPayload(
            rawJson = jsonPayload,
            embedReferer = "https://www.vidy.st/movie/157336",
            fallbackOrigin = "https://www.vidy.st",
            fallbackUserAgent = "ZenithUA/1.0"
        )
        assertEquals(5, cands.size)
        assertEquals(1, subs.size)
        val streams = VidyProvider.prioritizeAndFilterCapturedStreams(cands, subs, "Interstellar")
        assertEquals(listOf("4K", "1080p", "720p", "480p", "360p"), streams.map { it.qualityBadge })
        assertEquals(1, streams[0].subtitles.size)
    }

    @Test
    fun webViewSnifferFiltersInitSegmentsAndAllowsMasterPlaylists() {
        assertNull(WebViewEmbedSniffer.classifyStreamUrl("https://cdn.vidy.example/hls/123/1080p/init.mp4"))
        assertNull(WebViewEmbedSniffer.classifyStreamUrl("https://emberwave.example/vd/abc/init-s1080p-v1-a1.mp4"))
        assertNotNull(WebViewEmbedSniffer.classifyStreamUrl("https://cdn.vidy.example/hls/123/master.m3u8"))
    }

    @Test
    fun remoteConfigOverridesEmbedProviderHostsAndFlags() {
        val json = """
            {
              "schemaVersion": 1,
              "configVersion": 12,
              "features": {
                "enableVidyFallback": false,
                "enableVidLinkFallback": true,
                "enableVidFastFallback": true
              },
              "servers": {
                "defaultMode": {
                  "providerUrls": {
                    "vidy": "https://mirror.vidy.example/",
                    "vidlink": "https://mirror.vidlink.example/",
                    "vidfast": "https://mirror.vidfast.example/"
                  },
                  "vidyAllowedHosts": ["mirror.vidy.example"],
                  "vidLinkAllowedHosts": ["mirror.vidlink.example"],
                  "vidFastAllowedHosts": ["mirror.vidfast.example"]
                }
              }
            }
        """.trimIndent()

        val res = RemoteUiConfigParser.parseAndValidate(json, installedVersionCode = 10)
        assertTrue(res is RemoteConfigParseResult.Valid)
        val cfg = (res as RemoteConfigParseResult.Valid).config

        assertFalse(cfg.features.enableVidyFallback)
        assertTrue(cfg.features.enableVidLinkFallback)
        assertTrue(cfg.features.enableVidFastFallback)

        ProviderCloudSupport.applyRemoteServerConfig(cfg.servers.defaultMode)
        assertTrue(VidyProvider.isAllowedEmbedNavigation("https://mirror.vidy.example/movie/1"))
        assertTrue(VidLinkProvider.isAllowedEmbedNavigation("https://mirror.vidlink.example/movie/1"))
        assertTrue(VidFastProvider.isAllowedEmbedNavigation("https://mirror.vidfast.example/movie/1"))
    }

    @Test
    fun multiProviderResolverFallsThroughToEmbedProvidersInOrder() = runBlocking {
        MultiProviderResolver.metadataResolverOverrideForTest = { id, title, isTv, s, e ->
            MultiProviderResolver.ResolvedMediaMeta(
                tmdbId = id,
                imdbId = "tt0816692",
                title = title,
                year = "2014",
                releaseDate = "2014-11-07",
                isTv = isTv,
                season = s,
                episode = e
            )
        }
        MultiProviderResolver.primaryExtractorOverrideForTest = { _, _, _, _, _, _, _ -> emptyList() }
        MultiProviderResolver.hdHubExtractorOverrideForTest = { _, _, _, _, _, _, _ -> emptyList() }
        MultiProviderResolver.moviesModExtractorOverrideForTest = { _, _, _, _, _, _, _ -> emptyList() }
        MultiProviderResolver.enabledProviderOrderOverrideForTest = listOf(
            "vidy", "vidlink", "vidfast"
        )

        VidyProvider.extractionOverrideForTest = { _, _, _, _, _ -> emptyList() }
        VidLinkProvider.extractionOverrideForTest = { _, _, _, _, _ ->
            listOf(
                StreamItem(
                    url = "https://cdn.vidlink.example/master.m3u8",
                    mediaType = StreamMediaType.HLS,
                    mimeType = MimeTypes.APPLICATION_M3U8,
                    title = "Interstellar",
                    providerId = "vidlink",
                    providerName = "VidLink",
                    serverName = "VidLink 1080p",
                    qualityBadge = "1080p"
                )
            )
        }
        var vidFastCalled = false
        VidFastProvider.extractionOverrideForTest = { _, _, _, _, _ ->
            vidFastCalled = true
            emptyList()
        }

        val resolved = MultiProviderResolver.resolveAllStreams(
            tmdbId = 157336,
            initialTitle = "Interstellar",
            isTv = false,
            season = 1,
            episode = 1,
            onFirstStream = {},
            onStreamsUpdated = {}
        )

        assertEquals(1, resolved.size)
        assertEquals("vidlink", resolved[0].providerId)
        assertFalse("Subsequent embed provider should stop once streams are found", vidFastCalled)
    }

    @Test
    fun smartHybridSubtitleFilterShowsProviderAndLocalByDefaultAndOnlineOnDemand() {
        val serverSub = SubtitleItem(
            url = "https://cdn.vidy.example/subs/en.vtt",
            language = "en",
            label = "English",
            source = SubtitleSource.SERVER
        )
        val localSub = SubtitleItem(
            url = "file:///cache/custom.srt",
            language = "en",
            label = "Custom Local",
            source = SubtitleSource.LOCAL
        )
        val openSub = SubtitleItem(
            url = "https://dl.opensubtitles.org/file/123",
            language = "en",
            label = "English • WEB-DL",
            source = SubtitleSource.OPENSUBTITLES
        )

        val defaultVisible = com.oam.zenithmovies.data.repository.SubtitleRepository.filterVisibleExternalSubtitles(
            streamSubtitles = listOf(serverSub),
            localSubtitles = listOf(localSub),
            onlineSubtitles = listOf(openSub),
            includeOnlineSubtitles = false
        )
        assertEquals(listOf(localSub, serverSub), defaultVisible)

        val emptyProviderDefault = com.oam.zenithmovies.data.repository.SubtitleRepository.filterVisibleExternalSubtitles(
            streamSubtitles = emptyList(),
            localSubtitles = emptyList(),
            onlineSubtitles = listOf(openSub),
            includeOnlineSubtitles = false
        )
        assertTrue("Provider with 0 subtitles should not expose third-party subs by default", emptyProviderDefault.isEmpty())

        val onDemandVisible = com.oam.zenithmovies.data.repository.SubtitleRepository.filterVisibleExternalSubtitles(
            streamSubtitles = listOf(serverSub),
            localSubtitles = listOf(localSub),
            onlineSubtitles = listOf(openSub),
            includeOnlineSubtitles = true
        )
        assertEquals(listOf(localSub, serverSub, openSub), onDemandVisible)
    }

    @Test
    fun subtitleSyncDelayAndQualityRankingWorkAccurately() {
        val vttWithBom = "\uFEFFWEBVTT\nX-TIMESTAMP-MAP=MPEGTS:900000,LOCAL:00:00:00.000\n\n" +
            "00:00:05.000 --> 00:00:08.000\nFirst line\n\n" +
            "00:00:10.000 --> 00:00:12.000\nSecond line\n"
        val cues = com.oam.zenithmovies.streaming.subtitles.SubtitleParser.parse(vttWithBom)
        assertEquals(2, cues.size)
        assertEquals("First line", cues[0].text)

        val delayedCue = com.oam.zenithmovies.streaming.subtitles.SubtitleParser.findActiveCue(
            cues,
            (9_000L - 2_000L).coerceAtLeast(0L)
        )
        assertEquals("First line", delayedCue?.text)

        val earlyCue = com.oam.zenithmovies.streaming.subtitles.SubtitleParser.findActiveCue(
            cues,
            (8_500L - (-2_000L)).coerceAtLeast(0L)
        )
        assertEquals("Second line", earlyCue?.text)

        val webScore = com.oam.zenithmovies.data.repository.SubtitleRepository.syncQualityScore(
            "Avengers.Endgame.2019.1080p.DSNP.WEB-DL.DDP5.1"
        )
        val camScore = com.oam.zenithmovies.data.repository.SubtitleRepository.syncQualityScore(
            "Avengers.Endgame.2019.720p.HDTC.x264"
        )
        assertTrue("WEB-DL should outrank HDTC", webScore > camScore)
    }

    @Test
    fun vidyMediaClientUsesSystemDnsWhenRequested() {
        val defaultClient = com.oam.zenithmovies.core.network.NetworkClient.createMediaOkHttpClient(
            headers = mapOf("Referer" to "https://www.vidy.st/")
        )
        val vidySystemDnsClient = com.oam.zenithmovies.core.network.NetworkClient.createMediaOkHttpClient(
            headers = mapOf("Referer" to "https://www.vidy.st/"),
            useSystemDns = true
        )
        assertEquals(com.oam.zenithmovies.core.network.AntiCensorshipDns, defaultClient.dns)
        assertEquals(okhttp3.Dns.SYSTEM, vidySystemDnsClient.dns)
        assertNull(WebViewEmbedSniffer.parseSubtitleCandidate("https://moon.goldenkite.top/vd/abc/thumbs/thumbs.vtt"))
        assertNotNull(WebViewEmbedSniffer.parseSubtitleCandidate("https://cdn.example/subs/en.vtt"))
    }
}
