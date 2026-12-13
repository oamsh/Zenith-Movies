package com.oam.zenithmovies.core.network

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Tracks upstream rate limits (`HTTP 429`) per host, access denials (`HTTP 403`) per URL,
 * and network-scoped TCP/DNS unreachable hosts (`STATUS_UNREACHABLE`) so dead endpoints fail
 * fast instead of stalling subsequent playbacks or failovers.
 */
internal object RemoteSourceFailures {

    class Denied(
        val status: Int,
        val retrySeconds: Long,
        message: String
    ) : IOException(message)

    private data class Failure(val status: Int, val untilMs: Long)

    internal const val STATUS_UNREACHABLE = 0

    private const val MAX_ENTRIES = 128
    private const val DEFAULT_429_MS = 30_000L
    private const val MIN_429_MS = 1_000L
    private const val COOLDOWN_403_MS = 15_000L
    private const val COOLDOWN_UNREACHABLE_MS = 5 * 60_000L

    private val failures = LinkedHashMap<String, Failure>()

    private fun extractHost(url: String): String {
        return try {
            URI(url).host.orEmpty().lowercase(Locale.ROOT)
        } catch (_: Exception) {
            url
        }
    }

    internal fun retryDelayMs(value: String?, nowMs: Long): Long {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isEmpty()) return DEFAULT_429_MS
        val seconds = trimmed.toLongOrNull()
        if (seconds != null && seconds >= 0L) {
            return seconds.coerceAtMost(Long.MAX_VALUE / 1000L) * 1000L
        }
        val parsedMillis = try {
            val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
                isLenient = true
            }
            fmt.parse(trimmed)?.time
        } catch (_: Exception) {
            null
        }
        return parsedMillis?.let { (it - nowMs).coerceAtLeast(0L) } ?: DEFAULT_429_MS
    }

    @Synchronized
    fun record(
        url: String,
        status: Int,
        retryAfter: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (status != 403 && status != 429) return
        val key = if (status == 429) "host:${extractHost(url)}" else "url:$url"
        val delay = if (status == 429) {
            retryDelayMs(retryAfter, nowMs).coerceAtLeast(MIN_429_MS)
        } else {
            COOLDOWN_403_MS
        }
        val until = nowMs + minOf(delay, Long.MAX_VALUE - nowMs)
        putFailure(key, status, until)
    }

    @Synchronized
    fun recordHostUnreachable(
        url: String,
        nowMs: Long = System.currentTimeMillis(),
        cooldownMs: Long = COOLDOWN_UNREACHABLE_MS
    ) {
        val host = extractHost(url)
        if (host.isBlank() || cooldownMs <= 0L) return
        val until = nowMs + minOf(cooldownMs, Long.MAX_VALUE - nowMs)
        putFailure("unreachable:$host", STATUS_UNREACHABLE, until)
    }

    @Synchronized
    fun isHostUnreachable(url: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val host = extractHost(url)
        if (host.isBlank()) return false
        val key = "unreachable:$host"
        val failure = failures[key] ?: return false
        if (failure.untilMs <= nowMs) {
            failures.remove(key)
            return false
        }
        return true
    }

    private fun putFailure(key: String, status: Int, untilMs: Long) {
        val previous = failures[key]
        failures[key] = Failure(status, maxOf(untilMs, previous?.untilMs ?: 0L))
        while (failures.size > MAX_ENTRIES) {
            val iterator = failures.entries.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            } else {
                break
            }
        }
    }

    @Synchronized
    @Throws(Denied::class)
    fun check(url: String, nowMs: Long = System.currentTimeMillis()) {
        val host = extractHost(url)
        for (key in listOf("unreachable:$host", "host:$host", "url:$url")) {
            val failure = failures[key] ?: continue
            if (failure.untilMs <= nowMs) {
                failures.remove(key)
                continue
            }
            val seconds = (failure.untilMs - nowMs + 999L) / 1000L
            val message = when (failure.status) {
                STATUS_UNREACHABLE ->
                    "Video server host is unreachable on the current network (retry in ${seconds}s)."
                429 ->
                    "Video server rate limited requests (HTTP 429). Wait $seconds seconds before retrying."
                else ->
                    "Video server denied access (HTTP 403). Try another server or refresh the link."
            }
            throw Denied(failure.status, seconds, message)
        }
    }

    fun isConnectFailure(throwable: Throwable?): Boolean {
        return generateSequence(throwable) { it.cause }.any { err ->
            when (err) {
                is ConnectException,
                is NoRouteToHostException,
                is UnknownHostException -> true
                is SocketTimeoutException -> {
                    val msg = err.message.orEmpty()
                    msg.contains("connect", ignoreCase = true) ||
                        msg.contains("timed out", ignoreCase = true)
                }
                else -> false
            }
        }
    }

    fun isDeniedError(throwable: Throwable?): Denied? {
        return generateSequence(throwable) { it.cause }
            .filterIsInstance<Denied>()
            .firstOrNull()
    }

    /**
     * Clears any cached 403/429 failure cooldown for [url] (or its host) when the user explicitly
     * triggers a retry or upstream providers emit a fresh URL.
     */
    @Synchronized
    fun clearUrl(url: String) {
        if (url.isBlank()) return
        failures.remove("url:$url")
        val host = extractHost(url)
        if (host.isNotBlank()) {
            failures.remove("host:$host")
            failures.remove("unreachable:$host")
        }
    }

    @Synchronized
    fun clearUnreachableHosts() {
        val iterator = failures.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key.startsWith("unreachable:")) {
                iterator.remove()
            }
        }
    }

    @Synchronized
    internal fun clearForTest() {
        failures.clear()
    }
}
