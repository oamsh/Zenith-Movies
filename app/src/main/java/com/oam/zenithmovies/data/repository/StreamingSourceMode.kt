package com.oam.zenithmovies.data.repository

/**
 * Selects which backend stream resolution architecture Zenith uses when resolving playback links
 * for unified TMDB titles while keeping the TMDB UI, ExoPlayer engine, subtitles, and seekbars intact.
 */
enum class StreamingSourceMode(
    val id: String,
    val displayName: String,
    val shortBadge: String,
    val subtitle: String
) {
    MULTI_CLOUD(
        id = "multi_cloud",
        displayName = "Zenith Multi-Cloud (Default)",
        shortBadge = "Multi-Cloud",
        subtitle = "VegaMovies, HDHub4u, MoviesMod, MovieBox & direct 4K MKV/MP4 cloud lockers"
    ),
    OTT_MIRRORS(
        id = "ott_mirrors",
        displayName = "OTT Mirror Servers (HLS)",
        shortBadge = "OTT HLS",
        subtitle = "Live Netflix, Prime Video & Disney+ catalog + adaptive HLS servers with fast start & subtitles"
    );

    companion object {
        fun fromId(id: String?): StreamingSourceMode {
            val clean = id?.trim()?.lowercase() ?: return MULTI_CLOUD
            return entries.firstOrNull { it.id == clean } ?: MULTI_CLOUD
        }
    }
}
