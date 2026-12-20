package com.oam.zenithmovies.data.provider

import android.content.Context
import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonParser
import com.oam.zenithmovies.core.network.CookieSyncManager
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.core.network.WafResolver
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.player.AudioLanguageDetector
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Shared dynamic URL registry lookup, quality/audio tagging, and cloud-locker resolution adapter
 * used by [HdHub4uProvider] and [MoviesModProvider] without altering [VegaMoviesProvider].
 */
internal object ProviderCloudSupport {

    private const val TAG = "ProviderCloudSupport"
    private const val URLS_ENDPOINT =
        "https://raw.githubusercontent.com/Zenda-Cross/vega-providers/refs/heads/main/urls.json"
    private const val URL_CACHE_TTL_MS = 60L * 60L * 1000L

    internal const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private const val PREFS_NAME = "zenith_provider_urls_v1"
    private const val KEY_REGISTRY_JSON = "urls_json"
    private const val KEY_SAVED_AT_MS = "saved_at_ms"

    private val registryCache = ConcurrentHashMap<String, String>()
    private val remoteOverrideUrls = ConcurrentHashMap<String, String>()
    private val registryLock = Any()
    @Volatile
    private var remoteServerConfig = com.oam.zenithmovies.data.remoteconfig.RemoteDefaultServersConfig()
    @Volatile
    private var registryExpiresAtMs: Long = 0L
    @Volatile
    private var appContext: Context? = null

    fun applyRemoteServerConfig(config: com.oam.zenithmovies.data.remoteconfig.RemoteDefaultServersConfig) {
        val prevFallback = remoteServerConfig.registryFallbackUrl
        remoteServerConfig = config
        val nextOverrides = LinkedHashMap<String, String>()
        config.providerUrls.forEach { (key, url) ->
            val cleanKey = key.trim()
            val cleanUrl = url.trim().trimEnd('/')
            if (cleanKey.isNotBlank() && cleanUrl.startsWith("http")) {
                nextOverrides[cleanKey] = cleanUrl
                nextOverrides[cleanKey.lowercase()] = cleanUrl
            }
        }
        remoteOverrideUrls.clear()
        remoteOverrideUrls.putAll(nextOverrides)
        if (config.registryFallbackUrl != prevFallback) {
            registryExpiresAtMs = 0L
        }
    }

    fun getRemoteServerConfig(): com.oam.zenithmovies.data.remoteconfig.RemoteDefaultServersConfig =
        remoteServerConfig

    fun isProviderDisabledRemotely(providerId: String): Boolean {
        val normalized = providerId.trim().lowercase()
        return normalized.isNotBlank() && normalized in remoteServerConfig.disabledProviders
    }

    @Volatile
    internal var cloudResolverOverrideForTest:
        (suspend (candidate: VegaMoviesProvider.VegaReleaseCandidate, isTv: Boolean, episode: Int) -> List<StreamItem>)? = null

