package com.oam.zenithmovies.ai

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.oam.zenithmovies.streaming.model.StreamItem
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

enum class BanditNetworkType(val id: String, val label: String) {
    WIFI("wifi", "Wi-Fi"),
    CELLULAR("cellular", "Mobile Data"),
    OTHER("other", "Other");

    companion object {
        fun fromId(id: String?): BanditNetworkType =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: OTHER
    }
}

data class BanditArmStats(
    val armId: String,
    val networkId: String,
    var pulls: Int = 0,
    var successes: Int = 0,
    var failures: Int = 0,
    var rebuffers: Int = 0,
    var rewardSum: Double = 0.0,
    var ewmaLatencyMs: Double = 0.0,
    var ewmaRebufferMs: Double = 0.0,
    var lastUpdatedMs: Long = System.currentTimeMillis()
)

/**
 * Pure Multi-Armed Bandit (UCB1 + Exponentially Weighted Latency/Rebuffer RL) math.
 * Independent of Android APIs so it can be thoroughly unit-tested on the JVM.
 */
object StreamBanditMath {

    private const val PRIOR_SCORE = 0.62
    private const val UCB_EXPLORATION_C = 0.20
    private const val HALF_DECAY_DAYS = 7.0

    fun buildArmId(providerId: String, serverName: String, url: String = ""): String {
        val cleanProvider = providerId.trim().lowercase(Locale.US).ifBlank { "unknown" }
        // Strip appended tags in parentheses like "(HLS)" or "[1080p]" while preserving distinct host names
        val cleanServer = serverName
            .replace(Regex("""\[[^\]]*]"""), " ")
            .replace(Regex("""\b(2160p|4k|1080p|720p|480p|360p|hevc|hdcam|cam)\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .lowercase(Locale.US)
            .ifBlank {
                runCatching { java.net.URI(url).host?.lowercase(Locale.US) }.getOrNull().orEmpty().ifBlank { "default" }
            }
        return "$cleanProvider|$cleanServer"
    }

    fun storageKey(networkType: BanditNetworkType, armId: String): String =
        "${networkType.id}::$armId"

    fun computeStartupReward(startupLatencyMs: Long): Double {
        val clamped = startupLatencyMs.coerceIn(100L, 20_000L).toDouble()
        // 500ms -> ~0.96, 1500ms -> ~0.87, 3500ms -> ~0.68, 7000ms -> ~0.46
        val normalized = exp(-(clamped - 400.0).coerceAtLeast(0.0) / 7200.0)
        return (0.28 + 0.72 * normalized).coerceIn(0.25, 1.0)
    }

    fun computeRebufferPenalty(durationMs: Long): Double {
        val clamped = durationMs.coerceIn(250L, 15_000L).toDouble()
        return (0.08 + (clamped / 15_000.0) * 0.24).coerceIn(0.08, 0.32)
    }

    fun computeUcb1Score(
        arm: BanditArmStats?,
        totalPullsForNetwork: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Double {
        if (arm == null || arm.pulls <= 0) return PRIOR_SCORE

        val ageDays = ((nowMs - arm.lastUpdatedMs).coerceAtLeast(0L) / 86_400_000.0)
        val freshness = exp(-ageDays / HALF_DECAY_DAYS)

        val rawMean = (arm.rewardSum / arm.pulls.coerceAtLeast(1)).coerceIn(0.0, 1.0)
        val latencyPenalty = if (arm.ewmaLatencyMs > 1800.0) {
            ((arm.ewmaLatencyMs - 1800.0) / 14_000.0).coerceIn(0.0, 0.22)
        } else {
            0.0
        }
        val rebufferRate = arm.rebuffers.toDouble() / (arm.successes + 1).toDouble()
        val stallPenalty = (rebufferRate * 0.16 + (arm.ewmaRebufferMs / 25_000.0).coerceIn(0.0, 0.15))

        val adjustedMean = (rawMean - latencyPenalty - stallPenalty).coerceIn(0.0, 1.0)
        // Blend stale arms gradually back toward optimistic prior so dead hosts can recover days later
        val decayedMean = (adjustedMean * freshness) + (PRIOR_SCORE * (1.0 - freshness))

        val effPulls = (arm.pulls.toDouble() * freshness).coerceAtLeast(0.75)
        val nTotal = totalPullsForNetwork.coerceAtLeast(arm.pulls).coerceAtLeast(1)
        val ucbBonus = UCB_EXPLORATION_C * sqrt(ln(nTotal + 2.0) / effPulls)

        return (decayedMean + ucbBonus).coerceIn(0.0, 1.25)
    }

    fun computeArbiterBonusPoints(
        arm: BanditArmStats?,
        totalPullsForNetwork: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (arm == null || arm.pulls <= 0) return 0
        val ucb = computeUcb1Score(arm, totalPullsForNetwork, nowMs)
        // Confidence ramps linearly over the first 4 samples so 1 random blip doesn't dominate permanently
        val confidence = (arm.pulls.coerceAtMost(4) / 4.0)
        val centered = (ucb - PRIOR_SCORE) // ~[-0.62 .. +0.63]
        return (centered * 720.0 * confidence).toInt().coerceIn(-520, 420)
    }
}

/**
 * Self-Learning Multi-Armed Bandit Stream & Server Auto-Picker.
 *
 * Silently learns per connection type (Wi-Fi vs Mobile Data) which providers and CDN mirrors
 * start fastest with zero failures/stalls on this user's ISP, prioritizing them automatically.
 */
class StreamBanditPicker private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val arms = HashMap<String, BanditArmStats>()

    init {
        loadArms()
    }

    @Synchronized
    private fun loadArms() {
        val raw = prefs.getString(KEY_BANDIT_ARMS, null) ?: return
        runCatching {
            val type = object : TypeToken<List<BanditArmStats>>() {}.type
            val list: List<BanditArmStats> = gson.fromJson(raw, type) ?: emptyList()
            arms.clear()
            list.forEach { arm ->
                val netType = BanditNetworkType.fromId(arm.networkId)
                arms[StreamBanditMath.storageKey(netType, arm.armId)] = arm
            }
        }
    }

    @Synchronized
    private fun persistArms() {
        val trimmed = arms.values
            .sortedByDescending { it.lastUpdatedMs }
            .take(MAX_TRACKED_ARMS)
        prefs.edit().putString(KEY_BANDIT_ARMS, gson.toJson(trimmed)).apply()
    }

    fun detectCurrentNetworkType(): BanditNetworkType {
        return runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return BanditNetworkType.WIFI
            val network = cm.activeNetwork ?: return BanditNetworkType.OTHER
            val caps = cm.getNetworkCapabilities(network) ?: return BanditNetworkType.OTHER
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> BanditNetworkType.WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> BanditNetworkType.CELLULAR
                else -> BanditNetworkType.OTHER
            }
        }.getOrDefault(BanditNetworkType.WIFI)
    }

    private fun armKey(stream: StreamItem, networkType: BanditNetworkType): Pair<String, String> {
        val armId = StreamBanditMath.buildArmId(stream.providerId, stream.serverName, stream.url)
        return armId to StreamBanditMath.storageKey(networkType, armId)
    }

    @Synchronized
    private fun totalPullsFor(networkType: BanditNetworkType): Int {
        var total = 0
        for (arm in arms.values) {
            if (arm.networkId.equals(networkType.id, ignoreCase = true)) {
                total += arm.pulls
            }
        }
        return total
    }

    @Synchronized
    fun recordStartupSuccess(
        stream: StreamItem,
        startupLatencyMs: Long,
        networkType: BanditNetworkType = detectCurrentNetworkType()
    ) {
        if (stream.providerId.equals("local", ignoreCase = true)) return
        val (armId, key) = armKey(stream, networkType)
        val now = System.currentTimeMillis()
        val reward = StreamBanditMath.computeStartupReward(startupLatencyMs)
        val existing = arms[key] ?: BanditArmStats(armId = armId, networkId = networkType.id)
        val prevLat = existing.ewmaLatencyMs
        val updatedLat = if (prevLat <= 0.0) {
            startupLatencyMs.toDouble()
        } else {
            (prevLat * 0.70) + (startupLatencyMs.toDouble() * 0.30)
        }
        existing.pulls += 1
        existing.successes += 1
        existing.rewardSum = (existing.rewardSum * 0.94) + reward
        existing.ewmaLatencyMs = updatedLat
        existing.lastUpdatedMs = now
        // Keep pulls consistent with decayed rewardSum window after 25 samples
        if (existing.pulls > 25) {
            existing.pulls = 25
            existing.successes = existing.successes.coerceAtMost(25)
            existing.failures = existing.failures.coerceAtMost(25)
        }
        arms[key] = existing
        persistArms()
    }

    @Synchronized
    fun recordRebuffer(
        stream: StreamItem,
        durationMs: Long,
        networkType: BanditNetworkType = detectCurrentNetworkType()
    ) {
        if (stream.providerId.equals("local", ignoreCase = true) || durationMs < 350L) return
        val (armId, key) = armKey(stream, networkType)
        val now = System.currentTimeMillis()
        val penalty = StreamBanditMath.computeRebufferPenalty(durationMs)
        val existing = arms[key] ?: BanditArmStats(armId = armId, networkId = networkType.id, pulls = 1, rewardSum = 0.6)
        existing.rebuffers += 1
        existing.rewardSum = (existing.rewardSum - penalty).coerceAtLeast(0.0)
        existing.ewmaRebufferMs = if (existing.ewmaRebufferMs <= 0.0) {
            durationMs.toDouble()
        } else {
            (existing.ewmaRebufferMs * 0.75) + (durationMs.toDouble() * 0.25)
        }
        existing.lastUpdatedMs = now
        arms[key] = existing
        persistArms()
    }

    @Synchronized
    fun recordFailure(
        stream: StreamItem,
        networkType: BanditNetworkType = detectCurrentNetworkType()
    ) {
        if (stream.providerId.equals("local", ignoreCase = true)) return
        val (armId, key) = armKey(stream, networkType)
        val now = System.currentTimeMillis()
        val existing = arms[key] ?: BanditArmStats(armId = armId, networkId = networkType.id)
        existing.pulls += 1
        existing.failures += 1
        existing.rewardSum = existing.rewardSum * 0.88 // 0 reward added for failure
        existing.lastUpdatedMs = now
        if (existing.pulls > 25) {
            existing.pulls = 25
            existing.failures = existing.failures.coerceAtMost(25)
        }
        arms[key] = existing
        persistArms()
    }

    @Synchronized
    fun getScoreForStream(
        stream: StreamItem,
        networkType: BanditNetworkType = detectCurrentNetworkType()
    ): Double {
        val (_, key) = armKey(stream, networkType)
        return StreamBanditMath.computeUcb1Score(
            arm = arms[key],
            totalPullsForNetwork = totalPullsFor(networkType)
        )
    }

    @Synchronized
    fun getArbiterBonusPoints(
        stream: StreamItem,
        networkType: BanditNetworkType = detectCurrentNetworkType()
    ): Int {
        val (_, key) = armKey(stream, networkType)
        return StreamBanditMath.computeArbiterBonusPoints(
            arm = arms[key],
            totalPullsForNetwork = totalPullsFor(networkType)
        )
    }

    @Synchronized
    fun getArmStatsSnapshot(networkType: BanditNetworkType = detectCurrentNetworkType()): List<BanditArmStats> {
        return arms.values
            .filter { it.networkId.equals(networkType.id, ignoreCase = true) }
            .sortedByDescending { StreamBanditMath.computeUcb1Score(it, totalPullsFor(networkType)) }
    }

    @Synchronized
    fun resetLearnedStats() {
        arms.clear()
        prefs.edit().remove(KEY_BANDIT_ARMS).apply()
    }

    companion object {
        private const val PREFS_NAME = "zenith_stream_bandit_rl_v1"
        private const val KEY_BANDIT_ARMS = "bandit_arms_json"
        private const val MAX_TRACKED_ARMS = 120

        @Volatile
        private var instance: StreamBanditPicker? = null

        fun getInstance(context: Context): StreamBanditPicker {
            return instance ?: synchronized(this) {
                instance ?: StreamBanditPicker(context).also { instance = it }
            }
        }
    }
}
