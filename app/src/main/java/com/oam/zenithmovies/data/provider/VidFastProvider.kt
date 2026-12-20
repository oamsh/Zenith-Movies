package com.oam.zenithmovies.data.provider

import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem

/**
 * Option 1 VidFast Stream Provider:
 * Loads VidFast's embed player (`https://vidfast.vc`) via [WebViewEmbedSniffer],
 * intercepts `.m3u8` / `.mp4` manifests, subtitles, and playback headers, and delivers
 * native [StreamItem]s into `PlayerActivity` (Media3 ExoPlayer).
 */
object VidFastProvider {

    private const val BASE_URL = "https://vidfast.vc"

    private val CONFIG = EmbedProviderConfig(
        providerId = "vidfast",
        providerName = "VidFast",
        serverPrefix = "VidFast",
        baseUrl = BASE_URL,
        allowedHosts = setOf(
            "vidfast.vc",
            "vidfast.pro",
            "vidfast.to",
            "vidfast.in",
            "vidfast.xyz"
        ),
        autoplayQuery = "autoPlay=true"
    )

    private fun activeConfig(): EmbedProviderConfig {
        val remoteBase = ProviderCloudSupport.getDynamicUrl("vidfast", BASE_URL).trimEnd('/')
        val remoteHost = runCatching { java.net.URI(remoteBase).host?.lowercase() }.getOrNull()
        val extraHosts = ProviderCloudSupport.getRemoteServerConfig().vidFastAllowedHosts
        val combinedHosts = (CONFIG.allowedHosts + extraHosts + listOfNotNull(remoteHost)).toSet()
        return CONFIG.copy(baseUrl = remoteBase, allowedHosts = combinedHosts)
    }

    internal var extractionOverrideForTest: (suspend (tmdbId: Int, isTv: Boolean, season: Int, episode: Int, title: String) -> List<StreamItem>)? = null

    /**
     * Resolves VidFast HLS/Progressive streams + subtitles for the given TMDB item.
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
