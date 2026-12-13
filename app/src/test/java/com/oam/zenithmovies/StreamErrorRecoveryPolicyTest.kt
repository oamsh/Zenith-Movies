package com.oam.zenithmovies

import com.oam.zenithmovies.streaming.player.StreamErrorRecoveryPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamErrorRecoveryPolicyTest {

    @Test
    fun fatalHttpCodesDoNotRetry() {
        for (code in listOf(404, 410, 451)) {
            assertEquals(
                StreamErrorRecoveryPolicy.NO_RETRY,
                StreamErrorRecoveryPolicy.getRetryDelayMs(
                    httpStatusCode = code,
                    errorCount = 1,
                    hasPlaybackStarted = true
                )
            )
        }
    }

    @Test
    fun transientServerAndRateLimitErrorsRetryWithBackoffUpToMax() {
        for (code in listOf(408, 429, 500, 502, 503, 504, 522)) {
            assertEquals(600L, StreamErrorRecoveryPolicy.getRetryDelayMs(code, 1, true))
            assertEquals(1400L, StreamErrorRecoveryPolicy.getRetryDelayMs(code, 2, true))
            assertEquals(2500L, StreamErrorRecoveryPolicy.getRetryDelayMs(code, 3, true))
            assertEquals(4000L, StreamErrorRecoveryPolicy.getRetryDelayMs(code, 4, true))
            assertEquals(StreamErrorRecoveryPolicy.NO_RETRY, StreamErrorRecoveryPolicy.getRetryDelayMs(code, 5, true))
        }
    }

    @Test
    fun authErrorsFailFastOnStartupButAllowSingleRetryMidPlayback() {
        assertEquals(StreamErrorRecoveryPolicy.NO_RETRY, StreamErrorRecoveryPolicy.getRetryDelayMs(403, 1, false))
        assertEquals(750L, StreamErrorRecoveryPolicy.getRetryDelayMs(403, 1, true))
        assertEquals(StreamErrorRecoveryPolicy.NO_RETRY, StreamErrorRecoveryPolicy.getRetryDelayMs(403, 2, true))
    }

    @Test
    fun nonHttpIoErrorsRetryFourTimesBeforeGivingUp() {
        assertEquals(400L, StreamErrorRecoveryPolicy.getRetryDelayMs(null, 1, false))
        assertEquals(1000L, StreamErrorRecoveryPolicy.getRetryDelayMs(null, 2, true))
        assertEquals(2000L, StreamErrorRecoveryPolicy.getRetryDelayMs(null, 3, true))
        assertEquals(3500L, StreamErrorRecoveryPolicy.getRetryDelayMs(null, 4, true))
        assertEquals(StreamErrorRecoveryPolicy.NO_RETRY, StreamErrorRecoveryPolicy.getRetryDelayMs(null, 5, true))
    }

    @Test
    fun midPlaybackRecoveryOnlyTriggersAfterPlaybackStartedForRecoverableIoWithinLimit() {
        assertFalse(StreamErrorRecoveryPolicy.canAttemptMidPlaybackRecovery(false, true, 0))
        assertFalse(StreamErrorRecoveryPolicy.canAttemptMidPlaybackRecovery(true, false, 0))
        assertTrue(StreamErrorRecoveryPolicy.canAttemptMidPlaybackRecovery(true, true, 0))
        assertTrue(StreamErrorRecoveryPolicy.canAttemptMidPlaybackRecovery(true, true, 1))
        assertFalse(StreamErrorRecoveryPolicy.canAttemptMidPlaybackRecovery(true, true, 2))
    }

    @Test
    fun containerParsingErrorsAreExcludedFromIoRetryEvenUnderCode2000() {
        assertTrue(
            StreamErrorRecoveryPolicy.isContainerParsingDetail(
                errorCode = 2000,
                details = listOf("java.lang.IllegalStateException", "No valid varint length mask found")
            )
        )
        assertTrue(
            StreamErrorRecoveryPolicy.isContainerParsingDetail(
                errorCode = 2000,
                details = listOf("androidx.media3.common.ParserException: Invalid header")
            )
        )
        assertTrue(
            StreamErrorRecoveryPolicy.isContainerParsingDetail(
                errorCode = 3001,
                details = emptyList()
            )
        )
        assertFalse(
            StreamErrorRecoveryPolicy.isContainerParsingDetail(
                errorCode = 2001,
                details = listOf("java.net.SocketTimeoutException: Read timed out")
            )
        )
    }

    @Test
    fun midPlaybackFailoverRestrictedToRecoverableIoErrors() {
        assertTrue(StreamErrorRecoveryPolicy.canFailoverToAnotherServer(hasPlaybackStarted = false, isRecoverableIoError = false))
        assertTrue(StreamErrorRecoveryPolicy.canFailoverToAnotherServer(hasPlaybackStarted = true, isRecoverableIoError = true))
        assertFalse(StreamErrorRecoveryPolicy.canFailoverToAnotherServer(hasPlaybackStarted = true, isRecoverableIoError = false))
    }

    @Test
    fun linkRefreshOnlyTriggersMidPlaybackForRemoteRecoverableIoErrors() {
        assertTrue(
            StreamErrorRecoveryPolicy.shouldAttemptLinkRefresh(
                hasPlaybackStarted = true,
                isRecoverableIoError = true,
                isContainerParsingError = false,
                providerId = "vegamovies"
            )
        )
        assertFalse(
            StreamErrorRecoveryPolicy.shouldAttemptLinkRefresh(
                hasPlaybackStarted = false,
                isRecoverableIoError = true,
                isContainerParsingError = false,
                providerId = "vegamovies"
            )
        )
        assertFalse(
            StreamErrorRecoveryPolicy.shouldAttemptLinkRefresh(
                hasPlaybackStarted = true,
                isRecoverableIoError = true,
                isContainerParsingError = true,
                providerId = "vegamovies"
            )
        )
        assertFalse(
            StreamErrorRecoveryPolicy.shouldAttemptLinkRefresh(
                hasPlaybackStarted = true,
                isRecoverableIoError = true,
                isContainerParsingError = false,
                providerId = "local"
            )
        )
    }

    @Test
    fun accessDeniedAtStartupTriggersLinkRefreshAndDiversifiesFailoverHost() {
        assertTrue(StreamErrorRecoveryPolicy.isAccessDenied(httpStatusCode = 403, deniedStatusCode = null))
        assertTrue(StreamErrorRecoveryPolicy.isAccessDenied(httpStatusCode = 401, deniedStatusCode = null))
        assertTrue(StreamErrorRecoveryPolicy.isAccessDenied(httpStatusCode = null, deniedStatusCode = 403))
        assertFalse(StreamErrorRecoveryPolicy.isAccessDenied(httpStatusCode = 503, deniedStatusCode = null))

        // HTTP 403 on an expired cached stream MUST trigger link refresh even at 00:00 startup
        assertTrue(
            StreamErrorRecoveryPolicy.shouldAttemptLinkRefresh(
                hasPlaybackStarted = false,
                isRecoverableIoError = true,
                isContainerParsingError = false,
                providerId = "vegamovies",
                isAccessDenied = true
            )
        )

        // Failover prefers a different host than the already-failed CDN host
        val nextUrl = StreamErrorRecoveryPolicy.selectNextFailoverCandidateUrl(
            availableUrls = listOf(
                "https://bad-cdn.example.com/a.mp4" to "CF Storage",
                "https://bad-cdn.example.com/b.mp4" to "CF Mirror",
                "https://pixeldrain.com/api/file/123" to "Pixeldrain",
                "https://good-host.example.com/video.mkv" to "V-Cloud"
            ),
            failedUrls = setOf("https://bad-cdn.example.com/a.mp4")
        )
        assertEquals("https://pixeldrain.com/api/file/123", nextUrl)

        val sameQualityUrl = StreamErrorRecoveryPolicy.selectNextFailoverCandidateUrl(
            availableUrls = listOf(
                "https://bad-cdn.example.com/1080p-a.mkv" to "CF Storage",
                "https://slow-mirror.example.com/1080p-b.mkv" to "CF Mirror",
                "https://good-720p.example.com/720p.mkv" to "CF Storage",
                "https://good-1080p.example.com/1080p-c.mkv" to "Pixeldrain"
            ),
            failedUrls = setOf("https://bad-cdn.example.com/1080p-a.mkv"),
            urlQualities = mapOf(
                "https://bad-cdn.example.com/1080p-a.mkv" to "1080p",
                "https://slow-mirror.example.com/1080p-b.mkv" to "1080p",
                "https://good-720p.example.com/720p.mkv" to "720p",
                "https://good-1080p.example.com/1080p-c.mkv" to "1080p"
            ),
            preferredQualityBadge = "1080p"
        )
        assertEquals("https://good-1080p.example.com/1080p-c.mkv", sameQualityUrl)
    }

    @Test
    fun failedRefreshNeverReselectsSameDeadCfWorkerUrlAndPicksHealthyAlternate() {
        val deadCfWorkerUrl = "https://pixel.rohitkiskk.workers.dev/download/apocalypse-4k.mkv"
        val healthy4kCfStorage = "https://546c8ffdbedbf139564599cac30e9eca.r2.cloudflarestorage.com/apocalypse-4k.mkv"
        val healthy1080Pixeldrain = "https://pixeldrain.dev/api/file/apoc1080?download"

        val alternate = StreamErrorRecoveryPolicy.selectAlternateUrlForFailedRefresh(
            failedUrl = deadCfWorkerUrl,
            candidateUrls = listOf(
                deadCfWorkerUrl to "CF Worker",
                healthy1080Pixeldrain to "Pixeldrain",
                healthy4kCfStorage to "CF Storage"
            ),
            failedUrls = emptySet(),
            urlQualities = mapOf(
                deadCfWorkerUrl to "4K",
                healthy1080Pixeldrain to "1080p",
                healthy4kCfStorage to "4K"
            ),
            preferredQualityBadge = "4K"
        )
        assertEquals(healthy4kCfStorage, alternate)

        val noOtherCandidate = StreamErrorRecoveryPolicy.selectAlternateUrlForFailedRefresh(
            failedUrl = deadCfWorkerUrl,
            candidateUrls = listOf(deadCfWorkerUrl to "CF Worker"),
            failedUrls = emptySet(),
            urlQualities = mapOf(deadCfWorkerUrl to "4K"),
            preferredQualityBadge = "4K"
        )
        assertEquals(null, noOtherCandidate)
    }

    @Test
    fun staticCfWorkerQuotaErrorsSkipLinkRefreshAndFailoverImmediately() {
        val staticWorkerUrl = "https://purple-fire-deb1.maxifi91007948.workers.dev/abc::def/123/movie.mkv"
        val r2SignedUrl = "https://t3.r2.cloudflarestorage.com/hub/movie.mkv"

        assertTrue(StreamErrorRecoveryPolicy.isStaticWorkerQuotaStream("CF Worker", staticWorkerUrl))
        assertTrue(StreamErrorRecoveryPolicy.isStaticWorkerQuotaStream("ResumeCloud", "https://resume-worker.workers.dev/ep1.mkv"))
        assertFalse(StreamErrorRecoveryPolicy.isStaticWorkerQuotaStream("CF Worker", r2SignedUrl))
        assertFalse(StreamErrorRecoveryPolicy.isStaticWorkerQuotaStream("CF Storage", r2SignedUrl))

        // Static CF Worker links never trigger "Refreshing CF Worker link..." on 403 or mid-playback IO error
        assertFalse(
            StreamErrorRecoveryPolicy.shouldAttemptLinkRefresh(
                hasPlaybackStarted = false,
                isRecoverableIoError = true,
                isContainerParsingError = false,
                providerId = "hdhub4u",
                isAccessDenied = true,
                serverName = "CF Worker",
                streamUrl = staticWorkerUrl
            )
        )
        assertFalse(
            StreamErrorRecoveryPolicy.shouldAttemptLinkRefresh(
                hasPlaybackStarted = true,
                isRecoverableIoError = true,
                isContainerParsingError = false,
                providerId = "moviesdrive",
                isAccessDenied = true,
                serverName = "CF Worker",
                streamUrl = staticWorkerUrl
            )
        )

        // Expiring non-worker servers still refresh on 403 at startup
        assertTrue(
            StreamErrorRecoveryPolicy.shouldAttemptLinkRefresh(
                hasPlaybackStarted = false,
                isRecoverableIoError = true,
                isContainerParsingError = false,
                providerId = "moviebox_web",
                isAccessDenied = true,
                serverName = "MovieBox Web",
                streamUrl = "https://bcdnw.hakunaymatata.com/resource/signed.mp4"
            )
        )

        // Failover avoids other CF Worker mirrors when healthy non-worker mirrors exist
        val nextHealthy = StreamErrorRecoveryPolicy.selectNextFailoverCandidateUrl(
            availableUrls = listOf(
                staticWorkerUrl to "CF Worker",
                "https://files.other.workers.dev/other-4k.mkv" to "CF Worker",
                "https://pixeldrain.dev/api/file/apoc4k?download" to "Pixeldrain"
            ),
            failedUrls = setOf(staticWorkerUrl),
            urlQualities = mapOf(
                staticWorkerUrl to "4K",
                "https://files.other.workers.dev/other-4k.mkv" to "4K",
                "https://pixeldrain.dev/api/file/apoc4k?download" to "4K"
            ),
            preferredQualityBadge = "4K"
        )
        assertEquals("https://pixeldrain.dev/api/file/apoc4k?download", nextHealthy)
    }
}