    val sharedProviderClient: OkHttpClient by lazy {
        NetworkClient.buildBaseClient()
            .cookieJar(CookieSyncManager.okHttpCookieJar)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val registryClient: OkHttpClient by lazy {
        sharedProviderClient.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    internal fun resetForTest() {
        cloudResolverOverrideForTest = null
        remoteServerConfig = com.oam.zenithmovies.data.remoteconfig.RemoteDefaultServersConfig()
        remoteOverrideUrls.clear()
        registryCache.clear()
        registryExpiresAtMs = 0L
    }

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        runCatching {
            appCtx.assets.open("vega-providers/urls.json").bufferedReader().use { reader ->
                val bundled = parseRegistryJson(reader.readText())
                bundled.forEach { (k, v) -> registryCache.putIfAbsent(k, v) }
            }
        }
        runCatching {
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedJson = prefs.getString(KEY_REGISTRY_JSON, null).orEmpty()
            val savedAt = prefs.getLong(KEY_SAVED_AT_MS, 0L)
            if (savedJson.isNotBlank()) {
                val parsed = parseRegistryJson(savedJson)
                if (parsed.isNotEmpty()) {
                    registryCache.putAll(parsed)
                    if (savedAt > 0L) {
                        registryExpiresAtMs = savedAt + URL_CACHE_TTL_MS
                    }
                }
            }
        }
    }

    fun prefetchDynamicUrls(client: OkHttpClient = registryClient) {
        ensureDynamicRegistryLoaded(force = false, client = client)
    }

    internal fun parseRegistryJson(raw: String): Map<String, String> {
        val root = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull() ?: return emptyMap()
        val parsed = LinkedHashMap<String, String>()
        for ((entryKey, value) in root.entrySet()) {
            val url = value?.takeIf { it.isJsonObject }?.asJsonObject
                ?.get("url")?.takeIf { it.isJsonPrimitive }?.asString
                ?.trim()?.trimEnd('/')
                ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            if (!url.isNullOrBlank()) {
                parsed[entryKey] = url
            }
        }
        return parsed
    }

    fun ensureDynamicRegistryLoaded(
        force: Boolean = false,
        client: OkHttpClient = registryClient
    ) {
        val now = System.currentTimeMillis()
        if (!force && now < registryExpiresAtMs && registryCache.isNotEmpty()) {
            return
        }
        synchronized(registryLock) {
            val innerNow = System.currentTimeMillis()
            if (!force && innerNow < registryExpiresAtMs && registryCache.isNotEmpty()) {
                return
            }
            try {
                val effectiveClient = if (client === sharedProviderClient) registryClient else client
                val targetRegistryUrl = remoteServerConfig.registryFallbackUrl
                    ?.takeIf { it.startsWith("https://", ignoreCase = true) }
                    ?: URLS_ENDPOINT
                val req = Request.Builder()
                    .url(targetRegistryUrl)
                    .header("User-Agent", DESKTOP_USER_AGENT)
                    .build()
                effectiveClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val raw = resp.body?.string().orEmpty()
                        val parsed = parseRegistryJson(raw)
                        if (parsed.isNotEmpty()) {
                            registryCache.putAll(parsed)
                            registryExpiresAtMs = innerNow + URL_CACHE_TTL_MS
                            runCatching {
                                appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()
                                    ?.putString(KEY_REGISTRY_JSON, raw)
                                    ?.putLong(KEY_SAVED_AT_MS, innerNow)
                                    ?.apply()
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Dynamic provider registry fetch notice: ${e.message}")
            }
        }
    }

    fun getDynamicUrl(
        key: String,
        defaultUrl: String,
        client: OkHttpClient = registryClient
    ): String {
        val remoteOverride = remoteOverrideUrls[key] ?: remoteOverrideUrls[key.lowercase()]
        if (!remoteOverride.isNullOrBlank()) {
            return remoteOverride
        }
        val now = System.currentTimeMillis()
        if (now < registryExpiresAtMs) {
            registryCache[key]?.let { return it }
        }
        ensureDynamicRegistryLoaded(force = false, client = client)
        return registryCache[key] ?: defaultUrl
    }

    fun isCloudflareChallenge(html: String?): Boolean {
        if (html.isNullOrBlank()) return false
        return Regex(
            """<title>\s*(?:Just a moment|Attention Required)[^<]*</title>|id=["']challenge-form["']|id=["']cf-challenge-running["']|class=["'][^"']*cf-turnstile[^"']*["']""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(html)
    }

    @Volatile
    internal var allowInteractiveWafPrompt: Boolean = true

    /**
     * Fetches HTML/JSON with shared persisted WAF cookies and triggers interactive WebView clearance
     * via [WafResolver] when HTTP 403/503 or a Cloudflare challenge page is encountered.
     */
    fun fetchHtmlWithWafFallback(
        url: String,
        referer: String,
        client: OkHttpClient = sharedProviderClient,
        extraCookie: String? = null,
        acceptHeader: String = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        allowWafPrompt: Boolean = (client === sharedProviderClient)
    ): String? {
        fun buildRequest(cookieHeader: String?, userAgent: String = DESKTOP_USER_AGENT): Request {
            return Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Referer", referer)
                .header("Accept", acceptHeader)
                .apply {
                    if (!cookieHeader.isNullOrBlank()) {
                        header("Cookie", cookieHeader)
                    }
                }
                .build()
        }

        val initialCookie = CookieSyncManager.mergeCookieHeaders(url, extraCookie)
        return try {
            client.newCall(buildRequest(initialCookie)).execute().use { resp ->
                val body = resp.body?.string()
                val isCfChallenge = isCloudflareChallenge(body) ||
                    resp.header("cf-mitigated").equals("challenge", ignoreCase = true) ||
                    ((resp.code == 403 || resp.code == 503) &&
                        (body.orEmpty().contains("cloudflare", ignoreCase = true) ||
                            resp.header("Server").orEmpty().contains("cloudflare", ignoreCase = true)))
                if (!isCfChallenge) {
                    return if (resp.isSuccessful) body else null
                }
                if (!allowWafPrompt || !allowInteractiveWafPrompt) {
                    return null
                }
                Log.w(TAG, "WAF/Cloudflare challenge (${resp.code}) for $url; invoking WafResolver...")
                val wafResult = kotlinx.coroutines.runBlocking {
                    WafResolver.resolve(
                        url = url,
                        headers = mapOf(
                            "User-Agent" to DESKTOP_USER_AGENT,
                            "Referer" to referer
                        ),
                        waitForCookie = "cf_clearance",
                        title = "Cloudflare Verification",
                        description = "Complete verification to continue resolving streams."
                    )
                }
                if (wafResult.cookies.isNotBlank()) {
                    CookieSyncManager.storeWafCookies(url, wafResult.cookies)
                }
                if (wafResult.html.isNotBlank() && !isCloudflareChallenge(wafResult.html)) {
                    return wafResult.html
                }
                val retryCookie = CookieSyncManager.mergeCookieHeaders(url, wafResult.cookies.ifBlank { extraCookie })
                val retryUa = wafResult.userAgent.ifBlank { DESKTOP_USER_AGENT }
                client.newCall(buildRequest(retryCookie, retryUa)).execute().use { retryResp ->
                    val retryBody = retryResp.body?.string()
                    if (retryResp.isSuccessful && !isCloudflareChallenge(retryBody)) retryBody else null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "fetchHtmlWithWafFallback notice for $url: ${e.message}")
            null
        }
    }

    fun normalizeQualityBadge(text: String): String {
        val lower = text.lowercase()
        return when {
            lower.contains("2160p") || lower.contains("4k") -> "4K"
            lower.contains("1080p") -> "1080p"
            lower.contains("720p") -> "720p"
            lower.contains("480p") -> "480p"
            lower.contains("360p") -> "360p"
            else -> "HD"
        }
    }

    fun qualityRank(badgeOrText: String): Int = when (normalizeQualityBadge(badgeOrText)) {
        "4K" -> 4
        "1080p" -> 3
        "720p" -> 2
        "480p" -> 1
        else -> 0
    }

    fun inferAudioSummary(text: String): String {
        val detected = AudioLanguageDetector.detectLanguagesFromText(text)
        return AudioLanguageDetector.buildAudioBadge(detected, text)
    }

    fun buildDirectStream(
        url: String,
        serverName: String,
        title: String,
        qualityBadge: String,
        providerId: String,
        providerName: String,
        headers: Map<String, String> = emptyMap(),
        mimeTypeOverride: String? = null
    ): StreamItem {
        val detected = AudioLanguageDetector.detectLanguagesFromText(title)
        val isMulti = detected.size > 1 ||
            title.contains("Dual", true) ||
            title.contains("Multi", true)
        val audioBadge = AudioLanguageDetector.buildAudioBadge(detected, "")
        val lowerUrl = url.lowercase()
        val (mediaType, mimeType) = when {
            mimeTypeOverride != null -> {
                val mt = when (mimeTypeOverride) {
                    MimeTypes.APPLICATION_M3U8 -> StreamMediaType.HLS
                    MimeTypes.APPLICATION_MPD -> StreamMediaType.DASH
                    else -> StreamMediaType.PROGRESSIVE
                }
                mt to mimeTypeOverride
            }
            lowerUrl.contains(".m3u8") -> StreamMediaType.HLS to MimeTypes.APPLICATION_M3U8
            lowerUrl.contains(".mpd") -> StreamMediaType.DASH to MimeTypes.APPLICATION_MPD
            lowerUrl.contains(".mp4") -> StreamMediaType.PROGRESSIVE to MimeTypes.VIDEO_MP4
            else -> StreamMediaType.PROGRESSIVE to MimeTypes.VIDEO_MATROSKA
        }
        return StreamItem(
            url = url,
            headers = headers,
            mediaType = mediaType,
            mimeType = mimeType,
            title = title,
            providerId = providerId,
            providerName = providerName,
            serverName = serverName,
            qualityBadge = qualityBadge,
            audioInfo = audioBadge,
            audioLanguages = detected,
            isMultiAudio = isMulti,
            isDirectFile = mediaType == StreamMediaType.PROGRESSIVE
        )
    }

    suspend fun resolveCandidateCloudStreams(
        candidate: VegaMoviesProvider.VegaReleaseCandidate,
        isTv: Boolean,
        episode: Int,
        providerId: String,
        providerName: String,
        client: OkHttpClient = sharedProviderClient
    ): List<StreamItem> {
        val override = cloudResolverOverrideForTest
        val raw = if (override != null) {
            override(candidate, isTv, episode)
        } else {
            VegaMoviesProvider.resolveReleaseToStreams(candidate, isTv, episode)
        }
        return sanitizeCloudStreams(
            raw = raw,
            providerId = providerId,
            providerName = providerName,
            verifyPixeldrain = (override == null),
            client = client
        )
    }

    /**
     * Unwraps `hbplay.pages.dev/?u=<base64>` player wrappers into direct media URLs,
     * promotes T3/FSLv2 `r2.cloudflarestorage.com` streams to `CF Storage` (separating
     * the rate-limited `FSL` mirror bucket into `CF Mirror`), drops HTML/archive wrapper
     * links, and filters dead `pixeldrain` 404 placeholders.
     */
    internal fun sanitizeCloudStreams(
        raw: List<StreamItem>,
        providerId: String,
        providerName: String,
        verifyPixeldrain: Boolean = false,
        client: OkHttpClient = sharedProviderClient
    ): List<StreamItem> {
        val cleaned = mutableListOf<StreamItem>()
        val seenUrls = mutableSetOf<String>()

        for (item in raw) {
            var currentUrl = item.url.trim()
            var currentServer = item.serverName

            if (currentUrl.contains("hbplay.pages.dev", ignoreCase = true) ||
                currentUrl.contains("play4u.pages.dev", ignoreCase = true)
            ) {
                val unwrapped = decodeBase64QueryParam(currentUrl, "u") ?: continue
                currentUrl = unwrapped
                currentServer = classifyR2OrWorkerServer(currentUrl, defaultWorkerName = "CF Worker")
            }

            if (isNonPlayableArchiveOrWrapperUrl(currentUrl)) {
                continue
            }

            if (currentServer.equals("GDrive (download only)", ignoreCase = true)) {
                if (isCloudflareR2Url(currentUrl)) {
                    currentServer = classifyR2OrWorkerServer(currentUrl, defaultWorkerName = "CF Storage")
                } else if (!currentUrl.contains("googleusercontent.com", true)) {
                    continue
                }
            } else if (isCloudflareR2Url(currentUrl) && isThrottledFslR2Url(currentUrl)) {
                currentServer = "CF Mirror"
            }

            if (verifyPixeldrain && currentUrl.contains("pixeldrain.", ignoreCase = true)) {
                if (!isDirectMediaReachable(currentUrl, client)) continue
            }

            if (seenUrls.add(currentUrl)) {
                cleaned.add(
                    item.copy(
                        url = currentUrl,
                        serverName = currentServer,
                        providerId = providerId,
                        providerName = providerName
                    )
                )
            }
        }
        return cleaned.sortedByDescending { streamReliabilityScore(it) }
    }

    internal fun isCloudflareR2Url(url: String): Boolean {
        return url.contains("r2.cloudflarestorage.com", true) || url.contains(".r2.dev", true)
    }

    internal fun isThrottledFslR2Url(url: String): Boolean {
        return url.contains("ea440757db08188919db6927408e5661", true)
    }

    internal fun classifyR2OrWorkerServer(url: String, defaultWorkerName: String): String {
        return when {
            isCloudflareR2Url(url) -> if (isThrottledFslR2Url(url)) "CF Mirror" else "CF Storage"
            else -> defaultWorkerName
        }
    }

    internal fun isNonPlayableArchiveOrWrapperUrl(url: String): Boolean {
        val lower = url.lowercase()
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        return (lower.contains("pixel.") && lower.contains(".workers.dev/?id=")) ||
            pathOnly.endsWith(".zip") ||
            pathOnly.endsWith(".rar") ||
            pathOnly.endsWith(".7z") ||
            pathOnly.endsWith(".tar") ||
            pathOnly.endsWith(".ac3") ||
            pathOnly.endsWith(".dts")
    }

    internal fun isWorkersDevUrl(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()
        return host == "workers.dev" || host.endsWith(".workers.dev")
    }

    internal fun isLowReliabilityOrNoRangeStream(serverName: String, url: String): Boolean {
        val server = serverName.trim()
        return server.equals("GDrive (download only)", ignoreCase = true) ||
            server.equals("Instant Download", ignoreCase = true) ||
            server.equals("CF Mirror", ignoreCase = true) ||
            server.equals("CF Worker", ignoreCase = true) ||
            isWorkersDevUrl(url) ||
            url.contains("googleusercontent.com", ignoreCase = true)
    }

    /**
     * Scores mirror reliability within a quality tier so fast range-capable CDNs
     * (`FSLv2` / `T3` `CF Storage`, `Pixeldrain`, `Gofile`) consistently outrank
     * throttled R2 mirrors (`CF Mirror`), quota-prone `CF Worker` proxies, and
     * non-range `GDrive` URLs.
     */
    internal fun streamReliabilityScore(stream: StreamItem): Int {
        val server = stream.serverName.trim()
        return when {
            server.equals("GDrive (download only)", ignoreCase = true) ||
                server.equals("Instant Download", ignoreCase = true) ||
                stream.url.contains("googleusercontent.com", ignoreCase = true) -> 150
            server.equals("CF Storage", ignoreCase = true) -> {
                if (isThrottledFslR2Url(stream.url)) 620
                else if (stream.url.contains("t3", ignoreCase = true)) 880
                else 950
            }
            server.equals("Pixeldrain", ignoreCase = true) -> 790
            server.equals("Gofile", ignoreCase = true) -> 760
            server.equals("CF Mirror", ignoreCase = true) -> 620
            server.equals("HDStream4u HLS", ignoreCase = true) -> 600
            server.equals("filepress", ignoreCase = true) -> 580
            server.equals("FastDl", ignoreCase = true) || server.equals("HubCdn", ignoreCase = true) -> 540
            server.equals("CF Worker", ignoreCase = true) || isWorkersDevUrl(stream.url) -> 480
            else -> 400
        }
    }

    internal fun decodeBase64QueryParam(url: String, paramName: String): String? {
        return runCatching {
            val rawQuery = URI(url).rawQuery.orEmpty()
            val encoded = rawQuery.split("&")
                .mapNotNull { part ->
                    val eq = part.indexOf('=')
                    if (eq <= 0) null
                    else part.substring(0, eq) to java.net.URLDecoder.decode(part.substring(eq + 1), "UTF-8")
                }
                .firstOrNull { it.first == paramName }
                ?.second
                ?: return null
            val padded = encoded + "=".repeat((4 - encoded.length % 4) % 4)
            val decoded = String(java.util.Base64.getDecoder().decode(padded), java.nio.charset.StandardCharsets.UTF_8).trim()
            decoded.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        }.getOrNull()
    }

    private fun isDirectMediaReachable(url: String, client: OkHttpClient = sharedProviderClient): Boolean {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Range", "bytes=0-0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) return false
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                !contentType.contains("text/html")
            }
        } catch (_: Exception) {
            false
        }
    }

    fun resolveAbsoluteUrl(href: String, baseOrPageUrl: String): String? {
        val trimmed = href.trim()
        if (trimmed.isBlank() || trimmed.startsWith("#") || trimmed.startsWith("javascript:", true)) {
            return null
        }
        return runCatching {
            val resolved = URI(baseOrPageUrl).resolve(trimmed).toString()
            resolved.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        }.getOrNull()
    }
}
