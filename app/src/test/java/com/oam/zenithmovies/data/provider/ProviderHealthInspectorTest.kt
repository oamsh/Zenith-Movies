package com.oam.zenithmovies.data.provider

import com.oam.zenithmovies.data.remoteconfig.RemoteDefaultServersConfig
import com.oam.zenithmovies.data.repository.StreamPreferencePolicy
import com.oam.zenithmovies.streaming.engine.StreamFastArbiter
import com.oam.zenithmovies.streaming.model.StreamItem
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class ProviderHealthInspectorTest {

    @After
    fun tearDown() {
        ProviderHealthInspector.resetForTest()
        ProviderCloudSupport.resetForTest()
        ProviderCloudSupport.allowInteractiveWafPrompt = true
    }

    @Test
    fun evaluateExtractedStreamsClassifiesHealthyDegradedAndOfflineAccurately() = runBlocking {
        val sample = StreamItem(
            url = "https://cdn.example/video.mp4",
            providerId = "freekz",
            providerName = "Freekz StreamHub",
            serverName = "StreamHub 1080p",
            qualityBadge = "1080p"
        )

        val healthy = ProviderHealthInspector.evaluateExtractedStreams(
            providerId = "freekz",
            streams = listOf(sample),
            timedOut = false,
            errorMessage = null
        ) {
            StreamFastArbiter.ProbeResult(sample, isHealthy = true, latencyMs = 145L)
        }
        assertEquals(ProviderHealthStatus.HEALTHY, healthy.status)
        assertEquals(1, healthy.streamCount)
        assertTrue(healthy.detail.contains("1 stream(s)"))
        assertTrue(healthy.detail.contains("CDN 145ms"))

        val degraded = ProviderHealthInspector.evaluateExtractedStreams(
            providerId = "freekz",
            streams = listOf(sample),
            timedOut = false,
            errorMessage = null
        ) {
            StreamFastArbiter.ProbeResult(sample, isHealthy = false, latencyMs = 3000L, failureReason = "HTTP 403")
        }
        assertEquals(ProviderHealthStatus.DEGRADED, degraded.status)
        assertEquals(1, degraded.streamCount)
        assertTrue(degraded.detail.contains("HTTP 403"))

        val offlineTimeout = ProviderHealthInspector.evaluateExtractedStreams(
            providerId = "vegamovies",
            streams = emptyList(),
            timedOut = true,
            errorMessage = null
        )
        assertEquals(ProviderHealthStatus.OFFLINE, offlineTimeout.status)
        assertEquals(0, offlineTimeout.streamCount)
        assertTrue(offlineTimeout.detail.contains("Timed out"))
    }

    @Test
    fun inspectAllProvidersStreamsReportsAndRestoresInteractiveWafFlag() = runBlocking {
        ProviderCloudSupport.allowInteractiveWafPrompt = true
        val streamed = Collections.synchronizedList(ArrayList<String>())
        ProviderHealthInspector.inspectionOverrideForTest = { id ->
            // Interactive WAF prompts must remain disabled during background inspection
            assertEquals(false, ProviderCloudSupport.allowInteractiveWafPrompt)
            ProviderHealthReport(
                providerId = id,
                status = if (id == "freekz") ProviderHealthStatus.HEALTHY else ProviderHealthStatus.DEGRADED,
                latencyMs = 120L,
                streamCount = 3,
                detail = "3 stream(s) • CDN 80ms"
            )
        }

        val allReports = ProviderHealthInspector.inspectAllProviders(
            providerIds = StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER
        ) { report ->
            streamed.add(report.providerId)
        }

        assertEquals(StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER.size, allReports.size)
        assertEquals(StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER.size, streamed.size)
        assertEquals(ProviderHealthStatus.HEALTHY, allReports["freekz"]?.status)
        assertTrue(ProviderCloudSupport.allowInteractiveWafPrompt)
    }

    @Test
    fun inspectSingleProviderReportsOfflineWhenDisabledRemotely() = runBlocking {
        ProviderCloudSupport.applyRemoteServerConfig(
            RemoteDefaultServersConfig(disabledProviders = setOf("castle"))
        )
        val report = ProviderHealthInspector.inspectSingleProvider("castle")
        assertEquals(ProviderHealthStatus.OFFLINE, report.status)
        assertTrue(report.detail.contains("Disabled", ignoreCase = true))
    }

    @Test
    fun classifyCloudflareGatedScraperMarksCfChallengedSearchAsDegraded() {
        val cfClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .header("cf-mitigated", "challenge")
                    .body(
                        "<html><title>Just a moment...</title></html>"
                            .toResponseBody("text/html; charset=utf-8".toMediaType())
                    )
                    .build()
            }
            .build()

        val report = ProviderHealthInspector.classifyCloudflareGatedScraper(
            providerId = "moviesmod",
            originUrl = "https://moviesmod.ceo/search/Inception/page/1/",
            startNs = System.nanoTime(),
            client = cfClient
        )
        assertEquals(ProviderHealthStatus.DEGRADED, report?.status)
        assertTrue(report?.detail?.contains("Cloudflare", ignoreCase = true) == true)
    }

    @Test
    fun movieBoxMobileBffRejectsPreviewAndTrapUrls() {
        assertTrue(MovieBoxMobileBff.isPreviewOrTrapClip("https://sbcdn5.hakunaymatata.com/preview/199/index.mpd", 900, 8888))
        assertTrue(MovieBoxMobileBff.isPreviewOrTrapClip("https://macdn.aoneroom.com/other/promo.mp4", 23, 8888))
        assertEquals(
            false,
            MovieBoxMobileBff.isPreviewOrTrapClip("https://bcdn6.hakunaymatata.com/resource/h265/full.mp4?sign=1", 2500, 2500)
        )
    }
}
