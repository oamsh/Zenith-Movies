package com.oam.zenithmovies.streaming.player

import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import java.net.URI

/**
 * Formats server list labels cleanly by disambiguating duplicate server names
 * (matching Vega's numbered ordinals) and attaching provider, audio, host,
 * container, and subtitle details for informed manual selection.
 */
object ServerLabelFormatter {

    data class FormattedServerLabel(
        val title: String,
        val detail: String,
        val qualityBadge: String
    )

    fun formatLabels(streams: List<StreamItem>): List<FormattedServerLabel> {
        if (streams.isEmpty()) return emptyList()

        val counts = HashMap<String, Int>()
        for (stream in streams) {
            val base = normalizedServerName(stream)
            counts[base] = (counts[base] ?: 0) + 1
        }

        val seen = HashMap<String, Int>()
        return streams.mapIndexed { index, stream ->
            val base = normalizedServerName(stream)
            val totalForName = counts[base] ?: 1
            val title = if (totalForName <= 1) {
                base.ifBlank { "Server ${index + 1}" }
            } else {
                val ordinal = (seen[base] ?: 0) + 1
                seen[base] = ordinal
                "$base $ordinal"
            }

            val detail = buildDetailLine(stream)
            val badge = stream.qualityBadge.trim().ifBlank { "HD" }
            FormattedServerLabel(
                title = title,
                detail = detail,
                qualityBadge = badge
            )
        }
    }

    internal fun normalizedServerName(stream: StreamItem): String {
        val trimmed = stream.serverName.trim()
        return trimmed.ifBlank {
            stream.providerName.trim().ifBlank { "Server" }
        }
    }

    internal fun buildDetailLine(stream: StreamItem): String {
        val parts = ArrayList<String>(4)

        val provider = stream.providerName.trim()
        if (provider.isNotBlank()) {
            parts.add(provider)
        }

        val audio = stream.getAudioBadge().trim()
        if (audio.isNotBlank() && !audio.equals("Original", ignoreCase = true)) {
            parts.add(audio)
        }

        val hostAndExt = extractHostAndContainer(stream)
        if (hostAndExt.isNotBlank()) {
            parts.add(hostAndExt)
        }

        if (stream.subtitles.isNotEmpty()) {
            parts.add("CC ${stream.subtitles.size}")
        }

        return parts.distinct().joinToString(" · ")
    }

    internal fun extractHostAndContainer(stream: StreamItem): String {
        val lowerUrl = stream.url.lowercase()
        val host = runCatching { URI(stream.url).host?.lowercase() }
            .getOrNull()
            ?.removePrefix("www.")
            ?.takeIf { it.isNotBlank() }

        val ext = when {
            lowerUrl.contains(".m3u8") -> "HLS"
            lowerUrl.contains(".mpd") -> "DASH"
            Regex("""\.mkv(?:$|[?#])""").containsMatchIn(lowerUrl) -> "MKV"
            Regex("""\.mp4(?:$|[?#])""").containsMatchIn(lowerUrl) -> "MP4"
            Regex("""\.webm(?:$|[?#])""").containsMatchIn(lowerUrl) -> "WEBM"
            stream.mediaType == StreamMediaType.HLS -> "HLS"
            stream.mediaType == StreamMediaType.DASH -> "DASH"
            else -> null
        }

        return listOfNotNull(host, ext).joinToString(" · ")
    }
}
