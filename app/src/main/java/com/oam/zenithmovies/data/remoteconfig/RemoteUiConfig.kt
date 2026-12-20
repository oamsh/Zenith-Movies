package com.oam.zenithmovies.data.remoteconfig

import androidx.compose.ui.graphics.Color
import com.google.gson.JsonParser
import com.oam.zenithmovies.data.api.HeroBannerItem
import com.oam.zenithmovies.data.update.UpdateManifestParser

/**
 * Strongly typed declarative remote configuration fetched from `remote-config.json`.
 * Never executes remote code; only toggles, orders, labels, colours, and banners supported natively.
 */
data class RemotePromoBanner(
    val enabled: Boolean = false,
    val title: String = "",
    val message: String = "",
    val ctaLabel: String = "",
    val tmdbId: Int? = null,
    val isTv: Boolean = false,
    val accentHex: String? = null
)

data class RemoteFeaturedBannerOverride(
    val id: Int,
    val title: String,
    val overview: String = "",
    val backdropUrl: String,
    val isTv: Boolean = false,
    val releaseDate: String = "",
    val badgeText: String = "FEATURED"
) {
    fun toHeroBannerItem(): HeroBannerItem = HeroBannerItem(
        id = id,
        title = title,
        overview = overview,
        posterPath = backdropUrl,
        backdropPath = backdropUrl,
        logoUrl = null,
        releaseDate = releaseDate.ifBlank { null },
        voteAverage = 0.0,
        status = "Released",
        isTv = isTv
    )
}

data class RemoteCustomCategoryConfig(
    val id: String,
    val title: String,
    val genreId: Int,
    val isTv: Boolean = false
)

data class RemoteFeatureFlags(
    val enableMovieBoxFallback: Boolean = true,
    val enableVidyFallback: Boolean = true,
    val enableVidLinkFallback: Boolean = true,
    val enableVidFastFallback: Boolean = true,
    val enableAutoUpdateCheck: Boolean = true,
    val showHeroPlayButton: Boolean = true,
    val showTop10Badges: Boolean = true,
    val showSearchBar: Boolean = true,
    val showDownloadsTab: Boolean = true
)

data class RemoteDefaultServersConfig(
    val providerUrls: Map<String, String> = emptyMap(),
    val vegaMirrors: List<String> = emptyList(),
    val driveMirrors: List<String> = emptyList(),
    val vidyAllowedHosts: List<String> = emptyList(),
    val vidLinkAllowedHosts: List<String> = emptyList(),
    val vidFastAllowedHosts: List<String> = emptyList(),
    val registryFallbackUrl: String? = null,
    val disabledProviders: Set<String> = emptySet()
)

data class RemoteOttServersConfig(
    val baseUrlOverride: String? = null,
    val forceBaseUrlOverride: Boolean = false,
    val defaultBaseUrlFallback: String? = null,
    val newTvBaseOverride: String? = null,
    val forceNewTvBaseOverride: Boolean = false,
    val discoveryDomains: List<String> = emptyList(),
    val userAgent: String? = null,
    val extNameCookie: String? = null,
    val pvExtraOrigin: String? = null,
    val pvPlaylistOrigin: String? = null,
    val disabledProviders: Set<String> = emptySet()
)

data class RemoteServersConfig(
    val defaultMode: RemoteDefaultServersConfig = RemoteDefaultServersConfig(),
    val ottMode: RemoteOttServersConfig = RemoteOttServersConfig()
)

