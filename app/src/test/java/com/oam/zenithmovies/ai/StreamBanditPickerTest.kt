package com.oam.zenithmovies.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamBanditPickerTest {

    @Test
    fun `buildArmId normalizes quality badges and whitespace cleanly`() {
        val armA = StreamBanditMath.buildArmId("vegamovies", "CF Storage [1080p]")
        val armB = StreamBanditMath.buildArmId("VegaMovies", "  CF Storage 720p ")
        assertEquals(armA, armB)
        assertEquals("vegamovies|cf storage", armA)
    }

    @Test
    fun `faster startup yields higher reward and positive arbiter bonus`() {
        val fastReward = StreamBanditMath.computeStartupReward(550L)
        val slowReward = StreamBanditMath.computeStartupReward(8_000L)
        assertTrue(fastReward > slowReward)

        val now = 1_750_000_000_000L
        val fastArm = BanditArmStats(
            armId = "vegamovies|cf storage",
            networkId = BanditNetworkType.WIFI.id,
            pulls = 5,
            successes = 5,
            rewardSum = 4.6,
            ewmaLatencyMs = 600.0,
            lastUpdatedMs = now
        )
        val failingArm = BanditArmStats(
            armId = "moviesmod|broken host",
            networkId = BanditNetworkType.WIFI.id,
            pulls = 5,
            successes = 0,
            failures = 5,
            rewardSum = 0.0,
            ewmaLatencyMs = 6500.0,
            lastUpdatedMs = now
        )

        val fastScore = StreamBanditMath.computeUcb1Score(fastArm, totalPullsForNetwork = 12, nowMs = now)
        val failScore = StreamBanditMath.computeUcb1Score(failingArm, totalPullsForNetwork = 12, nowMs = now)
        assertTrue(fastScore > failScore)

        val fastBonus = StreamBanditMath.computeArbiterBonusPoints(fastArm, totalPullsForNetwork = 12, nowMs = now)
        val failBonus = StreamBanditMath.computeArbiterBonusPoints(failingArm, totalPullsForNetwork = 12, nowMs = now)
        assertTrue(fastBonus > 0)
        assertTrue(failBonus < 0)
    }

    @Test
    fun `network keys keep WiFi and Cellular experience strictly isolated`() {
        val armId = StreamBanditMath.buildArmId("moviebox_web", "Direct Stream")
        val wifiKey = StreamBanditMath.storageKey(BanditNetworkType.WIFI, armId)
        val cellularKey = StreamBanditMath.storageKey(BanditNetworkType.CELLULAR, armId)
        assertTrue(wifiKey != cellularKey)
    }

    @Test
    fun `stale failures recover softly toward prior over days`() {
        val now = 1_750_000_000_000L
        val oldFailure = BanditArmStats(
            armId = "hdhub4u|hubcdn",
            networkId = BanditNetworkType.CELLULAR.id,
            pulls = 4,
            successes = 0,
            failures = 4,
            rewardSum = 0.0,
            lastUpdatedMs = now - (14L * 86_400_000L) // 14 days ago
        )
        val recentFailure = oldFailure.copy(lastUpdatedMs = now - 60_000L)

        val oldScore = StreamBanditMath.computeUcb1Score(oldFailure, totalPullsForNetwork = 20, nowMs = now)
        val recentScore = StreamBanditMath.computeUcb1Score(recentFailure, totalPullsForNetwork = 20, nowMs = now)
        assertTrue(oldScore > recentScore)
    }
}
