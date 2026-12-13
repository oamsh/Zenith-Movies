package com.oam.zenithmovies.core.network

import android.util.Log
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Automated WAF & Cloudflare Anti-Bot Challenge Resolver.
 *
 * Modeled after Vega's `wafResolver.ts`, `wafSession.ts`, and `wafStore.ts`:
 * - Detects Cloudflare 403 / Turnstile / JavaScript challenges during extraction.
 * - Coalesces concurrent requests targeting the same `(host, waitForCookie)` so only one dialog opens.
 * - Queues distinct hosts FIFO so back-to-back challenges never overwrite each other.
 * - Respects a short cooldown after user dismissal (`DISMISS_COOLDOWN_MS`) so cancelling a challenge
 *   doesn't re-pop endlessly for background fetches.
 * - Persists resolved `cf_clearance` cookies automatically into [CookieSyncManager].
 */
object WafResolver {

    private const val TAG = "WafResolver"
    private const val DISMISS_COOLDOWN_MS = 60_000L

    data class WafChallenge(
        val id: String = UUID.randomUUID().toString(),
        val cacheKey: String,
        val host: String,
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        val waitForCookie: String = "cf_clearance",
        val title: String = "Security Verification",
        val description: String = "Required to bypass Cloudflare anti-bot protection."
    )

    data class WafResult(
        val url: String,
        val userAgent: String,
        val cookies: String,
        val html: String
    )

    private val lock = Any()
    private val challengeQueue = ArrayList<WafChallenge>()
    private val waitersByChallengeId = ConcurrentHashMap<String, CopyOnWriteArrayList<CancellableContinuation<WafResult>>>()
    private val recentDismissedHosts = ConcurrentHashMap<String, Long>()

    private val _activeChallenge = MutableStateFlow<WafChallenge?>(null)
    val activeChallenge: StateFlow<WafChallenge?> = _activeChallenge.asStateFlow()

    internal fun isHostRecentlyDismissed(url: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val host = extractHost(url)
        val dismissedAt = recentDismissedHosts[host] ?: return false
        return (nowMs - dismissedAt) < DISMISS_COOLDOWN_MS
    }

    internal fun clearDismissCooldownsForTest() {
        recentDismissedHosts.clear()
    }

    private fun extractHost(url: String): String {
        return runCatching { URI(url).host?.lowercase()?.removePrefix("www.") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: url
    }

    /**
     * Resolves a WAF challenge by enqueuing or coalescing onto an existing challenge for the same host.
     */
    suspend fun resolve(
        url: String,
        headers: Map<String, String> = emptyMap(),
        waitForCookie: String = "cf_clearance",
        title: String = "Security Verification",
        description: String = "Required to bypass Cloudflare anti-bot protection."
    ): WafResult {
        if (isHostRecentlyDismissed(url)) {
            throw Exception("WAF challenge recently dismissed for ${extractHost(url)}")
        }
        return suspendCancellableCoroutine { continuation ->
            val host = extractHost(url)
            val cacheKey = "$host:$waitForCookie"
            var assignedChallenge: WafChallenge? = null

            synchronized(lock) {
                val existing = challengeQueue.firstOrNull { it.cacheKey == cacheKey }
                val challenge = existing ?: WafChallenge(
                    cacheKey = cacheKey,
                    host = host,
                    url = url,
                    headers = headers,
                    waitForCookie = waitForCookie,
                    title = title,
                    description = description
                ).also {
                    challengeQueue.add(it)
                    if (_activeChallenge.value == null) {
                        _activeChallenge.value = it
                    }
                    Log.i(TAG, "Enqueued WAF challenge for host: $host (queue=${challengeQueue.size})")
                }
                assignedChallenge = challenge
                waitersByChallengeId.getOrPut(challenge.id) { CopyOnWriteArrayList() }.add(continuation)
            }

            continuation.invokeOnCancellation {
                val id = assignedChallenge?.id ?: return@invokeOnCancellation
                var shouldAdvance = false
                synchronized(lock) {
                    val list = waitersByChallengeId[id]
                    list?.remove(continuation)
                    if (list == null || list.isEmpty()) {
                        waitersByChallengeId.remove(id)
                        challengeQueue.removeAll { it.id == id }
                        if (_activeChallenge.value?.id == id) {
                            shouldAdvance = true
                        }
                    }
                }
                if (shouldAdvance) {
                    synchronized(lock) {
                        _activeChallenge.value = challengeQueue.firstOrNull()
                    }
                }
            }
        }
    }

    /**
     * Completes the challenge, persists cookies into [CookieSyncManager], and wakes all coalesced waiters.
     */
    fun completeChallenge(challengeId: String, result: WafResult) {
        if (result.cookies.isNotBlank()) {
            CookieSyncManager.storeWafCookies(result.url, result.cookies)
        }
        var waiters: List<CancellableContinuation<WafResult>> = emptyList()
        synchronized(lock) {
            challengeQueue.removeAll { it.id == challengeId }
            waiters = waitersByChallengeId.remove(challengeId)?.toList().orEmpty()
            _activeChallenge.value = challengeQueue.firstOrNull()
        }
        waiters.forEach { cont ->
            if (cont.isActive) {
                cont.resume(result)
            }
        }
        Log.i(TAG, "WAF challenge completed for ${result.url} (resumed ${waiters.size} waiters)")
    }

    /**
     * Cancels the active challenge and records a temporary dismiss cooldown for its host.
     */
    fun cancelChallenge(challengeId: String) {
        var waiters: List<CancellableContinuation<WafResult>> = emptyList()
        var dismissedHost: String? = null
        synchronized(lock) {
            val target = challengeQueue.firstOrNull { it.id == challengeId }
            dismissedHost = target?.host
            challengeQueue.removeAll { it.id == challengeId }
            waiters = waitersByChallengeId.remove(challengeId)?.toList().orEmpty()
            _activeChallenge.value = challengeQueue.firstOrNull()
        }
        if (!dismissedHost.isNullOrBlank()) {
            recentDismissedHosts[dismissedHost!!] = System.currentTimeMillis()
        }
        waiters.forEach { cont ->
            if (cont.isActive) {
                cont.resumeWithException(Exception("WAF challenge cancelled by user."))
            }
        }
        Log.i(TAG, "WAF challenge dismissed: $challengeId (host=$dismissedHost)")
    }
}
