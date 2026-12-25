package com.oam.zenithmovies.data.provider.vega

import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.oam.zenithmovies.data.provider.OttMirrorClient
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import com.oam.zenithmovies.streaming.player.AudioLanguageDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class VegaCatalogSection(
    val title: String,
    val filter: String
)

data class VegaPost(
    val title: String,
    val link: String,
    val imageUrl: String,
    val providerId: String,
    val tag: String? = null,
    val durationText: String? = null,
    val backdropUrl: String? = null
)

data class VegaDirectLink(
    val title: String,
    val link: String,
    val type: String = "movie"
)

data class VegaLinkGroup(
    val title: String,
    val quality: String = "",
    val episodesLink: String = "",
    val directLinks: List<VegaDirectLink> = emptyList()
)

data class VegaEpisode(
    val id: String = "",
    val title: String,
    val link: String,
    val description: String = "",
    val imageUrl: String = ""
)

data class VegaMetaInfo(
    val providerId: String,
    val link: String,
    val title: String,
    val posterUrl: String,
    val backdropUrl: String,
    val logoUrl: String,
    val synopsis: String,
    val imdbId: String,
    val tmdbId: Int?,
    val type: String,
    val tags: List<String>,
    val cast: List<String>,
    val rating: String,
    val linkList: List<VegaLinkGroup>
) {
    val isTv: Boolean
        get() = type.equals("series", ignoreCase = true) ||
            type.equals("tv", ignoreCase = true) ||
            linkList.any { it.episodesLink.isNotBlank() }
}

