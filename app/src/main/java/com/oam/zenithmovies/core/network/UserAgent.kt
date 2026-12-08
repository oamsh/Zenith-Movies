package com.oam.zenithmovies.core.network

/**
 * Consistent, modern Chrome mobile User-Agent string used across all network components:
 * - WebView Media Sniffer (Layer B)
 * - OkHttp / ExoPlayer DataSource (Layer A)
 * - In-App Filtered WebView (Layer D)
 *
 * Using an identical User-Agent prevents CDN anti-bot mismatches where a cookie or signed token
 * generated in the WebView is rejected by ExoPlayer's HTTP requests.
 */
object UserAgent {
    const val MODERN_MOBILE_CHROME =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
}
