package com.oam.zenithmovies.data.provider

import com.oam.zenithmovies.data.remoteconfig.RemoteDefaultServersConfig
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.SubtitleItem
import java.net.URI

/**
 * Shared parameterized base for TMDB-driven HTML5 embed providers intercepted by [WebViewEmbedSniffer].
 * Eliminates boilerplate for dynamic remote-config URL/host overrides, navigation checks,
 * safe playback header construction, and deterministic test overrides.
 */
abstract class ManagedEmbedProvider(
    private val baseConfig: EmbedProviderConfig,
    private val remoteAllowedHostsSelector: (RemoteDefaultServersConfig) -> List<String>
) {
    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, isTv: Boolean, season: Int, episode: Int, title: String) -> List<StreamItem>)? = null

    protected fun activeConfig(): EmbedProviderConfig {
        val remoteBase = ProviderCloudSupport.getDynamicUrl(baseConfig.providerId, baseConfig.baseUrl).trimEnd('/')
        val remoteHost = runCatching { URI(remoteBase).host?.lowercase() }.getOrNull()
        val extraHosts = remoteAllowedHostsSelector(ProviderCloudSupport.getRemoteServerConfig())
        val combinedHosts = (baseConfig.allowedHosts + extraHosts + listOfNotNull(remoteHost)).toSet()
        return baseConfig.copy(baseUrl = remoteBase, allowedHosts = combinedHosts)
    }

    /**
     * Resolves HLS/Progressive streams and subtitles for the given TMDB ID.
     */
    open suspend fun extractStreams(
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
        WebViewEmbedSniffer.buildEmbedUrl(baseConfig, tmdbId, isTv, season, episode)

    internal fun isAllowedEmbedNavigation(url: String): Boolean =
        WebViewEmbedSniffer.isAllowedEmbedNavigation(url, activeConfig().allowedHosts)

    internal fun extractSafePlaybackHeaders(
        rawHeaders: Map<String, String>?,
        embedReferer: String,
        fallbackUserAgent: String
    ): Map<String, String> = WebViewEmbedSniffer.extractSafePlaybackHeaders(
        rawHeaders = rawHeaders,
        embedReferer = embedReferer,
        fallbackOrigin = baseConfig.baseUrl,
        fallbackUserAgent = fallbackUserAgent
    )

    internal fun prioritizeAndFilterCapturedStreams(
        candidates: List<WebViewEmbedSniffer.CapturedStreamCandidate>,
        subtitles: List<SubtitleItem>,
        title: String
    ): List<StreamItem> = WebViewEmbedSniffer.prioritizeAndFilterCapturedStreams(
        config = baseConfig,
        candidates = candidates,
        subtitles = subtitles,
        title = title
    )

    internal open fun resetForTest() {
        extractionOverrideForTest = null
    }
}
