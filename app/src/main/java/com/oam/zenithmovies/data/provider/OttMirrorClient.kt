package com.oam.zenithmovies.data.provider

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.oam.zenithmovies.BuildConfig
import com.oam.zenithmovies.core.network.AntiCensorshipDns
import com.oam.zenithmovies.core.network.CookieSyncManager
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.core.network.WafResolver
import com.oam.zenithmovies.data.api.TmdbApiService
import com.oam.zenithmovies.data.provider.vega.VegaCatalogSection
import com.oam.zenithmovies.data.provider.vega.VegaDirectLink
import com.oam.zenithmovies.data.provider.vega.VegaEpisode
import com.oam.zenithmovies.data.provider.vega.VegaHomeRow
import com.oam.zenithmovies.data.provider.vega.VegaLinkGroup
import com.oam.zenithmovies.data.provider.vega.VegaMetaInfo
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import com.oam.zenithmovies.streaming.player.AudioLanguageDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Native Kotlin client for OTT Mirror adaptive HLS endpoints (Netflix, Prime Video, Disney+).
 *
 * Key design guarantees:
 * - Zero WebView JS-worker startup overhead: uses OkHttp directly on the shared DNS/connection pool.
 * - Single shared `t_hash_t` session across all OTT mirrors (eliminates 3x duplicate unlocks).
 * - Proper ~30-second `userver` (0s/12s/24s) + `verify2.php` handshake completion instead of aborting early.
 * - Correct OTT-specific endpoints (`/mobile/search.php`, `/mobile/pv/search.php`, `/mobile/hs/search.php`)
 *   and required `ext_name` + `ott` cookies on every API call.
 */
object OttMirrorClient {

    private const val TAG = "OttMirrorClient"
    private const val PREFS_NAME = "zenith_ott_mirror_session_v1"
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_BASE_URL_TS = "base_url_ts"
    private const val KEY_TOKEN = "t_hash_t"
    private const val KEY_TOKEN_TS = "t_hash_t_ts"
    private const val KEY_NEWTV_BASE = "newtv_base"
    private const val KEY_NEWTV_TS = "newtv_ts"
    private const val KEY_CF_COOKIES_PREFIX = "cf_cookies_"
    private const val KEY_CF_TS_PREFIX = "cf_ts_"
    private const val KEY_SITE_COOKIES_PREFIX = "site_cookies_"
    private const val POISONED_DUMMY_HASH = "1e004325b9ede3cb0e3a563eff057331"

    private const val DEFAULT_BASE_URL = "https://net90.cc"
    private const val DEFAULT_NEWTV_BASE = "https://tv.imgcdn.kim"
    private const val EXT_NAME_COOKIE = "ext_name=ojplmecpdpgccookcobabopnaifgidhf"

    private const val BASE_URL_TTL_MS = 60 * 60 * 1000L
    private const val SESSION_TTL_MS = 11 * 60 * 60 * 1000L + 30 * 60 * 1000L
    private const val SESSION_KEEPALIVE_INTERVAL_MS = 2 * 60 * 1000L
    private const val NEWTV_TTL_MS = 24 * 60 * 60 * 1000L
    private const val NEWTV_OTP_COOLDOWN_MS = 3 * 60 * 1000L
    private const val CF_TTL_MS = 12 * 60 * 60 * 1000L
    private const val HANDSHAKE_MAX_WAIT_MS = 48_000L
    private const val HANDSHAKE_POLL_INTERVAL_MS = 2_500L
    private const val QUICK_HANDSHAKE_WAIT_MS = 4_500L

    internal const val NETMIRROR_APP_UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 5 Build/TQ3A.230901.001; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/144.0.7559.132 Safari/537.36 /OS.Gatu v3.0"

    private val DISCOVERY_DOMAINS = listOf(
        "https://mobidetect.cc",
        "https://mobiledetects.com",
        "https://mobidetect.art",
        "https://mobidetect.app",
        "https://mobidetect.shop",
        "https://mobidetects.top"
    )

    enum class OttSurface(val path: String, val label: String) {
        HOME("/mobile/home?app=1", "Home"),
        MOVIES("/mobile/movies?app=1", "Movies"),
        SERIES("/mobile/series?app=1", "TV Shows")
    }

    enum class OttProvider(
        val providerId: String,
        val displayName: String,
        val prefix: String,
        val ottCookie: String,
        val ottHeader: String,
        val serverBrand: String
    ) {
        NETFLIX("netflixMirror", "Netflix Mirror", "", "nf", "nf", "Netflix"),
        PRIME("primeMirror", "Prime Mirror", "pv", "pv", "pv", "Prime Video"),
        DISNEY("disneyMirror", "Disney+ Mirror", "hs", "dp", "hs", "Disney+");

        val prefixPath: String get() = if (prefix.isBlank()) "" else "$prefix/"

        companion object {
            fun fromId(id: String): OttProvider? =
                entries.firstOrNull { it.providerId.equals(id, ignoreCase = true) }
        }
    }

    internal interface HttpTransport {
        suspend fun execute(request: HttpRequestSpec): HttpResponseSpec
    }

    internal data class HttpRequestSpec(
        val url: String,
        val method: String = "GET",
        val headers: Map<String, String> = emptyMap(),
        val formBody: Map<String, String>? = null,
        val followRedirects: Boolean = true,
        val timeoutMs: Long = 8_000L
    )

    internal data class HttpResponseSpec(
        val statusCode: Int,
        val url: String,
        val headers: Map<String, List<String>>,
        val body: String
    ) {
        fun headerValues(name: String): List<String> =
            headers.entries
                .filter { it.key.equals(name, ignoreCase = true) }
                .flatMap { it.value }

        fun firstHeader(name: String): String = headerValues(name).firstOrNull().orEmpty()
    }

    internal data class VerifyConfig(
        val userverUrl: String,
        val verifyUrl: String,
        val verifyField: String
    )

