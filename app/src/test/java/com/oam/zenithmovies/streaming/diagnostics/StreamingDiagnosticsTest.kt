package com.oam.zenithmovies.streaming.diagnostics

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class StreamingDiagnosticsTest {

    @Before
    fun setUp() {
        StreamingDiagnostics.clearForTest()
    }

    @After
    fun tearDown() {
        StreamingDiagnostics.clearForTest()
    }

    @Test
    fun privacyRedactionStripsTokensCookiesPasswordsAndQueryStrings() {
        val secretUrl = "https://cdn-edge-1.example.com/videos/movie.mkv?token=SUPER_SECRET_TOKEN&sig=abc123&cookie=session=xyz"
        assertEquals("cdn-edge-1.example.com", StreamingDiagnostics.extractSafeHost(secretUrl))

        val rawError = "Failed opening $secretUrl with password=mySecretPass cookie=JSESSIONID=999"
        val sanitized = StreamingDiagnostics.sanitizeText(rawError)

        assertTrue(sanitized.contains("cdn-edge-1.example.com"))
        assertFalse(sanitized.contains("SUPER_SECRET_TOKEN"))
        assertFalse(sanitized.contains("abc123"))
        assertFalse(sanitized.contains("mySecretPass"))
        assertFalse(sanitized.contains("JSESSIONID"))
    }

    @Test
    fun scenarioComparisonAggregatesTestATestBAndTestCAccurately() {
        // Test A: Morning No-VPN
        StreamingDiagnostics.setScenarioTag(StreamingDiagnostics.TestScenarioTag.TEST_A_MORNING_NO_VPN)
        StreamingDiagnostics.setManualVpnStatus(StreamingDiagnostics.ManualVpnStatus.VPN_OFF)
        val sessionA = StreamingDiagnostics.startSession(
            providerId = "vegamovies",
            providerName = "VegaMovies",
            serverName = "CF Storage",
            streamUrl = "https://cdn-fast.r2.dev/movie.mkv?token=secretA",
            mediaType = "PROGRESSIVE",
            titleLabel = "Inception (1080p)",
            parallelStreamingEnabled = true
        )
        StreamingDiagnostics.recordHttpMetric(
            sessionId = sessionA,
            provider = "vegamovies/CF Storage",
            requestUrl = "https://cdn-fast.r2.dev/movie.mkv?token=secretA",
            resolvedIp = "104.18.10.1",
            ipFamily = "IPv4",
            dnsDurationMs = 14L,
            dnsSource = "doh:cloudflare",
            connectDurationMs = 28L,
            tlsDurationMs = 45L,
            ttfbMs = 70L,
            downloadDurationMs = 1000L,
            bytesDownloaded = 2_500_000L, // 20 Mbps
            httpStatusCode = 206,
            requestKind = "PROGRESSIVE_CHUNK"
        )
        StreamingDiagnostics.recordPlayerEvent(
            sessionId = sessionA,
            provider = "vegamovies/CF Storage",
            streamUrl = "https://cdn-fast.r2.dev/movie.mkv?token=secretA",
            eventType = "QUALITY_SWITCH_START",
            qualityLabel = "1080p",
            bufferLevelSec = 18.0,
            positionSec = 120.0
        )
        StreamingDiagnostics.recordPlayerEvent(
            sessionId = sessionA,
            provider = "vegamovies/CF Storage",
            streamUrl = "https://cdn-fast.r2.dev/movie.mkv?token=secretA",
            eventType = "QUALITY_SWITCH_SUCCESS",
            resolution = "1920x1080",
            bitrateBps = 6_000_000L,
            qualityLabel = "1080p",
            bufferLevelSec = 19.5,
            positionSec = 121.0
        )
        StreamingDiagnostics.endActiveSession()

        // Test B: Evening No-VPN
        StreamingDiagnostics.setScenarioTag(StreamingDiagnostics.TestScenarioTag.TEST_B_EVENING_NO_VPN)
        StreamingDiagnostics.setManualVpnStatus(StreamingDiagnostics.ManualVpnStatus.VPN_OFF)
        val sessionB = StreamingDiagnostics.startSession(
            providerId = "vegamovies",
            providerName = "VegaMovies",
            serverName = "CF Storage",
            streamUrl = "https://cdn-slow.r2.dev/movie.mkv?token=secretB",
            mediaType = "PROGRESSIVE",
            titleLabel = "Inception (1080p)",
            parallelStreamingEnabled = true
        )
        StreamingDiagnostics.recordHttpMetric(
            sessionId = sessionB,
            provider = "vegamovies/CF Storage",
            requestUrl = "https://cdn-slow.r2.dev/movie.mkv?token=secretB",
            resolvedIp = "172.64.20.2",
            ipFamily = "IPv4",
            dnsDurationMs = 85L,
            dnsSource = "doh:cloudflare",
            connectDurationMs = 160L,
            tlsDurationMs = 240L,
            ttfbMs = 520L,
            downloadDurationMs = 2000L,
            bytesDownloaded = 500_000L, // 2 Mbps
            httpStatusCode = 503,
            requestKind = "PROGRESSIVE_CHUNK",
            errorMessage = "HTTP 503"
        )
        StreamingDiagnostics.recordPlayerEvent(
            sessionId = sessionB,
            provider = "vegamovies/CF Storage",
            streamUrl = "https://cdn-slow.r2.dev/movie.mkv?token=secretB",
            eventType = "BUFFERING_START",
            bufferLevelSec = 0.2,
            positionSec = 150.0
        )
        StreamingDiagnostics.recordPlayerEvent(
            sessionId = sessionB,
            provider = "vegamovies/CF Storage",
            streamUrl = "https://cdn-slow.r2.dev/movie.mkv?token=secretB",
            eventType = "BUFFERING_END",
            bufferLevelSec = 3.1,
            positionSec = 150.0,
            bufferingDurationMs = 6400L
        )
        StreamingDiagnostics.endActiveSession()

        // Test C: Evening With VPN
        StreamingDiagnostics.setScenarioTag(StreamingDiagnostics.TestScenarioTag.TEST_C_EVENING_VPN)
        StreamingDiagnostics.setManualVpnStatus(StreamingDiagnostics.ManualVpnStatus.VPN_ON)
        val sessionC = StreamingDiagnostics.startSession(
            providerId = "vegamovies",
            providerName = "VegaMovies",
            serverName = "CF Storage",
            streamUrl = "https://cdn-fast.r2.dev/movie.mkv?token=secretC",
            mediaType = "PROGRESSIVE",
            titleLabel = "Inception (1080p)",
            parallelStreamingEnabled = true
        )
        StreamingDiagnostics.recordHttpMetric(
            sessionId = sessionC,
            provider = "vegamovies/CF Storage",
            requestUrl = "https://cdn-fast.r2.dev/movie.mkv?token=secretC",
            resolvedIp = "104.18.10.99",
            ipFamily = "IPv4",
            dnsDurationMs = 18L,
            dnsSource = "doh:cloudflare",
            connectDurationMs = 35L,
            tlsDurationMs = 50L,
            ttfbMs = 90L,
            downloadDurationMs = 1000L,
            bytesDownloaded = 2_000_000L, // 16 Mbps
            httpStatusCode = 206,
            requestKind = "PROGRESSIVE_CHUNK"
        )
        StreamingDiagnostics.endActiveSession()

        val payload = StreamingDiagnostics.buildExportPayload()
        assertEquals(3, payload.sessions.size)
        assertEquals(3, payload.scenarioComparison.size)

        val compA = payload.scenarioComparison.firstOrNull {
            it.scenarioTag == StreamingDiagnostics.TestScenarioTag.TEST_A_MORNING_NO_VPN.id
        }
        val compB = payload.scenarioComparison.firstOrNull {
            it.scenarioTag == StreamingDiagnostics.TestScenarioTag.TEST_B_EVENING_NO_VPN.id
        }
        val compC = payload.scenarioComparison.firstOrNull {
            it.scenarioTag == StreamingDiagnostics.TestScenarioTag.TEST_C_EVENING_VPN.id
        }

        assertNotNull(compA)
        assertNotNull(compB)
        assertNotNull(compC)

        assertEquals(70.0, compA!!.avgTtfbMs!!, 0.01)
        assertEquals(20.0, compA.avgThroughputMbps!!, 0.01)
        assertEquals(1, compA.qualitySwitchCount)
        assertEquals(1, compA.qualitySwitchSuccessCount)

        assertEquals(520.0, compB!!.avgTtfbMs!!, 0.01)
        assertEquals(2.0, compB.avgThroughputMbps!!, 0.01)
        assertEquals(1, compB.totalBufferingCount)
        assertEquals(6400L, compB.totalBufferingMs)
        assertEquals(1, compB.httpErrorCounts["503"])

        assertEquals(90.0, compC!!.avgTtfbMs!!, 0.01)
        assertEquals(16.0, compC.avgThroughputMbps!!, 0.01)

        val json = StreamingDiagnostics.exportJson()
        val csv = StreamingDiagnostics.exportCsv()
        assertFalse(json.contains("secretA"))
        assertFalse(json.contains("secretB"))
        assertFalse(json.contains("secretC"))
        assertTrue(csv.contains("scenario_tag"))
        assertTrue(csv.contains("test_b_evening_no_vpn"))
    }
}
