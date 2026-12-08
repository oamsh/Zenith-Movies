package com.oam.zenithmovies.data.provider

import android.annotation.SuppressLint
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.media3.common.MimeTypes
import com.google.gson.JsonParser
import com.oam.zenithmovies.ZenithApp
import com.oam.zenithmovies.core.network.UserAgent
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * Parameterized configuration for iframe/embed providers whose streams are resolved by an
 * HTML5 player inside an isolated off-screen Android [WebView].
 */
internal data class EmbedProviderConfig(
    val providerId: String,
    val providerName: String,
    val serverPrefix: String,
    val baseUrl: String,
    val allowedHosts: Set<String>,
    val autoplayQuery: String = "autoplay=true",
    val timeoutMs: Long = 12_000L
)

/**
 * Shared off-screen Android [WebView] media sniffer for embed providers (VidLink, VidFast, etc.).
 *
 * Handles:
 * - Single-flight deduplication and serialized WebView creation via [webViewMutex].
 * - Ad/popup blocking and strict main-frame host pinning.
 * - Early fail-fast abort on CAPTCHA / Cloudflare Turnstile / anti-bot challenges (no bypass).
 * - Network interception for `.m3u8` / `.mpd` / `.mp4` / `.mkv` manifests and `.vtt` / `.srt` subtitles.
 * - Safe playback header & cookie forwarding for Media3 ExoPlayer.
 */
internal object WebViewEmbedSniffer {

    private const val TAG = "WebViewEmbedSniffer"
    private const val POST_CAPTURE_GRACE_MS = 900L
    private const val AUTOPLAY_POLL_INTERVAL_MS = 1_100L

    private val snifferScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val webViewMutex = Mutex()
    private val inFlightRequests = ConcurrentHashMap<String, Deferred<List<StreamItem>>>()

