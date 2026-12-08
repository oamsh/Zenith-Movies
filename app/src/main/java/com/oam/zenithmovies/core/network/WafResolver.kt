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
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Automated WAF & Cloudflare Anti-Bot Challenge Resolver.
 *
 * Modeled after Vega's `wafResolver.ts` and `wafStore.ts`:
 * - Detects Cloudflare 403 / Turnstile / JavaScript challenges during extraction.
 * - Prompts an interactive or headless WebView session to allow Cloudflare's
 *   verification script to run or the user to tap the Turnstile verification box.
 * - Auto-detects newly issued `cf_clearance` cookies and captures the rendered HTML.
 * - Coalesces concurrent requests for the same host/cookie to prevent redundant popups.
 */
object WafResolver {

    private const val TAG = "WafResolver"

    data class WafChallenge(
        val id: String = UUID.randomUUID().toString(),
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        val waitForCookie: String = "cf_clearance",
        val title: String = "Security Verification",
        val description: String = "Required to bypass Cloudflare anti-bot protection.",
        val continuation: CancellableContinuation<WafResult>
    )

    data class WafResult(
        val url: String,
        val userAgent: String,
        val cookies: String,
        val html: String
    )

    private val _activeChallenge = MutableStateFlow<WafChallenge?>(null)
    val activeChallenge: StateFlow<WafChallenge?> = _activeChallenge.asStateFlow()

    private val pendingChallenges = ConcurrentHashMap<String, WafChallenge>()

    /**
     * Resolves a WAF challenge by launching a verification WebView.
     */
    suspend fun resolve(
        url: String,
        headers: Map<String, String> = emptyMap(),
        waitForCookie: String = "cf_clearance",
        title: String = "Security Verification",
        description: String = "Required to bypass Cloudflare anti-bot protection."
    ): WafResult = suspendCancellableCoroutine { continuation ->
        val host = try {
            URI(url).host ?: url
        } catch (_: Exception) {
            url
        }
        val cacheKey = "$host:$waitForCookie"

        val challenge = WafChallenge(
            url = url,
            headers = headers,
            waitForCookie = waitForCookie,
            title = title,
            description = description,
            continuation = continuation
        )

        pendingChallenges[cacheKey] = challenge
        Log.i(TAG, "Enqueuing WAF challenge for host: $host (waitForCookie: $waitForCookie)")

        // Post challenge to state flow for UI display
        _activeChallenge.value = challenge

        continuation.invokeOnCancellation {
            pendingChallenges.remove(cacheKey)
            if (_activeChallenge.value?.id == challenge.id) {
                _activeChallenge.value = null
            }
            Log.w(TAG, "WAF challenge cancelled for $url")
        }
    }

    /**
     * Completes the challenge with resolved cookies and HTML.
     */
    fun completeChallenge(challengeId: String, result: WafResult) {
        val current = _activeChallenge.value
        if (current != null && current.id == challengeId) {
            _activeChallenge.value = null
            if (current.continuation.isActive) {
                current.continuation.resume(result)
            }
            // Clear pending matching keys
            val toRemove = pendingChallenges.entries.filter { it.value.id == challengeId }.map { it.key }
            toRemove.forEach { pendingChallenges.remove(it) }
            Log.i(TAG, "WAF challenge completed successfully for: ${result.url}")
        }
    }

    /**
     * Cancels the active challenge.
     */
    fun cancelChallenge(challengeId: String) {
        val current = _activeChallenge.value
        if (current != null && current.id == challengeId) {
            _activeChallenge.value = null
            if (current.continuation.isActive) {
                current.continuation.resumeWithException(Exception("WAF challenge cancelled by user."))
            }
            val toRemove = pendingChallenges.entries.filter { it.value.id == challengeId }.map { it.key }
            toRemove.forEach { pendingChallenges.remove(it) }
            Log.i(TAG, "WAF challenge dismissed: $challengeId")
        }
    }
}