data class RemoteUiConfig(
    val schemaVersion: Int = 1,
    val configVersion: Int = 1,
    val minAppVersionCode: Int = 1,
    val maxAppVersionCode: Int? = null,
    val accentColorHex: String = "#E50914",
    val secondaryAccentHex: String = "#FF4B5C",
    val sectionOrder: List<String> = DEFAULT_SECTION_ORDER,
    val visibleSections: Map<String, Boolean> = emptyMap(),
    val categoryTitles: Map<String, String> = DEFAULT_CATEGORY_TITLES,
    val uiLabels: Map<String, String> = DEFAULT_UI_LABELS,
    val promoBanner: RemotePromoBanner = RemotePromoBanner(),
    val featuredBanners: List<RemoteFeaturedBannerOverride> = emptyList(),
    val replaceHeroWithRemoteBanners: Boolean = false,
    val customCategories: List<RemoteCustomCategoryConfig> = emptyList(),
    val features: RemoteFeatureFlags = RemoteFeatureFlags(),
    val servers: RemoteServersConfig = RemoteServersConfig()
) {
    fun isSectionVisible(sectionId: String): Boolean = visibleSections[sectionId] ?: true

    fun categoryTitle(sectionId: String, fallback: String): String =
        categoryTitles[sectionId]?.takeIf { it.isNotBlank() } ?: fallback

    fun label(key: String, fallback: String): String =
        uiLabels[key]?.takeIf { it.isNotBlank() } ?: fallback

    fun resolvedAccentColor(defaultColor: Color = Color(0xFFE50914)): Color =
        parseSafeHexColor(accentColorHex) ?: defaultColor

    fun resolvedSecondaryAccentColor(defaultColor: Color = Color(0xFFFF4B5C)): Color =
        parseSafeHexColor(secondaryAccentHex) ?: defaultColor

    companion object {
        const val SECTION_HERO = "hero"
        const val SECTION_TRENDING = "trending"
        const val SECTION_CONTINUE_WATCHING = "continue_watching"
        const val SECTION_POPULAR = "popular"

        val DEFAULT_SECTION_ORDER = listOf(
            SECTION_HERO,
            SECTION_TRENDING,
            SECTION_CONTINUE_WATCHING,
            SECTION_POPULAR,
            "genre_28",
            "genre_27",
            "genre_878",
            "genre_53",
            "genre_35",
            "genre_10749",
            "genre_12",
            "genre_16",
            "genre_18",
            "genre_9648"
        )

        val DEFAULT_CATEGORY_TITLES = mapOf(
            SECTION_TRENDING to "Trending Now",
            SECTION_POPULAR to "Popular",
            "genre_28" to "Action",
            "genre_27" to "Horror & Suspense",
            "genre_878" to "Science Fiction",
            "genre_53" to "Thrillers & Crime",
            "genre_35" to "Comedy & Laughs",
            "genre_10749" to "Romance & Drama",
            "genre_12" to "Action & Adventure",
            "genre_16" to "Animation & Anime",
            "genre_18" to "Critically Acclaimed Drama",
            "genre_9648" to "Mystery & Whodunit"
        )

        val DEFAULT_UI_LABELS = mapOf(
            "search_hint" to "Search movies, TV series, genres, artist...",
            "see_all_action" to "See All",
            "hero_watch_now" to "Watch Now"
        )

        private val HEX_COLOR_REGEX = Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")

        fun parseSafeHexColor(rawHex: String?): Color? {
            val cleaned = rawHex?.trim() ?: return null
            if (!HEX_COLOR_REGEX.matches(cleaned)) return null
            return runCatching {
                val hex = cleaned.removePrefix("#")
                val argbLong = if (hex.length == 6) {
                    java.lang.Long.parseLong("FF$hex", 16)
                } else {
                    java.lang.Long.parseLong(hex, 16)
                }
                Color(argbLong.toInt())
            }.getOrNull()
        }
    }
}

sealed class RemoteConfigParseResult {
    data class Valid(val config: RemoteUiConfig) : RemoteConfigParseResult()
    data class Invalid(val reason: String) : RemoteConfigParseResult()
}

/**
 * Validates and sanitizes raw `remote-config.json` payloads before applying them.
 */
object RemoteUiConfigParser {

    private const val MAX_JSON_CHARS = 256 * 1024

