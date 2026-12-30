package com.oam.zenithmovies.core.network

import com.oam.zenithmovies.streaming.diagnostics.MediaTelemetryContext
import com.oam.zenithmovies.streaming.diagnostics.StreamingDiagnosticsEventListenerFactory
import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Layer A & General Network Client
 *
 * Configured with:
 * - Connection pooling for high-performance HLS segment fetching
 * - Custom connect/read timeouts for resilient streaming over mobile networks
 * - Platform CookieManager synchronization (Layer C)
 * - User-Agent normalization matching WebView Media Sniffer
 */
object NetworkClient {

    private const val CONNECT_TIMEOUT_SECONDS = 20L
    private const val READ_TIMEOUT_SECONDS = 25L
    private const val WRITE_TIMEOUT_SECONDS = 20L
    internal const val MEDIA_CONNECT_TIMEOUT_SECONDS = 6L
    private const val MEDIA_READ_TIMEOUT_SECONDS = 20L

    val connectionPool = ConnectionPool(24, 5, TimeUnit.MINUTES)

    val ipv4PreferringDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = AntiCensorshipDns.lookup(hostname)
            val ipv4 = all.filterIsInstance<Inet4Address>()
            return ipv4.ifEmpty { all }
        }
    }

    /**
     * Shared default OkHttpClient instance.
     */
    val defaultOkHttpClient: OkHttpClient by lazy {
        val dispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 96
            maxRequestsPerHost = 20
        }
        buildBaseClient()
            .dispatcher(dispatcher)
            .build()
    }

    /**
     * Dedicated high-concurrency OkHttpClient for Coil posters/backdrops so image grids never
     * stall behind OkHttp's default 5-per-host limit or JSON metadata calls.
     */
    val imageOkHttpClient: OkHttpClient by lazy {
        val dispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 96
            maxRequestsPerHost = 24
        }
        buildBaseClient()
            .dispatcher(dispatcher)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    fun prewarmMetadataHosts() {
        AntiCensorshipDns.prewarmHosts("api.themoviedb.org", "image.tmdb.org")
    }

    /**
     * Creates a builder with standard streaming configurations.
     */
    fun buildBaseClient(): OkHttpClient.Builder {
        return OkHttpClient.Builder()
            .dns(AntiCensorshipDns)
            .connectionPool(connectionPool)
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .cookieJar(CookieSyncManager.okHttpCookieJar)
            .addInterceptor { chain ->
                val request = chain.request()
                val requestBuilder = request.newBuilder()

                // Inject default User-Agent if not already present
                if (request.header("User-Agent") == null) {
                    requestBuilder.header("User-Agent", UserAgent.MODERN_MOBILE_CHROME)
                }

                chain.proceed(requestBuilder.build())
            }
    }

    /**
     * Evicts all idle sockets in the shared connection pool (called on VPN/network transitions
     * so subsequent requests do not reuse pre-VPN or stale routes).
     */
    fun evictConnections() {
        runCatching { connectionPool.evictAll() }
    }

    /**
     * Builds a tailored OkHttpClient with additional request headers (e.g., Referer, Origin)
     * and optional diagnostic telemetry for ExoPlayer's OkHttpDataSource.Factory.
     */
    fun createMediaOkHttpClient(
        headers: Map<String, String>,
        telemetryContext: MediaTelemetryContext? = null,
        preferIpv4Dns: Boolean = false,
        useSystemDns: Boolean = false,
        preferDualStackIpv6: Boolean = false,
        extraInterceptors: List<Interceptor> = emptyList()
    ): OkHttpClient {
        val cookieHeader = headers.entries.firstOrNull { it.key.equals("Cookie", ignoreCase = true) }?.value.orEmpty()
        val hasExplicitSessionCookies = preferIpv4Dns ||
            cookieHeader.contains("t_hash_t=") ||
            cookieHeader.contains("hd=on")
        val builder = buildBaseClient()
            .connectTimeout(MEDIA_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(MEDIA_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (useSystemDns) {
            // Match Android WebView's native DNS / IP family for IP-bound signed stream URLs (e.g. Vidy).
            builder.dns(Dns.SYSTEM)
        } else if (hasExplicitSessionCookies) {
            builder.dns(ipv4PreferringDns)
            builder.cookieJar(CookieJar.NO_COOKIES)
        } else if (preferDualStackIpv6) {
            builder.dns(AntiCensorshipDns.dualStackIpv6FirstDns)
        }
        if (telemetryContext != null) {
            builder.eventListenerFactory(StreamingDiagnosticsEventListenerFactory(telemetryContext))
        }
        if (headers.isNotEmpty()) {
            val headerInterceptor = Interceptor { chain ->
                val request = chain.request()
                val requestBuilder = request.newBuilder()
                headers.forEach { (name, value) ->
                    if (name.isNotBlank() && value.isNotBlank()) {
                        requestBuilder.header(name, value)
                    }
                }
                chain.proceed(requestBuilder.build())
            }
            builder.addInterceptor(headerInterceptor)
        }
        extraInterceptors.forEach { builder.addInterceptor(it) }
        return builder.build()
    }
}
