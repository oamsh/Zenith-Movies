package com.oam.zenithmovies.data.provider

import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem

/**
 * Option 1 VidLink Stream Provider:
 * Delegates embed WebView stream/subtitle interception (`vidlink.pro`) to [WebViewEmbedSniffer]
 * so resolved `.m3u8` / `.mp4` streams play natively inside `PlayerActivity` (ExoPlayer).
 */
object VidLinkProvider {

    private const val BASE_URL = "https://vidlink.pro"

    private val CONFIG = EmbedProviderConfig(
        providerId = "vidlink",
        providerName = "VidLink",
        serverPrefix = "VidLink",
        baseUrl = BASE_URL,
        allowedHosts = setOf("vidlink.pro"),
        autoplayQuery = "autoplay=true"
    )

    private fun activeConfig(): EmbedProviderConfig {
        val remoteBase = ProviderCloudSupport.getDynamicUrl("vidlink", BASE_URL).trimEnd('/')
        val remoteHost = runCatching { java.net.URI(remoteBase).host?.lowercase() }.getOrNull()
        val extraHosts = ProviderCloudSupport.getRemoteServerConfig().vidLinkAllowedHosts
        val combinedHosts = (CONFIG.allowedHosts + extraHosts + listOfNotNull(remoteHost)).toSet()
        return CONFIG.copy(baseUrl = remoteBase, allowedHosts = combinedHosts)
    }

    internal var extractionOverrideForTest: (suspend (tmdbId: Int, isTv: Boolean, season: Int, episode: Int, title: String) -> List<StreamItem>)? = null

    /**
     * Resolves VidLink HLS/Progressive streams + subtitles for the given TMDB item.
     */
    suspend fun extractStreams(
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

        extractionOverrideForTest?.let { override ->
            val streams = override(tmdbId, isTv, safeSeason, safeEpisode, title)
            streams.forEach(onStreamFound)
            return streams
        }

        return WebViewEmbedSniffer.extractStreams(
            config = activeConfig(),
            tmdbId = tmdbId,
            title = title,
            isTv = isTv,
            season = safeSeason,
            episode = safeEpisode,
            onStreamFound = onStreamFound
        )
    }

    internal fun buildEmbedUrl(tmdbId: Int, isTv: Boolean, season: Int, episode: Int): String =
        WebViewEmbedSniffer.buildEmbedUrl(CONFIG, tmdbId, isTv, season, episode)

    internal fun isAllowedEmbedNavigation(url: String): Boolean =
        WebViewEmbedSniffer.isAllowedEmbedNavigation(url, activeConfig().allowedHosts)

    internal fun isBlockedAdOrTrackerUrl(url: String): Boolean =
        WebViewEmbedSniffer.isBlockedAdOrTrackerUrl(url)

    internal fun isBotChallengeUrl(url: String): Boolean =
        WebViewEmbedSniffer.isBotChallengeUrl(url)

    internal fun classifyStreamUrl(url: String): Pair<StreamMediaType, String>? =
        WebViewEmbedSniffer.classifyStreamUrl(url)

    internal fun extractSafePlaybackHeaders(
        rawHeaders: Map<String, String>?,
        embedReferer: String,
        fallbackUserAgent: String
    ): Map<String, String> = WebViewEmbedSniffer.extractSafePlaybackHeaders(
        rawHeaders = rawHeaders,
        embedReferer = embedReferer,
        fallbackOrigin = BASE_URL,
        fallbackUserAgent = fallbackUserAgent
    )

    internal fun parseSubtitleCandidate(url: String): SubtitleItem? =
        WebViewEmbedSniffer.parseSubtitleCandidate(url)

    internal fun prioritizeAndFilterCapturedStreams(
        candidates: List<WebViewEmbedSniffer.CapturedStreamCandidate>,
        subtitles: List<SubtitleItem>,
        title: String
    ): List<StreamItem> = WebViewEmbedSniffer.prioritizeAndFilterCapturedStreams(
        config = CONFIG,
        candidates = candidates,
        subtitles = subtitles,
        title = title
    )
}
