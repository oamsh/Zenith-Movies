package com.oam.zenithmovies.core.network

import com.oam.zenithmovies.streaming.diagnostics.MediaTelemetryContext
import com.oam.zenithmovies.streaming.diagnostics.StreamingDiagnosticsEventListenerFactory
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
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

    val connectionPool = ConnectionPool(15, 5, TimeUnit.MINUTES)

    /**
     * Shared default OkHttpClient instance.
     */
    val defaultOkHttpClient: OkHttpClient by lazy {
        buildBaseClient().build()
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
        telemetryContext: MediaTelemetryContext? = null
    ): OkHttpClient {
        val builder = buildBaseClient()
            .connectTimeout(MEDIA_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(MEDIA_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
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
        return builder.build()
    }
}
