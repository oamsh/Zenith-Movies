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
}
