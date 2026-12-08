package com.oam.zenithmovies.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.telephony.TelephonyManager
import android.util.Log
import com.google.gson.JsonParser
import com.oam.zenithmovies.core.network.NetworkClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Supported region presets selectable by the user in Settings.
 */
enum class ContentRegion(
    val code: String,
    val displayName: String,
    val description: String,
    val imageLanguages: String
) {
    AUTO(
        code = "AUTO",
        displayName = "Auto (Detect Location)",
        description = "Smart 70% regional + 30% global mix based on your country",
        imageLanguages = "en,null"
    ),
    IN(
        code = "IN",
        displayName = "India (IN)",
        description = "70% Indian cinema (Hindi, South Indian, regional) + 30% global",
        imageLanguages = "en,hi,ta,te,ml,kn,null"
    ),
    US(
        code = "US",
        displayName = "United States (US)",
        description = "70% US / Hollywood releases + 30% international hits",
        imageLanguages = "en,null"
    ),
    GB(
        code = "GB",
        displayName = "United Kingdom (GB)",
        description = "70% UK releases + 30% global hits",
        imageLanguages = "en,null"
    ),
    CA(
        code = "CA",
        displayName = "Canada (CA)",
        description = "70% Canadian & North American releases + 30% global hits",
        imageLanguages = "en,fr,null"
    ),
    AU(
        code = "AU",
        displayName = "Australia (AU)",
        description = "70% Australian releases + 30% global hits",
        imageLanguages = "en,null"
    ),
    AE(
        code = "AE",
        displayName = "United Arab Emirates (AE)",
        description = "70% UAE & regional hits + 30% global releases",
        imageLanguages = "en,ar,hi,null"
    ),
    KR(
        code = "KR",
        displayName = "South Korea (KR)",
        description = "70% Korean movies & K-Dramas + 30% global hits",
        imageLanguages = "en,ko,null"
    ),
    JP(
        code = "JP",
        displayName = "Japan (JP)",
        description = "70% Japanese cinema & anime + 30% global hits",
        imageLanguages = "en,ja,null"
    ),
    DE(
        code = "DE",
        displayName = "Germany (DE)",
        description = "70% German & European cinema + 30% global hits",
        imageLanguages = "en,de,null"
    ),
    FR(
        code = "FR",
        displayName = "France (FR)",
        description = "70% French & European cinema + 30% global hits",
        imageLanguages = "en,fr,null"
    ),
    GLOBAL(
        code = "GLOBAL",
        displayName = "Global (Worldwide)",
        description = "Unfiltered worldwide TMDB catalog without regional prioritization",
        imageLanguages = "en,null"
    );

    companion object {
        fun fromCode(code: String?): ContentRegion {
            val normalized = code?.trim()?.uppercase(Locale.ROOT)
            return entries.firstOrNull { it.code == normalized } ?: AUTO
        }
    }
}

/**
 * Manages smart location-based catalog personalization without GPS permissions.
 *
 * Detection priority when set to [ContentRegion.AUTO]:
 * 1. Fresh (< 24h) IP country cached from privacy-friendly Cloudflare trace / country.is
 * 2. Cellular network / SIM ISO country via TelephonyManager (bypasses Android en_US locale trap)
 * 3. Device TimeZone mapping (e.g. Asia/Kolkata -> IN)
 * 4. System Locale country fallback, defaulting to US
 *
 * Background IP verification refreshes asynchronously on app startup and emits updated
 * values via [effectiveRegionFlow] only if the resolved region actually changed.
 */
object ContentRegionManager {

    private const val TAG = "ContentRegionManager"
    private const val PREFS_NAME = "zenith_region_prefs"
    private const val KEY_SELECTED_REGION = "selected_region"
    private const val KEY_DETECTED_COUNTRY = "detected_country_iso"
    private const val KEY_DETECTED_AT_MS = "detected_at_ms"

    internal const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    const val DEFAULT_REGIONAL_RATIO = 0.70

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isRefreshingIp = AtomicBoolean(false)

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _selectedRegionFlow = MutableStateFlow(ContentRegion.AUTO)
    val selectedRegionFlow: StateFlow<ContentRegion> = _selectedRegionFlow.asStateFlow()

