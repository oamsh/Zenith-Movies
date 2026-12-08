package com.oam.zenithmovies.core.network

import android.webkit.CookieManager
import android.webkit.WebView
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.net.URI

/**
 * Layer C: Session Cookie & Auth Synchronizer
 *
 * Bridges Android platform's [CookieManager] (which powers WebViews) with OkHttp's [CookieJar].
 * This guarantees that session tokens, Cloudflare clearance cookies (`cf_clearance`), and CDN auth
 * credentials established during the WebView sniffing phase are immediately available to
 * OkHttp and ExoPlayer when initiating native stream downloads.
 */
object CookieSyncManager {

    private val cookieManager: CookieManager?
        get() = runCatching { CookieManager.getInstance() }.getOrNull()

    /**
     * Initializes global cookie policies on Android's platform CookieManager.
     */
    fun initialize() {
        runCatching {
            cookieManager?.setAcceptCookie(true)
        }
    }

    /**
     * Ensures third-party cookies are accepted for the specified WebView instance.
     */
    fun attachToWebView(webView: WebView) {
        runCatching {
            cookieManager?.setAcceptCookie(true)
            cookieManager?.setAcceptThirdPartyCookies(webView, true)
        }
    }

    /**
     * Flushes in-memory cookies to disk/storage before ExoPlayer or OkHttp reads them.
     */
    fun flush() {
        runCatching {
            cookieManager?.flush()
        }
    }

    /**
     * Extracts active cookie string for the provided URL.
     */
    fun getCookie(url: String): String? {
        val cm = cookieManager ?: return null
        return runCatching {
            cm.getCookie(url)
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /**
     * Sets a cookie string for a domain or URL.
     */
    fun setCookie(url: String, cookieValue: String) {
        val cm = cookieManager ?: return
        runCatching {
            cm.setCookie(url, cookieValue)
            flush()
        }
    }

    /**
     * Clears all cookies (useful on session reset or testing).
     */
    fun clearAll() {
        val cm = cookieManager ?: return
        runCatching {
            cm.removeAllCookies(null)
            cm.flush()
        }
    }

    /**
     * OkHttp [CookieJar] implementation that transparently synchronizes with [CookieManager].
     */
    val okHttpCookieJar: CookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val cm = cookieManager ?: return
            val urlString = url.toString()
            cookies.forEach { cookie ->
                runCatching { cm.setCookie(urlString, cookie.toString()) }
            }
            runCatching { cm.flush() }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val cm = cookieManager ?: return emptyList()
            val urlString = url.toString()
            val rawCookies = runCatching { cm.getCookie(urlString) }.getOrNull() ?: return emptyList()
            if (rawCookies.isBlank()) return emptyList()

            // Format of Cookie header from CookieManager is "key1=val1; key2=val2"
            return rawCookies.split(";").mapNotNull { part ->
                val trimmed = part.trim()
                if (trimmed.isEmpty()) null
                else Cookie.parse(url, trimmed)
            }
        }
    }
}
