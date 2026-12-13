package com.oam.zenithmovies.streaming.diagnostics

import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Context attached to media streaming OkHttp clients so every request is attributed
 * to its active playback session and provider without logging full URLs or credentials.
 */
data class MediaTelemetryContext(
    val sessionIdProvider: () -> String?,
    val providerLabel: String
)

/**
 * OkHttp [EventListener.Factory] capturing per-request DNS, TCP connect, TLS handshake,
 * TTFB, segment/chunk download duration, throughput, resolved IP, and HTTP status codes.
 */
class StreamingDiagnosticsEventListenerFactory(
    private val telemetryContext: MediaTelemetryContext
) : EventListener.Factory {

    override fun create(call: Call): EventListener {
        return PerCallListener(call.request(), telemetryContext)
    }

    private class PerCallListener(
        request: Request,
        private val telemetryContext: MediaTelemetryContext
    ) : EventListener() {

        private val requestUrl: String = request.url.toString()
        private val requestHost: String = request.url.host
        private val requestKind: String = classifyRequestKind(request)
        private val sessionId: String? = telemetryContext.sessionIdProvider()

        private var dnsStartNs: Long = 0L
        private var dnsDurationMs: Long? = null
        private var resolvedIp: String? = null
        private var ipFamily: String? = null

        private var connectStartNs: Long = 0L
        private var secureStartNs: Long = 0L
        private var secureEndNs: Long = 0L
        private var connectDurationMs: Long? = null
        private var tlsDurationMs: Long? = null

        private var requestHeadersEndNs: Long = 0L
        private var requestBodyEndNs: Long = 0L
        private var responseHeadersStartNs: Long = 0L
        private var ttfbMs: Long? = null
        private var httpStatusCode: Int? = null

        private var responseBodyStartNs: Long = 0L
        private var downloadDurationMs: Long? = null
        private var bytesDownloaded: Long = 0L
        private var recorded: Boolean = false

        override fun dnsStart(call: Call, domainName: String) {
            dnsStartNs = System.nanoTime()
        }

        override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) {
            if (dnsStartNs > 0L) {
                dnsDurationMs = TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - dnsStartNs).coerceAtLeast(0L))
            }
            val first = inetAddressList.firstOrNull()
            if (first != null && resolvedIp == null) {
                resolvedIp = first.hostAddress
                ipFamily = classifyIpFamily(first)
            }
        }

        override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
            connectStartNs = System.nanoTime()
            val addr = inetSocketAddress.address
            if (addr != null) {
                resolvedIp = addr.hostAddress
                ipFamily = classifyIpFamily(addr)
            }
        }

        override fun secureConnectStart(call: Call) {
            secureStartNs = System.nanoTime()
            if (connectStartNs > 0L) {
                connectDurationMs = TimeUnit.NANOSECONDS.toMillis((secureStartNs - connectStartNs).coerceAtLeast(0L))
            }
        }

        override fun secureConnectEnd(call: Call, handshake: Handshake?) {
            secureEndNs = System.nanoTime()
            if (secureStartNs > 0L) {
                tlsDurationMs = TimeUnit.NANOSECONDS.toMillis((secureEndNs - secureStartNs).coerceAtLeast(0L))
            }
        }

        override fun connectEnd(
            call: Call,
            inetSocketAddress: InetSocketAddress,
            proxy: Proxy,
            protocol: Protocol?
        ) {
            val endNs = System.nanoTime()
            if (connectDurationMs == null && connectStartNs > 0L) {
                connectDurationMs = TimeUnit.NANOSECONDS.toMillis((endNs - connectStartNs).coerceAtLeast(0L))
            }
        }

        override fun connectFailed(
            call: Call,
            inetSocketAddress: InetSocketAddress,
            proxy: Proxy,
            protocol: Protocol?,
            ioe: IOException
        ) {
            val endNs = System.nanoTime()
            if (connectDurationMs == null && connectStartNs > 0L) {
                connectDurationMs = TimeUnit.NANOSECONDS.toMillis((endNs - connectStartNs).coerceAtLeast(0L))
            }
        }

        override fun requestHeadersEnd(call: Call, request: Request) {
            requestHeadersEndNs = System.nanoTime()
        }

        override fun requestBodyEnd(call: Call, byteCount: Long) {
            requestBodyEndNs = System.nanoTime()
        }

        override fun responseHeadersStart(call: Call) {
            responseHeadersStartNs = System.nanoTime()
            val sentAtNs = if (requestBodyEndNs > 0L) requestBodyEndNs else requestHeadersEndNs
            if (sentAtNs > 0L) {
                ttfbMs = TimeUnit.NANOSECONDS.toMillis((responseHeadersStartNs - sentAtNs).coerceAtLeast(0L))
            }
        }

        override fun responseHeadersEnd(call: Call, response: Response) {
            httpStatusCode = response.code
        }

        override fun responseBodyStart(call: Call) {
            responseBodyStartNs = System.nanoTime()
        }

        override fun responseBodyEnd(call: Call, byteCount: Long) {
            bytesDownloaded = byteCount
            if (responseBodyStartNs > 0L) {
                downloadDurationMs = TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - responseBodyStartNs).coerceAtLeast(0L))
                    .coerceAtLeast(1L)
            }
        }

        override fun callEnd(call: Call) {
            emitMetric(errorMessage = null)
        }

        override fun callFailed(call: Call, ioe: IOException) {
            emitMetric(errorMessage = "${ioe.javaClass.simpleName}: ${ioe.message ?: "failed"}")
        }

        override fun canceled(call: Call) {
            // Only record cancellations if significant bytes or an HTTP error occurred; skip normal seek cancels
            if (httpStatusCode != null && httpStatusCode!! >= 400) {
                emitMetric(errorMessage = "Canceled after HTTP $httpStatusCode")
            }
        }

        private fun emitMetric(errorMessage: String?) {
            if (recorded) return
            recorded = true
            val dnsMeta = StreamingDiagnostics.getLastDnsResolution(requestHost)
            val effectiveDnsMs = dnsDurationMs ?: if (dnsMeta?.source == "cache") 0L else dnsMeta?.durationMs
            val effectiveDnsSource = when {
                dnsDurationMs == null && dnsMeta == null -> "reused_conn"
                dnsMeta != null -> dnsMeta.source
                else -> "network"
            }
            StreamingDiagnostics.recordHttpMetric(
                sessionId = sessionId,
                provider = telemetryContext.providerLabel,
                requestUrl = requestUrl,
                resolvedIp = resolvedIp,
                ipFamily = ipFamily,
                dnsDurationMs = effectiveDnsMs,
                dnsSource = effectiveDnsSource,
                connectDurationMs = connectDurationMs,
                tlsDurationMs = tlsDurationMs,
                ttfbMs = ttfbMs,
                downloadDurationMs = downloadDurationMs,
                bytesDownloaded = bytesDownloaded,
                httpStatusCode = httpStatusCode,
                requestKind = requestKind,
                errorMessage = errorMessage
            )
        }

        companion object {
            private fun classifyIpFamily(address: InetAddress): String = when (address) {
                is Inet4Address -> "IPv4"
                is Inet6Address -> "IPv6"
                else -> "Unknown"
            }

            private fun classifyRequestKind(request: Request): String {
                val path = request.url.encodedPath.lowercase()
                val hasRange = request.header("Range") != null
                return when {
                    path.contains(".m3u8") || path.contains("getm3u8") || path.endsWith(".mpd") -> "MANIFEST"
                    path.endsWith(".vtt") || path.endsWith(".srt") || path.endsWith(".ass") -> "SUBTITLE"
                    path.endsWith(".ts") || path.endsWith(".m4s") || path.endsWith(".aac") -> "SEGMENT"
                    hasRange -> "PROGRESSIVE_CHUNK"
                    path.endsWith(".mkv") || path.endsWith(".mp4") || path.endsWith(".webm") -> "PROGRESSIVE_STREAM"
                    else -> if (hasRange) "PROGRESSIVE_CHUNK" else "MEDIA_HTTP"
                }
            }
        }
    }
}