    private val _detectedCountryIsoFlow = MutableStateFlow("US")
    val detectedCountryIsoFlow: StateFlow<String> = _detectedCountryIsoFlow.asStateFlow()

    private val _effectiveRegionFlow = MutableStateFlow("US")
    /**
     * Emits the active effective catalog region: either a 2-letter uppercase ISO country code
     * (e.g. "IN", "US") or "GLOBAL".
     */
    val effectiveRegionFlow: StateFlow<String> = _effectiveRegionFlow.asStateFlow()

    private val regionHttpClient by lazy {
        NetworkClient.defaultOkHttpClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Initializes preferences, resolves an instant offline region, and triggers async IP refresh.
     */
    fun init(context: Context) {
        val appContext = context.applicationContext
        if (prefs == null) {
            synchronized(this) {
                if (prefs == null) {
                    val sp = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    prefs = sp

                    val savedSelection = ContentRegion.fromCode(
                        sp.getString(KEY_SELECTED_REGION, ContentRegion.AUTO.code)
                    )
                    val cachedIso = normalizeIsoCountry(sp.getString(KEY_DETECTED_COUNTRY, null))
                    val cachedAtMs = sp.getLong(KEY_DETECTED_AT_MS, 0L)

                    val (networkIso, simIso) = readTelephonyCountries(appContext)
                    val instantIso = resolveOfflineFallbackIso(
                        cachedIso = cachedIso,
                        cachedAtMs = cachedAtMs,
                        nowMs = System.currentTimeMillis(),
                        telephonyNetworkIso = networkIso,
                        telephonySimIso = simIso,
                        timeZoneId = TimeZone.getDefault().id,
                        localeCountry = Locale.getDefault().country
                    )

                    _selectedRegionFlow.value = savedSelection
                    _detectedCountryIsoFlow.value = instantIso
                    _effectiveRegionFlow.value = computeEffectiveRegion(savedSelection, instantIso)
                    Log.d(
                        TAG,
                        "Initialized region: selected=${savedSelection.code}, detected=$instantIso, effective=${_effectiveRegionFlow.value}"
                    )
                }
            }
        }
        refreshDetectedCountryAsync(appContext, force = false)
    }

    /**
     * Updates the user's explicit Content Region preference and immediately notifies observers.
     */
    fun setSelectedRegion(context: Context, region: ContentRegion) {
        init(context)
        prefs?.edit()?.putString(KEY_SELECTED_REGION, region.code)?.apply()
        _selectedRegionFlow.value = region
        val nextEffective = computeEffectiveRegion(region, _detectedCountryIsoFlow.value)
        _effectiveRegionFlow.value = nextEffective
        Log.d(TAG, "User selected region=${region.code}, effective=$nextEffective")
        if (region == ContentRegion.AUTO) {
            refreshDetectedCountryAsync(context, force = true)
        }
    }

    /**
     * Returns the 2-letter uppercase ISO country code for regional queries,
     * or null when the user selected [ContentRegion.GLOBAL].
     */
    fun getEffectiveCountryCode(): String? {
        val current = _effectiveRegionFlow.value
        return if (current == ContentRegion.GLOBAL.code) null else normalizeIsoCountry(current)
    }

    /**
     * Returns TMDB `include_image_language` appropriate for the active region.
     */
    fun getIncludeImageLanguage(): String {
        val effective = _effectiveRegionFlow.value
        if (effective == ContentRegion.GLOBAL.code) return ContentRegion.GLOBAL.imageLanguages
        val preset = ContentRegion.entries.firstOrNull { it.code == effective }
        if (preset != null) return preset.imageLanguages
        val extraLang = EXTRA_COUNTRY_IMAGE_LANG[effective]
        return if (!extraLang.isNullOrBlank()) "en,$extraLang,null" else "en,null"
    }

    /**
     * Returns an ISO YYYY-MM-DD date string shifted back by [monthsAgo] months (API 24 compatible).
     */
    fun recentDateCutoff(monthsAgo: Int, nowMs: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
            timeInMillis = nowMs
            add(Calendar.MONTH, -monthsAgo)
        }
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(cal.time)
    }

