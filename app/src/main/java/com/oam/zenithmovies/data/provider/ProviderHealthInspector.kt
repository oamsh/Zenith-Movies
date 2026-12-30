package com.oam.zenithmovies.data.provider

import com.oam.zenithmovies.data.repository.StreamPreferencePolicy
import com.oam.zenithmovies.streaming.engine.StreamFastArbiter
import com.oam.zenithmovies.streaming.model.StreamItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Collections
import java.util.concurrent.TimeUnit

enum class ProviderHealthStatus {
    HEALTHY,
    DEGRADED,
    OFFLINE
}

data class ProviderHealthReport(
    val providerId: String,
    val status: ProviderHealthStatus,
    val latencyMs: Long,
    val streamCount: Int = 0,
    val detail: String
)

/**
 * Performs deep health inspection across Zenith's streaming providers:
 * - Direct/API providers run live reference-title extraction + CDN Range probe on the top stream.
 * - Web scrapers run bounded mirror search + locker resolution + CDN Range probe.
 * - Embed sniffer providers verify live player page reachability and anti-bot/Cloudflare gating.
 */
object ProviderHealthInspector {

    private const val REFERENCE_TMDB_ID = 27205
    private const val REFERENCE_IMDB_ID = "tt1375666"
    private const val REFERENCE_TITLE = "Inception"
    private const val REFERENCE_YEAR = "2010"
    private const val NETOUT_REFERENCE_TMDB_ID = 299534
    private const val NETOUT_REFERENCE_TITLE = "Avengers: Endgame"
    private const val DIRECT_TIMEOUT_MS = 12_000L
    private const val SCRAPER_TIMEOUT_MS = 20_000L

    @Volatile
    internal var inspectionOverrideForTest: (suspend (String) -> ProviderHealthReport)? = null

    internal fun resetForTest() {
        inspectionOverrideForTest = null
    }