    fun parseAndValidate(
        rawJson: String,
        installedVersionCode: Int
    ): RemoteConfigParseResult {
        if (rawJson.isBlank() || rawJson.length > MAX_JSON_CHARS) {
            return RemoteConfigParseResult.Invalid("Empty or oversized remote config payload")
        }

        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull()
            ?: return RemoteConfigParseResult.Invalid("Malformed remote config JSON")

        val schemaVersion = root.get("schemaVersion")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1
        if (schemaVersion != 1) {
            return RemoteConfigParseResult.Invalid("Unsupported remote config schemaVersion=$schemaVersion")
        }

        val minAppCode = root.get("minAppVersionCode")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1
        val maxAppCode = root.get("maxAppVersionCode")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt
        if (installedVersionCode < minAppCode || (maxAppCode != null && installedVersionCode > maxAppCode)) {
            return RemoteConfigParseResult.Invalid(
                "Remote config not targeted at app versionCode=$installedVersionCode"
            )
        }

        val configVersion = root.get("configVersion")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1
        val themeObj = root.getAsJsonObject("theme")
        val rawAccent = themeObj?.get("accentColorHex")?.takeIf { it.isJsonPrimitive }?.asString
            ?: root.get("accentColorHex")?.takeIf { it.isJsonPrimitive }?.asString
        val rawSecondary = themeObj?.get("secondaryAccentHex")?.takeIf { it.isJsonPrimitive }?.asString
            ?: root.get("secondaryAccentHex")?.takeIf { it.isJsonPrimitive }?.asString

        val safeAccent = if (RemoteUiConfig.parseSafeHexColor(rawAccent) != null) rawAccent!!.trim() else "#E50914"
        val safeSecondary = if (RemoteUiConfig.parseSafeHexColor(rawSecondary) != null) rawSecondary!!.trim() else "#FF4B5C"

        val parsedOrder = root.getAsJsonArray("sectionOrder")
            ?.mapNotNull { it.takeIf { el -> el.isJsonPrimitive }?.asString?.trim()?.takeIf { s -> s.isNotBlank() } }
            ?.distinct()
            ?.takeIf { it.isNotEmpty() }
            ?: RemoteUiConfig.DEFAULT_SECTION_ORDER

        val visibleMap = linkedMapOf<String, Boolean>()
        root.getAsJsonObject("visibleSections")?.entrySet()?.forEach { (k, v) ->
            if (k.isNotBlank() && v.isJsonPrimitive) {
                visibleMap[k.trim()] = v.asBoolean
            }
        }

        val titlesMap = LinkedHashMap(RemoteUiConfig.DEFAULT_CATEGORY_TITLES)
        root.getAsJsonObject("categoryTitles")?.entrySet()?.forEach { (k, v) ->
            if (k.isNotBlank() && v.isJsonPrimitive) {
                val txt = v.asString.trim().take(60)
                if (txt.isNotBlank()) titlesMap[k.trim()] = txt
            }
        }

        val labelsMap = LinkedHashMap(RemoteUiConfig.DEFAULT_UI_LABELS)
        root.getAsJsonObject("uiLabels")?.entrySet()?.forEach { (k, v) ->
            if (k.isNotBlank() && v.isJsonPrimitive) {
                val txt = v.asString.trim().take(120)
                if (txt.isNotBlank()) labelsMap[k.trim()] = txt
            }
        }

        val promoObj = root.getAsJsonObject("promoBanner")
        val promoAccentRaw = promoObj?.get("accentHex")?.takeIf { it.isJsonPrimitive }?.asString
        val promo = if (promoObj != null) {
            RemotePromoBanner(
                enabled = promoObj.get("enabled")?.takeIf { it.isJsonPrimitive }?.asBoolean == true,
                title = promoObj.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.take(80).orEmpty(),
                message = promoObj.get("message")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.take(240).orEmpty(),
                ctaLabel = promoObj.get("ctaLabel")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.take(40).orEmpty(),
                tmdbId = promoObj.get("tmdbId")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt,
                isTv = promoObj.get("isTv")?.takeIf { it.isJsonPrimitive }?.asBoolean == true,
                accentHex = if (RemoteUiConfig.parseSafeHexColor(promoAccentRaw) != null) promoAccentRaw!!.trim() else null
            )
        } else {
            RemotePromoBanner()
        }

        val featuredList = mutableListOf<RemoteFeaturedBannerOverride>()
        root.getAsJsonArray("featuredBanners")?.forEach { elem ->
            val obj = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val id = obj.get("id")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt ?: return@forEach
            val title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val backdrop = obj.get("backdropUrl")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            if (id > 0 && title.isNotBlank() && UpdateManifestParser.isValidHttpsUrl(backdrop)) {
                featuredList.add(
                    RemoteFeaturedBannerOverride(
                        id = id,
                        title = title.take(100),
                        overview = obj.get("overview")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.take(300).orEmpty(),
                        backdropUrl = backdrop,
                        isTv = obj.get("isTv")?.takeIf { it.isJsonPrimitive }?.asBoolean == true,
                        releaseDate = obj.get("releaseDate")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.take(20).orEmpty(),
                        badgeText = obj.get("badgeText")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.take(24).orEmpty().ifBlank { "FEATURED" }
                    )
                )
            }
        }

        val customCategories = mutableListOf<RemoteCustomCategoryConfig>()
        root.getAsJsonArray("customCategories")?.forEach { elem ->
            val obj = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val id = obj.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val genreId = obj.get("genreId")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt ?: 0
            if (id.isNotBlank() && title.isNotBlank() && genreId > 0) {
                customCategories.add(
                    RemoteCustomCategoryConfig(
                        id = id,
                        title = title.take(60),
                        genreId = genreId,
                        isTv = obj.get("isTv")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
                    )
                )
            }
        }

        val replaceHero = root.get("replaceHeroWithRemoteBanners")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
        val featObj = root.getAsJsonObject("features")
        val flags = RemoteFeatureFlags(
            enableMovieBoxFallback = featObj?.get("enableMovieBoxFallback")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            enableVidyFallback = featObj?.get("enableVidyFallback")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            enableVidLinkFallback = featObj?.get("enableVidLinkFallback")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            enableVidFastFallback = featObj?.get("enableVidFastFallback")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            enableAutoUpdateCheck = featObj?.get("enableAutoUpdateCheck")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            showHeroPlayButton = featObj?.get("showHeroPlayButton")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            showTop10Badges = featObj?.get("showTop10Badges")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            showSearchBar = featObj?.get("showSearchBar")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            showDownloadsTab = featObj?.get("showDownloadsTab")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true
        )

        val serversConfig = parseServersConfig(root.getAsJsonObject("servers"))

        return RemoteConfigParseResult.Valid(
            RemoteUiConfig(
                schemaVersion = schemaVersion,
                configVersion = configVersion,
                minAppVersionCode = minAppCode,
                maxAppVersionCode = maxAppCode,
                accentColorHex = safeAccent,
                secondaryAccentHex = safeSecondary,
                sectionOrder = parsedOrder,
                visibleSections = visibleMap,
                categoryTitles = titlesMap,
                uiLabels = labelsMap,
                promoBanner = promo,
                featuredBanners = featuredList,
                replaceHeroWithRemoteBanners = replaceHero,
                customCategories = customCategories,
                features = flags,
                servers = serversConfig
            )
        )
    }

