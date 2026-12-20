package com.oam.zenithmovies.data.provider

/**
 * Vidy Stream Provider (`www.vidy.st`):
 * Fast adaptive HLS / 4K embed provider resolved via [WebViewEmbedSniffer].
 */
object VidyProvider : ManagedEmbedProvider(
    baseConfig = EmbedProviderConfig(
        providerId = "vidy",
        providerName = "Vidy",
        serverPrefix = "Vidy",
        baseUrl = "https://www.vidy.st",
        allowedHosts = setOf("vidy.st", "www.vidy.st"),
        autoplayQuery = "autoplay=true&progress=0",
        timeoutMs = 15_000L,
        embedUrlBuilder = { baseUrl, tmdbId, isTv, season, episode ->
            if (isTv) {
                "$baseUrl/tv/$tmdbId/$season/$episode?autoplay=true&color=e50914&episodeSelector=true&nextEpisode=true&progress=0"
            } else {
                "$baseUrl/movie/$tmdbId?autoplay=true&color=e50914&progress=0"
            }
        }
    ),
    remoteAllowedHostsSelector = { it.vidyAllowedHosts }
)