    private val embedCheckClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .build()
    }

    suspend fun inspectAllProviders(
        providerIds: List<String> = StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER,
        onProviderInspected: (ProviderHealthReport) -> Unit = {}
    ): Map<String, ProviderHealthReport> = withContext(Dispatchers.IO) {
        val semaphore = Semaphore(4)
        val emitLock = Any()
        val prevWafPrompt = ProviderCloudSupport.allowInteractiveWafPrompt
        ProviderCloudSupport.allowInteractiveWafPrompt = false
        try {
            val reports = coroutineScope {
                providerIds.map { id ->
                    async {
                        semaphore.withPermit {
                            val report = inspectionOverrideForTest?.invoke(id)
                                ?: inspectSingleProvider(id)
                            synchronized(emitLock) {
                                onProviderInspected(report)
                            }
                            id to report
                        }
                    }
                }.awaitAll()
            }
            reports.toMap()
        } finally {
            ProviderCloudSupport.allowInteractiveWafPrompt = prevWafPrompt
        }
    }

    internal suspend fun inspectSingleProvider(providerId: String): ProviderHealthReport {
        val normalizedId = providerId.trim().lowercase()
        val startNs = System.nanoTime()
        fun elapsedMs(): Long = TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - startNs).coerceAtLeast(1_000_000L))

        if (ProviderCloudSupport.isProviderDisabledRemotely(normalizedId)) {
            return ProviderHealthReport(
                providerId = providerId,
                status = ProviderHealthStatus.OFFLINE,
                latencyMs = elapsedMs(),
                detail = "Disabled via remote server config"
            )
        }

        if (RemoteJsProviderRunner.hasExtractOverride(normalizedId)) {
            val timeoutMs = if (normalizedId in setOf("vegamovies", "hdhub4u", "moviesmod")) {
                SCRAPER_TIMEOUT_MS
            } else {
                DIRECT_TIMEOUT_MS
            }
            var fellBackToKotlin = false
            val overrideReport = inspectStreamProvider(
                providerId = providerId,
                timeoutMs = timeoutMs,
                startNs = startNs
            ) { onFound ->
                val result = RemoteJsProviderRunner.extractStreamsOrNull(
                    providerId = normalizedId,
                    tmdbId = REFERENCE_TMDB_ID,
                    imdbId = REFERENCE_IMDB_ID,
                    title = REFERENCE_TITLE,
                    year = REFERENCE_YEAR,
                    isTv = false,
                    season = 1,
                    episode = 1,
                    onStreamFound = onFound
                )
                if (result == null) {
                    fellBackToKotlin = true
                    emptyList()
                } else {
                    result
                }
            }
            if (!fellBackToKotlin) return overrideReport
        }

        return when (normalizedId) {
            "vidy", "vidlink", "vidfast" -> inspectEmbedProvider(providerId, normalizedId, startNs)
            "bingeapi" -> {
                val preCooldown = BingeApiProvider.getRemainingRateLimitCooldownSec()
                if (preCooldown > 0L) {
                    val mins = kotlin.math.ceil(preCooldown / 60.0).toInt().coerceAtLeast(1)
                    return ProviderHealthReport(
                        providerId = providerId,
                        status = ProviderHealthStatus.OFFLINE,
                        latencyMs = elapsedMs(),
                        streamCount = 0,
                        detail = "Play limit reached • retry in ~${mins}m"
                    )
                }
                val report = inspectStreamProvider(
                    providerId = providerId,
                    timeoutMs = DIRECT_TIMEOUT_MS,
                    startNs = startNs
                ) { onFound ->
                    BingeApiProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        originalLanguage = "en",
                        singleServerOnly = true,
                        onStreamFound = onFound
                    )
                }
                val postCooldown = BingeApiProvider.getRemainingRateLimitCooldownSec()
                if (report.status == ProviderHealthStatus.OFFLINE && postCooldown > 0L) {
                    val mins = kotlin.math.ceil(postCooldown / 60.0).toInt().coerceAtLeast(1)
                    report.copy(detail = "Play limit reached • retry in ~${mins}m")
                } else {
                    report
                }
            }
            "vegamovies", "hdhub4u", "moviesmod" -> {
                val report = inspectStreamProvider(
                    providerId = providerId,
                    timeoutMs = SCRAPER_TIMEOUT_MS,
                    startNs = startNs
                ) { onFound ->
                    when (normalizedId) {
                        "vegamovies" -> VegaMoviesProvider.extractStreams(
                            imdbId = REFERENCE_IMDB_ID,
                            title = REFERENCE_TITLE,
                            year = REFERENCE_YEAR,
                            isTv = false,
                            season = 1,
                            episode = 1,
                            onStreamFound = onFound
                        )
                        "hdhub4u" -> HdHub4uProvider.extractStreams(
                            imdbId = REFERENCE_IMDB_ID,
                            title = REFERENCE_TITLE,
                            year = REFERENCE_YEAR,
                            isTv = false,
                            season = 1,
                            episode = 1,
                            onStreamFound = onFound
                        )
                        else -> MoviesModProvider.extractStreams(
                            imdbId = REFERENCE_IMDB_ID,
                            title = REFERENCE_TITLE,
                            year = REFERENCE_YEAR,
                            isTv = false,
                            season = 1,
                            episode = 1,
                            onStreamFound = onFound
                        )
                    }
                }
                if (report.status == ProviderHealthStatus.OFFLINE && normalizedId == "moviesmod") {
                    val searchCheckUrl = "${MoviesModProvider.resolveBaseUrl().trimEnd('/')}/search/Inception/page/1/"
                    classifyCloudflareGatedScraper(providerId, searchCheckUrl, startNs) ?: report
                } else {
                    report
                }
            }
            else -> inspectStreamProvider(
                providerId = providerId,
                timeoutMs = DIRECT_TIMEOUT_MS,
                startNs = startNs
            ) { onFound ->
                when (normalizedId) {
                    "moviebox_web" -> inspectMovieBoxWithSeriesFallback(onFound)
                    "freekz" -> FreekzProvider.extractStreams(
                        title = REFERENCE_TITLE,
                        year = REFERENCE_YEAR,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        onStreamFound = onFound
                    )
                    "vidvault" -> VidVaultProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        onStreamFound = onFound
                    )
                    "fmovies" -> FMoviesProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        onStreamFound = onFound
                    )
                    "vegaplay" -> VegaPlayProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        imdbId = REFERENCE_IMDB_ID,
                        title = REFERENCE_TITLE,
                        year = REFERENCE_YEAR,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        onStreamFound = onFound
                    )
                    "castle" -> CastleProvider.extractStreams(
                        title = REFERENCE_TITLE,
                        year = REFERENCE_YEAR,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        onStreamFound = onFound
                    )
                    "cinejoy" -> CinejoyProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        onStreamFound = onFound
                    )
                    "movy" -> MovyProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        year = REFERENCE_YEAR,
                        imdbId = REFERENCE_IMDB_ID,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        onStreamFound = onFound
                    )
                    "netout" -> inspectNetOutWithCatalogFallback(onFound)
                    "bingr" -> BingrProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        onStreamFound = onFound
                    )
                    "zxcstream" -> ZxcStreamProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        year = REFERENCE_YEAR,
                        imdbId = REFERENCE_IMDB_ID,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        onStreamFound = onFound
                    )
                    "vidrift" -> VidRiftProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        originalLanguage = "en",
                        onStreamFound = onFound
                    )
                    "cinesrc" -> CineSrcProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        originalLanguage = "en",
                        onStreamFound = onFound
                    )
                    "vidsrc_mov" -> VidSrcMovProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        imdbId = REFERENCE_IMDB_ID,
                        originalLanguage = "en",
                        onStreamFound = onFound
                    )
                    "vidprime" -> VidPrimeProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        imdbId = REFERENCE_IMDB_ID,
                        originalLanguage = "en",
                        onStreamFound = onFound
                    )
                    "vidrock" -> VidRockProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        imdbId = REFERENCE_IMDB_ID,
                        originalLanguage = "en",
                        onStreamFound = onFound
                    )
                    "seven_movies" -> SevenMoviesProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        onStreamFound = onFound
                    )
                    "arrow_tv" -> ArrowTvProvider.extractStreams(
                        tmdbId = REFERENCE_TMDB_ID,
                        title = REFERENCE_TITLE,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        onStreamFound = onFound
                    )
                    "dahmer_tv" -> DahmerTvProvider.extractStreams(
                        imdbId = REFERENCE_IMDB_ID,
                        title = REFERENCE_TITLE,
                        isTv = false,
                        season = 1,
                        episode = 1,
                        onStreamFound = onFound
                    )
                    else -> emptyList()
                }
            }
        }
    }

    private suspend fun inspectStreamProvider(
        providerId: String,
        timeoutMs: Long,
        startNs: Long,
        extractor: suspend (onFound: (StreamItem) -> Unit) -> List<StreamItem>
    ): ProviderHealthReport {
        val discovered = Collections.synchronizedList(ArrayList<StreamItem>())
        var errorMessage: String? = null
        val completed = withTimeoutOrNull(timeoutMs) {
            try {
                val final = extractor { item ->
                    if (item.url.startsWith("http", ignoreCase = true)) {
                        discovered.add(item)
                    }
                }
                for (item in final) {
                    if (item.url.startsWith("http", ignoreCase = true) && discovered.none { it.url == item.url }) {
                        discovered.add(item)
                    }
                }
                true
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                errorMessage = e.message ?: e.javaClass.simpleName
                true
            }
        } != null

        val streams = synchronized(discovered) { discovered.distinctBy { it.url } }
        return evaluateExtractedStreams(
            providerId = providerId,
            streams = streams,
            timedOut = !completed,
            errorMessage = errorMessage,
            startNs = startNs
        )
    }

    internal suspend fun evaluateExtractedStreams(
        providerId: String,
        streams: List<StreamItem>,
        timedOut: Boolean,
        errorMessage: String?,
        startNs: Long = System.nanoTime(),
        cdnProbe: suspend (StreamItem) -> StreamFastArbiter.ProbeResult = { StreamFastArbiter.probeStream(it) }
    ): ProviderHealthReport {
        val extractMs = TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - startNs).coerceAtLeast(1_000_000L))
        if (streams.isEmpty()) {
            val reason = when {
                timedOut -> "Timed out with 0 streams"
                !errorMessage.isNullOrBlank() -> "Error: ${errorMessage.take(48)}"
                else -> "0 streams returned"
            }
            return ProviderHealthReport(
                providerId = providerId,
                status = ProviderHealthStatus.OFFLINE,
                latencyMs = extractMs,
                streamCount = 0,
                detail = reason
            )
        }

        val probe = runCatching { cdnProbe(streams.first()) }.getOrNull()
        val totalMs = TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - startNs).coerceAtLeast(1_000_000L))
        return if (probe?.isHealthy == true) {
            ProviderHealthReport(
                providerId = providerId,
                status = ProviderHealthStatus.HEALTHY,
                latencyMs = totalMs,
                streamCount = streams.size,
                detail = "${streams.size} stream(s) • CDN ${probe.latencyMs}ms"
            )
        } else {
            val cdnReason = probe?.failureReason?.takeIf { it.isNotBlank() } ?: "CDN check failed"
            ProviderHealthReport(
                providerId = providerId,
                status = ProviderHealthStatus.DEGRADED,
                latencyMs = totalMs,
                streamCount = streams.size,
                detail = "${streams.size} stream(s) • $cdnReason"
            )
        }
    }

    private suspend fun inspectMovieBoxWithSeriesFallback(
        onFound: (StreamItem) -> Unit
    ): List<StreamItem> {
        val primary = MovieBoxWebProvider.extractStreams(
            imdbId = REFERENCE_IMDB_ID,
            title = REFERENCE_TITLE,
            year = REFERENCE_YEAR,
            isTv = false,
            season = 1,
            episode = 1,
            onStreamFound = onFound
        )
        if (primary.isNotEmpty()) return primary
        return MovieBoxWebProvider.extractStreams(
            imdbId = "tt6473300",
            title = "Mirzapur",
            year = "2018",
            isTv = true,
            season = 1,
            episode = 1,
            onStreamFound = onFound
        )
    }

    private suspend fun inspectNetOutWithCatalogFallback(
        onFound: (StreamItem) -> Unit
    ): List<StreamItem> {
        val primary = NetOutProvider.extractStreams(
            tmdbId = NETOUT_REFERENCE_TMDB_ID,
            title = NETOUT_REFERENCE_TITLE,
            isTv = false,
            season = 1,
            episode = 1,
            onStreamFound = onFound
        )
        if (primary.isNotEmpty()) return primary

        val catalogRaw = ProviderCloudSupport.getDynamicUrl(
            "netout_catalog",
            "https://raw.githubusercontent.com/Watchout2025/api/refs/heads/main"
        ).trimEnd('/')
        val latestList = runCatching {
            val req = Request.Builder()
                .url("$catalogRaw/latest.json")
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .build()
            embedCheckClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val arr = com.google.gson.JsonParser.parseString(resp.body?.string().orEmpty()).asJsonArray
                arr.mapNotNull { el ->
                    val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                    val id = obj.get("id")?.takeIf { !it.isJsonNull }?.asString?.toIntOrNull() ?: return@mapNotNull null
                    val title = obj.get("title")?.takeIf { !it.isJsonNull }?.asString.orEmpty().ifBlank { "Sample" }
                    val isTv = obj.get("type")?.takeIf { !it.isJsonNull }?.asString.equals("tv", ignoreCase = true)
                    val s = obj.get("season")?.takeIf { !it.isJsonNull }?.asInt ?: 1
                    val e = obj.get("episode")?.takeIf { !it.isJsonNull }?.asInt ?: 1
                    Triple(id, title, Triple(isTv, s, e))
                }
            }
        }.getOrDefault(emptyList())

        for ((id, title, tvSpec) in latestList.take(3)) {
            val (isTv, s, e) = tvSpec
            val found = NetOutProvider.extractStreams(
                tmdbId = id,
                title = title,
                isTv = isTv,
                season = s,
                episode = e,
                onStreamFound = onFound
            )
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    internal fun classifyCloudflareGatedScraper(
        providerId: String,
        originUrl: String,
        startNs: Long,
        client: OkHttpClient = embedCheckClient
    ): ProviderHealthReport? {
        return runCatching {
            val targetUrl = if (originUrl.contains("://") && originUrl.substringAfter("://").contains('/')) {
                originUrl
            } else {
                "$originUrl/"
            }
            val req = Request.Builder()
                .url(targetUrl)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
            client.newCall(req).execute().use { resp ->
                val elapsed = TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - startNs).coerceAtLeast(1_000_000L))
                val body = resp.body?.string().orEmpty()
                val isCf = ProviderCloudSupport.isCloudflareChallenge(body) ||
                    resp.header("cf-mitigated").equals("challenge", ignoreCase = true)
                if (isCf) {
                    ProviderHealthReport(
                        providerId = providerId,
                        status = ProviderHealthStatus.DEGRADED,
                        latencyMs = elapsed,
                        detail = "Cloudflare gated (verifies on playback)"
                    )
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun inspectEmbedProvider(
        providerId: String,
        normalizedId: String,
        startNs: Long
    ): ProviderHealthReport {
        val (key, defaultBase) = when (normalizedId) {
            "vidy" -> "vidy" to "https://www.vidy.st"
            "vidlink" -> "vidlink" to "https://vidlink.pro"
            else -> "vidfast" to "https://vidfast.vc"
        }
        val base = ProviderCloudSupport.getDynamicUrl(key, defaultBase).trimEnd('/')
        val url = "$base/movie/$REFERENCE_TMDB_ID"
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Referer", "$base/")
                .build()
            embedCheckClient.newCall(req).execute().use { resp ->
                val elapsed = TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - startNs).coerceAtLeast(1_000_000L))
                val body = resp.body?.string().orEmpty()
                when {
                    ProviderCloudSupport.isCloudflareChallenge(body) ||
                        resp.header("cf-mitigated").equals("challenge", ignoreCase = true) -> {
                        ProviderHealthReport(
                            providerId = providerId,
                            status = ProviderHealthStatus.DEGRADED,
                            latencyMs = elapsed,
                            detail = "Cloudflare / Turnstile challenge"
                        )
                    }
                    resp.isSuccessful && body.length > 200 -> {
                        ProviderHealthReport(
                            providerId = providerId,
                            status = ProviderHealthStatus.HEALTHY,
                            latencyMs = elapsed,
                            detail = "Embed page OK • HTTP ${resp.code}"
                        )
                    }
                    else -> {
                        ProviderHealthReport(
                            providerId = providerId,
                            status = ProviderHealthStatus.OFFLINE,
                            latencyMs = elapsed,
                            detail = "HTTP ${resp.code}"
                        )
                    }
                }
            }
        } catch (e: Exception) {
            val elapsed = TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - startNs).coerceAtLeast(1_000_000L))
            ProviderHealthReport(
                providerId = providerId,
                status = ProviderHealthStatus.OFFLINE,
                latencyMs = elapsed,
                detail = e.message?.take(48) ?: "Connection failed"
            )
        }
    }
}