data class VegaHomeRow(
    val title: String,
    val filter: String,
    val posts: List<VegaPost> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

/**
 * Kotlin repository interfacing with Vega's compiled provider modules via [VegaProviderSandbox].
 * Supports catalog discovery, genre browsing, paginated posts, strict provider-only search,
 * metadata, episode lists, and stream extraction across all enabled Vega providers.
 */
object VegaProviderRepository {

    private const val TAG = "VegaProviderRepository"

    private val catalogCache = ConcurrentHashMap<String, List<VegaCatalogSection>>()
    private val genresCache = ConcurrentHashMap<String, List<VegaCatalogSection>>()
    private val homeRowsCache = ConcurrentHashMap<String, List<VegaHomeRow>>()

    internal var sandboxInvokerOverrideForTest:
        (suspend (providerId: String, moduleName: String, exportName: String?, args: Map<String, Any?>) -> JsonElement?)? = null

    internal fun resetForTest() {
        sandboxInvokerOverrideForTest = null
        catalogCache.clear()
        genresCache.clear()
        homeRowsCache.clear()
    }

    private suspend fun invoke(
        providerId: String,
        moduleName: String,
        exportName: String? = null,
        args: Map<String, Any?> = emptyMap()
    ): JsonElement? {
        sandboxInvokerOverrideForTest?.let { override ->
            return override(providerId, moduleName, exportName, args)
        }
        return VegaProviderSandbox.invokeModule(
            providerValue = providerId,
            moduleName = moduleName,
            exportName = exportName,
            args = args
        )
    }

    fun getCachedHomeRows(providerId: String): List<VegaHomeRow>? = homeRowsCache[providerId]

    fun saveCachedHomeRows(providerId: String, rows: List<VegaHomeRow>) {
        if (rows.any { it.posts.isNotEmpty() }) {
            homeRowsCache[providerId] = rows
        }
    }

    fun clearCachesForProvider(providerId: String) {
        catalogCache.remove(providerId)
        genresCache.remove(providerId)
        homeRowsCache.remove(providerId)
    }

    suspend fun getCatalogAndGenres(
        providerId: String,
        forceRefresh: Boolean = false
    ): Pair<List<VegaCatalogSection>, List<VegaCatalogSection>> = withContext(Dispatchers.IO) {
        if (sandboxInvokerOverrideForTest == null) {
            if (providerId == CatalogProviderManager.OTT_COMBINED) {
                val sections = OttMirrorClient.getCombinedBrowseSections(OttMirrorClient.OttSurface.HOME)
                return@withContext sections to emptyList()
            }
            OttMirrorClient.OttProvider.fromId(providerId)?.let { ott ->
                val sections = OttMirrorClient.getCombinedBrowseSections(OttMirrorClient.OttSurface.HOME, filterProvider = ott)
                return@withContext sections to emptyList()
            }
        }
        if (!forceRefresh) {
            val c = catalogCache[providerId]
            val g = genresCache[providerId]
            if (c != null && g != null) return@withContext c to g
        }
        val res = invoke(providerId, "catalog", exportName = null)?.takeIf { it.isJsonObject }?.asJsonObject
        val catalog = parseCatalogArray(res?.get("catalog"))
        val genres = parseCatalogArray(res?.get("genres"))
        catalogCache[providerId] = catalog
        genresCache[providerId] = genres
        catalog to genres
    }

    suspend fun getCatalog(providerId: String): List<VegaCatalogSection> =
        getCatalogAndGenres(providerId).first

    suspend fun getGenres(providerId: String): List<VegaCatalogSection> =
        getCatalogAndGenres(providerId).second

    suspend fun getPosts(
        providerId: String,
        filter: String,
        page: Int = 1
    ): List<VegaPost> = withContext(Dispatchers.IO) {
        if (sandboxInvokerOverrideForTest == null) {
            if (providerId == CatalogProviderManager.OTT_COMBINED) {
                return@withContext OttMirrorClient.getCombinedBrowsePage(
                    filter = filter,
                    page = page
                ).posts
            }
            OttMirrorClient.OttProvider.fromId(providerId)?.let { ott ->
                return@withContext if (filter.startsWith("OTT")) {
                    OttMirrorClient.getCombinedBrowsePage(filter = filter, page = page).posts
                } else {
                    val rows = OttMirrorClient.fetchSurfaceTrays(ott, OttMirrorClient.OttSurface.HOME)
                    val matchedPosts = rows.firstOrNull { it.title.equals(filter, ignoreCase = true) }?.posts
                        ?: rows.firstOrNull()?.posts.orEmpty()
                    val sliced = OttMirrorClient.slicePagedPool(matchedPosts, page)
                    OttMirrorClient.resolveMissingPostMetadata(sliced.posts)
                }
            }
        }
        val elem = invoke(
            providerId = providerId,
            moduleName = "posts",
            exportName = "getPosts",
            args = mapOf(
                "filter" to filter,
                "page" to page.coerceAtLeast(1),
                "providerValue" to providerId
            )
        )
        parsePostsArray(elem, providerId)
    }

    suspend fun searchPosts(
        providerId: String,
        query: String,
        page: Int = 1
    ): List<VegaPost> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        if (sandboxInvokerOverrideForTest == null) {
            if (providerId == CatalogProviderManager.OTT_COMBINED) {
                return@withContext if (page > 1) emptyList() else OttMirrorClient.searchCombinedPosts(query)
            }
            OttMirrorClient.OttProvider.fromId(providerId)?.let { ott ->
                return@withContext if (page > 1) emptyList() else OttMirrorClient.searchPosts(ott, query)
            }
        }
        val elem = invoke(
            providerId = providerId,
            moduleName = "posts",
            exportName = "getSearchPosts",
            args = mapOf(
                "searchQuery" to query.trim(),
                "page" to page.coerceAtLeast(1),
                "providerValue" to providerId
            )
        )
        parsePostsArray(elem, providerId)
    }

    fun getCachedMeta(
        providerId: String,
        link: String
    ): VegaMetaInfo? {
        if (sandboxInvokerOverrideForTest == null) {
            OttMirrorClient.OttProvider.fromId(providerId)?.let { ott ->
                return OttMirrorClient.getCachedMeta(ott, link)
            }
        }
        return null
    }

    suspend fun getMetaFast(
        providerId: String,
        link: String
    ): VegaMetaInfo? = withContext(Dispatchers.IO) {
        if (sandboxInvokerOverrideForTest == null) {
            OttMirrorClient.OttProvider.fromId(providerId)?.let { ott ->
                return@withContext OttMirrorClient.getMeta(ott, link, resolveTmdbArtwork = false)
            }
        }
        getMeta(providerId, link)
    }

    suspend fun enrichMetaArtwork(
        providerId: String,
        meta: VegaMetaInfo
    ): VegaMetaInfo = withContext(Dispatchers.IO) {
        if (sandboxInvokerOverrideForTest == null) {
            OttMirrorClient.OttProvider.fromId(providerId)?.let { ott ->
                return@withContext OttMirrorClient.enrichMetaArtwork(ott, meta)
            }
        }
        meta
    }

    suspend fun getTmdbFallbackMeta(
        providerId: String,
        link: String,
        titleHint: String = "",
        posterHint: String = ""
    ): VegaMetaInfo? = withContext(Dispatchers.IO) {
        if (sandboxInvokerOverrideForTest == null) {
            OttMirrorClient.OttProvider.fromId(providerId)?.let { ott ->
                return@withContext OttMirrorClient.buildInstantTmdbFallbackMeta(
                    provider = ott,
                    postLink = link,
                    titleHint = titleHint,
                    posterHint = posterHint
                )
            }
        }
        null
    }

    suspend fun getMeta(
        providerId: String,
        link: String
    ): VegaMetaInfo? = withContext(Dispatchers.IO) {
        if (sandboxInvokerOverrideForTest == null) {
            OttMirrorClient.OttProvider.fromId(providerId)?.let { ott ->
                return@withContext OttMirrorClient.getMeta(ott, link)
            }
        }
        val elem = invoke(
            providerId = providerId,
            moduleName = "meta",
            exportName = "getMeta",
            args = mapOf(
                "link" to link,
                "provider" to providerId
            )
        )
        parseMetaObject(elem, providerId, link)
    }

    suspend fun getEpisodes(
        providerId: String,
        episodesLink: String
    ): List<VegaEpisode> = withContext(Dispatchers.IO) {
        if (episodesLink.isBlank()) return@withContext emptyList()
        if (sandboxInvokerOverrideForTest == null) {
            OttMirrorClient.OttProvider.fromId(providerId)?.let { ott ->
                return@withContext OttMirrorClient.getEpisodes(ott, episodesLink)
            }
        }
        if (sandboxInvokerOverrideForTest == null && !VegaProviderSandbox.hasModule(providerId, "episodes")) {
            return@withContext emptyList()
        }
        val elem = invoke(
            providerId = providerId,
            moduleName = "episodes",
            exportName = "getEpisodes",
            args = mapOf("url" to episodesLink)
        )
        parseEpisodesArray(elem)
    }

    suspend fun getStreamsFast(
        providerId: String,
        link: String,
        type: String = "movie",
        fallbackTitle: String = "",
        maxHandshakeWaitMs: Long = 4_500L
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (sandboxInvokerOverrideForTest == null) {
            OttMirrorClient.OttProvider.fromId(providerId)?.let { ott ->
                return@withContext OttMirrorClient.getStreams(
                    provider = ott,
                    link = link,
                    fallbackTitle = fallbackTitle,
                    maxHandshakeWaitMs = maxHandshakeWaitMs
                )
            }
        }
        getStreams(
            providerId = providerId,
            link = link,
            type = type,
            fallbackTitle = fallbackTitle
        )
    }

    suspend fun getStreams(
        providerId: String,
        link: String,
        type: String = "movie",
        fallbackTitle: String = ""
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (sandboxInvokerOverrideForTest == null) {
            OttMirrorClient.OttProvider.fromId(providerId)?.let { ott ->
                return@withContext OttMirrorClient.getStreams(ott, link, fallbackTitle)
            }
        }
        val elem = invoke(
            providerId = providerId,
            moduleName = "stream",
            exportName = "getStream",
            args = mapOf(
                "link" to link,
                "type" to type,
                "isDownload" to false
            )
        )
        val providerDisplayName = CatalogProviderManager.getProviderInfo(providerId)?.displayName ?: providerId
        parseStreamsArray(elem, providerId, providerDisplayName, fallbackTitle).map { item ->
            if (sandboxInvokerOverrideForTest == null &&
                item.url.startsWith("http", ignoreCase = true) &&
                item.headers.keys.none { it.equals("cookie", ignoreCase = true) }
            ) {
                val jarCookie = VegaProviderSandbox.getCookieHeaderForUrl(providerId, item.url)
                if (!jarCookie.isNullOrBlank()) {
                    item.copy(headers = item.headers + ("Cookie" to jarCookie))
                } else {
                    item
                }
            } else {
                item
            }
        }
    }

    internal fun normalizeUrl(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return when {
            trimmed.startsWith("//") -> "https:$trimmed"
            else -> trimmed
        }
    }

    internal fun parseCatalogArray(elem: JsonElement?): List<VegaCatalogSection> {
        val arr = elem?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val list = ArrayList<VegaCatalogSection>(arr.size())
        for (item in arr) {
            if (!item.isJsonObject) continue
            val obj = item.asJsonObject
            val title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val filter = obj.get("filter")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            if (title.isNotBlank()) {
                list.add(VegaCatalogSection(title = title, filter = filter))
            }
        }
        return list
    }

    internal fun parsePostsArray(elem: JsonElement?, providerId: String): List<VegaPost> {
        val arr = elem?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val list = ArrayList<VegaPost>(arr.size())
        val seenLinks = HashSet<String>()
        for (item in arr) {
            if (!item.isJsonObject) continue
            val obj = item.asJsonObject
            val title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val link = obj.get("link")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val image = normalizeUrl(obj.get("image")?.takeIf { it.isJsonPrimitive }?.asString)
            val cornerTag = obj.get("cornerTag")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
            val tag = obj.get("tag")?.takeIf { it.isJsonPrimitive }?.asString?.trim() ?: cornerTag
            if (title.isBlank() || link.isBlank() || !seenLinks.add(link)) continue
            list.add(
                VegaPost(
                    title = title,
                    link = link,
                    imageUrl = image,
                    providerId = providerId,
                    tag = tag?.takeIf { it.isNotBlank() },
                    durationText = cornerTag?.takeIf { it.isNotBlank() }
                )
            )
        }
        return list
    }

    internal fun parseMetaObject(
        elem: JsonElement?,
        providerId: String,
        sourceLink: String
    ): VegaMetaInfo? {
        val obj = elem?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        val image = normalizeUrl(obj.get("image")?.takeIf { it.isJsonPrimitive }?.asString)
        val poster = normalizeUrl(obj.get("poster")?.takeIf { it.isJsonPrimitive }?.asString).ifBlank { image }
        val backdrop = image.ifBlank { poster }
        val logo = normalizeUrl(obj.get("logo")?.takeIf { it.isJsonPrimitive }?.asString)
        val synopsis = obj.get("synopsis")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        val imdbId = obj.get("imdbId")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        val tmdbId = obj.get("tmdbId")?.takeIf { it.isJsonPrimitive }?.let { prim ->
            runCatching { prim.asString.trim().toIntOrNull() }.getOrNull()
        }
        val type = obj.get("type")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty().ifBlank { "movie" }
        val rating = obj.get("rating")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()

        val tags = obj.get("tags")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { it.takeIf { p -> p.isJsonPrimitive }?.asString?.trim()?.takeIf { s -> s.isNotBlank() } }
            ?: emptyList()
        val cast = obj.get("cast")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { it.takeIf { p -> p.isJsonPrimitive }?.asString?.trim()?.takeIf { s -> s.isNotBlank() } }
            ?: emptyList()

        val linkList = mutableListOf<VegaLinkGroup>()
        obj.get("linkList")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { groupElem ->
            if (!groupElem.isJsonObject) return@forEach
            val g = groupElem.asJsonObject
            val gTitle = g.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty().ifBlank { "Watch" }
            val gQuality = g.get("quality")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val episodesLink = g.get("episodesLink")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val directLinks = mutableListOf<VegaDirectLink>()
            g.get("directLinks")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { dlElem ->
                if (!dlElem.isJsonObject) return@forEach
                val dl = dlElem.asJsonObject
                val dlLink = dl.get("link")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                if (dlLink.isBlank()) return@forEach
                val dlTitle = dl.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty().ifBlank { gTitle }
                val dlType = dl.get("type")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty().ifBlank { type }
                directLinks.add(VegaDirectLink(title = dlTitle, link = dlLink, type = dlType))
            }
            if (episodesLink.isNotBlank() || directLinks.isNotEmpty()) {
                linkList.add(
                    VegaLinkGroup(
                        title = gTitle,
                        quality = gQuality,
                        episodesLink = episodesLink,
                        directLinks = directLinks
                    )
                )
            }
        }

        return VegaMetaInfo(
            providerId = providerId,
            link = sourceLink,
            title = title.ifBlank { "Untitled" },
            posterUrl = poster,
            backdropUrl = backdrop,
            logoUrl = logo,
            synopsis = synopsis,
            imdbId = imdbId,
            tmdbId = tmdbId,
            type = type,
            tags = tags,
            cast = cast,
            rating = rating,
            linkList = linkList
        )
    }

    internal fun parseEpisodesArray(elem: JsonElement?): List<VegaEpisode> {
        val arr = elem?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val list = ArrayList<VegaEpisode>(arr.size())
        for (item in arr) {
            if (!item.isJsonObject) continue
            val obj = item.asJsonObject
            val title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val link = obj.get("link")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            if (link.isBlank()) continue
            val id = obj.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val desc = obj.get("description")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val img = normalizeUrl(obj.get("image")?.takeIf { it.isJsonPrimitive }?.asString)
            list.add(
                VegaEpisode(
                    id = id,
                    title = title.ifBlank { "Episode ${list.size + 1}" },
                    link = link,
                    description = desc,
                    imageUrl = img
                )
            )
        }
        return list
    }

    internal fun parseStreamsArray(
        elem: JsonElement?,
        providerId: String,
        providerName: String,
        fallbackTitle: String
    ): List<StreamItem> {
        val arr = elem?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val list = ArrayList<StreamItem>(arr.size())
        for (item in arr) {
            if (!item.isJsonObject) continue
            val obj = item.asJsonObject
            val rawLink = obj.get("link")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            if (rawLink.isBlank()) continue
            val server = obj.get("server")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty().ifBlank { providerName }
            val rawType = obj.get("type")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.lowercase().orEmpty()
            val rawQuality = obj.get("quality")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()

            val headersMap = LinkedHashMap<String, String>()
            obj.get("headers")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (k, v) ->
                if (v.isJsonPrimitive && !v.asString.isNullOrBlank()) {
                    headersMap[k] = v.asString
                }
            }
            val streamCookie = obj.get("cookie")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotBlank() }
            val stripDefaultReferer = obj.get("stripDefaultReferer")?.takeIf { it.isJsonPrimitive }?.asBoolean == true

            val subtitles = mutableListOf<SubtitleItem>()
            obj.get("subtitles")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { subElem ->
                if (!subElem.isJsonObject) return@forEach
                val subObj = subElem.asJsonObject
                val uri = normalizeUrl(subObj.get("uri")?.takeIf { it.isJsonPrimitive }?.asString)
                if (uri.isBlank()) return@forEach
                val subTitle = subObj.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty().ifBlank { "Subtitle" }
                val lang = subObj.get("language")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty().ifBlank { "und" }
                val subType = subObj.get("type")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    .ifBlank { if (uri.contains(".vtt", true)) "text/vtt" else "application/x-subrip" }
                subtitles.add(
                    SubtitleItem(
                        url = uri,
                        language = lang,
                        label = subTitle,
                        mimeType = subType,
                        source = SubtitleSource.SERVER
                    )
                )
            }

            val (mediaType, mimeType) = when {
                rawType == "m3u8" || rawType == "hls" || rawLink.contains(".m3u8", ignoreCase = true) ->
                    StreamMediaType.HLS to "application/vnd.apple.mpegurl"
                rawType == "mpd" || rawType == "dash" || rawLink.contains(".mpd", ignoreCase = true) ->
                    StreamMediaType.DASH to "application/dash+xml"
                else ->
                    StreamMediaType.PROGRESSIVE to "video/mp4"
            }

            val qualityBadge = when {
                rawQuality.contains("2160") || rawQuality.contains("4k", ignoreCase = true) -> "4K"
                rawQuality.contains("1080") -> "1080p"
                rawQuality.contains("720") -> "720p"
                rawQuality.contains("480") -> "480p"
                rawQuality.contains("360") -> "360p"
                rawQuality.isNotBlank() && rawQuality.all { it.isDigit() } -> "${rawQuality}p"
                rawQuality.isNotBlank() -> rawQuality
                server.contains("1080") -> "1080p"
                server.contains("720") -> "720p"
                else -> "Auto"
            }

            val audioLanguages = AudioLanguageDetector.detectLanguages(fallbackTitle, server, rawQuality)
            val isMulti = AudioLanguageDetector.isMultiAudio(fallbackTitle, server, rawQuality)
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
            list.add(
                StreamItem(
                    url = rawLink,
                    headers = headersMap,
                    cookie = streamCookie,
                    mediaType = mediaType,
                    mimeType = mimeType,
                    title = fallbackTitle,
                    subtitles = subtitles,
                    providerId = providerId,
                    providerName = providerName,
                    serverName = server,
                    qualityBadge = qualityBadge,
                    audioInfo = audioLabel,
                    audioLanguages = audioLanguages,
                    isMultiAudio = isMulti,
                    isDirectFile = mediaType == StreamMediaType.PROGRESSIVE,
                    stripDefaultReferer = stripDefaultReferer
                )
            )
        }
        return list
    }
}