    private val HOST_REGEX = Regex("^[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?$")

    private fun safeHttpsUrl(raw: String?): String? {
        val cleaned = raw?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: return null
        return cleaned.takeIf { UpdateManifestParser.isValidHttpsUrl(it) }
    }

    private fun safeHttpsUrlList(arr: com.google.gson.JsonArray?): List<String> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { elem ->
            elem.takeIf { it.isJsonPrimitive }?.asString?.let { safeHttpsUrl(it) }
        }.distinct()
    }

    private fun safeHostList(arr: com.google.gson.JsonArray?): List<String> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { elem ->
            val raw = elem.takeIf { it.isJsonPrimitive }?.asString?.trim()?.lowercase().orEmpty()
            val cleaned = raw.removePrefix("https://").removePrefix("http://").substringBefore("/").substringBefore(":")
            cleaned.takeIf { it.isNotBlank() && HOST_REGEX.matches(it) }
        }.distinct()
    }

    private fun parseDisabledProviders(arr: com.google.gson.JsonArray?): Set<String> {
        if (arr == null) return emptySet()
        return arr.mapNotNull { elem ->
            elem.takeIf { it.isJsonPrimitive }?.asString?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        }.toSet()
    }

    private fun parseServersConfig(serversObj: com.google.gson.JsonObject?): RemoteServersConfig {
        if (serversObj == null) return RemoteServersConfig()
        val defObj = serversObj.getAsJsonObject("defaultMode")
        val ottObj = serversObj.getAsJsonObject("ottMode")

        val providerUrls = linkedMapOf<String, String>()
        defObj?.getAsJsonObject("providerUrls")?.entrySet()?.forEach { (k, v) ->
            if (k.isNotBlank() && v.isJsonPrimitive) {
                safeHttpsUrl(v.asString)?.let { validUrl ->
                    providerUrls[k.trim()] = validUrl
                }
            }
        }
        val defaultMode = RemoteDefaultServersConfig(
            providerUrls = providerUrls,
            vegaMirrors = safeHttpsUrlList(defObj?.getAsJsonArray("vegaMirrors")),
            driveMirrors = safeHttpsUrlList(defObj?.getAsJsonArray("driveMirrors")),
            vidyAllowedHosts = safeHostList(defObj?.getAsJsonArray("vidyAllowedHosts")),
            vidLinkAllowedHosts = safeHostList(defObj?.getAsJsonArray("vidLinkAllowedHosts")),
            vidFastAllowedHosts = safeHostList(defObj?.getAsJsonArray("vidFastAllowedHosts")),
            registryFallbackUrl = safeHttpsUrl(
                defObj?.get("registryFallbackUrl")?.takeIf { it.isJsonPrimitive }?.asString
            ),
            disabledProviders = parseDisabledProviders(defObj?.getAsJsonArray("disabledProviders"))
        )

        val rawUa = ottObj?.get("userAgent")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
            ?.takeIf { it.isNotBlank() && it.length <= 512 && !it.contains('\n') && !it.contains('\r') }
        val rawExtCookie = ottObj?.get("extNameCookie")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
            ?.takeIf { it.startsWith("ext_name=") && it.length <= 160 && !it.contains(';') }

        val ottMode = RemoteOttServersConfig(
            baseUrlOverride = safeHttpsUrl(
                ottObj?.get("baseUrlOverride")?.takeIf { it.isJsonPrimitive }?.asString
            ),
            forceBaseUrlOverride = ottObj?.get("forceBaseUrlOverride")?.takeIf { it.isJsonPrimitive }?.asBoolean == true,
            defaultBaseUrlFallback = safeHttpsUrl(
                ottObj?.get("defaultBaseUrlFallback")?.takeIf { it.isJsonPrimitive }?.asString
            ),
            newTvBaseOverride = safeHttpsUrl(
                ottObj?.get("newTvBaseOverride")?.takeIf { it.isJsonPrimitive }?.asString
            ),
            forceNewTvBaseOverride = ottObj?.get("forceNewTvBaseOverride")?.takeIf { it.isJsonPrimitive }?.asBoolean == true,
            discoveryDomains = safeHttpsUrlList(ottObj?.getAsJsonArray("discoveryDomains")),
            userAgent = rawUa,
            extNameCookie = rawExtCookie,
            pvExtraOrigin = safeHttpsUrl(
                ottObj?.get("pvExtraOrigin")?.takeIf { it.isJsonPrimitive }?.asString
            ),
            pvPlaylistOrigin = safeHttpsUrl(
                ottObj?.get("pvPlaylistOrigin")?.takeIf { it.isJsonPrimitive }?.asString
            ),
            disabledProviders = parseDisabledProviders(ottObj?.getAsJsonArray("disabledProviders"))
        )

        return RemoteServersConfig(
            defaultMode = defaultMode,
            ottMode = ottMode
        )
    }
}
