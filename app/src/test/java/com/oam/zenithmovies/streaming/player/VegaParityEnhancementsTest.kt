package com.oam.zenithmovies.streaming.player

import androidx.media3.common.PlaybackException
import com.oam.zenithmovies.core.network.CookieSyncManager
import com.oam.zenithmovies.core.network.WafResolver
import com.oam.zenithmovies.data.provider.MultiProviderResolver
import com.oam.zenithmovies.data.repository.StreamPreferencePolicy
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VegaParityEnhancementsTest {

    @After
    fun tearDown() {
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        CookieSyncManager.clearAll()
        WafResolver.clearDismissCooldownsForTest()
    }

    @Test
    fun serverLabelFormatterDisambiguatesDuplicatesAndBuildsRichDetail() {
        val streams = listOf(
            StreamItem(
                url = "https://pixeldrain.dev/api/file/aaa.mkv",
                serverName = "Pixeldrain",
                providerId = "vegamovies",
                providerName = "VegaMovies",
                qualityBadge = "1080p",
                audioInfo = "Hindi + English",
                audioLanguages = listOf("hi", "en"),
                isMultiAudio = true,
                subtitles = listOf(SubtitleItem(url = "https://example.com/sub.vtt", language = "en"))
            ),
            StreamItem(
                url = "https://r2.cloudflarestorage.com/movie.mp4",
                serverName = "CF Storage",
                providerId = "hdhub4u",
                providerName = "HDHub4u",
                qualityBadge = "4K"
            ),
            StreamItem(
                url = "https://pixeldrain.dev/api/file/bbb.mkv",
                serverName = "Pixeldrain",
                providerId = "moviesmod",
                providerName = "MoviesMod",
                qualityBadge = "720p",
                audioInfo = "Hindi"
            )
        )

        val formatted = ServerLabelFormatter.formatLabels(streams)
        assertEquals(3, formatted.size)
        assertEquals("Pixeldrain 1", formatted[0].title)
        assertTrue(formatted[0].detail.contains("VegaMovies"))
        assertTrue(formatted[0].detail.contains("Dual-Audio"))
        assertTrue(formatted[0].detail.contains("pixeldrain.dev · MKV"))
        assertTrue(formatted[0].detail.contains("CC 1"))

        assertEquals("CF Storage", formatted[1].title)
        assertTrue(formatted[1].detail.contains("HDHub4u"))
        assertTrue(formatted[1].detail.contains("MP4"))

        assertEquals("Pixeldrain 2", formatted[2].title)
        assertTrue(formatted[2].detail.contains("MoviesMod"))
    }

    @Test
    fun playbackErrorClassifierFormatsSpecificTitlesAndReport() {
        val stream = StreamItem(
            url = "https://calm-worker.workers.dev/download",
            serverName = "CF Worker",
            providerId = "vegamovies",
            providerName = "VegaMovies",
            qualityBadge = "1080p"
        )

        val quota = PlaybackErrorClassifier.classify(
            error = PlaybackException("403", null, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS),
            fallbackMessage = "CF Worker hit download quota",
            stream = stream,
            httpStatus = 403
        )
        assertEquals("Server Quota Exhausted", quota.title)
        assertEquals("Media3 2004 · HTTP 403", quota.codeLabel)
        assertTrue(quota.copyReportText.contains("CF Worker"))

        val decode = PlaybackErrorClassifier.classify(
            error = PlaybackException("Decoder error", null, PlaybackException.ERROR_CODE_DECODING_FAILED),
            fallbackMessage = "Codec not supported",
            stream = stream
        )
        assertEquals("Video Decoding Failed", decode.title)
        assertFalse(decode.isNetworkError)

        val exhausted = PlaybackErrorClassifier.classify(
            error = null,
            fallbackMessage = "All mirrors timed out",
            stream = stream,
            isExhausted = true
        )
        assertEquals("All Servers Unavailable", exhausted.title)
    }

    @Test
    fun qualityFilterAndCustomProviderOrderRespectedByResolver() {
        val cam = StreamItem(
            url = "https://cdn.test/cam.mp4",
            title = "Movie HDCAM 480p",
            serverName = "CF Storage",
            providerId = "vegamovies",
            qualityBadge = "480p"
        )
        val hd = StreamItem(
            url = "https://cdn.test/720.mp4",
            title = "Movie WEB-DL",
            serverName = "Pixeldrain",
            providerId = "moviebox_web",
            qualityBadge = "720p"
        )
        val fhd = StreamItem(
            url = "https://cdn.test/1080.mp4",
            title = "Movie WEB-DL",
            serverName = "CF Storage",
            providerId = "vegamovies",
            qualityBadge = "1080p"
        )

        // Excluding CAM and 480p removes only `cam`
        val filtered = StreamPreferencePolicy.filterExcludedQualities(listOf(cam, hd, fhd), setOf("CAM", "480p"))
        assertEquals(listOf(hd, fhd), filtered)

        // Fallback prevents empty list if every available stream is excluded
        val fallbackOnlyCam = StreamPreferencePolicy.filterExcludedQualities(listOf(cam), setOf("480p", "CAM"))
        assertEquals(listOf(cam), fallbackOnlyCam)

        // Custom provider order promotes MovieBox ahead of VegaMovies inside sortStreams
        MultiProviderResolver.excludedQualitiesOverrideForTest = setOf("CAM", "480p")
        MultiProviderResolver.enabledProviderOrderOverrideForTest = listOf(
            "moviebox_web", "vegamovies", "hdhub4u", "moviesmod", "vidlink", "vidfast"
        )
        val sorted = MultiProviderResolver.sortStreams(listOf(cam, fhd, hd))
        assertEquals(2, sorted.size)
        assertEquals("moviebox_web", sorted.first().providerId)
    }

    @Test
    fun providerOrderSanitizeAndDisableSafetyChecksWork() {
        val moved = StreamPreferencePolicy.moveProvider(StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER, 3, 0)
        assertEquals("moviebox_web", moved.first())

        val effective = StreamPreferencePolicy.effectiveEnabledProviders(
            providerOrder = moved,
            disabledProviders = setOf("vegamovies", "vidfast")
        )
        assertEquals(
            listOf(
                "moviebox_web",
                "hdhub4u",
                "moviesmod",
                "freekz",
                "vidvault",
                "fmovies",
                "vegaplay",
                "zxcstream",
                "vidrift",
                "cinesrc",
                "bingeapi",
                "vidsrc_mov",
                "vidprime",
                "vidrock",
                "castle",
                "cinejoy",
                "movy",
                "netout",
                "bingr",
                "seven_movies",
                "arrow_tv",
                "dahmer_tv",
                "vidy",
                "vidlink"
            ),
            effective
        )
    }

    @Test
    fun cookieSyncManagerAndWafResolverCoalesceAndPersist() = runBlocking {
        CookieSyncManager.storeWafCookies("https://hdhub4u.tv/post", "cf_clearance=token_123; path_ok=1")
        val merged = CookieSyncManager.mergeCookieHeaders("https://sub.hdhub4u.tv/file", "HDB=yes; path_ok=override")
        assertNotNull(merged)
        assertTrue(merged!!.contains("cf_clearance=token_123"))
        assertTrue(merged.contains("HDB=yes"))
        assertTrue(merged.contains("path_ok=override"))

        val targetUrl = "https://moviesmod.example/post/1"
        val job1 = async { WafResolver.resolve(targetUrl) }
        val job2 = async { WafResolver.resolve(targetUrl) }
        delay(50)

        val active = WafResolver.activeChallenge.value
        assertNotNull(active)
        assertEquals("moviesmod.example", active!!.host)

        WafResolver.completeChallenge(
            active.id,
            WafResolver.WafResult(
                url = targetUrl,
                userAgent = "TestUA",
                cookies = "cf_clearance=cleared_999",
                html = "<html>ok</html>"
            )
        )

        val res1 = job1.await()
        val res2 = job2.await()
        assertEquals("cf_clearance=cleared_999", res1.cookies)
        assertEquals("cf_clearance=cleared_999", res2.cookies)
        assertNull(WafResolver.activeChallenge.value)
        assertEquals("cf_clearance=cleared_999", CookieSyncManager.getCookie(targetUrl))

        // Dismissal cooldown records cleanly
        val blockedUrl = "https://blocked.example/test"
        val cancelJob = async {
            runCatching { WafResolver.resolve(blockedUrl) }
        }
        delay(50)
        val ch2 = WafResolver.activeChallenge.value!!
        WafResolver.cancelChallenge(ch2.id)
        assertTrue(cancelJob.await().isFailure)
        assertTrue(WafResolver.isHostRecentlyDismissed(blockedUrl))
    }
}
