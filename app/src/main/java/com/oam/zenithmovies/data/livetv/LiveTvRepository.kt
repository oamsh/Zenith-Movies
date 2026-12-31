package com.oam.zenithmovies.data.livetv

import android.content.Context
import android.os.Build
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.oam.zenithmovies.BuildConfig
import com.oam.zenithmovies.core.network.AntiCensorshipDns
import com.oam.zenithmovies.core.network.NetworkClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object LiveTvRepository {

    internal const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

    internal val liveHttpClient: OkHttpClient by lazy {
        NetworkClient.buildBaseClient()
            .dns(AntiCensorshipDns)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: liveHttpClient

    /** Reads the body into memory and closes the connection cleanly on both success and failure. */
    internal fun okhttp3.Call.executeClosed(): Response {
        return execute().use { r ->
            val body = r.body
            if (body == null) r
            else r.newBuilder().body(body.bytes().toResponseBody(body.contentType())).build()
        }
    }

    /** Streams a successful HTTP response line-by-line without buffering the entire playlist in RAM. */
    private inline fun <T> okhttp3.Call.executeLines(block: (Sequence<String>) -> T): T? {
        return execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body ?: return null
            body.charStream().buffered().useLines(block)
        }
    }

    private fun JSONObject.optStr(key: String): String? =
        if (isNull(key)) null else optString(key, "").takeIf { it.isNotEmpty() }

    private val cacheGson = Gson()
    private val channelsListType = object : TypeToken<List<LiveChannel>>() {}.type

    private fun serializeChannels(channels: List<LiveChannel>): String =
        cacheGson.toJson(channels)

    internal fun parseChannelsJson(json: String): List<LiveChannel> {
        if (json.isBlank()) return emptyList()
        val raw: List<LiveChannel> = runCatching {
            cacheGson.fromJson<List<LiveChannel>>(json, channelsListType)
        }.getOrNull() ?: return emptyList()
        return raw.mapNotNull { ch ->
            if (ch.name.isNullOrBlank() || ch.streamUrl.isNullOrBlank()) null
            else ch.copy(
                id = ch.id.orEmpty(),
                category = ch.category.ifBlank { "General" }
            )
        }
    }

    private fun parseManishWorkerChannels(json: String): List<ManishWorkerChannelItem> {
        if (json.isBlank()) return emptyList()
        val arr = JSONArray(json)
        val out = ArrayList<ManishWorkerChannelItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                ManishWorkerChannelItem(
                    id = o.optStr("id"),
                    name = o.optStr("name"),
                    url = o.optStr("url"),
                    logo = o.optStr("logo"),
                    category = o.optStr("category"),
                    cat = o.optStr("cat"),
                    keyId = o.optStr("keyId"),
                    key = o.optStr("key"),
                    cookie = o.optStr("cookie")
                )
            )
        }
        return out
    }

    private fun parseFallbackKeys(json: String): List<FallbackChannelKey> {
        if (json.isBlank()) return emptyList()
        val arr = JSONArray(json)
        val out = ArrayList<FallbackChannelKey>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val keysArr = o.optJSONArray("keys")
            val pairs = if (keysArr != null) {
                val list = ArrayList<ClearKeyPair>(keysArr.length())
                for (j in 0 until keysArr.length()) {
                    val ko = keysArr.optJSONObject(j) ?: continue
                    list.add(ClearKeyPair(keyId = ko.optStr("keyId"), key = ko.optStr("key")))
                }
                list
            } else null
            out.add(
                FallbackChannelKey(
                    id = o.optStr("id"),
                    keyId = o.optStr("keyId"),
                    key = o.optStr("key"),
                    keys = pairs
                )
            )
        }
        return out
    }

    internal fun parseCountriesJson(json: String): List<LiveTvCountryItem> {
        if (json.isBlank()) return emptyList()
        val arr = JSONArray(json)
        val out = ArrayList<LiveTvCountryItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optStr("name") ?: continue
            val code = o.optStr("code") ?: continue
            out.add(LiveTvCountryItem(name = name, code = code, flag = o.optStr("flag")))
        }
        return out
    }

    private val TVG_ID_REGEX = Regex("tvg-id=\"([^\"]*)\"")
    private val TVG_NAME_REGEX = Regex("tvg-name=\"([^\"]*)\"")
    private val TVG_LOGO_REGEX = Regex("tvg-logo=\"([^\"]*)\"")
    private val GROUP_TITLE_REGEX = Regex("group-title=\"([^\"]*)\"")
    private val CID_REGEX = Regex("""cid=([a-zA-Z0-9_-]+)""")
    internal val NON_ALNUM_REGEX = Regex("[^a-z0-9]")

    @Volatile
    internal var fallbackKeysCache: List<FallbackChannelKey>? = null

    @Volatile
    internal var cachedCountries: List<LiveTvCountryItem>? = null

    @Volatile
    private var cachedDynamicJioCookie: String? = null

    @Volatile
    private var jioCookieFetchTime: Long = 0L

    // 6-hour cache expiration policy
    internal const val CHANNELS_CACHE_EXPIRY_MS = 6 * 60 * 60 * 1000L

    internal val cachedChannelsByCountry = ConcurrentHashMap<String, List<LiveChannel>>()
    internal val channelsMemoryFetchTime = ConcurrentHashMap<String, Long>()

    @Volatile
    internal var cacheVersionCodeOverrideForTest: Int? = null

    @Volatile
    internal var appUpdateTimeOverrideForTest: Long? = null

    private fun activeCacheVersionCode(): Int = cacheVersionCodeOverrideForTest ?: BuildConfig.VERSION_CODE

    internal fun resolveAppLastUpdateTimeMs(context: Context): Long {
        appUpdateTimeOverrideForTest?.let { return it }
        return runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    context.packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            info.lastUpdateTime
        }.getOrDefault(0L)
    }

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        cacheVersionCodeOverrideForTest = null
        appUpdateTimeOverrideForTest = null
        clearMemoryCaches()
        fallbackKeysCache = null
        cachedCountries = null
        invalidateDynamicJioCookie()
    }

    internal fun clearMemoryCaches() {
        cachedChannelsByCountry.clear()
        channelsMemoryFetchTime.clear()
        cachedZioChannels = null
        cachedZioChannelsByName = null
        cachedManishChannels = null
        cachedManishById = null
        cachedManishByName = null
    }

    internal data class CachedChannelsResult(
        val channels: List<LiveChannel>,
        val isFresh: Boolean
    )

    internal fun isIncompleteChannelCache(countryCode: String, channels: List<LiveChannel>): Boolean {
        if (channels.isEmpty()) return true
        if (countryCode.equals("IN_GEO", ignoreCase = true)) {
            return channels.none { it.isJioTv } || channels.size < 120
        }
        return false
    }

    internal fun getChannelsCacheFile(context: Context, countryCode: String): File =
        File(
            context.cacheDir,
            "zenith_livetv_cache_v3_b${activeCacheVersionCode()}_${countryCode.lowercase()}.json"
        )

    private fun pruneLegacyChannelCacheFiles(cacheDir: File?, activePrefix: String) {
        if (cacheDir == null || !cacheDir.isDirectory) return
        cacheDir.listFiles()?.forEach { f ->
            if (f.isFile &&
                f.name.startsWith("zenith_livetv_cache_") &&
                !f.name.startsWith(activePrefix)
            ) {
                runCatching { f.delete() }
            }
        }
    }

    internal fun getCachedChannels(context: Context, countryCode: String): CachedChannelsResult {
        val now = System.currentTimeMillis()
        val appUpdateMs = resolveAppLastUpdateTimeMs(context)
        val activePrefix = "zenith_livetv_cache_v3_b${activeCacheVersionCode()}_"
        pruneLegacyChannelCacheFiles(context.cacheDir, activePrefix)

        val memList = cachedChannelsByCountry[countryCode]
        val memTime = channelsMemoryFetchTime[countryCode] ?: 0L
        val memPreUpdate = appUpdateMs > 0L && memTime < appUpdateMs
        if (memPreUpdate) {
            cachedChannelsByCountry.remove(countryCode)
            channelsMemoryFetchTime.remove(countryCode)
        } else if (!memList.isNullOrEmpty() &&
            memTime > 0L &&
            (now - memTime) <= CHANNELS_CACHE_EXPIRY_MS &&
            !isIncompleteChannelCache(countryCode, memList)
        ) {
            return CachedChannelsResult(memList, isFresh = true)
        }

        val file = getChannelsCacheFile(context, countryCode)
        if (!file.exists() || file.length() == 0L) {
            return CachedChannelsResult(emptyList(), isFresh = false)
        }
        val fileTime = file.lastModified()
        // Any cache written before the latest APK install/update is invalidated automatically
        if (appUpdateMs > 0L && fileTime < appUpdateMs) {
            runCatching { file.delete() }
            return CachedChannelsResult(emptyList(), isFresh = false)
        }
        return try {
            val json = file.readText()
            val parsed = parseChannelsJson(json)
            if (parsed.isEmpty()) {
                CachedChannelsResult(emptyList(), isFresh = false)
            } else {
                val complete = !isIncompleteChannelCache(countryCode, parsed)
                val fresh = complete && fileTime > 0L && (now - fileTime) <= CHANNELS_CACHE_EXPIRY_MS
                cachedChannelsByCountry[countryCode] = parsed
                channelsMemoryFetchTime[countryCode] = if (fresh) fileTime else 0L
                CachedChannelsResult(parsed, isFresh = fresh)
            }
        } catch (_: Exception) {
            CachedChannelsResult(emptyList(), isFresh = false)
        }
    }

    internal fun saveChannelsToCache(context: Context, countryCode: String, channels: List<LiveChannel>) {
        if (channels.isEmpty()) return
        val complete = !isIncompleteChannelCache(countryCode, channels)
        if (!complete) {
            // Keep visible in memory for current render only, without marking fresh on disk
            cachedChannelsByCountry[countryCode] = channels
            channelsMemoryFetchTime[countryCode] = 0L
            return
        }
        val appUpdateMs = resolveAppLastUpdateTimeMs(context)
        val now = maxOf(System.currentTimeMillis(), if (appUpdateMs > 0L) appUpdateMs + 1L else 0L)
        cachedChannelsByCountry[countryCode] = channels
        channelsMemoryFetchTime[countryCode] = now
        try {
            val activePrefix = "zenith_livetv_cache_v3_b${activeCacheVersionCode()}_"
            pruneLegacyChannelCacheFiles(context.cacheDir, activePrefix)
            val file = getChannelsCacheFile(context, countryCode)
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(serializeChannels(channels))
            tmp.setLastModified(now)
            if (!tmp.renameTo(file)) {
                if (file.exists()) file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            }
            file.setLastModified(now)
        } catch (_: Exception) {
        }
    }

    internal enum class M3uParseMode {
        STANDARD,
        JIO,
        ANYFILM
    }

    private data class RawM3uEntry(
        val id: String,
        val name: String,
        val logo: String?,
        val group: String,
        val streamUrl: String,
        val licenseKey: String?,
        val hdneaToken: String?,
        val headers: Map<String, String>?
    )

    internal fun isKidsChannel(name: String, group: String): Boolean {
        return name.contains("cartoon", ignoreCase = true) ||
            name.contains("pogo", ignoreCase = true) ||
            name.contains("hungama", ignoreCase = true) ||
            name.contains("disney", ignoreCase = true) ||
            name.contains("nick", ignoreCase = true) ||
            name.contains("sonic", ignoreCase = true) ||
            name.contains("animax", ignoreCase = true) ||
            name.contains("power kids", ignoreCase = true) ||
            name.contains("gubbare", ignoreCase = true) ||
            group.contains("kid", ignoreCase = true)
    }

    private val NEWS_KEYWORDS = listOf(
        "news", "aaj tak", "abp ", "ndtv", "india tv", "india today", "times now",
        "mirror now", "et now", "republic", "wion", "cnn", "bbc news", "bbc world",
        "al jazeera", "dw english", "france 24", "sky news", "bloomberg", "cnbc",
        "euronews", "euro news", "tv9", "zee 24", "zee business", "sudarshan",
        "bharat24", "bharat 24", "good news", "sansad", "lok sabha", "rajya sabha",
        "suvarna", "asianet news", "manorama news", "mathrubhumi news", "puthiya",
        "polimer news", "thanthi", "sakshi tv", "tv5", "kanak", "otv", "prameya"
    )

    internal fun isNewsChannel(name: String, group: String): Boolean {
        if (group.contains("news", ignoreCase = true)) return true
        val lower = name.lowercase()
        if (lower.contains("bbc earth") || lower.contains("newsroom comedy")) return false
        return NEWS_KEYWORDS.any { lower.contains(it) } ||
            lower == "abp" ||
            lower.startsWith("abp-")
    }

    internal fun normalizeRelayUrl(rawUrl: String): String {
        if (rawUrl.contains("cid=") && (rawUrl.contains("jp-primehome") || rawUrl.contains(":8000"))) {
            val cid = CID_REGEX.find(rawUrl)?.groupValues?.getOrNull(1)
            if (!cid.isNullOrBlank()) {
                return "http://103.255.250.188:5002/$cid.m3u8?channel=zhongying&gid=$cid&token=guoziyun"
            }
        } else if (rawUrl.startsWith("https://cdns.jp-primehome.com:8000")) {
            return rawUrl.replace("https://", "http://")
        }
        return rawUrl
    }

    private fun parseM3uEntries(
        lines: Sequence<String>,
        preferTvgName: Boolean = false,
        resetDrmOnExtInf: Boolean = false
    ): List<RawM3uEntry> {
        val entries = mutableListOf<RawM3uEntry>()
        var currentId = ""
        var currentName = ""
        var currentLogo: String? = null
        var currentGroup = "General"
        var currentKey: String? = null
        var currentToken: String? = null
        val currentHeaders = mutableMapOf<String, String>()

        for (line in lines) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("#EXTINF:") -> {
                    currentId = TVG_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                    currentLogo = TVG_LOGO_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.trim()?.ifBlank { null }
                    val rawGroup = GROUP_TITLE_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                    currentGroup = rawGroup.split(";").firstOrNull()?.trim()?.ifBlank { "General" } ?: "General"
                    val commaIdx = trimmed.lastIndexOf(',')
                    val suffixName = if (commaIdx != -1) trimmed.substring(commaIdx + 1).trim() else ""
                    currentName = if (preferTvgName) {
                        TVG_NAME_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.trim()?.ifBlank { null }
                            ?: suffixName.ifBlank { "Live Channel" }
                    } else {
                        suffixName.ifBlank { "Live Channel" }
                    }
                    if (resetDrmOnExtInf) {
                        currentKey = null
                        currentToken = null
                        currentHeaders.clear()
                    }
                }
                trimmed.startsWith("#KODIPROP:inputstream.adaptive.license_key=") -> {
                    currentKey = trimmed.substringAfter("=").trim()
                }
                trimmed.startsWith("#EXTVLCOPT:") -> {
                    val opt = trimmed.substringAfter("#EXTVLCOPT:")
                    val eqIdx = opt.indexOf('=')
                    if (eqIdx > 0) {
                        val k = opt.substring(0, eqIdx).trim().lowercase()
                        val v = opt.substring(eqIdx + 1).trim()
                        when (k) {
                            "http-user-agent" -> currentHeaders["User-Agent"] = v
                            "http-referrer", "http-referer" -> currentHeaders["Referer"] = v
                            "http-origin" -> currentHeaders["Origin"] = v
                            else -> currentHeaders[k] = v
                        }
                    }
                }
                trimmed.startsWith("http://") || trimmed.startsWith("https://") -> {
                    if (currentName.isNotEmpty() || currentId.isNotEmpty()) {
                        val cleanUrl = trimmed.substringBefore("|").trim()
                        val pipePart = trimmed.substringAfter("|", "")
                        if (pipePart.isNotBlank()) {
                            pipePart.split("&").forEach { kv ->
                                val eqIdx = kv.indexOf('=')
                                if (eqIdx > 0) {
                                    val k = kv.substring(0, eqIdx).trim()
                                    val v = kv.substring(eqIdx + 1).trim()
                                    if (k.isNotEmpty() && v.isNotEmpty()) {
                                        currentHeaders[k] = v
                                    }
                                }
                            }
                        }
                        val urlToken = if (cleanUrl.contains("__hdnea__=")) {
                            cleanUrl.substringAfter("__hdnea__=").substringBefore("&").trim()
                        } else {
                            currentToken
                        }
                        entries.add(
                            RawM3uEntry(
                                id = currentId,
                                name = currentName,
                                logo = currentLogo,
                                group = currentGroup,
                                streamUrl = cleanUrl,
                                licenseKey = currentKey,
                                hdneaToken = urlToken,
                                headers = currentHeaders.takeIf { it.isNotEmpty() }?.toMap()
                            )
                        )
                    }
                    currentId = ""
                    currentName = ""
                    currentLogo = null
                    currentGroup = "General"
                    currentKey = null
                    currentToken = null
                    currentHeaders.clear()
                }
                trimmed.contains("__hdnea__=") -> {
                    if (currentToken == null) {
                        currentToken = trimmed.substringAfter("__hdnea__=")
                            .substringBefore("\"")
                            .substringBefore("}")
                            .substringBefore(";")
                            .substringBefore("&")
                            .substringBefore(" ")
                            .trim()
                    }
                }
            }
        }
        return entries
    }

    internal fun parseM3uPlaylist(content: String, mode: M3uParseMode): List<LiveChannel> =
        parseM3uPlaylist(content.lineSequence(), mode)

    internal fun parseM3uPlaylist(lines: Sequence<String>, mode: M3uParseMode): List<LiveChannel> {
        val entries = parseM3uEntries(lines)
        val channels = ArrayList<LiveChannel>(entries.size)
        for (entry in entries) {
            if (entry.name.isEmpty()) continue
            when (mode) {
                M3uParseMode.JIO -> {
                    val category = when {
                        isKidsChannel(entry.name, entry.group) -> "Kids"
                        isNewsChannel(entry.name, entry.group) &&
                            (entry.group.isBlank() || entry.group.equals("General", ignoreCase = true)) -> "News"
                        else -> entry.group
                    }
                    channels.add(
                        LiveChannel(
                            id = entry.id.ifBlank { "jio-${entry.name.lowercase().replace(NON_ALNUM_REGEX, "-")}" },
                            name = entry.name,
                            logo = entry.logo
                                ?: "https://jiotv.catchup.cdn.jio.com/dare_images/images/${entry.name.replace(" ", "")}.png",
                            category = category,
                            streamUrl = entry.streamUrl,
                            isJioTv = true,
                            directKeyId = entry.licenseKey,
                            directCookie = entry.hdneaToken,
                            isDirectWorker = true,
                            headers = entry.headers
                        )
                    )
                }
                M3uParseMode.ANYFILM -> {
                    val streamUrl = normalizeRelayUrl(entry.streamUrl)
                    channels.add(
                        LiveChannel(
                            id = if (entry.id.isNotBlank()) {
                                "af-${entry.id}"
                            } else {
                                "af-${entry.name.lowercase().replace(NON_ALNUM_REGEX, "-")}"
                            },
                            name = entry.name,
                            logo = entry.logo,
                            category = entry.group,
                            streamUrl = streamUrl,
                            isJioTv = false,
                            directKeyId = entry.licenseKey,
                            headers = entry.headers
                        )
                    )
                }
                M3uParseMode.STANDARD -> {
                    val streamUrl = normalizeRelayUrl(entry.streamUrl)
                    channels.add(
                        LiveChannel(
                            id = streamUrl,
                            name = entry.name,
                            logo = entry.logo,
                            category = entry.group,
                            streamUrl = streamUrl,
                            isJioTv = false,
                            headers = entry.headers
                        )
                    )
                }
            }
        }
        return channels.distinctBy { it.id to it.name }
    }

    internal fun invalidateDynamicJioCookie() {
        cachedDynamicJioCookie = null
        jioCookieFetchTime = 0L
    }

    internal fun getActiveDynamicJioCookie(): String? {
        val now = System.currentTimeMillis()
        if (!cachedDynamicJioCookie.isNullOrBlank() && (now - jioCookieFetchTime < 15 * 60 * 1000L)) {
            return cachedDynamicJioCookie
        }
        return try {
            val cReq = Request.Builder()
                .url("https://allinonereborn2.online/jstrweb2/cookies.json?t=$now")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            val cResp = activeClient().newCall(cReq).executeClosed()
            val cBody = cResp.body?.string() ?: ""
            val cookieArr = if (cBody.isNotBlank()) JSONArray(cBody) else null
            var fullCookie: String? = null
            if (cookieArr != null) {
                for (i in 0 until cookieArr.length()) {
                    val c = cookieArr.optJSONObject(i)?.optStr("cookie")
                    if (!c.isNullOrBlank()) {
                        fullCookie = c
                        break
                    }
                }
            }
            val token = if (!fullCookie.isNullOrBlank()) {
                fullCookie.substringAfter("__hdnea__=").trim()
            } else {
                null
            }
            if (!token.isNullOrBlank()) {
                cachedDynamicJioCookie = token
                jioCookieFetchTime = now
            }
            cachedDynamicJioCookie
        } catch (_: Exception) {
            cachedDynamicJioCookie
        }
    }

    internal data class ZioChannelInfo(
        val id: String,
        val name: String,
        val url: String,
        val keysMap: Map<String, String>,
        val token: String?,
        val logo: String? = null,
        val category: String = "General"
    )

    @Volatile
    private var cachedZioChannels: Map<String, ZioChannelInfo>? = null

    @Volatile
    private var cachedZioChannelsByName: Map<String, ZioChannelInfo>? = null

    @Volatile
    private var zioCacheFetchTime: Long = 0L

    internal fun fetchZioChannels(): Pair<Map<String, ZioChannelInfo>, Map<String, ZioChannelInfo>> {
        val now = System.currentTimeMillis()
        val existingById = cachedZioChannels
        val existingByName = cachedZioChannelsByName
        if (existingById != null && existingByName != null && (now - zioCacheFetchTime < 10 * 60 * 1000L)) {
            return Pair(existingById, existingByName)
        }

        val byId = mutableMapOf<String, ZioChannelInfo>()
        val byName = mutableMapOf<String, ZioChannelInfo>()

        try {
            val req = Request.Builder()
                .url("https://raw.githubusercontent.com/sportlive18/sportlink-update/main/zio.m3u?t=$now")
                .header("Cache-Control", "no-cache")
                .build()
            val entries = activeClient().newCall(req).executeLines { lines ->
                parseM3uEntries(lines, preferTvgName = true, resetDrmOnExtInf = true)
            }
            if (entries != null) {
                for (entry in entries) {
                    val keysMap = mutableMapOf<String, String>()
                    entry.licenseKey?.split(",")?.forEach { pair ->
                        val parts = pair.split(":")
                        if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                            keysMap[parts[0].trim()] = parts[1].trim()
                        }
                    }
                    val info = ZioChannelInfo(
                        id = entry.id,
                        name = entry.name,
                        url = entry.streamUrl,
                        keysMap = keysMap,
                        token = entry.hdneaToken,
                        logo = entry.logo,
                        category = entry.group
                    )
                    if (entry.id.isNotBlank()) byId[entry.id] = info
                    if (entry.name.isNotBlank()) {
                        byName[entry.name.lowercase().replace(NON_ALNUM_REGEX, "")] = info
                    }
                }
                cachedZioChannels = byId
                cachedZioChannelsByName = byName
                zioCacheFetchTime = now
            }
        } catch (_: Exception) {
        }

        return Pair(cachedZioChannels ?: emptyMap(), cachedZioChannelsByName ?: emptyMap())
    }

    @Volatile
    private var cachedManishChannels: List<ManishWorkerChannelItem>? = null

    @Volatile
    private var cachedManishById: Map<String, ManishWorkerChannelItem>? = null

    @Volatile
    private var cachedManishByName: Map<String, ManishWorkerChannelItem>? = null

    @Volatile
    private var manishCacheFetchTime: Long = 0L

    internal fun fetchManishWorkerChannels(): Triple<List<ManishWorkerChannelItem>, Map<String, ManishWorkerChannelItem>, Map<String, ManishWorkerChannelItem>> {
        val now = System.currentTimeMillis()
        val existingList = cachedManishChannels
        val existingById = cachedManishById
        val existingByName = cachedManishByName
        if (existingList != null && existingById != null && existingByName != null && (now - manishCacheFetchTime < 10 * 60 * 1000L)) {
            return Triple(existingList, existingById, existingByName)
        }

        try {
            val req = Request.Builder()
                .url("https://jiotv-api.manishjaiswal.workers.dev/?t=$now")
                .header("Cache-Control", "no-cache")
                .build()
            val resp = activeClient().newCall(req).executeClosed()
            if (resp.isSuccessful) {
                val body = resp.body?.string() ?: ""
                val list = parseManishWorkerChannels(body)
                val byId = mutableMapOf<String, ManishWorkerChannelItem>()
                val byName = mutableMapOf<String, ManishWorkerChannelItem>()
                for (item in list) {
                    val itemId = item.id?.trim()
                    if (!itemId.isNullOrBlank()) byId[itemId] = item
                    val itemName = item.name?.trim()
                    if (!itemName.isNullOrBlank()) {
                        byName[itemName.lowercase().replace(NON_ALNUM_REGEX, "")] = item
                    }
                }
                cachedManishChannels = list
                cachedManishById = byId
                cachedManishByName = byName
                manishCacheFetchTime = now
                return Triple(list, byId, byName)
            }
        } catch (_: Exception) {
        }

        return Triple(
            cachedManishChannels ?: emptyList(),
            cachedManishById ?: emptyMap(),
            cachedManishByName ?: emptyMap()
        )
    }

    internal fun warmFallbackKeysIfNeeded() {
        if (fallbackKeysCache != null) return
        try {
            val fReq = Request.Builder().url("https://jjtvxweb.pages.dev/jstr4web.json").build()
            val fResp = activeClient().newCall(fReq).executeClosed()
            val fBody = fResp.body?.string() ?: ""
            fallbackKeysCache = parseFallbackKeys(fBody)
        } catch (_: Exception) {
        }
    }

    /**
     * Resolves a [LiveChannel] into `(playbackUrl, clearKeyMap)` across primary M3U, dynamic JioTV
     * `__hdnea__` tokens, Manish Worker backup, `zio.m3u`, and ClearKey database fallbacks.
     */
    internal fun resolveChannelPlayback(
        channel: LiveChannel,
        attemptCount: Int
    ): Pair<String, Map<String, String>> {
        if (!channel.isJioTv) {
            val kMap = mutableMapOf<String, String>()
            val dKeyId = channel.directKeyId?.trim()
            val dKey = channel.directKey?.trim()
            if (!dKeyId.isNullOrBlank() && dKeyId.contains(":")) {
                dKeyId.split(",").forEach { pair ->
                    val parts = pair.split(":")
                    if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                        kMap[parts[0].trim()] = parts[1].trim()
                    }
                }
            } else if (!dKeyId.isNullOrBlank() && !dKey.isNullOrBlank()) {
                kMap[dKeyId] = dKey
            }
            return Pair(channel.streamUrl, kMap)
        }

        var url: String? = null
        val keysMap = mutableMapOf<String, String>()
        var primaryApiSucceeded = false

        if (attemptCount > 1) {
            invalidateDynamicJioCookie()
        }

        if (attemptCount == 1 && channel.isDirectWorker && channel.streamUrl.isNotBlank()) {
            url = channel.streamUrl
            val dKeyId = channel.directKeyId
            val dKey = channel.directKey
            if (!dKeyId.isNullOrBlank() && dKeyId.contains(":")) {
                dKeyId.split(",").forEach { pair ->
                    val parts = pair.split(":")
                    if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                        keysMap[parts[0].trim()] = parts[1].trim()
                    }
                }
            } else if (!dKeyId.isNullOrBlank() && !dKey.isNullOrBlank()) {
                keysMap[dKeyId] = dKey
            }

            if (keysMap.isEmpty()) {
                val match = fallbackKeysCache?.find { it.id == channel.id }
                if (match != null) {
                    if (!match.keyId.isNullOrBlank() && !match.key.isNullOrBlank()) {
                        keysMap[match.keyId] = match.key
                    }
                    match.keys?.forEach { pair ->
                        if (!pair.keyId.isNullOrBlank() && !pair.key.isNullOrBlank()) {
                            keysMap[pair.keyId] = pair.key
                        }
                    }
                }
            }

            var token = if (url.contains("__hdnea__=")) {
                url.substringAfter("__hdnea__=").substringBefore("&")
            } else if (!channel.directCookie.isNullOrBlank() && !channel.directCookie.contains("error code")) {
                if (channel.directCookie.contains("__hdnea__=")) {
                    channel.directCookie.substringAfter("__hdnea__=").substringBefore(";").trim()
                } else {
                    channel.directCookie.substringBefore(";").trim()
                }
            } else ""

            if (token.isBlank() && (url.contains("jio.com") || url.contains("bpk-tv"))) {
                val liveDynToken = getActiveDynamicJioCookie()
                if (!liveDynToken.isNullOrBlank()) {
                    token = liveDynToken
                } else {
                    val (zioById, _) = fetchZioChannels()
                    val liveZioToken = zioById.values.firstNotNullOfOrNull { it.token?.takeIf { t -> t.isNotBlank() } }
                    if (!liveZioToken.isNullOrBlank()) {
                        token = liveZioToken
                    }
                }
            }

            if (token.isNotBlank() && !url.contains("__hdnea__")) {
                val sep = if (url.contains("?")) "&" else "?"
                url = "$url${sep}__hdnea__=$token"
            }

            primaryApiSucceeded = true
        }

        if (attemptCount <= 2 && (!primaryApiSucceeded || url == null)) {
            try {
                val (_, mById, mByName) = fetchManishWorkerChannels()
                val normName = channel.name.lowercase().replace(NON_ALNUM_REGEX, "")
                val matchedManish = mById[channel.id] ?: mByName[normName]

                if (matchedManish != null && !matchedManish.url.isNullOrBlank()) {
                    var mUrl = matchedManish.url.trim()
                    val mKeyId = matchedManish.keyId?.trim()
                    val mKey = matchedManish.key?.trim()

                    if (!mKeyId.isNullOrBlank() && mKeyId.contains(":")) {
                        mKeyId.split(",").forEach { pair ->
                            val parts = pair.split(":")
                            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                                keysMap[parts[0].trim()] = parts[1].trim()
                            }
                        }
                    } else if (!mKeyId.isNullOrBlank() && !mKey.isNullOrBlank()) {
                        keysMap[mKeyId] = mKey
                    }

                    var token = if (mUrl.contains("__hdnea__=")) {
                        mUrl.substringAfter("__hdnea__=").substringBefore("&")
                    } else if (!matchedManish.cookie.isNullOrBlank() && !matchedManish.cookie.contains("error code")) {
                        if (matchedManish.cookie.contains("__hdnea__=")) {
                            matchedManish.cookie.substringAfter("__hdnea__=").substringBefore(";").trim()
                        } else {
                            matchedManish.cookie.substringBefore(";").trim()
                        }
                    } else ""

                    if (token.isBlank() && (mUrl.contains("jio.com") || mUrl.contains("bpk-tv"))) {
                        val liveDynToken = getActiveDynamicJioCookie()
                        if (!liveDynToken.isNullOrBlank()) {
                            token = liveDynToken
                        } else {
                            val (zioById, _) = fetchZioChannels()
                            val liveZioToken = zioById.values.firstNotNullOfOrNull { it.token?.takeIf { t -> t.isNotBlank() } }
                            if (!liveZioToken.isNullOrBlank()) {
                                token = liveZioToken
                            }
                        }
                    }

                    if (token.isNotBlank() && !mUrl.contains("__hdnea__")) {
                        val sep = if (mUrl.contains("?")) "&" else "?"
                        mUrl = "$mUrl${sep}__hdnea__=$token"
                    }

                    url = mUrl
                    primaryApiSucceeded = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }

        if (!primaryApiSucceeded || url == null) {
            val (zioById, zioByName) = fetchZioChannels()
            val normName = channel.name.lowercase().replace(NON_ALNUM_REGEX, "")
            val matchedZio = zioById[channel.id] ?: zioByName[normName]

            if (matchedZio != null && matchedZio.url.isNotBlank()) {
                var zioUrl = matchedZio.url
                val token = matchedZio.token ?: ""
                if (token.isNotBlank() && !zioUrl.contains("__hdnea__")) {
                    val sep = if (zioUrl.contains("?")) "&" else "?"
                    zioUrl = "$zioUrl${sep}__hdnea__=$token"
                }
                url = zioUrl
                keysMap.clear()
                keysMap.putAll(matchedZio.keysMap)
            } else if (channel.isDirectWorker && channel.streamUrl.isNotBlank()) {
                val baseNoToken = channel.streamUrl
                    .replace(Regex("([?&])__hdnea__=[^&]*"), "$1")
                    .replace("?&", "?")
                    .trimEnd('?', '&')
                val freshCookie = getActiveDynamicJioCookie()
                url = if (!freshCookie.isNullOrBlank()) {
                    val sep = if (baseNoToken.contains("?")) "&" else "?"
                    "$baseNoToken${sep}__hdnea__=$freshCookie"
                } else {
                    channel.streamUrl
                }
            } else {
                throw IllegalStateException("Failed to resolve channel from primary API, backup worker, and zio.m3u")
            }
        }

        return Pair(url, keysMap)
    }

    internal fun fetchCountriesList(): List<LiveTvCountryItem> {
        cachedCountries?.let { return it }
        val req = Request.Builder().url("https://iptv-org.github.io/api/countries.json").build()
        val resp = activeClient().newCall(req).executeClosed()
        val body = resp.body?.string() ?: ""
        val rawList = parseCountriesJson(body)

        val result = mutableListOf<LiveTvCountryItem>()
        result.add(LiveTvCountryItem(name = "Global TV", code = "AF", flag = "🌐"))
        rawList.forEach { c ->
            if (c.code.equals("IN", ignoreCase = true)) {
                result.add(LiveTvCountryItem(name = "India", code = "IN", flag = "🇮🇳"))
                result.add(LiveTvCountryItem(name = "India Geo-Locked", code = "IN_GEO", flag = "🇮🇳"))
            } else if (!c.code.equals("AF", ignoreCase = true)) {
                result.add(c)
            }
        }
        val globalItem = result.first { it.code == "AF" }
        val othersSorted = result.filter { it.code != "AF" }.sortedBy { it.name }
        val finalList = listOf(globalItem) + othersSorted
        cachedCountries = finalList
        return finalList
    }

    private fun isLiveEventChannel(ch: LiveChannel): Boolean {
        val label = "${ch.name} ${ch.category}".lowercase()
        return ch.streamUrl.isNotBlank() &&
            !label.contains("upcoming") &&
            !label.contains("finished") &&
            !label.contains("ended") &&
            !label.contains("completed") &&
            !label.contains("not started") &&
            !label.contains("starts at") &&
            !label.contains("starts in")
    }

    internal fun getSonyChannelLogo(name: String): String {
        val n = name.lowercase()
        return when {
            "set hd" in n -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/Sony_HD.png"
            "sab" in n -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/SonySAB.png"
            "marathi" in n -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/SonyMarathi.png"
            "pal" in n -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/SonyPAL.png"
            "aath" in n -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/SonyAATH.png"
            "yay" in n -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/SonyYAYHin.png"
            "max 2" in n || "max2" in n -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/SonyMAX2.png"
            "max" in n -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/SonyMAX.png"
            "wah" in n -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/SonyWAH.png"
            "pix" in n -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/SonyPIX.png"
            "ten 1" in n -> "https://jiotvimages.cdn.jio.com/dare_images/images/Ten_HD.png"
            "ten 2" in n -> "https://jiotvimages.cdn.jio.com/dare_images/images/Ten2_HD.png"
            "ten 3" in n -> "https://jiotvimages.cdn.jio.com/dare_images/images/Ten3_HD.png"
            "ten 4" in n -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/SonyLivSports4Kan.png"
            "ten 5" in n -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/SonyLIV_Sports_5.png"
            "bbc" in n || "earth" in n -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/SonyBBCEarthEng.png"
            else -> "https://jiotv.catchup.cdn.jio.com/dare_images/images/Sony_HD.png"
        }
    }

    private fun fetchIndiaPlaylist(urls: List<String>, catName: String): List<LiveChannel> {
        for (u in urls) {
            try {
                val req = Request.Builder()
                    .url(u)
                    .header("Cache-Control", "no-cache, no-store, must-revalidate")
                    .header("Pragma", "no-cache")
                    .build()
                val parsed = activeClient().newCall(req).executeLines { lines ->
                    parseM3uPlaylist(lines, M3uParseMode.JIO).map {
                        it.copy(category = catName, isJioTv = false)
                    }
                }
                if (!parsed.isNullOrEmpty()) return parsed
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        return emptyList()
    }

    private fun fetchGlobalCategory(url: String, catName: String): List<LiveChannel> {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0")
                .build()
            activeClient().newCall(req).executeLines { lines ->
                parseM3uPlaylist(lines, M3uParseMode.ANYFILM).map { it.copy(category = catName) }
            } ?: emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Fetches channels for the selected country code.
     * When `onPartialAppend` is provided during initial loads, newly completed sources are
     * appended in completion order without reshuffling already-displayed channels.
     */
    internal suspend fun fetchChannelsForCountry(
        selectedCountryCode: String,
        selectedCountryName: String,
        onPartialAppend: ((List<LiveChannel>) -> Unit)? = null
    ): List<LiveChannel> = coroutineScope {
        when (selectedCountryCode) {
            "IN_GEO" -> {
                val jioDeferred = async {
                    try {
                        val timestamp = System.currentTimeMillis()
                        val jioUrls = listOf(
                            "https://master.ranasufyan5205007.workers.dev/jiotvplus.m3u?token=jiotvplus",
                            "https://master.ranasufyan5205007.workers.dev/jiotv.m3u?token=jiotv",
                            "https://tghub.lindahicks827.workers.dev/",
                            "https://still-haze-50d5.lindahicks827.workers.dev/playlist.m3u?t=$timestamp"
                        )
                        var parsedChannels = emptyList<LiveChannel>()
                        for (jUrl in jioUrls) {
                            try {
                                val req = Request.Builder()
                                    .url(jUrl)
                                    .header("Cache-Control", "no-cache, no-store, must-revalidate")
                                    .header("Pragma", "no-cache")
                                    .build()
                                val res = activeClient().newCall(req).executeLines { lines ->
                                    parseM3uPlaylist(lines, M3uParseMode.JIO)
                                }
                                if (!res.isNullOrEmpty()) {
                                    parsedChannels = res
                                    break
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                            }
                        }

                        if (parsedChannels.isEmpty()) {
                            try {
                                val (manishList, _, _) = fetchManishWorkerChannels()
                                parsedChannels = manishList.mapNotNull { item ->
                                    val name = item.name?.trim() ?: return@mapNotNull null
                                    val id = item.id?.trim()?.ifBlank { null }
                                        ?: "mw-${name.lowercase().replace(NON_ALNUM_REGEX, "-")}"
                                    val url = item.url?.trim() ?: ""
                                    if (url.isBlank()) return@mapNotNull null
                                    val rawCategory = item.category?.trim()?.ifBlank { null }
                                        ?: item.cat?.trim()?.ifBlank { null }
                                        ?: "General"
                                    LiveChannel(
                                        id = id,
                                        name = name,
                                        logo = item.logo?.trim(),
                                        category = rawCategory,
                                        streamUrl = url,
                                        isJioTv = true,
                                        directKeyId = item.keyId?.trim(),
                                        directKey = item.key?.trim(),
                                        directCookie = item.cookie?.trim(),
                                        isDirectWorker = true
                                    )
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                            }
                        }
                        if (parsedChannels.isEmpty()) {
                            try {
                                val (zioById, _) = fetchZioChannels()
                                parsedChannels = zioById.values.mapNotNull { info ->
                                    if (info.url.isBlank()) return@mapNotNull null
                                    val joinedKeys = info.keysMap.entries.joinToString(",") { "${it.key}:${it.value}" }
                                    LiveChannel(
                                        id = info.id,
                                        name = info.name,
                                        logo = info.logo,
                                        category = info.category.ifBlank { "General" },
                                        streamUrl = info.url,
                                        isJioTv = true,
                                        directKeyId = joinedKeys.takeIf { it.isNotBlank() },
                                        directCookie = info.token,
                                        isDirectWorker = true
                                    )
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                            }
                        }
                        parsedChannels
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                }

                val fancodeDeferred = async {
                    try {
                        val timestamp = System.currentTimeMillis()
                        val fcUrls = listOf(
                            "https://fancodeyash.mehengipadegi.workers.dev/",
                            "https://raw.githubusercontent.com/sayanpal514-hue/FANCODE-AUTO-UPDATED-PLAYLIST/main/fancode.m3u?t=$timestamp",
                            "https://raw.githubusercontent.com/drmlive/fancode-live-events/refs/heads/main/fancode.m3u?t=$timestamp"
                        )
                        var fcList = emptyList<LiveChannel>()
                        for (fcUrl in fcUrls) {
                            try {
                                val fcReq = Request.Builder()
                                    .url(fcUrl)
                                    .header("Cache-Control", "no-cache, no-store, must-revalidate")
                                    .header("Pragma", "no-cache")
                                    .build()
                                val parsed = activeClient().newCall(fcReq).executeLines { lines ->
                                    parseM3uPlaylist(lines, M3uParseMode.STANDARD)
                                        .filter(::isLiveEventChannel)
                                        .map { it.copy(category = "Fancode", isJioTv = false) }
                                }
                                if (!parsed.isNullOrEmpty()) {
                                    fcList = parsed
                                    break
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                            }
                        }
                        fcList
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                }

                val sonyDeferred = async {
                    try {
                        val timestamp = System.currentTimeMillis()
                        val sonyUrl =
                            "https://raw.githubusercontent.com/sportlive18/Sonyliv-Playlist-Autoupdate/main/sony.m3u?t=$timestamp"
                        val sonyReq = Request.Builder()
                            .url(sonyUrl)
                            .header("Cache-Control", "no-cache, no-store, must-revalidate")
                            .header("Pragma", "no-cache")
                            .build()
                        activeClient().newCall(sonyReq).executeLines { lines ->
                            parseM3uPlaylist(lines, M3uParseMode.STANDARD).map { ch ->
                                val mappedLogo = ch.logo?.takeIf { it.isNotBlank() } ?: getSonyChannelLogo(ch.name)
                                ch.copy(category = "Sony LIV", logo = mappedLogo, isJioTv = false)
                            }
                        } ?: emptyList()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                }

                val sunxtDeferred = async {
                    try {
                        val timestamp = System.currentTimeMillis()
                        val sunUrl =
                            "https://raw.githubusercontent.com/alexandermail371/cricfytv/refs/heads/main/sunxt.m3u?t=$timestamp"
                        val sunReq = Request.Builder()
                            .url(sunUrl)
                            .header("Cache-Control", "no-cache, no-store, must-revalidate")
                            .header("Pragma", "no-cache")
                            .build()
                        activeClient().newCall(sunReq).executeLines { lines ->
                            parseM3uPlaylist(lines, M3uParseMode.JIO).map {
                                it.copy(category = "SunXT", isJioTv = false)
                            }
                        } ?: emptyList()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                }

                val cricketDeferred = async {
                    val parts = listOf(
                        async { fetchIndiaPlaylist(listOf("https://raw.githubusercontent.com/srhady/willow-event/refs/heads/main/primevideo_sports.m3u"), "Cricket Live") },
                        async { fetchIndiaPlaylist(listOf("https://raw.githubusercontent.com/srhady/willow-event/refs/heads/main/live_sports.m3u"), "Cricket Live") },
                        async { fetchIndiaPlaylist(listOf("https://raw.githubusercontent.com/abusaeeidx/CricHd-playlists-Auto-Update-permanent/refs/heads/main/ALL.m3u"), "Cricket Live") }
                    )
                    parts.flatMap { it.await() }
                        .filter(::isLiveEventChannel)
                        .distinctBy { it.name.lowercase() to it.streamUrl }
                }

                val dishtvDeferred = async {
                    fetchIndiaPlaylist(
                        listOf("https://raw.githubusercontent.com/alex4528y/m3u/refs/heads/main/dishtv.m3u"),
                        "DishTV"
                    )
                }

                val wavesDeferred = async {
                    val w = fetchIndiaPlaylist(
                        listOf(
                            "https://playlists-by-playztv.pages.dev/wavesno.m3u",
                            "https://raw.githubusercontent.com/alex4528y/m3u/refs/heads/main/waves.m3u"
                        ),
                        "Waves"
                    )
                    val d = fetchIndiaPlaylist(listOf("https://playlists-by-playztv.pages.dev/dangalp.m3u"), "Waves")
                    (w + d).distinctBy { it.name.lowercase() to it.streamUrl }
                }

                val lgtvDeferred = async {
                    fetchIndiaPlaylist(
                        listOf("https://raw.githubusercontent.com/himanshu-temp/m3u/main/lgtv.m3u"),
                        "LG TV"
                    )
                }

                val newsDeferred = async {
                    fetchCuratedNewsChannels()
                }

                val ordered = listOf(
                    sonyDeferred, fancodeDeferred, cricketDeferred, sunxtDeferred,
                    dishtvDeferred, wavesDeferred, lgtvDeferred, newsDeferred, jioDeferred
                )

                if (onPartialAppend != null) {
                    val accumulated = ArrayList<LiveChannel>()
                    val lock = Any()
                    val jobs = ordered.map { source ->
                        launch(Dispatchers.IO) {
                            val batch = source.await()
                            if (batch.isNotEmpty()) {
                                val snapshot = synchronized(lock) {
                                    accumulated.addAll(batch)
                                    accumulated.toList()
                                }
                                launch(Dispatchers.Main) {
                                    onPartialAppend(snapshot)
                                }
                            }
                        }
                    }
                    jobs.forEach { it.join() }
                    synchronized(lock) { accumulated.toList() }
                } else {
                    ordered.flatMap { it.await() }
                }
            }
            "AF" -> {
                val primaryDeferred = async {
                    val urls = listOf(
                        "https://tv-api.isplay.my.id/api/v1/playlist.m3u",
                        "https://raw.githubusercontent.com/dhasap/dhanytv/main/dhanytv.m3u"
                    )
                    for (u in urls) {
                        try {
                            val req = Request.Builder().url(u).header("User-Agent", "Mozilla/5.0").build()
                            val parsed = activeClient().newCall(req).executeLines { lines ->
                                parseM3uPlaylist(lines, M3uParseMode.ANYFILM)
                            }
                            if (!parsed.isNullOrEmpty()) return@async parsed
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                        }
                    }
                    emptyList<LiveChannel>()
                }

                val localNowDeferred = async { fetchGlobalCategory("https://www.apsattv.com/localnow.m3u", "Local Now") }
                val vizioDeferred = async { fetchGlobalCategory("https://www.apsattv.com/vizio.m3u", "Vizio TV") }
                val fireTvDeferred = async { fetchGlobalCategory("https://www.apsattv.com/firetv.m3u", "Fire TV") }
                val tdtDeferred = async { fetchGlobalCategory("https://www.tdtchannels.com/lists/tv.m3u", "TDT Global") }

                val combined = primaryDeferred.await() +
                    localNowDeferred.await() +
                    vizioDeferred.await() +
                    fireTvDeferred.await() +
                    tdtDeferred.await()
                combined.distinctBy { it.name.lowercase() to it.streamUrl }
            }
            else -> {
                val countryParam = selectedCountryCode.lowercase()
                val url = "https://iptv-org.github.io/iptv/countries/$countryParam.m3u"
                val req = Request.Builder().url(url).build()
                activeClient().newCall(req).executeLines { lines ->
                    parseM3uPlaylist(lines, M3uParseMode.STANDARD).distinctBy { it.id to it.name }
                } ?: throw IllegalStateException("No playlist available for $selectedCountryName")
            }
        }
    }

    private fun isUnreachableOrRestrictedNewsEntry(ch: LiveChannel): Boolean {
        val n = ch.name.lowercase()
        val u = ch.streamUrl.lowercase()
        return n.contains("[geo-blocked]") ||
            n.contains("[not 24/7]") ||
            u.contains("smartplaytv.in") ||
            ch.streamUrl.isBlank()
    }

    private fun isCuratedInternationalNews(name: String): Boolean {
        val n = name.lowercase()
        return (n.startsWith("al jazeera english") ||
            n.startsWith("dw english") ||
            n.startsWith("france 24 english") ||
            n.startsWith("sky news") ||
            n.startsWith("bloomberg") ||
            n.startsWith("abc news live") ||
            n.startsWith("abc news (australia)") ||
            n.startsWith("cnbc uk") ||
            n.startsWith("euronews english") ||
            n.startsWith("cna ") ||
            n == "cna" ||
            n.startsWith("bbc news africa")) &&
            !n.contains("abc news live 2") &&
            !n.contains("abc news live 3") &&
            !n.contains("abc news live 4") &&
            !n.contains("abc news live 5") &&
            !n.contains("abc news live 6") &&
            !n.contains("abc news live 7") &&
            !n.contains("abc news live 8") &&
            !n.contains("abc news live 9") &&
            !n.contains("abc news live 10")
    }

    internal suspend fun fetchCuratedNewsChannels(): List<LiveChannel> = coroutineScope {
        val inNewsDeferred = async {
            try {
                val req = Request.Builder()
                    .url("https://iptv-org.github.io/iptv/countries/in.m3u")
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                activeClient().newCall(req).executeLines { lines ->
                    parseM3uPlaylist(lines, M3uParseMode.STANDARD)
                        .filter { ch ->
                            !isUnreachableOrRestrictedNewsEntry(ch) && isNewsChannel(ch.name, ch.category)
                        }
                        .map { ch ->
                            ch.copy(
                                id = "news-in-${ch.name.lowercase().replace(NON_ALNUM_REGEX, "-")}",
                                category = "News",
                                isDirectWorker = true
                            )
                        }
                } ?: emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }

        val intlNewsDeferred = async {
            try {
                val req = Request.Builder()
                    .url("https://iptv-org.github.io/iptv/categories/news.m3u")
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                activeClient().newCall(req).executeLines { lines ->
                    parseM3uPlaylist(lines, M3uParseMode.STANDARD)
                        .filter { ch ->
                            !isUnreachableOrRestrictedNewsEntry(ch) && isCuratedInternationalNews(ch.name)
                        }
                        .map { ch ->
                            ch.copy(
                                id = "news-intl-${ch.name.lowercase().replace(NON_ALNUM_REGEX, "-")}",
                                category = "News",
                                isDirectWorker = true
                            )
                        }
                } ?: emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }

        (inNewsDeferred.await() + intlNewsDeferred.await())
            .distinctBy { it.name.lowercase().replace(NON_ALNUM_REGEX, "") to it.streamUrl }
    }
}