    /**
     * Launches a silent background IP lookup when the cached IP country is older than 24h (or forced).
     */
    fun refreshDetectedCountryAsync(context: Context, force: Boolean = false) {
        val sp = prefs ?: return
        val nowMs = System.currentTimeMillis()
        val cachedIso = normalizeIsoCountry(sp.getString(KEY_DETECTED_COUNTRY, null))
        val cachedAtMs = sp.getLong(KEY_DETECTED_AT_MS, 0L)
        val isCacheFresh = cachedIso != null && (nowMs - cachedAtMs) in 0L until CACHE_TTL_MS

        if (!force && isCacheFresh) return
        if (!isRefreshingIp.compareAndSet(false, true)) return

        scope.launch {
            try {
                val ipCountry = fetchCountryFromIpEndpoints()
                if (ipCountry != null) {
                    sp.edit()
                        .putString(KEY_DETECTED_COUNTRY, ipCountry)
                        .putLong(KEY_DETECTED_AT_MS, System.currentTimeMillis())
                        .apply()
                    _detectedCountryIsoFlow.value = ipCountry
                    val nextEffective = computeEffectiveRegion(_selectedRegionFlow.value, ipCountry)
                    if (_effectiveRegionFlow.value != nextEffective) {
                        _effectiveRegionFlow.value = nextEffective
                    }
                    Log.d(TAG, "IP country refreshed: $ipCountry (effective=$nextEffective)")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Background IP country refresh skipped: ${e.message}")
            } finally {
                isRefreshingIp.set(false)
            }
        }
    }

    private fun fetchCountryFromIpEndpoints(): String? {
        // Primary: Cloudflare edge trace (direct IP 1.1.1.1, fast, no ISP DNS dependency)
        runCatching {
            val req = Request.Builder().url("https://1.1.1.1/cdn-cgi/trace").build()
            regionHttpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val iso = parseCloudflareTraceCountry(resp.body?.string())
                    if (iso != null) return iso
                }
            }
        }
        // Fallback: api.country.is
        runCatching {
            val req = Request.Builder().url("https://api.country.is/").build()
            regionHttpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val iso = parseCountryIsJson(resp.body?.string())
                    if (iso != null) return iso
                }
            }
        }
        return null
    }

    private fun readTelephonyCountries(context: Context): Pair<String?, String?> {
        return try {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                ?: return null to null
            normalizeIsoCountry(tm.networkCountryIso) to normalizeIsoCountry(tm.simCountryIso)
        } catch (_: Exception) {
            null to null
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Pure Kotlin helpers (unit tested cleanly in JVM without Android dependencies)
    // ---------------------------------------------------------------------------------------------

    internal fun computeEffectiveRegion(selected: ContentRegion, detectedIso: String): String {
        return when (selected) {
            ContentRegion.AUTO -> normalizeIsoCountry(detectedIso) ?: "US"
            ContentRegion.GLOBAL -> ContentRegion.GLOBAL.code
            else -> selected.code
        }
    }

    internal fun normalizeIsoCountry(raw: String?): String? {
        val candidate = raw?.trim()?.uppercase(Locale.ROOT) ?: return null
        if (candidate.length != 2) return null
        if (!candidate.all { it in 'A'..'Z' }) return null
        // Cloudflare returns "XX" (unknown) or "T1" (Tor)
        if (candidate == "XX" || candidate == "T1") return null
        return candidate
    }

    internal fun parseCloudflareTraceCountry(body: String?): String? {
        if (body.isNullOrBlank()) return null
        for (line in body.lineSequence()) {
            if (line.startsWith("loc=")) {
                return normalizeIsoCountry(line.removePrefix("loc="))
            }
        }
        return null
    }

    internal fun parseCountryIsJson(body: String?): String? {
        if (body.isNullOrBlank()) return null
        return try {
            val obj = JsonParser.parseString(body).asJsonObject
            if (obj.has("country") && !obj.get("country").isJsonNull) {
                normalizeIsoCountry(obj.get("country").asString)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun resolveOfflineFallbackIso(
        cachedIso: String?,
        cachedAtMs: Long,
        nowMs: Long,
        telephonyNetworkIso: String?,
        telephonySimIso: String?,
        timeZoneId: String?,
        localeCountry: String?
    ): String {
        val validCached = normalizeIsoCountry(cachedIso)
        if (validCached != null && cachedAtMs > 0L && (nowMs - cachedAtMs) in 0L until CACHE_TTL_MS) {
            return validCached
        }
        normalizeIsoCountry(telephonyNetworkIso)?.let { return it }
        normalizeIsoCountry(telephonySimIso)?.let { return it }
        countryFromTimeZone(timeZoneId)?.let { return it }
        normalizeIsoCountry(localeCountry)?.let { return it }
        return validCached ?: "US"
    }

    internal fun countryFromTimeZone(timeZoneId: String?): String? {
        if (timeZoneId.isNullOrBlank()) return null
        return TIMEZONE_TO_COUNTRY[timeZoneId]
    }

    /**
     * Merges [regionalItems] and [globalItems] into a single deduplicated list preserving relative
     * order, targeting a [regionalRatio] (default 70%) regional share and (1 - [regionalRatio])
     * (30%) global share distributed smoothly in a 7:3 visual cadence `[R, R, G, R, R, G, R, R, R, G]`.
     *
     * Automatically backfills from the other pool if either list contains fewer items than its quota,
     * and returns pure deduplicated [globalItems] when [isRegionalMode] is false.
     */
    fun <T> blendRegionalAndGlobal(
        regionalItems: List<T>,
        globalItems: List<T>,
        targetCount: Int,
        isRegionalMode: Boolean = true,
        regionalRatio: Double = DEFAULT_REGIONAL_RATIO,
        idSelector: (T) -> Int
    ): List<T> {
        if (targetCount <= 0) return emptyList()

        // Deduplicate global pool while preserving rank order
        val seenIds = LinkedHashSet<Int>()
        val uniqueGlobal = ArrayList<T>(globalItems.size)
        for (item in globalItems) {
            if (seenIds.add(idSelector(item))) {
                uniqueGlobal.add(item)
            }
        }

        if (!isRegionalMode) {
            return uniqueGlobal.take(targetCount)
        }

        // Deduplicate regional pool and remove overlap from global pool so cross-pool hits count once (as regional)
        val regionalSeen = LinkedHashSet<Int>()
        val uniqueRegional = ArrayList<T>(regionalItems.size)
        for (item in regionalItems) {
            if (regionalSeen.add(idSelector(item))) {
                uniqueRegional.add(item)
            }
        }
        val filteredGlobal = uniqueGlobal.filter { idSelector(it) !in regionalSeen }

        if (uniqueRegional.isEmpty()) {
            return filteredGlobal.take(targetCount)
        }

        return interleaveWithPattern(
            primary = uniqueRegional,
            secondary = filteredGlobal,
            targetCount = targetCount,
            primaryRatio = regionalRatio,
            pattern = REGIONAL_GLOBAL_PATTERN
        )
    }

    /**
     * Merges [movies] and [tvShows] into a 50/50 interleaved list ([M, T, M, T, ...]) while
     * preserving relative ranking inside each pool (such as each pool's 70/30 regional ordering)
     * and backfilling if either pool contains fewer items than its 50% quota.
     */
    fun <T> blendMoviesAndTvFiftyFifty(
        movies: List<T>,
        tvShows: List<T>,
        targetCount: Int,
        keySelector: (T) -> String
    ): List<T> {
        if (targetCount <= 0) return emptyList()
        val dedupMovies = movies.distinctBy(keySelector)
        val movieKeys = dedupMovies.mapTo(HashSet()) { keySelector(it) }
        val dedupTv = tvShows.distinctBy(keySelector).filter { keySelector(it) !in movieKeys }

        return interleaveWithPattern(
            primary = dedupMovies,
            secondary = dedupTv,
            targetCount = targetCount,
            primaryRatio = 0.50,
            pattern = FIFTY_FIFTY_PATTERN
        )
    }

    private val REGIONAL_GLOBAL_PATTERN = booleanArrayOf(true, true, false, true, true, false, true, true, true, false)
    private val FIFTY_FIFTY_PATTERN = booleanArrayOf(true, false)

    private fun <T> interleaveWithPattern(
        primary: List<T>,
        secondary: List<T>,
        targetCount: Int,
        primaryRatio: Double,
        pattern: BooleanArray
    ): List<T> {
        val totalAvailable = minOf(targetCount, primary.size + secondary.size)
        if (totalAvailable == 0) return emptyList()

        val clampedRatio = primaryRatio.coerceIn(0.0, 1.0)
        var primaryQuota = (totalAvailable * clampedRatio).roundToInt().coerceIn(0, totalAvailable)
        var secondaryQuota = totalAvailable - primaryQuota

        if (primaryQuota > primary.size) {
            primaryQuota = primary.size
            secondaryQuota = minOf(secondary.size, totalAvailable - primaryQuota)
        } else if (secondaryQuota > secondary.size) {
            secondaryQuota = secondary.size
            primaryQuota = minOf(primary.size, totalAvailable - secondaryQuota)
        }

        val result = ArrayList<T>(totalAvailable)
        var pIdx = 0
        var sIdx = 0
        var slot = 0

        while (result.size < totalAvailable) {
            val preferPrimary = pattern[slot % pattern.size]
            slot++
            if (preferPrimary) {
                if (pIdx < primaryQuota) {
                    result.add(primary[pIdx++])
                } else if (sIdx < secondaryQuota) {
                    result.add(secondary[sIdx++])
                }
            } else {
                if (sIdx < secondaryQuota) {
                    result.add(secondary[sIdx++])
                } else if (pIdx < primaryQuota) {
                    result.add(primary[pIdx++])
                }
            }
        }
        return result
    }

    private val EXTRA_COUNTRY_IMAGE_LANG = mapOf(
        "BR" to "pt",
        "PT" to "pt",
        "ES" to "es",
        "MX" to "es",
        "AR" to "es",
        "IT" to "it",
        "NL" to "nl",
        "TR" to "tr",
        "PK" to "ur",
        "BD" to "bn",
        "ID" to "id",
        "TH" to "th",
        "VN" to "vi",
        "SA" to "ar"
    )

    private val TIMEZONE_TO_COUNTRY = mapOf(
        "Asia/Kolkata" to "IN",
        "Asia/Calcutta" to "IN",
        "Asia/Dubai" to "AE",
        "Asia/Seoul" to "KR",
        "Asia/Tokyo" to "JP",
        "Europe/London" to "GB",
        "Europe/Berlin" to "DE",
        "Europe/Paris" to "FR",
        "Australia/Sydney" to "AU",
        "Australia/Melbourne" to "AU",
        "Australia/Perth" to "AU",
        "Australia/Brisbane" to "AU",
        "Australia/Adelaide" to "AU",
        "America/Toronto" to "CA",
        "America/Vancouver" to "CA",
        "America/Edmonton" to "CA",
        "America/Winnipeg" to "CA",
        "America/Halifax" to "CA",
        "America/New_York" to "US",
        "America/Chicago" to "US",
        "America/Denver" to "US",
        "America/Los_Angeles" to "US",
        "America/Phoenix" to "US",
        "America/Anchorage" to "US",
        "Pacific/Honolulu" to "US",
        "Asia/Karachi" to "PK",
        "Asia/Dhaka" to "BD",
        "Asia/Colombo" to "LK",
        "Asia/Kathmandu" to "NP",
        "Asia/Singapore" to "SG",
        "Asia/Kuala_Lumpur" to "MY",
        "Asia/Jakarta" to "ID",
        "Asia/Manila" to "PH",
        "Asia/Bangkok" to "TH",
        "Asia/Ho_Chi_Minh" to "VN",
        "Asia/Riyadh" to "SA",
        "Europe/Madrid" to "ES",
        "Europe/Rome" to "IT",
        "Europe/Amsterdam" to "NL",
        "America/Sao_Paulo" to "BR",
        "America/Mexico_City" to "MX"
    )
}