    // Keep outbound IP family stable on dual-stack 5G/VPN links so session tokens remain valid on the edge.
    private val ottDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = AntiCensorshipDns.lookup(hostname)
            val ipv4 = all.filterIsInstance<Inet4Address>()
            return ipv4.ifEmpty { all }
        }
    }

    private val defaultHttpClient: OkHttpClient by lazy {
        NetworkClient.buildBaseClient()
            .dns(ottDns)
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private val noRedirectHttpClient: OkHttpClient by lazy {
        defaultHttpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    internal val productionTransport: HttpTransport = object : HttpTransport {
        override suspend fun execute(request: HttpRequestSpec): HttpResponseSpec = withContext(Dispatchers.IO) {
            val baseClient = if (request.followRedirects) defaultHttpClient else noRedirectHttpClient
            val client = if (request.timeoutMs in 1_000L..60_000L) {
                baseClient.newBuilder()
                    .connectTimeout(request.timeoutMs, TimeUnit.MILLISECONDS)
                    .readTimeout(request.timeoutMs, TimeUnit.MILLISECONDS)
                    .build()
            } else {
                baseClient
            }

            val reqBuilder = Request.Builder().url(request.url)
            request.headers.forEach { (k, v) -> reqBuilder.header(k, v) }
            if (request.method.equals("POST", ignoreCase = true)) {
                val form = FormBody.Builder()
                request.formBody?.forEach { (k, v) -> form.add(k, v) }
                reqBuilder.post(form.build())
            } else {
                reqBuilder.get()
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                val headerMap = linkedMapOf<String, List<String>>()
                for (name in resp.headers.names()) {
                    headerMap[name] = resp.headers.values(name)
                }
                HttpResponseSpec(
                    statusCode = resp.code,
                    url = resp.request.url.toString(),
                    headers = headerMap,
                    body = resp.body?.string().orEmpty()
                )
            }
        }
    }

    @Volatile
    internal var transportOverrideForTest: HttpTransport? = null

    @Volatile
    internal var baseUrlOverrideForTest: String? = null

    @Volatile
    internal var handshakePollIntervalMsForTest: Long? = null

    @Volatile
    internal var handshakeMaxWaitMsForTest: Long? = null

    private fun activeTransport(): HttpTransport = transportOverrideForTest ?: productionTransport

    private val lock = Any()
    private val unlockMutex = Mutex()

    @Volatile
    private var inFlightUnlock: CompletableDeferred<String?>? = null

    @Volatile
    private var cachedBaseUrl: String? = null

    @Volatile
    private var cachedBaseUrlTs: Long = 0L

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var cachedTokenTs: Long = 0L

    @Volatile
    private var cachedNewTvBase: String? = null

    @Volatile
    private var cachedNewTvTs: Long = 0L

    @Volatile
    private var pvExtraOrigin: String? = null

    @Volatile
    private var pvPlaylistOrigin: String? = null

    @Volatile
    private var lastNewTvOtpAtMs: Long = 0L

    private data class CachedSurfaceTrays(
        val rows: List<VegaHomeRow>,
        val timestampMs: Long
    )

    private data class PersistedOttCatalogSnapshot(
        val savedAtMs: Long = 0L,
        val surfaces: Map<String, List<VegaHomeRow>> = emptyMap(),
        val titles: Map<String, String> = emptyMap(),
        val years: Map<String, String> = emptyMap(),
        val hdPosters: Map<String, String> = emptyMap(),
        val hdBackdrops: Map<String, String> = emptyMap(),
        val hdLogos: Map<String, String> = emptyMap(),
        val tmdbIds: Map<String, Int> = emptyMap(),
        val isTvMap: Map<String, Boolean> = emptyMap()
    )

    private const val SURFACE_CACHE_TTL_MS = 15 * 60 * 1000L
    private const val DISK_CACHE_MAX_AGE_MS = 24 * 60 * 60 * 1000L
    private const val DISK_CACHE_FILE_NAME = "ott_catalog_cache_v1.json"

    private val diskGson = Gson()
    private val cfCookiesByOrigin = mutableMapOf<String, Pair<String, Long>>()
    private val siteSessionCookiesByOrigin = mutableMapOf<String, String>()
    private val inlineEpisodesByLink = mutableMapOf<String, List<VegaEpisode>>()
    private val surfaceTrayCache = mutableMapOf<Pair<OttProvider, OttSurface>, CachedSurfaceTrays>()
    private val browsePoolCache = mutableMapOf<String, List<VegaPost>>()
    private val metaCache = mutableMapOf<String, VegaMetaInfo>()
    private val episodesCache = mutableMapOf<String, List<VegaEpisode>>()
    private val postTitleCache = mutableMapOf<String, String>()
    private val postYearCache = mutableMapOf<String, String>()
    private val postHdPosterCache = mutableMapOf<String, String>()
    private val postHdBackdropCache = mutableMapOf<String, String>()
    private val postHdLogoCache = mutableMapOf<String, String>()
    private val postTmdbIdCache = mutableMapOf<String, Int>()
    private val postIsTvCache = mutableMapOf<String, Boolean>()
    private val tmdbArtworkCache = mutableMapOf<String, TmdbArtworkMatch>()
    private val tmdbMissKeys = HashSet<String>()
    private val tmdbLogoLookupCache = mutableMapOf<String, String>()
    private val tmdbLogoMissKeys = HashSet<String>()

    private val keepAliveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var keepAliveJob: Job? = null

    @Volatile
    private var lastSessionHeartbeatMs: Long = 0L

    @Volatile
    private var diskCacheDir: File? = null

    @Volatile
    private var diskCacheLoaded: Boolean = false

    @Volatile
    private var lastDiskWriteMs: Long = 0L

    @Volatile
    private var remoteServerConfig = com.oam.zenithmovies.data.remoteconfig.RemoteOttServersConfig()

    fun applyRemoteServerConfig(config: com.oam.zenithmovies.data.remoteconfig.RemoteOttServersConfig) {
        val prev = remoteServerConfig
        remoteServerConfig = config
        synchronized(lock) {
            if (config.baseUrlOverride != prev.baseUrlOverride ||
                config.forceBaseUrlOverride != prev.forceBaseUrlOverride ||
                config.discoveryDomains != prev.discoveryDomains ||
                config.defaultBaseUrlFallback != prev.defaultBaseUrlFallback
            ) {
                cachedBaseUrl = null
                cachedBaseUrlTs = 0L
            }
            if (config.newTvBaseOverride != prev.newTvBaseOverride ||
                config.forceNewTvBaseOverride != prev.forceNewTvBaseOverride
            ) {
                cachedNewTvBase = null
                cachedNewTvTs = 0L
            }
        }
        config.pvExtraOrigin?.let { pvExtraOrigin = it }
        config.pvPlaylistOrigin?.let { pvPlaylistOrigin = it }
    }

    fun isProviderDisabledRemotely(providerId: String): Boolean {
        val clean = providerId.trim().lowercase()
        return clean.isNotBlank() && clean in remoteServerConfig.disabledProviders
    }

    private fun effectiveDiscoveryDomains(): List<String> =
        remoteServerConfig.discoveryDomains.ifEmpty { DISCOVERY_DOMAINS }

    private fun effectiveFallbackBaseUrl(): String =
        remoteServerConfig.defaultBaseUrlFallback ?: DEFAULT_BASE_URL

    private fun effectiveAppUserAgent(): String =
        remoteServerConfig.userAgent ?: NETMIRROR_APP_UA

    private fun effectiveExtNameCookie(): String =
        remoteServerConfig.extNameCookie ?: EXT_NAME_COOKIE

    internal data class TmdbArtworkMatch(
        val tmdbId: Int,
        val posterUrl: String,
        val backdropUrl: String? = null
    )

    @Volatile
    internal var tmdbArtworkLookupOverrideForTest: (suspend (title: String, year: String?, isTvHint: Boolean?) -> TmdbArtworkMatch?)? = null

    @Volatile
    internal var tmdbLogoLookupOverrideForTest: (suspend (tmdbId: Int, isSeries: Boolean) -> String?)? = null

    @Volatile
    private var appPrefs: SharedPreferences? = null

    fun init(context: Context) {
        if (appPrefs != null) return
        synchronized(lock) {
            if (appPrefs == null) {
                val appCtx = context.applicationContext
                appPrefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                diskCacheDir = appCtx.cacheDir
                loadFromPrefsLocked()
            }
        }
    }

    private fun ensurePrefsInitialized(): SharedPreferences? {
        if (appPrefs != null) return appPrefs
        val ctx = runCatching { com.oam.zenithmovies.ZenithApp.instance.applicationContext }.getOrNull() ?: return null
        init(ctx)
        return appPrefs
    }

    private fun loadFromPrefsLocked() {
        val prefs = appPrefs ?: return
        cachedBaseUrl = extractOrigin(prefs.getString(KEY_BASE_URL, null))
        cachedBaseUrlTs = prefs.getLong(KEY_BASE_URL_TS, 0L)
        cachedToken = usableSessionToken(prefs.getString(KEY_TOKEN, null))
        cachedTokenTs = prefs.getLong(KEY_TOKEN_TS, 0L)
        cachedNewTvBase = extractOrigin(prefs.getString(KEY_NEWTV_BASE, null))
        cachedNewTvTs = prefs.getLong(KEY_NEWTV_TS, 0L)
        loadDiskCacheLocked()
    }

    private fun loadDiskCacheLocked() {
        if (diskCacheLoaded) return
        diskCacheLoaded = true
        val dir = diskCacheDir ?: return
        val file = File(dir, DISK_CACHE_FILE_NAME)
        if (!file.isFile || file.length() <= 0L) return
        runCatching {
            val snapshot = diskGson.fromJson(file.readText(StandardCharsets.UTF_8), PersistedOttCatalogSnapshot::class.java)
                ?: return@runCatching
            if (System.currentTimeMillis() - snapshot.savedAtMs > DISK_CACHE_MAX_AGE_MS) return@runCatching
            postTitleCache.putAll(snapshot.titles)
            postYearCache.putAll(snapshot.years)
            postHdPosterCache.putAll(snapshot.hdPosters)
            postHdBackdropCache.putAll(snapshot.hdBackdrops)
            postHdLogoCache.putAll(snapshot.hdLogos)
            postTmdbIdCache.putAll(snapshot.tmdbIds)
            postIsTvCache.putAll(snapshot.isTvMap)
            val restoredAt = snapshot.savedAtMs
            snapshot.surfaces.forEach { (key, rows) ->
                val parts = key.split("|")
                val prov = parts.getOrNull(0)?.let { OttProvider.fromId(it) } ?: return@forEach
                val surf = parts.getOrNull(1)?.let { name -> OttSurface.entries.firstOrNull { it.name == name } } ?: return@forEach
                if (rows.isNotEmpty() && !surfaceTrayCache.containsKey(prov to surf)) {
                    surfaceTrayCache[prov to surf] = CachedSurfaceTrays(rows, restoredAt)
                }
            }
        }
    }

    private fun scheduleDiskCachePersist() {
        val dir = diskCacheDir ?: return
        if (transportOverrideForTest != null) return
        val now = System.currentTimeMillis()
        val snapshot = synchronized(lock) {
            if (now - lastDiskWriteMs < 1_200L && surfaceTrayCache.isEmpty()) return
            lastDiskWriteMs = now
            val serializedSurfaces = LinkedHashMap<String, List<VegaHomeRow>>()
            surfaceTrayCache.forEach { (key, entry) ->
                if (entry.rows.isNotEmpty()) {
                    serializedSurfaces["${key.first.providerId}|${key.second.name}"] = entry.rows.take(18)
                }
            }
            PersistedOttCatalogSnapshot(
                savedAtMs = now,
                surfaces = serializedSurfaces,
                titles = HashMap(postTitleCache),
                years = HashMap(postYearCache),
                hdPosters = HashMap(postHdPosterCache),
                hdBackdrops = HashMap(postHdBackdropCache),
                hdLogos = HashMap(postHdLogoCache),
                tmdbIds = HashMap(postTmdbIdCache),
                isTvMap = HashMap(postIsTvCache)
            )
        }
        runCatching {
            val file = File(dir, DISK_CACHE_FILE_NAME)
            val tmp = File(dir, "$DISK_CACHE_FILE_NAME.tmp")
            tmp.writeText(diskGson.toJson(snapshot), StandardCharsets.UTF_8)
            tmp.renameTo(file)
        }
    }

    internal fun resetForTest() {
        transportOverrideForTest = null
        tmdbArtworkLookupOverrideForTest = null
        tmdbLogoLookupOverrideForTest = null
        baseUrlOverrideForTest = null
        handshakePollIntervalMsForTest = null
        handshakeMaxWaitMsForTest = null
        keepAliveJob?.cancel()
        keepAliveJob = null
        lastSessionHeartbeatMs = 0L
        synchronized(lock) {
            inFlightUnlock = null
            cachedBaseUrl = null
            cachedBaseUrlTs = 0L
            cachedToken = null
            cachedTokenTs = 0L
            cachedNewTvBase = null
            cachedNewTvTs = 0L
            pvExtraOrigin = null
            pvPlaylistOrigin = null
            lastNewTvOtpAtMs = 0L
            diskCacheDir = null
            diskCacheLoaded = false
            lastDiskWriteMs = 0L
            cfCookiesByOrigin.clear()
            siteSessionCookiesByOrigin.clear()
            inlineEpisodesByLink.clear()
            surfaceTrayCache.clear()
            browsePoolCache.clear()
            metaCache.clear()
            episodesCache.clear()
            postTitleCache.clear()
            postYearCache.clear()
            postHdPosterCache.clear()
            postHdBackdropCache.clear()
            postHdLogoCache.clear()
            postTmdbIdCache.clear()
            postIsTvCache.clear()
            tmdbArtworkCache.clear()
            tmdbMissKeys.clear()
            tmdbLogoLookupCache.clear()
            remoteServerConfig = com.oam.zenithmovies.data.remoteconfig.RemoteOttServersConfig()
        tmdbLogoMissKeys.clear()
        }
    }

    internal fun seedSessionForTest(baseUrl: String, token: String) {
        synchronized(lock) {
            cachedBaseUrl = extractOrigin(baseUrl) ?: baseUrl.trimEnd('/')
            cachedBaseUrlTs = System.currentTimeMillis()
            cachedToken = usableSessionToken(token)
            cachedTokenTs = System.currentTimeMillis()
        }
    }

    suspend fun getBaseUrl(forceRefresh: Boolean = false): String {
        baseUrlOverrideForTest?.let { return it.trimEnd('/') }
        ensurePrefsInitialized()
        val remote = remoteServerConfig
        if (remote.forceBaseUrlOverride && !remote.baseUrlOverride.isNullOrBlank()) {
            return remote.baseUrlOverride.trimEnd('/')
        }
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            synchronized(lock) {
                val url = cachedBaseUrl
                if (!url.isNullOrBlank() && now - cachedBaseUrlTs < BASE_URL_TTL_MS) {
                    return url
                }
            }
        }
        val transport = activeTransport()
        val ua = effectiveAppUserAgent()
        for (domain in effectiveDiscoveryDomains()) {
            try {
                val resp = transport.execute(
                    HttpRequestSpec(
                        url = "$domain/check.php",
                        headers = mapOf(
                            "User-Agent" to ua,
                            "X-Requested-With" to "com.netmirror.app",
                            "Accept" to "application/json, text/plain, */*"
                        ),
                        timeoutMs = 3_500L
                    )
                )
                val bodyObj = parseJsonObject(resp.body)
                val encodedHash = bodyObj?.get("token_hash")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (encodedHash.isNotBlank()) {
                    val decoded = decodeBase64Utf8(encodedHash)
                    val origin = extractOrigin(decoded)
                    if (!origin.isNullOrBlank()) {
                        saveBaseUrl(origin)
                        return origin
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            }
        }
        return remote.baseUrlOverride ?: effectiveFallbackBaseUrl()
    }

    private fun saveBaseUrl(origin: String) {
        val clean = extractOrigin(origin) ?: return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            cachedBaseUrl = clean
            cachedBaseUrlTs = now
            appPrefs?.edit()
                ?.putString(KEY_BASE_URL, clean)
                ?.putLong(KEY_BASE_URL_TS, now)
                ?.apply()
        }
    }

    private fun getSavedValidToken(): String? {
        ensurePrefsInitialized()
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val token = usableSessionToken(cachedToken)
            if (token != null && now - cachedTokenTs < SESSION_TTL_MS) {
                return token
            }
            if (cachedToken != null) {
                cachedToken = null
                cachedTokenTs = 0L
            }
        }
        if (transportOverrideForTest == null) {
            val probeUrl = cachedBaseUrl ?: DEFAULT_BASE_URL
            val cmCookie = runCatching { CookieSyncManager.getCookie(probeUrl) }.getOrNull()
            val recovered = cmCookie?.let { raw ->
                Regex("""(?:^|;\s*)t_hash_t=([^;]+)""").find(raw)?.groupValues?.getOrNull(1)
            }?.let { usableSessionToken(it) }
            if (recovered != null) {
                return saveToken(recovered)
            }
        }
        return null
    }

    private fun saveToken(rawToken: String?): String? {
        val usable = usableSessionToken(rawToken) ?: return null
        val now = System.currentTimeMillis()
        var syncOrigin: String? = null
        synchronized(lock) {
            cachedToken = usable
            cachedTokenTs = now
            lastSessionHeartbeatMs = now
            syncOrigin = cachedBaseUrl ?: effectiveFallbackBaseUrl()
            appPrefs?.edit()
                ?.putString(KEY_TOKEN, usable)
                ?.putLong(KEY_TOKEN_TS, now)
                ?.apply()
        }
        if (transportOverrideForTest == null && !syncOrigin.isNullOrBlank()) {
            runCatching {
                CookieSyncManager.setCookie(syncOrigin!!, "t_hash_t=$usable; Path=/")
                CookieSyncManager.setCookie(syncOrigin!!, "hd=on; Path=/")
                CookieSyncManager.setCookie(syncOrigin!!, "${effectiveExtNameCookie()}; Path=/")
            }
        }
        return usable
    }

    private fun maybeScheduleBackgroundKeepAlive(forceProbe: Boolean = false) {
        if (transportOverrideForTest != null) return
        val token = getSavedValidToken() ?: return
        val now = System.currentTimeMillis()
        if (!forceProbe && now - lastSessionHeartbeatMs < SESSION_KEEPALIVE_INTERVAL_MS) return
        if (keepAliveJob?.isActive == true) return
        keepAliveJob = keepAliveScope.launch {
            runCatching {
                val activeOrigin = getBaseUrl()
                val cookieStr = mergeCookies(
                    getCfCookieHeader(activeOrigin),
                    getSiteCookieHeader(activeOrigin),
                    "t_hash_t=$token; hd=on;${effectiveExtNameCookie()}; ott=nf"
                )
                val resp = activeTransport().execute(
                    HttpRequestSpec(
                        url = "$activeOrigin/mobile/home?app=1",
                        headers = mapOf(
                            "User-Agent" to effectiveAppUserAgent(),
                            "Referer" to "$activeOrigin/home",
                            "Origin" to activeOrigin,
                            "X-Requested-With" to "com.netmirror.app",
                            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                            "Cookie" to cookieStr
                        ),
                        timeoutMs = 5_000L
                    )
                )
                captureResponseCookies(activeOrigin, resp.headerValues("Set-Cookie"))
                val freshToken = extractSetCookieToken(resp.headerValues("Set-Cookie"))
                if (freshToken != null) {
                    saveToken(freshToken)
                } else if (resp.body.contains("data-addhash") || resp.body.contains("verify2.php")) {
                    // Single-flight silent background unlock under unlockMutex (never collides with foreground)
                    val deferred: CompletableDeferred<String?>
                    var isOwner = false
                    unlockMutex.withLock {
                        val current = inFlightUnlock
                        if (current != null && !current.isCompleted) {
                            deferred = current
                        } else {
                            deferred = CompletableDeferred()
                            inFlightUnlock = deferred
                            isOwner = true
                        }
                    }
                    if (!isOwner) {
                        deferred.await()
                    } else {
                        try {
                            val unlocked = unlockMobileSession(allowWafPrompt = false)
                            deferred.complete(unlocked)
                            if (!unlocked.isNullOrBlank()) {
                                saveToken(unlocked)
                            }
                        } catch (ce: CancellationException) {
                            deferred.cancel(ce)
                            throw ce
                        } catch (_: Exception) {
                            deferred.complete(null)
                        } finally {
                            unlockMutex.withLock {
                                if (inFlightUnlock === deferred) {
                                    inFlightUnlock = null
                                }
                            }
                        }
                    }
                } else if (!isCloudflareChallenge(resp) && resp.statusCode in 200..399) {
                    lastSessionHeartbeatMs = System.currentTimeMillis()
                }
            }
        }
    }

    private fun invalidateToken() {
        synchronized(lock) {
            cachedToken = null
            cachedTokenTs = 0L
            lastSessionHeartbeatMs = 0L
            appPrefs?.edit()
                ?.remove(KEY_TOKEN)
                ?.remove(KEY_TOKEN_TS)
                ?.apply()
        }
    }

    fun getCachedTmdbId(provider: OttProvider, link: String): Int? {
        val id = link.substringBefore("|").trim()
        if (id.isBlank()) return null
        val cacheKey = "${provider.providerId}:$id"
        return synchronized(lock) { postTmdbIdCache[cacheKey] }
    }

    fun isSessionRefreshActive(): Boolean = inFlightUnlock?.let { !it.isCompleted } == true

    suspend fun ensureSessionToken(
        forceRefresh: Boolean = false,
        allowWafPrompt: Boolean = true,
        maxWaitMs: Long = Long.MAX_VALUE
    ): String? {
        if (!forceRefresh) {
            getSavedValidToken()?.let {
                maybeScheduleBackgroundKeepAlive()
                return it
            }
        }

        val deferred: CompletableDeferred<String?>
        var isOwner = false
        unlockMutex.withLock {
            if (!forceRefresh) {
                getSavedValidToken()?.let {
                    maybeScheduleBackgroundKeepAlive()
                    return it
                }
            } else {
                invalidateToken()
            }
            val current = inFlightUnlock
            if (current != null && !current.isCompleted) {
                deferred = current
            } else {
                deferred = CompletableDeferred()
                inFlightUnlock = deferred
                isOwner = true
            }
        }

        if (isOwner) {
            // Run the upstream verify2.php handshake on keepAliveScope so interactive UI
            // timeouts or back presses do not cancel an in-progress session unlock.
            keepAliveScope.launch {
                try {
                    val unlocked = unlockMobileSession(allowWafPrompt)
                    deferred.complete(unlocked)
                } catch (ce: CancellationException) {
                    deferred.cancel(ce)
                    throw ce
                } catch (_: Exception) {
                    deferred.complete(null)
                } finally {
                    unlockMutex.withLock {
                        if (inFlightUnlock === deferred) {
                            inFlightUnlock = null
                        }
                    }
                }
            }
        }

        return if (maxWaitMs <= 0L) {
            null
        } else if (maxWaitMs == Long.MAX_VALUE) {
            deferred.await()
        } else {
            withTimeoutOrNull(maxWaitMs) { deferred.await() }
        }
    }

    private suspend fun unlockMobileSession(allowWafPrompt: Boolean): String? {
        val transport = activeTransport()
        var activeOrigin = getBaseUrl()
        val homePath = "/mobile/home?app=1"
        var homeResp = executeWithCfAndRedirectHandling(
            origin = activeOrigin,
            path = homePath,
            extraHeaders = mapOf(
                "X-Requested-With" to "com.netmirror.app",
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            ),
            allowWafPrompt = allowWafPrompt,
            timeoutMs = 8_000L
        )
        activeOrigin = homeResp.effectiveOrigin
        var resp = homeResp.response

        extractSetCookieToken(resp.headerValues("Set-Cookie"))?.let {
            return saveToken(it)
        }

        if (isCloudflareChallenge(resp)) {
            Log.w(TAG, "OTT Mirror home blocked by Cloudflare challenge on $activeOrigin")
            return null
        }

        val html = resp.body
        val addhash = Regex("""data-addhash=["']([^"']+)["']""").find(html)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() }
        val homeCookies = extractSetCookiePairs(resp.headerValues("Set-Cookie"))

        if (addhash == null) {
            Log.d(TAG, "No data-addhash in /mobile/home; checking if session token present in jar")
            return null
        }

        val verifyCfg = extractVerifyConfig(html, activeOrigin, addhash)
        val pollCookies = mergeCookies(
            getCfCookieHeader(activeOrigin),
            homeCookies,
            effectiveExtNameCookie(),
            "addhash=${urlEncode(addhash)}"
        )
        if (transportOverrideForTest == null && pollCookies.isNotBlank()) {
            runCatching { CookieSyncManager.storeWafCookies(activeOrigin, pollCookies) }
        }

        // Initial userver hit (t=0s) - don't block long on external ad redirects
        val userverOutcome = hitUserverEndpoint(activeOrigin, verifyCfg.userverUrl, pollCookies, allowWafPrompt)
        if (!userverOutcome.ok) {
            Log.w(TAG, "OTT Mirror userver handshake failed on ${verifyCfg.userverUrl}")
            return null
        }

        val pollIntervalMs = handshakePollIntervalMsForTest ?: HANDSHAKE_POLL_INTERVAL_MS
        val maxWaitMs = handshakeMaxWaitMsForTest ?: HANDSHAKE_MAX_WAIT_MS
        val startMs = System.currentTimeMillis()
        var rehit12Done = false
        var rehit24Done = false
        var waitingClickCount = 0
        var userverUsedWebView = userverOutcome.usedWebView

        while (System.currentTimeMillis() - startMs < maxWaitMs) {
            if (pollIntervalMs > 0) delay(pollIntervalMs)
            val elapsedMs = System.currentTimeMillis() - startMs

            if (elapsedMs >= 12_000L && !rehit12Done && pollIntervalMs >= 100L) {
                rehit12Done = true
                hitUserverEndpoint(activeOrigin, buildVerifyUrlWithFreshRand(verifyCfg.userverUrl), pollCookies, allowWafPrompt = false)
            }
            if (elapsedMs >= 24_000L && !rehit24Done && pollIntervalMs >= 100L) {
                rehit24Done = true
                hitUserverEndpoint(activeOrigin, buildVerifyUrlWithFreshRand(verifyCfg.userverUrl), pollCookies, allowWafPrompt = false)
            }

            try {
                val verifyHeaders = buildMap {
                    put("User-Agent", effectiveAppUserAgent())
                    put("Referer", "$activeOrigin/mobile/home")
                    put("Origin", activeOrigin)
                    put("Accept", "application/json, text/plain, */*")
                    put("X-Requested-With", "XMLHttpRequest")
                    if (pollCookies.isNotBlank()) put("Cookie", pollCookies)
                }
                val vResp = transport.execute(
                    HttpRequestSpec(
                        url = verifyCfg.verifyUrl,
                        method = "POST",
                        headers = verifyHeaders,
                        formBody = mapOf(verifyCfg.verifyField to addhash),
                        timeoutMs = 5_000L
                    )
                )
                captureResponseCookies(activeOrigin, vResp.headerValues("Set-Cookie"))

                extractSetCookieToken(vResp.headerValues("Set-Cookie"))?.let {
                    Log.i(TAG, "OTT Mirror session unlocked directly from verify2.php in ${elapsedMs}ms")
                    return saveToken(it)
                }
                if (isCloudflareChallenge(vResp)) {
                    break
                }

                val vJson = parseJsonObject(vResp.body)
                val statusUp = vJson?.get("statusup")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (statusUp.contains("all done", ignoreCase = true)) {
                    val reloadResp = executeWithCfAndRedirectHandling(
                        origin = activeOrigin,
                        path = homePath,
                        cookieStr = pollCookies,
                        extraHeaders = mapOf(
                            "X-Requested-With" to "com.netmirror.app",
                            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                        ),
                        allowWafPrompt = false,
                        timeoutMs = 6_000L
                    ).response
                    extractSetCookieToken(reloadResp.headerValues("Set-Cookie"))?.let {
                        Log.i(TAG, "OTT Mirror session unlocked after All Done reload in ${elapsedMs}ms")
                        return saveToken(it)
                    }
                    break
                } else if (handshakePollIntervalMsForTest == null &&
                    statusUp.contains("waiting for your ads click", ignoreCase = true)
                ) {
                    waitingClickCount++
                    // If OkHttp used a stale cached cf_clearance without running WebView JS on userver,
                    // invalidate userver CF cookies and open userver in WebView once (if allowed).
                    if (waitingClickCount >= 2 && !userverUsedWebView && allowWafPrompt) {
                        val uOrigin = extractOrigin(verifyCfg.userverUrl) ?: activeOrigin
                        invalidateCfCookies(uOrigin)
                        val webViewRetry = hitUserverEndpoint(
                            baseOrigin = activeOrigin,
                            userverUrl = buildVerifyUrlWithFreshRand(verifyCfg.userverUrl),
                            cookieStr = pollCookies,
                            allowWafPrompt = true,
                            forceWebView = true
                        )
                        userverUsedWebView = webViewRetry.usedWebView
                        waitingClickCount = 0
                        if (!webViewRetry.ok) {
                            break
                        }
                    } else if (waitingClickCount >= 7 && elapsedMs >= 16_000L) {
                        Log.w(TAG, "OTT Mirror verify2.php stalled on Waiting for ads click after ${elapsedMs}ms")
                        break
                    }
                } else {
                    waitingClickCount = 0
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            }
        }
        Log.w(TAG, "OTT Mirror verify2.php handshake timed out after ${System.currentTimeMillis() - startMs}ms")
        return null
    }

    private data class UserverHitOutcome(
        val ok: Boolean,
        val usedWebView: Boolean = false
    )

    private suspend fun hitUserverEndpoint(
        baseOrigin: String,
        userverUrl: String,
        cookieStr: String,
        allowWafPrompt: Boolean,
        forceWebView: Boolean = false
    ): UserverHitOutcome {
        val transport = activeTransport()
        val uOrigin = extractOrigin(userverUrl) ?: baseOrigin
        val cfCookie = if (forceWebView) null else (getCfCookieHeader(uOrigin) ?: getCfCookieHeader(baseOrigin))
        val merged = mergeCookies(cfCookie, cookieStr)
        val headers = buildMap {
            put("User-Agent", effectiveAppUserAgent())
            put("Referer", "$baseOrigin/mobile/home?app=1")
            put("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            if (merged.isNotBlank()) put("Cookie", merged)
        }
        return try {
            var currentUrl = userverUrl
            var currentOrigin = uOrigin
            var hops = 0
            while (hops < 3) {
                val resp = if (forceWebView && hops == 0) {
                    HttpResponseSpec(403, currentUrl, mapOf("server" to listOf("cloudflare")), "<title>Just a moment...</title>")
                } else {
                    transport.execute(
                        HttpRequestSpec(
                            url = currentUrl,
                            method = "GET",
                            headers = headers + ("Cookie" to mergeCookies(getCfCookieHeader(currentOrigin), getSiteCookieHeader(currentOrigin), cookieStr)),
                            followRedirects = false,
                            timeoutMs = 5_000L
                        )
                    )
                }
                captureResponseCookies(currentOrigin, resp.headerValues("Set-Cookie"))
                if (isCloudflareChallenge(resp)) {
                    if (!allowWafPrompt) return UserverHitOutcome(ok = false, usedWebView = false)
                    if (transportOverrideForTest == null && cookieStr.isNotBlank()) {
                        runCatching { CookieSyncManager.storeWafCookies(currentOrigin, cookieStr) }
                    }
                    val wafResult = WafResolver.resolve(url = currentUrl, headers = headers, waitForCookie = "cf_clearance")
                    if (wafResult.cookies.isNotBlank() && wafResult.cookies.contains("cf_clearance", ignoreCase = true)) {
                        saveCfCookies(currentOrigin, wafResult.cookies)
                        var retryUrl = currentUrl
                        var retryOrigin = currentOrigin
                        var nonCfPassed = false
                        var retryHops = 0
                        while (retryHops < 3) {
                            val retryResp = runCatching {
                                transport.execute(
                                    HttpRequestSpec(
                                        url = retryUrl,
                                        method = "GET",
                                        headers = headers + ("Cookie" to mergeCookies(wafResult.cookies, getSiteCookieHeader(retryOrigin), cookieStr)),
                                        followRedirects = false,
                                        timeoutMs = 5_000L
                                    )
                                )
                            }.getOrNull() ?: break
                            captureResponseCookies(retryOrigin, retryResp.headerValues("Set-Cookie"))
                            if (isCloudflareChallenge(retryResp)) break
                            nonCfPassed = true
                            val loc = retryResp.firstHeader("Location").takeIf { it.isNotBlank() }
                            if (retryResp.statusCode in 300..399 && loc != null) {
                                val resolvedLoc = resolveAbsoluteUrl(retryOrigin, loc)
                                val nextOrigin = extractOrigin(resolvedLoc)
                                if (nextOrigin != null && sharesParentDomain(nextOrigin, baseOrigin)) {
                                    retryUrl = resolvedLoc
                                    retryOrigin = nextOrigin
                                    retryHops++
                                    continue
                                }
                            }
                            break
                        }
                        val webViewPassed = wafResult.html.isNotBlank() &&
                            !isCloudflareChallenge(HttpResponseSpec(200, currentUrl, emptyMap(), wafResult.html))
                        return UserverHitOutcome(ok = nonCfPassed || webViewPassed, usedWebView = true)
                    }
                    return UserverHitOutcome(ok = false, usedWebView = true)
                }
                val location = resp.firstHeader("Location").takeIf { it.isNotBlank() }
                if (resp.statusCode in 300..399 && location != null) {
                    val resolvedLoc = resolveAbsoluteUrl(currentOrigin, location)
                    val nextOrigin = extractOrigin(resolvedLoc)
                    if (nextOrigin != null && sharesParentDomain(nextOrigin, baseOrigin)) {
                        currentUrl = resolvedLoc
                        currentOrigin = nextOrigin
                        hops++
                        continue
                    }
                }
                return UserverHitOutcome(ok = true, usedWebView = false)
            }
            UserverHitOutcome(ok = true, usedWebView = false)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            UserverHitOutcome(ok = false, usedWebView = false)
        }
    }

    suspend fun searchPosts(
        provider: OttProvider,
        query: String,
        allowWafPrompt: Boolean = true
    ): List<VegaPost> {
        val clean = query.trim()
        if (clean.isBlank()) return emptyList()
        val token = ensureSessionToken(forceRefresh = false, allowWafPrompt = allowWafPrompt) ?: return emptyList()
        val baseUrl = effectivePostBaseUrl(provider, getBaseUrl())
        val epoch = System.currentTimeMillis() / 1000L
        val searchPath = "/mobile/${provider.prefixPath}search.php?s=${urlEncode(clean)}&t=$epoch"

        val respObj = executeAuthenticatedApi(
            baseUrl = baseUrl,
            path = searchPath,
            provider = provider,
            token = token,
            allowWafPrompt = allowWafPrompt
        ) ?: return emptyList()

        val status = respObj.get("status")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        val head = respObj.get("head")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        // Netflix search endpoint returns default "Top Searches" with status="n" when nothing matched
        if (status.equals("n", ignoreCase = true) && head.contains("Top Searches", ignoreCase = true)) {
            return emptyList()
        }

        val arr = respObj.get("searchResult")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val posts = ArrayList<VegaPost>(arr.size())
        for (elem in arr) {
            if (!elem.isJsonObject) continue
            val obj = elem.asJsonObject
            val id = obj.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val title = obj.get("t")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            if (id.isBlank() || title.isBlank()) continue
            val year = obj.get("y")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
            val rating = obj.get("r")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                ?.takeUnless { it.equals("Series", ignoreCase = true) }
            synchronized(lock) {
                val key = "${provider.providerId}:$id"
                postTitleCache[key] = title
                year?.takeIf { it.isNotBlank() }?.let { postYearCache[key] = it }
                if (obj.get("r")?.takeIf { it.isJsonPrimitive }?.asString.equals("Series", ignoreCase = true)) {
                    postIsTvCache[key] = true
                }
            }
            val key = "${provider.providerId}:$id"
            val cachedHdPoster = synchronized(lock) { postHdPosterCache[key] }
            val cachedHdBackdrop = synchronized(lock) { postHdBackdropCache[key] }
            posts.add(
                VegaPost(
                    title = title,
                    link = "$id|${provider.prefix}|${urlEncode(title)}",
                    imageUrl = cachedHdPoster ?: posterUrl(id, provider),
                    providerId = provider.providerId,
                    tag = year?.takeIf { it.isNotBlank() } ?: rating?.takeIf { it.isNotBlank() },
                    durationText = provider.serverBrand,
                    backdropUrl = cachedHdBackdrop ?: defaultHeroBackdropUrl(id, provider)
                )
            )
        }
        return posts
    }

    /**
     * Searches Netflix, Prime Video, and Disney+ OTT mirrors in parallel and interleaves results.
     */
    suspend fun searchCombinedPosts(
        query: String,
        filterProvider: OttProvider? = null,
        allowWafPrompt: Boolean = true
    ): List<VegaPost> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isBlank()) return@withContext emptyList()
        ensureSessionToken(forceRefresh = false, allowWafPrompt = allowWafPrompt)
        val targets = filterProvider?.let { listOf(it) } ?: OttProvider.entries
        val perProvider = supervisorScope {
            targets.map { provider ->
                async {
                    runCatching { searchPosts(provider, clean, allowWafPrompt) }.getOrDefault(emptyList())
                }
            }.awaitAll()
        }
        interleaveLists(perProvider)
    }

    /**
     * Parses HTML trays from NetMirror's /mobile/home, /mobile/movies, or /mobile/series responses.
     */
    internal fun parseHtmlTrays(
        html: String,
        provider: OttProvider,
        surface: OttSurface = OttSurface.HOME,
        baseOrigin: String = DEFAULT_BASE_URL
    ): List<VegaHomeRow> {
        if (html.isBlank()) return emptyList()

        val headingRegex = Regex("""<h2\b[^>]*>([\s\S]*?)</h2>""", RegexOption.IGNORE_CASE)
        val matches = headingRegex.findAll(html).toList()
        val rows = mutableListOf<VegaHomeRow>()
        val seenTitles = HashSet<String>()

        for (i in matches.indices) {
            val match = matches[i]
            val rawHeading = decodeHtmlEntities(
                match.groupValues[1]
                    .replace(Regex("""<[^>]+>"""), " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
            )
            if (isUiSwitcherHeading(rawHeading)) continue

            val sectionStart = match.range.last + 1
            val sectionEnd = if (i + 1 < matches.size) matches[i + 1].range.first else html.length
            val chunk = html.substring(sectionStart, sectionEnd)
            val posts = parseArticlesChunk(chunk, provider, baseOrigin)
            if (posts.isNotEmpty() && seenTitles.add(rawHeading.lowercase())) {
                rows.add(
                    VegaHomeRow(
                        title = rawHeading,
                        filter = "OTT|${surface.name}|${provider.providerId}|$rawHeading",
                        posts = posts
                    )
                )
            }
        }
        return rows
    }

    private fun parseArticlesChunk(
        chunk: String,
        provider: OttProvider,
        baseOrigin: String
    ): List<VegaPost> {
        val articleRegex = Regex("""<article\b[\s\S]*?</article>""", RegexOption.IGNORE_CASE)
        val postRegex = Regex("""data-post=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val imgRegex = Regex("""(?:data-src|src)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val titleAttrRegex = Regex("""(?:data-title|title|aria-label|alt)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)

        val posts = mutableListOf<VegaPost>()
        val seenIds = HashSet<String>()

        for (artMatch in articleRegex.findAll(chunk)) {
            val artHtml = artMatch.value
            val id = postRegex.find(artHtml)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (id.isBlank() || !seenIds.add(id)) continue

            val rawImg = imgRegex.find(artHtml)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val resolvedImg = if (rawImg.isNotBlank()) {
                upgradeMirrorImageUrl(resolveAbsoluteUrl(baseOrigin, rawImg), id, provider)
            } else {
                posterUrl(id, provider)
            }
            val rawHtmlTitle = titleAttrRegex.findAll(artHtml)
                .map { decodeHtmlEntities(it.groupValues[1].trim()) }
                .firstOrNull { candidate ->
                    candidate.isNotBlank() &&
                        !isUiSwitcherHeading(candidate) &&
                        !candidate.equals("poster", ignoreCase = true) &&
                        !candidate.equals("image", ignoreCase = true) &&
                        !candidate.equals("thumbnail", ignoreCase = true)
                }.orEmpty()
            val cacheKey = "${provider.providerId}:$id"
            val cachedTitle = synchronized(lock) { postTitleCache[cacheKey] }
            val cachedYear = synchronized(lock) { postYearCache[cacheKey] }
            val cachedHdPoster = synchronized(lock) { postHdPosterCache[cacheKey] }
            val cachedHdBackdrop = synchronized(lock) { postHdBackdropCache[cacheKey] }
            val resolvedTitle = rawHtmlTitle.ifBlank { cachedTitle.orEmpty() }
            if (resolvedTitle.isNotBlank()) {
                synchronized(lock) { postTitleCache[cacheKey] = resolvedTitle }
            }

            posts.add(
                VegaPost(
                    title = resolvedTitle,
                    link = "$id|${provider.prefix}|${urlEncode(resolvedTitle)}",
                    imageUrl = cachedHdPoster ?: resolvedImg,
                    providerId = provider.providerId,
                    tag = cachedYear,
                    durationText = provider.serverBrand,
                    backdropUrl = cachedHdBackdrop ?: defaultHeroBackdropUrl(id, provider)
                )
            )
        }
        return posts
    }

    suspend fun fetchSurfaceTrays(
        provider: OttProvider,
        surface: OttSurface = OttSurface.HOME,
        forceRefresh: Boolean = false,
        resolveTitlesLimit: Int = 18,
        allowWafPrompt: Boolean = true
    ): List<VegaHomeRow> {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = synchronized(lock) { surfaceTrayCache[provider to surface] }
            if (cached != null && now - cached.timestampMs < SURFACE_CACHE_TTL_MS && cached.rows.isNotEmpty()) {
                return filterRowsForSurface(applyCachedTitles(cached.rows, provider), surface)
            }
        }

        var token = ensureSessionToken(forceRefresh = false, allowWafPrompt = allowWafPrompt) ?: return emptyList()
        val baseUrl = getBaseUrl()

        suspend fun requestTraysHtml(curToken: String): Pair<String, String> {
            val result = executeWithCfAndRedirectHandling(
                origin = baseUrl,
                path = surface.path,
                cookieStr = buildSessionCookieHeader(provider, curToken, baseUrl),
                extraHeaders = mapOf(
                    "X-Requested-With" to "XMLHttpRequest",
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                ),
                allowWafPrompt = allowWafPrompt,
                timeoutMs = 10_000L
            )
            return result.effectiveOrigin to result.response.body
        }

        var (effectiveOrigin, html) = requestTraysHtml(token)
        if (provider == OttProvider.PRIME) {
            extractJsOriginVar(html, "extraurl")?.let { pvExtraOrigin = it }
            extractJsOriginVar(html, "PListLink")?.let { pvPlaylistOrigin = it }
        }
        var rows = parseHtmlTrays(html, provider, surface, effectiveOrigin)
        if (rows.isEmpty() && (html.contains("data-addhash") || html.contains("verify2.php"))) {
            // Confirm via Netflix primary surface probe before nuking a live global token on secondary provider hiccups
            val confirmedExpired = if (provider == OttProvider.NETFLIX) {
                true
            } else {
                val probe = runCatching {
                    executeWithCfAndRedirectHandling(
                        origin = baseUrl,
                        path = "/mobile/home?app=1",
                        cookieStr = buildSessionCookieHeader(OttProvider.NETFLIX, token, baseUrl),
                        extraHeaders = mapOf(
                            "X-Requested-With" to "com.netmirror.app",
                            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                        ),
                        allowWafPrompt = false,
                        timeoutMs = 4_000L
                    ).response
                }.getOrNull()
                probe != null && (probe.body.contains("data-addhash") || probe.body.contains("verify2.php"))
            }
            if (confirmedExpired) {
                val refreshed = ensureSessionToken(forceRefresh = true, allowWafPrompt = allowWafPrompt)
                if (!refreshed.isNullOrBlank()) {
                    token = refreshed
                    val retry = requestTraysHtml(token)
                    effectiveOrigin = retry.first
                    html = retry.second
                    rows = parseHtmlTrays(html, provider, surface, effectiveOrigin)
                }
            }
        }

        if (rows.isNotEmpty() && resolveTitlesLimit > 0) {
            rows = resolveMissingTitlesForTrays(
                provider = provider,
                rows = rows,
                surface = surface,
                maxToFetch = resolveTitlesLimit,
                perTrayPreviewCount = if (surface == OttSurface.HOME) 8 else 14
            )
        }

        if (rows.isNotEmpty()) {
            rows = filterRowsForSurface(rows, surface)
            if (rows.isNotEmpty()) {
                synchronized(lock) {
                    surfaceTrayCache[provider to surface] = CachedSurfaceTrays(rows, System.currentTimeMillis())
                    browsePoolCache.clear()
                }
                scheduleDiskCachePersist()
            }
        }
        return rows
    }

    /**
     * Synchronous 0ms snapshot of combined OTT trays from RAM or persistent disk cache.
     */
    fun getCachedCombinedSurfaceRows(
        surface: OttSurface = OttSurface.HOME,
        filterProvider: OttProvider? = null
    ): List<VegaHomeRow> {
        ensurePrefsInitialized()
        if (filterProvider != null) {
            val cached = synchronized(lock) { surfaceTrayCache[filterProvider to surface]?.rows }.orEmpty()
            if (cached.isEmpty()) return emptyList()
            return filterRowsForSurface(applyCachedTitles(cached, filterProvider), surface)
        }
        val perProvider = OttProvider.entries.map { provider ->
            val cached = synchronized(lock) { surfaceTrayCache[provider to surface]?.rows }.orEmpty()
            if (cached.isEmpty()) {
                emptyList()
            } else {
                filterRowsForSurface(applyCachedTitles(cached, provider), surface).map { row ->
                    row.copy(title = "${row.title} · ${provider.serverBrand}")
                }
            }
        }
        return interleaveLists(perProvider)
    }

    /**
     * Fetches raw HTML trays across all OTT mirrors in parallel WITHOUT waiting for per-item
     * `post.php` or TMDB enrichment so UI renders in ~200-350ms on cold start.
     */
    suspend fun getCombinedSurfaceRowsFast(
        surface: OttSurface = OttSurface.HOME,
        filterProvider: OttProvider? = null,
        forceRefresh: Boolean = false
    ): List<VegaHomeRow> = withContext(Dispatchers.IO) {
        ensureSessionToken(forceRefresh = false, allowWafPrompt = true)
        if (filterProvider != null) {
            val rows = fetchSurfaceTrays(
                provider = filterProvider,
                surface = surface,
                forceRefresh = forceRefresh,
                resolveTitlesLimit = 0
            )
            return@withContext filterRowsForSurface(rows, surface)
        }

        val perProvider = supervisorScope {
            OttProvider.entries.map { provider ->
                async {
                    val rawRows = runCatching {
                        fetchSurfaceTrays(
                            provider = provider,
                            surface = surface,
                            forceRefresh = forceRefresh,
                            resolveTitlesLimit = 0
                        )
                    }.getOrDefault(emptyList())
                    filterRowsForSurface(rawRows, surface).map { row ->
                        row.copy(title = "${row.title} · ${provider.serverBrand}")
                    }
                }
            }.awaitAll()
        }
        interleaveLists(perProvider)
    }

    /**
     * Enriches already-displayed OTT trays in background with titles, HD artwork (`w780`/`w1280`),
     * and verified Movie vs TV Show classifications, persisting updated state to disk.
     */
    suspend fun enrichCombinedSurfaceRows(
        surface: OttSurface = OttSurface.HOME,
        filterProvider: OttProvider? = null,
        maxPerProvider: Int = 18
    ): List<VegaHomeRow> = withContext(Dispatchers.IO) {
        val targets = filterProvider?.let { listOf(it) } ?: OttProvider.entries
        val perProvider = supervisorScope {
            targets.map { provider ->
                async {
                    val baseRows = synchronized(lock) { surfaceTrayCache[provider to surface]?.rows }.orEmpty()
                        .ifEmpty {
                            fetchSurfaceTrays(
                                provider = provider,
                                surface = surface,
                                forceRefresh = false,
                                resolveTitlesLimit = 0
                            )
                        }
                    if (baseRows.isEmpty()) return@async emptyList()
                    val enriched = resolveMissingTitlesForTrays(
                        provider = provider,
                        rows = baseRows,
                        surface = surface,
                        maxToFetch = maxOf(maxPerProvider, 36),
                        perTrayPreviewCount = 20
                    )
                    val strictlyFiltered = filterRowsForSurface(enriched, surface)
                    if (strictlyFiltered.isNotEmpty()) {
                        synchronized(lock) {
                            surfaceTrayCache[provider to surface] = CachedSurfaceTrays(strictlyFiltered, System.currentTimeMillis())
                        }
                    }
                    if (filterProvider == null) {
                        strictlyFiltered.map { row ->
                            row.copy(title = "${row.title} · ${provider.serverBrand}")
                        }
                    } else {
                        strictlyFiltered
                    }
                }
            }.awaitAll()
        }
        scheduleDiskCachePersist()
        if (filterProvider != null) perProvider.firstOrNull().orEmpty() else interleaveLists(perProvider)
    }

    suspend fun getCombinedSurfaceRows(
        surface: OttSurface = OttSurface.HOME,
        filterProvider: OttProvider? = null,
        forceRefresh: Boolean = false
    ): List<VegaHomeRow> = withContext(Dispatchers.IO) {
        ensureSessionToken(forceRefresh = false, allowWafPrompt = true)
        if (filterProvider != null) {
            return@withContext filterRowsForSurface(
                fetchSurfaceTrays(
                    provider = filterProvider,
                    surface = surface,
                    forceRefresh = forceRefresh,
                    resolveTitlesLimit = 18
                ),
                surface
            )
        }

        val perProvider = supervisorScope {
            OttProvider.entries.map { provider ->
                async {
                    val rawRows = runCatching {
                        fetchSurfaceTrays(
                            provider = provider,
                            surface = surface,
                            forceRefresh = forceRefresh,
                            resolveTitlesLimit = 15
                        )
                    }.getOrDefault(emptyList())
                    filterRowsForSurface(rawRows, surface).map { row ->
                        row.copy(title = "${row.title} · ${provider.serverBrand}")
                    }
                }
            }.awaitAll()
        }
        scheduleDiskCachePersist()
        interleaveLists(perProvider)
    }

    suspend fun preWarmBrowseSurfacesInBackground(filterProvider: OttProvider? = null) {
        runCatching {
            supervisorScope {
                listOf(OttSurface.MOVIES, OttSurface.SERIES).map { surface ->
                    async {
                        val existing = getCachedCombinedSurfaceRows(surface, filterProvider)
                        if (existing.isEmpty()) {
                            getCombinedSurfaceRowsFast(surface, filterProvider, forceRefresh = false)
                        }
                        enrichCombinedSurfaceRows(surface, filterProvider, maxPerProvider = 16)
                    }
                }.awaitAll()
            }
        }
    }

    suspend fun getCombinedBrowseSections(
        surface: OttSurface,
        filterProvider: OttProvider? = null
    ): List<VegaCatalogSection> = withContext(Dispatchers.IO) {
        val sections = mutableListOf<VegaCatalogSection>()
        if (filterProvider == null) {
            sections.add(VegaCatalogSection("All ${surface.label}", "OTT_ALL|${surface.name}"))
            sections.add(VegaCatalogSection("Netflix", "OTT_PLATFORM|${surface.name}|${OttProvider.NETFLIX.providerId}"))
            sections.add(VegaCatalogSection("Prime Video", "OTT_PLATFORM|${surface.name}|${OttProvider.PRIME.providerId}"))
            sections.add(VegaCatalogSection("Disney+", "OTT_PLATFORM|${surface.name}|${OttProvider.DISNEY.providerId}"))
        } else {
            sections.add(
                VegaCatalogSection(
                    title = "All ${filterProvider.serverBrand}",
                    filter = "OTT_PLATFORM|${surface.name}|${filterProvider.providerId}"
                )
            )
        }

        val rows = getCachedCombinedSurfaceRows(surface = surface, filterProvider = filterProvider)
            .ifEmpty { getCombinedSurfaceRowsFast(surface = surface, filterProvider = filterProvider, forceRefresh = false) }
        for (row in rows.take(16)) {
            sections.add(VegaCatalogSection(title = row.title, filter = row.filter))
        }
        sections.distinctBy { it.filter }
    }

    const val OTT_BROWSE_PAGE_SIZE = 30

    data class OttBrowsePageResult(
        val posts: List<VegaPost>,
        val currentPage: Int,
        val totalPages: Int
    )

    internal fun slicePagedPool(
        pool: List<VegaPost>,
        page: Int,
        pageSize: Int = OTT_BROWSE_PAGE_SIZE
    ): OttBrowsePageResult {
        val safeSize = pageSize.coerceAtLeast(1)
        val totalPages = ((pool.size + safeSize - 1) / safeSize).coerceAtLeast(1)
        val safePage = page.coerceAtLeast(1)
        val fromIdx = (safePage - 1) * safeSize
        val sliced = if (fromIdx in pool.indices) {
            pool.subList(fromIdx, minOf(pool.size, fromIdx + safeSize))
        } else {
            emptyList()
        }
        return OttBrowsePageResult(sliced, safePage, totalPages)
    }

    private fun buildCombinedAllPool(
        surface: OttSurface,
        surfaceRows: List<VegaHomeRow>,
        extraHomeRows: List<VegaHomeRow> = emptyList()
    ): List<VegaPost> {
        val basePool = filterPostsForSurface(
            interleaveLists(surfaceRows.map { it.posts }).distinctBy { "${it.providerId}:${it.link.substringBefore("|")}" },
            surface
        )
        val fallbackPool = if (surface != OttSurface.HOME && basePool.size < 8 && extraHomeRows.isNotEmpty()) {
            interleaveLists(
                filterRowsForSurface(extraHomeRows, surface).map { row ->
                    filterPostsForSurface(
                        row.posts,
                        surface,
                        requireKnownTypeIfMixed = !isPreferredTrayForSurface(row.title, surface)
                    )
                }
            )
        } else {
            emptyList()
        }
        return filterPostsForSurface(
            (basePool + fallbackPool).distinctBy { "${it.providerId}:${it.link.substringBefore("|")}" },
            surface
        )
    }

    private fun buildPlatformPool(
        surface: OttSurface,
        surfaceRows: List<VegaHomeRow>,
        extraHomeRows: List<VegaHomeRow> = emptyList()
    ): List<VegaPost> {
        val primaryPosts = filterPostsForSurface(surfaceRows.flatMap { it.posts }, surface)
            .distinctBy { it.link.substringBefore("|") }
        val matchingFromHome = if (surface != OttSurface.HOME && primaryPosts.size < 8 && extraHomeRows.isNotEmpty()) {
            extraHomeRows
                .filter { !isWrongTrayForSurface(it.title, surface) }
                .flatMap { row ->
                    filterPostsForSurface(
                        row.posts,
                        surface,
                        requireKnownTypeIfMixed = !isPreferredTrayForSurface(row.title, surface)
                    )
                }
        } else {
            emptyList()
        }
        return (primaryPosts + matchingFromHome).distinctBy { it.link.substringBefore("|") }
    }

    suspend fun getCombinedBrowsePage(
        filter: String,
        page: Int = 1,
        pageSize: Int = OTT_BROWSE_PAGE_SIZE,
        fallbackSurface: OttSurface = OttSurface.HOME
    ): OttBrowsePageResult = withContext(Dispatchers.IO) {
        val parts = filter.split("|")
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceAtLeast(1)
        val surface = OttSurface.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: fallbackSurface
        val pool = getOrBuildStableBrowsePool(
            filter = filter,
            surface = surface,
            parts = parts,
            allowNetwork = true
        ) ?: return@withContext OttBrowsePageResult(emptyList(), safePage, 1)
        paginateAndResolvePool(pool, surface, safePage, safeSize)
    }

    private suspend fun getOrBuildStableBrowsePool(
        filter: String,
        surface: OttSurface,
        parts: List<String>,
        allowNetwork: Boolean
    ): List<VegaPost>? {
        val poolKey = "${filter}|${surface.name}"
        val cachedPool = synchronized(lock) { browsePoolCache[poolKey] }
        if (!cachedPool.isNullOrEmpty()) return cachedPool

        val builtPool = when (parts.firstOrNull()) {
            "OTT_ALL" -> {
                val rows = if (allowNetwork) {
                    getCombinedSurfaceRowsFast(surface = surface, filterProvider = null, forceRefresh = false)
                } else {
                    getCachedCombinedSurfaceRows(surface = surface, filterProvider = null)
                }
                val homeRows = if (surface != OttSurface.HOME) {
                    if (allowNetwork) {
                        getCombinedSurfaceRowsFast(surface = OttSurface.HOME, filterProvider = null, forceRefresh = false)
                    } else {
                        getCachedCombinedSurfaceRows(surface = OttSurface.HOME, filterProvider = null)
                    }
                } else {
                    emptyList()
                }
                buildCombinedAllPool(surface, rows, homeRows)
            }
            "OTT_PLATFORM" -> {
                val provider = parts.getOrNull(2)?.let { OttProvider.fromId(it) } ?: return null
                val rows = if (allowNetwork) {
                    fetchSurfaceTrays(provider = provider, surface = surface, resolveTitlesLimit = 0)
                } else {
                    getCachedCombinedSurfaceRows(surface = surface, filterProvider = provider)
                }
                val homeRows = if (surface != OttSurface.HOME) {
                    if (allowNetwork) {
                        fetchSurfaceTrays(provider = provider, surface = OttSurface.HOME, resolveTitlesLimit = 0)
                    } else {
                        getCachedCombinedSurfaceRows(surface = OttSurface.HOME, filterProvider = provider)
                    }
                } else {
                    emptyList()
                }
                buildPlatformPool(surface, rows, homeRows)
            }
            "OTT" -> {
                val provider = parts.getOrNull(2)?.let { OttProvider.fromId(it) } ?: return null
                val targetTitle = parts.drop(3).joinToString("|")
                val rows = if (allowNetwork) {
                    fetchSurfaceTrays(provider = provider, surface = surface, resolveTitlesLimit = 0)
                } else {
                    getCachedCombinedSurfaceRows(surface = surface, filterProvider = provider)
                }
                val matched = rows.firstOrNull {
                    it.filter == filter || it.title.equals(targetTitle, ignoreCase = true)
                }
                filterPostsForSurface(matched?.posts.orEmpty(), surface)
                    .distinctBy { it.link.substringBefore("|") }
            }
            else -> emptyList()
        }
        if (builtPool.isNotEmpty()) {
            synchronized(lock) { browsePoolCache[poolKey] = builtPool }
        }
        return builtPool
    }

    private suspend fun paginateAndResolvePool(
        pool: List<VegaPost>,
        surface: OttSurface,
        page: Int,
        pageSize: Int
    ): OttBrowsePageResult {
        if (pool.isEmpty()) return OttBrowsePageResult(emptyList(), page, 1)
        val fromIdx = (page - 1) * pageSize
        if (fromIdx !in pool.indices) {
            val totalPages = ((pool.size + pageSize - 1) / pageSize).coerceAtLeast(1)
            return OttBrowsePageResult(emptyList(), page, totalPages)
        }
        // Scan forward across chunks when mixed trays filter out confirmed wrong-type items
        // so valid items later in the pool are not falsely reported as "Reached the last page".
        val chunkSize = if (surface == OttSurface.HOME) pageSize else pageSize + 15
        val collected = ArrayList<VegaPost>(pageSize)
        val seenKeys = HashSet<String>(pageSize * 2)
        var cursor = fromIdx
        var chunksScanned = 0
        while (collected.size < pageSize && cursor < pool.size && chunksScanned < 4) {
            val endIdx = minOf(pool.size, cursor + chunkSize)
            val chunk = pool.subList(cursor, endIdx)
            val resolvedChunk = resolveMissingPostMetadata(
                posts = chunk,
                maxToFetch = chunkSize,
                enrichArtwork = false
            )
            val filtered = filterPostsForSurface(resolvedChunk, surface)
            for (post in filtered) {
                val key = "${post.providerId}:${post.link.substringBefore("|")}"
                if (seenKeys.add(key)) {
                    collected.add(post)
                    if (collected.size >= pageSize) break
                }
            }
            cursor = endIdx
            chunksScanned++
            if (surface == OttSurface.HOME) break
        }
        val reFilteredTotal = filterPostsForSurface(pool, surface).size
        val totalPages = if (collected.isEmpty() && cursor >= pool.size) {
            (page - 1).coerceAtLeast(1)
        } else {
            maxOf(page, ((reFilteredTotal + pageSize - 1) / pageSize).coerceAtLeast(1))
        }
        return OttBrowsePageResult(collected, page, totalPages)
    }

    suspend fun getCombinedBrowsePosts(
        filter: String,
        fallbackSurface: OttSurface = OttSurface.HOME
    ): List<VegaPost> = getCombinedBrowsePage(
        filter = filter,
        page = 1,
        pageSize = 60,
        fallbackSurface = fallbackSurface
    ).posts

    /**
     * Synchronous 0ms cached browse page matching [filter] for instant Movies / TV Shows tab display.
     */
    fun getCachedBrowsePage(
        filter: String,
        page: Int = 1,
        pageSize: Int = OTT_BROWSE_PAGE_SIZE,
        fallbackSurface: OttSurface = OttSurface.HOME
    ): OttBrowsePageResult {
        ensurePrefsInitialized()
        val parts = filter.split("|")
        val surface = OttSurface.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: fallbackSurface
        val poolKey = "${filter}|${surface.name}"
        val cachedPool = synchronized(lock) { browsePoolCache[poolKey] }
        val pool = if (!cachedPool.isNullOrEmpty()) {
            filterPostsForSurface(applyCachedMetadataToPosts(cachedPool), surface)
        } else {
            val built = when (parts.firstOrNull()) {
                "OTT_ALL" -> {
                    val rows = getCachedCombinedSurfaceRows(surface = surface, filterProvider = null)
                    val homeRows = if (surface != OttSurface.HOME) {
                        getCachedCombinedSurfaceRows(surface = OttSurface.HOME, filterProvider = null)
                    } else {
                        emptyList()
                    }
                    buildCombinedAllPool(surface, rows, homeRows)
                }
                "OTT_PLATFORM" -> {
                    val provider = parts.getOrNull(2)?.let { OttProvider.fromId(it) }
                        ?: return OttBrowsePageResult(emptyList(), page.coerceAtLeast(1), 1)
                    val rows = getCachedCombinedSurfaceRows(surface = surface, filterProvider = provider)
                    val homeRows = if (surface != OttSurface.HOME) {
                        getCachedCombinedSurfaceRows(surface = OttSurface.HOME, filterProvider = provider)
                    } else {
                        emptyList()
                    }
                    buildPlatformPool(surface, rows, homeRows)
                }
                "OTT" -> {
                    val provider = parts.getOrNull(2)?.let { OttProvider.fromId(it) }
                        ?: return OttBrowsePageResult(emptyList(), page.coerceAtLeast(1), 1)
                    val targetTitle = parts.drop(3).joinToString("|")
                    val rows = getCachedCombinedSurfaceRows(surface = surface, filterProvider = provider)
                    val matched = rows.firstOrNull {
                        it.filter == filter || it.title.equals(targetTitle, ignoreCase = true)
                    }
                    filterPostsForSurface(matched?.posts.orEmpty(), surface)
                        .distinctBy { it.link.substringBefore("|") }
                }
                else -> emptyList()
            }
            if (built.isNotEmpty()) {
                synchronized(lock) { browsePoolCache[poolKey] = built }
            }
            built
        }
        return slicePagedPool(pool, page, pageSize)
    }

    private fun applyCachedMetadataToPosts(posts: List<VegaPost>): List<VegaPost> = posts.map { post ->
        val provider = OttProvider.fromId(post.providerId) ?: return@map post
        val id = post.link.substringBefore("|")
        val key = "${provider.providerId}:$id"
        val cachedTitle = synchronized(lock) { postTitleCache[key] }
        val cachedYear = synchronized(lock) { postYearCache[key] }
        val cachedHdPoster = synchronized(lock) { postHdPosterCache[key] }
        val cachedHdBackdrop = synchronized(lock) { postHdBackdropCache[key] }
        val finalTitle = post.title.ifBlank { cachedTitle.orEmpty() }
        post.copy(
            title = finalTitle,
            link = "$id|${provider.prefix}|${urlEncode(finalTitle)}",
            imageUrl = cachedHdPoster ?: upgradeMirrorImageUrl(post.imageUrl, id, provider),
            tag = post.tag ?: cachedYear,
            backdropUrl = cachedHdBackdrop ?: post.backdropUrl ?: defaultHeroBackdropUrl(id, provider)
        )
    }

    /**
     * Synchronous 0ms cached browse posts matching [filter] for instant Movies / TV Shows tab display.
     */
    fun getCachedBrowsePosts(
        filter: String,
        fallbackSurface: OttSurface = OttSurface.HOME
    ): List<VegaPost> = getCachedBrowsePage(
        filter = filter,
        page = 1,
        pageSize = OTT_BROWSE_PAGE_SIZE,
        fallbackSurface = fallbackSurface
    ).posts

    /**
     * Fast non-blocking HTML fetch for Movies/TV browse page before background type & artwork enrichment.
     */
    suspend fun getCombinedBrowsePageFast(
        filter: String,
        page: Int = 1,
        pageSize: Int = OTT_BROWSE_PAGE_SIZE,
        fallbackSurface: OttSurface = OttSurface.HOME
    ): OttBrowsePageResult = withContext(Dispatchers.IO) {
        val parts = filter.split("|")
        val pool = when (parts.firstOrNull()) {
            "OTT_ALL" -> {
                val surface = OttSurface.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: fallbackSurface
                val rows = getCombinedSurfaceRowsFast(surface = surface, filterProvider = null, forceRefresh = false)
                val homeRows = if (surface != OttSurface.HOME) {
                    getCombinedSurfaceRowsFast(surface = OttSurface.HOME, filterProvider = null, forceRefresh = false)
                } else {
                    emptyList()
                }
                buildCombinedAllPool(surface, rows, homeRows)
            }
            "OTT_PLATFORM" -> {
                val surface = OttSurface.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: fallbackSurface
                val provider = parts.getOrNull(2)?.let { OttProvider.fromId(it) }
                    ?: return@withContext OttBrowsePageResult(emptyList(), page.coerceAtLeast(1), 1)
                val rows = fetchSurfaceTrays(provider = provider, surface = surface, resolveTitlesLimit = 0)
                val homeRows = if (surface != OttSurface.HOME) {
                    fetchSurfaceTrays(provider = provider, surface = OttSurface.HOME, resolveTitlesLimit = 0)
                } else {
                    emptyList()
                }
                buildPlatformPool(surface, rows, homeRows)
            }
            "OTT" -> {
                val surface = OttSurface.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: fallbackSurface
                val provider = parts.getOrNull(2)?.let { OttProvider.fromId(it) }
                    ?: return@withContext OttBrowsePageResult(emptyList(), page.coerceAtLeast(1), 1)
                val targetTitle = parts.drop(3).joinToString("|")
                val rows = fetchSurfaceTrays(provider = provider, surface = surface, resolveTitlesLimit = 0)
                val matched = rows.firstOrNull {
                    it.filter == filter || it.title.equals(targetTitle, ignoreCase = true)
                }
                filterPostsForSurface(matched?.posts.orEmpty(), surface)
                    .distinctBy { it.link.substringBefore("|") }
            }
            else -> emptyList()
        }
        slicePagedPool(pool, page, pageSize)
    }

    suspend fun getCombinedBrowsePostsFast(
        filter: String,
        fallbackSurface: OttSurface = OttSurface.HOME
    ): List<VegaPost> = getCombinedBrowsePageFast(
        filter = filter,
        page = 1,
        pageSize = OTT_BROWSE_PAGE_SIZE,
        fallbackSurface = fallbackSurface
    ).posts

    private suspend fun resolveMissingTitlesForTrays(
        provider: OttProvider,
        rows: List<VegaHomeRow>,
        surface: OttSurface = OttSurface.HOME,
        maxToFetch: Int,
        perTrayPreviewCount: Int
    ): List<VegaHomeRow> = withContext(Dispatchers.IO) {
        val idsToFetch = LinkedHashSet<String>()
        for (row in rows.take(6)) {
            for (post in row.posts.take(perTrayPreviewCount)) {
                val id = post.link.substringBefore("|")
                val key = "${provider.providerId}:$id"
                val knownTitle = synchronized(lock) { postTitleCache[key] }
                val knownType = synchronized(lock) { postIsTvCache[key] }
                val needsMeta = (post.title.isBlank() && knownTitle.isNullOrBlank()) ||
                    (surface != OttSurface.HOME && knownType == null)
                if (needsMeta) {
                    idsToFetch.add(id)
                    if (idsToFetch.size >= maxToFetch) break
                }
            }
            if (idsToFetch.size >= maxToFetch) break
        }

        if (idsToFetch.isNotEmpty()) {
            val semaphore = Semaphore(3)
            supervisorScope {
                idsToFetch.map { id ->
                    async {
                        semaphore.withPermit {
                            runCatching {
                                getMeta(provider, "$id|${provider.prefix}|", allowWafPrompt = false)
                            }
                        }
                    }
                }.awaitAll()
            }
        }

        val withTitles = applyCachedTitles(rows, provider)
        val isTvHint = when (surface) {
            OttSurface.SERIES -> true
            OttSurface.MOVIES -> false
            OttSurface.HOME -> null
        }
        val artworkTargets = LinkedHashMap<String, Triple<String, String?, Boolean?>>()
        for (row in withTitles.take(6)) {
            for (post in row.posts.take(perTrayPreviewCount)) {
                val id = post.link.substringBefore("|")
                val cacheKey = "${provider.providerId}:$id"
                val resolvedTitle = post.title
                if (resolvedTitle.isBlank()) continue
                val alreadyHasHd = synchronized(lock) { postHdPosterCache.containsKey(cacheKey) }
                if (!alreadyHasHd && !artworkTargets.containsKey(cacheKey)) {
                    val tvFlag = synchronized(lock) { postIsTvCache[cacheKey] } ?: isTvHint
                    artworkTargets[cacheKey] = Triple(resolvedTitle, post.tag, tvFlag)
                    if (artworkTargets.size >= maxToFetch) break
                }
            }
            if (artworkTargets.size >= maxToFetch) break
        }

        if (artworkTargets.isNotEmpty()) {
            val artSemaphore = Semaphore(6)
            supervisorScope {
                artworkTargets.entries.map { (cacheKey, meta) ->
                    async {
                        artSemaphore.withPermit {
                            val match = lookupTmdbArtwork(
                                title = meta.first,
                                year = meta.second,
                                isTvHint = meta.third
                            )
                            if (match != null) {
                                cacheTmdbArtwork(cacheKey, match)
                            }
                        }
                    }
                }.awaitAll()
            }
        }
        filterRowsForSurface(applyCachedTitles(withTitles, provider), surface)
    }

    internal fun isWrongTrayForSurface(title: String, surface: OttSurface): Boolean {
        if (surface == OttSurface.HOME) return false
        val clean = title.trim().lowercase()
        val hasSeriesKeyword = Regex("""\b(tv\s*shows?|tv\s*series|web\s*series|series|k-?dramas?|kdrama|anime|sitcoms?|miniseries|docuseries|seasons?|soap)\b""").containsMatchIn(clean)
        val hasMovieKeyword = Regex("""\b(movies?|films?|cinema|blockbusters?|featurettes?)\b""").containsMatchIn(clean)
        return when (surface) {
            OttSurface.MOVIES -> hasSeriesKeyword && !hasMovieKeyword
            OttSurface.SERIES -> hasMovieKeyword && !hasSeriesKeyword
            OttSurface.HOME -> false
        }
    }

    internal fun isPreferredTrayForSurface(title: String, surface: OttSurface): Boolean {
        if (surface == OttSurface.HOME) return true
        val clean = title.trim().lowercase()
        val hasSeriesKeyword = Regex("""\b(tv\s*shows?|tv\s*series|web\s*series|series|k-?dramas?|kdrama|anime|sitcoms?|miniseries|docuseries)\b""").containsMatchIn(clean)
        val hasMovieKeyword = Regex("""\b(movies?|films?|cinema|blockbusters?)\b""").containsMatchIn(clean)
        return when (surface) {
            OttSurface.MOVIES -> hasMovieKeyword && !hasSeriesKeyword
            OttSurface.SERIES -> hasSeriesKeyword && !hasMovieKeyword
            OttSurface.HOME -> true
        }
    }

    internal fun filterRowsForSurface(rows: List<VegaHomeRow>, surface: OttSurface): List<VegaHomeRow> {
        if (surface == OttSurface.HOME) return rows
        return rows.mapNotNull { row ->
            if (isWrongTrayForSurface(row.title, surface)) {
                return@mapNotNull null
            }
            val filteredPosts = filterPostsForSurface(row.posts, surface)
            if (filteredPosts.isEmpty()) null else row.copy(posts = filteredPosts)
        }
    }

    internal fun filterPostsForSurface(
        posts: List<VegaPost>,
        surface: OttSurface,
        requireKnownTypeIfMixed: Boolean = false
    ): List<VegaPost> {
        if (surface == OttSurface.HOME) return posts
        val wantSeries = surface == OttSurface.SERIES
        return posts.filter { post ->
            val id = post.link.substringBefore("|")
            val knownIsTv = synchronized(lock) { postIsTvCache["${post.providerId}:$id"] }
            val titleHintTv = if (post.title.contains("Season ", ignoreCase = true) ||
                post.title.contains("(Series)", ignoreCase = true)
            ) {
                true
            } else {
                null
            }
            val resolvedIsTv = knownIsTv ?: titleHintTv
            if (resolvedIsTv != null) {
                resolvedIsTv == wantSeries
            } else {
                !requireKnownTypeIfMixed
            }
        }
    }

    suspend fun enrichPostsArtwork(
        posts: List<VegaPost>,
        maxLookups: Int = 18,
        isTvHint: Boolean? = null
    ): List<VegaPost> = withContext(Dispatchers.IO) {
        if (posts.isEmpty()) return@withContext posts
        val semaphore = Semaphore(6)
        val targets = LinkedHashMap<String, Triple<OttProvider, VegaPost, Boolean?>>()
        for (post in posts) {
            val provider = OttProvider.fromId(post.providerId) ?: continue
            val id = post.link.substringBefore("|")
            if (id.isBlank() || post.title.isBlank()) continue
            val cacheKey = "${provider.providerId}:$id"
            val hasHd = synchronized(lock) { postHdPosterCache.containsKey(cacheKey) }
            if (!hasHd && !targets.containsKey(cacheKey)) {
                val tvFlag = synchronized(lock) { postIsTvCache[cacheKey] } ?: isTvHint
                targets[cacheKey] = Triple(provider, post, tvFlag)
                if (targets.size >= maxLookups) break
            }
        }
        if (targets.isNotEmpty()) {
            supervisorScope {
                targets.entries.map { (cacheKey, entry) ->
                    async {
                        semaphore.withPermit {
                            val match = lookupTmdbArtwork(
                                title = entry.second.title,
                                year = entry.second.tag,
                                isTvHint = entry.third
                            )
                            if (match != null) {
                                cacheTmdbArtwork(cacheKey, match)
                            }
                        }
                    }
                }.awaitAll()
            }
        }
        posts.map { post ->
            val provider = OttProvider.fromId(post.providerId) ?: return@map post
            val id = post.link.substringBefore("|")
            val cacheKey = "${provider.providerId}:$id"
            val hdPoster = synchronized(lock) { postHdPosterCache[cacheKey] }
            val hdBackdrop = synchronized(lock) { postHdBackdropCache[cacheKey] }
            val cachedYear = synchronized(lock) { postYearCache[cacheKey] }
            post.copy(
                imageUrl = hdPoster ?: upgradeMirrorImageUrl(post.imageUrl, id, provider),
                tag = post.tag ?: cachedYear,
                backdropUrl = hdBackdrop ?: post.backdropUrl ?: defaultHeroBackdropUrl(id, provider)
            )
        }
    }

    /**
     * Resolves missing titles, years, types, and HD artwork for every card in [posts]
     * (used by Category Drill-Down & Movies/TV grids so cards past #5 never fall back to provider names).
     */
    suspend fun resolveMissingPostMetadata(
        posts: List<VegaPost>,
        maxToFetch: Int = 60,
        enrichArtwork: Boolean = true
    ): List<VegaPost> = withContext(Dispatchers.IO) {
        if (posts.isEmpty()) return@withContext posts
        val missingTargets = LinkedHashMap<String, Pair<OttProvider, String>>()
        for (post in posts) {
            val provider = OttProvider.fromId(post.providerId) ?: continue
            val id = post.link.substringBefore("|")
            if (id.isBlank()) continue
            val cacheKey = "${provider.providerId}:$id"
            val knownTitle = synchronized(lock) { postTitleCache[cacheKey] }
            if (post.title.isBlank() && knownTitle.isNullOrBlank() && !missingTargets.containsKey(cacheKey)) {
                missingTargets[cacheKey] = provider to id
                if (missingTargets.size >= maxToFetch) break
            }
        }
        if (missingTargets.isNotEmpty()) {
            val semaphore = Semaphore(3)
            supervisorScope {
                missingTargets.values.map { (provider, id) ->
                    async {
                        semaphore.withPermit {
                            runCatching {
                                getMeta(
                                    provider = provider,
                                    postLink = "$id|${provider.prefix}|",
                                    allowWafPrompt = false,
                                    resolveTmdbArtwork = false
                                )
                            }
                        }
                    }
                }.awaitAll()
            }
            scheduleDiskCachePersist()
        }

        val withResolvedTitles = applyCachedMetadataToPosts(posts)
        if (enrichArtwork) enrichPostsArtwork(withResolvedTitles, maxLookups = maxToFetch) else withResolvedTitles
    }

    private fun applyCachedTitles(rows: List<VegaHomeRow>, provider: OttProvider): List<VegaHomeRow> {
        return rows.map { row ->
            val enrichedPosts = row.posts.map { post ->
                val id = post.link.substringBefore("|")
                val key = "${provider.providerId}:$id"
                val cachedTitle = synchronized(lock) { postTitleCache[key] }
                val cachedYear = synchronized(lock) { postYearCache[key] }
                val cachedHdPoster = synchronized(lock) { postHdPosterCache[key] }
                val cachedHdBackdrop = synchronized(lock) { postHdBackdropCache[key] }
                val finalTitle = post.title.ifBlank { cachedTitle.orEmpty() }
                val finalPoster = cachedHdPoster ?: upgradeMirrorImageUrl(post.imageUrl, id, provider)
                val finalBackdrop = cachedHdBackdrop ?: post.backdropUrl ?: defaultHeroBackdropUrl(id, provider)
                val finalTag = post.tag ?: cachedYear
                if (finalTitle != post.title ||
                    finalTag != post.tag ||
                    finalPoster != post.imageUrl ||
                    finalBackdrop != post.backdropUrl
                ) {
                    post.copy(
                        title = finalTitle,
                        link = "$id|${provider.prefix}|${urlEncode(finalTitle)}",
                        imageUrl = finalPoster,
                        tag = finalTag,
                        backdropUrl = finalBackdrop
                    )
                } else {
                    post
                }
            }
            row.copy(posts = enrichedPosts)
        }
    }

    private fun isUiSwitcherHeading(heading: String): Boolean {
        if (heading.isBlank()) return true
        val clean = heading.trim().lowercase()
        return clean == "netflix" ||
            clean == "primevideo" ||
            clean == "prime video" ||
            clean == "disney+ hotstar" ||
            clean == "disney+" ||
            clean == "netmirror"
    }

    private fun decodeHtmlEntities(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
    }

    private fun <T> interleaveLists(lists: List<List<T>>): List<T> {
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        val out = ArrayList<T>()
        for (i in 0 until maxLen) {
            for (list in lists) {
                if (i < list.size) out.add(list[i])
            }
        }
        return out
    }

    fun getCachedMeta(provider: OttProvider, postLink: String): VegaMetaInfo? {
        ensurePrefsInitialized()
        val id = postLink.substringBefore("|").trim()
        if (id.isBlank()) return null
        return synchronized(lock) { metaCache["${provider.providerId}:$id"] }
    }

    /**
     * Builds rich instant Details metadata from TMDB + local caches in <300ms so Details never blocks
     * for 30-35s if the OTT gateway session is refreshing in the background.
     */
    suspend fun buildInstantTmdbFallbackMeta(
        provider: OttProvider,
        postLink: String,
        titleHint: String = "",
        yearHint: String? = null,
        isTvHint: Boolean? = null,
        posterHint: String = ""
    ): VegaMetaInfo? {
        getCachedMeta(provider, postLink)?.let { return it }
        val parts = postLink.split("|")
        val id = parts.firstOrNull()?.trim().orEmpty()
        if (id.isBlank()) return null
        val cacheKey = "${provider.providerId}:$id"
        val resolvedTitle = titleHint.ifBlank {
            parts.getOrNull(2)?.let { urlDecodeSafe(it) }.orEmpty()
        }.ifBlank {
            synchronized(lock) { postTitleCache[cacheKey] }.orEmpty()
        }
        val displayTitle = resolvedTitle.ifBlank { provider.serverBrand }

        val yearStr = yearHint?.takeIf { it.isNotBlank() }
            ?: synchronized(lock) { postYearCache[cacheKey] }
        val knownIsTv = isTvHint ?: synchronized(lock) { postIsTvCache[cacheKey] }

        val match = if (resolvedTitle.isNotBlank()) {
            withTimeoutOrNull(1_600L) {
                lookupTmdbArtwork(title = resolvedTitle, year = yearStr, isTvHint = knownIsTv)
            }?.also { cacheTmdbArtwork(cacheKey, it) }
        } else {
            null
        }
        val tmdbId = match?.tmdbId ?: synchronized(lock) { postTmdbIdCache[cacheKey] }
        val isSeries = knownIsTv == true

        var synopsis = ""
        val tags = mutableListOf<String>()
        yearStr?.let(tags::add)
        var cast = emptyList<String>()
        var rating = ""
        var resolvedLogo = synchronized(lock) { postHdLogoCache[cacheKey] }.orEmpty()
        var resolvedPoster = match?.posterUrl
            ?: synchronized(lock) { postHdPosterCache[cacheKey] }
            ?: posterHint.ifBlank { posterUrl(id, provider) }
        var resolvedBackdrop = match?.backdropUrl
            ?: synchronized(lock) { postHdBackdropCache[cacheKey] }
            ?: defaultHeroBackdropUrl(id, provider).orEmpty()

        var fallbackTvSeasonGroups: List<VegaLinkGroup> = emptyList()

        if (tmdbId != null &&
            transportOverrideForTest == null &&
            tmdbArtworkLookupOverrideForTest == null &&
            BuildConfig.TMDB_API_KEY.isNotBlank()
        ) {
            withTimeoutOrNull(1_600L) {
                runCatching {
                    val api = TmdbApiService.instance
                    if (isSeries) {
                        val tv = api.getTvDetails(tvId = tmdbId, appendToResponse = "credits,images")
                        synopsis = tv.overview.orEmpty()
                        tv.firstAirDate?.take(4)?.takeIf { it.isNotBlank() && it !in tags }?.let(tags::add)
                        tv.genres?.mapNotNull { it.name.takeIf { n -> n.isNotBlank() } }?.forEach { g ->
                            if (g !in tags) tags.add(g)
                        }
                        cast = tv.credits?.cast?.mapNotNull { it.name.takeIf { n -> n.isNotBlank() } }?.take(8).orEmpty()
                        if (tv.voteAverage > 0.0) rating = "${(tv.voteAverage * 10).toInt()}% match"
                        tv.fullPosterUrl?.let { resolvedPoster = it }
                        tv.fullBackdropUrl?.let { resolvedBackdrop = it }
                        tv.fullLogoUrl?.let {
                            resolvedLogo = it
                            synchronized(lock) { postHdLogoCache[cacheKey] = it }
                        }
                        fallbackTvSeasonGroups = tv.seasons.orEmpty()
                            .filter { it.seasonNumber > 0 && (it.episodeCount ?: 1) > 0 }
                            .sortedBy { it.seasonNumber }
                            .map { s ->
                                val sNum = s.seasonNumber
                                VegaLinkGroup(
                                    title = "Season $sNum",
                                    episodesLink = "tmdb|$tmdbId|$sNum|$id|${urlEncode(displayTitle)}"
                                )
                            }
                    } else {
                        val mv = api.getMovieDetails(movieId = tmdbId, appendToResponse = "credits,images")
                        synopsis = mv.overview.orEmpty()
                        mv.releaseDate?.take(4)?.takeIf { it.isNotBlank() && it !in tags }?.let(tags::add)
                        mv.genres?.mapNotNull { it.name.takeIf { n -> n.isNotBlank() } }?.forEach { g ->
                            if (g !in tags) tags.add(g)
                        }
                        cast = mv.credits?.cast?.mapNotNull { it.name.takeIf { n -> n.isNotBlank() } }?.take(8).orEmpty()
                        if (mv.voteAverage > 0.0) rating = "${(mv.voteAverage * 10).toInt()}% match"
                        mv.fullPosterUrl?.let { resolvedPoster = it }
                        mv.fullBackdropUrl?.let { resolvedBackdrop = it }
                        mv.fullLogoUrl?.let {
                            resolvedLogo = it
                            synchronized(lock) { postHdLogoCache[cacheKey] = it }
                        }
                    }
                }
            }
        }
        if (resolvedLogo.isBlank() && tmdbId != null) {
            withTimeoutOrNull(1_200L) {
                lookupTmdbLogoUrl(tmdbId = tmdbId, isSeries = isSeries)
            }?.let {
                resolvedLogo = it
                synchronized(lock) { postHdLogoCache[cacheKey] = it }
            }
        }

        return VegaMetaInfo(
            providerId = provider.providerId,
            link = postLink,
            title = displayTitle,
            posterUrl = resolvedPoster,
            backdropUrl = resolvedBackdrop,
            logoUrl = resolvedLogo,
            synopsis = synopsis,
            imdbId = "",
            tmdbId = tmdbId,
            type = if (isSeries) "series" else "movie",
            tags = tags,
            cast = cast,
            rating = rating,
            linkList = fallbackTvSeasonGroups.ifEmpty {
                listOf(
                    VegaLinkGroup(
                        title = displayTitle,
                        directLinks = listOf(
                            VegaDirectLink(
                                title = displayTitle,
                                link = "$id|${provider.prefix}|${urlEncode(displayTitle)}",
                                type = if (isSeries) "series" else "movie"
                            )
                        )
                    )
                )
            }
        )
    }

    suspend fun enrichMetaArtwork(provider: OttProvider, meta: VegaMetaInfo): VegaMetaInfo {
        val id = meta.link.substringBefore("|").trim()
        if (id.isBlank() || meta.title.isBlank() || meta.title == "Untitled") return meta
        val cacheKey = "${provider.providerId}:$id"
        val yearStr = meta.tags.firstOrNull { it.matches(Regex("""^\d{4}$""")) }
        val isSeries = meta.type.equals("series", ignoreCase = true) ||
            meta.linkList.any { !it.episodesLink.isNullOrBlank() }

        var resolvedTmdbId = meta.tmdbId ?: synchronized(lock) { postTmdbIdCache[cacheKey] }
        var resolvedPoster = meta.posterUrl
        var resolvedBackdrop = meta.backdropUrl
        var changed = false

        if (resolvedTmdbId == null) {
            val tmdbMatch = lookupTmdbArtwork(title = meta.title, year = yearStr, isTvHint = isSeries)?.also { match ->
                cacheTmdbArtwork(cacheKey, match)
            }
            if (tmdbMatch != null) {
                resolvedTmdbId = tmdbMatch.tmdbId
                resolvedPoster = tmdbMatch.posterUrl
                resolvedBackdrop = tmdbMatch.backdropUrl ?: resolvedBackdrop
                changed = true
            }
        }

        var resolvedLogo = meta.logoUrl.ifBlank {
            synchronized(lock) { postHdLogoCache[cacheKey] }.orEmpty()
        }
        if (resolvedLogo.isBlank() && resolvedTmdbId != null) {
            val fetchedLogo = lookupTmdbLogoUrl(tmdbId = resolvedTmdbId, isSeries = isSeries)
            if (!fetchedLogo.isNullOrBlank()) {
                resolvedLogo = fetchedLogo
                synchronized(lock) { postHdLogoCache[cacheKey] = fetchedLogo }
                changed = true
            }
        } else if (resolvedLogo.isNotBlank() && resolvedLogo != meta.logoUrl) {
            changed = true
        }

        if (!changed && meta.tmdbId == resolvedTmdbId) return meta
        val updated = meta.copy(
            posterUrl = resolvedPoster,
            backdropUrl = resolvedBackdrop,
            logoUrl = resolvedLogo,
            tmdbId = resolvedTmdbId
        )
        synchronized(lock) { metaCache[cacheKey] = updated }
        scheduleDiskCachePersist()
        return updated
    }

    suspend fun getMeta(
        provider: OttProvider,
        postLink: String,
        allowWafPrompt: Boolean = true,
        resolveTmdbArtwork: Boolean = true
    ): VegaMetaInfo? {
        val parts = postLink.split("|")
        val id = parts.firstOrNull()?.trim().orEmpty()
        if (id.isBlank()) return null
        val cacheKey = "${provider.providerId}:$id"
        val cached = synchronized(lock) { metaCache[cacheKey] }
        if (cached != null) {
            maybeScheduleBackgroundKeepAlive()
            return if (!resolveTmdbArtwork || (cached.tmdbId != null && cached.logoUrl.isNotBlank())) {
                cached
            } else {
                enrichMetaArtwork(provider, cached)
            }
        }
        val titleHint = parts.getOrNull(2)?.let { urlDecodeSafe(it) }.orEmpty()
        val token = ensureSessionToken(forceRefresh = false, allowWafPrompt = allowWafPrompt) ?: return null
        val baseUrl = effectivePostBaseUrl(provider, getBaseUrl())
        val epoch = System.currentTimeMillis() / 1000L

        val data = executeAuthenticatedApi(
            baseUrl = baseUrl,
            path = "/mobile/${provider.prefixPath}post.php?id=${urlEncode(id)}&t=$epoch",
            provider = provider,
            token = token,
            allowWafPrompt = allowWafPrompt
        ) ?: return null

        val title = data.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            .ifBlank { titleHint }
        val synopsis = data.get("desc")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        val tags = mutableListOf<String>()
        val yearStr = data.get("year")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotBlank() }
        yearStr?.let(tags::add)
        synchronized(lock) {
            val cacheKey = "${provider.providerId}:$id"
            if (title.isNotBlank()) postTitleCache[cacheKey] = title
            if (!yearStr.isNullOrBlank()) postYearCache[cacheKey] = yearStr
        }
        data.get("genre")?.takeIf { it.isJsonPrimitive }?.asString?.split(",")
            ?.map { it.trim() }?.filter { it.isNotBlank() }?.forEach(tags::add)
        val cast = data.get("cast")?.takeIf { it.isJsonPrimitive }?.asString?.split(",")
            ?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()

        val linkList = mutableListOf<VegaLinkGroup>()
        val mediaTypeStr = data.get("type")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        val seasons = data.get("season")?.takeIf { it.isJsonArray }?.asJsonArray
        val inlineEpisodes = data.get("episodes")?.takeIf { it.isJsonArray }?.asJsonArray

        val validSeasons = seasons?.filter { elem ->
            elem.isJsonObject &&
                elem.asJsonObject.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.isNotBlank() == true
        }.orEmpty()
        val validInlineEpisodes = inlineEpisodes?.filter { elem ->
            elem.isJsonObject &&
                elem.asJsonObject.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.isNotBlank() == true
        }.orEmpty()

        // Netflix movies explicitly set type="m" and return episodes=[null] (size 1, element JsonNull);
        // treat as series only when valid seasons exist or type is not movie with non-null episode objects.
        val isSeries = validSeasons.isNotEmpty() ||
            mediaTypeStr.equals("t", ignoreCase = true) ||
            (!mediaTypeStr.equals("m", ignoreCase = true) && validInlineEpisodes.isNotEmpty())
        val isExplicitMovie = mediaTypeStr.equals("m", ignoreCase = true) && !isSeries
        if (isSeries || isExplicitMovie) {
            synchronized(lock) {
                postIsTvCache["${provider.providerId}:$id"] = isSeries
            }
        }

        if (validSeasons.isNotEmpty()) {
            for (sElem in validSeasons) {
                val sObj = sElem.asJsonObject
                val sId = sObj.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                if (sId.isBlank()) continue
                val rawNum = sObj.get("s")?.takeIf { it.isJsonPrimitive }?.asString
                    ?: sObj.get("name")?.takeIf { it.isJsonPrimitive }?.asString
                    ?: "1"
                val cleanNum = rawNum.replace(Regex("""[^0-9]"""), "").ifBlank { "1" }
                linkList.add(
                    VegaLinkGroup(
                        title = "Season $cleanNum",
                        episodesLink = "$sId|$id|${provider.prefix}|${urlEncode(title)}|$cleanNum"
                    )
                )
            }
        } else if (isSeries && validInlineEpisodes.isNotEmpty()) {
            val inlineEpLink = "$id|$id|${provider.prefix}|${urlEncode(title)}|1"
            val parsedInline = validInlineEpisodes.mapIndexedNotNull { idx, elem ->
                val epObj = elem.asJsonObject
                val epId = epObj.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                if (epId.isBlank()) return@mapIndexedNotNull null
                val epRawNum = epObj.get("ep")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val epDigits = epRawNum.replace(Regex("""[^0-9]"""), "").ifBlank { (idx + 1).toString() }
                val epTitle = epObj.get("t")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val formattedTitle = if (epTitle.isNotBlank()) "Episode $epDigits: $epTitle" else "Episode $epDigits"
                VegaEpisode(
                    id = epId,
                    title = formattedTitle,
                    link = "$epId|${provider.prefix}|${urlEncode(title)}|1|$epDigits"
                )
            }
            if (parsedInline.isNotEmpty()) {
                synchronized(lock) { inlineEpisodesByLink[inlineEpLink] = parsedInline }
            }
            linkList.add(
                VegaLinkGroup(
                    title = "Season 1",
                    episodesLink = inlineEpLink
                )
            )
        } else {
            linkList.add(
                VegaLinkGroup(
                    title = title.ifBlank { "Movie" },
                    directLinks = listOf(
                        VegaDirectLink(
                            title = title.ifBlank { "Movie" },
                            link = "$id|${provider.prefix}|${urlEncode(title)}",
                            type = "movie"
                        )
                    )
                )
            )
        }

        val cachedHdPoster = synchronized(lock) { postHdPosterCache[cacheKey] }
        val cachedHdBackdrop = synchronized(lock) { postHdBackdropCache[cacheKey] }
        val cachedHdLogo = synchronized(lock) { postHdLogoCache[cacheKey] }
        val cachedTmdbId = synchronized(lock) { postTmdbIdCache[cacheKey] }
        val tmdbMatch = if (resolveTmdbArtwork && (cachedHdPoster == null || cachedTmdbId == null) && title.isNotBlank()) {
            lookupTmdbArtwork(title = title, year = yearStr, isTvHint = isSeries)?.also { match ->
                cacheTmdbArtwork(cacheKey, match)
            }
        } else {
            null
        }
        val finalTmdbId = tmdbMatch?.tmdbId ?: cachedTmdbId
        val finalLogo = cachedHdLogo ?: if (resolveTmdbArtwork && finalTmdbId != null) {
            lookupTmdbLogoUrl(tmdbId = finalTmdbId, isSeries = isSeries)?.also { url ->
                synchronized(lock) { postHdLogoCache[cacheKey] = url }
            }.orEmpty()
        } else {
            ""
        }
        val finalPoster = tmdbMatch?.posterUrl ?: cachedHdPoster ?: posterUrl(id, provider)
        val finalBackdrop = tmdbMatch?.backdropUrl ?: cachedHdBackdrop ?: defaultHeroBackdropUrl(id, provider).orEmpty()

        val result = VegaMetaInfo(
            providerId = provider.providerId,
            link = postLink,
            title = title.ifBlank { "Untitled" },
            posterUrl = finalPoster,
            backdropUrl = finalBackdrop,
            logoUrl = finalLogo,
            synopsis = synopsis,
            imdbId = "",
            tmdbId = finalTmdbId,
            type = if (isSeries) "series" else "movie",
            tags = tags,
            cast = cast,
            rating = data.get("match")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            linkList = linkList
        )
        synchronized(lock) { metaCache[cacheKey] = result }
        return result
    }

    suspend fun getEpisodes(
        provider: OttProvider,
        episodesLink: String,
        targetEpisode: Int? = null,
        allowWafPrompt: Boolean = true
    ): List<VegaEpisode> {
        val parts = episodesLink.split("|")
        if (parts.firstOrNull() == "tmdb") {
            val tmdbTvId = parts.getOrNull(1)?.toIntOrNull() ?: return emptyList()
            val sNum = parts.getOrNull(2)?.toIntOrNull() ?: 1
            val origPostId = parts.getOrNull(3)?.trim().orEmpty()
            val titleHint = parts.getOrNull(4)?.let { urlDecodeSafe(it) }.orEmpty()
            val epCacheKey = "${provider.providerId}:$episodesLink"
            val cachedTmdbEps = synchronized(lock) { episodesCache[epCacheKey] }
            if (!cachedTmdbEps.isNullOrEmpty()) return cachedTmdbEps
            val eps = runCatching {
                TmdbApiService.instance.getTvSeasonDetails(tmdbTvId, sNum).episodes.orEmpty()
                    .sortedBy { it.episodeNumber }
                    .map { ep ->
                        val formattedTitle = if (ep.name.isNotBlank()) {
                            "Episode ${ep.episodeNumber}: ${ep.name}"
                        } else {
                            "Episode ${ep.episodeNumber}"
                        }
                        VegaEpisode(
                            id = "tmdb_${tmdbTvId}_${sNum}_${ep.episodeNumber}",
                            title = formattedTitle,
                            link = "$origPostId|${provider.prefix}|${urlEncode(titleHint)}|$sNum|${ep.episodeNumber}"
                        )
                    }
            }.getOrDefault(emptyList())
            if (eps.isNotEmpty()) {
                synchronized(lock) { episodesCache[epCacheKey] = eps }
            }
            return eps
        }
        val seasonId = parts.getOrNull(0)?.trim().orEmpty()
        val seriesId = parts.getOrNull(1)?.trim().orEmpty().ifBlank { seasonId }
        val titleHint = parts.getOrNull(3)?.let { urlDecodeSafe(it) }.orEmpty()
        val seasonNum = parts.getOrNull(4)?.trim().orEmpty().ifBlank { "1" }
        if (seasonId.isBlank()) return emptyList()

        val epCacheKey = "${provider.providerId}:$episodesLink"
        if (targetEpisode == null) {
            val cachedEps = synchronized(lock) { episodesCache[epCacheKey] }
            if (!cachedEps.isNullOrEmpty()) return cachedEps
        }

        val token = ensureSessionToken(forceRefresh = false, allowWafPrompt = allowWafPrompt) ?: return emptyList()
        val baseUrl = effectivePostBaseUrl(provider, getBaseUrl())
        val collected = mutableListOf<VegaEpisode>()
        val seenIds = HashSet<String>()

        for (page in 1..10) {
            val epoch = System.currentTimeMillis() / 1000L
            val path = "/mobile/${provider.prefixPath}episodes.php?s=${urlEncode(seasonId)}&series=${urlEncode(seriesId)}&t=$epoch&page=$page"
            val obj = executeAuthenticatedApi(
                baseUrl = baseUrl,
                path = path,
                provider = provider,
                token = token,
                allowWafPrompt = allowWafPrompt
            ) ?: break

            val arr = obj.get("episodes")?.takeIf { it.isJsonArray }?.asJsonArray ?: break
            var addedThisPage = 0
            for (epElem in arr) {
                if (!epElem.isJsonObject) continue
                val epObj = epElem.asJsonObject
                val epId = epObj.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                if (epId.isBlank() || !seenIds.add(epId)) continue
                val epRawNum = epObj.get("ep")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val epDigits = epRawNum.replace(Regex("""[^0-9]"""), "")
                    .ifBlank { (collected.size + 1).toString() }
                val epTitle = epObj.get("t")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val formattedTitle = if (epTitle.isNotBlank()) "Episode $epDigits: $epTitle" else "Episode $epDigits"
                collected.add(
                    VegaEpisode(
                        id = epId,
                        title = formattedTitle,
                        link = "$epId|${provider.prefix}|${urlEncode(titleHint)}|$seasonNum|$epDigits"
                    )
                )
                addedThisPage++
            }
            if (targetEpisode != null && collected.any { ep ->
                    ep.link.split("|").getOrNull(4)?.toIntOrNull() == targetEpisode
                }
            ) {
                break
            }
            val nextPageShow = obj.get("nextPageShow")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
            if (nextPageShow != 1 || addedThisPage == 0) break
        }
        if (collected.isEmpty()) {
            val cachedInline = synchronized(lock) { inlineEpisodesByLink[episodesLink] }
            if (!cachedInline.isNullOrEmpty()) {
                if (targetEpisode == null) {
                    synchronized(lock) { episodesCache[epCacheKey] = cachedInline }
                }
                return cachedInline
            }
        }
        if (collected.isNotEmpty() && targetEpisode == null) {
            synchronized(lock) { episodesCache[epCacheKey] = collected }
        }
        return collected
    }

    suspend fun getStreams(
        provider: OttProvider,
        link: String,
        fallbackTitle: String,
        allowWafPrompt: Boolean = true,
        maxHandshakeWaitMs: Long = Long.MAX_VALUE
    ): List<StreamItem> {
        val parts = link.split("|")
        val id = parts.firstOrNull()?.trim().orEmpty()
        if (id.isBlank()) return emptyList()
        val parsedTitle = parts.getOrNull(2)?.let { urlDecodeSafe(it) }.orEmpty().ifBlank { fallbackTitle }

        val baseUrl = effectivePlaylistBaseUrl(provider, getBaseUrl())
        var token = ensureSessionToken(
            forceRefresh = false,
            allowWafPrompt = allowWafPrompt,
            maxWaitMs = maxHandshakeWaitMs
        )
        if (token == null) {
            return withTimeoutOrNull(2_500L) {
                fetchNewTvFallback(provider, id, baseUrl, fallbackTitle)
            }.orEmpty()
        }
        val pathsToTry = buildList {
            if (provider.prefixPath.isNotBlank()) add("/mobile/${provider.prefixPath}playlist.php")
            add("/mobile/playlist.php")
        }

        suspend fun fetchFromPlaylist(curToken: String): List<StreamItem> {
            val tm = System.currentTimeMillis() / 1000L
            for (plBase in pathsToTry) {
                val path = "$plBase?id=${urlEncode(id)}&t=${urlEncode(parsedTitle.ifBlank { "Title" })}&tm=$tm"
                val entry = executeAuthenticatedPlaylist(
                    baseUrl = baseUrl,
                    path = path,
                    provider = provider,
                    token = curToken,
                    allowWafPrompt = allowWafPrompt
                ) ?: continue
                val sources = entry.get("sources")?.takeIf { it.isJsonArray }?.asJsonArray
                if (sources != null && sources.size() > 0) {
                    return mapPlaylistToStreams(entry, provider, baseUrl, curToken, fallbackTitle)
                }
            }
            return emptyList()
        }

        var items = fetchFromPlaylist(token)
        val hasStaleTokenMarker = items.any { it.url.contains("in=unknown", ignoreCase = true) }
        val needsTokenRefresh = (items.isNotEmpty() && (hasStaleTokenMarker || containsAbuseVideo(items.first(), provider, baseUrl))) ||
            items.isEmpty()
        if (needsTokenRefresh) {
            if (items.isNotEmpty()) {
                // Try fast sessionless NewTV streams FIRST before blocking Play for handshake (skipped when on OTP cooldown)
                val newTvQuick = withTimeoutOrNull(3_500L) {
                    fetchNewTvFallback(provider, id, baseUrl, fallbackTitle)
                }.orEmpty()
                if (newTvQuick.isNotEmpty()) {
                    maybeScheduleBackgroundKeepAlive(forceProbe = true)
                    return newTvQuick
                }
            }
            val effectiveWaitMs = if (transportOverrideForTest == null && allowWafPrompt && maxHandshakeWaitMs > 0L) {
                maxOf(maxHandshakeWaitMs, 18_000L)
            } else {
                maxHandshakeWaitMs
            }
            val refreshed = ensureSessionToken(
                forceRefresh = true,
                allowWafPrompt = allowWafPrompt,
                maxWaitMs = effectiveWaitMs
            )
            if (!refreshed.isNullOrBlank()) {
                token = refreshed
                items = fetchFromPlaylist(token)
                    .filterNot { it.url.contains("in=unknown", ignoreCase = true) }
            } else {
                items = emptyList()
            }
        }
        if (items.isNotEmpty()) return items

        // Secondary fallback via NewTV player API
        return fetchNewTvFallback(provider, id, baseUrl, fallbackTitle)
    }

    private suspend fun executeAuthenticatedApi(
        baseUrl: String,
        path: String,
        provider: OttProvider,
        token: String,
        allowWafPrompt: Boolean,
        retryOnInvalidUser: Boolean = true
    ): JsonObject? {
        val cookieHeader = buildSessionCookieHeader(provider, token, baseUrl)
        val result = executeWithCfAndRedirectHandling(
            origin = baseUrl,
            path = path,
            cookieStr = cookieHeader,
            extraHeaders = mapOf(
                "X-Requested-With" to "XMLHttpRequest",
                "Accept" to "application/json, text/plain, */*"
            ),
            allowWafPrompt = allowWafPrompt,
            timeoutMs = 8_000L
        )
        val rawBody = result.response.body
        val obj = parseJsonObject(rawBody)
        val isCfBlock = isCloudflareChallenge(result.response)
        val isRateLimit = result.response.statusCode == 429 ||
            rawBody.contains("too many requests", ignoreCase = true)
        val hasInvalidUserMarker = obj?.get("error")?.takeIf { it.isJsonPrimitive }
            ?.asString?.contains("Invalid User", ignoreCase = true) == true
        val hasChallengeHtml = !isCfBlock && obj == null &&
            (rawBody.contains("data-addhash") || rawBody.contains("verify2.php"))
        val isAuthFailureStatus = !isCfBlock && !isRateLimit &&
            (result.response.statusCode == 401 || result.response.statusCode == 403)
        val shouldRefreshSession = hasInvalidUserMarker || hasChallengeHtml || isAuthFailureStatus
        if (shouldRefreshSession && retryOnInvalidUser) {
            if (!allowWafPrompt) {
                // Background enrichment / prefetches must never nuke a working global token or trigger 35s blocks
                maybeScheduleBackgroundKeepAlive(forceProbe = true)
                return null
            }
            // Before assuming session expiry, quickly probe /mobile/home?app=1 with existing token + cookies
            val probeResp = runCatching {
                executeWithCfAndRedirectHandling(
                    origin = result.effectiveOrigin,
                    path = "/mobile/home?app=1",
                    cookieStr = cookieHeader,
                    extraHeaders = mapOf(
                        "X-Requested-With" to "com.netmirror.app",
                        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                    ),
                    allowWafPrompt = false,
                    timeoutMs = 5_000L
                ).response
            }.getOrNull()

            if (probeResp == null) {
                // Network timeout / transient socket blip during probe must NEVER wipe a working token
                return obj
            }

            val directToken = extractSetCookieToken(probeResp.headerValues("Set-Cookie"))
            if (directToken != null) {
                saveToken(directToken)
                return executeAuthenticatedApi(
                    baseUrl = result.effectiveOrigin,
                    path = path,
                    provider = provider,
                    token = directToken,
                    allowWafPrompt = true,
                    retryOnInvalidUser = false
                )
            }
            val sessionConfirmedDead = probeResp.body.contains("data-addhash") ||
                probeResp.body.contains("verify2.php") ||
                probeResp.statusCode == 401
            if (!sessionConfirmedDead && (probeResp.statusCode in 200..299 || isCloudflareChallenge(probeResp) || probeResp.statusCode >= 500)) {
                // Session is still healthy (or server/CF hiccup) -> keep existing token intact
                if (probeResp.statusCode in 200..299) {
                    lastSessionHeartbeatMs = System.currentTimeMillis()
                }
                return obj
            }

            val refreshed = ensureSessionToken(forceRefresh = true, allowWafPrompt = true)
            if (!refreshed.isNullOrBlank()) {
                return executeAuthenticatedApi(
                    baseUrl = result.effectiveOrigin,
                    path = path,
                    provider = provider,
                    token = refreshed,
                    allowWafPrompt = allowWafPrompt,
                    retryOnInvalidUser = false
                )
            }
        }
        if (obj != null && !hasInvalidUserMarker) {
            lastSessionHeartbeatMs = System.currentTimeMillis()
        }
        return obj
    }

    private suspend fun executeAuthenticatedPlaylist(
        baseUrl: String,
        path: String,
        provider: OttProvider,
        token: String,
        allowWafPrompt: Boolean
    ): JsonObject? {
        val cookieHeader = buildSessionCookieHeader(provider, token, baseUrl)
        val result = executeWithCfAndRedirectHandling(
            origin = baseUrl,
            path = path,
            cookieStr = cookieHeader,
            extraHeaders = mapOf(
                "X-Requested-With" to "XMLHttpRequest",
                "Accept" to "application/json, text/plain, */*"
            ),
            allowWafPrompt = allowWafPrompt,
            timeoutMs = 8_000L
        )
        val elem = parseJsonElement(result.response.body) ?: return null
        return when {
            elem.isJsonObject -> elem.asJsonObject
            elem.isJsonArray && elem.asJsonArray.size() > 0 && elem.asJsonArray[0].isJsonObject ->
                elem.asJsonArray[0].asJsonObject
            else -> null
        }
    }

    private suspend fun containsAbuseVideo(
        firstItem: StreamItem,
        provider: OttProvider,
        baseOrigin: String
    ): Boolean {
        return try {
            val resp = activeTransport().execute(
                HttpRequestSpec(
                    url = firstItem.url,
                    method = "GET",
                    headers = firstItem.headers,
                    timeoutMs = 3_000L
                )
            )
            isUnplayableManifestBody(resp.body)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            false
        }
    }

    internal fun isUnplayableManifestBody(body: String): Boolean {
        if (body.contains("220884") || body.contains("Only Valid Users Allowed", ignoreCase = true)) {
            return true
        }
        val hasAudioGroup = body.contains("#EXTM3U") && body.contains("#EXT-X-MEDIA:TYPE=AUDIO", ignoreCase = true)
        val hasVideoOrMediaSegments = body.contains("#EXT-X-STREAM-INF", ignoreCase = true) ||
            body.contains("#EXTINF:", ignoreCase = true)
        return hasAudioGroup && !hasVideoOrMediaSegments
    }

    private fun mapPlaylistToStreams(
        entry: JsonObject,
        provider: OttProvider,
        baseUrl: String,
        token: String,
        fallbackTitle: String
    ): List<StreamItem> {
        val subtitles = mutableListOf<SubtitleItem>()
        entry.get("tracks")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { tElem ->
            if (!tElem.isJsonObject) return@forEach
            val tObj = tElem.asJsonObject
            val uri = resolveAbsoluteUrl(baseUrl, tObj.get("file")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty())
            if (uri.isBlank()) return@forEach
            val label = tObj.get("label")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty().ifBlank { "Subtitle" }
            val mimeType = if (uri.contains(".vtt", ignoreCase = true)) "text/vtt" else "application/x-subrip"
            subtitles.add(
                SubtitleItem(
                    url = uri,
                    language = label,
                    label = label,
                    mimeType = mimeType,
                    source = SubtitleSource.SERVER
                )
            )
        }

        val mergedCookieHeader = mergeCookies(getCfCookieHeader(baseUrl), buildSessionCookieHeader(provider, token, baseUrl))
        val streamHeaders = linkedMapOf(
            "User-Agent" to effectiveAppUserAgent(),
            "Referer" to "$baseUrl/home",
            "Origin" to baseUrl,
            "Cookie" to mergedCookieHeader
        )

        val sources = entry.get("sources")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val streams = mutableListOf<StreamItem>()
        for (sElem in sources) {
            if (!sElem.isJsonObject) continue
            val sObj = sElem.asJsonObject
            val rawFile = sObj.get("file")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            if (rawFile.isBlank() || rawFile.contains("220884")) continue
            val resolvedUrl = resolveAbsoluteUrl(baseUrl, rawFile)
            val label = sObj.get("label")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty().ifBlank { "HLS" }
            val lowerLabel = label.lowercase()
            val qualityBadge = when {
                lowerLabel.contains("2160") || lowerLabel.contains("4k") -> "4K"
                lowerLabel.contains("full hd") || lowerLabel.contains("1080") || resolvedUrl.contains("1080p") -> "1080p"
                lowerLabel.contains("mid hd") || lowerLabel.contains("720") || resolvedUrl.contains("720p") -> "720p"
                lowerLabel.contains("low hd") || lowerLabel.contains("480") || resolvedUrl.contains("480p") -> "480p"
                lowerLabel.contains("360") || resolvedUrl.contains("360p") -> "360p"
                else -> "Auto"
            }

            val serverName = "${provider.serverBrand} $label"
            val audioLanguages = AudioLanguageDetector.detectLanguages(fallbackTitle, serverName, qualityBadge)
            val isMulti = AudioLanguageDetector.isMultiAudio(fallbackTitle, serverName, qualityBadge)
            val audioLabel = if (isMulti) {
                "Multi-Audio"
            } else {
                when (audioLanguages.firstOrNull()) {
                    "hi" -> "Hindi"
                    "ta" -> "Tamil"
                    "te" -> "Telugu"
                    "ml" -> "Malayalam"
                    "kn" -> "Kannada"
                    "pa" -> "Punjabi"
                    "ja" -> "Japanese"
                    "ko" -> "Korean"
                    "es" -> "Spanish"
                    else -> ""
                }
            }

            streams.add(
                StreamItem(
                    url = resolvedUrl,
                    headers = streamHeaders,
                    cookie = mergedCookieHeader,
                    mediaType = StreamMediaType.HLS,
                    mimeType = "application/vnd.apple.mpegurl",
                    title = fallbackTitle,
                    subtitles = subtitles,
                    providerId = provider.providerId,
                    providerName = provider.displayName,
                    serverName = serverName,
                    qualityBadge = qualityBadge,
                    audioInfo = audioLabel,
                    audioLanguages = audioLanguages,
                    isMultiAudio = isMulti,
                    isDirectFile = false
                )
            )
        }
        return streams.sortedByDescending { qualityOrder(it.qualityBadge) }
    }

    private suspend fun fetchNewTvFallback(
        provider: OttProvider,
        id: String,
        baseOrigin: String,
        fallbackTitle: String
    ): List<StreamItem> {
        if (transportOverrideForTest == null) {
            val otpAge = System.currentTimeMillis() - lastNewTvOtpAtMs
            if (lastNewTvOtpAtMs > 0L && otpAge in 0L until NEWTV_OTP_COOLDOWN_MS) {
                return emptyList()
            }
        }
        return try {
            val apiBase = resolveNewTvApiBase()
            val playerUrl = "$apiBase/newtv/player.php?id=${urlEncode(id)}"
            val resp = activeTransport().execute(
                HttpRequestSpec(
                    url = playerUrl,
                    headers = mapOf(
                        "Ott" to provider.ottHeader,
                        "X-Requested-With" to "NetmirrorNewTV v1.0",
                        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:136.0) Gecko/20100101 Firefox/136.0 /OS.GatuNewTV v1.0",
                        "Accept" to "application/json, text/plain, */*"
                    ),
                    timeoutMs = 5_000L
                )
            )
            val data = parseJsonObject(resp.body) ?: return emptyList()
            val status = data.get("status")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val videoLink = data.get("video_link")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (!status.equals("ok", ignoreCase = true) || videoLink.isBlank() || videoLink.contains("220884")) {
                if (transportOverrideForTest == null && (status.equals("otp", ignoreCase = true) || videoLink.contains("220884"))) {
                    lastNewTvOtpAtMs = System.currentTimeMillis()
                }
                return emptyList()
            }
            val referer = data.get("referer")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
                ?: "$baseOrigin/"
            val m3u8Resp = activeTransport().execute(
                HttpRequestSpec(
                    url = videoLink,
                    headers = mapOf("Referer" to referer, "User-Agent" to effectiveAppUserAgent()),
                    timeoutMs = 4_000L
                )
            )
            if (m3u8Resp.body.contains("220884")) {
                if (transportOverrideForTest == null) {
                    lastNewTvOtpAtMs = System.currentTimeMillis()
                }
                return emptyList()
            }
            val variants = m3u8Resp.body.lines()
                .map { it.trim() }
                .filter { it.startsWith("http", ignoreCase = true) && !it.contains("220884") }
            val playbackHeaders = mapOf("Referer" to "$baseOrigin/", "Origin" to baseOrigin)
            if (variants.isEmpty()) {
                return if (m3u8Resp.body.contains("#EXTM3U")) {
                    listOf(
                        StreamItem(
                            url = videoLink,
                            headers = playbackHeaders,
                            mediaType = StreamMediaType.HLS,
                            mimeType = "application/vnd.apple.mpegurl",
                            title = fallbackTitle,
                            providerId = provider.providerId,
                            providerName = provider.displayName,
                            serverName = "${provider.serverBrand} HLS",
                            qualityBadge = "Auto"
                        )
                    )
                } else {
                    emptyList()
                }
            }
            variants.map { variantUrl ->
                val qBadge = when {
                    variantUrl.contains("1080p") -> "1080p"
                    variantUrl.contains("720p") -> "720p"
                    variantUrl.contains("480p") -> "480p"
                    variantUrl.contains("360p") -> "360p"
                    else -> "Auto"
                }
                StreamItem(
                    url = variantUrl,
                    headers = playbackHeaders,
                    mediaType = StreamMediaType.HLS,
                    mimeType = "application/vnd.apple.mpegurl",
                    title = fallbackTitle,
                    providerId = provider.providerId,
                    providerName = provider.displayName,
                    serverName = "${provider.serverBrand} HLS ($qBadge)",
                    qualityBadge = qBadge
                )
            }.sortedByDescending { qualityOrder(it.qualityBadge) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun resolveNewTvApiBase(): String {
        val remote = remoteServerConfig
        if (remote.forceNewTvBaseOverride && !remote.newTvBaseOverride.isNullOrBlank()) {
            return remote.newTvBaseOverride.trimEnd('/')
        }
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val saved = cachedNewTvBase
            if (!saved.isNullOrBlank() && now - cachedNewTvTs < NEWTV_TTL_MS) return saved
        }
        val transport = activeTransport()
        for (domain in effectiveDiscoveryDomains()) {
            try {
                val resp = transport.execute(
                    HttpRequestSpec(
                        url = "$domain/checknewtv.php",
                        headers = mapOf(
                            "X-Requested-With" to "NetmirrorNewTV v1.0",
                            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:136.0) Gecko/20100101 Firefox/136.0 /OS.GatuNewTV v1.0",
                            "Accept" to "application/json, text/plain, */*"
                        ),
                        timeoutMs = 4_000L
                    )
                )
                val tokenHash = parseJsonObject(resp.body)?.get("token_hash")
                    ?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (tokenHash.isNotBlank()) {
                    val decoded = extractOrigin(decodeBase64Utf8(tokenHash))
                    if (!decoded.isNullOrBlank()) {
                        synchronized(lock) {
                            cachedNewTvBase = decoded
                            cachedNewTvTs = now
                            appPrefs?.edit()?.putString(KEY_NEWTV_BASE, decoded)?.putLong(KEY_NEWTV_TS, now)?.apply()
                        }
                        return decoded
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            }
        }
        return remote.newTvBaseOverride ?: DEFAULT_NEWTV_BASE
    }

    private data class RequestWithOrigin(
        val response: HttpResponseSpec,
        val effectiveOrigin: String
    )

    private suspend fun executeWithCfAndRedirectHandling(
        origin: String,
        path: String,
        cookieStr: String = "",
        extraHeaders: Map<String, String> = emptyMap(),
        allowWafPrompt: Boolean,
        timeoutMs: Long
    ): RequestWithOrigin {
        val transport = activeTransport()
        var activeOrigin = extractOrigin(origin) ?: origin.trimEnd('/')
        var cfCookie = getCfCookieHeader(activeOrigin)
        var targetUrl = buildTargetUrl(activeOrigin, path)

        fun headersFor(curOrigin: String, cf: String?): Map<String, String> {
            val map = linkedMapOf(
                "User-Agent" to effectiveAppUserAgent(),
                "Referer" to "$curOrigin/home",
                "Origin" to curOrigin,
                "Accept" to "application/json, text/plain, */*"
            )
            map.putAll(extraHeaders)
            val merged = mergeCookies(cf, getSiteCookieHeader(curOrigin), cookieStr)
            if (merged.isNotBlank()) map["Cookie"] = merged
            return map
        }

        var response = transport.execute(
            HttpRequestSpec(url = targetUrl, headers = headersFor(activeOrigin, cfCookie), timeoutMs = timeoutMs)
        )
        captureResponseCookies(activeOrigin, response.headerValues("Set-Cookie"))

        val respOrigin = extractOrigin(response.url)
        if (!respOrigin.isNullOrBlank() && respOrigin != activeOrigin) {
            val redirectedPath = runCatching { URI(response.url).path.orEmpty() }.getOrDefault("")
            if (Regex("""^/(?:mobile/|home\b|play\.php|playlist\.php)""", RegexOption.IGNORE_CASE).containsMatchIn(redirectedPath)) {
                saveBaseUrl(respOrigin)
                activeOrigin = respOrigin
                cfCookie = getCfCookieHeader(activeOrigin)
                targetUrl = buildTargetUrl(activeOrigin, path)
                response = transport.execute(
                    HttpRequestSpec(url = targetUrl, headers = headersFor(activeOrigin, cfCookie), timeoutMs = timeoutMs)
                )
                captureResponseCookies(activeOrigin, response.headerValues("Set-Cookie"))
            }
        }

        if (isCloudflareChallenge(response) && allowWafPrompt) {
            if (transportOverrideForTest == null && cookieStr.isNotBlank()) {
                runCatching { CookieSyncManager.storeWafCookies(activeOrigin, cookieStr) }
            }
            val wafHeaders = headersFor(activeOrigin, null)
            val wafRes = WafResolver.resolve(
                url = "$activeOrigin/mobile/home?app=1",
                headers = wafHeaders,
                waitForCookie = "cf_clearance"
            )
            if (wafRes.cookies.contains("cf_clearance", ignoreCase = true)) {
                saveCfCookies(activeOrigin, wafRes.cookies)
                response = transport.execute(
                    HttpRequestSpec(url = targetUrl, headers = headersFor(activeOrigin, wafRes.cookies), timeoutMs = timeoutMs)
                )
                captureResponseCookies(activeOrigin, response.headerValues("Set-Cookie"))
            }
        }

        return RequestWithOrigin(response, activeOrigin)
    }

    internal fun buildSessionCookieHeader(
        provider: OttProvider,
        token: String,
        origin: String? = null
    ): String {
        val siteCookies = origin?.let { getSiteCookieHeader(it) }
        val base = listOfNotNull(
            token.takeIf { it.isNotBlank() }?.let { "t_hash_t=$it" },
            "hd=on",
            effectiveExtNameCookie(),
            "ott=${provider.ottCookie}"
        ).joinToString("; ")
        return mergeCookies(siteCookies, base)
    }

    private fun getSiteCookieHeader(origin: String): String? {
        val cleanOrigin = extractOrigin(origin) ?: return null
        val fromMemOrPrefs = synchronized(lock) {
            siteSessionCookiesByOrigin[cleanOrigin] ?: appPrefs
                ?.getString("$KEY_SITE_COOKIES_PREFIX$cleanOrigin", null)
                ?.takeIf { it.isNotBlank() }
                ?.also { siteSessionCookiesByOrigin[cleanOrigin] = it }
        }
        if (transportOverrideForTest != null) return fromMemOrPrefs
        val fromCm = runCatching {
            CookieSyncManager.getCookie(cleanOrigin)
                ?.split(";")
                ?.map { it.trim() }
                ?.filter { seg ->
                    val name = seg.substringBefore("=").trim().lowercase()
                    name.isNotBlank() && name !in setOf("ott", "hd", "addhash", "ext_name", "t_hash_t")
                }
                ?.joinToString("; ")
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
        return mergeCookies(fromCm, fromMemOrPrefs).takeIf { it.isNotBlank() }
    }

    private fun captureResponseCookies(origin: String, setCookies: List<String>) {
        if (setCookies.isEmpty()) return
        val cleanOrigin = extractOrigin(origin) ?: return
        extractSetCookieToken(setCookies)?.let { freshToken ->
            val current = synchronized(lock) { cachedToken }
            if (freshToken != current) {
                saveToken(freshToken)
            }
        }
        val filtered = setCookies.mapNotNull { raw ->
            val first = raw.substringBefore(";").trim()
            val eq = first.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val name = first.substring(0, eq).trim().lowercase()
            val value = first.substring(eq + 1).trim()
            if (name.isBlank() || value.isBlank() || value.equals("deleted", ignoreCase = true)) return@mapNotNull null
            if (name in setOf("ott", "hd", "addhash", "ext_name", "t_hash_t")) return@mapNotNull null
            first
        }
        if (filtered.isEmpty()) return
        val mergedCookies = synchronized(lock) {
            val merged = mergeCookies(siteSessionCookiesByOrigin[cleanOrigin], filtered.joinToString("; "))
            if (merged.isNotBlank()) {
                siteSessionCookiesByOrigin[cleanOrigin] = merged
                appPrefs?.edit()?.putString("$KEY_SITE_COOKIES_PREFIX$cleanOrigin", merged)?.apply()
            }
            merged
        }
        if (transportOverrideForTest == null && mergedCookies.isNotBlank()) {
            runCatching { CookieSyncManager.storeWafCookies(cleanOrigin, mergedCookies) }
        }
    }

    private fun effectivePostBaseUrl(provider: OttProvider, defaultBase: String): String =
        if (provider == OttProvider.PRIME) pvExtraOrigin ?: defaultBase else defaultBase

    private fun effectivePlaylistBaseUrl(provider: OttProvider, defaultBase: String): String =
        if (provider == OttProvider.PRIME) pvPlaylistOrigin ?: defaultBase else defaultBase

    private fun extractJsOriginVar(html: String, varName: String): String? {
        val m = Regex("""\b(?:var|let|const|window\.)\s*$varName\s*=\s*["'](https?://[^"']+)["']""")
            .find(html)?.groupValues?.getOrNull(1)
        return extractOrigin(m)
    }

    private fun sharesParentDomain(originA: String, originB: String): Boolean {
        val hostA = runCatching { URI(originA).host?.lowercase() }.getOrNull() ?: return false
        val hostB = runCatching { URI(originB).host?.lowercase() }.getOrNull() ?: return false
        if (hostA == hostB) return true
        val rootB = hostB.removePrefix("www.").removePrefix("userver.")
        return hostA.endsWith(".$rootB") || hostA == rootB
    }

    internal fun extractVerifyConfig(html: String, baseUrl: String, addhash: String, rand: Double = Random.nextDouble()): VerifyConfig {
        val cleanBase = baseUrl.trimEnd('/')
        val hostDomain = cleanBase.replace(Regex("""^https?://"""), "").replace(Regex("""/.*$"""), "")
        val activeHtml = html
            .replace(Regex("""/\*[\s\S]*?\*/"""), "")
            .replace(Regex("""^[ \t]*//.*$""", RegexOption.MULTILINE), "")

        val vsite = Regex("""\b(?:var|let|const)\s+Vsite2?\s*=\s*["']([^"']+)["']""")
            .find(activeHtml)?.groupValues?.getOrNull(1) ?: "userver"
        val qury = Regex("""\b(?:var|let|const)\s+Qury\s*=\s*["']([^"']+)["']""")
            .find(activeHtml)?.groupValues?.getOrNull(1) ?: "ffr455"
        val msiteDyn = Regex("""\b(?:var|let|const)\s+Msite\s*=\s*["'](https?://)["']\s*\+\s*Vsite2?\s*\+\s*["']([^"']+)["']""")
            .find(activeHtml)
        val msiteLit = Regex("""\b(?:var|let|const)\s+Msite\s*=\s*["'](https?://[^"']+)["']""")
            .find(activeHtml)
        val msite = when {
            msiteDyn != null -> "${msiteDyn.groupValues[1]}$vsite${msiteDyn.groupValues[2]}"
            msiteLit != null -> msiteLit.groupValues[1]
            else -> "https://$vsite.$hostDomain/"
        }

        val caseA = Regex("""window\.open\(\s*Msite\s*\+\s*["']([^"']*?)["']\s*\+\s*Qury\s*\+\s*["']([^"']*?)["']\s*\+\s*\w+(?:\s*\+\s*["']([^"']*?)["'])?""")
            .find(activeHtml)
        val userverUrl = if (caseA != null) {
            val sep1 = caseA.groupValues[1]
            val sep2 = caseA.groupValues[2]
            val suffix = caseA.groupValues[3]
            val tail = if (suffix.endsWith("=")) rand.toString() else ""
            "$msite$sep1$qury$sep2$addhash$suffix$tail"
        } else {
            "${msite.trimEnd('/')}/?$qury=${urlEncode(addhash)}&a=y&t=$rand"
        }

        val ajaxMatch = Regex("""\$\.ajax\(\s*\{[\s\S]*?url\s*:\s*["']([^"']*verify[^"']*)["'][\s\S]*?data\s*:\s*\{\s*([a-zA-Z0-9_]+)\s*:""")
            .find(activeHtml)
        val verifyUrl = if (ajaxMatch != null) {
            val p = ajaxMatch.groupValues[1]
            when {
                p.startsWith("http", ignoreCase = true) -> p
                p.startsWith("/") -> "$cleanBase$p"
                else -> "$cleanBase/$p"
            }
        } else {
            "$cleanBase/mobile/verify2.php"
        }
        val verifyField = ajaxMatch?.groupValues?.getOrNull(2)?.ifBlank { "verify" } ?: "verify"
        return VerifyConfig(userverUrl = userverUrl, verifyUrl = verifyUrl, verifyField = verifyField)
    }

    internal fun usableSessionToken(rawValue: String?): String? {
        if (rawValue.isNullOrBlank()) return null
        var token = urlDecodeSafe(rawValue.trim())
        if (token.isBlank() || token.contains("::99") || token.contains(POISONED_DUMMY_HASH, ignoreCase = true)) return null
        val timestamp = token.split("::").getOrNull(2)
        if (timestamp != null && Regex("""^\d{10}$""").matches(timestamp)) {
            val ageSec = (System.currentTimeMillis() / 1000L) - timestamp.toLong()
            if (ageSec >= 43_200L) return null
        }
        return token
    }

    private fun buildVerifyUrlWithFreshRand(existingUrl: String): String {
        val rand = Random.nextDouble().toString()
        return if (existingUrl.contains("t=")) {
            existingUrl.replace(Regex("""t=[^&]*"""), "t=$rand")
        } else {
            "$existingUrl&t=$rand"
        }
    }

    private fun extractSetCookieToken(setCookies: List<String>): String? {
        for (raw in setCookies) {
            val m = Regex("""(?:^|;\s*)t_hash_t=([^;]+)""").find(raw) ?: continue
            val usable = usableSessionToken(m.groupValues[1])
            if (usable != null) return usable
        }
        return null
    }

    private fun extractSetCookiePairs(setCookies: List<String>): String {
        val list = mutableListOf<String>()
        for (raw in setCookies) {
            val first = raw.substringBefore(";").trim()
            if (first.contains("=")) list.add(first)
        }
        return list.joinToString("; ")
    }

    private fun getCfCookieHeader(origin: String): String? {
        val cleanOrigin = extractOrigin(origin) ?: return null
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val mem = cfCookiesByOrigin[cleanOrigin]
            if (mem != null && now - mem.second < CF_TTL_MS && mem.first.contains("cf_clearance=", ignoreCase = true)) {
                return mem.first
            }
            val prefs = appPrefs
            if (prefs != null) {
                val c = prefs.getString("$KEY_CF_COOKIES_PREFIX$cleanOrigin", null)
                val ts = prefs.getLong("$KEY_CF_TS_PREFIX$cleanOrigin", 0L)
                if (!c.isNullOrBlank() && now - ts < CF_TTL_MS && c.contains("cf_clearance=", ignoreCase = true)) {
                    cfCookiesByOrigin[cleanOrigin] = c to ts
                    return c
                }
            }
        }
        return runCatching {
            CookieSyncManager.getCookie(cleanOrigin)
                ?.takeIf { it.contains("cf_clearance=", ignoreCase = true) }
        }.getOrNull()
    }

    private fun invalidateCfCookies(origin: String) {
        val cleanOrigin = extractOrigin(origin) ?: return
        synchronized(lock) {
            cfCookiesByOrigin.remove(cleanOrigin)
            appPrefs?.edit()
                ?.remove("$KEY_CF_COOKIES_PREFIX$cleanOrigin")
                ?.remove("$KEY_CF_TS_PREFIX$cleanOrigin")
                ?.apply()
        }
        if (transportOverrideForTest == null) {
            runCatching { CookieSyncManager.removeHostCookie(cleanOrigin, "cf_clearance") }
        }
    }

    private fun saveCfCookies(origin: String, rawCookies: String) {
        val cleanOrigin = extractOrigin(origin) ?: return
        val now = System.currentTimeMillis()
        val kept = rawCookies.split(";")
            .map { it.trim() }
            .filter { segment ->
                val name = segment.substringBefore("=").trim().lowercase()
                name.isNotBlank() && name !in setOf("ott", "hd", "addhash", "ext_name", "t_hash_t")
            }
            .joinToString("; ")
        if (kept.isBlank()) return
        synchronized(lock) {
            cfCookiesByOrigin[cleanOrigin] = kept to now
            appPrefs?.edit()
                ?.putString("$KEY_CF_COOKIES_PREFIX$cleanOrigin", kept)
                ?.putLong("$KEY_CF_TS_PREFIX$cleanOrigin", now)
                ?.apply()
        }
    }

    private fun isCloudflareChallenge(resp: HttpResponseSpec): Boolean {
        if (resp.firstHeader("cf-mitigated").equals("challenge", ignoreCase = true)) return true
        val lowerBody = resp.body.lowercase()
        if (lowerBody.contains("just a moment") ||
            lowerBody.contains("challenge-form") ||
            lowerBody.contains("cf-challenge-running") ||
            lowerBody.contains("/cdn-cgi/challenge-platform")
        ) {
            return true
        }
        return resp.statusCode == 403 && resp.firstHeader("server").contains("cloudflare", ignoreCase = true)
    }

    private fun cacheTmdbArtwork(cacheKey: String, match: TmdbArtworkMatch) {
        synchronized(lock) {
            postHdPosterCache[cacheKey] = match.posterUrl
            postTmdbIdCache[cacheKey] = match.tmdbId
            if (!match.backdropUrl.isNullOrBlank()) {
                postHdBackdropCache[cacheKey] = match.backdropUrl
            }
        }
    }

    private fun posterUrl(id: String, provider: OttProvider): String = when (provider) {
        OttProvider.PRIME -> if (id.length > 10) "https://imgcdn.kim/pv/v/350/$id.jpg" else "https://imgcdn.kim/pv/341/$id.jpg"
        OttProvider.DISNEY -> "https://imgcdn.kim/hs/v/166/$id.jpg"
        OttProvider.NETFLIX -> "https://imgcdn.kim/nf/v/341/$id.jpg"
    }

    internal fun defaultHeroBackdropUrl(id: String, provider: OttProvider): String? = when (provider) {
        OttProvider.NETFLIX -> if (id.isNotBlank()) "https://imgcdn.kim/poster/h/$id.jpg" else null
        OttProvider.PRIME, OttProvider.DISNEY -> null
    }

    internal fun upgradeMirrorImageUrl(rawUrl: String, id: String, provider: OttProvider): String {
        val clean = rawUrl.trim().replace("http://imgcdn.kim/", "https://imgcdn.kim/")
        if (clean.isBlank()) return posterUrl(id, provider)
        if (!clean.contains("imgcdn.kim", ignoreCase = true)) return clean
        return when (provider) {
            OttProvider.NETFLIX -> {
                val upgradedSmallNf = clean
                    .replace(Regex("""/nf/v/(?:100|150|166|180|200|240|250|284|300)/""", RegexOption.IGNORE_CASE), "/nf/v/341/")
                    .replace(Regex("""/poster/v/(?:100|150|166|200|240)/""", RegexOption.IGNORE_CASE), "/poster/v/")
                    .replace(Regex("""/poster/(?:100|150|200|300|341)/""", RegexOption.IGNORE_CASE), "/poster/h/")
                upgradedSmallNf
            }
            OttProvider.PRIME, OttProvider.DISNEY -> clean
        }
    }

    internal fun isLowResMirrorUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return true
        val lower = url.lowercase()
        if (!lower.contains("imgcdn.kim")) return false
        return lower.contains("/150/") ||
            lower.contains("/166/") ||
            lower.contains("/200/") ||
            lower.contains("/341/") ||
            lower.contains("/350/") ||
            lower.contains("/poster/v/")
    }

    private suspend fun lookupTmdbArtwork(
        title: String,
        year: String?,
        isTvHint: Boolean?
    ): TmdbArtworkMatch? {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return null

        val override = tmdbArtworkLookupOverrideForTest
        if (override != null) {
            return runCatching { override(cleanTitle, year, isTvHint) }.getOrNull()
        }
        // Keep mocked HTTP transport tests offline and deterministic
        if (transportOverrideForTest != null) return null
        if (BuildConfig.TMDB_API_KEY.isBlank()) return null

        val normTokens = TitleMatcher.cleanTitleTokens(cleanTitle).joinToString("_").ifBlank {
            cleanTitle.lowercase()
        }
        val cacheKey = "$normTokens|${year.orEmpty()}|${isTvHint?.toString() ?: "any"}"
        synchronized(lock) {
            tmdbArtworkCache[cacheKey]?.let { return it }
            if (tmdbMissKeys.contains(cacheKey)) return null
        }

        val resolved = runCatching {
            val api = TmdbApiService.instance
            val movieCandidates = if (isTvHint == true) {
                emptyList()
            } else {
                runCatching { api.searchMovies(query = cleanTitle).results }.getOrDefault(emptyList())
            }
            val tvCandidates = if (isTvHint == false) {
                emptyList()
            } else {
                runCatching { api.searchTv(query = cleanTitle).results }.getOrDefault(emptyList())
            }

            data class ScoredCandidate(
                val id: Int,
                val posterPath: String,
                val backdropPath: String?,
                val score: Double
            )

            val scored = mutableListOf<ScoredCandidate>()
            for (m in movieCandidates) {
                val pPath = m.posterPath?.takeIf { it.isNotBlank() } ?: continue
                val mYear = m.releaseDate?.take(4)
                if (!TitleMatcher.isTitleMatch(cleanTitle, m.title, isTv = false)) continue
                if (!TitleMatcher.isYearConsistent(year.orEmpty(), mYear.orEmpty(), isTv = false)) continue
                var s = m.voteCount.coerceAtMost(5000).toDouble() / 50.0 + m.voteAverage
                if (!year.isNullOrBlank() && mYear == year) s += 50.0
                if (isTvHint == false) s += 20.0
                scored.add(ScoredCandidate(m.id, pPath, m.backdropPath, s))
            }
            for (tv in tvCandidates) {
                val pPath = tv.posterPath?.takeIf { it.isNotBlank() } ?: continue
                val tvYear = tv.firstAirDate?.take(4)
                if (!TitleMatcher.isTitleMatch(cleanTitle, tv.name, isTv = true)) continue
                if (!TitleMatcher.isYearConsistent(year.orEmpty(), tvYear.orEmpty(), isTv = true)) continue
                var s = tv.voteCount.coerceAtMost(5000).toDouble() / 50.0 + tv.voteAverage
                if (!year.isNullOrBlank() && tvYear == year) s += 50.0
                if (isTvHint == true) s += 20.0
                scored.add(ScoredCandidate(tv.id, pPath, tv.backdropPath, s))
            }

            // Fallback retry if movie-only/tv-only returned empty when isTvHint was optimistic
            if (scored.isEmpty() && isTvHint != null) {
                if (isTvHint) {
                    val movies = runCatching { api.searchMovies(query = cleanTitle).results }.getOrDefault(emptyList())
                    for (m in movies) {
                        val pPath = m.posterPath?.takeIf { it.isNotBlank() } ?: continue
                        val mYear = m.releaseDate?.take(4)
                        if (TitleMatcher.isTitleMatch(cleanTitle, m.title, isTv = false) &&
                            TitleMatcher.isYearConsistent(year.orEmpty(), mYear.orEmpty(), isTv = false)
                        ) {
                            scored.add(ScoredCandidate(m.id, pPath, m.backdropPath, m.voteCount.toDouble()))
                        }
                    }
                } else {
                    val tvs = runCatching { api.searchTv(query = cleanTitle).results }.getOrDefault(emptyList())
                    for (tv in tvs) {
                        val pPath = tv.posterPath?.takeIf { it.isNotBlank() } ?: continue
                        val tvYear = tv.firstAirDate?.take(4)
                        if (TitleMatcher.isTitleMatch(cleanTitle, tv.name, isTv = true) &&
                            TitleMatcher.isYearConsistent(year.orEmpty(), tvYear.orEmpty(), isTv = true)
                        ) {
                            scored.add(ScoredCandidate(tv.id, pPath, tv.backdropPath, tv.voteCount.toDouble()))
                        }
                    }
                }
            }

            val best = scored.maxByOrNull { it.score }
            if (best != null) {
                TmdbArtworkMatch(
                    tmdbId = best.id,
                    posterUrl = "https://image.tmdb.org/t/p/w780${best.posterPath}",
                    backdropUrl = best.backdropPath?.takeIf { it.isNotBlank() }
                        ?.let { "https://image.tmdb.org/t/p/w1280$it" }
                )
            } else {
                null
            }
        }.getOrNull()

        synchronized(lock) {
            if (resolved != null) {
                tmdbArtworkCache[cacheKey] = resolved
            } else {
                tmdbMissKeys.add(cacheKey)
            }
        }
        return resolved
    }

    private suspend fun lookupTmdbLogoUrl(
        tmdbId: Int,
        isSeries: Boolean
    ): String? {
        val override = tmdbLogoLookupOverrideForTest
        if (override != null) {
            return runCatching { override(tmdbId, isSeries) }.getOrNull()?.takeIf { it.isNotBlank() }
        }
        if (transportOverrideForTest != null) return null
        if (BuildConfig.TMDB_API_KEY.isBlank()) return null

        val key = "${if (isSeries) "tv" else "m"}:$tmdbId"
        synchronized(lock) {
            tmdbLogoLookupCache[key]?.let { return it }
            if (tmdbLogoMissKeys.contains(key)) return null
        }

        val resolved = runCatching {
            val api = TmdbApiService.instance
            if (isSeries) {
                api.getTvDetails(tvId = tmdbId, appendToResponse = "images").fullLogoUrl
            } else {
                api.getMovieDetails(movieId = tmdbId, appendToResponse = "images").fullLogoUrl
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }

        synchronized(lock) {
            if (resolved != null) {
                tmdbLogoLookupCache[key] = resolved
            } else {
                tmdbLogoMissKeys.add(key)
            }
        }
        return resolved
    }

    private fun mergeCookies(vararg parts: String?): String {
        val map = LinkedHashMap<String, String>()
        for (part in parts) {
            if (part.isNullOrBlank()) continue
            for (seg in part.split(";")) {
                val clean = seg.trim()
                val eq = clean.indexOf('=')
                if (eq <= 0) continue
                val k = clean.substring(0, eq).trim()
                val v = clean.substring(eq + 1).trim()
                if (k.isNotBlank()) map[k] = v
            }
        }
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun resolveAbsoluteUrl(baseUrl: String, raw: String): String {
        val clean = raw.trim()
        return when {
            clean.isBlank() -> ""
            clean.startsWith("//") -> "https:$clean"
            clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true) -> clean
            else -> "${baseUrl.trimEnd('/')}${if (clean.startsWith("/")) clean else "/$clean"}"
        }
    }

    private fun buildTargetUrl(baseOrigin: String, pathOrUrl: String): String {
        return if (pathOrUrl.startsWith("http://", ignoreCase = true) || pathOrUrl.startsWith("https://", ignoreCase = true)) {
            pathOrUrl
        } else {
            "${baseOrigin.trimEnd('/')}${if (pathOrUrl.startsWith("/")) pathOrUrl else "/$pathOrUrl"}"
        }
    }

    private fun extractOrigin(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            return null
        }
        return runCatching {
            val u = URI(trimmed)
            if (u.host.isNullOrBlank()) return null
            val portPart = if (u.port != -1) ":${u.port}" else ""
            "${u.scheme.lowercase()}://${u.host}$portPart"
        }.getOrNull()
    }

    @Suppress("NewApi")
    private fun decodeBase64Utf8(value: String): String {
        val normalized = value.trim().replace('-', '+').replace('_', '/')
        if (normalized.isBlank()) return ""
        val padded = normalized.padEnd(((normalized.length + 3) / 4) * 4, '=')
        val androidDecoded = runCatching {
            Base64.decode(padded, Base64.DEFAULT)
        }.getOrNull()?.takeIf { it.isNotEmpty() }
        val bytes = androidDecoded
            ?: runCatching { java.util.Base64.getDecoder().decode(padded) }.getOrNull()
            ?: return ""
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun parseJsonElement(raw: String?): JsonElement? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.startsWith("<")) return null
        return runCatching { JsonParser.parseString(trimmed) }.getOrNull()
    }

    private fun parseJsonObject(raw: String?): JsonObject? =
        parseJsonElement(raw)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun qualityOrder(badge: String): Int = when {
        badge.contains("4k", ignoreCase = true) || badge.contains("2160") -> 4
        badge.contains("1080") -> 3
        badge.contains("720") -> 2
        badge.contains("480") -> 1
        badge.equals("Auto", ignoreCase = true) -> 3 // Auto master playlist contains HD + audio tracks
        else -> 0
    }

    private fun urlEncode(value: String): String =
        runCatching { URLEncoder.encode(value, "UTF-8") }.getOrDefault(value)

    private fun urlDecodeSafe(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
