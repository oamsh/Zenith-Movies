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
    val enableVidLinkFallback: Boolean = true,
    val enableVidFastFallback: Boolean = true,
    val enableAutoUpdateCheck: Boolean = true,
    val showHeroPlayButton: Boolean = true,
    val showTop10Badges: Boolean = true,
    val showSearchBar: Boolean = true,
    val showDownloadsTab: Boolean = true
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
    val features: RemoteFeatureFlags = RemoteFeatureFlags()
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
            enableVidLinkFallback = featObj?.get("enableVidLinkFallback")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            enableVidFastFallback = featObj?.get("enableVidFastFallback")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            enableAutoUpdateCheck = featObj?.get("enableAutoUpdateCheck")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            showHeroPlayButton = featObj?.get("showHeroPlayButton")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            showTop10Badges = featObj?.get("showTop10Badges")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            showSearchBar = featObj?.get("showSearchBar")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            showDownloadsTab = featObj?.get("showDownloadsTab")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true
        )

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
                features = flags
            )
        )
    }
}