    private val AD_OR_TRACKER_HOST_TOKENS = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "histats.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "adsterra.com",
        "highperformanceformat.com",
        "exoclick.com",
        "trafficjunky.com",
        "juicyads.com",
        "onclickalgo.com",
        "acscdn.com",
        "mc.yandex.ru",
        "yandex.ru",
        "scorecardresearch.com",
        "quantserve.com",
        "taboola.com",
        "outbrain.com",
        "criteo.com",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "adnxs.com",
        "smartadserver.com",
        "adsco.re",
        "betterbannerscloud.com",
        "tsyndicate.com",
        "realsrv.com"
    )

    private val CHALLENGE_URL_TOKENS = listOf(
        "challenges.cloudflare.com",
        "/cdn-cgi/challenge-platform",
        "hcaptcha.com",
        "recaptcha.net",
        "google.com/recaptcha"
    )

    private val NON_VIDEO_EXTENSIONS = setOf(
        "js", "mjs", "css", "html", "htm", "png", "jpg", "jpeg", "webp",
        "gif", "svg", "ico", "woff", "woff2", "ttf", "eot", "otf",
        "json", "wasm", "vtt", "srt", "ass", "ssa", "ts", "m4s",
        "aac", "mp3", "xml", "txt", "map"
    )

    private val IGNORED_REQUEST_HEADER_KEYS = setOf(
        "host",
        "content-length",
        "connection",
        "accept-encoding",
        "accept-language",
        "upgrade-insecure-requests",
        "priority",
        "cache-control",
        "pragma",
        "te"
    )

    internal data class CapturedStreamCandidate(
        val url: String,
        val mediaType: StreamMediaType,
        val mimeType: String,
        val headers: Map<String, String>,
        val cookie: String?,
        val qualityBadge: String,
        val orderIndex: Int
    )

    suspend fun extractStreams(
        config: EmbedProviderConfig,
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> {
        if (tmdbId <= 0) return emptyList()
        val safeSeason = season.coerceAtLeast(1)
        val safeEpisode = episode.coerceAtLeast(1)
        val requestKey = "${config.providerId}:$tmdbId:$isTv:$safeSeason:$safeEpisode"

        val existingDeferred = inFlightRequests[requestKey]
        if (existingDeferred != null && existingDeferred.isActive) {
            val sharedResult = runCatching { existingDeferred.await() }.getOrDefault(emptyList())
            sharedResult.forEach(onStreamFound)
            return sharedResult
        }

        val jobDeferred = CompletableDeferred<List<StreamItem>>()
        val raced = inFlightRequests.putIfAbsent(requestKey, jobDeferred)
        if (raced != null && raced.isActive) {
            val sharedResult = runCatching { raced.await() }.getOrDefault(emptyList())
            sharedResult.forEach(onStreamFound)
            return sharedResult
        }

        snifferScope.launch {
            val resolved = try {
                webViewMutex.withLock {
                    sniffStreamsViaWebView(
                        config = config,
                        tmdbId = tmdbId,
                        title = title,
                        isTv = isTv,
                        season = safeSeason,
                        episode = safeEpisode
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "${config.providerName} extraction notice for tmdb=$tmdbId: ${e.message}")
                emptyList()
            } finally {
                inFlightRequests.remove(requestKey, jobDeferred)
            }
            jobDeferred.complete(resolved)
        }

        val result = jobDeferred.await()
        result.forEach(onStreamFound)
        return result
    }

    fun buildEmbedUrl(
        config: EmbedProviderConfig,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): String {
        val safeSeason = season.coerceAtLeast(1)
        val safeEpisode = episode.coerceAtLeast(1)
        val base = config.baseUrl.trimEnd('/')
        val querySuffix = config.autoplayQuery.takeIf { it.isNotBlank() }?.let { "?$it" }.orEmpty()
        return if (isTv) {
            "$base/tv/$tmdbId/$safeSeason/$safeEpisode$querySuffix"
        } else {
            "$base/movie/$tmdbId$querySuffix"
        }
    }

    fun isAllowedEmbedNavigation(url: String, allowedHosts: Set<String>): Boolean {
        if (url == "about:blank") return true
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return false
        return allowedHosts.any { allowed ->
            val norm = allowed.lowercase()
            host == norm || host.endsWith(".$norm")
        }
    }

    fun isBlockedAdOrTrackerUrl(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()
        val lower = url.lowercase()
        if (AD_OR_TRACKER_HOST_TOKENS.any { token -> host == token || host.endsWith(".$token") || lower.contains(token) }) {
            return true
        }
        return lower.contains("/ads/") ||
            lower.contains("doubleclick") ||
            lower.contains("popunder") ||
            lower.contains("vast.xml") ||
            lower.contains("/vmap")
    }

    fun isBotChallengeUrl(url: String): Boolean {
        val lower = url.lowercase()
        return CHALLENGE_URL_TOKENS.any { lower.contains(it) }
    }

    fun classifyStreamUrl(url: String): Pair<StreamMediaType, String>? {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return null
        }
        if (isBlockedAdOrTrackerUrl(url) || isBotChallengeUrl(url)) return null

        val lower = url.lowercase()
        if (lower.contains("thumbnail") ||
            lower.contains("sprite") ||
            lower.contains("storyboard") ||
            lower.contains("trailer") ||
            lower.contains("teaser") ||
            lower.contains("audio-only") ||
            lower.contains("/audio/") ||
            lower.endsWith("/a1.m3u8") ||
            lower.contains("/a1.m3u8?")
        ) {
            return null
        }

        val uri = runCatching { URI(url) }.getOrNull()
        val rawPath = (uri?.path ?: lower.substringBefore('?').substringBefore('#')).lowercase()
        val rawQuery = (uri?.rawQuery ?: "").lowercase()
        val lastSegment = rawPath.substringAfterLast('/')
        val ext = if ('.' in lastSegment) lastSegment.substringAfterLast('.') else ""

        if (ext in NON_VIDEO_EXTENSIONS) {
            return null
        }

        return when {
            ext == "mpd" || rawPath.contains(".mpd") ->
                StreamMediaType.DASH to MimeTypes.APPLICATION_MPD
            ext == "mkv" ->
                StreamMediaType.PROGRESSIVE to MimeTypes.VIDEO_MATROSKA
            ext == "mp4" ->
                StreamMediaType.PROGRESSIVE to MimeTypes.VIDEO_MP4
            ext == "m3u8" ||
                ext == "m3u" ||
                rawPath.contains(".m3u8") ||
                rawPath.contains("/getm3u8") ||
                rawQuery.contains(".m3u8") ||
                rawPath.endsWith("/master") ||
                rawPath.endsWith("/playlist") ->
                StreamMediaType.HLS to MimeTypes.APPLICATION_M3U8
            else -> null
        }
    }

    fun inferQualityBadge(url: String): String {
        val lower = url.lowercase()
        return when {
            Regex("""(?:^|[^0-9])(2160p?|4k|uhd)(?:[^0-9]|$)""").containsMatchIn(lower) -> "4K"
            Regex("""(?:^|[^0-9])1080p?(?:[^0-9]|$)""").containsMatchIn(lower) -> "1080p"
            Regex("""(?:^|[^0-9])720p?(?:[^0-9]|$)""").containsMatchIn(lower) -> "720p"
            Regex("""(?:^|[^0-9])480p?(?:[^0-9]|$)""").containsMatchIn(lower) -> "480p"
            Regex("""(?:^|[^0-9])360p?(?:[^0-9]|$)""").containsMatchIn(lower) -> "360p"
            else -> "Auto"
        }
    }

    fun extractSafePlaybackHeaders(
        rawHeaders: Map<String, String>?,
        embedReferer: String,
        fallbackOrigin: String,
        fallbackUserAgent: String
    ): Map<String, String> {
        val cleaned = LinkedHashMap<String, String>()
        var capturedReferer = ""
        var capturedOrigin = ""
        var capturedUa = ""

        rawHeaders?.forEach { (rawKey, rawVal) ->
            val key = rawKey.trim()
            val value = rawVal.trim()
            val lower = key.lowercase()
            if (key.isBlank() || value.isBlank()) return@forEach
            if (lower in IGNORED_REQUEST_HEADER_KEYS || lower.startsWith("sec-")) return@forEach

            when (lower) {
                "referer" -> capturedReferer = value
                "origin" -> capturedOrigin = value
                "user-agent" -> capturedUa = value
                "cookie" -> Unit
                else -> cleaned[key] = value
            }
        }

        val finalReferer = capturedReferer.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        } ?: embedReferer.ifBlank { "${fallbackOrigin.trimEnd('/')}/" }

        val finalOrigin = capturedOrigin.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        } ?: runCatching {
            val u = URI(finalReferer)
            if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) "${u.scheme}://${u.host}" else fallbackOrigin
        }.getOrDefault(fallbackOrigin)

        cleaned["User-Agent"] = capturedUa.ifBlank { fallbackUserAgent }
        cleaned["Referer"] = finalReferer
        cleaned["Origin"] = finalOrigin
        return cleaned
    }

    fun parseSubtitleCandidate(url: String): SubtitleItem? {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return null
        }
        if (isBlockedAdOrTrackerUrl(url) || isBotChallengeUrl(url)) return null

        val uri = runCatching { URI(url) }.getOrNull()
        val rawPath = (uri?.path ?: url.substringBefore('?').substringBefore('#')).lowercase()
        val rawQuery = (uri?.rawQuery ?: "").lowercase()
        val ext = rawPath.substringAfterLast('/', "").substringAfterLast('.', "")

        val mimeType = when {
            ext == "vtt" || rawPath.contains(".vtt") || rawQuery.contains(".vtt") -> MimeTypes.TEXT_VTT
            ext == "srt" || rawPath.contains(".srt") || rawQuery.contains(".srt") -> MimeTypes.APPLICATION_SUBRIP
            ext == "ass" || ext == "ssa" || rawPath.contains(".ass") || rawPath.contains(".ssa") -> MimeTypes.TEXT_SSA
            else -> return null
        }

        val queryParams = parseQueryParams(uri?.rawQuery)
        val rawLang = queryParams["lang"]
            ?: queryParams["language"]
            ?: queryParams["srclang"]
            ?: queryParams["code"]
            ?: inferLangTokenFromPath(rawPath)
        val rawLabel = queryParams["label"]
            ?: queryParams["name"]
            ?: queryParams["title"]

        val normalizedLang = rawLang?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: "und"
        val label = rawLabel?.trim()?.takeIf { it.isNotBlank() } ?: languageDisplayName(normalizedLang)

        return SubtitleItem(
            url = url,
            language = normalizedLang,
            label = label,
            mimeType = mimeType,
            source = SubtitleSource.SERVER
        )
    }

    fun prioritizeAndFilterCapturedStreams(
        config: EmbedProviderConfig,
        candidates: List<CapturedStreamCandidate>,
        subtitles: List<SubtitleItem>,
        title: String
    ): List<StreamItem> {
        if (candidates.isEmpty()) return emptyList()

        val hostsWithMasterPlaylist = candidates
            .filter { isLikelyMasterPlaylistUrl(it.url) }
            .mapNotNull { runCatching { URI(it.url).host?.lowercase() }.getOrNull() }
            .toSet()

        val dedupedSubtitles = subtitles.distinctBy { it.url }

        val filtered = candidates
            .distinctBy { it.url }
            .filter { cand ->
                if (isLikelyMasterPlaylistUrl(cand.url)) return@filter true
                val host = runCatching { URI(cand.url).host?.lowercase() }.getOrNull()
                !(host != null && host in hostsWithMasterPlaylist && cand.mediaType == StreamMediaType.HLS)
            }
            .sortedWith(
                compareBy<CapturedStreamCandidate>(
                    { if (isLikelyMasterPlaylistUrl(it.url)) 0 else 1 },
                    { if (it.mediaType == StreamMediaType.HLS) 0 else if (it.mediaType == StreamMediaType.PROGRESSIVE) 1 else 2 },
                    {
                        when (it.qualityBadge) {
                            "4K" -> 0
                            "1080p" -> 1
                            "720p" -> 2
                            "480p" -> 3
                            "360p" -> 4
                            else -> 5
                        }
                    },
                    { it.orderIndex }
                )
            )
            .take(4)

        return filtered.mapIndexed { idx, cand ->
            val baseServerName = if (cand.qualityBadge != "Auto") {
                "${config.serverPrefix} ${cand.qualityBadge}"
            } else {
                "${config.serverPrefix} Stream"
            }
            val serverName = if (idx == 0) baseServerName else "$baseServerName #${idx + 1}"
            StreamItem(
                url = cand.url,
                headers = cand.headers,
                cookie = cand.cookie,
                mediaType = cand.mediaType,
                mimeType = cand.mimeType,
                title = title.ifBlank { config.providerName },
                subtitles = dedupedSubtitles,
                providerId = config.providerId,
                providerName = config.providerName,
                serverName = serverName,
                qualityBadge = cand.qualityBadge,
                audioInfo = "Original Audio",
                audioLanguages = listOf("en"),
                isMultiAudio = false,
                isDirectFile = cand.mediaType == StreamMediaType.PROGRESSIVE
            )
        }
    }

    private fun isLikelyMasterPlaylistUrl(url: String): Boolean {
        val lower = url.lowercase()
        val path = lower.substringBefore('?')
        return path.contains("master") ||
            path.contains("playlist") ||
            lower.contains("/getm3u8") ||
            (path.contains(".m3u8") && !Regex("""(?:360|480|720|1080|2160)p?""").containsMatchIn(path))
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrNull()?.lowercase() ?: continue
            val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrNull().orEmpty()
            if (v.isNotBlank()) map[k] = v
        }
        return map
    }

    private fun inferLangTokenFromPath(path: String): String? {
        val file = path.substringAfterLast('/')
        val match = Regex("""(?:^|[._-])(en|eng|hi|hin|es|spa|fr|fre|de|ger|pt|ru|ar|ja|ko|zh|ta|te|bn|ml)(?:[._-]|$)""")
            .find(file.lowercase()) ?: return null
        return match.groupValues[1]
    }

    private fun languageDisplayName(code: String): String = when (code.lowercase()) {
        "en", "eng", "english" -> "English"
        "hi", "hin", "hindi" -> "Hindi"
        "es", "spa", "spanish" -> "Spanish"
        "fr", "fre", "french" -> "French"
        "de", "ger", "german" -> "German"
        "ta", "tam", "tamil" -> "Tamil"
        "te", "tel", "telugu" -> "Telugu"
        "bn", "ben", "bengali" -> "Bengali"
        "ml", "mal", "malayalam" -> "Malayalam"
        "ar", "ara", "arabic" -> "Arabic"
        "ja", "jpn", "japanese" -> "Japanese"
        "ko", "kor", "korean" -> "Korean"
        else -> code.uppercase().ifBlank { "Subtitle" }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun sniffStreamsViaWebView(
        config: EmbedProviderConfig,
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<StreamItem> {
        val appContext = runCatching { ZenithApp.instance.applicationContext }.getOrNull() ?: return emptyList()
        val embedUrl = buildEmbedUrl(config, tmdbId, isTv, season, episode)
        val fallbackOrigin = config.baseUrl.trimEnd('/')
        val mainHandler = Handler(Looper.getMainLooper())

        val capturedStreams = mutableListOf<CapturedStreamCandidate>()
        val capturedSubtitles = mutableListOf<SubtitleItem>()
        val captureLock = Any()

        val result = withTimeoutOrNull(config.timeoutMs) {
            suspendCancellableCoroutine<List<StreamItem>> { cont ->
                val finished = AtomicBoolean(false)
                val graceScheduled = AtomicBoolean(false)
                val orderCounter = AtomicInteger(0)
                val webViewHolder = arrayOfNulls<WebView>(1)
                val installedServiceWorker = AtomicBoolean(false)
                var pollRunnable: Runnable? = null

                fun finalizeAndCleanup(abortedByChallenge: Boolean = false) {
                    if (!finished.compareAndSet(false, true)) return
                    mainHandler.post {
                        pollRunnable?.let { mainHandler.removeCallbacks(it) }
                        if (installedServiceWorker.getAndSet(false)) {
                            runCatching { ServiceWorkerController.getInstance().setServiceWorkerClient(null) }
                        }
                        val wv = webViewHolder[0]
                        webViewHolder[0] = null
                        if (wv != null) {
                            runCatching {
                                wv.evaluateJavascript(
                                    "document.querySelectorAll('video,audio').forEach(function(e){e.muted=true;e.pause();});",
                                    null
                                )
                                wv.onPause()
                                wv.stopLoading()
                                wv.loadUrl("about:blank")
                                wv.clearHistory()
                                wv.removeAllViews()
                                wv.destroy()
                            }
                        }
                    }

                    val output = if (abortedByChallenge) {
                        emptyList()
                    } else {
                        synchronized(captureLock) {
                            prioritizeAndFilterCapturedStreams(config, capturedStreams, capturedSubtitles, title)
                        }
                    }
                    if (cont.isActive) {
                        cont.resume(output)
                    }
                }

                fun handleInterceptedRequest(request: WebResourceRequest?): WebResourceResponse? {
                    if (request == null || finished.get()) return null
                    val reqUrl = request.url?.toString()?.trim().orEmpty()
                    if (reqUrl.isBlank()) return null

                    if (isBotChallengeUrl(reqUrl)) {
                        Log.w(TAG, "${config.providerName} challenge URL detected ($reqUrl); aborting without bypass.")
                        finalizeAndCleanup(abortedByChallenge = true)
                        return null
                    }

                    if (isBlockedAdOrTrackerUrl(reqUrl)) {
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }

                    parseSubtitleCandidate(reqUrl)?.let { sub ->
                        synchronized(captureLock) {
                            if (capturedSubtitles.none { it.url == sub.url }) {
                                capturedSubtitles.add(sub)
                            }
                        }
                    }

                    val classified = classifyStreamUrl(reqUrl)
                    if (classified != null) {
                        val (mediaType, mimeType) = classified
                        val activeUa = request.requestHeaders["User-Agent"]
                            ?.takeIf { it.isNotBlank() }
                            ?: UserAgent.MODERN_MOBILE_CHROME
                        val safeHeaders = extractSafePlaybackHeaders(
                            rawHeaders = request.requestHeaders,
                            embedReferer = embedUrl,
                            fallbackOrigin = fallbackOrigin,
                            fallbackUserAgent = activeUa
                        )
                        val cookie = runCatching { CookieManager.getInstance().getCookie(reqUrl) }
                            .getOrNull()?.takeIf { it.isNotBlank() }

                        val candidate = CapturedStreamCandidate(
                            url = reqUrl,
                            mediaType = mediaType,
                            mimeType = mimeType,
                            headers = safeHeaders,
                            cookie = cookie,
                            qualityBadge = inferQualityBadge(reqUrl),
                            orderIndex = orderCounter.getAndIncrement()
                        )
                        synchronized(captureLock) {
                            if (capturedStreams.none { it.url == reqUrl }) {
                                capturedStreams.add(candidate)
                                Log.i(TAG, "Intercepted ${config.providerName} ${mediaType.name} stream: $reqUrl")
                            }
                        }

                        if (graceScheduled.compareAndSet(false, true)) {
                            mainHandler.postDelayed({ finalizeAndCleanup(abortedByChallenge = false) }, POST_CAPTURE_GRACE_MS)
                        }
                    }

                    return null
                }

                cont.invokeOnCancellation {
                    finalizeAndCleanup(abortedByChallenge = true)
                }

                mainHandler.post {
                    if (finished.get()) return@post
                    try {
                        val wv = WebView(appContext).apply {
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                mediaPlaybackRequiresUserGesture = false
                                javaScriptCanOpenWindowsAutomatically = false
                                setSupportMultipleWindows(true)
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                cacheMode = WebSettings.LOAD_DEFAULT
                                userAgentString = UserAgent.MODERN_MOBILE_CHROME
                            }
                            measure(
                                android.view.View.MeasureSpec.makeMeasureSpec(1280, android.view.View.MeasureSpec.EXACTLY),
                                android.view.View.MeasureSpec.makeMeasureSpec(720, android.view.View.MeasureSpec.EXACTLY)
                            )
                            layout(0, 0, 1280, 720)
                        }
                        webViewHolder[0] = wv

                        runCatching {
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
                        }

                        runCatching {
                            ServiceWorkerController.getInstance().setServiceWorkerClient(
                                object : ServiceWorkerClient() {
                                    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                                        return handleInterceptedRequest(request)
                                    }
                                }
                            )
                            installedServiceWorker.set(true)
                        }

                        val jsObserver = """
                            (function() {
                              try {
                                var title = (document.title || "").toLowerCase();
                                if (title.indexOf("just a moment") !== -1 ||
                                    document.querySelector('iframe[src*="challenges.cloudflare.com"], .cf-turnstile, iframe[src*="hcaptcha"], iframe[src*="recaptcha"]')) {
                                  return "CHALLENGE";
                                }
                                var videos = document.querySelectorAll("video, audio");
                                for (var i = 0; i < videos.length; i++) {
                                  videos[i].muted = true;
                                  videos[i].volume = 0;
                                  if (videos[i].tagName === "VIDEO" && videos[i].paused && !videos[i].currentSrc) {
                                    var p = videos[i].play();
                                    if (p && p.catch) p.catch(function(){});
                                  }
                                }
                                var v = document.querySelector("video");
                                var src = (v && (v.currentSrc || v.src)) || "";
                                if (src && src.indexOf("http") === 0 && src.indexOf("blob:") !== 0) {
                                  return "SRC:" + src;
                                }
                              } catch (e) {}
                              return "OK";
                            })();
                        """.trimIndent()

                        pollRunnable = object : Runnable {
                            override fun run() {
                                if (finished.get()) return
                                val activeWv = webViewHolder[0] ?: return
                                activeWv.evaluateJavascript(jsObserver) { raw ->
                                    if (finished.get()) return@evaluateJavascript
                                    val text = raw
                                        ?.takeIf { it != "null" }
                                        ?.let { runCatching { JsonParser.parseString(it).asString }.getOrNull() ?: it.trim('"') }
                                        .orEmpty()
                                    if (text == "CHALLENGE") {
                                        Log.w(TAG, "${config.providerName} page presented a verification challenge; aborting cleanly.")
                                        finalizeAndCleanup(abortedByChallenge = true)
                                        return@evaluateJavascript
                                    }
                                    if (text.startsWith("SRC:")) {
                                        val domUrl = text.removePrefix("SRC:").trim()
                                        val classified = classifyStreamUrl(domUrl)
                                        if (classified != null) {
                                            synchronized(captureLock) {
                                                if (capturedStreams.none { it.url == domUrl }) {
                                                    capturedStreams.add(
                                                        CapturedStreamCandidate(
                                                            url = domUrl,
                                                            mediaType = classified.first,
                                                            mimeType = classified.second,
                                                            headers = extractSafePlaybackHeaders(
                                                                rawHeaders = null,
                                                                embedReferer = embedUrl,
                                                                fallbackOrigin = fallbackOrigin,
                                                                fallbackUserAgent = UserAgent.MODERN_MOBILE_CHROME
                                                            ),
                                                            cookie = runCatching { CookieManager.getInstance().getCookie(domUrl) }.getOrNull(),
                                                            qualityBadge = inferQualityBadge(domUrl),
                                                            orderIndex = orderCounter.getAndIncrement()
                                                        )
                                                    )
                                                }
                                            }
                                            if (graceScheduled.compareAndSet(false, true)) {
                                                mainHandler.postDelayed({ finalizeAndCleanup(abortedByChallenge = false) }, POST_CAPTURE_GRACE_MS)
                                            }
                                        }
                                    }
                                }
                                if (!finished.get()) {
                                    mainHandler.postDelayed(this, AUTOPLAY_POLL_INTERVAL_MS)
                                }
                            }
                        }

                        wv.webChromeClient = object : WebChromeClient() {
                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: android.os.Message?
                            ): Boolean = false

                            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                                result?.cancel()
                                return true
                            }

                            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                                result?.cancel()
                                return true
                            }

                            override fun onJsPrompt(
                                view: WebView?,
                                url: String?,
                                message: String?,
                                defaultValue: String?,
                                result: JsPromptResult?
                            ): Boolean {
                                result?.cancel()
                                return true
                            }

                            override fun onPermissionRequest(request: PermissionRequest?) {
                                request?.deny()
                            }
                        }

                        wv.webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val nextUrl = request?.url?.toString().orEmpty()
                                return if (request?.isForMainFrame == true) {
                                    !isAllowedEmbedNavigation(nextUrl, config.allowedHosts)
                                } else {
                                    isBlockedAdOrTrackerUrl(nextUrl) || isBotChallengeUrl(nextUrl)
                                }
                            }

                            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                return handleInterceptedRequest(request)
                            }

                            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                handler?.cancel()
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                pollRunnable?.let { mainHandler.postDelayed(it, 600L) }
                            }
                        }

                        wv.loadUrl(embedUrl, mapOf("Referer" to "$fallbackOrigin/"))
                    } catch (e: Throwable) {
                        Log.w(TAG, "Failed to initialize ${config.providerName} WebView: ${e.message}")
                        finalizeAndCleanup(abortedByChallenge = true)
                    }
                }
            }
        }

        return result ?: synchronized(captureLock) {
            prioritizeAndFilterCapturedStreams(config, capturedStreams, capturedSubtitles, title)
        }
    }
}
