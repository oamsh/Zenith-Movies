package com.oam.zenithmovies.streaming.model

/**
 * Supported stream protocol types.
 */
enum class StreamMediaType {
    HLS,
    DASH,
    PROGRESSIVE
}

enum class SubtitleSource {
    SERVER,
    EMBEDDED,
    OPENSUBTITLES,
    LOCAL
}

/**
 * Sideloaded or sniffed subtitle descriptor.
 */
data class SubtitleItem(
    val url: String,
    val language: String? = null,
    val label: String? = null,
    val mimeType: String = "text/vtt",
    val source: SubtitleSource = SubtitleSource.SERVER,
    val releaseName: String? = null
)

/**
 * Resolved or intercepted stream payload handed to Native ExoPlayer (Layer A).
 */
data class StreamItem(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val cookie: String? = null,
    val mediaType: StreamMediaType = StreamMediaType.HLS,
    val mimeType: String = "application/vnd.apple.mpegurl",
    val title: String = "",
    val subtitles: List<SubtitleItem> = emptyList(),
    val fallbackUrl: String? = null,
    val providerId: String = "vegamovies",
    val providerName: String = "VegaMovies",
    val serverName: String = "CF Storage",
    val qualityBadge: String = "Auto",
    val audioInfo: String = "",
    val audioLanguages: List<String> = emptyList(),
    val isMultiAudio: Boolean = false,
    val isDirectFile: Boolean = false,
    val stripDefaultReferer: Boolean = false,
    val clearKeyMap: Map<String, String> = emptyMap(),
    val isLiveStream: Boolean = false
) {
    /**
     * Returns a human-friendly audio badge for UI pills and server cards.
     * e.g., "Dual-Audio (Hindi + English)", "Hindi", "English".
     */
    fun getAudioBadge(): String {
        if (isMultiAudio || audioLanguages.size > 1) {
            return if (audioLanguages.contains("hi") && audioLanguages.contains("en")) {
                "Dual-Audio (Hindi + Eng)"
            } else if (audioInfo.isNotBlank()) {
                audioInfo
            } else {
                "Multi-Audio"
            }
        }
        if (audioInfo.isNotBlank()) {
            val lower = audioInfo.lowercase()
            return when {
                lower.contains("hindi") && lower.contains("english") -> "Dual-Audio (Hindi + Eng)"
                lower.contains("dual") -> "Dual-Audio (Hindi + Eng)"
                lower.contains("multi") -> "Multi-Audio"
                lower.contains("hindi") -> "Hindi"
                lower.contains("tamil") -> "Tamil"
                lower.contains("telugu") -> "Telugu"
                lower.contains("english") -> "English"
                else -> audioInfo
            }
        }
        if (audioLanguages.contains("hi")) return "Hindi"
        if (audioLanguages.contains("ta")) return "Tamil"
        if (audioLanguages.contains("te")) return "Telugu"
        return "English"
    }
}


/**
 * Playback State Machine across the streaming lifecycle.
 */
sealed class PlaybackState {
    object Idle : PlaybackState()

    data class Resolving(val message: String = "Connecting to fastest cloud server...") : PlaybackState()

    data class PlayingNative(
        val stream: StreamItem
    ) : PlaybackState()

    data class Error(
        val message: String,
        val canRetry: Boolean = true
    ) : PlaybackState()
}

