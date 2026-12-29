package com.oam.zenithmovies.core.network

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import android.webkit.WebView
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Layer C: Persistent Session Cookie & Auth Synchronizer
 *
 * Bridges Android platform's [CookieManager] (which powers WebViews), a persistent per-host
 * cookie store (`SharedPreferences`, modeled after Vega's `providerCookieJar.ts`), and OkHttp's [CookieJar].
 * Guarantees that Cloudflare clearance cookies (`cf_clearance`) and CDN auth tokens survive
 * across app restarts and are shared automatically across all scrapers and ExoPlayer.
 */
object CookieSyncManager {

    private const val PREFS_NAME = "zenith_waf_cookie_jar_v1"
    private const val KEY_HOST_COOKIES = "host_cookies_json"
    private const val DEFAULT_SESSION_TTL_MS = 12L * 60L * 60L * 1000L

    data class StoredHostCookie(
        val value: String,
        val expiresAtMs: Long
    )

    private val gson = Gson()
    private val hostCookieJar = ConcurrentHashMap<String, ConcurrentHashMap<String, StoredHostCookie>>()
    @Volatile
    private var prefs: SharedPreferences? = null

    private val cookieManager: CookieManager?
        get() = runCatching { CookieManager.getInstance() }.getOrNull()

    /**
     * Initializes global cookie policies and restores persisted host WAF cookies.
     */
    fun initialize(context: Context? = null) {
        if (context != null && prefs == null) {
            synchronized(this) {
                if (prefs == null) {
                    val sp = runCatching {
                        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    }.getOrNull()
                    prefs = sp
                    loadPersistedCookies(sp)
                }
            }
        }
        runCatching {
            cookieManager?.setAcceptCookie(true)
        }
    }

    private fun loadPersistedCookies(sp: SharedPreferences?) {
        val raw = sp?.getString(KEY_HOST_COOKIES, null).orEmpty()
        if (raw.isBlank()) return
        runCatching {
            val type = object : TypeToken<Map<String, Map<String, StoredHostCookie>>>() {}.type
            val loaded: Map<String, Map<String, StoredHostCookie>> = gson.fromJson(raw, type) ?: return
            val now = System.currentTimeMillis()
            loaded.forEach { (domain, map) ->
                val active = ConcurrentHashMap<String, StoredHostCookie>()
                map.forEach { (name, cookie) ->
                    if (cookie.expiresAtMs > now && cookie.value.isNotBlank()) {
                        active[name] = cookie
                    }
                }
                if (active.isNotEmpty()) {
                    hostCookieJar[domain.lowercase()] = active
                }
            }
        }
    }

    private fun persistCookiesLocked() {
        val sp = prefs ?: return
        runCatching {
            val now = System.currentTimeMillis()
            val snapshot = LinkedHashMap<String, Map<String, StoredHostCookie>>()
            hostCookieJar.forEach { (domain, map) ->
                val valid = map.filterValues { it.expiresAtMs > now && it.value.isNotBlank() }
                if (valid.isNotEmpty()) {
                    snapshot[domain] = valid
                }
            }
            sp.edit().putString(KEY_HOST_COOKIES, gson.toJson(snapshot)).apply()
        }
    }

    private fun extractHost(url: String): String? {
        return runCatching { URI(url).host?.lowercase()?.removePrefix("www.") }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun domainMatches(requestHost: String, storedDomain: String): Boolean {
        return requestHost == storedDomain || requestHost.endsWith(".$storedDomain")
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
     * Parses and stores a `"k1=v1; k2=v2"` cookie header (e.g. `cf_clearance`) into both
     * the persistent domain cookie jar and Android WebView [CookieManager].
     */
    fun storeWafCookies(url: String, cookieHeader: String, ttlMs: Long = DEFAULT_SESSION_TTL_MS) {
        val host = extractHost(url) ?: return
        if (cookieHeader.isBlank()) return
        val expiresAt = System.currentTimeMillis() + ttlMs
        val parsedPairs = parseCookieString(cookieHeader)
        if (parsedPairs.isEmpty()) return

        synchronized(this) {
            val domainMap = hostCookieJar.getOrPut(host) { ConcurrentHashMap() }
            parsedPairs.forEach { (name, value) ->
                domainMap[name] = StoredHostCookie(value = value, expiresAtMs = expiresAt)
            }
            persistCookiesLocked()
        }

        val cm = cookieManager
        if (cm != null) {
            runCatching {
                parsedPairs.forEach { (name, value) ->
                    cm.setCookie(url, "$name=$value; Path=/")
                }
                cm.flush()
            }
        }
    }

    /**
     * Extracts merged active cookies (`CookieManager` + persistent WAF jar) for [url].
     */
    fun getCookie(url: String): String? {
        val host = extractHost(url)
        val merged = LinkedHashMap<String, String>()
        val now = System.currentTimeMillis()

        if (host != null) {
            hostCookieJar.forEach { (domain, cookies) ->
                if (domainMatches(host, domain)) {
                    cookies.forEach { (name, stored) ->
                        if (stored.expiresAtMs > now && stored.value.isNotBlank()) {
                            merged[name] = stored.value
                        }
                    }
                }
            }
        }

        val platformRaw = runCatching { cookieManager?.getCookie(url) }.getOrNull()
        if (!platformRaw.isNullOrBlank()) {
            parseCookieString(platformRaw).forEach { (k, v) ->
                merged[k] = v
            }
        }

        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }.takeIf { it.isNotBlank() }
    }

    /**
     * Combines persisted/WAF cookies with caller-supplied cookies (caller cookies win on name clashes).
     */
    fun mergeCookieHeaders(url: String, suppliedCookie: String?): String? {
        val merged = LinkedHashMap<String, String>()
        getCookie(url)?.let { jarStr ->
            parseCookieString(jarStr).forEach { (k, v) -> merged[k] = v }
        }
        if (!suppliedCookie.isNullOrBlank()) {
            parseCookieString(suppliedCookie).forEach { (k, v) -> merged[k] = v }
        }
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }.takeIf { it.isNotBlank() }
    }

    private fun parseCookieString(raw: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        raw.split(";").forEach { part ->
            val eq = part.indexOf('=')
            if (eq > 0) {
                val name = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (name.isNotBlank()) {
                    map[name] = value
                }
            }
        }
        return map
    }

    /**
     * Sets a cookie string for a domain or URL.
     */
    fun setCookie(url: String, cookieValue: String) {
        val host = extractHost(url)
        val eq = cookieValue.substringBefore(';').indexOf('=')
        if (host != null && eq > 0) {
            val pair = cookieValue.substringBefore(';')
            val name = pair.substring(0, eq).trim()
            val value = pair.substring(eq + 1).trim()
            if (name.isNotBlank()) {
                synchronized(this) {
                    hostCookieJar.getOrPut(host) { ConcurrentHashMap() }[name] =
                        StoredHostCookie(value, System.currentTimeMillis() + DEFAULT_SESSION_TTL_MS)
                    persistCookiesLocked()
                }
            }
        }
        val cm = cookieManager ?: return
        runCatching {
            cm.setCookie(url, cookieValue)
            flush()
        }
    }

    /**
     * Removes a single cookie by name for any matching domain entry and expires it in WebView.
     */
    fun removeHostCookie(url: String, cookieName: String) {
        val host = extractHost(url) ?: return
        synchronized(this) {
            hostCookieJar.forEach { (domain, map) ->
                if (domainMatches(host, domain)) {
                    map.remove(cookieName)
                }
            }
            persistCookiesLocked()
        }
        val cm = cookieManager ?: return
        runCatching {
            cm.setCookie(url, "$cookieName=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
            flush()
        }
    }

    /**
     * Clears all cookies (useful on session reset or testing).
     */
    fun clearAll() {
        synchronized(this) {
            hostCookieJar.clear()
            prefs?.edit()?.remove(KEY_HOST_COOKIES)?.apply()
        }
        val cm = cookieManager ?: return
        runCatching {
            cm.removeAllCookies(null)
            cm.flush()
        }
    }

    /**
     * OkHttp [CookieJar] implementation that transparently synchronizes with [CookieManager]
     * and the persistent WAF cookie store.
     */
    val okHttpCookieJar: CookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val urlString = url.toString()
            val host = url.host.lowercase().removePrefix("www.")
            if (cookies.isNotEmpty()) {
                synchronized(this@CookieSyncManager) {
                    val domainMap = hostCookieJar.getOrPut(host) { ConcurrentHashMap() }
                    val now = System.currentTimeMillis()
                    cookies.forEach { cookie ->
                        val exp = if (cookie.expiresAt > now) cookie.expiresAt else now + DEFAULT_SESSION_TTL_MS
                        domainMap[cookie.name] = StoredHostCookie(cookie.value, exp)
                    }
                    persistCookiesLocked()
                }
            }
            val cm = cookieManager ?: return
            cookies.forEach { cookie ->
                runCatching { cm.setCookie(urlString, cookie.toString()) }
            }
            runCatching { cm.flush() }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val urlString = url.toString()
            val rawCookies = getCookie(urlString) ?: return emptyList()

            return rawCookies.split(";").mapNotNull { part ->
                val trimmed = part.trim()
                if (trimmed.isEmpty()) null
                else Cookie.parse(url, trimmed)
            }
        }
    }
}
